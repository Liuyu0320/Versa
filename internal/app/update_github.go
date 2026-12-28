package app

import (
	"archive/zip"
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
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"

	mygonetproxy "github.com/egoist/mygo/netproxy"
	"douyin/internal/netproxy"
)

const versaGitHubRepo = "Liuyu0320/Versa"

// desktopDefaultMirrors are domestic GitHub Release acceleration proxies used
// automatically for China-mainland users without VPN. Superseded dynamically by
// the auto-rotated "mirrors" array in releases/desktop.json.
var desktopDefaultMirrors = []string{
	"https://edgeone.gh-proxy.org/",
	"https://gh-proxy.com/",
	"https://gh-proxy.org/",
	"https://hk.gh-proxy.com/",
	"https://ghproxy.cn/",
	"https://wget.la/",
	"https://ghproxy.net/",
	"https://gh.ddlc.top/",
}

// desktopManifestURLs are raced concurrently so mainland desktop users get
// update metadata in ~1-2s without requiring a proxy.
var desktopManifestURLs = []string{
	"https://ghproxy.cn/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/desktop.json",
	"https://wget.la/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/desktop.json",
	"https://edgeone.gh-proxy.org/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/desktop.json",
	"https://gh-proxy.com/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/desktop.json",
	"https://ghproxy.net/https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/desktop.json",
	"https://jsd.onmicrosoft.cn/gh/Liuyu0320/Versa@main/releases/desktop.json",
	"https://fastly.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/desktop.json",
	"https://cdn.jsdelivr.net/gh/Liuyu0320/Versa@main/releases/desktop.json",
	"https://raw.githubusercontent.com/Liuyu0320/Versa/main/releases/desktop.json",
}

type desktopManifestAsset struct {
	SHA256 string `json:"sha256"`
	Size   int64  `json:"size"`
	URL    string `json:"url"`
}

type desktopManifestPayload struct {
	Version string                          `json:"version"`
	Tag     string                          `json:"tag"`
	Notes   string                          `json:"notes"`
	Mirrors []string                        `json:"mirrors"`
	Assets  map[string]desktopManifestAsset `json:"assets"`
}

type ghReleaseAsset struct {
	Name               string `json:"name"`
	BrowserDownloadURL string `json:"browser_download_url"`
	Size               int64  `json:"size"`
	SHA256             string `json:"-"`
	Mirrors            []string `json:"-"`
}

type ghReleasePayload struct {
	TagName string           `json:"tag_name"`
	Name    string           `json:"name"`
	Body    string           `json:"body"`
	Draft   bool             `json:"draft"`
	Assets  []ghReleaseAsset `json:"assets"`
}

// cleanupStaleExecutable removes any leftover *.old/.new/.part binary from a
// previous silent background self-update.
func cleanupStaleExecutable() {
	exe, err := os.Executable()
	if err != nil || exe == "" {
		return
	}
	_ = os.Remove(exe + ".old")
	_ = os.Remove(exe + ".new")
	_ = os.Remove(exe + ".part")
}

// checkGitHubRelease queries updates for Liuyu0320/Versa using the same
// multi-channel China-mainland-friendly strategy as Android mobile:
//  1. Concurrent CDN manifest race (releases/desktop.json + hot-rotated mirrors).
//  2. GitHub Releases REST API fallback.
//  3. Rate-limit-free GitHub Web /releases/latest redirect fallback.
func checkGitHubRelease(ctx context.Context, currentVersion string) (*release, error) {
	cli := &http.Client{
		Timeout:   15 * time.Second,
		Transport: netproxy.WithReleaseMirror(mygonetproxy.Transport().Clone()),
	}

	// Channel 1: fast concurrent CDN manifest race.
	if rel, checkedOK := checkDesktopCDNManifest(ctx, cli, currentVersion); checkedOK {
		if rel != nil {
			return rel, nil
		}
		// Manifest says up-to-date; do a brief 4s API check in case a manual release was just pushed.
		fbCtx, cancel := context.WithTimeout(ctx, 4*time.Second)
		defer cancel()
		if apiRel, err := checkGitHubReleaseAPI(fbCtx, cli, currentVersion); err == nil && apiRel != nil {
			return apiRel, nil
		}
		return nil, nil
	}

	// Channel 2: GitHub Releases REST API.
	r, err := checkGitHubReleaseAPI(ctx, cli, currentVersion)
	if err == nil {
		return r, nil
	}
	// Channel 3: Web redirect check (immune to GitHub REST API rate limits).
	if webRel, webErr := checkGitHubReleaseWeb(ctx, cli, currentVersion); webErr == nil {
		return webRel, nil
	}
	return nil, err
}

func checkDesktopCDNManifest(ctx context.Context, cli *http.Client, currentVersion string) (*release, bool) {
	urls := make([]string, 0, len(desktopManifestURLs))
	for _, u := range desktopManifestURLs {
		if s := strings.TrimSpace(u); s != "" {
			urls = append(urls, s)
		}
	}
	if len(urls) == 0 {
		return nil, false
	}

	raceCtx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()

	type res struct {
		payload desktopManifestPayload
		ok      bool
	}
	ch := make(chan res, len(urls))
	var wg sync.WaitGroup
	for _, rawURL := range urls {
		wg.Add(1)
		go func(target string) {
			defer wg.Done()
			req, err := http.NewRequestWithContext(raceCtx, http.MethodGet, target, nil)
			if err != nil {
				ch <- res{}
				return
			}
			req.Header.Set("User-Agent", "Versa-Updater/"+currentVersion)
			resp, err := cli.Do(req)
			if err != nil {
				ch <- res{}
				return
			}
			defer resp.Body.Close()
			if resp.StatusCode != http.StatusOK {
				ch <- res{}
				return
			}
			var p desktopManifestPayload
			if err := json.NewDecoder(io.LimitReader(resp.Body, 1<<20)).Decode(&p); err != nil {
				ch <- res{}
				return
			}
			ver := strings.TrimPrefix(strings.TrimPrefix(strings.TrimSpace(p.Version), "v"), "V")
			if ver == "" || len(p.Assets) == 0 {
				ch <- res{}
				return
			}
			p.Version = ver
			ch <- res{payload: p, ok: true}
		}(rawURL)
	}
	go func() {
		wg.Wait()
		close(ch)
	}()

	for r := range ch {
		if !r.ok {
			continue
		}
		cancel()
		p := r.payload
		if compareSemver(p.Version, currentVersion) <= 0 {
			return nil, true
		}
		assets := make([]ghReleaseAsset, 0, len(p.Assets))
		for name, info := range p.Assets {
			u := strings.TrimSpace(info.URL)
			if u == "" && p.Tag != "" {
				u = fmt.Sprintf("https://github.com/%s/releases/download/%s/%s", versaGitHubRepo, url.PathEscape(p.Tag), name)
			}
			assets = append(assets, ghReleaseAsset{
				Name:               name,
				BrowserDownloadURL: u,
				Size:               info.Size,
				SHA256:             strings.ToLower(strings.TrimSpace(info.SHA256)),
				Mirrors:            p.Mirrors,
			})
		}
		asset, ok := pickGitHubReleaseAsset(assets, runtime.GOOS, runtime.GOARCH)
		if !ok {
			return nil, true
		}
		notes := strings.TrimSpace(p.Notes)
		if notes == "" {
			notes = fmt.Sprintf("Versa v%s 已发布，正在后台静默更新。", p.Version)
		}
		return &release{
			Version: p.Version,
			Notes:   notes,
			install: func(dlCtx context.Context, progress func(done, total int64)) error {
				return silentInstallGitHubAsset(dlCtx, asset, progress)
			},
		}, true
	}
	return nil, false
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
		Notes:   fmt.Sprintf("- 发现新版本 %s，正在后台静默下载并完成替换", tag),
		install: func(dlCtx context.Context, progress func(done, total int64)) error {
			return silentInstallGitHubAsset(dlCtx, asset, progress)
		},
	}, nil
}

// pickGitHubReleaseAsset selects the best downloadable asset for goos/goarch
// (preferring direct Versa .exe on Windows, then .zip archives).
func pickGitHubReleaseAsset(assets []ghReleaseAsset, goos, goarch string) (ghReleaseAsset, bool) {
	if goos == "windows" {
		for _, a := range assets {
			low := strings.ToLower(a.Name)
			if strings.HasSuffix(low, ".exe") && strings.Contains(low, "versa") && (!strings.Contains(low, "arm64") || goarch == "arm64") {
				return a, true
			}
		}
		for _, a := range assets {
			if strings.HasSuffix(strings.ToLower(a.Name), ".exe") {
				return a, true
			}
		}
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

func desktopDownloadCandidates(asset ghReleaseAsset) []string {
	direct := strings.TrimSpace(asset.BrowserDownloadURL)
	if direct == "" {
		return nil
	}
	// Only use third-party mirrors when SHA-256 checksum is available so tampered
	// payloads are always rejected, matching Android OTA security policy.
	if strings.TrimSpace(asset.SHA256) == "" {
		return []string{direct}
	}
	seen := map[string]bool{}
	var mirrors []string
	for _, raw := range append(append([]string(nil), asset.Mirrors...), desktopDefaultMirrors...) {
		s := strings.TrimSpace(raw)
		if s == "" || (!strings.HasPrefix(s, "https://") && !strings.HasPrefix(s, "http://")) {
			continue
		}
		if !strings.HasSuffix(s, "/") {
			s += "/"
		}
		if !seen[s] {
			seen[s] = true
			mirrors = append(mirrors, s)
		}
	}
	out := make([]string, 0, len(mirrors)+1)
	for _, m := range mirrors {
		out = append(out, m+direct)
	}
	out = append(out, direct)
	return out
}

// silentInstallGitHubAsset downloads asset using multi-mirror failover with
// Range resume, stall/crawl protection, magic-byte check, and SHA-256
// verification, then atomically replaces the running binary in place.
func silentInstallGitHubAsset(ctx context.Context, asset ghReleaseAsset, progress func(done, total int64)) error {
	exePath, err := os.Executable()
	if err != nil || exePath == "" {
		return fmt.Errorf("无法定位当前程序路径：%w", err)
	}
	if real, err := filepath.EvalSymlinks(exePath); err == nil && real != "" {
		exePath = real
	}

	urls := desktopDownloadCandidates(asset)
	if len(urls) == 0 {
		return errors.New("缺少更新下载地址")
	}
	cli := &http.Client{
		Transport: netproxy.WithReleaseMirror(mygonetproxy.Transport().Clone()),
	}

	partPath := exePath + ".part"
	defer os.Remove(partPath)

	isZip := strings.HasSuffix(strings.ToLower(asset.Name), ".zip")
	var lastErr error
	downloaded := false
	for i, dlURL := range urls {
		hasBackup := i < len(urls)-1
		if err := downloadFileWithResume(ctx, cli, partPath, dlURL, asset.Size, asset.SHA256, isZip, hasBackup, progress); err == nil {
			downloaded = true
			lastErr = nil
			break
		} else {
			lastErr = err
		}
	}
	if !downloaded {
		return lastErr
	}

	data, err := os.ReadFile(partPath)
	if err != nil {
		return fmt.Errorf("读取更新文件失败：%w", err)
	}
	exeBytes := data
	if isZip {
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
		_ = os.Rename(oldPath, exePath)
		return fmt.Errorf("应用新版本失败：%w", err)
	}
	if progress != nil {
		progress(100, 100)
	}
	return nil
}

func downloadFileWithResume(ctx context.Context, cli *http.Client, partPath, dlURL string, hintTotal int64, wantSHA string, isZip, hasBackup bool, progress func(done, total int64)) error {
	var offset int64
	if st, err := os.Stat(partPath); err == nil && st.Size() >= 4 {
		offset = st.Size()
	} else {
		_ = os.Remove(partPath)
	}

	reqCtx, cancelReq := context.WithCancel(ctx)
	defer cancelReq()

	req, err := http.NewRequestWithContext(reqCtx, http.MethodGet, dlURL, nil)
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", "Versa-Updater/"+BuildVersion)
	if offset > 0 {
		req.Header.Set("Range", fmt.Sprintf("bytes=%d-", offset))
	}

	hdrTimer := time.AfterFunc(15*time.Second, cancelReq)
	resp, err := cli.Do(req)
	hdrTimer.Stop()
	if err != nil {
		return err
	}
	defer resp.Body.Close()

	resumed := false
	total := hintTotal
	switch resp.StatusCode {
	case http.StatusPartialContent:
		if offset > 0 && strings.HasPrefix(strings.ToLower(strings.TrimSpace(resp.Header.Get("Content-Range"))), fmt.Sprintf("bytes %d-", offset)) {
			resumed = true
			if resp.ContentLength > 0 {
				total = offset + resp.ContentLength
			}
		} else {
			return errors.New("镜像返回的断点续传范围无效")
		}
	case http.StatusOK:
		offset = 0
		if resp.ContentLength > 0 {
			total = resp.ContentLength
		}
	case http.StatusRequestedRangeNotSatisfiable:
		_ = os.Remove(partPath)
		return fmt.Errorf("HTTP %d", resp.StatusCode)
	default:
		return fmt.Errorf("HTTP %d", resp.StatusCode)
	}

	var f *os.File
	if resumed {
		f, err = os.OpenFile(partPath, os.O_WRONLY|os.O_APPEND, 0o644)
		if err != nil {
			return err
		}
	} else {
		var magic [4]byte
		n, rerr := io.ReadFull(resp.Body, magic[:])
		if rerr != nil || n < 4 {
			return errors.New("下载流异常中断")
		}
		if isZip && !bytes.Equal(magic[:], []byte{'P', 'K', 0x03, 0x04}) {
			return errors.New("镜像返回的不是有效 ZIP 更新包")
		}
		if !isZip && runtime.GOOS == "windows" && (magic[0] != 'M' || magic[1] != 'Z') {
			return errors.New("镜像返回的不是有效 Windows 可执行文件")
		}
		f, err = os.Create(partPath)
		if err != nil {
			return err
		}
		if _, err = f.Write(magic[:]); err != nil {
			_ = f.Close()
			_ = os.Remove(partPath)
			return err
		}
		offset = 4
	}

	buf := make([]byte, 64*1024)
	startedAt := time.Now()
	var sessionBytes int64
	stallTimer := time.AfterFunc(20*time.Second, cancelReq)
	defer stallTimer.Stop()

	var copyErr error
	for {
		n, rerr := resp.Body.Read(buf)
		if n > 0 {
			stallTimer.Reset(20 * time.Second)
			if _, werr := f.Write(buf[:n]); werr != nil {
				copyErr = werr
				break
			}
			offset += int64(n)
			sessionBytes += int64(n)
			if progress != nil && total > 0 {
				progress(offset, total)
			}
			if hasBackup {
				elapsed := time.Since(startedAt)
				if elapsed >= 12*time.Second && sessionBytes < int64(25*1024)*int64(elapsed/time.Second) {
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
		if offset < 64*1024 {
			_ = os.Remove(partPath)
		}
		return copyErr
	}
	if offset < 1<<20 {
		_ = os.Remove(partPath)
		return fmt.Errorf("下载文件异常过小（%d bytes）", offset)
	}
	if wantSHA != "" {
		rf, err := os.Open(partPath)
		if err != nil {
			return err
		}
		h := sha256.New()
		_, herr := io.Copy(h, rf)
		_ = rf.Close()
		if herr != nil {
			_ = os.Remove(partPath)
			return herr
		}
		if !strings.EqualFold(hex.EncodeToString(h.Sum(nil)), wantSHA) {
			_ = os.Remove(partPath)
			return errors.New("更新包校验失败（SHA-256 不符）")
		}
	}
	return nil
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
