package netproxy

import (
	"bufio"
	"context"
	"encoding/base64"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

// SubNode represents a single proxy node parsed from a subscription URL.
type SubNode struct {
	Name      string // display name
	Type      string // "http", "https", "socks5", "ss", "vmess", "vless", "trojan", "hysteria2", etc.
	Host      string
	Port      int
	ProxyURL  string // non-empty for directly dialable http/https/socks5 nodes
	LatencyMs int    // measured latency in ms; <=0 means unreachable or untested
	Direct    bool   // true when natively dialable without external core
}

// SubResult holds the outcome of fetching, parsing, and latency-testing a
// proxy subscription.
type SubResult struct {
	Nodes       []SubNode
	DirectCount int
	TotalCount  int
	Best        *SubNode // fastest reachable direct node, if any
	BestAny     *SubNode // fastest reachable node of any protocol
	LocalBridge string   // detected local HTTP/SOCKS5 core bridge (e.g. 127.0.0.1:7890)
	RawBody     string   // raw subscription payload for handing off to built-in Mihomo core
	UpdatedAt   time.Time
}

// FetchAndSelectSubscription downloads subURL, parses HTTP/SOCKS5/Clash/Base64
// nodes, concurrently probes latency, and selects the optimal node.
func FetchAndSelectSubscription(ctx context.Context, subURL string) (*SubResult, error) {
	subURL = strings.TrimSpace(subURL)
	if subURL == "" {
		return nil, fmt.Errorf("订阅链接不能为空")
	}
	u, err := url.Parse(subURL)
	if err != nil || (u.Scheme != "http" && u.Scheme != "https") {
		return nil, fmt.Errorf("订阅链接必须是 http:// 或 https:// 地址")
	}

	req, err := http.NewRequestWithContext(ctx, http.MethodGet, subURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "ClashforWindows/0.20.39")
	cli := &http.Client{Timeout: 15 * time.Second}
	resp, err := cli.Do(req)
	if err != nil {
		return nil, fmt.Errorf("拉取订阅失败：%w", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 400 {
		return nil, fmt.Errorf("订阅服务器返回 HTTP %d", resp.StatusCode)
	}
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 8<<20))
	if err != nil {
		return nil, fmt.Errorf("读取订阅内容失败：%w", err)
	}

	nodes := ParseSubscriptionNodes(string(raw))
	if len(nodes) == 0 {
		return nil, fmt.Errorf("未从订阅中解析到有效节点")
	}

	// Probe up to 36 nodes concurrently (prioritizing direct http/socks5 nodes).
	directNodes := make([]SubNode, 0, len(nodes))
	otherNodes := make([]SubNode, 0, len(nodes))
	for _, n := range nodes {
		if n.Direct {
			directNodes = append(directNodes, n)
		} else {
			otherNodes = append(otherNodes, n)
		}
	}
	probeList := append(directNodes, otherNodes...)
	if len(probeList) > 36 {
		probeList = probeList[:36]
	}

	var wg sync.WaitGroup
	sem := make(chan struct{}, 12)
	for i := range probeList {
		i := i
		wg.Add(1)
		go func() {
			defer wg.Done()
			sem <- struct{}{}
			defer func() { <-sem }()
			probeList[i].LatencyMs = probeNodeLatency(ctx, probeList[i])
		}()
	}
	wg.Wait()

	sort.SliceStable(probeList, func(i, j int) bool {
		li, lj := probeList[i].LatencyMs, probeList[j].LatencyMs
		if (li > 0) != (lj > 0) {
			return li > 0
		}
		if probeList[i].Direct != probeList[j].Direct {
			return probeList[i].Direct
		}
		if li > 0 && lj > 0 {
			return li < lj
		}
		return false
	})

	res := &SubResult{
		Nodes:       probeList,
		DirectCount: len(directNodes),
		TotalCount:  len(nodes),
		RawBody:     string(raw),
		UpdatedAt:   time.Now(),
	}
	for i := range probeList {
		if probeList[i].LatencyMs > 0 {
			if res.BestAny == nil {
				n := probeList[i]
				res.BestAny = &n
			}
			if probeList[i].Direct && res.Best == nil {
				n := probeList[i]
				res.Best = &n
			}
		}
	}
	if res.Best == nil {
		res.LocalBridge = detectLocalProxyBridge(ctx)
	}
	return res, nil
}

func probeNodeLatency(ctx context.Context, n SubNode) int {
	if n.Host == "" || n.Port <= 0 {
		return 0
	}
	addr := net.JoinHostPort(n.Host, strconv.Itoa(n.Port))
	d := net.Dialer{Timeout: 2500 * time.Millisecond}
	start := time.Now()
	conn, err := d.DialContext(ctx, "tcp", addr)
	if err != nil {
		return 0
	}
	_ = conn.Close()
	ms := int(time.Since(start).Milliseconds())
	if ms <= 0 {
		ms = 1
	}
	return ms
}

// detectLocalProxyBridge probes standard local proxy core ports (Clash/Mihomo/v2rayN)
// so subscriptions containing vmess/vless/trojan/ss nodes can seamlessly route
// through a running local core if available.
func detectLocalProxyBridge(ctx context.Context) string {
	candidates := []struct {
		addr   string
		scheme string
	}{
		{"127.0.0.1:7897", "http"},
		{"127.0.0.1:7890", "http"},
		{"127.0.0.1:10809", "http"},
		{"127.0.0.1:10808", "socks5"},
		{"127.0.0.1:20171", "http"},
	}
	for _, c := range candidates {
		d := net.Dialer{Timeout: 350 * time.Millisecond}
		conn, err := d.DialContext(ctx, "tcp", c.addr)
		if err == nil {
			_ = conn.Close()
			return c.scheme + "://" + c.addr
		}
	}
	return ""
}

// ParseSubscriptionNodes parses plain URI lists, Base64-encoded URI lists, and
// Clash/Mihomo YAML `proxies:` blocks into SubNode entries.
func ParseSubscriptionNodes(raw string) []SubNode {
	text := strings.TrimSpace(raw)
	if text == "" {
		return nil
	}
	// If it looks like Clash YAML (contains "proxies:"), parse YAML proxy items.
	if strings.Contains(text, "proxies:") {
		if nodes := parseClashYAMLNodes(text); len(nodes) > 0 {
			return nodes
		}
	}
	// Try Base64 decoding if there are no scheme separators in the raw text.
	if !strings.Contains(text, "://") {
		if decoded, ok := decodeBase64Sub(text); ok && strings.Contains(decoded, "://") {
			text = decoded
		}
	}
	var out []SubNode
	seen := make(map[string]bool)
	sc := bufio.NewScanner(strings.NewReader(text))
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		if n, ok := parseURINode(line); ok {
			key := fmt.Sprintf("%s://%s:%d", n.Type, n.Host, n.Port)
			if !seen[key] {
				seen[key] = true
				out = append(out, n)
			}
		}
	}
	return out
}

func decodeBase64Sub(s string) (string, bool) {
	clean := strings.Map(func(r rune) rune {
		if r == '\r' || r == '\n' || r == ' ' || r == '\t' {
			return -1
		}
		return r
	}, s)
	for _, enc := range []*base64.Encoding{base64.StdEncoding, base64.RawStdEncoding, base64.URLEncoding, base64.RawURLEncoding} {
		if b, err := enc.DecodeString(clean); err == nil && len(b) > 0 {
			return string(b), true
		}
	}
	return "", false
}

func parseURINode(line string) (SubNode, bool) {
	u, err := url.Parse(line)
	if err != nil || u.Scheme == "" {
		return SubNode{}, false
	}
	scheme := strings.ToLower(u.Scheme)
	name, _ := url.QueryUnescape(strings.TrimSpace(u.Fragment))
	switch scheme {
	case "http", "https", "socks5", "socks5h":
		host := u.Hostname()
		port, _ := strconv.Atoi(u.Port())
		if host == "" || port <= 0 {
			return SubNode{}, false
		}
		if name == "" {
			name = fmt.Sprintf("%s:%d", host, port)
		}
		clean := *u
		clean.Fragment = ""
		return SubNode{
			Name:     name,
			Type:     scheme,
			Host:     host,
			Port:     port,
			ProxyURL: clean.String(),
			Direct:   true,
		}, true
	case "ss", "ssr", "trojan", "vless", "hysteria", "hysteria2", "hy2", "tuic":
		host := u.Hostname()
		port, _ := strconv.Atoi(u.Port())
		if host == "" || port <= 0 {
			return SubNode{}, false
		}
		if name == "" {
			name = fmt.Sprintf("%s (%s:%d)", strings.ToUpper(scheme), host, port)
		}
		return SubNode{
			Name:   name,
			Type:   scheme,
			Host:   host,
			Port:   port,
			Direct: false,
		}, true
	case "vmess":
		payload := strings.TrimPrefix(line, "vmess://")
		dec, ok := decodeBase64Sub(payload)
		if !ok {
			return SubNode{}, false
		}
		host := extractJSONString(dec, "add")
		portStr := extractJSONString(dec, "port")
		port, _ := strconv.Atoi(portStr)
		if host == "" || port <= 0 {
			return SubNode{}, false
		}
		ps := extractJSONString(dec, "ps")
		if ps == "" {
			ps = fmt.Sprintf("VMess (%s:%d)", host, port)
		}
		return SubNode{
			Name:   ps,
			Type:   "vmess",
			Host:   host,
			Port:   port,
			Direct: false,
		}, true
	}
	return SubNode{}, false
}

func extractJSONString(jsonText, key string) string {
	needle := `"` + key + `"`
	idx := strings.Index(jsonText, needle)
	if idx < 0 {
		return ""
	}
	rest := strings.TrimSpace(jsonText[idx+len(needle):])
	if !strings.HasPrefix(rest, ":") {
		return ""
	}
	rest = strings.TrimSpace(rest[1:])
	if strings.HasPrefix(rest, `"`) {
		rest = rest[1:]
		if end := strings.IndexByte(rest, '"'); end >= 0 {
			return rest[:end]
		}
		return ""
	}
	end := strings.IndexAny(rest, ",} \r\n\t")
	if end < 0 {
		return rest
	}
	return rest[:end]
}

// parseClashYAMLNodes extracts proxy entries from a Clash/Mihomo YAML config's
// `proxies:` section (supporting both inline `{name: ..., type: ..., server: ..., port: ...}`
// and multi-line block items).
func parseClashYAMLNodes(text string) []SubNode {
	var out []SubNode
	seen := make(map[string]bool)
	inProxies := false
	var cur map[string]string

	flush := func() {
		if len(cur) == 0 {
			return
		}
		typ := strings.ToLower(strings.TrimSpace(cur["type"]))
		host := strings.TrimSpace(cur["server"])
		port, _ := strconv.Atoi(strings.TrimSpace(cur["port"]))
		name := strings.TrimSpace(cur["name"])
		if typ != "" && host != "" && port > 0 {
			if name == "" {
				name = fmt.Sprintf("%s:%d", host, port)
			}
			key := fmt.Sprintf("%s://%s:%d", typ, host, port)
			if !seen[key] {
				seen[key] = true
				n := SubNode{Name: name, Type: typ, Host: host, Port: port}
				if typ == "http" || typ == "https" || typ == "socks5" {
					user := strings.TrimSpace(cur["username"])
					pass := strings.TrimSpace(cur["password"])
					u := &url.URL{Scheme: typ, Host: net.JoinHostPort(host, strconv.Itoa(port))}
					if user != "" {
						u.User = url.UserPassword(user, pass)
					}
					n.ProxyURL = u.String()
					n.Direct = true
				}
				out = append(out, n)
			}
		}
		cur = nil
	}

	sc := bufio.NewScanner(strings.NewReader(text))
	for sc.Scan() {
		rawLine := sc.Text()
		trim := strings.TrimSpace(rawLine)
		if trim == "" || strings.HasPrefix(trim, "#") {
			continue
		}
		if !strings.HasPrefix(rawLine, " ") && !strings.HasPrefix(rawLine, "\t") && !strings.HasPrefix(rawLine, "-") {
			if strings.HasPrefix(trim, "proxies:") {
				inProxies = true
				continue
			}
			if inProxies {
				flush()
				inProxies = false
			}
			continue
		}
		if !inProxies {
			continue
		}
		if strings.HasPrefix(trim, "- {") && strings.HasSuffix(trim, "}") {
			flush()
			body := strings.TrimSuffix(strings.TrimPrefix(trim, "- {"), "}")
			cur = parseInlineYAMLMap(body)
			flush()
			continue
		}
		if strings.HasPrefix(trim, "- ") {
			flush()
			cur = map[string]string{}
			trim = strings.TrimSpace(strings.TrimPrefix(trim, "- "))
		}
		if cur != nil {
			if k, v, ok := strings.Cut(trim, ":"); ok {
				k = strings.TrimSpace(k)
				v = strings.Trim(strings.TrimSpace(v), `"'`)
				cur[k] = v
			}
		}
	}
	flush()
	return out
}

func parseInlineYAMLMap(body string) map[string]string {
	m := map[string]string{}
	for _, part := range strings.Split(body, ",") {
		if k, v, ok := strings.Cut(part, ":"); ok {
			k = strings.TrimSpace(k)
			v = strings.Trim(strings.TrimSpace(v), `"'`)
			if k != "" {
				m[k] = v
			}
		}
	}
	return m
}
