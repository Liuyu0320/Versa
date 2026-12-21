package app

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/egoist/mygo"
	"github.com/egoist/mygo/ui"

	"douyin/internal/music"
)

const musicRequestTimeout = 16 * time.Second

type musicCookies struct {
	NetEase string `json:"netease,omitempty"`
	QQMusic string `json:"qqmusic,omitempty"`
	Kugou   string `json:"kugou,omitempty"`
	Qishui  string `json:"qishui,omitempty"`
	Kuwo    string `json:"kuwo,omitempty"`
}

type musicWebLoginResult struct {
	Cookie string
	Err    string
}

type musicWebLoginState struct {
	open     bool
	provider string
	label    string
	url      string
	domain   string
	status   string
	wv       *mygo.WebView
	cancel   context.CancelFunc
	done     chan musicWebLoginResult
}

type musicApp struct {
	owner      *app
	eng        *music.Engine
	imgClient  *http.Client
	cookieFile string
	cookieMu   sync.RWMutex
	cookies    musicCookies

	// Embedded Mineradio local HTTP bridge + WebView2 visual stage
	srvMu         sync.Mutex
	server        *musicLocalServer
	wv            *mygo.WebView
	wvErr         string
	wvReady       bool
	cacheMu       sync.RWMutex
	trackCache    map[string]music.UnifiedTrack
	streamHeaders map[string]map[string]string
	beatMapCache  map[string]json.RawMessage
	curatedCache  []music.UnifiedPlaylist
	curatedAt     time.Time

	// Native official WebView login modal (NetEase / QQ / Kugou / Qishui)
	auth musicWebLoginState
}

func musicAccountsPath(fallbackDir string) string {
	return appPrivateDataPath(fallbackDir, "music-accounts.json")
}

func (a *app) ensureMusic() *musicApp {
	if a.mus != nil {
		return a.mus
	}
	m := &musicApp{
		owner:         a,
		imgClient:     &http.Client{Timeout: 8 * time.Second},
		trackCache:    make(map[string]music.UnifiedTrack),
		streamHeaders: make(map[string]map[string]string),
		beatMapCache:  make(map[string]json.RawMessage),
	}
	legacyDir := a.hgDir()
	m.cookieFile = musicAccountsPath(legacyDir)
	m.loadCookies()
	// Seamless migration: if exe-dir file doesn't exist yet, load from legacy dir and persist to exe dir.
	if legacyDir != "" {
		legacyPath := filepath.Join(legacyDir, "music-accounts.json")
		if legacyPath != m.cookieFile && !m.hasAnyCookie() {
			if raw, err := os.ReadFile(legacyPath); err == nil {
				var ck musicCookies
				if json.Unmarshal(raw, &ck) == nil && (ck.NetEase != "" || ck.QQMusic != "" || ck.Kugou != "" || ck.Qishui != "" || ck.Kuwo != "") {
					m.cookieMu.Lock()
					m.cookies = ck
					m.persistCookiesLocked()
					m.cookieMu.Unlock()
				}
			}
		}
	}
	m.eng = music.NewEngine(m.cookieFor, nil)
	a.mus = m
	return m
}

func (m *musicApp) hasAnyCookie() bool {
	m.cookieMu.RLock()
	defer m.cookieMu.RUnlock()
	return m.cookies.NetEase != "" || m.cookies.QQMusic != "" || m.cookies.Kugou != "" || m.cookies.Qishui != "" || m.cookies.Kuwo != ""
}

func (m *musicApp) cookieFor(platform string) string {
	m.cookieMu.RLock()
	defer m.cookieMu.RUnlock()
	switch strings.ToLower(strings.TrimSpace(platform)) {
	case "netease":
		return m.cookies.NetEase
	case "qq", "qqmusic":
		return m.cookies.QQMusic
	case "kugou":
		return m.cookies.Kugou
	case "qishui":
		return m.cookies.Qishui
	case "kuwo":
		return m.cookies.Kuwo
	default:
		return ""
	}
}

func (m *musicApp) loadCookies() {
	if m.cookieFile == "" {
		return
	}
	raw, err := os.ReadFile(m.cookieFile)
	if err != nil {
		return
	}
	var ck musicCookies
	if json.Unmarshal(raw, &ck) == nil {
		m.cookieMu.Lock()
		m.cookies = ck
		m.cookieMu.Unlock()
	}
}

func (m *musicApp) persistCookiesLocked() {
	if m.cookieFile == "" {
		return
	}
	if raw, err := json.MarshalIndent(m.cookies, "", "  "); err == nil {
		_ = os.WriteFile(m.cookieFile, raw, 0o600)
	}
}

func (m *musicApp) setCookieFor(platform, raw string) {
	m.cookieMu.Lock()
	val := strings.TrimSpace(raw)
	switch strings.ToLower(strings.TrimSpace(platform)) {
	case "netease":
		m.cookies.NetEase = val
	case "qq", "qqmusic":
		m.cookies.QQMusic = val
	case "kugou":
		m.cookies.Kugou = val
	case "qishui":
		m.cookies.Qishui = val
	case "kuwo":
		m.cookies.Kuwo = val
	}
	m.persistCookiesLocked()
	m.cookieMu.Unlock()
}

func (m *musicApp) saveCookies(ne, qq string) {
	m.cookieMu.Lock()
	m.cookies.NetEase = strings.TrimSpace(ne)
	m.cookies.QQMusic = strings.TrimSpace(qq)
	m.persistCookiesLocked()
	m.cookieMu.Unlock()
}

func (m *musicApp) fetchCover(rawURL string) ([]byte, error) {
	if !strings.HasPrefix(rawURL, "http://") && !strings.HasPrefix(rawURL, "https://") {
		return nil, fmt.Errorf("invalid cover url")
	}
	req, err := http.NewRequest(http.MethodGet, rawURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
	low := strings.ToLower(rawURL)
	switch {
	case strings.Contains(low, "126.net") || strings.Contains(low, "163.com"):
		req.Header.Set("Referer", "https://music.163.com/")
	case strings.Contains(low, "gtimg.cn") || strings.Contains(low, "qq.com"):
		req.Header.Set("Referer", "https://y.qq.com/")
	case strings.Contains(low, "hdslb.com") || strings.Contains(low, "bilibili.com"):
		req.Header.Set("Referer", "https://www.bilibili.com/")
	}
	resp, err := m.imgClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("cover status %d", resp.StatusCode)
	}
	return io.ReadAll(io.LimitReader(resp.Body, 4<<20))
}

func (m *musicApp) inputFocused(_ *ui.Context) bool { return false }

func (a *app) musicModalOpen() bool {
	return a.mus != nil && a.mus.auth.open
}

func (a *app) musicPlaying() bool {
	return a.mus != nil && a.mus.wv != nil
}

func (a *app) musicActivelyPlaying() bool { return false }

func (a *app) musicEval(js string) {
	if a.mus == nil || a.mus.wv == nil {
		return
	}
	_, _ = a.mus.wv.Page().Eval(js)
}

func (a *app) musicApplyVolume(gain float64, muted bool) {
	a.musicEval(fmt.Sprintf("window.__mrSetVolume && window.__mrSetVolume(%g, %v)", gain, muted))
}

func (a *app) musicApplySpeed(_ float64) {}

func (a *app) musicSuspend() {
	if a.mus != nil && a.mus.auth.open {
		a.musicFinishWebLogin(musicWebLoginResult{Err: "已切换至其他平台"})
	}
	a.musicEval("window.__mrPause && window.__mrPause()")
}

func (a *app) musicClose() {
	if a.mus == nil {
		return
	}
	a.musicFinishWebLogin(musicWebLoginResult{Err: "窗口已关闭"})
	a.musicEval("window.__mrPause && window.__mrPause()")
	a.mus.closeServer()
}

func (a *app) musicEscape() {
	if a.mus != nil && a.mus.auth.open {
		a.musicFinishWebLogin(musicWebLoginResult{Err: "已取消登录"})
		return
	}
	a.musicEval("window.dispatchEvent(new KeyboardEvent('keydown', {key:'Escape'}))")
}

func (a *app) musicEnsureActiveLoaded() {
	m := a.ensureMusic()
	if a.win == nil || m.wvReady {
		return
	}
	m.wvReady = true
	addr := m.ensureServer()
	if addr == "" {
		m.wvErr = "无法启动本地音乐视觉舞台服务"
		return
	}
	wv, err := a.win.NewWebView(mygo.WebViewOptions{
		URL: addr + "/",
	})
	if err != nil {
		m.wvErr = "初始化沉浸式音乐舞台失败：" + err.Error()
		return
	}
	m.wv = wv
}

func (a *app) musicSearch(query string) {
	q := strings.TrimSpace(query)
	if q == "" {
		return
	}
	a.musicEnsureActiveLoaded()
	raw, _ := json.Marshal(q)
	a.musicEval(fmt.Sprintf("(()=>{const i=document.getElementById('search-input');if(i){i.value=%s;i.dispatchEvent(new Event('input'));i.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter'}));}})()", string(raw)))
}

func (a *app) musicTogglePlay() {
	a.musicEval("window.__mrTogglePlay && window.__mrTogglePlay()")
}

func (a *app) musicStepTrack(delta int) {
	a.musicEval(fmt.Sprintf("window.__mrStep && window.__mrStep(%d)", delta))
}

func (a *app) musicSeekRelative(delta time.Duration) {
	a.musicEval(fmt.Sprintf("window.__mrSeekRelative && window.__mrSeekRelative(%g)", delta.Seconds()))
}

func (a *app) musicTick() {}

func (a *app) musicNativeOverlayOpen() bool {
	return a.brandMenuOpen || a.settingsOpen || a.customWeb.dialogOpen || a.customWeb.open || a.upd.dialogOpen || (a.mus != nil && a.mus.auth.open)
}

type musicProviderLoginSpec struct {
	label  string
	url    string
	domain string
	hint   string
}

func musicLoginSpecFor(provider string) (musicProviderLoginSpec, bool) {
	switch strings.ToLower(strings.TrimSpace(provider)) {
	case "netease":
		return musicProviderLoginSpec{
			label:  "网易云音乐",
			url:    "https://music.163.com/",
			domain: "163.com",
			hint:   "请在下方网易云页面点击右上角登录并扫码，成功后将自动识别 MUSIC_U 凭证",
		}, true
	case "qq", "qqmusic":
		return musicProviderLoginSpec{
			label:  "QQ 音乐",
			url:    "https://y.qq.com/",
			domain: "qq.com",
			hint:   "请在下方 QQ 音乐页面点击登录并扫码，等待页面进入已登录状态后将自动同步",
		}, true
	case "kugou":
		return musicProviderLoginSpec{
			label:  "酷狗音乐",
			url:    "https://www.kugou.com/",
			domain: "kugou.com",
			hint:   "请在下方酷狗音乐页面完成登录，成功后将自动捕获登录凭证",
		}, true
	case "qishui":
		return musicProviderLoginSpec{
			label:  "汽水音乐",
			url:    "https://music.douyin.com/",
			domain: "douyin.com",
			hint:   "请在下方汽水音乐官方页面使用抖音 App 扫码登录，成功后将自动同步账号",
		}, true
	case "kuwo":
		return musicProviderLoginSpec{
			label:  "酷我音乐",
			url:    "https://www.kuwo.cn/",
			domain: "kuwo.cn",
			hint:   "请在下方酷我音乐官方页面点击登录并扫码，成功后将自动捕获登录凭证",
		}, true
	default:
		return musicProviderLoginSpec{}, false
	}
}

func musicExtractSiteCookie(provider, domain string, list []mygo.Cookie, now time.Time) (cookieStr, marker string) {
	seen := make(map[string]string)
	var pairs []string
	for _, ck := range list {
		host := strings.TrimPrefix(strings.ToLower(strings.TrimSpace(ck.Domain)), ".")
		if host != domain && !strings.HasSuffix(host, "."+domain) {
			continue
		}
		if !ck.Expires.IsZero() && !ck.Expires.After(now) {
			continue
		}
		name := strings.TrimSpace(ck.Name)
		val := strings.TrimSpace(ck.Value)
		if name == "" || val == "" {
			continue
		}
		if _, dup := seen[name]; dup {
			continue
		}
		seen[name] = val
		pairs = append(pairs, name+"="+val)
	}
	full := strings.Join(pairs, "; ")
	switch strings.ToLower(provider) {
	case "netease":
		if v := seen["MUSIC_U"]; v != "" {
			return full, v
		}
	case "qq", "qqmusic":
		key := seen["qm_keyst"]
		if key == "" {
			key = seen["qqmusic_key"]
		}
		uin := seen["uin"]
		if uin == "" {
			uin = seen["wxuin"]
		}
		if key != "" && uin != "" {
			return full, uin + ":" + key
		}
	case "kugou":
		tok := seen["t"]
		if tok == "" {
			tok = seen["token"]
		}
		if tok == "" {
			tok = seen["KuGoo"]
		}
		if tok != "" {
			return full, tok
		}
	case "qishui":
		for _, k := range []string{"sessionid", "sessionid_ss", "sid_guard", "sid_tt"} {
			if v := seen[k]; v != "" {
				return full, v
			}
		}
	case "kuwo":
		for _, k := range []string{"userid", "websid", "kw_token", "t3kwid"} {
			if v := seen[k]; v != "" && (seen["userid"] != "" || seen["websid"] != "") {
				return full, v
			}
		}
	}
	return full, ""
}

// startMusicWebLogin opens an embedded official login WebView inside the window
// and blocks until cookies are captured or the user cancels.
func (a *app) startMusicWebLogin(reqCtx context.Context, provider string) (string, error) {
	spec, ok := musicLoginSpecFor(provider)
	if !ok {
		return "", errors.New("不支持的音乐平台")
	}
	if a.win == nil {
		return "", errors.New("当前无图形窗口，请使用手动 Cookie 导入")
	}
	m := a.ensureMusic()
	done := make(chan musicWebLoginResult, 1)

	// Open the native WebView modal on the UI thread.
	opened := make(chan error, 1)
	a.post(func() {
		a.musicFinishWebLogin(musicWebLoginResult{Err: "已切换至新的登录窗口"})
		if m.auth.wv == nil {
			wv, err := a.win.NewWebView(mygo.WebViewOptions{URL: spec.url})
			if err != nil {
				opened <- err
				return
			}
			m.auth.wv = wv
		} else {
			_ = m.auth.wv.Page().LoadURL(spec.url)
		}
		pollCtx, cancel := context.WithCancel(context.Background())
		m.auth.open = true
		m.auth.provider = provider
		m.auth.label = spec.label
		m.auth.url = spec.url
		m.auth.domain = spec.domain
		m.auth.status = spec.hint
		m.auth.cancel = cancel
		m.auth.done = done
		opened <- nil
		a.redraw()

		// Capture initial marker so we detect fresh logins cleanly, while also allowing
		// immediate one-click import if the user was already signed in.
		go func() {
			var initialMarker string
			if list, err := siteCookies(spec.domain); err == nil {
				_, initialMarker = musicExtractSiteCookie(provider, spec.domain, list, time.Now())
			}
			tk := time.NewTicker(1400 * time.Millisecond)
			defer tk.Stop()
			for {
				select {
				case <-pollCtx.Done():
					return
				case <-tk.C:
				}
				list, err := siteCookies(spec.domain)
				if err != nil {
					continue
				}
				full, marker := musicExtractSiteCookie(provider, spec.domain, list, time.Now())
				if marker != "" && marker != initialMarker {
					a.post(func() {
						a.musicFinishWebLogin(musicWebLoginResult{Cookie: full})
					})
					return
				}
			}
		}()
	})

	if err := <-opened; err != nil {
		return "", err
	}

	select {
	case res := <-done:
		if res.Err != "" {
			return "", errors.New(res.Err)
		}
		return res.Cookie, nil
	case <-reqCtx.Done():
		a.post(func() {
			a.musicFinishWebLogin(musicWebLoginResult{Err: "登录超时"})
		})
		return "", errors.New("登录已取消或超时")
	case <-time.After(5 * time.Minute):
		a.post(func() {
			a.musicFinishWebLogin(musicWebLoginResult{Err: "登录超时"})
		})
		return "", errors.New("登录超时，请重试")
	}
}

func (a *app) musicImportWebLoginNow() {
	m := a.mus
	if m == nil || !m.auth.open {
		return
	}
	prov, dom := m.auth.provider, m.auth.domain
	go func() {
		list, err := siteCookies(dom)
		if err != nil {
			a.post(func() {
				if m.auth.open {
					m.auth.status = "读取登录凭证失败：" + err.Error()
				}
			})
			return
		}
		full, marker := musicExtractSiteCookie(prov, dom, list, time.Now())
		if marker == "" {
			a.post(func() {
				if m.auth.open {
					m.auth.status = "暂未检测到已登录凭证，请先在下方页面完成扫码登录"
				}
			})
			return
		}
		a.post(func() {
			a.musicFinishWebLogin(musicWebLoginResult{Cookie: full})
		})
	}()
}

func (a *app) musicFinishWebLogin(res musicWebLoginResult) {
	m := a.mus
	if m == nil || !m.auth.open {
		return
	}
	if m.auth.cancel != nil {
		m.auth.cancel()
		m.auth.cancel = nil
	}
	done := m.auth.done
	m.auth.done = nil
	m.auth.open = false
	if m.auth.wv != nil {
		_ = m.auth.wv.Page().LoadURL("about:blank")
	}
	if done != nil {
		select {
		case done <- res:
		default:
		}
	}
	a.redraw()
}

func (a *app) handleMusicHostAction(action string) {
	a.post(func() {
		switch strings.ToLower(strings.TrimSpace(action)) {
		case "brand-menu":
			a.brandMenuOpen = !a.brandMenuOpen
			a.redraw()
		case "pin":
			a.toggleAlwaysOnTop()
			a.redraw()
		case "settings":
			a.openSettings(settingsLook)
			a.redraw()
		case "minimize":
			if a.win != nil {
				a.win.Minimize()
			}
		case "maximize":
			if a.win != nil {
				if a.win.IsMaximized() {
					a.win.Unmaximize()
				} else {
					a.win.Maximize()
				}
			}
		case "close":
			a.quit()
		}
	})
}

func (a *app) musicView(c *ui.Context) {
	m := a.ensureMusic()
	a.musicEnsureActiveLoaded()
	a.syncWindowButtons()

	// Full-bleed edge-to-edge Mineradio stage (ZERO top black bar!).
	// Floating transparent Music switcher + window controls live inside the page
	// and call /api/host/action; when any native popup opens, we park the WebView
	// at 1x1 so audio keeps playing while native menus render cleanly on top.
	if m.wv != nil && !a.musicNativeOverlayOpen() {
		ui.Box(c.Key("music-root")).Fill().Background(pal.bg).Children(func() {
			ui.WebView(c.Key("music-stage-wv"), m.wv).Fill()
		})
		return
	}

	ui.Box(c.Key("music-root")).Fill().Background(pal.bg).Children(func() {
		a.topRight(c)

		ui.Column(c.Key("music-shell")).Fill().Children(func() {
			ui.Row(c.Key("music-topbar")).Height(44).Padding(0, 8, 0, brandBarLeft()).Gap(8).
				AlignItems(ui.Center).DragWindow().Children(func() {
				a.topLeft(c, "music-top-left", func() {
					a.brandSwitcher(c)
				})
			})

			if m.wv != nil {
				ui.WebView(c.Key("music-stage-wv"), m.wv).Absolute().Left(0).Bottom(0).Size(1, 1)
				ui.Box(c.Key("music-overlay-backdrop")).Grow(1).Background(ui.Hex("#05070c"))
			} else {
				ui.Box(c.Key("music-stage-fallback")).Grow(1).Background(ui.Hex("#05070c")).Center().Children(func() {
					ui.Column(c).Gap(8).AlignItems(ui.Center).Children(func() {
						ui.Text(c, tl("MINERADIO · 沉浸式音乐舞台")).FontSize(18).FontWeight(700).TextColor(white)
						msg := "电影镜头 · 粒子视觉 · 3D 歌单架 · 同步歌词舞台"
						if m.wvErr != "" {
							msg = m.wvErr
						}
						ui.Text(c, tl(msg)).FontSize(12.5).TextColor(ui.RGBA(255, 255, 255, 0.65))
					})
				})
			}
		})
	})
}

func (a *app) musicDialogs(c *ui.Context) {
	m := a.mus
	if m == nil || !m.auth.open {
		return
	}
	winW, winH := a.roomSize(c)
	cardW := min(float32(920), max(float32(520), winW-80))
	cardH := min(float32(660), max(float32(420), winH-90))

	ui.Box(c.Key("music-auth-backdrop")).Absolute().Top(0).Left(0).Right(0).Bottom(0).
		Background(ui.RGBA(0, 0, 0, 0.72)).ZIndex(88).Center().Children(func() {
		ui.Column(c.Key("music-auth-card")).Width(cardW).Height(cardH).Padding(16).Gap(10).Radius(16).
			Background(ui.Hex("#111622")).Border(1, pal.popoverBd).Shadow(0, 24, 56, -8, pal.cardShadow).Children(func() {
			ui.Row(c).AlignItems(ui.Center).Gap(10).Children(func() {
				ui.Column(c).Gap(2).Grow(1).MinWidth(0).Children(func() {
					rawText(c, "官方网页登录 · "+m.auth.label).FontSize(15).FontWeight(700).TextColor(white).SingleLine()
					rawText(c, m.auth.status).FontSize(12).TextColor(pal.muted).SingleLine()
				})
				importBtn := ui.ButtonBase(c.Key("music-auth-import")).Height(32).PaddingX(14).Radius(8).Center().
					Background(pal.accent).FocusRing(false)
				importBtn.Children(func() {
					ui.Text(c, tl("已完成登录，立即导入")).FontSize(12.5).FontWeight(600).TextColor(white).SingleLine()
				})
				if importBtn.Clicked() {
					a.musicImportWebLoginNow()
				}
				if ui.Button(c.Key("music-auth-cancel"), tl("取消")).Clicked() {
					a.musicFinishWebLogin(musicWebLoginResult{Err: "已取消登录"})
				}
			})
			ui.Box(c).Height(1).Background(pal.hairline)
			if m.auth.wv != nil {
				ui.WebView(c.Key("music-auth-wv"), m.auth.wv).FillWidth().Grow(1)
			}
		})
	})
}
