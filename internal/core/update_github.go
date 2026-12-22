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
	versaDefaultMirrors = []string{
		"https://ghfast.top/",
		"https://gh-proxy.com/",
		"https://ghproxy.net/",
		"https://mirror.ghproxy.com/",
	}

	// versaManifestURLs are checked in order to fetch releases/android-mobile.json
	// without requiring VPN or hitting api.github.com rate limits.
	versaManifestURLs = []string{
		"https://fastly.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/android-mobile.json",
		"https://gcore.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/android-mobile.json",
		"https://ghfast.top/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
		"https://gh-proxy.com/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
		"https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/android-mobile.json",
	}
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

// checkMobileGitHubUpdate checks for the newest Versa Android phone APK using
// a China-mainland-friendly multi-channel strategy:
//  1. Fast CDN manifest (jsDelivr / mirrors / raw) with hot-updatable mirror list.
//  2. GitHub Releases REST API (also picks up manually uploaded releases).
//  3. Rate-limit-free GitHub Web endpoints (direct + mirrored SHA256SUMS).
func checkMobileGitHubUpdate(ctx context.Context, currentVersion string, abis []string) (mobileUpdatePlan, error) {
	var best mobileUpdatePlan
	var manifestMirrors []string

	// Channel 1: CDN manifest (works directly in China mainland without VPN).
	if mPlan, err := checkMobileCDNManifest(ctx, currentVersion, abis); err == nil && mPlan.latest != "" {
		manifestMirrors = mPlan.mirrors
		best = mPlan
		// If CDN manifest already reports a newer version with SHA-256, return immediately!
		if compareVersions(best.latest, currentVersion) > 0 && best.sums[best.asset] != "" {
			return best, nil
		}
	}

	// Channel 2 & 3: GitHub Releases API -> GitHub Web (direct & mirrored).
	var ghErr error
	if apiPlan, err := checkMobileGitHubAPI(ctx, currentVersion, abis); err == nil {
		if best.latest == "" || compareVersions(apiPlan.latest, best.latest) > 0 {
			best = apiPlan
		}
	} else {
		ghErr = err
		if webPlan, webErr := checkMobileGitHubWeb(ctx, currentVersion, abis, manifestMirrors); webErr == nil {
			if best.latest == "" || compareVersions(webPlan.latest, best.latest) > 0 {
				best = webPlan
			}
		}
	}

	if best.latest == "" {
		if ghErr != nil {
			return mobileUpdatePlan{}, ghErr
		}
		return mobileUpdatePlan{}, errors.New("未在更新源找到手机版 APK 安装包")
	}
	if len(best.mirrors) == 0 && len(manifestMirrors) > 0 {
		best.mirrors = manifestMirrors
	}
	return best, nil
}

func checkMobileCDNManifest(ctx context.Context, currentVersion string, abis []string) (mobileUpdatePlan, error) {
	var lastErr error
	for _, rawURL := range versaManifestURLs {
		rawURL = strings.TrimSpace(rawURL)
		if rawURL == "" {
			continue
		}
		mctx, cancel := context.WithTimeout(ctx, 6*time.Second)
		resp, err := directUpdateGet(mctx, rawURL, currentVersion)
		if err != nil {
			cancel()
			lastErr = err
			continue
		}
		var payload mobileManifestPayload
		decErr := json.NewDecoder(io.LimitReader(resp.Body, 1<<20)).Decode(&payload)
		_ = resp.Body.Close()
		cancel()
		if decErr != nil {
			lastErr = decErr
			continue
		}
		ver := strings.TrimPrefix(strings.TrimPrefix(strings.TrimSpace(payload.Version), "v"), "V")
		ver, _, _ = strings.Cut(ver, "-")
		if _, ok := parseVersion(ver); !ok || len(payload.Assets) == 0 {
			lastErr = errors.New("manifest missing valid version/assets")
			continue
		}
		sums := make(map[string]string, len(payload.Assets))
		urls := make(map[string]string, len(payload.Assets))
		tag := strings.TrimSpace(payload.Tag)
		if tag == "" {
			tag = "android-latest"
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
		asset := pickMobileGitHubAPK(sums, ver, abis)
		if asset == "" {
			lastErr = errors.New("manifest has no matching ABI APK")
			continue
		}
		notes := strings.TrimSpace(payload.Notes)
		if notes == "" {
			notes = fmt.Sprintf("Versa 安卓手机版 v%s 已发布，点击即可下载并覆盖安装。", ver)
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
	if lastErr == nil {
		lastErr = errors.New("无可用 CDN 清单地址")
	}
	return mobileUpdatePlan{}, lastErr
}

func checkMobileGitHubAPI(ctx context.Context, currentVersion string, abis []string) (mobileUpdatePlan, error) {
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
			} else if strings.HasSuffix(strings.ToLower(name), ".apk") {
				sums[name] = "" // presence entry; hash populated from SHA256SUMS if available
			}
		}

		ver := latestAPKVersion(sums, "versa-android-")
		if ver == "" {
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

		asset := pickMobileGitHubAPK(sums, ver, abis)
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
		return mobileUpdatePlan{}, errors.New("GitHub Release 中暂无手机版 APK 安装包")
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

// checkMobileGitHubWeb uses public GitHub web URLs (and mirror fallbacks for
// China-mainland users without VPN) with zero REST API rate limit.
func checkMobileGitHubWeb(ctx context.Context, currentVersion string, abis []string, extraMirrors []string) (mobileUpdatePlan, error) {
	webBase := strings.TrimRight(versaGitHubWebBase, "/")
	var candidates []mobileUpdatePlan

	// Candidate 1: android-latest SHA256SUMS (direct + mirrors)
	if plan, err := fetchGitHubTagSumsWithMirrors(ctx, webBase, "android-latest", currentVersion, abis, extraMirrors); err == nil {
		candidates = append(candidates, plan)
	}

	// Candidate 2: latest stable release tag via 302 redirect on /releases/latest
	if tag, err := resolveGitHubLatestTag(ctx, webBase, currentVersion); err == nil && tag != "" {
		if plan, err := fetchGitHubTagSumsWithMirrors(ctx, webBase, tag, currentVersion, abis, extraMirrors); err == nil {
			candidates = append(candidates, plan)
		} else if _, ok := parseVersion(tag); ok {
			ver := strings.TrimPrefix(strings.TrimPrefix(tag, "v"), "V")
			ver, _, _ = strings.Cut(ver, "-")
			for _, suffix := range mobileABISuffixes(abis) {
				name := fmt.Sprintf("versa-android-%s-%s.apk", ver, suffix)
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
		return mobileUpdatePlan{}, errors.New("未在 GitHub Releases 找到手机版安装包")
	}
	return best, nil
}

func fetchGitHubTagSumsWithMirrors(ctx context.Context, webBase, tag, currentVersion string, abis []string, extraMirrors []string) (mobileUpdatePlan, error) {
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

		ver := latestAPKVersion(sums, "versa-android-")
		if ver == "" {
			lastErr = errors.New("SHA256SUMS 中没有手机版 APK")
			continue
		}
		asset := pickMobileGitHubAPK(sums, ver, abis)
		if asset == "" {
			lastErr = errors.New("没有匹配当前手机架构的安装包")
			continue
		}
		urls := map[string]string{}
		for name := range sums {
			urls[name] = fmt.Sprintf("%s/%s/releases/download/%s/%s", webBase, versaGitHubRepo, url.PathEscape(tag), name)
		}
		return mobileUpdatePlan{
			latest: ver,
			notes:  fmt.Sprintf("GitHub 已发布 Versa 安卓手机版 v%s，点击即可下载并覆盖安装。", ver),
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
// error pages on the first 4 bytes (APK must start with ZIP magic "PK\x03\x04")
// and enforcing SHA-256 verification before promoting the .part file.
func downloadAPKWithCandidates(ctx context.Context, root, dir, asset string, urls []string, sum string, progress func(done, total int64)) (string, error) {
	_ = os.RemoveAll(root)
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return "", err
	}
	if len(urls) == 0 {
		return "", errors.New("缺少安装包下载地址")
	}
	var lastErr error
	for _, rawURL := range urls {
		if ctx.Err() != nil {
			return "", ctx.Err()
		}
		progress(0, 0)
		path, err := downloadSingleAPK(ctx, dir, asset, rawURL, sum, progress)
		if err == nil {
			return path, nil
		}
		lastErr = err
	}
	return "", fmt.Errorf("所有下载通道均失败：%w", lastErr)
}

func downloadSingleAPK(ctx context.Context, dir, asset, rawURL, sum string, progress func(done, total int64)) (string, error) {
	resp, err := directUpdateGet(ctx, rawURL, "mobile")
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()

	// Fast sanity check on the first 4 bytes: valid APKs are ZIP archives ("PK\x03\x04").
	// Rejects dead mirrors returning HTTP 200 HTML error pages in milliseconds.
	var magic [4]byte
	n, rerr := io.ReadFull(resp.Body, magic[:])
	if rerr != nil || n < 4 || !bytes.Equal(magic[:], []byte{'P', 'K', 0x03, 0x04}) {
		return "", errors.New("镜像返回的不是有效 APK 文件")
	}

	part := filepath.Join(dir, asset+".part")
	f, err := os.Create(part)
	if err != nil {
		return "", err
	}
	h := sha256.New()
	w := &progressWriter{total: resp.ContentLength, report: progress}
	mw := io.MultiWriter(f, h, w)
	if _, err = mw.Write(magic[:]); err == nil {
		_, err = io.Copy(mw, resp.Body)
	}
	if cerr := f.Close(); err == nil {
		err = cerr
	}
	if err != nil {
		_ = os.Remove(part)
		return "", fmt.Errorf("下载中断：%w", err)
	}
	if sum != "" && !strings.EqualFold(hex.EncodeToString(h.Sum(nil)), sum) {
		_ = os.Remove(part)
		return "", errors.New("安装包校验失败（SHA-256 不符）")
	}
	final := filepath.Join(dir, asset)
	if err := os.Rename(part, final); err != nil {
		_ = os.Remove(part)
		return "", err
	}
	return final, nil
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
