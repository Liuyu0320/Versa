package app

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"os"
	"slices"
	"strings"
	"time"

	"douyin/internal/iqiyi"
	"douyin/internal/tencent"
	"github.com/egoist/mygo"
	"github.com/egoist/mygo/ui"
)

var (
	tencentAccent = ui.Hex("#1A9BFF")
	iqiyiAccent   = ui.Hex("#00BE06")
)

type txiqKind uint8

const (
	txiqTencent txiqKind = iota
	txiqIQiyi
)

type txiqChannel struct {
	ID   string
	Name string
}

type txiqClip struct {
	ClipID     string `json:"clipId"`
	Title      string `json:"title"`
	Subtitle   string `json:"subtitle"`
	CoverURL   string `json:"coverUrl"`
	UpdateInfo string `json:"updateInfo"`
	Tag        string `json:"tag"`
	PlayURL    string `json:"playUrl"`
}

type txiqEpisode struct {
	VideoID  string `json:"videoId"`
	Label    string `json:"label"`
	Title    string `json:"title"`
	Duration string `json:"duration"`
	PlayURL  string `json:"playUrl"`
	IsVIP    bool   `json:"isVip"`
}

type txiqHistoryItem struct {
	Clip      txiqClip  `json:"clip"`
	EpIdx     int       `json:"epIdx"`
	EpLabel   string    `json:"epLabel"`
	WatchedAt time.Time `json:"watchedAt"`
}

type txiqLibrary struct {
	Favorites []txiqClip        `json:"favorites,omitempty"`
	History   []txiqHistoryItem `json:"history,omitempty"`
}

type txiqAuthState struct {
	open   bool
	wv     *mygo.WebView
	errMsg string
}

type txiqPlayerState struct {
	clip       txiqClip
	episodes   []txiqEpisode
	epIdx      int
	epScroll   ui.ScrollState
	loading    bool
	errMsg     string
	gen        int
	cancel     context.CancelFunc
	currentURL string
}

type txiqApp struct {
	kind       txiqKind
	mode       appMode
	prefix     string // "tx" or "iq"
	name       string // "腾讯视频" or "爱奇艺"
	homeURL    string
	loginURL   string
	sessionID  string
	libFile    string
	cookieFile string
	logo       *ui.Bitmap
	channels   []txiqChannel

	txCli *tencent.Client
	iqCli *iqiyi.Client
	img   *images

	sess          *mygo.Session
	cookiesLoaded bool
	loggedIn      bool
	nickname      string

	activeCh   int
	mineOpen   bool
	mineTab    int // 0=favorites, 1=history
	mineScroll ui.ScrollState
	lib        txiqLibrary

	clips   []txiqClip
	page    int
	hasMore bool
	loading bool
	errMsg  string
	scroll  ui.ScrollState
	listGen int

	searchBox ui.Handle
	searchStr string
	searching bool
	searchRes []txiqClip
	searchGen int

	player   *txiqPlayerState
	playerWV *mygo.WebView
	auth     txiqAuthState
}

func txiqImageFetcher(referer string) func(string) ([]byte, error) {
	cli := &http.Client{Timeout: 10 * time.Second}
	return func(rawURL string) ([]byte, error) {
		req, err := http.NewRequest(http.MethodGet, rawURL, nil)
		if err != nil {
			return nil, err
		}
		req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
		req.Header.Set("Referer", referer)
		resp, err := cli.Do(req)
		if err != nil {
			return nil, err
		}
		defer resp.Body.Close()
		if resp.StatusCode >= 400 {
			return nil, fmt.Errorf("image HTTP %d", resp.StatusCode)
		}
		return io.ReadAll(io.LimitReader(resp.Body, 8<<20))
	}
}

func txiqExeFilePath(fallbackDir, filename string) string {
	return appPrivateDataPath(fallbackDir, filename)
}

func (a *app) ensureTxiq(kind txiqKind) *txiqApp {
	if kind == txiqTencent {
		if a.tx != nil {
			return a.tx
		}
		chs := make([]txiqChannel, len(tencent.Channels))
		for i, c := range tencent.Channels {
			chs[i] = txiqChannel{ID: c.ID, Name: c.Name}
		}
		st := &txiqApp{
			kind:       txiqTencent,
			mode:       modeTencent,
			prefix:     "tx",
			name:       "腾讯视频",
			homeURL:    "https://v.qq.com/",
			loginURL:   "https://v.qq.com/",
			sessionID:  "tencent-video",
			libFile:    txiqExeFilePath(a.hgDir(), "tencent-library.json"),
			cookieFile: txiqExeFilePath(a.hgDir(), "tencent-cookies.json"),
			logo:       tencentLogo,
			channels:   chs,
			txCli:      tencent.New(),
			img:        newImages(txiqImageFetcher("https://v.qq.com/"), a.post),
			hasMore:    true,
		}
		st.loadLibrary()
		a.tx = st
		return st
	}
	if a.iq != nil {
		return a.iq
	}
	chs := make([]txiqChannel, len(iqiyi.Channels))
	for i, c := range iqiyi.Channels {
		chs[i] = txiqChannel{ID: c.ID, Name: c.Name}
	}
	st := &txiqApp{
		kind:       txiqIQiyi,
		mode:       modeIQiyi,
		prefix:     "iq",
		name:       "爱奇艺",
		homeURL:    "https://www.iqiyi.com/",
		loginURL:   "https://www.iqiyi.com/",
		sessionID:  "iqiyi-video",
		libFile:    txiqExeFilePath(a.hgDir(), "iqiyi-library.json"),
		cookieFile: txiqExeFilePath(a.hgDir(), "iqiyi-cookies.json"),
		logo:       iqiyiLogo,
		channels:   chs,
		iqCli:      iqiyi.New(),
		img:        newImages(txiqImageFetcher("https://www.iqiyi.com/"), a.post),
		hasMore:    true,
	}
	st.loadLibrary()
	a.iq = st
	return st
}

func (st *txiqApp) inputFocused(c *ui.Context) bool {
	return c.Focused(st.searchBox)
}

func (st *txiqApp) loadLibrary() {
	if st.libFile == "" {
		return
	}
	data, err := os.ReadFile(st.libFile)
	if err != nil {
		return
	}
	var lib txiqLibrary
	if json.Unmarshal(data, &lib) == nil {
		st.lib = lib
	}
}

func (st *txiqApp) saveLibrary() {
	if st.libFile == "" {
		return
	}
	data, err := json.MarshalIndent(st.lib, "", "  ")
	if err != nil {
		return
	}
	_ = os.WriteFile(st.libFile, data, 0o600)
}

func (st *txiqApp) isFavorite(clipID string) bool {
	for _, it := range st.lib.Favorites {
		if it.ClipID == clipID {
			return true
		}
	}
	return false
}

func (a *app) txiqToggleFavorite(st *txiqApp, clip txiqClip) {
	if clip.ClipID == "" {
		return
	}
	if idx := slices.IndexFunc(st.lib.Favorites, func(c txiqClip) bool { return c.ClipID == clip.ClipID }); idx >= 0 {
		st.lib.Favorites = slices.Delete(st.lib.Favorites, idx, idx+1)
		a.toast = "已取消收藏「" + clip.Title + "」"
	} else {
		st.lib.Favorites = append([]txiqClip{clip}, st.lib.Favorites...)
		if len(st.lib.Favorites) > 200 {
			st.lib.Favorites = st.lib.Favorites[:200]
		}
		a.toast = "已收藏「" + clip.Title + "」到" + st.name + "·我的"
	}
	st.saveLibrary()
	a.redraw()
}

func (st *txiqApp) recordHistory(clip txiqClip, epIdx int, epLabel string) {
	if clip.ClipID == "" {
		return
	}
	st.lib.History = slices.DeleteFunc(st.lib.History, func(h txiqHistoryItem) bool {
		return h.Clip.ClipID == clip.ClipID
	})
	st.lib.History = append([]txiqHistoryItem{{
		Clip:      clip,
		EpIdx:     epIdx,
		EpLabel:   epLabel,
		WatchedAt: time.Now(),
	}}, st.lib.History...)
	if len(st.lib.History) > 120 {
		st.lib.History = st.lib.History[:120]
	}
	st.saveLibrary()
}

func (a *app) txiqEnsureSession(st *txiqApp) *mygo.Session {
	if st.sess == nil {
		st.sess = mygo.NewSession(st.sessionID)
	}
	if !st.cookiesLoaded {
		st.cookiesLoaded = true
		if st.cookieFile != "" {
			if raw, err := os.ReadFile(st.cookieFile); err == nil {
				var saved []mygo.Cookie
				if json.Unmarshal(raw, &saved) == nil && len(saved) > 0 {
					for _, ck := range saved {
						if ck.Name != "" {
							_ = st.sess.Cookies.Set(ck)
						}
					}
				}
			}
		}
		a.txiqRefreshAuthStatus(st)
	}
	return st.sess
}

func (st *txiqApp) hasAuthCookies(cookies []mygo.Cookie) bool {
	if st.kind == txiqTencent {
		for _, ck := range cookies {
			switch ck.Name {
			case "vqq_vuserid", "vqq_access_token", "main_login", "vqq_vusession":
				if strings.TrimSpace(ck.Value) != "" {
					return true
				}
			}
		}
		return false
	}
	for _, ck := range cookies {
		switch ck.Name {
		case "P00001", "P00003":
			if strings.TrimSpace(ck.Value) != "" {
				return true
			}
		}
	}
	return false
}

func (a *app) txiqRefreshAuthStatus(st *txiqApp) {
	if st.sess == nil {
		return
	}
	go func() {
		cks, err := st.sess.Cookies.List(mygo.CookieFilter{})
		if err != nil {
			return
		}
		logged := st.hasAuthCookies(cks)
		if len(cks) > 0 && st.cookieFile != "" {
			if data, err := json.Marshal(cks); err == nil {
				_ = os.WriteFile(st.cookieFile, data, 0o600)
			}
		}
		a.post(func() {
			st.loggedIn = logged
			if logged && st.nickname == "" {
				st.nickname = st.name + "会员"
			}
			if !logged {
				st.nickname = ""
			}
			a.redraw()
		})
	}()
}

func (a *app) txiqLogout(st *txiqApp) {
	st.loggedIn = false
	st.nickname = ""
	if st.cookieFile != "" {
		_ = os.Remove(st.cookieFile)
	}
	if st.sess != nil {
		go func(sess *mygo.Session) {
			if cks, err := sess.Cookies.List(mygo.CookieFilter{}); err == nil {
				for _, ck := range cks {
					ck.Expires = time.Unix(1, 0)
					_ = sess.Cookies.Set(ck)
				}
			}
		}(st.sess)
	}
	a.toast = "已退出" + st.name + "账号"
	a.redraw()
}

func (a *app) txiqEnsureActiveLoaded(kind txiqKind) {
	st := a.ensureTxiq(kind)
	if a.win != nil {
		a.txiqEnsureSession(st)
	}
	if len(st.clips) == 0 && !st.loading {
		a.txiqLoadChannel(st, st.activeCh, false)
	}
}

func (a *app) txiqLoadChannel(st *txiqApp, chIdx int, more bool) {
	if chIdx < 0 || chIdx >= len(st.channels) {
		chIdx = 0
	}
	st.activeCh = chIdx
	st.searching = false
	st.mineOpen = false
	nextPage := 1
	if more {
		if st.loading || !st.hasMore {
			return
		}
		nextPage = st.page + 1
	} else {
		st.clips = nil
		st.page = 0
		st.hasMore = true
		st.scroll = ui.ScrollState{}
		st.errMsg = ""
		st.listGen++
	}
	st.loading = true
	gen := st.listGen
	chID := st.channels[chIdx].ID
	a.redraw()

	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		defer cancel()
		var clips []txiqClip
		var hasMore bool
		var err error
		if st.kind == txiqTencent {
			var raw []tencent.Clip
			raw, hasMore, err = st.txCli.ListChannel(ctx, chID, nextPage)
			for _, c := range raw {
				clips = append(clips, txiqClip{
					ClipID: c.ClipID, Title: c.Title, Subtitle: c.Subtitle,
					CoverURL: c.CoverURL, UpdateInfo: c.UpdateInfo, Tag: c.Tag, PlayURL: c.PlayURL,
				})
			}
		} else {
			var raw []iqiyi.Clip
			raw, hasMore, err = st.iqCli.ListChannel(ctx, chID, nextPage)
			for _, c := range raw {
				clips = append(clips, txiqClip{
					ClipID: c.ClipID, Title: c.Title, Subtitle: c.Subtitle,
					CoverURL: c.CoverURL, UpdateInfo: c.UpdateInfo, Tag: c.Tag, PlayURL: c.PlayURL,
				})
			}
		}
		a.post(func() {
			if st.listGen != gen {
				return
			}
			st.loading = false
			if err != nil {
				st.errMsg = "加载失败：" + err.Error()
				a.redraw()
				return
			}
			st.errMsg = ""
			st.page = nextPage
			st.hasMore = hasMore
			if more {
				seen := make(map[string]struct{}, len(st.clips))
				for _, c := range st.clips {
					seen[c.ClipID] = struct{}{}
				}
				for _, c := range clips {
					if _, ok := seen[c.ClipID]; !ok {
						st.clips = append(st.clips, c)
					}
				}
			} else {
				st.clips = clips
			}
			a.redraw()
		})
	}()
}

func (a *app) txiqSearch(st *txiqApp, keyword string) {
	keyword = strings.TrimSpace(keyword)
	st.searchStr = keyword
	if keyword == "" {
		st.searching = false
		a.redraw()
		return
	}
	st.searching = true
	st.mineOpen = false
	st.loading = true
	st.errMsg = ""
	st.searchRes = nil
	st.scroll = ui.ScrollState{}
	st.searchGen++
	gen := st.searchGen
	a.redraw()

	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		defer cancel()
		var clips []txiqClip
		var err error
		if st.kind == txiqTencent {
			var raw []tencent.Clip
			raw, _, err = st.txCli.Search(ctx, keyword, 1)
			for _, c := range raw {
				clips = append(clips, txiqClip{
					ClipID: c.ClipID, Title: c.Title, Subtitle: c.Subtitle,
					CoverURL: c.CoverURL, UpdateInfo: c.UpdateInfo, Tag: c.Tag, PlayURL: c.PlayURL,
				})
			}
		} else {
			var raw []iqiyi.Clip
			raw, _, err = st.iqCli.Search(ctx, keyword, 1)
			for _, c := range raw {
				clips = append(clips, txiqClip{
					ClipID: c.ClipID, Title: c.Title, Subtitle: c.Subtitle,
					CoverURL: c.CoverURL, UpdateInfo: c.UpdateInfo, Tag: c.Tag, PlayURL: c.PlayURL,
				})
			}
		}
		a.post(func() {
			if st.searchGen != gen {
				return
			}
			st.loading = false
			if err != nil {
				st.errMsg = "搜索失败：" + err.Error()
			} else {
				st.searchRes = clips
			}
			a.redraw()
		})
	}()
}

func txiqCleanPlayerScript(kind txiqKind) string {
	var css string
	if kind == txiqTencent {
		css = `
html, body { background: #000 !important; overflow: hidden !important; margin: 0 !important; padding: 0 !important; }
#txp_player_container, .player-container, .player_container, .container-player, #player, .txp_player {
  position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important;
  max-width: 100vw !important; max-height: 100vh !important; z-index: 2147483000 !important; margin: 0 !important; padding: 0 !important;
}
.site_head, .site_header, .top-nav, .playlist-side, .playlist-wrap, .intro-wrapper, .comment-wrap, .footer,
.txp_ad, .txp_ad_container, .txp_ad_skip, .txp_watermark, .mod_ad, [class*="download"], [class*="app-guide"] {
  display: none !important;
}
`
	} else {
		css = `
html, body { background: #000 !important; overflow: hidden !important; margin: 0 !important; padding: 0 !important; }
#flashbox, .iqp-player, .iqp-player-pc, #player-container, .video-player-container, [data-player-hook="player"] {
  position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important;
  max-width: 100vw !important; max-height: 100vh !important; z-index: 2147483000 !important; margin: 0 !important; padding: 0 !important;
}
.qy-header, .qy-play-list, .qy-play-side, .qy-play-bottom, .qy-footer, .cupid-pause-max, .skippable-after,
[class*="ad-container"], [class*="download-guide"], [class*="client-guide"], .iqp-logo-box {
  display: none !important;
}
`
	}
	return fmt.Sprintf(`(function(){
  if (window.__versaCleanPlayer) return;
  window.__versaCleanPlayer = true;
  window.open = function(u){ if (u && typeof u === 'string' && /^https?:/i.test(u)) { location.href = u; } return null; };
  document.addEventListener('click', function(e){
    var a = e.target && e.target.closest ? e.target.closest('a[target="_blank"]') : null;
    if (a && a.href && /^https?:/i.test(a.href)) { e.preventDefault(); location.href = a.href; }
  }, true);
  function injectStyle(){
    if (document.getElementById('__versa_clean_css')) return;
    var root = document.head || document.documentElement;
    if (!root) return;
    var s = document.createElement('style');
    s.id = '__versa_clean_css';
    s.textContent = %q;
    root.appendChild(s);
  }
  injectStyle();
  document.addEventListener('DOMContentLoaded', injectStyle);
  window.__versaPause = function(){
    document.querySelectorAll('video, audio').forEach(function(m){ try { m.pause(); } catch(e){} });
  };
})();`, css)
}

func (a *app) txiqEnsurePlayerWV(st *txiqApp, initialURL string) *mygo.WebView {
	if a.win == nil {
		return nil
	}
	sess := a.txiqEnsureSession(st)
	if st.playerWV != nil {
		return st.playerWV
	}
	pageOpts := mygo.PageOptions{
		Session:         sess,
		UserAgentSuffix: safariUA,
		PreloadScript:   txiqCleanPlayerScript(st.kind),
	}
	if rules, err := customAdBlockRules(); err == nil && rules != nil {
		pageOpts.ContentRules = []*mygo.ContentRules{rules}
	}
	opts := mygo.WebViewOptions{
		URL:             initialURL,
		Page:            pageOpts,
		BackgroundColor: "#000000",
	}
	wv, err := a.win.NewWebView(opts)
	if err != nil {
		return nil
	}
	wv.Page().SetWindowOpenHandler(func(req mygo.WindowOpenRequest) *mygo.WindowOptions {
		target := strings.TrimSpace(req.URL)
		if strings.HasPrefix(target, "http://") || strings.HasPrefix(target, "https://") {
			a.post(func() {
				if st.playerWV == wv {
					_ = wv.Page().LoadURL(target)
				}
			})
		}
		return nil
	})
	st.playerWV = wv
	return wv
}

func (a *app) txiqOpenClip(st *txiqApp, clip txiqClip, startEpIdx int) {
	if st.player != nil && st.player.cancel != nil {
		st.player.cancel()
	}
	ps := &txiqPlayerState{
		clip:    clip,
		epIdx:   max(0, startEpIdx),
		loading: true,
		gen:     1,
	}
	st.player = ps
	st.mineOpen = false
	if clip.PlayURL != "" {
		a.txiqLoadStageURL(st, ps, clip.PlayURL)
	}
	a.redraw()

	ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
	ps.cancel = cancel
	go func() {
		defer cancel()
		var eps []txiqEpisode
		var err error
		if st.kind == txiqTencent {
			var detail tencent.ClipDetail
			detail, err = st.txCli.Episodes(ctx, clip.ClipID)
			for _, e := range detail.Episodes {
				eps = append(eps, txiqEpisode{
					VideoID: e.VideoID, Label: e.Label, Title: e.Title,
					Duration: e.Duration, PlayURL: e.PlayURL, IsVIP: e.IsVIP,
				})
			}
		} else {
			var detail iqiyi.ClipDetail
			detail, err = st.iqCli.Episodes(ctx, clip.ClipID, clip.PlayURL)
			for _, e := range detail.Episodes {
				eps = append(eps, txiqEpisode{
					VideoID: e.VideoID, Label: e.Label, Title: e.Title,
					Duration: e.Duration, PlayURL: e.PlayURL, IsVIP: e.IsVIP,
				})
			}
		}
		a.post(func() {
			if st.player != ps {
				return
			}
			ps.loading = false
			if err != nil && len(eps) == 0 {
				if clip.PlayURL != "" {
					eps = []txiqEpisode{{VideoID: clip.ClipID, Label: "正片", PlayURL: clip.PlayURL}}
				} else {
					ps.errMsg = "选集加载失败：" + err.Error()
					a.redraw()
					return
				}
			}
			ps.episodes = eps
			if ps.epIdx >= len(eps) {
				ps.epIdx = 0
			}
			if len(eps) > 0 {
				ep := eps[ps.epIdx]
				st.recordHistory(clip, ps.epIdx, ep.Label)
				if ep.PlayURL != "" && ep.PlayURL != ps.currentURL {
					a.txiqLoadStageURL(st, ps, ep.PlayURL)
				}
			}
			a.redraw()
		})
	}()
}

func (a *app) txiqLoadStageURL(st *txiqApp, ps *txiqPlayerState, targetURL string) {
	if targetURL == "" {
		return
	}
	ps.currentURL = targetURL
	if a.win == nil {
		return
	}
	if st.playerWV == nil {
		a.txiqEnsurePlayerWV(st, targetURL)
		return
	}
	u := targetURL
	a.post(func() {
		if st.playerWV != nil {
			_ = st.playerWV.Page().LoadURL(u)
		}
	})
}

func (a *app) txiqPlayEpisode(st *txiqApp, ps *txiqPlayerState, idx int) {
	if ps == nil || idx < 0 || idx >= len(ps.episodes) {
		return
	}
	ps.epIdx = idx
	ep := ps.episodes[idx]
	st.recordHistory(ps.clip, idx, ep.Label)
	a.txiqLoadStageURL(st, ps, ep.PlayURL)
	a.redraw()
}

func (a *app) txiqStopPlayer(st *txiqApp) {
	if st == nil {
		return
	}
	if st.player != nil {
		if st.player.cancel != nil {
			st.player.cancel()
		}
		st.player = nil
	}
	if st.playerWV != nil {
		wv := st.playerWV
		a.post(func() {
			_, _ = wv.Page().Eval("window.__versaPause && window.__versaPause()")
			_ = wv.Page().LoadURL("about:blank")
		})
	}
	if a.theater || a.fullScreen() {
		a.setFullScreen(false)
	}
}

func (a *app) txiqSuspend(st *txiqApp) {
	if st == nil {
		return
	}
	a.txiqCloseAuth(st)
	if st.playerWV != nil {
		wv := st.playerWV
		a.post(func() {
			_, _ = wv.Page().Eval("window.__versaPause && window.__versaPause()")
		})
	}
}

func (a *app) txiqClose(st *txiqApp) {
	if st == nil {
		return
	}
	a.txiqCloseAuth(st)
	a.txiqStopPlayer(st)
	if st.playerWV != nil {
		_ = st.playerWV.Page().LoadURL("about:blank")
		st.playerWV = nil
	}
}

func (a *app) txiqEscape(st *txiqApp) {
	if st == nil {
		return
	}
	if st.auth.open {
		a.txiqCloseAuth(st)
		return
	}
	if a.fullScreen() {
		a.setFullScreen(false)
		return
	}
	if a.theater {
		a.toggleTheater()
		return
	}
	if st.player != nil {
		a.txiqStopPlayer(st)
		a.redraw()
		return
	}
	if st.searching {
		st.searching = false
		st.searchStr = ""
		a.redraw()
		return
	}
}

func (a *app) txiqOpenAuth(st *txiqApp) {
	if st.auth.open {
		return
	}
	st.auth.open = true
	st.auth.errMsg = ""
	if a.win != nil {
		if st.auth.wv == nil {
			sess := a.txiqEnsureSession(st)
			wv, err := a.win.NewWebView(mygo.WebViewOptions{
				URL:  st.loginURL,
				Page: mygo.PageOptions{Session: sess},
			})
			if err != nil {
				st.auth.errMsg = "登录窗口打开失败：" + err.Error()
			} else {
				st.auth.wv = wv
			}
		} else {
			wv := st.auth.wv
			u := st.loginURL
			a.post(func() {
				if st.auth.wv == wv && st.auth.open {
					_ = wv.Page().LoadURL(u)
				}
			})
		}
	}
	a.redraw()
}

func (a *app) txiqCloseAuth(st *txiqApp) {
	if st == nil {
		return
	}
	st.auth.open = false
	if st.auth.wv != nil {
		_ = st.auth.wv.Page().LoadURL("about:blank")
	}
	a.txiqRefreshAuthStatus(st)
	a.redraw()
}

func (a *app) txiqTopRightAccount(c *ui.Context, st *txiqApp, nameW float32) {
	if st.loggedIn {
		name := strings.TrimSpace(st.nickname)
		if name == "" {
			name = st.name
		}
		on := st.mineOpen && st.player == nil
		btn := ui.ButtonBase(c.Key(st.prefix+"-account")).Height(32).Padding(0, 11, 0, 5).Gap(7).Radius(16).
			AlignItems(ui.Center).FocusRing(false).Label(tl(name))
		btn.Background(onOff(on || btn.Hovered(), pal.pillHoverBg, pal.pillBg)).
			Border(1, onOff(on, pal.accent.Alpha(0.5), pal.pillBorder)).Children(func() {
			ui.Box(c).Size(22, 22).Radius(11).Clip().Background(pal.accent.Alpha(0.16)).Center().Children(func() {
				ui.Image(c, st.logo).Size(16, 16)
			})
			rawText(c, name).FontSize(12.5).FontWeight(onOff(on, 600, 500)).TextColor(pal.text).SingleLine().MaxWidth(nameW)
		})
		if btn.Clicked() {
			a.txiqStopPlayer(st)
			st.searching = false
			st.mineOpen = true
			a.txiqRefreshAuthStatus(st)
			a.redraw()
		}
	} else {
		btn := ui.ButtonBase(c.Key(st.prefix+"-login")).Height(32).PaddingX(12).Gap(6).Radius(16).
			AlignItems(ui.Center).FocusRing(false).Label(tl("登录"))
		btn.Background(onOff(btn.Hovered(), pal.pillHoverBg, pal.pillBg)).Border(1, pal.pillBorder).Children(func() {
			ui.Icon(c, iconUser).Size(14, 14).TextColor(pal.text)
			ui.Text(c, tl("登录")).FontSize(12.5).FontWeight(500).TextColor(pal.text)
		})
		if btn.Clicked() {
			a.txiqOpenAuth(st)
		}
	}
}

// vodGridMetrics computes a unified 4-columns × 3-rows-per-page default grid
// shared across MangoTV, Tencent Video, and iQIYI.
func vodGridMetrics(winW, winH, leftPad, inset, gap float32, density string) (cols int, cardW, coverH float32) {
	cols = 4
	switch strings.ToLower(strings.TrimSpace(density)) {
	case "large", "loose", "spacious", "big":
		cols = 3
	case "compact", "dense", "small":
		cols = 5
	}
	if winW < 760 && cols > 2 {
		cols = 2
	}
	inner := max(float32(480), winW-leftPad-inset*2-barGutter)
	cardW = (inner - float32(cols-1)*gap) / float32(cols)
	// Target 3 full rows per viewport while keeping a balanced widescreen poster ratio.
	availH := max(float32(420), winH-topBarHeight-74)
	rowH := (availH - 2*14) / 3
	coverH = rowH - 48
	minH := cardW * 0.54
	maxH := cardW * 0.66
	if coverH < minH {
		coverH = minH
	}
	if coverH > maxH {
		coverH = maxH
	}
	return cols, cardW, coverH
}

func (a *app) txiqView(c *ui.Context, kind txiqKind) {
	st := a.ensureTxiq(kind)
	a.txiqEnsureActiveLoaded(kind)

	winW, winH := a.roomSize(c)
	hideWV := a.brandMenuOpen || a.settingsOpen || st.auth.open || a.upd.dialogOpen || a.customWeb.dialogOpen || a.hubUI.open

	ui.Box(c.Key(st.prefix+"-root")).Fill().Children(func() {
		a.mainVideo.background(c, pal.bg)

		if (a.theater || a.fullScreen()) && st.player != nil {
			ui.Column(c.Key(st.prefix+"-fs-root")).Fill().Background(ui.RGB(0, 0, 0)).Children(func() {
				bar := ui.Row(c.Key(st.prefix+"-fs-bar")).Height(36).Padding(0, 14).Gap(8).AlignItems(ui.Center).
					Background(ui.RGBA(12, 14, 18, 0.92))
				if a.theater && !a.fullScreen() {
					bar.DragWindow()
				}
				bar.Children(func() {
					exitLbl := onOff(a.fullScreen(), "退出全屏", "退出网页全屏")
					exitBtn := ui.ButtonBase(c.Key(st.prefix+"-fs-exit")).Height(26).Padding(0, 10, 0, 8).Radius(13).Gap(4).
						AlignItems(ui.Center).FocusRing(false).Background(ui.RGBA(255, 255, 255, 0.14)).Label(tl(exitLbl))
					exitBtn.Children(func() {
						ui.Icon(c, iconBack).Size(13, 13).TextColor(white)
						ui.Text(c, tl(exitLbl)).FontSize(12).TextColor(white).SingleLine()
					})
					if exitBtn.Clicked() {
						if a.fullScreen() {
							a.setFullScreen(false)
						} else {
							a.toggleTheater()
						}
					}
					rawText(c, st.player.clip.Title).FontSize(13).FontWeight(600).TextColor(white).SingleLine().Grow(1).Shrink(1).MinWidth(0)
					if st.player.epIdx >= 0 && st.player.epIdx < len(st.player.episodes) {
						ui.Box(c).Padding(2, 8).Radius(9).Background(pal.accent.Alpha(0.28)).Children(func() {
							rawText(c, st.player.episodes[st.player.epIdx].Label).FontSize(11).FontWeight(600).TextColor(white).SingleLine()
						})
					}
				})
				ui.Box(c).Grow(1).MinHeight(0).Background(ui.RGB(0, 0, 0)).Children(func() {
					if st.playerWV != nil {
						if hideWV {
							ui.WebView(c.Key(st.prefix+"-player-wv"), st.playerWV).Size(1, 1)
						} else {
							ui.WebView(c.Key(st.prefix+"-player-wv"), st.playerWV).Fill()
						}
					}
				})
			})
			return
		}

		if st.player == nil {
			a.txiqDock(c, st, winH)
		}
		a.topRight(c)

		ui.Column(c.Key(st.prefix+"-shell")).Fill().Children(func() {
			a.txiqTopBar(c, st)
			bodyPad := a.pageLeft()
			if st.player != nil {
				bodyPad = 0
			}
			ui.Column(c.Key(st.prefix+"-main-body")).Grow(1).MinHeight(0).PaddingStart(bodyPad).Children(func() {
				if st.player != nil {
					a.txiqPlayerView(c, st, hideWV)
				} else if st.mineOpen {
					a.txiqMineView(c, st, winW, winH)
				} else {
					a.txiqFeedView(c, st, winW, winH)
				}
			})
		})

		if st.auth.open {
			a.txiqAuthOverlay(c, st)
		}
	})
}

func (a *app) txiqDock(c *ui.Context, st *txiqApp, winH float32) {
	dock, look := a.dockFrame(c, st.prefix+"-dock", winH, len(st.channels)+2, 1)
	dock.Children(func() {
		if dockRow(c, st.prefix+"-dock:hist", iconHistory, "历史", a.hubUI.open, pal.accent, look, "") {
			a.openHubHistory()
		}
		ui.Box(c.Key(st.prefix+"-div-hist")).Height(1).Margin(2, 10).Background(pal.hairline)
		for i, ch := range st.channels {
			idx := i
			active := !st.searching && !st.mineOpen && st.activeCh == idx
			ico := iconDrama
			switch idx {
			case 0:
				ico = iconDrama
			case 1:
				ico = mgtvIconMovie
			case 2:
				ico = mgtvIconVariety
			case 3:
				ico = mgtvIconAnime
			case 4:
				ico = mgtvIconDoc
			}
			if dockRow(c, fmt.Sprintf("%s-dock:%d", st.prefix, idx), ico, ch.Name, active, pal.accent, look, "") {
				a.txiqLoadChannel(st, idx, false)
			}
		}
		if dockRow(c, st.prefix+"-dock:mine", iconUser, "我的", !st.searching && st.mineOpen, pal.accent, look, "") {
			st.searching = false
			st.mineOpen = true
			a.txiqRefreshAuthStatus(st)
			a.redraw()
		}
	})
}

func (a *app) txiqTopBar(c *ui.Context, st *txiqApp) {
	ui.Row(c.Key(st.prefix+"-topbar")).Height(topBarHeight).Padding(0, 8, 0, brandBarLeft()).Gap(4).AlignItems(ui.Center).DragWindow().Children(func() {
		a.topLeft(c, st.prefix+"-top-left", func() {
			if st.player != nil {
				title := st.player.clip.Title
				if iconButton(c.Key(st.prefix+"-back"), iconBack, 18, pal.muted, "返回").Clicked() {
					a.txiqStopPlayer(st)
					a.redraw()
					return
				}
				rawText(c, title).FontSize(14.5).FontWeight(600).
					TextColor(pal.text).SingleLine().Shrink(1).MinWidth(0).MaxWidth(260)
			} else if st.searching {
				if iconButton(c.Key(st.prefix+"-search-back"), iconBack, 18, pal.muted, "返回").Clicked() {
					st.searching = false
					st.searchStr = ""
					a.redraw()
				}
				rawText(c, "搜索「"+st.searchStr+"」").FontSize(14.5).FontWeight(600).
					TextColor(pal.text).SingleLine().Shrink(1).MinWidth(0).MaxWidth(240)
			} else {
				a.brandSwitcher(c)
			}
		})

		left, fieldW := a.searchField(c)
		a.globalSearchIconButton(c, left)
		focused := c.Focused(st.searchBox)
		field := ui.Row(c.Key(st.prefix+"-search-field")).Absolute().Top(10).Left(left).Width(fieldW).Height(36).
			Radius(10).Padding(0, 4, 0, 14).Gap(6).AlignItems(ui.Center).
			Background(onOff(focused, pal.searchFocus, pal.searchTint)).
			Border(1, onOff(focused, pal.focusBorder, pal.searchBorder)).
			Shadow(0, 6, 18, -8, pal.searchShadow)
		field.Children(func() {
			in := ui.TextInputBase(c.Key(st.prefix+"-search"), &st.searchStr).Bind(&st.searchBox).Grow(1).MinWidth(0).
				Placeholder(tl("搜索" + st.name + "电视剧、电影、综艺、动漫...")).FontSize(13.5).Label(tl("搜索"))
			if in.Submitted() {
				a.txiqSearch(st, st.searchStr)
			}
			if st.searchStr != "" {
				if iconButton(c.Key(st.prefix+"-search-clear"), iconClose, 12, pal.muted, "清空搜索").Clicked() {
					st.searchStr = ""
				}
			}
			ui.Box(c).Width(1).Height(16).Background(pal.hairline)
			goBtn := ui.ButtonBase(c.Key(st.prefix+"-go")).Height(30).PaddingX(12).Gap(5).Radius(7).
				AlignItems(ui.Center).FocusRing(false).Label(tl("搜索按钮"))
			if goBtn.Hovered() {
				goBtn.Background(pal.hover)
			}
			goBtn.Children(func() {
				ui.Icon(c, iconSearch).Size(14, 14).TextColor(onOff(goBtn.Hovered(), pal.accent, pal.text))
				if fieldW >= searchIconW {
					ui.Text(c, tl("搜索")).FontSize(13).FontWeight(600).TextColor(onOff(goBtn.Hovered(), pal.accent, pal.text)).SingleLine()
				}
			})
			if goBtn.Clicked() {
				a.txiqSearch(st, st.searchStr)
			}
		})
	})
}

func (a *app) txiqFeedView(c *ui.Context, st *txiqApp, winW, winH float32) {
	inset := biliFeedInset(winW)
	list := st.clips
	if st.searching {
		list = st.searchRes
	}

	ui.Scroll(c.Key(st.prefix+"-feed-scroll")).Grow(1).MinHeight(0).TrackScroll(&st.scroll).
		Padding(8, inset+barGutter, 28, inset).Gap(14).Children(func() {
		// Clean single-row toolbar (channel selector lives in left dock only)
		ui.Row(c.Key(st.prefix+"-toolbar")).AlignItems(ui.Center).Gap(8).Children(func() {
			if !st.searching {
				rawText(c, st.channels[st.activeCh].Name).FontSize(17).FontWeight(700).TextColor(pal.strong).SingleLine()
			} else {
				rawText(c, fmt.Sprintf("搜索「%s」共 %d 条结果", st.searchStr, len(list))).FontSize(13.5).FontWeight(600).TextColor(pal.strong)
			}
			ui.Box(c).Grow(1)
			a.biliGridDensityBar(c, st.prefix)
			if !st.searching {
				rb := ui.ButtonBase(c.Key(st.prefix+"-refresh-pill")).Row().Height(32).PaddingX(12).Gap(5).Radius(16).
					AlignItems(ui.Center).FocusRing(false).Cursor(ui.CursorPointer).Shrink(0).
					Background(pal.pillBg).Border(1, pal.pillBorder).Label(tl("换一换"))
				if rb.Hovered() {
					rb.Background(pal.pillHoverBg)
				}
				rb.Children(func() {
					spinningRefresh(c, rb, iconRefresh, 13).TextColor(onOff(rb.Hovered(), pal.accent, pal.text))
					ui.Text(c, tl("换一换")).FontSize(12.5).FontWeight(500).TextColor(onOff(rb.Hovered(), pal.accent, pal.text)).SingleLine()
				})
				if rb.Clicked() {
					a.txiqLoadChannel(st, st.activeCh, false)
				}
			}
		})

		if st.loading && len(list) == 0 {
			ui.Column(c).Padding(80, 0).Center().Gap(10).Children(func() {
				ui.Spinner(c).Size(24, 24).TextColor(pal.accent)
				ui.Text(c, tl("正在加载"+st.name+"内容…")).FontSize(13).TextColor(pal.muted)
			})
			return
		}
		if st.errMsg != "" && len(list) == 0 {
			ui.Column(c).Padding(80, 0).Center().Gap(10).Children(func() {
				rawText(c, st.errMsg).FontSize(13.5).TextColor(pal.muted)
				retry := ui.ButtonBase(c.Key(st.prefix+"-list-retry")).Height(32).PaddingX(16).Radius(8).Center().Background(pal.accent).FocusRing(false)
				retry.Children(func() { ui.Text(c, tl("重试")).FontSize(12.5).FontWeight(600).TextColor(white) })
				if retry.Clicked() {
					if st.searching {
						a.txiqSearch(st, st.searchStr)
					} else {
						a.txiqLoadChannel(st, st.activeCh, false)
					}
				}
			})
			return
		}
		if len(list) == 0 {
			ui.Column(c).Padding(80, 0).Center().Children(func() {
				ui.Text(c, tl("暂无内容")).FontSize(13.5).TextColor(pal.muted)
			})
			return
		}

		gap := float32(16)
		cols, cardW, coverH := vodGridMetrics(winW, winH, a.pageLeft(), inset, gap, a.biliGridDensity)
		for i := 0; i < len(list); i += cols {
			end := min(i+cols, len(list))
			ui.Row(c.Key(fmt.Sprintf("%s-row-%d", st.prefix, i))).Gap(gap).Children(func() {
				for j := i; j < end; j++ {
					a.txiqCard(c, st, list[j], j, cardW, coverH)
				}
			})
		}
		if !st.searching && st.hasMore {
			ui.Row(c).Center().Padding(8, 0, 16, 0).Children(func() {
				moreBtn := ui.ButtonBase(c.Key(st.prefix+"-load-more")).Height(34).PaddingX(20).Radius(17).Center().FocusRing(false).
					Background(pal.pillBg).Border(1, pal.pillBorder).Label(tl("加载更多"))
				moreBtn.Children(func() {
					lbl := onOff(st.loading, "正在加载…", "加载更多")
					ui.Text(c, tl(lbl)).FontSize(12.5).TextColor(pal.text)
				})
				if moreBtn.Clicked() && !st.loading {
					a.txiqLoadChannel(st, st.activeCh, true)
				}
			})
		}
	})
}

func (a *app) txiqCard(c *ui.Context, st *txiqApp, clip txiqClip, idx int, cardW, coverH float32) {
	card := ui.ButtonBase(c.Key(fmt.Sprintf("%s-card-%s-%d", st.prefix, clip.ClipID, idx))).
		Column().Width(cardW).Gap(6).Radius(12).FocusRing(false).Cursor(ui.CursorPointer).
		Label(tl(clip.Title))
	hov := card.Hovered()
	card.Children(func() {
		poster := ui.Box(c).Width(cardW).Height(coverH).Radius(11).Clip().Background(pal.raised).
			Border(1, onOff(hov, pal.accent.Alpha(0.55), pal.hairline))
		if hov {
			poster.Shadow(0, 10, 22, -8, pal.cardShadow)
		}
		poster.Children(func() {
			if clip.CoverURL != "" {
				if bmp := st.img.get(clip.CoverURL); bmp != nil {
					ui.Image(c, bmp).Fill().Fit(ui.Cover).Transition(coverFade)
				}
			}
			if clip.UpdateInfo != "" {
				ui.Box(c).Absolute().Right(6).Bottom(6).Padding(2, 6).Radius(5).
					Background(ui.RGBA(0, 0, 0, 0.68)).Children(func() {
					rawText(c, clip.UpdateInfo).FontSize(10.5).FontWeight(600).TextColor(white).SingleLine()
				})
			}
			if clip.Tag != "" {
				ui.Box(c).Absolute().Left(6).Top(6).Padding(2, 6).Radius(5).
					Background(pal.accent.Alpha(0.88)).Children(func() {
					rawText(c, clip.Tag).FontSize(10).FontWeight(600).TextColor(white).SingleLine()
				})
			}
		})
		rawText(c, clip.Title).FontSize(13.5).FontWeight(600).TextColor(pal.strong).SingleLine()
		if clip.Subtitle != "" {
			rawText(c, clip.Subtitle).FontSize(11.5).TextColor(pal.muted).SingleLine()
		}
	})
	if card.Clicked() {
		a.txiqOpenClip(st, clip, 0)
	}
}

func (a *app) txiqMineView(c *ui.Context, st *txiqApp, winW, winH float32) {
	inset := biliFeedInset(winW)
	ui.Scroll(c.Key(st.prefix+"-mine-scroll")).Grow(1).MinHeight(0).TrackScroll(&st.mineScroll).
		Padding(8, inset+barGutter, 28, inset).Gap(16).Children(func() {
		ui.Row(c).Padding(14, 18).Radius(14).Gap(14).AlignItems(ui.Center).
			Background(pal.raised).Border(1, pal.hairline).Children(func() {
			ui.Box(c).Size(44, 44).Radius(22).Clip().Background(pal.accent.Alpha(0.14)).Center().Children(func() {
				ui.Image(c, st.logo).Size(32, 32)
			})
			ui.Column(c).Gap(3).Grow(1).Children(func() {
				title := onOff(st.loggedIn, st.name+"已登录", st.name+"未登录")
				if st.loggedIn && st.nickname != "" {
					title = st.nickname
				}
				rawText(c, title).FontSize(15).FontWeight(700).TextColor(pal.strong).SingleLine()
				sub := fmt.Sprintf("本地收藏 %d 部 · 观看历史 %d 条", len(st.lib.Favorites), len(st.lib.History))
				rawText(c, sub).FontSize(12).TextColor(pal.muted).SingleLine()
			})
			if st.loggedIn {
				outBtn := ui.ButtonBase(c.Key(st.prefix+"-mine-logout")).Height(30).PaddingX(12).Radius(15).Center().FocusRing(false).
					Background(pal.hover).Label(tl("退出登录"))
				outBtn.Children(func() { ui.Text(c, tl("退出登录")).FontSize(12).TextColor(pal.muted) })
				if outBtn.Clicked() {
					a.txiqLogout(st)
				}
			} else {
				inBtn := ui.ButtonBase(c.Key(st.prefix+"-mine-login")).Height(30).PaddingX(14).Radius(15).Center().FocusRing(false).
					Background(pal.accent).Label(tl("登录账号"))
				inBtn.Children(func() { ui.Text(c, tl("登录账号")).FontSize(12).FontWeight(600).TextColor(white) })
				if inBtn.Clicked() {
					a.txiqOpenAuth(st)
				}
			}
		})

		ui.Row(c).Gap(8).AlignItems(ui.Center).Children(func() {
			for idx, lbl := range []string{fmt.Sprintf("我的收藏 (%d)", len(st.lib.Favorites)), fmt.Sprintf("观看历史 (%d)", len(st.lib.History))} {
				tabIdx := idx
				on := st.mineTab == tabIdx
				tb := ui.ButtonBase(c.Key(fmt.Sprintf("%s-mine-tab-%d", st.prefix, tabIdx))).Height(32).PaddingX(14).Radius(16).Center().FocusRing(false).
					Background(onOff(on, pal.accent, pal.pillBg)).Border(1, onOff(on, pal.accent, pal.pillBorder)).Label(tl(lbl))
				tb.Children(func() {
					rawText(c, lbl).FontSize(12.5).FontWeight(onOff(on, 600, 500)).TextColor(onOff(on, white, pal.text)).SingleLine()
				})
				if tb.Clicked() {
					st.mineTab = tabIdx
					a.redraw()
				}
			}
		})

		gap := float32(16)
		cols, cardW, coverH := vodGridMetrics(winW, winH, a.pageLeft(), inset, gap, a.biliGridDensity)
		if st.mineTab == 0 {
			if len(st.lib.Favorites) == 0 {
				ui.Column(c).Padding(60, 0).Center().Children(func() {
					ui.Text(c, tl("还没有收藏内容，在播放页点击「收藏」即可加入这里")).FontSize(13).TextColor(pal.muted)
				})
				return
			}
			for i := 0; i < len(st.lib.Favorites); i += cols {
				end := min(i+cols, len(st.lib.Favorites))
				ui.Row(c.Key(fmt.Sprintf("%s-fav-row-%d", st.prefix, i))).Gap(gap).Children(func() {
					for j := i; j < end; j++ {
						a.txiqCard(c, st, st.lib.Favorites[j], j, cardW, coverH)
					}
				})
			}
			return
		}

		if len(st.lib.History) == 0 {
			ui.Column(c).Padding(60, 0).Center().Children(func() {
				ui.Text(c, tl("暂无观看历史")).FontSize(13).TextColor(pal.muted)
			})
			return
		}
		for i, h := range st.lib.History {
			item := h
			row := ui.ButtonBase(c.Key(fmt.Sprintf("%s-hist-%d", st.prefix, i))).Row().Padding(10, 12).Gap(12).Radius(12).
				AlignItems(ui.Center).FocusRing(false).Cursor(ui.CursorPointer).
				Background(pal.raised).Border(1, pal.hairline).Label(tl(item.Clip.Title))
			if row.Hovered() {
				row.Background(pal.hover)
			}
			row.Children(func() {
				ui.Box(c).Size(108, 64).Radius(8).Clip().Background(pal.hover).Children(func() {
					if item.Clip.CoverURL != "" {
						if bmp := st.img.get(item.Clip.CoverURL); bmp != nil {
							ui.Image(c, bmp).Fill().Fit(ui.Cover)
						}
					}
				})
				ui.Column(c).Gap(4).Grow(1).MinWidth(0).Children(func() {
					rawText(c, item.Clip.Title).FontSize(14).FontWeight(600).TextColor(pal.strong).SingleLine()
					sub := "观看到 " + item.EpLabel
					if item.EpLabel == "" {
						sub = "继续播放"
					}
					rawText(c, sub).FontSize(12).TextColor(pal.muted).SingleLine()
				})
				rawText(c, item.WatchedAt.Format("01-02 15:04")).FontSize(11.5).TextColor(pal.faint).SingleLine()
			})
			if row.Clicked() {
				a.txiqOpenClip(st, item.Clip, item.EpIdx)
			}
		}
	})
}

func (a *app) txiqPlayerView(c *ui.Context, st *txiqApp, hideWV bool) {
	ps := st.player
	if ps == nil {
		return
	}
	ui.Row(c.Key(st.prefix+"-watch-layout")).Grow(1).MinHeight(0).Padding(8, 20, 20, 20).Gap(16).AlignItems(ui.Stretch).Children(func() {
		// Left column: clean ad-free video stage
		ui.Column(c.Key(st.prefix+"-watch-left")).Grow(1).Shrink(1).MinWidth(0).MinHeight(0).Gap(10).Clip().Children(func() {
			ui.Row(c).Height(30).Gap(8).AlignItems(ui.Center).Children(func() {
				if ps.epIdx >= 0 && ps.epIdx < len(ps.episodes) {
					ui.Box(c).Padding(2, 9).Radius(10).Background(pal.accent.Alpha(0.16)).Children(func() {
						rawText(c, ps.episodes[ps.epIdx].Label).FontSize(11.5).FontWeight(600).TextColor(pal.accent).SingleLine()
					})
				}
				if ps.clip.Subtitle != "" {
					rawText(c, ps.clip.Subtitle).FontSize(12).TextColor(pal.muted).SingleLine().Grow(1).Shrink(1).MinWidth(0)
				} else {
					ui.Box(c).Grow(1)
				}
				if iconButton(c.Key(st.prefix+"-watch-theater"), onOff(a.theater, iconUnfill, iconFillWindow), 16, pal.text, "网页全屏").Clicked() {
					a.toggleTheater()
				}
				if iconButton(c.Key(st.prefix+"-watch-fs"), onOff(a.fullScreen(), iconShrink, iconExpand), 16, pal.text, "全屏").Clicked() {
					a.toggleFullScreen()
				}
			})

			ui.Box(c.Key(st.prefix+"-video-stage")).Grow(1).MinHeight(0).Radius(14).Clip().Background(ui.RGB(0, 0, 0)).Children(func() {
				if st.playerWV != nil {
					if hideWV {
						ui.WebView(c.Key(st.prefix+"-player-wv"), st.playerWV).Size(1, 1)
					} else {
						ui.WebView(c.Key(st.prefix+"-player-wv"), st.playerWV).Fill()
					}
				} else {
					ui.Column(c).Fill().Center().Gap(8).Children(func() {
						ui.Spinner(c).Size(24, 24).TextColor(white)
						ui.Text(c, tl("正在准备"+st.name+"播放器…")).FontSize(13).TextColor(ui.RGBA(255, 255, 255, 0.8))
					})
				}
			})
		})

		// Right column: Bilibili-style native episode drawer
		ui.Column(c.Key(st.prefix+"-ep-panel")).Width(320).Shrink(0).MinHeight(0).Padding(14).Gap(10).Radius(14).Clip().
			Background(pal.raised).Border(1, pal.hairline).Children(func() {
			ui.Row(c).AlignItems(ui.Center).Gap(8).Children(func() {
				ui.Text(c, tl("选集")).FontSize(14.5).FontWeight(700).TextColor(pal.strong).Grow(1)
				fav := st.isFavorite(ps.clip.ClipID)
				favBtn := ui.ButtonBase(c.Key(st.prefix+"-fav-btn")).Height(26).PaddingX(10).Radius(13).Gap(4).
					AlignItems(ui.Center).FocusRing(false).
					Background(onOff(fav, pal.accent.Alpha(0.18), pal.hover)).
					Border(1, onOff(fav, pal.accent.Alpha(0.5), pal.hairline)).Label(tl(onOff(fav, "已收藏", "收藏")))
				favBtn.Children(func() {
					ui.Icon(c, iconStar).Size(12, 12).TextColor(onOff(fav, pal.accent, pal.muted))
					ui.Text(c, tl(onOff(fav, "已收藏", "收藏"))).FontSize(11.5).FontWeight(600).TextColor(onOff(fav, pal.accent, pal.text)).SingleLine()
				})
				if favBtn.Clicked() {
					a.txiqToggleFavorite(st, ps.clip)
				}
				rawText(c, fmt.Sprintf("共 %d 集", len(ps.episodes))).FontSize(12).TextColor(pal.muted)
			})
			ui.Box(c).Height(1).Background(pal.hairline)
			if ps.loading && len(ps.episodes) == 0 {
				ui.Column(c).Grow(1).Center().Children(func() {
					ui.Spinner(c).Size(20, 20).TextColor(pal.accent)
				})
				return
			}
			ui.Scroll(c.Key(st.prefix+"-ep-scroll")).Grow(1).MinHeight(0).TrackScroll(&ps.epScroll).Gap(6).Children(func() {
				for i, ep := range ps.episodes {
					idx := i
					active := idx == ps.epIdx
					row := ui.ButtonBase(c.Key(fmt.Sprintf("%s-ep-%d", st.prefix, idx))).Row().Padding(9, 11).Gap(8).Radius(10).
						AlignItems(ui.Center).FocusRing(false).Cursor(ui.CursorPointer).
						Background(onOff(active, pal.accent.Alpha(0.16), pal.hover)).
						Border(1, onOff(active, pal.accent.Alpha(0.45), pal.hairline)).
						Label(tl(ep.Label))
					if !active && row.Hovered() {
						row.Background(pal.press)
					}
					row.Children(func() {
						rawText(c, ep.Label).FontSize(12.5).FontWeight(onOff(active, 700, 600)).
							TextColor(onOff(active, pal.accent, pal.strong)).SingleLine()
						if ep.Title != "" && ep.Title != ep.Label {
							rawText(c, ep.Title).FontSize(11.5).TextColor(pal.muted).SingleLine().Grow(1).Shrink(1).MinWidth(0)
						} else {
							ui.Box(c).Grow(1)
						}
						if ep.IsVIP {
							ui.Box(c).Padding(1, 5).Radius(4).Background(pal.accent.Alpha(0.2)).Children(func() {
								ui.Text(c, tl("VIP")).FontSize(10).FontWeight(700).TextColor(pal.accent).SingleLine()
							})
						}
						if ep.Duration != "" {
							rawText(c, ep.Duration).FontSize(11).TextColor(pal.faint).SingleLine()
						}
					})
					if row.Clicked() && !active {
						a.txiqPlayEpisode(st, ps, idx)
					}
				}
			})
		})
	})
}

func (a *app) txiqAuthOverlay(c *ui.Context, st *txiqApp) {
	ui.Box(c.Key(st.prefix+"-auth-backdrop")).Absolute().Top(0).Left(0).Right(0).Bottom(0).
		Background(ui.RGBA(0, 0, 0, 0.52)).Center().ZIndex(60).Children(func() {
		ui.Column(c.Key(st.prefix+"-auth-dialog")).Width(820).Height(580).Radius(16).Clip().
			Background(pal.popover).Border(1, pal.hairline).Shadow(0, 16, 40, 0, ui.RGBA(0, 0, 0, 0.32)).Children(func() {
			ui.Row(c).Height(48).Padding(0, 14, 0, 16).Gap(10).AlignItems(ui.Center).Background(pal.raised).Children(func() {
				ui.Image(c, st.logo).Size(20, 20)
				ui.Text(c, tl("登录"+st.name+"账号（支持扫码 / VIP 权益同步）")).FontSize(13.5).FontWeight(600).TextColor(pal.strong).Grow(1)
				doneBtn := ui.ButtonBase(c.Key(st.prefix+"-auth-done")).Height(28).PaddingX(12).Radius(14).Center().FocusRing(false).
					Background(pal.accent).Label(tl("已完成登录"))
				doneBtn.Children(func() { ui.Text(c, tl("已完成登录")).FontSize(12).FontWeight(600).TextColor(white) })
				if doneBtn.Clicked() {
					a.txiqCloseAuth(st)
				}
				if iconButton(c.Key(st.prefix+"-auth-close"), iconClose, 16, pal.muted, "关闭").Clicked() {
					a.txiqCloseAuth(st)
				}
			})
			if st.auth.errMsg != "" {
				ui.Column(c).Grow(1).Center().Children(func() {
					rawText(c, st.auth.errMsg).FontSize(13).TextColor(pal.muted)
				})
			} else if st.auth.wv != nil {
				ui.WebView(c.Key(st.prefix+"-auth-wv"), st.auth.wv).Grow(1)
			}
		})
	})
}
