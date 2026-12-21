package netproxy

import (
	"archive/zip"
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"
)

const mihomoVersion = "v1.19.35"

// mihomoDownloadURLs returns official release URLs plus mainland-accessible
// mirrors so users can bootstrap the core before a proxy is running.
func mihomoDownloadURLs() []string {
	asset := "mihomo-windows-amd64-compatible-" + mihomoVersion + ".zip"
	if runtime.GOOS == "windows" && runtime.GOARCH == "arm64" {
		asset = "mihomo-windows-arm64-" + mihomoVersion + ".zip"
	}
	official := "https://github.com/MetaCubeX/mihomo/releases/download/" + mihomoVersion + "/" + asset
	return []string{
		official,
		"https://gh-proxy.com/" + official,
		"https://mirror.ghproxy.com/" + official,
	}
}

// MihomoNode describes a single proxy node reported by the local Mihomo core.
type MihomoNode struct {
	Name    string
	Type    string
	DelayMs int // <=0 means untested or timeout
}

// MihomoStatus describes a running managed Mihomo proxy core instance.
type MihomoStatus struct {
	ProxyURL   string // e.g. http://127.0.0.1:23456
	CtrlURL    string // e.g. http://127.0.0.1:23457
	ActiveNode string
	DelayMs    int
	NodeCount  int
	Nodes      []MihomoNode
}

// MihomoManager owns the lifecycle of a silent, app-managed Mihomo (Clash Meta)
// proxy core process. It binds only localhost ports and never touches the OS
// system proxy.
type MihomoManager struct {
	mu      sync.Mutex
	cmd     *exec.Cmd
	status  *MihomoStatus
	lastErr string
}

// EnsureMihomoCore verifies that mihomo exists in dir, downloading and
// extracting the official release binary if needed.
func EnsureMihomoCore(ctx context.Context, dir string, onStatus func(string)) (string, error) {
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return "", fmt.Errorf("创建代理内核目录失败：%w", err)
	}
	binPath := filepath.Join(dir, mihomoBinaryName)
	if st, err := os.Stat(binPath); err == nil && st.Size() > 1<<20 {
		return binPath, nil
	}
	if runtime.GOOS != "windows" {
		return "", fmt.Errorf("请先安装 mihomo 内核到 %s", binPath)
	}

	urls := mihomoDownloadURLs()
	var lastErr error
	for idx, dlURL := range urls {
		prefix := "正在下载 Mihomo 代理内核"
		if idx > 0 {
			prefix = fmt.Sprintf("正在通过镜像 %d 下载 Mihomo 代理内核", idx)
		}
		if onStatus != nil {
			onStatus(prefix + "（约 22 MB）…")
		}
		if err := downloadAndExtractMihomoZip(ctx, dlURL, binPath, prefix, onStatus); err == nil {
			return binPath, nil
		} else {
			lastErr = err
		}
	}
	return "", fmt.Errorf("下载 Mihomo 代理内核失败：%w", lastErr)
}

func downloadAndExtractMihomoZip(ctx context.Context, dlURL, destPath, prefix string, onStatus func(string)) error {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, dlURL, nil)
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", "Versa-Mihomo-Bootstrap/1.0")
	cli := &http.Client{Timeout: 120 * time.Second}
	resp, err := cli.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	total := resp.ContentLength
	var buf bytes.Buffer
	tmp := make([]byte, 64*1024)
	var done int64
	lastPct := -1
	for {
		n, rErr := resp.Body.Read(tmp)
		if n > 0 {
			if done+int64(n) > 80<<20 {
				return fmt.Errorf("内核文件超出大小限制")
			}
			buf.Write(tmp[:n])
			done += int64(n)
			if onStatus != nil && total > 0 {
				if pct := int(done * 100 / total); pct != lastPct && (pct-lastPct >= 2 || pct == 100) {
					lastPct = pct
					onStatus(fmt.Sprintf("%s（%d%%）…", prefix, pct))
				}
			}
		}
		if rErr == io.EOF {
			break
		}
		if rErr != nil {
			return rErr
		}
	}
	zipData := buf.Bytes()
	zr, err := zip.NewReader(bytes.NewReader(zipData), int64(len(zipData)))
	if err != nil {
		return fmt.Errorf("内核压缩包损坏：%w", err)
	}
	for _, f := range zr.File {
		if strings.HasSuffix(strings.ToLower(f.Name), ".exe") {
			rc, err := f.Open()
			if err != nil {
				return err
			}
			tmpPath := destPath + ".tmp"
			out, err := os.OpenFile(tmpPath, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o755)
			if err != nil {
				rc.Close()
				return err
			}
			_, copyErr := io.Copy(out, rc)
			closeErr := out.Close()
			rc.Close()
			if copyErr != nil {
				_ = os.Remove(tmpPath)
				return copyErr
			}
			if closeErr != nil {
				_ = os.Remove(tmpPath)
				return closeErr
			}
			if err := os.Rename(tmpPath, destPath); err != nil {
				_ = os.Remove(tmpPath)
				return err
			}
			return nil
		}
	}
	return fmt.Errorf("内核压缩包中未找到可执行文件")
}

// BuildMihomoConfigYAML generates a minimal, self-contained Mihomo config that
// loads subURL via proxy-providers (natively supporting Clash YAML, Base64,
// VMess, VLESS, Trojan, SS, Hysteria2, TUIC) and auto-selects the lowest
// latency node via url-test.
func BuildMihomoConfigYAML(mixedPort, ctrlPort int, subURL string) string {
	quotedURL := strconv.Quote(strings.TrimSpace(subURL))
	return fmt.Sprintf(`mixed-port: %d
allow-lan: false
bind-address: 127.0.0.1
mode: rule
log-level: warning
ipv6: false
external-controller: 127.0.0.1:%d
proxy-providers:
  sub:
    type: http
    url: %s
    path: ./sub.yaml
    interval: 3600
    health-check:
      enable: true
      url: https://www.gstatic.com/generate_204
      interval: 300
proxy-groups:
  - name: VERSA-SELECT
    type: select
    proxies:
      - VERSA-AUTO
    use:
      - sub
  - name: VERSA-AUTO
    type: url-test
    use:
      - sub
    url: https://www.gstatic.com/generate_204
    interval: 300
    tolerance: 50
rules:
  - MATCH,VERSA-SELECT
`, mixedPort, ctrlPort, quotedURL)
}

func pickFreeLocalPort() (int, error) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	defer ln.Close()
	addr, ok := ln.Addr().(*net.TCPAddr)
	if !ok || addr.Port <= 0 {
		return 0, fmt.Errorf("无法分配本地端口")
	}
	return addr.Port, nil
}

// Start ensures the Mihomo core binary is present, writes config.yaml +
// pre-fetched sub.yaml into dir, launches Mihomo silently, waits for the mixed
// proxy port to accept connections, and queries the auto-selected best node.
func (m *MihomoManager) Start(ctx context.Context, dir, subURL, rawSub string, onStatus func(string)) (*MihomoStatus, error) {
	binPath, err := EnsureMihomoCore(ctx, dir, onStatus)
	if err != nil {
		return nil, err
	}
	if onStatus != nil {
		onStatus("正在启动内置 Mihomo 代理内核并测速…")
	}

	mixedPort, err := pickFreeLocalPort()
	if err != nil {
		return nil, err
	}
	ctrlPort, err := pickFreeLocalPort()
	if err != nil {
		return nil, err
	}

	// Pre-populate sub.yaml so Mihomo has nodes immediately on cold start,
	// while still letting proxy-providers auto-refresh from subURL hourly.
	if strings.TrimSpace(rawSub) != "" {
		_ = os.WriteFile(filepath.Join(dir, "sub.yaml"), []byte(rawSub), 0o600)
	}
	cfgPath := filepath.Join(dir, "config.yaml")
	cfgYAML := BuildMihomoConfigYAML(mixedPort, ctrlPort, subURL)
	if err := os.WriteFile(cfgPath, []byte(cfgYAML), 0o600); err != nil {
		return nil, fmt.Errorf("写入代理内核配置失败：%w", err)
	}

	// Stop any previously running core before starting the new one.
	m.Stop()

	cmd := exec.Command(binPath, "-d", dir, "-f", cfgPath)
	hideMihomoWindow(cmd)
	var logBuf bytes.Buffer
	cmd.Stdout = &logBuf
	cmd.Stderr = &logBuf
	if err := cmd.Start(); err != nil {
		return nil, fmt.Errorf("启动 Mihomo 内核失败：%w", err)
	}

	exited := make(chan error, 1)
	go func() {
		exited <- cmd.Wait()
	}()

	// Wait up to 8 seconds for mixed-port to accept connections.
	mixedAddr := fmt.Sprintf("127.0.0.1:%d", mixedPort)
	ready := false
	deadline := time.Now().Add(8 * time.Second)
	for time.Now().Before(deadline) {
		select {
		case err := <-exited:
			detail := strings.TrimSpace(logBuf.String())
			if len(detail) > 220 {
				detail = detail[len(detail)-220:]
			}
			if detail != "" {
				return nil, fmt.Errorf("Mihomo 内核提前退出：%s", detail)
			}
			return nil, fmt.Errorf("Mihomo 内核提前退出：%v", err)
		case <-ctx.Done():
			_ = cmd.Process.Kill()
			return nil, ctx.Err()
		default:
		}
		conn, dialErr := net.DialTimeout("tcp", mixedAddr, 250*time.Millisecond)
		if dialErr == nil {
			_ = conn.Close()
			ready = true
			break
		}
		time.Sleep(180 * time.Millisecond)
	}
	if !ready {
		_ = cmd.Process.Kill()
		return nil, fmt.Errorf("Mihomo 内核启动超时（端口 %d 未就绪）", mixedPort)
	}

	st := &MihomoStatus{
		ProxyURL: fmt.Sprintf("http://127.0.0.1:%d", mixedPort),
		CtrlURL:  fmt.Sprintf("http://127.0.0.1:%d", ctrlPort),
	}

	// Query controller API for VERSA-AUTO group status & live delay.
	m.queryGroupStatus(ctx, st)

	m.mu.Lock()
	m.cmd = cmd
	m.status = st
	m.lastErr = ""
	m.mu.Unlock()
	if _, nodes, err := m.ListNodes(ctx); err == nil {
		st.Nodes = nodes
	}
	return st, nil
}

// CtrlURL returns the running Mihomo controller URL, or "" if not running.
func (m *MihomoManager) CtrlURL() string {
	if m == nil {
		return ""
	}
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.status == nil {
		return ""
	}
	return m.status.CtrlURL
}

// ListNodes queries the running Mihomo controller for all available nodes,
// their latest measured latency, and the currently selected node in VERSA-SELECT.
func (m *MihomoManager) ListNodes(ctx context.Context) (string, []MihomoNode, error) {
	ctrl := m.CtrlURL()
	if ctrl == "" {
		return "", nil, fmt.Errorf("代理内核未运行")
	}
	cli := &http.Client{Timeout: 4 * time.Second}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, ctrl+"/proxies", nil)
	if err != nil {
		return "", nil, err
	}
	resp, err := cli.Do(req)
	if err != nil {
		return "", nil, err
	}
	defer resp.Body.Close()
	var payload struct {
		Proxies map[string]struct {
			Name    string   `json:"name"`
			Type    string   `json:"type"`
			Now     string   `json:"now"`
			All     []string `json:"all"`
			History []struct {
				Delay int `json:"delay"`
			} `json:"history"`
		} `json:"proxies"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&payload); err != nil {
		return "", nil, err
	}
	sel := payload.Proxies["VERSA-SELECT"]
	auto := payload.Proxies["VERSA-AUTO"]
	active := strings.TrimSpace(sel.Now)
	if active == "" {
		active = "VERSA-AUTO"
	}
	names := auto.All
	if len(names) == 0 {
		for _, n := range sel.All {
			if n != "VERSA-AUTO" {
				names = append(names, n)
			}
		}
	}
	nodes := make([]MihomoNode, 0, len(names))
	for _, name := range names {
		p := payload.Proxies[name]
		delay := 0
		if len(p.History) > 0 {
			delay = p.History[len(p.History)-1].Delay
		}
		nodes = append(nodes, MihomoNode{
			Name:    name,
			Type:    p.Type,
			DelayMs: delay,
		})
	}
	return active, nodes, nil
}

// SelectNode switches VERSA-SELECT to either "VERSA-AUTO" or a specific node name.
func (m *MihomoManager) SelectNode(ctx context.Context, name string) error {
	ctrl := m.CtrlURL()
	if ctrl == "" {
		return fmt.Errorf("代理内核未运行")
	}
	body, _ := json.Marshal(map[string]string{"name": name})
	req, err := http.NewRequestWithContext(ctx, http.MethodPut, ctrl+"/proxies/VERSA-SELECT", bytes.NewReader(body))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", "application/json")
	cli := &http.Client{Timeout: 4 * time.Second}
	resp, err := cli.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 300 {
		return fmt.Errorf("切换节点失败（HTTP %d）", resp.StatusCode)
	}
	return nil
}

// RetestAll triggers a fresh latency check across all nodes in VERSA-AUTO and
// returns the updated active node and per-node latencies.
func (m *MihomoManager) RetestAll(ctx context.Context) (string, []MihomoNode, error) {
	ctrl := m.CtrlURL()
	if ctrl == "" {
		return "", nil, fmt.Errorf("代理内核未运行")
	}
	cli := &http.Client{Timeout: 8 * time.Second}
	testURL := ctrl + "/group/VERSA-AUTO/delay?timeout=4000&url=" + url.QueryEscape("https://www.gstatic.com/generate_204")
	if req, err := http.NewRequestWithContext(ctx, http.MethodGet, testURL, nil); err == nil {
		if resp, err := cli.Do(req); err == nil {
			_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 1<<20))
			_ = resp.Body.Close()
		}
	}
	return m.ListNodes(ctx)
}

func (m *MihomoManager) queryGroupStatus(ctx context.Context, st *MihomoStatus) {
	cli := &http.Client{Timeout: 4 * time.Second}
	// Give Mihomo's initial url-test a brief moment to settle, or trigger one.
	groupDelayURL := st.CtrlURL + "/group/VERSA-AUTO/delay?timeout=3500&url=" + url.QueryEscape("https://www.gstatic.com/generate_204")
	if req, err := http.NewRequestWithContext(ctx, http.MethodGet, groupDelayURL, nil); err == nil {
		if resp, err := cli.Do(req); err == nil {
			_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 1<<20))
			_ = resp.Body.Close()
		}
	}

	req, err := http.NewRequestWithContext(ctx, http.MethodGet, st.CtrlURL+"/proxies/VERSA-AUTO", nil)
	if err != nil {
		return
	}
	resp, err := cli.Do(req)
	if err != nil {
		return
	}
	defer resp.Body.Close()
	var grp struct {
		Now string   `json:"now"`
		All []string `json:"all"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&grp); err != nil {
		return
	}
	st.ActiveNode = strings.TrimSpace(grp.Now)
	st.NodeCount = len(grp.All)
	if st.ActiveNode == "" {
		return
	}

	delayURL := st.CtrlURL + "/proxies/" + url.PathEscape(st.ActiveNode) + "/delay?timeout=3500&url=" + url.QueryEscape("https://www.gstatic.com/generate_204")
	if dReq, err := http.NewRequestWithContext(ctx, http.MethodGet, delayURL, nil); err == nil {
		if dResp, err := cli.Do(dReq); err == nil {
			defer dResp.Body.Close()
			var d struct {
				Delay int `json:"delay"`
			}
			if json.NewDecoder(dResp.Body).Decode(&d) == nil && d.Delay > 0 {
				st.DelayMs = d.Delay
			}
		}
	}
}

// Stop cleanly terminates the managed Mihomo core process, if running.
func (m *MihomoManager) Stop() {
	if m == nil {
		return
	}
	m.mu.Lock()
	cmd := m.cmd
	m.cmd = nil
	m.status = nil
	m.mu.Unlock()
	if cmd != nil && cmd.Process != nil {
		_ = cmd.Process.Kill()
	}
}
