package app

import (
	"archive/zip"
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"time"

	mygonetproxy "github.com/egoist/mygo/netproxy"
	"douyin/internal/netproxy"
)

const versaGitHubRepo = "Liuyu0320/Versa"

type ghReleaseAsset struct {
	Name               string `json:"name"`
	BrowserDownloadURL string `json:"browser_download_url"`
	Size               int64  `json:"size"`
}

type ghReleasePayload struct {
	TagName string           `json:"tag_name"`
	Name    string           `json:"name"`
	Body    string           `json:"body"`
	Draft   bool             `json:"draft"`
	Assets  []ghReleaseAsset `json:"assets"`
}

// cleanupStaleExecutable removes any leftover *.old binary from a previous
// silent background self-update.
func cleanupStaleExecutable() {
	exe, err := os.Executable()
	if err != nil || exe == "" {
		return
	}
	_ = os.Remove(exe + ".old")
	_ = os.Remove(exe + ".new")
}

// checkGitHubRelease queries GitHub Releases for Liuyu0320/Versa and returns a
// *release if a newer version with a matching binary asset is published.
// If api.github.com is rate-limited (HTTP 403/429 on shared proxy IPs), it
// automatically falls back to github.com/.../releases/latest web redirect
// (which has zero API rate limit).
func checkGitHubRelease(ctx context.Context, currentVersion string) (*release, error) {
	cli := &http.Client{
		Timeout:   15 * time.Second,
		Transport: netproxy.WithReleaseMirror(mygonetproxy.Transport().Clone()),
	}
	r, err := checkGitHubReleaseAPI(ctx, cli, currentVersion)
	if err == nil {
		return r, nil
	}
	// Fallback to web redirect check (immune to GitHub REST API rate limits).
	if webRel, webErr := checkGitHubReleaseWeb(ctx, cli, currentVersion); webErr == nil {
		return webRel, nil
	}
	return nil, err
}

func checkGitHubReleaseAPI(ctx context.Context, cli *http.Client, currentVersion string) (*release, error) {
	apiURL := "https://api.github.com/repos/" + versaGitHubRepo + "/releases/latest"
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, apiURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Accept", "application/vnd.github+json")
	req.Header.Set("User-Agent", "Versa-Updater/"+currentVersion)

	resp, err := cli.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode == http.StatusNotFound {
		return nil, nil // repo has no published release yet
	}
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("GitHub Release HTTP %d", resp.StatusCode)
	}
	var payload ghReleasePayload
	if err := json.NewDecoder(io.LimitReader(resp.Body, 2<<20)).Decode(&payload); err != nil {
		return nil, err
	}
	if payload.Draft || strings.TrimSpace(payload.TagName) == "" {
		return nil, nil
	}
	remoteVer := strings.TrimPrefix(strings.TrimSpace(payload.TagName), "v")
	remoteVer = strings.TrimPrefix(remoteVer, "V")
	if compareSemver(remoteVer, currentVersion) <= 0 {
		return nil, nil
	}
	asset, ok := pickGitHubReleaseAsset(payload.Assets, runtime.GOOS, runtime.GOARCH)
	if !ok {
		return nil, nil
	}
	notes := strings.TrimSpace(payload.Body)
	if notes == "" {
		notes = strings.TrimSpace(payload.Name)
	}
	return &release{
		Version: remoteVer,
		Notes:   notes,
		install: func(dlCtx context.Context, progress func(done, total int64)) error {
			return silentInstallGitHubAsset(dlCtx, asset, progress)
		},
	}, nil
}

// checkGitHubReleaseWeb follows the public /releases/latest redirect (which has
// no GitHub API rate limit) to discover the latest tag and download Versa.exe.
func checkGitHubReleaseWeb(ctx context.Context, baseCli *http.Client, currentVersion string) (*release, error) {
	noRedir := &http.Client{
		Timeout:   12 * time.Second,
		Transport: baseCli.Transport,
		CheckRedirect: func(*http.Request, []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodHead, "https://github.com/"+versaGitHubRepo+"/releases/latest", nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "Versa-Updater/"+currentVersion)
	resp, err := noRedir.Do(req)
	if err != nil {
		return nil, err
	}
	_ = resp.Body.Close()
	loc := strings.TrimSpace(resp.Header.Get("Location"))
	idx := strings.LastIndex(loc, "/releases/tag/")
	if idx < 0 {
		return nil, fmt.Errorf("未找到最新 Release 标签")
	}
	tag := strings.TrimSpace(loc[idx+len("/releases/tag/"):])
	remoteVer := strings.TrimPrefix(strings.TrimPrefix(tag, "v"), "V")
	if remoteVer == "" || compareSemver(remoteVer, currentVersion) <= 0 {
		return nil, nil
	}
	if runtime.GOOS != "windows" {
		return nil, nil
	}
	asset := ghReleaseAsset{
		Name:               "Versa.exe",
		BrowserDownloadURL: fmt.Sprintf("https://github.com/%s/releases/download/%s/Versa.exe", versaGitHubRepo, tag),
	}
	return &release{
		Version: remoteVer,
		Notes:   fmt.Sprintf("- 发现新版本 %s，点击更新后将在后台静默下载并完成替换", tag),
		install: func(dlCtx context.Context, progress func(done, total int64)) error {
			return silentInstallGitHubAsset(dlCtx, asset, progress)
		},
	}, nil
}

// pickGitHubReleaseAsset selects the best downloadable asset for goos/goarch
// (preferring direct Versa .exe on Windows, then .zip archives).
func pickGitHubReleaseAsset(assets []ghReleaseAsset, goos, goarch string) (ghReleaseAsset, bool) {
	if goos == "windows" {
		// 1. Prefer direct .exe matching versa / goarch
		for _, a := range assets {
			low := strings.ToLower(a.Name)
			if strings.HasSuffix(low, ".exe") && strings.Contains(low, "versa") && (!strings.Contains(low, "arm64") || goarch == "arm64") {
				return a, true
			}
		}
		// 2. Any .exe asset
		for _, a := range assets {
			if strings.HasSuffix(strings.ToLower(a.Name), ".exe") {
				return a, true
			}
		}
		// 3. Any Windows .zip archive
		for _, a := range assets {
			low := strings.ToLower(a.Name)
			if strings.HasSuffix(low, ".zip") && (strings.Contains(low, "win") || strings.Contains(low, "versa") || strings.Contains(low, goarch)) {
				return a, true
			}
		}
	}
	return ghReleaseAsset{}, false
}

// compareSemver compares two version strings (e.g. "1.2.0" vs "1.1.9").
// Returns >0 if remote > local, 0 if equal, <0 if remote < local.
func compareSemver(remote, local string) int {
	parse := func(v string) [3]int {
		v = strings.TrimSpace(v)
		v = strings.TrimPrefix(v, "v")
		v = strings.TrimPrefix(v, "V")
		if idx := strings.IndexAny(v, "-+"); idx >= 0 {
			v = v[:idx]
		}
		parts := strings.Split(v, ".")
		var out [3]int
		for i := 0; i < len(parts) && i < 3; i++ {
			out[i], _ = strconv.Atoi(parts[i])
		}
		return out
	}
	a, b := parse(remote), parse(local)
	for i := 0; i < 3; i++ {
		if a[i] != b[i] {
			return a[i] - b[i]
		}
	}
	return 0
}

// silentInstallGitHubAsset downloads asset (with GitHub mirror fallback),
// validates the executable payload, and atomically replaces the running binary
// in place so the next launch (or immediate relaunch) runs the new version.
func silentInstallGitHubAsset(ctx context.Context, asset ghReleaseAsset, progress func(done, total int64)) error {
	exePath, err := os.Executable()
	if err != nil || exePath == "" {
		return fmt.Errorf("无法定位当前程序路径：%w", err)
	}
	if real, err := filepath.EvalSymlinks(exePath); err == nil && real != "" {
		exePath = real
	}

	urls := []string{
		asset.BrowserDownloadURL,
		"https://gh-proxy.com/" + asset.BrowserDownloadURL,
		"https://mirror.ghproxy.com/" + asset.BrowserDownloadURL,
	}
	cli := &http.Client{
		Transport: netproxy.WithReleaseMirror(mygonetproxy.Transport().Clone()),
	}

	var data []byte
	var lastErr error
	for _, dlURL := range urls {
		b, err := downloadWithProgress(ctx, cli, dlURL, asset.Size, progress)
		if err == nil && len(b) > 1<<20 {
			data = b
			lastErr = nil
			break
		}
		if err != nil {
			lastErr = err
		} else {
			lastErr = fmt.Errorf("下载文件异常过小（%d bytes）", len(b))
		}
	}
	if lastErr != nil {
		return lastErr
	}

	exeBytes := data
	if strings.HasSuffix(strings.ToLower(asset.Name), ".zip") {
		extracted, err := extractExeFromZip(data)
		if err != nil {
			return err
		}
		exeBytes = extracted
	}

	// Basic PE header verification on Windows ("MZ").
	if runtime.GOOS == "windows" && (len(exeBytes) < 1<<20 || exeBytes[0] != 'M' || exeBytes[1] != 'Z') {
		return fmt.Errorf("下载的更新文件校验失败（非有效 Windows 可执行文件）")
	}

	newPath := exePath + ".new"
	oldPath := exePath + ".old"
	if err := os.WriteFile(newPath, exeBytes, 0o755); err != nil {
		return fmt.Errorf("写入新版本文件失败：%w", err)
	}
	_ = os.Remove(oldPath)
	if err := os.Rename(exePath, oldPath); err != nil {
		_ = os.Remove(newPath)
		return fmt.Errorf("替换当前程序失败：%w", err)
	}
	if err := os.Rename(newPath, exePath); err != nil {
		// Rollback if final rename fails.
		_ = os.Rename(oldPath, exePath)
		return fmt.Errorf("应用新版本失败：%w", err)
	}
	if progress != nil {
		progress(100, 100)
	}
	return nil
}

func downloadWithProgress(ctx context.Context, cli *http.Client, dlURL string, hintTotal int64, progress func(done, total int64)) ([]byte, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, dlURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "Versa-Updater/"+BuildVersion)
	resp, err := cli.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	total := resp.ContentLength
	if total <= 0 {
		total = hintTotal
	}
	var buf bytes.Buffer
	tmp := make([]byte, 64*1024)
	var done int64
	for {
		n, rErr := resp.Body.Read(tmp)
		if n > 0 {
			buf.Write(tmp[:n])
			done += int64(n)
			if progress != nil && total > 0 {
				progress(done, total)
			}
		}
		if rErr == io.EOF {
			break
		}
		if rErr != nil {
			return nil, rErr
		}
	}
	return buf.Bytes(), nil
}

func extractExeFromZip(zipData []byte) ([]byte, error) {
	zr, err := zip.NewReader(bytes.NewReader(zipData), int64(len(zipData)))
	if err != nil {
		return nil, fmt.Errorf("更新压缩包损坏：%w", err)
	}
	for _, f := range zr.File {
		if strings.HasSuffix(strings.ToLower(f.Name), ".exe") {
			rc, err := f.Open()
			if err != nil {
				return nil, err
			}
			b, rErr := io.ReadAll(rc)
			_ = rc.Close()
			if rErr != nil {
				return nil, rErr
			}
			return b, nil
		}
	}
	return nil, fmt.Errorf("更新压缩包中未找到 .exe 可执行文件")
}
