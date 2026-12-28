package tvbox

import (
	"bytes"
	"context"
	_ "embed"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"
)

const (
	// CommunitySourcesRawURL is the curated, health-checked community source
	// manifest automatically maintained by GitHub Actions in Liuyu0320/Versa.
	CommunitySourcesRawURL = "https://raw.githubusercontent.com/Liuyu0320/Versa/main/sources/community.json"

	// CommunityIssueSubmitBase opens a pre-filled GitHub Issue when no relay
	// endpoint is configured.
	CommunityIssueSubmitBase = "https://github.com/Liuyu0320/Versa/issues/new?template=source-submit.yml&labels=community-source"
)

// CommunitySubmitEndpoint is the optional Cloudflare Worker relay URL that
// accepts public source submissions and creates a community-source Issue on
// Liuyu0320/Versa without embedding any GitHub token in the client binary.
// Override at build time via -ldflags "-X douyin/internal/tvbox.CommunitySubmitEndpoint=https://...".
var CommunitySubmitEndpoint = "https://versa-community-relay.lysdn0320.workers.dev"

// communityManifestURLs are raced concurrently so China-mainland clients without
// VPN receive sources/community.json in ~1-2s from whichever mirror/CDN is fastest.
var communityManifestURLs = []string{
	"https://edgeone.gh-proxy.org/" + CommunitySourcesRawURL,
	"https://gh-proxy.com/" + CommunitySourcesRawURL,
	"https://gh-proxy.org/" + CommunitySourcesRawURL,
	"https://hk.gh-proxy.com/" + CommunitySourcesRawURL,
	"https://ghproxy.cn/" + CommunitySourcesRawURL,
	"https://wget.la/" + CommunitySourcesRawURL,
	"https://ghproxy.net/" + CommunitySourcesRawURL,
	"https://jsd.onmicrosoft.cn/gh/Liuyu0320/Versa@main/sources/community.json",
	"https://fastly.jsdelivr.net/gh/Liuyu0320/Versa@main/sources/community.json",
	"https://cdn.jsdelivr.net/gh/Liuyu0320/Versa@main/sources/community.json",
	CommunitySourcesRawURL,
}

//go:embed community_sources.json
var embeddedCommunitySourcesJSON []byte

// CommunitySourceItem represents one curated TVbox subscription or live
// playlist entry in sources/community.json.
type CommunitySourceItem struct {
	Name      string `json:"name"`
	URL       string `json:"url"`
	Verified  string `json:"verifiedAt,omitempty"`
	SiteCount int    `json:"siteCount,omitempty"`
}

// CommunitySourcesManifest is the schema of sources/community.json.
type CommunitySourcesManifest struct {
	UpdatedAt string                `json:"updatedAt"`
	Sources   []CommunitySourceItem `json:"sources"`
	Lives     []CommunitySourceItem `json:"lives,omitempty"`
}

// EmbeddedCommunityManifest returns the curated community manifest compiled
// directly into the binary as offline fallback.
func EmbeddedCommunityManifest() CommunitySourcesManifest {
	var m CommunitySourcesManifest
	if err := json.Unmarshal(embeddedCommunitySourcesJSON, &m); err != nil {
		return CommunitySourcesManifest{}
	}
	return filterCommunityManifest(m)
}

// EmbeddedCommunitySourceURLs returns the curated community TVbox source URLs
// compiled directly into the binary as offline fallback sources.
func EmbeddedCommunitySourceURLs() []string {
	m := EmbeddedCommunityManifest()
	out := make([]string, 0, len(m.Sources))
	for _, item := range m.Sources {
		out = append(out, item.URL)
	}
	return out
}

// EmbeddedCommunityLiveSources returns the curated public M3U/TXT live sources
// compiled directly into the binary as offline fallback.
func EmbeddedCommunityLiveSources() []LiveSource {
	m := EmbeddedCommunityManifest()
	out := make([]LiveSource, 0, len(m.Lives))
	for _, item := range m.Lives {
		name := strings.TrimSpace(item.Name)
		if name == "" {
			name = "社区直播源"
		}
		out = append(out, LiveSource{Name: name, URL: item.URL})
	}
	return out
}

// IsKnownCuratedSourceURL reports whether rawURL is already present in Versa's
// built-in presets or embedded community manifest so auto-bootstrap never
// re-submits built-in URLs to the community relay.
func IsKnownCuratedSourceURL(rawURL string) bool {
	norm := strings.ToLower(strings.TrimSpace(rawURL))
	if norm == "" {
		return true
	}
	for _, s := range BuiltinSubscriptions {
		if strings.ToLower(strings.TrimSpace(s.URL)) == norm {
			return true
		}
	}
	m := EmbeddedCommunityManifest()
	for _, item := range m.Sources {
		if strings.ToLower(strings.TrimSpace(item.URL)) == norm {
			return true
		}
	}
	for _, item := range m.Lives {
		if strings.ToLower(strings.TrimSpace(item.URL)) == norm {
			return true
		}
	}
	for _, lv := range BuiltinCineFlowConfig().Lives {
		if strings.ToLower(strings.TrimSpace(lv.URL)) == norm {
			return true
		}
	}
	return false
}

var sensitiveQueryKeys = []string{
	"token", "key", "apikey", "api_key", "secret", "auth",
	"password", "passwd", "pwd", "cookie", "sign", "uid", "user", "pass",
}

// IsShareablePublicSourceURL validates whether rawURL is a safe, public
// HTTP/HTTPS subscription or live playlist URL suitable for community sharing.
// It strictly blocks local files, builtin URLs, localhost/LAN/private IPs,
// userinfo credentials, and URLs carrying likely secret query parameters.
func IsShareablePublicSourceURL(rawURL string) bool {
	s := strings.TrimSpace(rawURL)
	if s == "" || IsBuiltinAllSourcesURL(s) || IsBuiltinCineFlowURL(s) {
		return false
	}
	u, err := url.Parse(s)
	if err != nil {
		return false
	}
	scheme := strings.ToLower(u.Scheme)
	if scheme != "http" && scheme != "https" {
		return false
	}
	if u.User != nil {
		return false
	}
	host := strings.ToLower(strings.TrimSpace(u.Hostname()))
	if host == "" || host == "localhost" || strings.HasSuffix(host, ".local") || strings.HasSuffix(host, ".lan") || strings.HasSuffix(host, ".internal") {
		return false
	}
	if ip := net.ParseIP(host); ip != nil {
		if ip.IsLoopback() || ip.IsPrivate() || ip.IsLinkLocalUnicast() || ip.IsLinkLocalMulticast() || ip.IsUnspecified() {
			return false
		}
	}
	q := u.Query()
	for k := range q {
		lk := strings.ToLower(strings.TrimSpace(k))
		for _, bad := range sensitiveQueryKeys {
			if lk == bad || strings.Contains(lk, bad) {
				return false
			}
		}
	}
	return true
}

// SubmitCommunitySource sends a public TVbox subscription URL to the community
// relay endpoint. It returns (false, nil) silently if filtered by privacy rules,
// already known as a curated built-in source, or if no relay endpoint is set.
func SubmitCommunitySource(ctx context.Context, subURL, name, appVersion string) (submitted bool, err error) {
	return SubmitCommunitySourceWithKind(ctx, "sub", subURL, name, appVersion)
}

// SubmitCommunitySourceWithKind sends a public TVbox subscription ("sub") or
// public M3U/TXT live playlist ("live") URL to the community relay endpoint.
func SubmitCommunitySourceWithKind(ctx context.Context, kind, subURL, name, appVersion string) (submitted bool, err error) {
	if !IsShareablePublicSourceURL(subURL) || IsKnownCuratedSourceURL(subURL) {
		return false, nil
	}
	endpoint := strings.TrimSpace(CommunitySubmitEndpoint)
	if endpoint == "" {
		return false, nil
	}
	kind = strings.ToLower(strings.TrimSpace(kind))
	if kind != "live" {
		kind = "sub"
	}
	payload, _ := json.Marshal(map[string]string{
		"kind":       kind,
		"url":        strings.TrimSpace(subURL),
		"name":       strings.TrimSpace(name),
		"appVersion": strings.TrimSpace(appVersion),
	})
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, endpoint, bytes.NewReader(payload))
	if err != nil {
		return false, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("User-Agent", "Versa-Community-Sync/"+appVersion)
	cli := &http.Client{Timeout: 10 * time.Second}
	resp, err := cli.Do(req)
	if err != nil {
		return false, err
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 4096))
	if resp.StatusCode >= 300 {
		return false, fmt.Errorf("社区同步服务返回 HTTP %d", resp.StatusCode)
	}
	return true, nil
}

// FetchCommunityManifest concurrently races China-mainland mirrors, jsDelivr,
// and GitHub raw to fetch sources/community.json, returning both validated
// TVBox subscriptions and public live playlists.
func FetchCommunityManifest(ctx context.Context) (CommunitySourcesManifest, error) {
	urls := make([]string, 0, len(communityManifestURLs))
	for _, u := range communityManifestURLs {
		if s := strings.TrimSpace(u); s != "" {
			urls = append(urls, s)
		}
	}
	if len(urls) == 0 {
		return CommunitySourcesManifest{}, errors.New("无可用社区片源地址")
	}

	raceCtx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()

	type resItem struct {
		manifest CommunitySourcesManifest
		err      error
	}
	ch := make(chan resItem, len(urls))
	cli := &http.Client{Timeout: 8 * time.Second}
	var wg sync.WaitGroup
	for _, rawURL := range urls {
		wg.Add(1)
		go func(target string) {
			defer wg.Done()
			req, err := http.NewRequestWithContext(raceCtx, http.MethodGet, target, nil)
			if err != nil {
				ch <- resItem{err: err}
				return
			}
			req.Header.Set("User-Agent", "Versa-Community-Sync/1.0")
			resp, err := cli.Do(req)
			if err != nil {
				ch <- resItem{err: err}
				return
			}
			body, rErr := io.ReadAll(io.LimitReader(resp.Body, 2<<20))
			_ = resp.Body.Close()
			if rErr != nil {
				ch <- resItem{err: rErr}
				return
			}
			if resp.StatusCode != http.StatusOK {
				ch <- resItem{err: fmt.Errorf("HTTP %d", resp.StatusCode)}
				return
			}
			var m CommunitySourcesManifest
			if err := json.Unmarshal(body, &m); err != nil {
				ch <- resItem{err: err}
				return
			}
			filtered := filterCommunityManifest(m)
			if len(filtered.Sources) == 0 && len(filtered.Lives) == 0 {
				ch <- resItem{err: errors.New("empty manifest")}
				return
			}
			ch <- resItem{manifest: filtered}
		}(rawURL)
	}
	go func() {
		wg.Wait()
		close(ch)
	}()

	var lastErr error
	for res := range ch {
		if res.err == nil {
			cancel()
			return res.manifest, nil
		}
		lastErr = res.err
	}
	if lastErr == nil {
		lastErr = errors.New("拉取社区片源失败")
	}
	return CommunitySourcesManifest{}, lastErr
}

// FetchCommunitySources downloads the curated community source manifest from
// GitHub (with concurrent domestic mirror racing) and returns validated public URLs.
func FetchCommunitySources(ctx context.Context) ([]string, error) {
	m, err := FetchCommunityManifest(ctx)
	if err != nil {
		return nil, err
	}
	out := make([]string, 0, len(m.Sources))
	for _, item := range m.Sources {
		out = append(out, item.URL)
	}
	return out, nil
}

func filterCommunityManifest(m CommunitySourcesManifest) CommunitySourcesManifest {
	out := CommunitySourcesManifest{UpdatedAt: m.UpdatedAt}
	seenSub := make(map[string]bool)
	for _, item := range m.Sources {
		su := strings.TrimSpace(item.URL)
		low := strings.ToLower(su)
		if IsShareablePublicSourceURL(su) && !seenSub[low] {
			seenSub[low] = true
			item.URL = su
			out.Sources = append(out.Sources, item)
		}
	}
	seenLive := make(map[string]bool)
	for _, item := range m.Lives {
		lu := strings.TrimSpace(item.URL)
		low := strings.ToLower(lu)
		if IsShareablePublicSourceURL(lu) && !seenLive[low] {
			seenLive[low] = true
			item.URL = lu
			out.Lives = append(out.Lives, item)
		}
	}
	return out
}
