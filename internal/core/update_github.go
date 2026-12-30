package core

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

// versaGitHubRepo is where Versa Android phone APKs are published.
// Tests can swap versaGitHubAPIBase, versaGitHubWebBase, and versaManifestURLs
// to local httptest servers.
var (
	versaGitHubRepo    = "Liuyu0320/Versa"
	versaGitHubAPIBase = "https://api.github.com"
	versaGitHubWebBase = "https://github.com"

	// versaDefaultMirrors are domestic GitHub Release acceleration proxies used
	// automatically for China-mainland users without VPN. Downloads via any mirror
	// ALWAYS require a verified SHA-256 checksum.
	// This fallback list is dynamically superseded by the auto-rotated "mirrors"
	// array in releases/android-mobile.json (refreshed every 12h by GitHub Actions).
	// Verified live in mainland China (v1.0.24).
	versaDefaultMirrors = []string{
		"https://ghproxy.cn/",
		"https://wget.la/",
		"https://gh.nxnow.top/",
		"https://ghproxy.net/",
		"https://hk.gh-proxy.com/",
		"https://gh-proxy.org/",
		"https://edgeone.gh-proxy.org/",
		"https://gh-proxy.com/",
		"https://gh.ddlc.top/",
	}

	// versaManifestURLs are raced CONCURRENTLY to fetch releases/android-mobile.json
	// so mainland users get an answer in ~1-2s from whichever mirror/CDN is fastest.
	versaManifestURLs = []string{
		"https://ghproxy.cn/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
		"https://wget.la/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
		"https://gh.nxnow.top/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
		"https://ghproxy.net/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
		"https://jsd.onmicrosoft.cn/gh/Liuyu0320/Versa@main/releases/android-mobile.json",
		"https://fastly.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/android-mobile.json",
		"https://gcore.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/android-mobile.json",
		"https://cdn.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/android-mobile.json",
		"https://hk.gh-proxy.com/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
		"https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
	}

	// versaTVManifestURLs are raced CONCURRENTLY to fetch releases/android-tv.json
	// for Versa TV / Projector (both standard API 23+ and legacy API 22 builds).
	versaTVManifestURLs = []string{
		"https://ghproxy.cn/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-tv.json",
		"https://wget.la/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-tv.json",
		"https://gh.nxnow.top/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-tv.json",
		"https://ghproxy.net/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-tv.json",
		"https://jsd.onmicrosoft.cn/gh/Liuyu0320/Versa@main/releases/android-tv.json",
		"https://fastly.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/android-tv.json",
		"https://gcore.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/android-tv.json",
		"https://cdn.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/android-tv.json",
		"https://hk.gh-proxy.com/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-tv.json",
		"https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-tv.json",
	}

	// versaIOSManifestURLs are raced CONCURRENTLY to fetch releases/ios.json
	// for Versa iOS (.ipa) sideload builds without requiring VPN in China mainland.
	versaIOSManifestURLs = []string{
		"https://ghproxy.cn/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/ios.json",
		"https://wget.la/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/ios.json",
		"https://gh.nxnow.top/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/ios.json",
		"https://ghproxy.net/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/ios.json",
		"https://jsd.onmicrosoft.cn/gh/Liuyu0320/Versa@main/releases/ios.json",
		"https://fastly.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/ios.json",
		"https://gcore.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/ios.json",
		"https://cdn.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/ios.json",
		"https://hk.gh-proxy.com/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/ios.json",
		"https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/ios.json",
	}

	// errNoReleasePublished indicates the update server responded cleanly,
	// but no APK for this channel/variant has been uploaded to GitHub yet.
	errNoReleasePublished = errors.New("当前通道尚未发布云端安装包")

	// Tunable thresholds for mirror stall/crawl failover (overridable in tests).
	mobileDownloadStallTimeout = 20 * time.Second
	mobileDownloadMinSpeedWait = 12 * time.Second
	mobileDownloadMinSpeedBps  = int64(25 * 1024) // 25 KB/s
)

type ghReleaseAsset struct {
	Name               string `json:"name"`
	BrowserDownloadURL string `json:"browser_download_url"`
	Size               int64  `json:"size"`
}

type ghReleasePayload struct {
	TagName    string           `json:"tag_name"`
	Name       string           `json:"name"`
	Body       string           `json:"body"`
	Draft      bool             `json:"draft"`
	Prerelease bool             `json:"prerelease"`
	Assets     []ghReleaseAsset `json:"assets"`
}

// mobileManifestAsset is one APK entry in releases/android-mobile.json.
type mobileManifestAsset struct {
	SHA256 string `json:"sha256"`
	Size   int64  `json:"size"`
	URL    string `json:"url"`
}

// mobileManifestPayload is the schema of releases/android-mobile.json, updated
// automatically by GitHub Actions so mainland users can check updates via CDN
// and dynamically receive healthy mirror prefixes without shipping a new app.
type mobileManifestPayload struct {
	Version string                         `json:"version"`
	Tag     string                         `json:"tag"`
	Notes   string                         `json:"notes"`
	Mirrors []string                       `json:"mirrors"`
	Assets  map[string]mobileManifestAsset `json:"assets"`
}

type mobileUpdatePlan struct {
	latest  string
	notes   string
	asset   string
	sums    map[string]string // asset name -> optional sha256 hex ("" if release has no SHA256SUMS)
	urls    map[string]string // asset name -> direct download URL
	mirrors []string          // optional hot-updated mirror prefixes from manifest
}

type githubOTAProfile struct {
	prefix         string
	ext            string
	defaultTag     string
	manifestURLs   []string
	label          string
	allowLoosePick bool
}

func mobileOTAProfile() githubOTAProfile {
	return githubOTAProfile{
		prefix:         "versa-android-",
		ext:            ".apk",
		defaultTag:     "android-latest",
		manifestURLs:   versaManifestURLs,
		label:          "安卓手机版",
		allowLoosePick: true,
	}
}

func versaTVOTAProfile(legacy bool) githubOTAProfile {
	if legacy {
		return githubOTAProfile{
			prefix:         "versa-tv-api22-",
			ext:            ".apk",
			defaultTag:     "tv-latest",
			manifestURLs:   versaTVManifestURLs,
			label:          "电视/投影仪兼容版 (API 22)",
			allowLoosePick: false,
		}
	}
	return githubOTAProfile{
		prefix:         "versa-tv-",
		ext:            ".apk",
		defaultTag:     "tv-latest",
		manifestURLs:   versaTVManifestURLs,
		label:          "电视/投影仪版",
		allowLoosePick: false,
	}
}

func versaIOSOTAProfile() githubOTAProfile {
	return githubOTAProfile{
		prefix:         "versa-ios-",
		ext:            ".ipa",
		defaultTag:     "ios-latest",
		manifestURLs:   versaIOSManifestURLs,
		label:          "iOS 版",
		allowLoosePick: true,
	}
}

func pickGitHubProfileAPK(assets map[string]string, version string, abis []string, p githubOTAProfile) string {
	if p.ext == ".ipa" {
		for _, candidate := range []string{
			p.prefix + version + "-unsigned.ipa",
			p.prefix + version + ".ipa",
		} {
			if _, ok := assets[candidate]; ok {
				return candidate
			}
		}
		for name := range assets {
			if strings.HasSuffix(strings.ToLower(name), ".ipa") {
				return name
			}
		}
		return ""
	}
	if p.allowLoosePick {
		return pickMobileGitHubAPK(assets, version, abis)
	}
	return pickAPKAsset(assets, version, p.prefix, abis)
}

// checkMobileGitHubUpdate checks for the newest Versa Android phone APK using
// a China-mainland-friendly multi-channel strategy:
//  1. Fast CDN manifest (jsDelivr / mirrors / raw) with hot-updatable mirror list.
//  2. GitHub Releases REST API (also picks up manually uploaded releases).
//  3. Rate-limit-free GitHub Web endpoints (direct + mirrored SHA256SUMS).
func checkMobileGitHubUpdate(ctx context.Context, currentVersion string, abis []string) (mobileUpdatePlan, error) {
	return checkGitHubProfileUpdate(ctx, currentVersion, abis, mobileOTAProfile())
}

// checkVersaTVGitHubUpdate checks for the newest Versa Android TV / Projector APK
// (keeping standard API 23+ and legacy API 22 variants strictly isolated).
func checkVersaTVGitHubUpdate(ctx context.Context, currentVersion string, legacy bool, abis []string) (mobileUpdatePlan, error) {
	return checkGitHubProfileUpdate(ctx, currentVersion, abis, versaTVOTAProfile(legacy))
}

// checkVersaIOSGitHubUpdate checks for the newest Versa iOS IPA from Liuyu0320/Versa.
func checkVersaIOSGitHubUpdate(ctx context.Context, currentVersion string) (mobileUpdatePlan, error) {
	return checkGitHubProfileUpdate(ctx, currentVersion, nil, versaIOSOTAProfile())
}

func checkGitHubProfileUpdate(ctx context.Context, currentVersion string, abis []string, p githubOTAProfile) (mobileUpdatePlan, error) {
	var best mobileUpdatePlan
	var manifestMirrors []string

	// Channel 1: CDN manifest (works directly in China mainland without VPN).
	if mPlan, err := checkProfileCDNManifest(ctx, currentVersion, abis, p); err == nil && mPlan.latest != "" {
		manifestMirrors = mPlan.mirrors
		best = mPlan
		// If CDN manifest already reports a newer version with SHA-256, return immediately!
		if compareVersions(best.latest, currentVersion) > 0 && best.sums[best.asset] != "" {
			return best, nil
		}
	}

	// Channel 2 & 3: GitHub Releases API -> GitHub Web (direct & mirrored).
	// If Channel 1 already returned a valid manifest (up-to-date), cap the
	// fallback check to 4s so mainland users without VPN never wait 20s+.
	fbCtx := ctx
	var fbCancel context.CancelFunc
	if best.latest != "" {
		fbCtx, fbCancel = context.WithTimeout(ctx, 4*time.Second)
		defer fbCancel()
	}
	var ghErr error
	if apiPlan, err := checkProfileGitHubAPI(fbCtx, currentVersion, abis, p); err == nil {
		if best.latest == "" || compareVersions(apiPlan.latest, best.latest) > 0 {
			best = apiPlan
		}
	} else {
		ghErr = err
		if webPlan, webErr := checkProfileGitHubWeb(fbCtx, currentVersion, abis, manifestMirrors, p); webErr == nil {
			if best.latest == "" || compareVersions(webPlan.latest, best.latest) > 0 {
				best = webPlan
			}
		}
	}

	if best.latest == "" {
		if ghErr != nil {
			return mobileUpdatePlan{}, ghErr
		}
		return mobileUpdatePlan{}, fmt.Errorf("未在更新源找到%s APK 安装包", p.label)
	}
	if len(best.mirrors) == 0 && len(manifestMirrors) > 0 {
		best.mirrors = manifestMirrors
	}
	return best, nil
}

func checkProfileCDNManifest(ctx context.Context, currentVersion string, abis []string, p githubOTAProfile) (mobileUpdatePlan, error) {
	urls := make([]string, 0, len(p.manifestURLs))
	for _, u := range p.manifestURLs {
		if s := strings.TrimSpace(u); s != "" {
			urls = append(urls, s)
		}
	}
	if len(urls) == 0 {
		return mobileUpdatePlan{}, errors.New("无可用 CDN 清单地址")
	}

	// Race all manifest URLs concurrently; the first valid JSON wins immediately
	// and cancels all slower/blocked mirrors!
	raceCtx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()

	type probeRes struct {
		plan mobileUpdatePlan
		err  error
	}
	ch := make(chan probeRes, len(urls))
	var wg sync.WaitGroup
	for _, rawURL := range urls {
		wg.Add(1)
		go func(target string) {
			defer wg.Done()
			plan, err := fetchOneProfileManifest(raceCtx, target, currentVersion, abis, p)
			ch <- probeRes{plan: plan, err: err}
		}(rawURL)
	}
	go func() {
		wg.Wait()
		close(ch)
	}()

	var lastErr error
	for res := range ch {
		if res.err == nil && res.plan.latest != "" {
			cancel()
			return res.plan, nil
		}
		if res.err != nil {
			lastErr = res.err
		}
	}
	if lastErr == nil {
		lastErr = errors.New("无可用 CDN 清单地址")
	}
	return mobileUpdatePlan{}, lastErr
}

func fetchOneProfileManifest(ctx context.Context, rawURL, currentVersion string, abis []string, p githubOTAProfile) (mobileUpdatePlan, error) {
	resp, err := directUpdateGet(ctx, rawURL, currentVersion)
	if err != nil {
		return mobileUpdatePlan{}, err
	}
	var payload mobileManifestPayload
	decErr := json.NewDecoder(io.LimitReader(resp.Body, 1<<20)).Decode(&payload)
	_ = resp.Body.Close()
	if decErr != nil {
		return mobileUpdatePlan{}, decErr
	}
	ver := strings.TrimPrefix(strings.TrimPrefix(strings.TrimSpace(payload.Version), "v"), "V")
	ver, _, _ = strings.Cut(ver, "-")
	if _, ok := parseVersion(ver); !ok {
		return mobileUpdatePlan{}, errors.New("manifest missing valid version")
	}
	if len(payload.Assets) == 0 {
		if compareVersions(ver, currentVersion) <= 0 {
			return mobileUpdatePlan{
				latest:  ver,
				notes:   strings.TrimSpace(payload.Notes),
				mirrors: cleanMirrorPrefixes(payload.Mirrors),
			}, nil
		}
		return mobileUpdatePlan{}, errors.New("manifest missing valid assets")
	}
	sums := make(map[string]string, len(payload.Assets))
	urls := make(map[string]string, len(payload.Assets))
	tag := strings.TrimSpace(payload.Tag)
	if tag == "" {
		tag = p.defaultTag
	}
	webBase := strings.TrimRight(versaGitHubWebBase, "/")
	for name, info := range payload.Assets {
		name = strings.TrimSpace(name)
		if name == "" {
			continue
		}
		sums[name] = strings.ToLower(strings.TrimSpace(info.SHA256))
		u := strings.TrimSpace(info.URL)
		if u == "" {
			u = fmt.Sprintf("%s/%s/releases/download/%s/%s", webBase, versaGitHubRepo, url.PathEscape(tag), name)
		}
		urls[name] = u
	}
	asset := pickGitHubProfileAPK(sums, ver, abis, p)
	if asset == "" {
		return mobileUpdatePlan{}, errors.New("manifest has no matching ABI APK")
	}
	notes := strings.TrimSpace(payload.Notes)
	if notes == "" {
		notes = fmt.Sprintf("Versa %s v%s 已发布，点击即可下载并覆盖安装。", p.label, ver)
	}
	return mobileUpdatePlan{
		latest:  ver,
		notes:   notes,
		asset:   asset,
		sums:    sums,
		urls:    urls,
		mirrors: cleanMirrorPrefixes(payload.Mirrors),
	}, nil
}

func checkProfileGitHubAPI(ctx context.Context, currentVersion string, abis []string, p githubOTAProfile) (mobileUpdatePlan, error) {
	apiURL := strings.TrimRight(versaGitHubAPIBase, "/") + "/repos/" + versaGitHubRepo + "/releases?per_page=10"
	actx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(actx, http.MethodGet, apiURL, nil)
	if err != nil {
		return mobileUpdatePlan{}, err
	}
	req.Header.Set("Accept", "application/vnd.github+json")
	req.Header.Set("User-Agent", "Versa-Android-Updater/"+currentVersion)

	resp, err := updateClient.Do(req)
	if err != nil {
		return mobileUpdatePlan{}, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return mobileUpdatePlan{}, fmt.Errorf("GitHub Releases HTTP %d", resp.StatusCode)
	}

	var releases []ghReleasePayload
	if err := json.NewDecoder(io.LimitReader(resp.Body, 4<<20)).Decode(&releases); err != nil {
		return mobileUpdatePlan{}, err
	}

	var best mobileUpdatePlan
	var bestSumsURL string

	for _, rel := range releases {
		if rel.Draft || len(rel.Assets) == 0 {
			continue
		}
		urls := map[string]string{}
		sums := map[string]string{}
		sumsURL := ""
		for _, a := range rel.Assets {
			name := strings.TrimSpace(a.Name)
			if name == "" || a.BrowserDownloadURL == "" {
				continue
			}
			urls[name] = a.BrowserDownloadURL
			if name == "SHA256SUMS" {
				sumsURL = a.BrowserDownloadURL
			} else if strings.HasSuffix(strings.ToLower(name), p.ext) {
				sums[name] = "" // presence entry; hash populated from SHA256SUMS if available
			}
		}

		ver := latestAssetVersion(sums, p.prefix, p.ext)
		if ver == "" && p.allowLoosePick {
			if _, ok := parseVersion(rel.TagName); ok && len(sums) > 0 {
				ver = strings.TrimPrefix(strings.TrimPrefix(strings.TrimSpace(rel.TagName), "v"), "V")
				ver, _, _ = strings.Cut(ver, "-")
			}
		}
		if ver == "" {
			continue
		}
		if best.latest != "" && compareVersions(ver, best.latest) <= 0 {
			continue
		}

		asset := pickGitHubProfileAPK(sums, ver, abis, p)
		if asset == "" {
			continue
		}
		notes := strings.TrimSpace(rel.Body)
		if notes == "" {
			notes = strings.TrimSpace(rel.Name)
		}
		best = mobileUpdatePlan{
			latest: ver,
			notes:  notes,
			asset:  asset,
			sums:   sums,
			urls:   urls,
		}
		bestSumsURL = sumsURL
	}

	if best.latest == "" {
		return mobileUpdatePlan{}, fmt.Errorf("GitHub Release 中暂无%s APK 安装包: %w", p.label, errNoReleasePublished)
	}

	if bestSumsURL != "" {
		sctx, scancel := context.WithTimeout(ctx, 8*time.Second)
		if sresp, err := directUpdateGet(sctx, bestSumsURL, currentVersion); err == nil {
			parsed := parseSums(sresp.Body)
			sresp.Body.Close()
			for k, h := range parsed {
				best.sums[k] = h
			}
		}
		scancel()
	}

	return best, nil
}

// checkProfileGitHubWeb uses public GitHub web URLs (and mirror fallbacks for
// China-mainland users without VPN) with zero REST API rate limit.
func checkProfileGitHubWeb(ctx context.Context, currentVersion string, abis []string, extraMirrors []string, p githubOTAProfile) (mobileUpdatePlan, error) {
	webBase := strings.TrimRight(versaGitHubWebBase, "/")
	var candidates []mobileUpdatePlan

	// Candidate 1: channel-specific latest tag SHA256SUMS (direct + mirrors)
	if plan, err := fetchGitHubTagSumsWithMirrors(ctx, webBase, p.defaultTag, currentVersion, abis, extraMirrors, p); err == nil {
		candidates = append(candidates, plan)
	}

	// Candidate 2: latest stable release tag via 302 redirect on /releases/latest
	if tag, err := resolveGitHubLatestTag(ctx, webBase, currentVersion); err == nil && tag != "" {
		if plan, err := fetchGitHubTagSumsWithMirrors(ctx, webBase, tag, currentVersion, abis, extraMirrors, p); err == nil {
			candidates = append(candidates, plan)
		} else if _, ok := parseVersion(tag); ok {
			ver := strings.TrimPrefix(strings.TrimPrefix(tag, "v"), "V")
			ver, _, _ = strings.Cut(ver, "-")
			for _, suffix := range mobileABISuffixes(abis) {
				name := fmt.Sprintf("%s%s-%s.apk", p.prefix, ver, suffix)
				dlURL := fmt.Sprintf("%s/%s/releases/download/%s/%s", webBase, versaGitHubRepo, url.PathEscape(tag), name)
				if headOK(ctx, dlURL, currentVersion) {
					candidates = append(candidates, mobileUpdatePlan{
						latest: ver,
						notes:  fmt.Sprintf("发现 GitHub 新版本 %s，点击下载并安装更新。", tag),
						asset:  name,
						sums:   map[string]string{name: ""},
						urls:   map[string]string{name: dlURL},
					})
					break
				}
			}
		}
	}

	var best mobileUpdatePlan
	for _, c := range candidates {
		if c.latest != "" && (best.latest == "" || compareVersions(c.latest, best.latest) > 0) {
			best = c
		}
	}
	if best.latest == "" {
		return mobileUpdatePlan{}, fmt.Errorf("未在 GitHub Releases 找到%s安装包: %w", p.label, errNoReleasePublished)
	}
	return best, nil
}

func fetchGitHubTagSumsWithMirrors(ctx context.Context, webBase, tag, currentVersion string, abis []string, extraMirrors []string, p githubOTAProfile) (mobileUpdatePlan, error) {
	directSumsURL := fmt.Sprintf("%s/%s/releases/download/%s/SHA256SUMS", webBase, versaGitHubRepo, url.PathEscape(tag))
	tryURLs := []string{directSumsURL}
	if isPublicGitHubURL(directSumsURL) {
		for _, m := range mergeMirrors(extraMirrors) {
			tryURLs = append(tryURLs, m+directSumsURL)
		}
	}
	var lastErr error
	for _, u := range tryURLs {
		tctx, cancel := context.WithTimeout(ctx, 6*time.Second)
		resp, err := directUpdateGet(tctx, u, currentVersion)
		if err != nil {
			cancel()
			lastErr = err
			continue
		}
		sums := parseSums(resp.Body)
		_ = resp.Body.Close()
		cancel()

		ver := latestAssetVersion(sums, p.prefix, p.ext)
		if ver == "" {
			lastErr = fmt.Errorf("SHA256SUMS 中没有%s安装包", p.label)
			continue
		}
		asset := pickGitHubProfileAPK(sums, ver, abis, p)
		if asset == "" {
			lastErr = errors.New("没有匹配当前设备架构的安装包")
			continue
		}
		urls := map[string]string{}
		for name := range sums {
			urls[name] = fmt.Sprintf("%s/%s/releases/download/%s/%s", webBase, versaGitHubRepo, url.PathEscape(tag), name)
		}
		return mobileUpdatePlan{
			latest: ver,
			notes:  fmt.Sprintf("GitHub 已发布 Versa %s v%s，点击即可下载并覆盖安装。", p.label, ver),
			asset:  asset,
			sums:   sums,
			urls:   urls,
		}, nil
	}
	if lastErr == nil {
		lastErr = errors.New("拉取 SHA256SUMS 失败")
	}
	return mobileUpdatePlan{}, lastErr
}

func resolveGitHubLatestTag(ctx context.Context, webBase, currentVersion string) (string, error) {
	noRedir := &http.Client{
		Timeout:   8 * time.Second,
		Transport: updateClient.Transport,
		CheckRedirect: func(*http.Request, []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodHead, webBase+"/"+versaGitHubRepo+"/releases/latest", nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("User-Agent", "Versa-Android-Updater/"+currentVersion)
	resp, err := noRedir.Do(req)
	if err != nil {
		return "", err
	}
	_ = resp.Body.Close()
	loc := strings.TrimSpace(resp.Header.Get("Location"))
	idx := strings.LastIndex(loc, "/releases/tag/")
	if idx < 0 {
		return "", errors.New("no latest release tag")
	}
	return strings.TrimSpace(loc[idx+len("/releases/tag/"):]), nil
}

func headOK(ctx context.Context, rawURL, currentVersion string) bool {
	hctx, cancel := context.WithTimeout(ctx, 6*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(hctx, http.MethodHead, rawURL, nil)
	if err != nil {
		return false
	}
	req.Header.Set("User-Agent", "Versa-Android-Updater/"+currentVersion)
	resp, err := updateClient.Do(req)
	if err != nil {
		return false
	}
	_ = resp.Body.Close()
	return resp.StatusCode >= 200 && resp.StatusCode < 300
}

func mobileABISuffixes(abis []string) []string {
	var out []string
	seen := map[string]bool{}
	for _, a := range abis {
		if (a == "arm64-v8a" || a == "armeabi-v7a") && !seen[a] {
			seen[a] = true
			out = append(out, a)
		}
	}
	out = append(out, "universal")
	return out
}

func pickMobileGitHubAPK(assets map[string]string, version string, abis []string) string {
	if picked := pickAPKAsset(assets, version, "versa-android-", abis); picked != "" {
		return picked
	}
	for _, abi := range abis {
		for name := range assets {
			low := strings.ToLower(name)
			if strings.HasSuffix(low, ".apk") && strings.Contains(low, strings.ToLower(abi)) {
				return name
			}
		}
	}
	for name := range assets {
		low := strings.ToLower(name)
		if strings.HasSuffix(low, ".apk") && strings.Contains(low, "universal") {
			return name
		}
	}
	for name := range assets {
		if strings.HasSuffix(strings.ToLower(name), ".apk") {
			return name
		}
	}
	return ""
}

func isPublicGitHubURL(rawURL string) bool {
	u, err := url.Parse(strings.TrimSpace(rawURL))
	if err != nil {
		return false
	}
	host := strings.ToLower(u.Hostname())
	return host == "github.com" || host == "raw.githubusercontent.com"
}

func cleanMirrorPrefixes(list []string) []string {
	var out []string
	seen := map[string]bool{}
	for _, raw := range list {
		s := strings.TrimSpace(raw)
		if s == "" || (!strings.HasPrefix(s, "https://") && !strings.HasPrefix(s, "http://")) {
			continue
		}
		if !strings.HasSuffix(s, "/") {
			s += "/"
		}
		if !seen[s] {
			seen[s] = true
			out = append(out, s)
		}
	}
	return out
}

func mergeMirrors(custom []string) []string {
	all := make([]string, 0, len(custom)+len(versaDefaultMirrors))
	all = append(all, custom...)
	all = append(all, versaDefaultMirrors...)
	return cleanMirrorPrefixes(all)
}

// buildMobileDownloadCandidates orders download URLs for maximum reliability:
//   - Third-party mirrors are ONLY included when a SHA-256 checksum is available
//     (guaranteeing tampered mirror payloads are always rejected).
//   - When no proxy is configured (typical China mainland user), mirrors are tried
//     first before falling back to direct GitHub; with a proxy configured, direct
//     GitHub is tried first.
func buildMobileDownloadCandidates(directURL, sum string, customMirrors []string, hasProxy bool) []string {
	directURL = strings.TrimSpace(directURL)
	if directURL == "" {
		return nil
	}
	canMirror := strings.TrimSpace(sum) != "" && (isPublicGitHubURL(directURL) || len(customMirrors) > 0)
	if !canMirror {
		return []string{directURL}
	}
	mirrors := mergeMirrors(customMirrors)
	out := make([]string, 0, len(mirrors)+1)
	if hasProxy {
		out = append(out, directURL)
		for _, m := range mirrors {
			out = append(out, m+directURL)
		}
	} else {
		for _, m := range mirrors {
			out = append(out, m+directURL)
		}
		out = append(out, directURL)
	}
	return out
}

// downloadAPKWithCandidates tries each candidate URL in order, rejecting HTML
// error pages on the first 4 bytes (APK must start with ZIP magic "PK\x03\x04"),
// detecting stalled/crawling mirrors, resuming partial downloads via HTTP Range
// when switching mirrors, and enforcing SHA-256 verification before promoting
// the .part file.
func downloadAPKWithCandidates(ctx context.Context, root, dir, asset string, urls []string, sum string, progress func(done, total int64)) (string, error) {
	_ = os.RemoveAll(root)
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return "", err
	}
	if len(urls) == 0 {
		return "", errors.New("缺少安装包下载地址")
	}
	part := filepath.Join(dir, asset+".part")
	var lastErr error
	for i, rawURL := range urls {
		if ctx.Err() != nil {
			_ = os.Remove(part)
			return "", ctx.Err()
		}
		hasBackup := i < len(urls)-1
		path, err := downloadSingleAPK(ctx, dir, part, asset, rawURL, sum, hasBackup, progress)
		if err == nil {
			return path, nil
		}
		lastErr = err
	}
	_ = os.Remove(part)
	return "", fmt.Errorf("所有下载通道均失败：%w", lastErr)
}

func downloadSingleAPK(ctx context.Context, dir, part, asset, rawURL, sum string, hasBackup bool, progress func(done, total int64)) (string, error) {
	var offset int64
	if st, err := os.Stat(part); err == nil && st.Size() >= 4 {
		offset = st.Size()
	} else {
		_ = os.Remove(part)
	}

	reqCtx, cancelReq := context.WithCancel(ctx)
	defer cancelReq()

	req, err := http.NewRequestWithContext(reqCtx, http.MethodGet, rawURL, nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("User-Agent", "Versa-Android-Updater/mobile")
	if offset > 0 {
		req.Header.Set("Range", fmt.Sprintf("bytes=%d-", offset))
	}

	// Enforce a fast header timeout so dead mirrors fail quickly without hanging.
	hdrTimer := time.AfterFunc(15*time.Second, cancelReq)
	resp, err := updateClient.Do(req)
	hdrTimer.Stop()
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()

	resumed := false
	var expectedTotal int64 = -1
	switch resp.StatusCode {
	case http.StatusPartialContent:
		if offset > 0 && validContentRangeStart(resp.Header.Get("Content-Range"), offset) {
			resumed = true
			if tot := parseContentRangeTotal(resp.Header.Get("Content-Range")); tot > 0 {
				expectedTotal = tot
			} else if resp.ContentLength > 0 {
				expectedTotal = offset + resp.ContentLength
			}
		} else {
			return "", errors.New("镜像返回的断点续传范围无效")
		}
	case http.StatusOK:
		offset = 0
		if resp.ContentLength > 0 {
			expectedTotal = resp.ContentLength
		}
	case http.StatusRequestedRangeNotSatisfiable:
		// Existing .part may already be complete or corrupted; drop and retry from 0 on next candidate.
		_ = os.Remove(part)
		return "", fmt.Errorf("HTTP %d", resp.StatusCode)
	default:
		return "", fmt.Errorf("HTTP %d", resp.StatusCode)
	}

	var f *os.File
	if resumed {
		f, err = os.OpenFile(part, os.O_WRONLY|os.O_APPEND, 0o644)
		if err != nil {
			return "", err
		}
	} else {
		// Fast sanity check on the first 4 bytes: valid APKs are ZIP archives ("PK\x03\x04").
		// Rejects dead mirrors returning HTTP 200 HTML error pages in milliseconds.
		var magic [4]byte
		n, rerr := io.ReadFull(resp.Body, magic[:])
		if rerr != nil || n < 4 || !bytes.Equal(magic[:], []byte{'P', 'K', 0x03, 0x04}) {
			return "", errors.New("镜像返回的不是有效 APK 文件")
		}
		f, err = os.Create(part)
		if err != nil {
			return "", err
		}
		if _, err = f.Write(magic[:]); err != nil {
			_ = f.Close()
			_ = os.Remove(part)
			return "", err
		}
		offset = 4
	}

	// Stream body with stall & crawl protection so hung/throttled mirrors fail over automatically.
	buf := make([]byte, 32*1024)
	startedAt := time.Now()
	var sessionBytes int64
	progress(offset, expectedTotal)

	var stallTimer *time.Timer
	if mobileDownloadStallTimeout > 0 {
		stallTimer = time.AfterFunc(mobileDownloadStallTimeout, cancelReq)
		defer stallTimer.Stop()
	}

	var copyErr error
	for {
		n, rerr := resp.Body.Read(buf)
		if n > 0 {
			if stallTimer != nil {
				stallTimer.Reset(mobileDownloadStallTimeout)
			}
			if _, werr := f.Write(buf[:n]); werr != nil {
				copyErr = werr
				break
			}
			offset += int64(n)
			sessionBytes += int64(n)
			progress(offset, expectedTotal)

			// If a mirror is crawling (< 25 KB/s after 12s) and we have faster backup mirrors, fail over!
			if hasBackup && mobileDownloadMinSpeedWait > 0 && mobileDownloadMinSpeedBps > 0 {
				elapsed := time.Since(startedAt)
				if elapsed >= mobileDownloadMinSpeedWait && sessionBytes < mobileDownloadMinSpeedBps*int64(elapsed/time.Second) {
					copyErr = errors.New("镜像速度过慢，自动切换下一个节点")
					break
				}
			}
		}
		if rerr != nil {
			if rerr != io.EOF {
				copyErr = rerr
			}
			break
		}
	}
	if cerr := f.Close(); copyErr == nil {
		copyErr = cerr
	}
	if copyErr != nil {
		// Keep .part if we already downloaded > 64KB so the next mirror can Range-resume!
		if offset < 64*1024 {
			_ = os.Remove(part)
		}
		return "", fmt.Errorf("下载中断：%w", copyErr)
	}
	if expectedTotal > 0 && offset < expectedTotal {
		return "", fmt.Errorf("下载不完整（已下载 %d / %d 字节）", offset, expectedTotal)
	}

	// Verify full-file SHA-256 on disk before promoting .part -> final APK.
	if sum != "" {
		gotSum, herr := hashFileSHA256(part)
		if herr != nil {
			_ = os.Remove(part)
			return "", herr
		}
		if !strings.EqualFold(gotSum, sum) {
			_ = os.Remove(part)
			return "", errors.New("安装包校验失败（SHA-256 不符）")
		}
	}
	final := filepath.Join(dir, asset)
	if err := os.Rename(part, final); err != nil {
		_ = os.Remove(part)
		return "", err
	}
	return final, nil
}

func validContentRangeStart(cr string, wantStart int64) bool {
	cr = strings.TrimSpace(cr)
	if !strings.HasPrefix(strings.ToLower(cr), "bytes ") {
		return false
	}
	rest := strings.TrimSpace(cr[len("bytes "):])
	rangePart, _, _ := strings.Cut(rest, "/")
	startStr, _, ok := strings.Cut(rangePart, "-")
	if !ok {
		return false
	}
	var start int64
	if _, err := fmt.Sscanf(strings.TrimSpace(startStr), "%d", &start); err != nil {
		return false
	}
	return start == wantStart
}

func parseContentRangeTotal(cr string) int64 {
	_, totalStr, ok := strings.Cut(strings.TrimSpace(cr), "/")
	if !ok {
		return -1
	}
	var total int64
	if _, err := fmt.Sscanf(strings.TrimSpace(totalStr), "%d", &total); err != nil || total <= 0 {
		return -1
	}
	return total
}

func hashFileSHA256(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return "", err
	}
	return hex.EncodeToString(h.Sum(nil)), nil
}

func directUpdateGet(ctx context.Context, rawURL, userAgentVer string) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, rawURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "Versa-Android-Updater/"+userAgentVer)
	resp, err := updateClient.Do(req)
	if err != nil {
		return nil, err
	}
	if resp.StatusCode != http.StatusOK {
		resp.Body.Close()
		return nil, fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	return resp, nil
}
