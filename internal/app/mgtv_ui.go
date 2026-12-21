package app

import (
	"context"
	"encoding/json"
	"fmt"
	"os"
	"strings"
	"sync"
	"time"

	"github.com/egoist/mygo"
	"github.com/egoist/mygo/ui"

	"douyin/internal/media"
	"douyin/internal/mgtv"
)

var mgtvAccent = ui.Hex("#FF6A00")

var (
	mgtvIconVariety = strokeIcon(`<path d="M12 3l1.9 4.5L19 9l-3.8 3.2 1.2 4.8L12 14.4 7.6 17l1.2-4.8L5 9l5.1-1.5z"/>`)
	mgtvIconMovie   = strokeIcon(`<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M7 5v14"/><path d="M17 5v14"/><path d="M3 10h4"/><path d="M17 10h4"/><path d="M3 14h4"/><path d="M17 14h4"/>`)
	mgtvIconAnime   = strokeIcon(`<circle cx="12" cy="12" r="9"/><path d="M8.5 10.5h.01"/><path d="M15.5 10.5h.01"/><path d="M9 15c1.5 1.3 4.5 1.3 6 0"/>`)
	mgtvIconDoc     = strokeIcon(`<circle cx="12" cy="12" r="9"/><path d="M3.6 9h16.8"/><path d="M3.6 15h16.8"/><path d="M12 3a13 13 0 0 0 0 18"/><path d="M12 3a13 13 0 0 1 0 18"/>`)
	mgtvIconKids    = strokeIcon(`<path d="M12 4a6 6 0 0 0-6 6v3a4 4 0 0 0 4 4h4a4 4 0 0 0 4-4v-3a6 6 0 0 0-6-6z"/><path d="M9 11h.01"/><path d="M15 11h.01"/><path d="M10 14c.8.7 3.2.7 4 0"/>`)
)

type mgtvSavedAccount struct {
	Cookie string `json:"cookie,omitempty"`
}

type mgtvHistoryEntry struct {
	Clip      mgtv.Clip `json:"clip"`
	EpIndex   int       `json:"epIndex"`
	EpLabel   string    `json:"epLabel,omitempty"`
	WatchedAt int64     `json:"watchedAt"`
}

type mgtvSavedLibrary struct {
	Favorites []mgtv.Clip        `json:"favorites,omitempty"`
	History   []mgtvHistoryEntry `json:"history,omitempty"`
}

type mgtvPlayerState struct {
	clip      mgtv.Clip
	detail    mgtv.ClipDetail
	epIdx     int
	quality   string
	playInfo  mgtv.PlayInfo
	pl        players
	loading   bool
	errMsg    string
	paused    bool
	dragging  bool
	dragFrac  float32
	lastMove  time.Time
	hudHover  bool
	speed     float64
	cancel    context.CancelFunc
	gen       int
	epScroll  ui.ScrollState
}

type mgtvAuthModal struct {
	open   bool
	wv     *mygo.WebView
	status string
	cancel context.CancelFunc
}

type mgtvApp struct {
	owner       *app
	cli         *mgtv.Client
	img         *images
	cookieFile  string
	libraryFile string

	channelID int
	mineOpen  bool
	mineTab   int // 0: 我的收藏, 1: 最近观看
	mineBusy  bool
	profile   mgtv.UserProfile
	favorites []mgtv.Clip
	cloudFavs []mgtv.Clip
	history   []mgtvHistoryEntry
	cloudHist []mgtv.Clip
	mineScroll ui.ScrollState

	page      int
	hasMore   bool
	loading   bool
	errMsg    string
	clips     []mgtv.Clip
	feedGen   int

	searching     bool
	searchQuery   string
	searchDraft   string
	searchBox     ui.Handle
	searchFieldEl ui.Element
	searchHits    []mgtv.Clip
	searchErr     string
	searchBusy    bool

	player *mgtvPlayerState
	auth   mgtvAuthModal

	scroll ui.ScrollState
	mu     sync.Mutex
}

func mgtvAccountFilePath(fallbackDir string) string {
	return appPrivateDataPath(fallbackDir, "mgtv-account.json")
}

func mgtvLibraryFilePath(fallbackDir string) string {
	return appPrivateDataPath(fallbackDir, "mgtv-library.json")
}

func (a *app) ensureMGTV() *mgtvApp {
	if a.mg != nil {
		return a.mg
	}
	mg := &mgtvApp{
		owner:       a,
		cli:         mgtv.NewClient(),
		img:         newImages(a.fetchImage, a.post),
		cookieFile:  mgtvAccountFilePath(a.hgDir()),
		libraryFile: mgtvLibraryFilePath(a.hgDir()),
		channelID:   mgtv.Channels[0].ID,
	}
	mg.loadSavedAccount()
	mg.loadLibrary()
	a.mg = mg
	if mg.cli.LoggedIn() {
		a.mgtvSyncMine(false)
	}
	return mg
}

func (mg *mgtvApp) loadLibrary() {
	if mg.libraryFile == "" {
		return
	}
	raw, err := os.ReadFile(mg.libraryFile)
	if err != nil {
		return
	}
	var lib mgtvSavedLibrary
	if json.Unmarshal(raw, &lib) == nil {
		mg.favorites = lib.Favorites
		mg.history = lib.History
	}
}

func (mg *mgtvApp) saveLibrary() {
	if mg.libraryFile == "" {
		return
	}
	lib := mgtvSavedLibrary{
		Favorites: mg.favorites,
		History:   mg.history,
	}
	if raw, err := json.MarshalIndent(lib, "", "  "); err == nil {
		_ = os.WriteFile(mg.libraryFile, raw, 0o600)
	}
}

func (mg *mgtvApp) isFavorited(clipID string) bool {
	for _, f := range mg.favorites {
		if f.ClipID == clipID {
			return true
		}
	}
	for _, f := range mg.cloudFavs {
		if f.ClipID == clipID {
			return true
		}
	}
	return false
}

func (a *app) mgtvToggleFavorite(clip mgtv.Clip) {
	mg := a.ensureMGTV()
	for i, f := range mg.favorites {
		if f.ClipID == clip.ClipID {
			mg.favorites = append(mg.favorites[:i], mg.favorites[i+1:]...)
			mg.saveLibrary()
			a.toast = "已取消收藏「" + clip.Title + "」"
			a.redraw()
			return
		}
	}
	mg.favorites = append([]mgtv.Clip{clip}, mg.favorites...)
	mg.saveLibrary()
	a.toast = "已收藏「" + clip.Title + "」到芒果TV·我的"
	a.redraw()
}

func (a *app) mgtvRecordHistory(clip mgtv.Clip, epIdx int, epLabel string) {
	mg := a.ensureMGTV()
	if clip.ClipID == "" {
		return
	}
	entry := mgtvHistoryEntry{
		Clip:      clip,
		EpIndex:   epIdx,
		EpLabel:   epLabel,
		WatchedAt: time.Now().Unix(),
	}
	out := make([]mgtvHistoryEntry, 0, len(mg.history)+1)
	out = append(out, entry)
	for _, h := range mg.history {
		if h.Clip.ClipID != clip.ClipID {
			out = append(out, h)
		}
		if len(out) >= 60 {
			break
		}
	}
	mg.history = out
	mg.saveLibrary()
}

func (a *app) mgtvSyncMine(showNotice bool) {
	mg := a.ensureMGTV()
	if !mg.cli.LoggedIn() || mg.mineBusy {
		return
	}
	mg.mineBusy = true
	a.redraw()
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		prof, _ := mg.cli.FetchProfile(ctx)
		favs, _ := mg.cli.FetchCollections(ctx)
		hist, _ := mg.cli.FetchWatchHistory(ctx)
		a.post(func() {
			mg.mineBusy = false
			if prof.Nickname != "" {
				mg.profile = prof
			}
			if len(favs) > 0 {
				mg.cloudFavs = favs
			}
			if len(hist) > 0 {
				mg.cloudHist = hist
			}
			if showNotice {
				a.toast = "已同步芒果TV账号与收藏"
			}
			a.redraw()
		})
	}()
}

func (a *app) mgtvLogout() {
	mg := a.ensureMGTV()
	mg.saveAccount("")
	mg.profile = mgtv.UserProfile{}
	mg.cloudFavs = nil
	mg.cloudHist = nil
	a.toast = "已退出芒果TV账号"
	a.redraw()
}

func (mg *mgtvApp) loadSavedAccount() {
	if mg.cookieFile == "" {
		return
	}
	raw, err := os.ReadFile(mg.cookieFile)
	if err != nil {
		return
	}
	var acct mgtvSavedAccount
	if json.Unmarshal(raw, &acct) == nil && strings.TrimSpace(acct.Cookie) != "" {
		mg.cli.SetCookie(acct.Cookie)
	}
}

func (mg *mgtvApp) saveAccount(cookie string) {
	mg.cli.SetCookie(cookie)
	if mg.cookieFile == "" {
		return
	}
	if raw, err := json.MarshalIndent(mgtvSavedAccount{Cookie: strings.TrimSpace(cookie)}, "", "  "); err == nil {
		_ = os.WriteFile(mg.cookieFile, raw, 0o600)
	}
}

func (mg *mgtvApp) inputFocused(c *ui.Context) bool {
	return c.Focused(mg.searchBox)
}

func (a *app) mgtvEnsureActiveLoaded() {
	mg := a.ensureMGTV()
	if len(mg.clips) == 0 && !mg.loading && mg.errMsg == "" {
		a.mgtvLoadChannel(mg.channelID, true)
	}
}

func (a *app) mgtvLoadChannel(channelID int, reset bool) {
	mg := a.ensureMGTV()
	mg.searching = false
	mg.mineOpen = false
	if reset {
		mg.channelID = channelID
		mg.page = 1
		mg.clips = nil
		mg.errMsg = ""
		mg.hasMore = false
	} else {
		mg.page++
	}
	mg.loading = true
	mg.feedGen++
	gen := mg.feedGen
	page := mg.page
	a.redraw()

	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		defer cancel()
		items, more, err := mg.cli.ListChannel(ctx, channelID, page, 24)
		a.post(func() {
			if mg.feedGen != gen {
				return
			}
			mg.loading = false
			if err != nil {
				mg.errMsg = "加载失败：" + err.Error()
			} else {
				mg.errMsg = ""
				mg.hasMore = more
				if reset {
					mg.clips = items
				} else {
					mg.clips = append(mg.clips, items...)
				}
			}
			a.redraw()
		})
	}()
}

func (a *app) mgtvRunSearch(query string) {
	mg := a.ensureMGTV()
	q := strings.TrimSpace(query)
	if q == "" {
		mg.searching = false
		a.redraw()
		return
	}
	mg.searching = true
	mg.mineOpen = false
	mg.searchQuery = q
	mg.searchDraft = q
	mg.searchBusy = true
	mg.searchErr = ""
	mg.searchHits = nil
	mg.feedGen++
	gen := mg.feedGen
	a.redraw()

	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		hits, err := mg.cli.Search(ctx, q)
		a.post(func() {
			if mg.feedGen != gen {
				return
			}
			mg.searchBusy = false
			if err != nil {
				mg.searchErr = "搜索失败：" + err.Error()
			} else {
				mg.searchHits = hits
			}
			a.redraw()
		})
	}()
}

func (a *app) mgtvOpenClip(clip mgtv.Clip) {
	mg := a.ensureMGTV()
	a.mgtvStopPlayer()
	st := &mgtvPlayerState{
		clip:     clip,
		loading:  true,
		speed:    a.rateOf(modeMGTV),
		lastMove: time.Now(),
	}
	if st.speed <= 0 {
		st.speed = 1.0
	}
	mg.player = st
	a.redraw()

	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		defer cancel()
		detail, err := mg.cli.Episodes(ctx, clip.ClipID, 1, 60)
		a.post(func() {
			if mg.player != st {
				return
			}
			if err != nil || len(detail.Episodes) == 0 {
				if clip.VideoID != "" {
					detail = mgtv.ClipDetail{
						ClipID: clip.ClipID,
						Title:  clip.Title,
						Total:  1,
						Episodes: []mgtv.Episode{{
							VideoID:  clip.VideoID,
							ClipID:   clip.ClipID,
							Label:    "正片",
							Title:    clip.Title,
							CoverURL: clip.CoverURL,
						}},
					}
				} else {
					st.loading = false
					if err != nil {
						st.errMsg = "获取剧集失败：" + err.Error()
					} else {
						st.errMsg = "暂无可播放剧集"
					}
					a.redraw()
					return
				}
			}
			st.detail = detail
			a.mgtvPlayEpisode(st, 0, "")
		})
	}()
}

func (a *app) mgtvPlayEpisode(st *mgtvPlayerState, idx int, preferQuality string) {
	mg := a.ensureMGTV()
	if st == nil || idx < 0 || idx >= len(st.detail.Episodes) {
		return
	}
	if st.cancel != nil {
		st.cancel()
		st.cancel = nil
	}
	st.pl.close()
	st.pl = players{}
	st.epIdx = idx
	st.loading = true
	st.errMsg = ""
	st.paused = false
	st.dragging = false
	st.lastMove = time.Now()
	st.gen++
	gen := st.gen
	ep := st.detail.Episodes[idx]
	a.mgtvRecordHistory(st.clip, idx, ep.Label)
	ctx, cancel := context.WithCancel(context.Background())
	st.cancel = cancel
	a.redraw()

	go func() {
		rctx, rcancel := context.WithTimeout(ctx, 14*time.Second)
		info, err := mg.cli.ResolveStream(rctx, ep.VideoID, preferQuality)
		rcancel()
		if err != nil {
			a.post(func() {
				if mg.player != st || st.gen != gen {
					return
				}
				st.loading = false
				st.errMsg = err.Error()
				a.redraw()
			})
			return
		}
		native := a.win != nil && media.NativeAvailable
		opts := media.StreamOptions{
			Headers:    info.Headers,
			SplitAudio: true,
		}
		pl, err := openStreamPlayers(ctx, info.StreamURL, opts, native, true)
		if err != nil && native && ctx.Err() == nil {
			pl, err = openStreamPlayers(ctx, info.StreamURL, opts, false, true)
		}
		a.post(func() {
			if mg.player != st || st.gen != gen {
				pl.close()
				return
			}
			st.loading = false
			if err != nil {
				st.errMsg = "播放流打开失败：" + err.Error()
				a.redraw()
				return
			}
			st.playInfo = info
			st.quality = info.Quality
			st.pl = pl
			gain, muted := a.sound(modeMGTV)
			if pl.live != nil {
				pl.live.SetVolume(gain)
				pl.live.SetMuted(muted)
				pl.live.SetSpeed(st.speed)
				pl.live.Play()
			}
			if pl.vp != nil {
				pl.vp.Play()
			}
			st.paused = false
			st.lastMove = time.Now()
			a.redraw()
		})
	}()
}

func (a *app) mgtvTogglePlay() {
	if a.mg == nil || a.mg.player == nil || a.mg.player.pl.vp == nil {
		return
	}
	st := a.mg.player
	st.lastMove = time.Now()
	if st.paused {
		st.pl.vp.Play()
		if st.pl.live != nil {
			st.pl.live.Play()
		}
		st.paused = false
	} else {
		st.pl.vp.Pause()
		if st.pl.live != nil {
			st.pl.live.Pause()
		}
		st.paused = true
	}
	a.redraw()
}

func (a *app) mgtvSeekBy(delta time.Duration) {
	if a.mg == nil || a.mg.player == nil || a.mg.player.pl.live == nil {
		return
	}
	st := a.mg.player
	dur := st.pl.live.Duration()
	if dur <= 0 {
		return
	}
	target := st.pl.live.Position() + delta
	if target < 0 {
		target = 0
	}
	if target > dur {
		target = dur
	}
	st.lastMove = time.Now()
	st.pl.live.Seek(target)
	a.redraw()
}

func (a *app) mgtvStopPlayer() {
	if a.mg == nil || a.mg.player == nil {
		return
	}
	st := a.mg.player
	if st.cancel != nil {
		st.cancel()
		st.cancel = nil
	}
	st.pl.close()
	st.pl = players{}
	a.mg.player = nil
	if a.theater || a.fullScreen() {
		a.setFullScreen(false)
	}
}

func (a *app) mgtvSuspend() {
	a.mgtvCloseAuth()
	if a.mg != nil && a.mg.player != nil {
		st := a.mg.player
		if st.pl.vp != nil && !st.paused {
			st.pl.vp.Pause()
			if st.pl.live != nil {
				st.pl.live.Pause()
			}
			st.paused = true
		}
	}
}

func (a *app) mgtvClose() {
	a.mgtvCloseAuth()
	a.mgtvStopPlayer()
}

func (a *app) mgtvPlaying() bool {
	return a.mg != nil && a.mg.player != nil
}

func (a *app) mgtvActivelyPlaying() bool {
	return a.mg != nil && a.mg.player != nil && a.mg.player.pl.vp != nil && !a.mg.player.paused
}

func (a *app) mgtvApplyVolume(gain float64, muted bool) {
	if a.mg != nil && a.mg.player != nil && a.mg.player.pl.live != nil {
		a.mg.player.pl.live.SetVolume(gain)
		a.mg.player.pl.live.SetMuted(muted)
	}
}

func (a *app) mgtvApplySpeed(speed float64) {
	if a.mg != nil && a.mg.player != nil && a.mg.player.pl.live != nil {
		a.mg.player.speed = speed
		a.mg.player.pl.live.SetSpeed(speed)
	}
}

func (a *app) mgtvEscape() {
	if a.mg != nil && a.mg.auth.open {
		a.mgtvCloseAuth()
		return
	}
	if a.theater || a.fullScreen() {
		a.setFullScreen(false)
		return
	}
	if a.mg != nil && a.mg.player != nil {
		a.mgtvStopPlayer()
		a.redraw()
		return
	}
	if a.mg != nil && a.mg.searching {
		a.mg.searching = false
		a.redraw()
	}
}

// --- Official Embedded Login Modal for MangoTV VIP ---

func (a *app) mgtvOpenAuth() {
	mg := a.ensureMGTV()
	if a.win == nil {
		return
	}
	if mg.auth.cancel != nil {
		mg.auth.cancel()
		mg.auth.cancel = nil
	}
	if mg.auth.wv == nil {
		wv, err := a.win.NewWebView(mygo.WebViewOptions{
			URL: "https://www.mgtv.com/",
			Page: mygo.PageOptions{
				UserAgentSuffix: safariUA,
			},
			BackgroundColor: onOff(pal.dark, "#12141a", "#ffffff"),
		})
		if err != nil {
			a.toast = "无法打开芒果TV登录窗口：" + err.Error()
			return
		}
		mg.auth.wv = wv
	} else {
		_ = mg.auth.wv.Page().LoadURL("https://www.mgtv.com/")
	}
	mg.auth.open = true
	mg.auth.status = "请在下方芒果TV页面点击右上角登录（支持扫码/手机登录），成功后将自动识别"
	ctx, cancel := context.WithCancel(context.Background())
	mg.auth.cancel = cancel
	go func() {
		tk := time.NewTicker(1500 * time.Millisecond)
		defer tk.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case <-tk.C:
				list, err := siteCookies("mgtv.com")
				if err != nil {
					continue
				}
				ck, ok := extractMGTVCookie(list, time.Now())
				if ok {
					a.post(func() {
						mg.saveAccount(ck)
						a.mgtvCloseAuth()
						a.mgtvSyncMine(false)
						a.toast = "芒果TV账号已同步（VIP 清晰度与收藏已解锁）"
						if mg.player != nil {
							a.mgtvPlayEpisode(mg.player, mg.player.epIdx, "")
						}
					})
					return
				}
			}
		}
	}()
	a.redraw()
}

func extractMGTVCookie(list []mygo.Cookie, now time.Time) (string, bool) {
	seen := make(map[string]string)
	var pairs []string
	for _, ck := range list {
		host := strings.TrimPrefix(strings.ToLower(strings.TrimSpace(ck.Domain)), ".")
		if host != "mgtv.com" && !strings.HasSuffix(host, ".mgtv.com") {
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
	for _, key := range []string{"mgtv_session", "HDCN", "pm_user", "uuid"} {
		if seen[key] != "" && (seen["mgtv_session"] != "" || seen["HDCN"] != "") {
			return full, true
		}
	}
	return full, false
}

func (a *app) mgtvImportAuthNow() {
	mg := a.ensureMGTV()
	go func() {
		list, err := siteCookies("mgtv.com")
		if err != nil {
			return
		}
		ck, _ := extractMGTVCookie(list, time.Now())
		a.post(func() {
			if ck == "" {
				mg.auth.status = "尚未检测到芒果TV登录凭证，请先完成页面登录"
				a.redraw()
				return
			}
			mg.saveAccount(ck)
			a.mgtvCloseAuth()
			a.mgtvSyncMine(false)
			a.toast = "已导入芒果TV登录状态"
			if mg.player != nil {
				a.mgtvPlayEpisode(mg.player, mg.player.epIdx, "")
			}
		})
	}()
}

func (a *app) mgtvCloseAuth() {
	if a.mg == nil {
		return
	}
	if a.mg.auth.cancel != nil {
		a.mg.auth.cancel()
		a.mg.auth.cancel = nil
	}
	a.mg.auth.open = false
	if a.mg.auth.wv != nil {
		_ = a.mg.auth.wv.Page().LoadURL("about:blank")
	}
	a.redraw()
}

// --- Native Bilibili-Consistent UI, Motion & Interactions ---

func mgtvChannelIcon(id int) *ui.SVG {
	switch id {
	case 1:
		return mgtvIconVariety
	case 2:
		return iconDrama
	case 3:
		return mgtvIconMovie
	case 50:
		return mgtvIconAnime
	case 51:
		return mgtvIconDoc
	case 10:
		return mgtvIconKids
	default:
		return iconCompass
	}
}

func (a *app) mgtvView(c *ui.Context) {
	mg := a.ensureMGTV()
	a.mgtvEnsureActiveLoaded()

	// Keyboard shortcuts while watching (matching Bilibili player)
	if mg.player != nil && !mg.inputFocused(c) && !mg.auth.open && !a.settingsOpen {
		c.OnShortcut(0, ui.KeySpace, func() { a.mgtvTogglePlay() })
		c.OnShortcut(0, ui.KeyLeft, func() { a.mgtvSeekBy(-5 * time.Second) })
		c.OnShortcut(0, ui.KeyRight, func() { a.mgtvSeekBy(5 * time.Second) })
		c.OnShortcut(0, ui.KeyF, func() { a.toggleFullScreen() })
	}

	winW, winH := a.roomSize(c)
	ui.Box(c.Key("mgtv-root")).Fill().Children(func() {
		a.mainVideo.background(c, pal.bg)

		// Pure theater / fullscreen stage (matching biliView)
		if (a.theater || a.fullScreen()) && mg.player != nil {
			ui.Row(c.Key("mgtv-theater-row")).Fill().AlignItems(ui.Stretch).Children(func() {
				a.mgtvPlayerStage(c, mg, mg.player, true)
			})
			return
		}

		// Native Bilibili floating glass Dock (auto-collapse/hover-expand with spring motion)
		if mg.player == nil {
			a.mgtvDock(c, mg, winH)
		}
		a.topRight(c)

		ui.Column(c.Key("mgtv-shell")).Fill().Children(func() {
			a.mgtvTopBar(c, mg)
			bodyPad := a.pageLeft()
			if mg.player != nil {
				bodyPad = 0
			}
			ui.Column(c.Key("mgtv-main-body")).Grow(1).MinHeight(0).PaddingStart(bodyPad).Children(func() {
				if mg.player != nil {
					a.mgtvPlayerView(c, mg, mg.player, winW)
				} else if mg.mineOpen {
					a.mgtvMineView(c, mg, winW)
				} else {
					a.mgtvFeedView(c, mg, winW, winH)
				}
			})
		})

		if mg.auth.open {
			a.mgtvAuthOverlay(c, mg)
		}
	})
}

// mgtvDock reuses the exact same native dockFrame + dockRow as Bilibili so the
// floating glass left rail has identical geometry, hover expansion and animation.
func (a *app) mgtvDock(c *ui.Context, mg *mgtvApp, winH float32) {
	dock, look := a.dockFrame(c, "mgtv-dock", winH, len(mgtv.Channels)+2, 1)
	dock.Children(func() {
		if dockRow(c, "mgtv-dock:hist", iconHistory, "历史", a.hubUI.open, pal.accent, look, "") {
			a.openHubHistory()
		}
		ui.Box(c.Key("mgtv-div-hist")).Height(1).Margin(2, 10).Background(pal.hairline)
		for _, ch := range mgtv.Channels {
			channel := ch
			active := !mg.searching && !mg.mineOpen && mg.channelID == channel.ID
			if dockRow(c, fmt.Sprintf("mgtv-dock:%d", channel.ID), mgtvChannelIcon(channel.ID), channel.Name, active, pal.accent, look, "") {
				a.mgtvLoadChannel(channel.ID, true)
			}
		}
		if dockRow(c, "mgtv-dock:mine", iconUser, "我的", !mg.searching && mg.mineOpen, pal.accent, look, "") {
			mg.searching = false
			mg.mineOpen = true
			if mg.cli.LoggedIn() {
				a.mgtvSyncMine(false)
			}
			a.redraw()
		}
	})
}

// mgtvTopBar mirrors biliTopBar 1:1: topLeft brandSwitcher/back, centered
// floating searchField with clear + search button, and shared topRight controls.
func (a *app) mgtvTopBar(c *ui.Context, mg *mgtvApp) {
	ui.Row(c.Key("mgtv-topbar")).Height(topBarHeight).Padding(0, 8, 0, brandBarLeft()).Gap(4).AlignItems(ui.Center).DragWindow().Children(func() {
		a.topLeft(c, "mgtv-top-left", func() {
			if mg.player != nil {
				title := mg.player.clip.Title
				if iconButton(c.Key("mgtv-back"), iconBack, 18, pal.muted, "返回").Clicked() {
					a.mgtvStopPlayer()
					a.redraw()
					return
				}
				rawText(c, title).FontSize(14.5).FontWeight(600).
					TextColor(pal.text).SingleLine().Shrink(1).MinWidth(0).MaxWidth(260)
			} else if mg.searching {
				if iconButton(c.Key("mgtv-search-back"), iconBack, 18, pal.muted, "返回").Clicked() {
					mg.searching = false
					a.redraw()
				}
				rawText(c, "搜索「"+mg.searchQuery+"」").FontSize(14.5).FontWeight(600).
					TextColor(pal.text).SingleLine().Shrink(1).MinWidth(0).MaxWidth(240)
			} else {
				a.brandSwitcher(c)
			}
		})

		left, fieldW := a.searchField(c)
		a.globalSearchIconButton(c, left)
		focused := c.Focused(mg.searchBox)
		field := ui.Row(c.Key("mgtv-search-field")).Absolute().Top(10).Left(left).Width(fieldW).Height(36).
			Radius(10).Padding(0, 4, 0, 14).Gap(6).AlignItems(ui.Center).
			Background(onOff(focused, pal.searchFocus, pal.searchTint)).
			Border(1, onOff(focused, pal.focusBorder, pal.searchBorder)).
			Shadow(0, 6, 18, -8, pal.searchShadow)
		mg.searchFieldEl = field
		field.Children(func() {
			in := ui.TextInputBase(c.Key("mgtv-search"), &mg.searchDraft).Bind(&mg.searchBox).Grow(1).MinWidth(0).
				Placeholder(tl("搜索芒果TV综艺、电视剧、电影...")).FontSize(13.5).Label(tl("搜索"))
			if in.Submitted() {
				a.mgtvRunSearch(mg.searchDraft)
			}
			if mg.searchDraft != "" {
				if iconButton(c.Key("mgtv-search-clear"), iconClose, 12, pal.muted, "清空搜索").Clicked() {
					mg.searchDraft = ""
				}
			}
			ui.Box(c).Width(1).Height(16).Background(pal.hairline)
			goBtn := ui.ButtonBase(c.Key("mgtv-go")).Height(30).PaddingX(12).Gap(5).Radius(7).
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
				a.mgtvRunSearch(mg.searchDraft)
			}
		})
	})
}

// mgtvFeedView matches biliHomeView: BewlyCat/Bilibili single-row pill toolbar
// (channel pills left, VIP account + grid density switcher + spinning 换一换 right)
// above a crisp responsive poster grid with smooth coverFade transitions.
func (a *app) mgtvFeedView(c *ui.Context, mg *mgtvApp, winW, winH float32) {
	inset := biliFeedInset(winW)
	items := mg.clips
	if mg.searching {
		items = mg.searchHits
	}

	ui.Scroll(c.Key("mgtv-feed-scroll")).Grow(1).MinHeight(0).TrackScroll(&mg.scroll).
		Padding(8, inset+barGutter, 28, inset).Gap(14).Children(func() {
		// Clean single-row toolbar (channel selector lives in left dock only)
		ui.Row(c.Key("mgtv-toolbar")).AlignItems(ui.Center).Gap(8).Children(func() {
			if !mg.searching {
				chName := "芒果TV"
				for _, ch := range mgtv.Channels {
					if ch.ID == mg.channelID {
						chName = ch.Name
						break
					}
				}
				rawText(c, chName).FontSize(17).FontWeight(700).TextColor(pal.strong).SingleLine()
			} else {
				rawText(c, fmt.Sprintf("找到 %d 条芒果TV结果", len(items))).FontSize(13.5).FontWeight(600).TextColor(pal.muted)
			}

			ui.Box(c).Grow(1)

			// Reuse Bilibili's exact grid density switcher
			a.biliGridDensityBar(c, "mgtv")

			if !mg.searching {
				rb := ui.ButtonBase(c.Key("mgtv-refresh-pill")).Row().Height(32).PaddingX(12).Gap(5).Radius(16).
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
					a.mgtvLoadChannel(mg.channelID, true)
				}
			}
		})

		if mg.errMsg != "" && !mg.searching {
			a.biliErrorBanner(c, "mgtv-feed", mg.errMsg, func() { a.mgtvLoadChannel(mg.channelID, true) })
		}
		if mg.searchErr != "" && mg.searching {
			a.biliErrorBanner(c, "mgtv-search", mg.searchErr, func() { a.mgtvRunSearch(mg.searchQuery) })
		}

		// Unified 4 columns × 3 rows per page default grid across MGTV / Tencent / iQIYI
		gap := float32(16)
		cols, cardW, coverH := vodGridMetrics(winW, winH, a.pageLeft(), inset, gap, a.biliGridDensity)

		// Skeleton loading state (matching Bilibili smooth shimmer feel)
		if (mg.loading && len(items) == 0) || mg.searchBusy {
			for r := 0; r < 3; r++ {
				ui.Row(c.Key(fmt.Sprintf("mgtv-skel-%d", r))).Gap(gap).Children(func() {
					for col := 0; col < cols; col++ {
						ui.Column(c).Width(cardW).Gap(7).Children(func() {
							ui.Box(c).Width(cardW).Height(coverH).Radius(11).Background(pal.hover)
							ui.Box(c).Width(cardW * 0.72).Height(13).Radius(6).Background(pal.hover)
							ui.Box(c).Width(cardW * 0.48).Height(10).Radius(5).Background(pal.pillBg)
						})
					}
				})
			}
			return
		}

		if len(items) == 0 {
			ui.Box(c).Height(220).Center().Children(func() {
				ui.Text(c, tl("暂无匹配内容")).FontSize(14).TextColor(pal.muted)
			})
			return
		}

		for i := 0; i < len(items); i += cols {
			end := min(len(items), i+cols)
			ui.Row(c.Key(fmt.Sprintf("mgtv-row-%d", i))).Gap(gap).AlignItems(ui.Stretch).Children(func() {
				for j := i; j < end; j++ {
					clip := items[j]
					card := ui.ButtonBase(c.Key("mgtv-clip:"+clip.ClipID)).Column().Width(cardW).Gap(7).
						FocusRing(false).Cursor(ui.CursorPointer).Label(tl(clip.Title))
					hov := card.Hovered()
					card.Children(func() {
						poster := ui.Box(c).Width(cardW).Height(coverH).Radius(12).Clip().
							Background(pal.press).Border(1, onOff(hov, pal.accent.Alpha(0.55), pal.hairline))
						if hov {
							poster.Shadow(0, 12, 26, -10, pal.cardShadow)
						}
						poster.Children(func() {
							if clip.CoverURL != "" {
								if bmp := mg.img.get(clip.CoverURL); bmp != nil {
									ui.Image(c, bmp).Absolute().Top(0).Left(0).Right(0).Bottom(0).Fit(ui.Cover).Transition(coverFade)
								}
							}
							// Subtle bottom gradient scrim for clean metadata legibility
							ui.Box(c).Absolute().Left(0).Right(0).Bottom(0).Height(52).
								Gradient(ui.RGBA(0, 0, 0, 0), ui.RGBA(0, 0, 0, 0.72), 180).PassThrough()
							if clip.IsVIP {
								ui.Box(c).Absolute().Top(8).Right(8).Padding(2, 7).Radius(6).Background(pal.accent).Children(func() {
									ui.Text(c, tl("VIP")).FontSize(10.5).FontWeight(700).TextColor(white).SingleLine()
								})
							}
							if clip.Score != "" && clip.Score != "0" && clip.Score != "0.0" {
								ui.Box(c).Absolute().Bottom(8).Left(8).Padding(2, 6).Radius(5).Background(ui.RGBA(0, 0, 0, 0.58)).Children(func() {
									rawText(c, clip.Score+" 分").FontSize(10.5).FontWeight(700).TextColor(ui.Hex("#ffb84d")).SingleLine()
								})
							}
							if clip.UpdateInfo != "" {
								ui.Box(c).Absolute().Bottom(8).Right(8).Padding(2, 7).Radius(5).Background(ui.RGBA(0, 0, 0, 0.62)).Children(func() {
									rawText(c, clip.UpdateInfo).FontSize(10.5).FontWeight(500).TextColor(white).SingleLine()
								})
							}
						})
						rawText(c, clip.Title).FontSize(14).FontWeight(600).
							TextColor(onOff(hov, pal.accent, pal.strong)).SingleLine()
						if clip.Subtitle != "" {
							rawText(c, clip.Subtitle).FontSize(12).TextColor(pal.muted).SingleLine()
						}
					})
					if card.Clicked() {
						a.mgtvOpenClip(clip)
					}
				}
			})
		}

		if !mg.searching && mg.hasMore {
			ui.Row(c).Justify(ui.Center).Padding(10, 0).Children(func() {
				moreBtn := ui.ButtonBase(c.Key("mgtv-more")).Height(34).PaddingX(26).Radius(17).Center().
					FocusRing(false).Cursor(ui.CursorPointer).Background(pal.pillBg).Border(1, pal.pillBorder).
					Label(tl("加载更多"))
				if moreBtn.Hovered() {
					moreBtn.Background(pal.pillHoverBg)
				}
				moreBtn.Children(func() {
					ui.Text(c, tl(onOff(mg.loading, "加载中…", "加载更多"))).FontSize(12.5).FontWeight(600).
						TextColor(onOff(moreBtn.Hovered(), pal.accent, pal.text))
				})
				if moreBtn.Clicked() && !mg.loading {
					a.mgtvLoadChannel(mg.channelID, false)
				}
			})
		}
	})
}

func (a *app) mgtvPlayerView(c *ui.Context, mg *mgtvApp, st *mgtvPlayerState, winW float32) {
	epW := min(float32(348), max(268, winW*0.27))
	ui.Row(c.Key("mgtv-watch-layout")).Grow(1).MinHeight(0).AlignItems(ui.Stretch).Padding(8, 20, 20, 20).Gap(16).Children(func() {
		ui.Column(c.Key("mgtv-stage-col")).Grow(1).MinWidth(0).MinHeight(0).AlignItems(ui.Stretch).Gap(10).Children(func() {
			a.mgtvPlayerStage(c, mg, st, false)
		})

		// Right episode drawer styled identically to Bilibili's side panel
		ui.Column(c.Key("mgtv-ep-panel")).Width(epW).MinHeight(0).Clip().Radius(14).Padding(14).Gap(10).
			Background(pal.raised).Border(1, pal.hairline).Children(func() {
			ui.Row(c).AlignItems(ui.Center).Gap(8).Children(func() {
				ui.Text(c, tl("选集")).FontSize(15).FontWeight(700).TextColor(pal.strong).Grow(1)
				faved := mg.isFavorited(st.clip.ClipID)
				favBtn := ui.ButtonBase(c.Key("mgtv-watch-fav")).Row().Height(26).PaddingX(10).Gap(4).Radius(13).
					AlignItems(ui.Center).FocusRing(false).Cursor(ui.CursorPointer).
					Background(onOff(faved, pal.accent.Alpha(0.16), pal.pillBg)).
					Border(1, onOff(faved, pal.accent.Alpha(0.45), pal.pillBorder)).
					Label(tl(onOff(faved, "取消收藏", "收藏")))
				favBtn.Children(func() {
					ui.Icon(c, iconHeart).Size(12, 12).TextColor(onOff(faved, pal.accent, pal.muted))
					ui.Text(c, tl(onOff(faved, "已收藏", "收藏"))).FontSize(11.5).FontWeight(600).
						TextColor(onOff(faved, pal.accent, pal.text)).SingleLine()
				})
				if favBtn.Clicked() {
					a.mgtvToggleFavorite(st.clip)
				}
				rawText(c, fmt.Sprintf("共 %d 集", len(st.detail.Episodes))).FontSize(12).TextColor(pal.muted)
			})
			ui.Box(c).Height(1).Background(pal.hairline)
			ui.Scroll(c.Key("mgtv-ep-scroll")).Grow(1).MinHeight(0).TrackScroll(&st.epScroll).Gap(6).Children(func() {
				for i, ep := range st.detail.Episodes {
					idx := i
					active := idx == st.epIdx
					row := ui.ButtonBase(c.Key(fmt.Sprintf("mgtv-ep-%d", idx))).Row().Padding(9, 11).Gap(8).Radius(10).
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
						if ep.Title != "" {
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
						a.mgtvPlayEpisode(st, idx, st.quality)
					}
				}
			})
		})
	})
}

func (a *app) mgtvPlayerStage(c *ui.Context, mg *mgtvApp, st *mgtvPlayerState, full bool) {
	radius := onOff[float32](full, 0, 14)
	stage := ui.Box(c.Key("mgtv-video-stage")).Grow(1).MinHeight(0).Radius(radius).Clip().Background(ui.RGB(0, 0, 0))

	now := c.Now()
	if _, _, over := stage.PointerPosition(); over {
		if stage.Hovered() {
			st.lastMove = now
		}
	}
	wantControls := st.paused || st.dragging || st.hudHover || st.loading || st.errMsg != "" || now.Sub(st.lastMove) < controlsHideAfter
	if wantControls && !st.paused && !st.dragging && !st.hudHover {
		if left := controlsHideAfter - now.Sub(st.lastMove); left > 0 {
			c.After(left)
		}
	}
	alpha := stage.AnimateTo("mgtv-hud-alpha", onOff(wantControls, float32(1), 0), ui.Snappy)

	stage.HandleInput(func(ev ui.InputEvent) bool {
		if ev.Kind == ui.InputPointerMove {
			st.lastMove = time.Now()
		}
		return false
	})

	stage.Children(func() {
		if st.pl.vp != nil {
			a.mainVideo.video(c, st.pl.vp, false, ui.Element{}, radius).Fill().Fit(ui.Contain)
		} else if st.clip.CoverURL != "" {
			if bmp := mg.img.get(st.clip.CoverURL); bmp != nil {
				ui.Image(c, bmp).Fill().Fit(ui.Contain).Opacity(0.45).Transition(coverFade)
			}
		}

		// Click video area to toggle play/pause
		hit := ui.ButtonBase(c.Key("mgtv-stage-hit")).Absolute().Top(0).Left(0).Right(0).Bottom(62).FocusRing(false).Label(tl("播放或暂停"))
		if hit.Clicked() {
			a.mgtvTogglePlay()
		}

		// Top title overlay in theater / fullscreen (matching biliStageTopOverlay)
		if full && alpha > 0.02 {
			topBar := ui.Row(c.Key("mgtv-fs-top")).Absolute().Top(0).Left(0).Right(0).Height(56).
				Padding(0, 20).Gap(10).AlignItems(ui.Center).Opacity(alpha).
				Gradient(ui.RGBA(0, 0, 0, 0.72), ui.RGBA(0, 0, 0, 0), 180)
			if a.theater && !a.fullScreen() {
				topBar.DragWindow()
			}
			topBar.Children(func() {
				if iconButton(c.Key("mgtv-fs-back"), iconBack, 18, white, "退出全屏").Clicked() {
					a.setFullScreen(false)
				}
				rawText(c, st.clip.Title).FontSize(15).FontWeight(700).TextColor(white).SingleLine()
				if st.epIdx >= 0 && st.epIdx < len(st.detail.Episodes) {
					ep := st.detail.Episodes[st.epIdx]
					ui.Box(c).Padding(2, 9).Radius(10).Background(ui.RGBA(255, 255, 255, 0.16)).Children(func() {
						rawText(c, ep.Label).FontSize(12).FontWeight(600).TextColor(white).SingleLine()
					})
				}
			})
		}

		if st.loading {
			ui.Box(c).Absolute().Top(0).Left(0).Right(0).Bottom(0).Center().PassThrough().Children(func() {
				ui.Box(c).Padding(10, 18).Radius(12).Background(ui.RGBA(0, 0, 0, 0.72)).Children(func() {
					ui.Text(c, tl("正在解析芒果TV高清无广告直链…")).FontSize(13).TextColor(white)
				})
			})
		} else if st.errMsg != "" {
			ui.Box(c).Absolute().Top(0).Left(0).Right(0).Bottom(0).Center().Children(func() {
				ui.Column(c).Padding(18, 22).Radius(14).Gap(10).AlignItems(ui.Center).Background(ui.RGBA(12, 14, 20, 0.88)).Children(func() {
					rawText(c, st.errMsg).FontSize(13.5).TextColor(white)
					ui.Row(c).Gap(10).Children(func() {
						retry := ui.ButtonBase(c.Key("mgtv-retry")).Height(32).PaddingX(16).Radius(8).Center().Background(pal.accent).FocusRing(false)
						retry.Children(func() { ui.Text(c, tl("重试")).FontSize(12.5).FontWeight(600).TextColor(white) })
						if retry.Clicked() {
							a.mgtvPlayEpisode(st, st.epIdx, st.quality)
						}
						login := ui.ButtonBase(c.Key("mgtv-err-login")).Height(32).PaddingX(16).Radius(8).Center().Background(ui.RGBA(255, 255, 255, 0.14)).FocusRing(false)
						login.Children(func() { ui.Text(c, tl("登录芒果TV会员")).FontSize(12.5).FontWeight(600).TextColor(white) })
						if login.Clicked() {
							a.mgtvOpenAuth()
						}
					})
				})
			})
		}

		// Playback progress & auto-advance to next episode
		var pos, dur time.Duration
		if st.pl.live != nil {
			pos = st.pl.live.Position()
			dur = st.pl.live.Duration()
			if !st.paused {
				c.After(250 * time.Millisecond)
				if dur > 5*time.Second && pos >= dur-600*time.Millisecond && st.epIdx+1 < len(st.detail.Episodes) {
					a.mgtvPlayEpisode(st, st.epIdx+1, st.quality)
				}
			}
		}

		// Smoothly fading bottom glass HUD (matching biliControls)
		if alpha > 0.02 {
			hud := ui.Column(c.Key("mgtv-hud")).Absolute().Left(0).Right(0).Bottom(0).Padding(10, 16, 12, 16).Gap(7).
				Opacity(alpha).Gradient(ui.RGBA(0, 0, 0, 0), ui.RGBA(0, 0, 0, 0.82), 180)
			st.hudHover = hud.Hovered()
			hud.Children(func() {
				var frac float32
				if st.dragging {
					frac = st.dragFrac
				} else if dur > 0 {
					frac = clamp01(float32(pos) / float32(dur))
				}

				// Draggable seek bar with thumb dot
				bar := ui.Box(c.Key("mgtv-seek")).Height(14).Center().Cursor(ui.CursorPointer)
				barHov := bar.Hovered() || st.dragging
				trackW := bar.Bounds().W
				calcFrac := func(x float32) float32 {
					if trackW <= 0 {
						return 0
					}
					return clamp01(x / trackW)
				}
				bar.HandleInput(func(ev ui.InputEvent) bool {
					if dur <= 0 || st.pl.live == nil || trackW <= 0 {
						return false
					}
					switch ev.Kind {
					case ui.InputPointerDown:
						if ev.Button != 0 {
							return false
						}
						st.dragging = true
						st.dragFrac = calcFrac(ev.X)
						st.lastMove = time.Now()
						a.redraw()
						return true
					case ui.InputPointerMove:
						if st.dragging {
							st.dragFrac = calcFrac(ev.X)
							st.lastMove = time.Now()
							a.redraw()
							return true
						}
					case ui.InputPointerUp:
						if st.dragging {
							f := calcFrac(ev.X)
							st.dragging = false
							st.dragFrac = f
							st.pl.live.Seek(time.Duration(float64(dur) * float64(f)))
							st.lastMove = time.Now()
							a.redraw()
							return true
						}
					}
					return false
				})
				bar.Children(func() {
					trackH := onOff[float32](barHov, 5, 3.5)
					fillW := trackW * frac
					ui.Box(c).Fill().Height(trackH).Radius(trackH / 2).Background(ui.RGBA(255, 255, 255, 0.24)).Children(func() {
						if fillW > 0 {
							ui.Box(c).Width(fillW).Height(trackH).Radius(trackH / 2).Background(pal.accent)
						}
					})
					if barHov && trackW > 0 {
						dotX := max(float32(0), min(trackW-12, fillW-6))
						ui.Box(c).Absolute().Left(dotX).Top(1).Size(12, 12).Radius(6).Background(white).Shadow(0, 2, 6, 0, ui.RGBA(0, 0, 0, 0.45))
					}
				})

				// Controls row
				ui.Row(c).AlignItems(ui.Center).Gap(8).Children(func() {
					if iconButton(c.Key("mgtv-play-btn"), onOff(st.paused, iconPlay, iconPause), 16, white, onOff(st.paused, "播放", "暂停")).Clicked() {
						a.mgtvTogglePlay()
					}
					if st.epIdx+1 < len(st.detail.Episodes) {
						if iconButton(c.Key("mgtv-next-ep"), iconNext, 15, white, "下一集").Clicked() {
							a.mgtvPlayEpisode(st, st.epIdx+1, st.quality)
						}
					}
					shownPos := pos
					if st.dragging && dur > 0 {
						shownPos = time.Duration(float64(dur) * float64(st.dragFrac))
					}
					rawText(c, fmt.Sprintf("%s / %s", mgtvFmtDur(shownPos), mgtvFmtDur(dur))).FontSize(12).TextColor(ui.RGBA(255, 255, 255, 0.88)).SingleLine()

					ui.Box(c).Grow(1)

					// Speed pill (cycles 1.0x -> 1.25x -> 1.5x -> 2.0x)
					spLbl := fmt.Sprintf("%.2gx", st.speed)
					spBtn := ui.ButtonBase(c.Key("mgtv-speed")).Height(24).PaddingX(8).Radius(6).Center().FocusRing(false).
						Background(ui.RGBA(255, 255, 255, 0.14)).Label(tl("倍速"))
					spBtn.Children(func() { rawText(c, spLbl).FontSize(11).FontWeight(600).TextColor(white).SingleLine() })
					if spBtn.Clicked() {
						next := 1.0
						switch {
						case st.speed < 1.2:
							next = 1.25
						case st.speed < 1.45:
							next = 1.5
						case st.speed < 1.9:
							next = 2.0
						default:
							next = 1.0
						}
						a.mgtvApplySpeed(next)
						a.redraw()
					}

					// Quality chips
					for _, opt := range st.playInfo.Options {
						qName := opt.Name
						cur := qName == st.quality
						qb := ui.ButtonBase(c.Key("mgtv-q:"+qName)).Height(24).PaddingX(8).Radius(6).Center().FocusRing(false).
							Background(onOff(cur, pal.accent, ui.RGBA(255, 255, 255, 0.14))).Label(tl(qName))
						qb.Children(func() {
							rawText(c, qName).FontSize(11).FontWeight(onOff(cur, 700, 500)).TextColor(white).SingleLine()
						})
						if qb.Clicked() && !cur {
							a.mgtvPlayEpisode(st, st.epIdx, qName)
						}
					}

					if iconButton(c.Key("mgtv-theater-btn"), onOff(a.theater && !a.fullScreen(), iconUnfill, iconFillWindow), 16, white, onOff(a.theater && !a.fullScreen(), "退出网页全屏", "网页全屏")).Clicked() {
						a.toggleTheater()
					}
					if iconButton(c.Key("mgtv-full-btn"), onOff(a.fullScreen(), iconShrink, iconExpand), 16, white, onOff(a.fullScreen(), "退出全屏", "全屏")).Clicked() {
						a.toggleFullScreen()
					}
				})
			})
		}
	})
}

func (a *app) mgtvAuthOverlay(c *ui.Context, mg *mgtvApp) {
	scrim := ui.ButtonBase(c.Key("mgtv-auth-scrim")).Absolute().Top(0).Left(0).Right(0).Bottom(0).
		Background(ui.RGBA(0, 0, 0, 0.56)).ZIndex(85).FocusRing(false).Label(tl("关闭登录窗口"))
	if scrim.Clicked() {
		a.mgtvCloseAuth()
	}
	ui.Box(c.Key("mgtv-auth-wrap")).Absolute().Top(0).Left(0).Right(0).Bottom(0).ZIndex(86).Center().PassThrough().Children(func() {
		ui.Column(c.Key("mgtv-auth-card")).Width(820).Height(600).Radius(16).Clip().
			Background(pal.popover).Border(1, pal.popoverBd).Shadow(0, 20, 48, -8, pal.cardShadow).Children(func() {
			ui.Row(c).Height(46).Padding(0, 14).Gap(10).AlignItems(ui.Center).Background(pal.raised).Children(func() {
				ui.Image(c, mgtvLogo).Size(20, 20)
				ui.Text(c, tl("登录芒果TV账号")).FontSize(14.5).FontWeight(700).TextColor(pal.strong)
				rawText(c, mg.auth.status).FontSize(12).TextColor(pal.muted).SingleLine().Grow(1).Shrink(1).MinWidth(0)
				imp := ui.ButtonBase(c.Key("mgtv-auth-import")).Height(28).PaddingX(12).Radius(8).Center().Background(pal.accent).FocusRing(false)
				imp.Children(func() { ui.Text(c, tl("已完成登录，立即导入")).FontSize(12).FontWeight(600).TextColor(white).SingleLine() })
				if imp.Clicked() {
					a.mgtvImportAuthNow()
				}
				if iconButton(c.Key("mgtv-auth-close"), iconClose, 16, pal.muted, "关闭").Clicked() {
					a.mgtvCloseAuth()
				}
			})
			ui.Box(c).Height(1).Background(pal.hairline)
			if mg.auth.wv != nil {
				ui.WebView(c.Key("mgtv-auth-wv"), mg.auth.wv).Grow(1)
			}
		})
	})
}

func clamp01(v float32) float32 {
	if v < 0 {
		return 0
	}
	if v > 1 {
		return 1
	}
	return v
}

func mgtvFmtDur(d time.Duration) string {
	if d < 0 {
		d = 0
	}
	s := int(d.Seconds())
	h := s / 3600
	m := (s % 3600) / 60
	sec := s % 60
	if h > 0 {
		return fmt.Sprintf("%d:%02d:%02d", h, m, sec)
	}
	return fmt.Sprintf("%02d:%02d", m, sec)
}

// mgtvMergedFavorites merges local favorites with cloud-synced favorites without duplicates.
func (mg *mgtvApp) mgtvMergedFavorites() []mgtv.Clip {
	seen := make(map[string]bool)
	out := make([]mgtv.Clip, 0, len(mg.favorites)+len(mg.cloudFavs))
	for _, f := range mg.favorites {
		if f.ClipID != "" && !seen[f.ClipID] {
			seen[f.ClipID] = true
			out = append(out, f)
		}
	}
	for _, f := range mg.cloudFavs {
		if f.ClipID != "" && !seen[f.ClipID] {
			seen[f.ClipID] = true
			out = append(out, f)
		}
	}
	return out
}

// mgtvMergedHistory merges local watch history with cloud watch history.
func (mg *mgtvApp) mgtvMergedHistory() []mgtvHistoryEntry {
	seen := make(map[string]bool)
	out := make([]mgtvHistoryEntry, 0, len(mg.history)+len(mg.cloudHist))
	for _, h := range mg.history {
		if h.Clip.ClipID != "" && !seen[h.Clip.ClipID] {
			seen[h.Clip.ClipID] = true
			out = append(out, h)
		}
	}
	for _, ch := range mg.cloudHist {
		if ch.ClipID != "" && !seen[ch.ClipID] {
			seen[ch.ClipID] = true
			out = append(out, mgtvHistoryEntry{
				Clip:    ch,
				EpLabel: ch.UpdateInfo,
			})
		}
	}
	return out
}

// mgtvMineView mirrors biliMineView: account header card + underline tabs
// (我的收藏 / 最近观看) + Bilibili-style poster grid with 1-click resume & remove.
func (a *app) mgtvMineView(c *ui.Context, mg *mgtvApp, winW float32) {
	inset := biliFeedInset(winW)
	favs := mg.mgtvMergedFavorites()
	hist := mg.mgtvMergedHistory()
	logged := mg.cli.LoggedIn()

	ui.Scroll(c.Key("mgtv-mine-scroll")).Grow(1).MinHeight(0).TrackScroll(&mg.mineScroll).
		Padding(10, inset+barGutter, 28, inset).Gap(18).Children(func() {
		// Account card (matching Bilibili's Mine header card)
		ui.Row(c.Key("mgtv-mine-card")).Padding(18, 22).Gap(16).Radius(16).AlignItems(ui.Center).
			Background(pal.raised).Border(1, pal.hairline).Children(func() {
			ui.Box(c).Size(54, 54).Radius(27).Clip().Background(pal.accent.Alpha(0.16)).Center().Children(func() {
				if mg.profile.AvatarURL != "" {
					if bmp := mg.img.get(mg.profile.AvatarURL); bmp != nil {
						ui.Image(c, bmp).Fill().Fit(ui.Cover).Transition(coverFade)
					} else {
						ui.Image(c, mgtvLogo).Size(32, 32)
					}
				} else {
					ui.Image(c, mgtvLogo).Size(32, 32)
				}
			})
			ui.Column(c).Gap(4).Grow(1).Shrink(1).MinWidth(0).Children(func() {
				ui.Row(c).Gap(8).AlignItems(ui.Center).Children(func() {
					name := "未登录芒果TV账号"
					if logged {
						name = mg.profile.Nickname
						if name == "" {
							name = "芒果TV用户"
						}
					}
					rawText(c, name).FontSize(17).FontWeight(700).TextColor(pal.strong).SingleLine()
					if logged {
						lbl := mg.profile.VIPLabel
						if lbl == "" {
							lbl = "已登录"
						}
						ui.Box(c).Padding(2, 8).Radius(10).Background(pal.accent.Alpha(0.16)).Border(1, pal.accent.Alpha(0.4)).Children(func() {
							rawText(c, lbl).FontSize(11).FontWeight(700).TextColor(pal.accent).SingleLine()
						})
					}
				})
				sub := fmt.Sprintf("我的收藏 %d 部  ·  最近观看 %d 部", len(favs), len(hist))
				if !logged {
					sub += "  ·  登录后自动同步云端收藏与 VIP 蓝光权益"
				}
				rawText(c, sub).FontSize(12.5).TextColor(pal.muted).SingleLine()
			})
			if logged {
				syncBtn := ui.ButtonBase(c.Key("mgtv-mine-sync")).Row().Height(32).PaddingX(12).Gap(5).Radius(16).
					AlignItems(ui.Center).FocusRing(false).Cursor(ui.CursorPointer).
					Background(pal.pillBg).Border(1, pal.pillBorder).Label(tl("同步云端"))
				syncBtn.Children(func() {
					spinningRefresh(c, syncBtn, iconRefresh, 13).TextColor(pal.text)
					ui.Text(c, tl(onOff(mg.mineBusy, "同步中…", "同步云端"))).FontSize(12.5).FontWeight(500).TextColor(pal.text).SingleLine()
				})
				if syncBtn.Clicked() {
					a.mgtvSyncMine(true)
				}
				outBtn := ui.ButtonBase(c.Key("mgtv-mine-logout")).Height(32).PaddingX(12).Radius(16).Center().
					FocusRing(false).Cursor(ui.CursorPointer).Background(pal.pillBg).Border(1, pal.pillBorder).Label(tl("退出登录"))
				outBtn.Children(func() {
					ui.Text(c, tl("退出登录")).FontSize(12.5).TextColor(pal.muted).SingleLine()
				})
				if outBtn.Clicked() {
					a.mgtvLogout()
				}
			} else {
				inBtn := ui.ButtonBase(c.Key("mgtv-mine-login")).Height(34).PaddingX(16).Radius(17).Center().
					FocusRing(false).Cursor(ui.CursorPointer).Background(pal.accent).Label(tl("登录芒果TV"))
				inBtn.Children(func() {
					ui.Text(c, tl("登录芒果TV")).FontSize(13).FontWeight(600).TextColor(white).SingleLine()
				})
				if inBtn.Clicked() {
					a.mgtvOpenAuth()
				}
			}
		})

		// Bilibili-style underline tabs
		ui.Row(c.Key("mgtv-mine-tabs")).Gap(20).AlignItems(ui.Center).Children(func() {
			if a.biliUnderlineTab(c, "mgtv-tab-fav", fmt.Sprintf("我的收藏 (%d)", len(favs)), mg.mineTab == 0) {
				mg.mineTab = 0
			}
			if a.biliUnderlineTab(c, "mgtv-tab-hist", fmt.Sprintf("最近观看 (%d)", len(hist)), mg.mineTab == 1) {
				mg.mineTab = 1
			}
		})
		ui.Box(c).Height(1).Background(pal.hairline)

		cols, spec := biliGridLayout(winW, a.biliGridDensity)
		inner := max(480, winW-a.pageLeft()-inset*2-barGutter)
		gap := spec.gap
		cardW := (inner - float32(cols-1)*gap) / float32(cols)
		coverH := cardW * 1.36

		if mg.mineTab == 0 {
			if len(favs) == 0 {
				ui.Box(c).Height(220).Center().Children(func() {
					ui.Text(c, tl("暂无收藏内容，在播放页点击「收藏」即可加入追剧列表")).FontSize(13.5).TextColor(pal.muted)
				})
				return
			}
			for i := 0; i < len(favs); i += cols {
				end := min(len(favs), i+cols)
				ui.Row(c.Key(fmt.Sprintf("mgtv-fav-row-%d", i))).Gap(gap).AlignItems(ui.Stretch).Children(func() {
					for j := i; j < end; j++ {
						clip := favs[j]
						card := ui.ButtonBase(c.Key("mgtv-fav:"+clip.ClipID)).Column().Width(cardW).Gap(7).
							FocusRing(false).Cursor(ui.CursorPointer).Label(tl(clip.Title))
						hov := card.Hovered()
						card.Children(func() {
							ui.Box(c).Width(cardW).Height(coverH).Radius(12).Clip().
								Background(pal.press).Border(1, onOff(hov, pal.accent.Alpha(0.55), pal.hairline)).Children(func() {
								if clip.CoverURL != "" {
									if bmp := mg.img.get(clip.CoverURL); bmp != nil {
										ui.Image(c, bmp).Absolute().Top(0).Left(0).Right(0).Bottom(0).Fit(ui.Cover).Transition(coverFade)
									}
								}
								if clip.UpdateInfo != "" {
									ui.Box(c).Absolute().Bottom(8).Right(8).Padding(2, 7).Radius(5).Background(ui.RGBA(0, 0, 0, 0.65)).Children(func() {
										rawText(c, clip.UpdateInfo).FontSize(10.5).TextColor(white).SingleLine()
									})
								}
							})
							rawText(c, clip.Title).FontSize(14).FontWeight(600).
								TextColor(onOff(hov, pal.accent, pal.strong)).SingleLine()
						})
						if card.Clicked() {
							a.mgtvOpenClip(clip)
						}
					}
				})
			}
			return
		}

		// Tab 1: 最近观看
		if len(hist) == 0 {
			ui.Box(c).Height(220).Center().Children(func() {
				ui.Text(c, tl("暂无观看记录")).FontSize(13.5).TextColor(pal.muted)
			})
			return
		}
		for i := 0; i < len(hist); i += cols {
			end := min(len(hist), i+cols)
			ui.Row(c.Key(fmt.Sprintf("mgtv-hist-row-%d", i))).Gap(gap).AlignItems(ui.Stretch).Children(func() {
				for j := i; j < end; j++ {
					entry := hist[j]
					clip := entry.Clip
					card := ui.ButtonBase(c.Key("mgtv-hist:"+clip.ClipID)).Column().Width(cardW).Gap(7).
						FocusRing(false).Cursor(ui.CursorPointer).Label(tl(clip.Title))
					hov := card.Hovered()
					card.Children(func() {
						ui.Box(c).Width(cardW).Height(coverH).Radius(12).Clip().
							Background(pal.press).Border(1, onOff(hov, pal.accent.Alpha(0.55), pal.hairline)).Children(func() {
							if clip.CoverURL != "" {
								if bmp := mg.img.get(clip.CoverURL); bmp != nil {
									ui.Image(c, bmp).Absolute().Top(0).Left(0).Right(0).Bottom(0).Fit(ui.Cover).Transition(coverFade)
								}
							}
							if entry.EpLabel != "" {
								ui.Box(c).Absolute().Bottom(8).Right(8).Padding(2, 7).Radius(5).Background(ui.RGBA(0, 0, 0, 0.68)).Children(func() {
									rawText(c, "看到 "+entry.EpLabel).FontSize(10.5).TextColor(white).SingleLine()
								})
							}
						})
						rawText(c, clip.Title).FontSize(14).FontWeight(600).
							TextColor(onOff(hov, pal.accent, pal.strong)).SingleLine()
					})
					if card.Clicked() {
						a.mgtvOpenClip(clip)
					}
				}
			})
		}
	})
}
