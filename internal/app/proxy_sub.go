package app

import (
	"context"
	"fmt"
	"slices"
	"strings"
	"time"

	"douyin/internal/netproxy"
	"github.com/egoist/mygo/ui"
)

type proxySubState struct {
	url        string
	draft      string
	busy       bool
	errMsg     string
	statusText string
	bestURL    string
	bestName   string
	bestMs     int
	nodeCount  int
	gen          int
	subBox       ui.Handle
	proxyBox     ui.Handle
	mihomo       *netproxy.MihomoManager
	nodes        []netproxy.MihomoNode
	selectedNode string
	nodesOpen    bool
	retesting    bool
}

func (a *app) proxySubClose() {
	if a.proxySub.mihomo != nil {
		a.proxySub.mihomo.Stop()
	}
	a.proxySub.nodes = nil
	a.proxySub.selectedNode = ""
}

func (a *app) selectProxyNode(name string) {
	if a.proxySub.mihomo == nil || a.proxySub.mihomo.CtrlURL() == "" {
		return
	}
	mgr := a.proxySub.mihomo
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		err := mgr.SelectNode(ctx, name)
		a.post(func() {
			if err != nil {
				a.toast = err.Error()
			} else {
				a.proxySub.selectedNode = name
				if name == "VERSA-AUTO" {
					a.toast = "已切换为自动优选最快节点"
				} else {
					a.toast = "已切换代理节点：" + name
				}
			}
			a.redraw()
		})
	}()
}

func (a *app) retestProxyNodes() {
	if a.proxySub.mihomo == nil || a.proxySub.mihomo.CtrlURL() == "" || a.proxySub.retesting {
		return
	}
	a.proxySub.retesting = true
	a.redraw()
	mgr := a.proxySub.mihomo
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		defer cancel()
		active, nodes, err := mgr.RetestAll(ctx)
		a.post(func() {
			a.proxySub.retesting = false
			if err != nil {
				a.toast = "节点测速失败：" + err.Error()
			} else {
				a.proxySub.nodes = nodes
				if active != "" {
					a.proxySub.selectedNode = active
				}
				a.toast = fmt.Sprintf("已完成 %d 个节点延迟测速", len(nodes))
			}
			a.redraw()
		})
	}()
}

type proxyPlatformOption struct {
	ID   string
	Name string
}

var defaultProxyPlatforms = []string{"tiktok", "youtube", "tvbox"}

func (a *app) allProxyPlatformOptions() []proxyPlatformOption {
	opts := []proxyPlatformOption{
		{ID: "tiktok", Name: "TikTok"},
		{ID: "youtube", Name: "YouTube"},
		{ID: "tvbox", Name: "TVbox"},
		{ID: "douyin", Name: "抖音"},
		{ID: "hongguo", Name: "红果"},
		{ID: "bilibili", Name: "Bilibili"},
		{ID: "renren", Name: "Renren"},
		{ID: "mgtv", Name: "芒果TV"},
		{ID: "tencent", Name: "腾讯视频"},
		{ID: "iqiyi", Name: "爱奇艺"},
		{ID: "live", Name: "Live"},
		{ID: "fanqie", Name: "番茄"},
		{ID: "ximalaya", Name: "喜马拉雅"},
		{ID: "music", Name: "Music"},
	}
	for _, cp := range a.customPlatforms {
		if strings.TrimSpace(cp.ID) == "" {
			continue
		}
		opts = append(opts, proxyPlatformOption{
			ID:   "custom:" + cp.ID,
			Name: cp.Name,
		})
	}
	return opts
}

func (a *app) effectiveProxyPlatforms() []string {
	if !a.proxyPlatformsCustom {
		return slices.Clone(defaultProxyPlatforms)
	}
	return slices.Clone(a.proxyPlatforms)
}

func (a *app) platformUsesProxy(id string) bool {
	return slices.Contains(a.effectiveProxyPlatforms(), id)
}

func (a *app) toggleProxyPlatform(id string) {
	cur := a.effectiveProxyPlatforms()
	if idx := slices.Index(cur, id); idx >= 0 {
		cur = slices.Delete(cur, idx, idx+1)
	} else {
		cur = append(cur, id)
	}
	a.proxyPlatforms = cur
	a.proxyPlatformsCustom = true
	a.applyProxyRouting()
	a.saveSettings()
	a.redraw()
}

func (a *app) effectiveProxyURL() string {
	if strings.TrimSpace(a.proxyURL) != "" {
		return strings.TrimSpace(a.proxyURL)
	}
	return strings.TrimSpace(a.proxySub.bestURL)
}

func (a *app) effectiveProxyFor(platformID string) string {
	if !a.platformUsesProxy(platformID) {
		return ""
	}
	return a.effectiveProxyURL()
}

// applyProxyRouting pushes the active proxy URL to enabled platforms and clears
// it (direct connection) on platforms the user unchecked.
func (a *app) applyProxyRouting() {
	if a.tt != nil {
		_ = a.tt.SetProxy(a.effectiveProxyFor("tiktok"))
	}
	if a.yt != nil && a.yt.svc != nil {
		_ = a.yt.svc.SetProxy(a.effectiveProxyFor("youtube"))
	}
	if a.tv != nil && a.tv.svc != nil {
		if sp, ok := a.tv.svc.(interface{ SetProxy(string) error }); ok {
			_ = sp.SetProxy(a.effectiveProxyFor("tvbox"))
		}
	}
	if a.mg != nil && a.mg.cli != nil {
		_ = a.mg.cli.SetProxy(a.effectiveProxyFor("mgtv"))
	}
	if a.tx != nil && a.tx.txCli != nil {
		_ = a.tx.txCli.SetProxy(a.effectiveProxyFor("tencent"))
	}
	if a.iq != nil && a.iq.iqCli != nil {
		_ = a.iq.iqCli.SetProxy(a.effectiveProxyFor("iqiyi"))
	}
}

// refreshProxySubscription fetches rawURL, probes nodes concurrently, picks the
// fastest reachable proxy (starting the built-in Mihomo/Clash Meta core for
// encrypted protocols like VMess/VLESS/Trojan/SS/Hysteria2), and applies it
// seamlessly to all selected platforms.
func (a *app) refreshProxySubscription(rawURL string, silent bool) {
	u := strings.TrimSpace(rawURL)
	a.proxySub.url = u
	a.proxySub.draft = u
	a.proxySub.errMsg = ""
	if u == "" {
		a.proxySubClose()
		a.proxySub.bestURL = ""
		a.proxySub.bestName = ""
		a.proxySub.bestMs = 0
		a.proxySub.nodeCount = 0
		a.proxySub.statusText = ""
		a.applyProxyRouting()
		a.saveSettings()
		a.redraw()
		return
	}
	a.proxySub.busy = true
	a.proxySub.gen++
	gen := a.proxySub.gen
	a.proxySub.statusText = "正在拉取订阅并测速优选节点…"
	if a.proxySub.mihomo == nil {
		a.proxySub.mihomo = &netproxy.MihomoManager{}
	}
	mgr := a.proxySub.mihomo
	coreDir := appPrivateDataPath("", "proxy-core")
	a.saveSettings()
	a.redraw()

	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 120*time.Second)
		defer cancel()
		res, err := netproxy.FetchAndSelectSubscription(ctx, u)
		if err != nil {
			a.post(func() {
				if a.proxySub.gen != gen {
					return
				}
				a.proxySub.busy = false
				a.proxySub.errMsg = err.Error()
				a.proxySub.statusText = ""
				if !silent {
					a.toast = "代理订阅更新失败：" + err.Error()
				}
				a.redraw()
			})
			return
		}

		// Direct HTTP/SOCKS5 node found: apply immediately without spawning core.
		if res.Best != nil {
			mgr.Stop()
			a.post(func() {
				if a.proxySub.gen != gen {
					return
				}
				a.proxySub.busy = false
				a.proxySub.nodeCount = res.TotalCount
				a.proxySub.bestURL = res.Best.ProxyURL
				a.proxySub.bestName = res.Best.Name
				a.proxySub.bestMs = res.Best.LatencyMs
				a.proxyURL = res.Best.ProxyURL
				a.proxyDraft = res.Best.ProxyURL
				a.proxySub.statusText = fmt.Sprintf("最优节点：%s · %d ms（共 %d 个节点，已自动生效）", res.Best.Name, res.Best.LatencyMs, res.TotalCount)
				a.applyProxyRouting()
				if !silent {
					a.toast = fmt.Sprintf("已自动切换最优节点：%s（%d ms）", res.Best.Name, res.Best.LatencyMs)
				}
				a.saveSettings()
				a.redraw()
			})
			return
		}

		// Standard Clash/VMess/VLESS/Trojan/SS/Hysteria2 subscription:
		// automatically launch the built-in Mihomo (Clash Meta) core!
		onStatus := func(msg string) {
			a.post(func() {
				if a.proxySub.gen != gen {
					return
				}
				a.proxySub.statusText = msg
				a.redraw()
			})
		}
		coreSt, coreErr := mgr.Start(ctx, coreDir, u, res.RawBody, onStatus)
		a.post(func() {
			if a.proxySub.gen != gen {
				return
			}
			a.proxySub.busy = false
			a.proxySub.nodeCount = res.TotalCount
			if coreErr == nil && coreSt != nil {
				a.proxySub.bestURL = coreSt.ProxyURL
				a.proxyURL = coreSt.ProxyURL
				a.proxyDraft = coreSt.ProxyURL
				nodeName := coreSt.ActiveNode
				if nodeName == "" && res.BestAny != nil {
					nodeName = res.BestAny.Name
				}
				delayMs := coreSt.DelayMs
				if delayMs <= 0 && res.BestAny != nil {
					delayMs = res.BestAny.LatencyMs
				}
				total := coreSt.NodeCount
				if total <= 0 {
					total = res.TotalCount
				}
				a.proxySub.bestName = nodeName
				a.proxySub.bestMs = delayMs
				a.proxySub.nodes = coreSt.Nodes
				a.proxySub.selectedNode = "VERSA-AUTO"
				if nodeName != "" && delayMs > 0 {
					a.proxySub.statusText = fmt.Sprintf("内置 Clash(Mihomo) 运行中 · 最优节点：%s · %d ms（共 %d 个节点）", nodeName, delayMs, total)
					if !silent {
						a.toast = fmt.Sprintf("内置代理内核已就绪：%s（%d ms）", nodeName, delayMs)
					}
				} else {
					a.proxySub.statusText = fmt.Sprintf("内置 Clash(Mihomo) 运行中 · 本地端口 %s（共 %d 个节点，自动测速优选）", coreSt.ProxyURL, total)
					if !silent {
						a.toast = "内置 Clash(Mihomo) 代理内核已启动并自动生效"
					}
				}
				a.applyProxyRouting()
				a.saveSettings()
				a.redraw()
				return
			}

			// Fallback: if a local Clash/v2rayN bridge is already running, use it.
			if res.LocalBridge != "" {
				a.proxySub.bestURL = res.LocalBridge
				a.proxyURL = res.LocalBridge
				a.proxyDraft = res.LocalBridge
				a.proxySub.statusText = fmt.Sprintf("已解析 %d 个节点，已自动桥接本地代理 %s", res.TotalCount, res.LocalBridge)
				a.applyProxyRouting()
				if !silent {
					a.toast = "已自动接管本地代理 " + res.LocalBridge
				}
				a.saveSettings()
				a.redraw()
				return
			}

			a.proxySub.errMsg = coreErr.Error()
			a.proxySub.statusText = ""
			if !silent {
				a.toast = "内置代理内核启动失败：" + coreErr.Error()
			}
			a.saveSettings()
			a.redraw()
		})
	}()
}
