package tvbox

import (
	"bytes"
	"context"
	_ "embed"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strings"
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
// accepts opt-in source submissions and creates a community-source Issue on
// Liuyu0320/Versa without embedding any GitHub token in the client binary.
// Override at build time via -ldflags "-X douyin/internal/tvbox.CommunitySubmitEndpoint=https://...".
var CommunitySubmitEndpoint = "https://versa-community-relay.lysdn0320.workers.dev"

//go:embed community_sources.json
var embeddedCommunitySourcesJSON []byte

// EmbeddedCommunitySourceURLs returns the curated community TVbox source URLs
// compiled directly into the binary as offline fallback sources.
func EmbeddedCommunitySourceURLs() []string {
	var m CommunitySourcesManifest
	if err := json.Unmarshal(embeddedCommunitySourcesJSON, &m); err != nil {
		return nil
	}
	out := make([]string, 0, len(m.Sources))
	seen := make(map[string]bool)
	for _, item := range m.Sources {
		su := strings.TrimSpace(item.URL)
		if IsShareablePublicSourceURL(su) && !seen[su] {
			seen[su] = true
			out = append(out, su)
		}
	}
	return out
}

// CommunitySourceItem represents one curated TVbox subscription entry in
// sources/community.json.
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
}

var sensitiveQueryKeys = []string{
	"token", "key", "apikey", "api_key", "secret", "auth",
	"password", "passwd", "pwd", "cookie", "sign", "uid", "user", "pass",
}

// IsShareablePublicSourceURL validates whether rawURL is a safe, public
// HTTP/HTTPS subscription URL suitable for community sharing. It strictly
// blocks local files, builtin URLs, localhost/LAN/private IPs, userinfo
// credentials, and URLs carrying likely secret query parameters.
func IsShareablePublicSourceURL(rawURL string) bool {
	s := strings.TrimSpace(rawURL)
	if s == "" || IsBuiltinAllSourcesURL(s) {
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

// SubmitCommunitySource sends an opt-in public TVbox subscription URL to the
// community relay endpoint. It returns nil silently if the URL is filtered out
// by privacy rules or if no relay endpoint is configured yet.
func SubmitCommunitySource(ctx context.Context, subURL, name, appVersion string) (submitted bool, err error) {
	if !IsShareablePublicSourceURL(subURL) {
		return false, nil
	}
	endpoint := strings.TrimSpace(CommunitySubmitEndpoint)
	if endpoint == "" {
		return false, nil
	}
	payload, _ := json.Marshal(map[string]string{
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

// FetchCommunitySources downloads the curated community source manifest from
// GitHub (with domestic mirror fallback) and returns the validated public URLs.
func FetchCommunitySources(ctx context.Context) ([]string, error) {
	urls := []string{
		CommunitySourcesRawURL,
		"https://gh-proxy.com/" + CommunitySourcesRawURL,
		"https://mirror.ghproxy.com/" + CommunitySourcesRawURL,
	}
	cli := &http.Client{Timeout: 10 * time.Second}
	var lastErr error
	for _, u := range urls {
		req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
		if err != nil {
			lastErr = err
			continue
		}
		req.Header.Set("User-Agent", "Versa-Community-Sync/1.0")
		resp, err := cli.Do(req)
		if err != nil {
			lastErr = err
			continue
		}
		body, rErr := io.ReadAll(io.LimitReader(resp.Body, 2<<20))
		_ = resp.Body.Close()
		if rErr != nil || resp.StatusCode != http.StatusOK {
			if rErr != nil {
				lastErr = rErr
			} else {
				lastErr = fmt.Errorf("HTTP %d", resp.StatusCode)
			}
			continue
		}
		var m CommunitySourcesManifest
		if err := json.Unmarshal(body, &m); err != nil {
			lastErr = err
			continue
		}
		out := make([]string, 0, len(m.Sources))
		seen := make(map[string]bool)
		for _, item := range m.Sources {
			su := strings.TrimSpace(item.URL)
			if IsShareablePublicSourceURL(su) && !seen[su] {
				seen[su] = true
				out = append(out, su)
			}
		}
		return out, nil
	}
	return nil, lastErr
}
