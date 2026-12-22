package core

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

// versaGitHubRepo is where Versa Android phone APKs are published.
// Tests can swap versaGitHubAPIBase and versaGitHubWebBase to a local httptest server.
var (
	versaGitHubRepo    = "Liuyu0320/Versa"
	versaGitHubAPIBase = "https://api.github.com"
	versaGitHubWebBase = "https://github.com"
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

type mobileUpdatePlan struct {
	latest string
	notes  string
	asset  string
	sums   map[string]string // asset name -> optional sha256 hex ("" if release has no SHA256SUMS)
	urls   map[string]string // asset name -> direct download URL
}

// checkMobileGitHubUpdate checks Liuyu0320/Versa GitHub Releases (both stable
// releases and android-latest prerelease) for the newest Android phone APK.
// If api.github.com is rate-limited (HTTP 403/429 on shared proxy IPs), it
// automatically falls back to rate-limit-free github.com web endpoints.
func checkMobileGitHubUpdate(ctx context.Context, currentVersion string, abis []string) (mobileUpdatePlan, error) {
	if plan, err := checkMobileGitHubAPI(ctx, currentVersion, abis); err == nil {
		return plan, nil
	} else {
		// Fallback to rate-limit-free GitHub web endpoints.
		if webPlan, webErr := checkMobileGitHubWeb(ctx, currentVersion, abis); webErr == nil {
			return webPlan, nil
		}
		return mobileUpdatePlan{}, err
	}
}

func checkMobileGitHubAPI(ctx context.Context, currentVersion string, abis []string) (mobileUpdatePlan, error) {
	apiURL := strings.TrimRight(versaGitHubAPIBase, "/") + "/repos/" + versaGitHubRepo + "/releases?per_page=10"
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, apiURL, nil)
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

		// Determine version: prefer version embedded in versa-android-<ver>-*.apk,
		// else fall back to release tag (e.g. v1.0.4) if the release contains any APK.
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

	// Best-effort fetch of SHA256SUMS for integrity verification when published alongside APKs.
	if bestSumsURL != "" {
		sctx, cancel := context.WithTimeout(ctx, 8*time.Second)
		if sresp, err := directUpdateGet(sctx, bestSumsURL, currentVersion); err == nil {
			parsed := parseSums(sresp.Body)
			sresp.Body.Close()
			for k, h := range parsed {
				best.sums[k] = h
			}
		}
		cancel()
	}

	return best, nil
}

// checkMobileGitHubWeb uses public GitHub web URLs (zero REST API rate limit)
// to check both `android-latest/SHA256SUMS` and `/releases/latest` tag redirect.
func checkMobileGitHubWeb(ctx context.Context, currentVersion string, abis []string) (mobileUpdatePlan, error) {
	webBase := strings.TrimRight(versaGitHubWebBase, "/")
	var candidates []mobileUpdatePlan

	// Candidate 1: android-latest pre-release SHA256SUMS
	if plan, err := fetchGitHubTagSums(ctx, webBase, "android-latest", currentVersion, abis); err == nil {
		candidates = append(candidates, plan)
	}

	// Candidate 2: latest stable release tag via 302 redirect on /releases/latest
	if tag, err := resolveGitHubLatestTag(ctx, webBase, currentVersion); err == nil && tag != "" {
		if plan, err := fetchGitHubTagSums(ctx, webBase, tag, currentVersion, abis); err == nil {
			candidates = append(candidates, plan)
		} else if _, ok := parseVersion(tag); ok {
			ver := strings.TrimPrefix(strings.TrimPrefix(tag, "v"), "V")
			ver, _, _ = strings.Cut(ver, "-")
			// Probe standard ABI APK names directly via HEAD if user didn't upload SHA256SUMS.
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

func fetchGitHubTagSums(ctx context.Context, webBase, tag, currentVersion string, abis []string) (mobileUpdatePlan, error) {
	sumsURL := fmt.Sprintf("%s/%s/releases/download/%s/SHA256SUMS", webBase, versaGitHubRepo, url.PathEscape(tag))
	resp, err := directUpdateGet(ctx, sumsURL, currentVersion)
	if err != nil {
		return mobileUpdatePlan{}, err
	}
	sums := parseSums(resp.Body)
	resp.Body.Close()

	ver := latestAPKVersion(sums, "versa-android-")
	if ver == "" {
		return mobileUpdatePlan{}, errors.New("SHA256SUMS 中没有手机版 APK")
	}
	asset := pickMobileGitHubAPK(sums, ver, abis)
	if asset == "" {
		return mobileUpdatePlan{}, errors.New("没有匹配当前手机架构的安装包")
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

func resolveGitHubLatestTag(ctx context.Context, webBase, currentVersion string) (string, error) {
	noRedir := &http.Client{
		Timeout:   10 * time.Second,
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
	hctx, cancel := context.WithTimeout(ctx, 8*time.Second)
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

// pickMobileGitHubAPK selects the best Android APK from a GitHub Release:
// first exact `versa-android-<ver>-<abi>.apk` / `universal.apk`, then any
// ABI-matching APK, then any `.apk` uploaded by the user.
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
