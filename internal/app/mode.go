package app

import (
	"cmp"
	"context"
	"math"
	"path/filepath"
	"runtime"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/egoist/mygo/ui"

	"douyin/internal/bili"
	"douyin/internal/fq"
	"douyin/internal/hg"
	"douyin/internal/rr"
	"douyin/internal/tvbox"
	"douyin/internal/xm"
	"douyin/internal/yt"
)

// appMode selects which top-level product surface is active in the window.
type appMode uint8

// modeTikTok shows TikTok on MyDouyin's short-video surface: the same pages
// and player, with TikTok's state swapped in (swapVideoState).
const (
	modeDouyin appMode = iota
	modeHongguo
	modeTikTok
	modeBili
	modeYouTube
	modeRenren
	modeTVBox
	modeFanqie
	modeLive
	modeXimalaya
	modeMusic
	modeMGTV
	modeTencent
	modeIQiyi
)

func (m appMode) String() string {
	switch m {
	case modeHongguo:
		return "hongguo"
	case modeTikTok:
		return "tiktok"
	case modeBili:
		return "bilibili"
	case modeYouTube:
		return "youtube"
	case modeRenren:
		return "renren"
	case modeTVBox:
		return "tvbox"
	case modeFanqie:
		return "fanqie"
	case modeLive:
		return "live"
	case modeXimalaya:
		return "ximalaya"
	case modeMusic:
		return "music"
	case modeMGTV:
		return "mgtv"
	case modeTencent:
		return "tencent"
	case modeIQiyi:
		return "iqiyi"
	}
	return "douyin"
}

func parseAppMode(s string) appMode {
	switch strings.ToLower(strings.TrimSpace(s)) {
	case "hongguo":
		return modeHongguo
	case "tiktok":
		return modeTikTok
	case "bilibili", "bili":
		return modeBili
	case "youtube", "yt":
		return modeYouTube
	case "renren", "rrtv", "rrsp":
		return modeRenren
	case "tvbox", "tv", "mytv":
		return modeTVBox
	case "fanqie", "fq", "novel", "myfanqie":
		return modeFanqie
	case "live", "mylive", "livehub":
		return modeLive
	case "ximalaya", "xmly", "xm", "myximalaya":
		return modeXimalaya
	case "music", "mymusic", "音乐":
		return modeMusic
	case "mgtv", "mango", "芒果", "芒果tv":
		return modeMGTV
	case "tencent", "qqvideo", "vqq", "腾讯", "腾讯视频":
		return modeTencent
	case "iqiyi", "qiyi", "爱奇艺":
		return modeIQiyi
	}
	return modeDouyin
}

// isShortVideo reports whether the shared Douyin/TikTok short-video surface
// owns the active window state.
func (a *app) isShortVideo() bool {
	return a.mode == modeDouyin || a.mode == modeTikTok
}

func (a *app) windowTitle() string { return "Versa · " + modeTitle(a.mode) }

func (a *app) brandLogo() *ui.Bitmap { return modeLogo(a.mode) }

// modeTitle is m's name, as the window's title and the brand say it.
func modeTitle(m appMode) string {
	switch m {
	case modeHongguo:
		return "红果"
	case modeTikTok:
		return "TikTok"
	case modeBili:
		return "Bilibili"
	case modeYouTube:
		return "YouTube"
	case modeRenren:
		return "Renren"
	case modeTVBox:
		return "TVbox"
	case modeFanqie:
		return "番茄"
	case modeLive:
		return "Live"
	case modeXimalaya:
		return "喜马拉雅"
	case modeMusic:
		return "Music"
	case modeMGTV:
		return "芒果TV"
	case modeTencent:
		return "腾讯视频"
	case modeIQiyi:
		return "爱奇艺"
	}
	return "抖音"
}

func modeLogo(m appMode) *ui.Bitmap {
	switch m {
	case modeHongguo:
		return hongguoLogo
	case modeTikTok:
		return tiktokLogo
	case modeBili:
		return biliLogo
	case modeYouTube:
		return youtubeLogo
	case modeRenren:
		return renrenLogo
	case modeTVBox:
		return tvboxLogo
	case modeFanqie:
		return fanqieLogo
	case modeLive:
		return liveLogo
	case modeXimalaya:
		return ximalayaLogo
	case modeMusic:
		return musicLogo
	case modeMGTV:
		return mgtvLogo
	case modeTencent:
		return tencentLogo
	case modeIQiyi:
		return iqiyiLogo
	}
	return logo
}

// hgDir returns the persistent directory for Hongguo profile and history files,
// or "" when running without a settings file (such as in tests).
func (a *app) hgDir() string {
	if a.settingsFile == "" {
		return ""
	}
	return filepath.Dir(a.settingsFile)
}

func (a *app) hgConfig() hg.Config {
	return hg.Config{
		ProfileDir:  a.hgDir(),
		SignerURL:   strings.TrimSpace(a.hgSignerURL),
		SignerToken: strings.TrimSpace(a.hgSignerToken),
		Direct:      a.hgDirect,
	}
}

// ensureHG lazily creates the MyHongguo service and its stores on first entry
// into MyHongguo mode, or for a timed check of reservations still to come
// (hgReleaseTick). Staying in MyDouyin mode without them never calls this.
func (a *app) ensureHG() *hgApp {
	if a.hg != nil {
		return a.hg
	}
	cfg := a.hgConfig()
	h := newHGApp(cfg)
	newSvc := a.newHGService
	if newSvc == nil {
		newSvc = func(c hg.Config) (hg.Service, error) {
			return hg.New(c)
		}
	}
	svc, err := newSvc(cfg)
	if err != nil {
		h.err = err.Error()
	} else {
		h.svc = svc
		h.initImages(a)
	}
	histPath := ""
	if dir := a.hgDir(); dir != "" {
		histPath = filepath.Join(dir, "hongguo-history.json")
	}
	hist, herr := hg.NewHistoryStore(histPath)
	if herr != nil {
		if h.err == "" {
			h.err = herr.Error()
		}
		hist, _ = hg.NewHistoryStore("")
	}
	h.hist = hist
	resPath := ""
	if dir := a.hgDir(); dir != "" {
		resPath = filepath.Join(dir, hgReservationsFile)
	}
	res, rerr := hg.NewReservationStore(resPath)
	if rerr != nil {
		if h.err == "" {
			h.err = rerr.Error()
		}
		res, _ = hg.NewReservationStore("")
	}
	h.res = res
	for _, ch := range hgDiscoverChannels {
		a.loadHGDiscoverCache(h, ch)
	}
	a.hgPrefetchOrbitCovers(h)
	a.hgPrefetchDiscoverCovers(h, hgDiscoverChannels[0])
	a.hg = h
	return h
}

// reconfigureHG applies updated Hongguo settings when the service is already
// initialized, leaving pure Douyin sessions untouched.
func (a *app) reconfigureHG() {
	if a.hg == nil {
		return
	}
	cfg := a.hgConfig()
	if a.hg.svc != nil {
		if err := a.hg.svc.Reconfigure(cfg); err != nil {
			a.hg.err = err.Error()
			a.toast = "红果配置应用失败：" + err.Error()
			return
		}
		a.hg.cfg = cfg
		a.hg.err = ""
		if api := a.hg.auth.api; api != nil {
			api.Reconfigure(cfg)
		}
		a.hg.initImages(a)
		a.hgRetryIfErrored()
		return
	}
	newSvc := a.newHGService
	if newSvc == nil {
		newSvc = func(c hg.Config) (hg.Service, error) {
			return hg.New(c)
		}
	}
	svc, err := newSvc(cfg)
	if err != nil {
		a.hg.err = err.Error()
		a.toast = "红果配置应用失败：" + err.Error()
		return
	}
	a.hg.svc, a.hg.cfg, a.hg.err = svc, cfg, ""
	a.hg.initImages(a)
	a.hgRetryIfErrored()
}

// resetHGDevice resets the anonymous Hongguo device identity asynchronously.
func (a *app) resetHGDevice() {
	if a.hgResetBusy {
		return
	}
	h := a.ensureHG()
	if h.svc == nil {
		a.toast = "红果服务未就绪：" + h.err
		return
	}
	a.hgResetBusy = true
	svc := h.svc
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
		err := svc.ResetDevice(ctx)
		cancel()
		a.post(func() {
			a.hgResetBusy = false
			if err != nil {
				a.toast = "重置匿名设备失败：" + err.Error()
				return
			}
			a.toast = "已重置红果匿名设备"
			a.hgRetryIfErrored()
		})
	}()
}

// hgSuspend checkpoints active Hongguo episode progress and releases media
// playback when leaving MyHongguo mode, while keeping hgPagePlayer on the stack
// so returning to MyHongguo resumes at the saved position.
func (a *app) hgSuspend() {
	if a.hg != nil {
		a.hgCloseAuthDialogs()
		a.hg.closeStackPrefetch()
		if a.hg.player != nil {
			hp := a.hg.player
			a.hgCheckpoint(true)
			hp.releasePlayer()
			hp.closePrefetch()
		}
		a.hg.img.clear()
	}
	a.dropPicture(modeHongguo)
}

// hgClose cleans up Hongguo resources on window close.
func (a *app) hgClose() {
	a.hgSuspend()
	if a.hg != nil {
		a.hg.discardStack()
		if a.hg.hist != nil {
			_ = a.hg.hist.Flush()
		}
	}
	a.hg = nil
}

func (a *app) biliDir() string {
	if a.settingsFile == "" {
		return ""
	}
	return filepath.Dir(a.settingsFile)
}

func (a *app) biliConfig() bili.Config {
	return bili.Config{
		ProfileDir: a.biliDir(),
		Direct:     true,
		// mygo draws Windows video into 8-bit BGRA (mf_windows.go), so an HDR
		// tier only tone-maps to a darker SDR picture than 4K; the web player
		// hides it on SDR screens too.
		SDROnly: runtime.GOOS == "windows",
	}
}

// ensureBili lazily creates the MyBili state and pure-Go Bilibili client on
// first entry into MyBili mode.
func (a *app) ensureBili() *biliApp {
	if a.bili != nil {
		return a.bili
	}
	cfg := a.biliConfig()
	b := newBiliApp(cfg)
	newSvc := a.newBiliService
	if newSvc == nil {
		newSvc = func(c bili.Config) bili.Service {
			return bili.New(c)
		}
	}
	b.svc = newSvc(cfg)
	b.initImages(a)
	a.bili = b
	return b
}

// biliSuspend releases active Bilibili media playback when leaving MyBili mode,
// keeping the player page on the stack so returning resumes cleanly.
func (a *app) biliSuspend() {
	if a.bili != nil {
		a.biliCloseLogin()
		a.bili.accountOpen = false
		if a.bili.player != nil {
			bp := a.bili.player
			if bp.pl.vp != nil && !bp.finished {
				bp.resume = bp.currentPos()
				a.biliReportProgress(bp, bp.resume, true)
			}
			bp.releasePlayer()
		}
		if a.bili.live != nil {
			a.bili.live.closeAll()
		}
		a.bili.img.clear()
	}
	a.dropPicture(modeBili)
}

// biliClose cleans up Bilibili resources on window close.
func (a *app) biliClose() {
	a.biliSuspend()
	a.bili = nil
}

func (a *app) ytDir() string {
	if a.settingsFile == "" {
		return ""
	}
	return filepath.Dir(a.settingsFile)
}

func (a *app) ytConfig() yt.Config {
	return yt.Config{
		ProfileDir: a.ytDir(),
		ProxyURL:   strings.TrimSpace(a.proxyURL),
		AllowAV1:   ytSupportsAV1Hardware(),
		PreferH264: !ytSupportsAV1Hardware(),
		WebCookies: ytWebSignIn,
	}
}

// ensureYT lazily creates the MyYouTube state and pure-Go YouTube client on
// first entry into MyYouTube mode.
func (a *app) ensureYT() *ytApp {
	if a.yt != nil {
		return a.yt
	}
	cfg := a.ytConfig()
	y := newYTApp(cfg)
	newSvc := a.newYTService
	if newSvc == nil {
		newSvc = func(c yt.Config) yt.Service {
			return yt.New(c)
		}
	}
	y.svc = newSvc(cfg)
	a.ytWeb.a = a
	a.ytWeb.seedSigning(y.svc)
	y.initImages(a)
	y.loadDownloads()
	a.yt = y
	return y
}

// ytSuspend releases active YouTube media playback when leaving MyYouTube mode,
// keeping the player page on the stack so returning resumes cleanly.
func (a *app) ytSuspend() {
	if a.yt != nil {
		a.yt.prefetch.close()
		a.ytCloseLogin()
		a.ytCloseVerify()
		a.yt.accountOpen = false
		a.yt.downloadsOpen, a.yt.downloadOptionsOpen = false, false
		a.yt.downloadOptions = nil
		a.ytCheckpoint()
		if a.yt.player != nil {
			yp := a.yt.player
			if yp.pl.vp != nil && !yp.finished {
				yp.resume = yp.at()
			}
			yp.releasePlayer()
		}
		a.yt.img.clear()
	}
	a.dropPicture(modeYouTube)
}

// ytClose cleans up YouTube resources on window close.
func (a *app) ytClose() {
	a.ytSuspend()
	if a.yt != nil {
		for _, job := range a.yt.downloads {
			if job.cancel != nil {
				job.cancel()
			}
		}
	}
	a.yt = nil
}

func (a *app) rrDir() string {
	if a.settingsFile == "" {
		return ""
	}
	return filepath.Dir(a.settingsFile)
}

func (a *app) rrConfig() rr.Config {
	return rr.Config{
		ProfileDir:   a.rrDir(),
		Direct:       true,
		AllowHEVC:    false,
		PreferAliCDN: true,
	}
}

// ensureRR lazily creates the MyRenren state and pure-Go Renren Video client on
// first entry into MyRenren mode.
func (a *app) ensureRR() *rrApp {
	if a.rr != nil {
		return a.rr
	}
	cfg := a.rrConfig()
	r := newRRApp(cfg)
	newSvc := a.newRRService
	if newSvc == nil {
		newSvc = func(c rr.Config) rr.Service {
			return rr.New(c)
		}
	}
	r.svc = newSvc(cfg)
	r.initImages(a)
	a.rr = r
	return r
}

// rrSuspend checkpoints active Renren Video episode progress and releases media
// playback when leaving MyRenren mode, keeping the player page on the stack so
// returning resumes cleanly.
func (a *app) rrSuspend() {
	if a.rr != nil {
		a.rrCloseLogin()
		a.rr.accountOpen = false
		a.rrCheckpoint(true)
		if a.rr.player != nil {
			rp := a.rr.player
			if rp.pl.vp != nil && !rp.finished {
				rp.resume = rp.currentPos()
			}
			rp.releasePlayer()
		}
		a.rr.img.clear()
	}
	a.dropPicture(modeRenren)
}

// rrClose cleans up Renren Video resources on window close.
func (a *app) rrClose() {
	a.rrSuspend()
	a.rr = nil
}

func (a *app) tvDir() string {
	if a.settingsFile == "" {
		return ""
	}
	return filepath.Join(filepath.Dir(a.settingsFile), "tvbox")
}

func (a *app) tvConfig() tvbox.Config {
	return tvbox.Config{
		ProfileDir: a.tvDir(),
		ProxyURL:   strings.TrimSpace(a.proxyURL),
	}
}

// ensureTV lazily creates the MyTV state, pure-Go TVBox client and local
// subscription/history store on first entry into MyTV mode.
func (a *app) ensureTV() *tvApp {
	if a.tv != nil {
		return a.tv
	}
	cfg := a.tvConfig()
	newSvc := a.newTVService
	if newSvc == nil {
		newSvc = func(c tvbox.Config) tvbox.Service { return tvbox.New(c) }
	}
	t := newTVApp(cfg, newSvc(cfg), tvbox.NewStore(cfg.ProfileDir))
	if a.win != nil {
		t.seedBuiltinSubscriptions()
		t.root = tvRootDiscover // land directly on Renren-style curated hot feed
	}
	t.initImages(a)
	a.tv = t
	return t
}

// seedBuiltinSubscriptions merges the verified built-in TVBox subscriptions
// (from XiugouTV + CineFlow), removes stale local test URLs, and ensures an
// active playable subscription is selected.
func (t *tvApp) seedBuiltinSubscriptions() {
	if t == nil {
		return
	}
	changed := false
	// Clean out any stray 127.0.0.1 / localhost test URLs from prior dev test runs.
	kept := t.state.Subscriptions[:0]
	for _, s := range t.state.Subscriptions {
		low := strings.ToLower(strings.TrimSpace(s.URL))
		if strings.HasPrefix(low, "http://127.0.0.1:") || strings.HasPrefix(low, "http://localhost.:") {
			changed = true
			continue
		}
		kept = append(kept, s)
	}
	t.state.Subscriptions = kept

	have := make(map[string]bool, len(t.state.Subscriptions))
	for _, s := range t.state.Subscriptions {
		have[strings.TrimSpace(s.URL)] = true
	}
	if t.store != nil {
		if changed {
			_ = t.store.SaveState(t.state)
		}
		for _, spec := range tvbox.BuiltinSubscriptions {
			if have[spec.URL] {
				continue
			}
			if _, st, err := t.store.AddSubscription(spec.Name, spec.URL); err == nil {
				t.state = st
				have[spec.URL] = true
				changed = true
			}
		}
	}
	// Always activate unified 全源聚合 mode so all subscriptions & sites work as one pool.
	for _, s := range t.state.Subscriptions {
		if tvbox.IsBuiltinAllSourcesURL(s.URL) {
			if t.state.ActiveSubID != s.ID {
				t.state.ActiveSubID = s.ID
				changed = true
			}
			break
		}
	}
	if changed && t.store != nil {
		_ = t.store.SaveState(t.state)
	}
}

// tvSuspend checkpoints VOD progress and releases media playback when leaving
// MyTV mode, keeping the player page on the stack so returning resumes.
func (a *app) tvSuspend() {
	if a.tv != nil {
		a.tv.subDialogOpen = false
		a.tv.siteMenuOpen = false
		a.tvCheckpoint(true)
		if tp := a.tv.player; tp != nil {
			if tp.pl.vp != nil && !tp.finished {
				tp.resume = tp.currentPos()
			}
			tp.releasePlayer()
		}
		a.tv.img.clear()
	}
	a.dropPicture(modeTVBox)
}

// tvClose cleans up MyTV resources on window close.
func (a *app) tvClose() {
	a.tvSuspend()
	if a.tv != nil {
		if a.tv.compUICancel != nil {
			a.tv.compUICancel() // the dialog poller, which would outlive this MyTV
		}
		a.tv.releaseExtProxy()
		if a.tv.store != nil {
			_ = a.tv.store.Flush()
		}
		if cs := a.tv.companion(); cs != nil {
			_ = cs.Close() // reaps the local Java T3 engine
		}
	}
	a.tv = nil
}

func (a *app) fqDir() string {
	if a.settingsFile == "" {
		return ""
	}
	return filepath.Join(filepath.Dir(a.settingsFile), "fanqie")
}

func (a *app) fqConfig() fq.Config {
	cfg := fq.DefaultConfig(a.fqDir())
	cfg.CacheLimitMB = a.fqCacheLimitMBValue()
	cfg.Secrets = a.fqNewSecretStore()
	cfg.Sidecar = fq.SidecarConfig{
		BaseURL:     strings.TrimSpace(a.fqSidecarURL),
		AllowRemote: a.fqSidecarAllowRemote,
		ChapterPath: strings.TrimSpace(a.fqSidecarChapterPath),
	}
	return cfg
}

// ensureFQ lazily creates the MyFanqie state and pure-Go Fanqie novel service
// on first entry into MyFanqie mode.
func (a *app) ensureFQ() *fqApp {
	if a.fq != nil {
		return a.fq
	}
	cfg := a.fqConfig()
	f := newFQApp(cfg)
	newSvc := a.newFQService
	if newSvc == nil {
		newSvc = fq.NewService
	}
	svc, err := newSvc(cfg)
	if err != nil {
		f.err = err.Error()
	} else {
		f.svc = svc
		f.initImages(a)
		f.reloadLocal()
	}
	a.fq = f
	return f
}

// fqSuspend checkpoints reading progress and releases decoded cover bitmaps
// when leaving MyFanqie mode, keeping the page stack intact to resume cleanly.
func (a *app) fqSuspend() {
	if a.fq != nil {
		a.fqTTSStop()
		a.fqCloseDialogs()
		a.fqReaderCheckpoint()
		a.fq.img.clear()
	}
	a.dropPicture(modeFanqie)
}

// fqClose cleans up MyFanqie resources on window close.
func (a *app) fqClose() {
	a.fqSuspend()
	if a.fq != nil {
		a.fqCancelBatchCache()
		if a.fq.imgHTTP != nil {
			a.fq.imgHTTP.CloseIdleConnections()
		}
		if a.fq.svc != nil {
			_ = a.fq.svc.Close()
		}
	}
	a.fq = nil
}

func (a *app) xmConfig() xm.Config {
	return xm.Config{
		ProfileDir: a.hgDir(),
	}
}

func (a *app) ensureXM() *xmApp {
	if a.xm != nil {
		return a.xm
	}
	cfg := a.xmConfig()
	newSvc := a.newXMService
	if newSvc == nil {
		newSvc = func(c xm.Config) xm.Service { return xm.New(c) }
	}
	x := newXMApp(cfg, newSvc(cfg))
	x.initImages(a)
	a.xm = x
	return x
}

func (a *app) xmSuspend() {
	if a.xm != nil {
		a.xmCloseLogin()
		a.xm.accountOpen = false
		a.xm.manuscriptOpen = false
		a.xm.commentsOpen = false
		a.xmCheckpoint(true)
		a.xmSuspendAudio()
		a.xmClearNowPlaying(a.xm)
		if a.xm.img != nil {
			a.xm.img.clear()
		}
		if a.xm.svc != nil {
			a.xm.svc.Trim()
		}
	}
	a.dropPicture(modeXimalaya)
}

func (a *app) xmClose() {
	a.xmSuspend()
	if a.xm != nil && a.xm.svc != nil {
		_ = a.xm.svc.Close()
	}
	a.xm = nil
}

// switchMode transitions cleanly between MyDouyin, MyHongguo, MyTikTok, MyBili,
// MyYouTube, and MyRenren, releasing active media from the outgoing mode and
// lazily initializing the target mode.
func (a *app) switchMode(next appMode) {
	a.brandMenuOpen = false
	wasCustom := a.customWeb.open
	if wasCustom {
		a.closeCustomPlatform()
	}
	if next == a.mode {
		if wasCustom {
			a.enterMode(next)
			if a.isShortVideo() && len(a.pages) > 0 {
				a.paused = a.cur().paused
				a.fill()
			}
			a.syncWindowButtons()
			a.redraw()
		}
		return
	}
	if next == modeTikTok && a.ensureTikTokClient() == nil {
		return
	}
	a.closeAISubSession()
	a.sheet, a.notes, a.dms = nil, nil, nil
	a.sugSeq++
	a.ttWeb.layout = false
	a.shareOpen, a.moreOpen, a.qualityOpen, a.speedOpen, a.volumeOpen, a.dmSettingsOpen = false, false, false, false, false, false
	a.orbit.hotOpen = false
	a.group.open = false
	a.picViewer.open = false
	if a.liveChat != nil {
		a.liveChat.gifts.open = false
	}
	if a.theater || a.fullScreen() {
		a.setFullScreen(false)
	}

	out := a.mode
	if a.split.on && next == a.split.side { // 分屏: the side's mode comes here, this one goes beside it
		a.split.setSide(onOff(sideable(out), out, modeNone))
		a.muted, a.split.sideMuted = a.split.sideMuted, a.muted // each pane's sound goes with what it plays
		a.volume, a.split.sideVolume, a.split.sideVolumeSet = a.sideVolume(), a.volume, true
	}
	if !a.split.on || out != a.split.side {
		a.suspendMode(out)
	}
	if a.split.on { // the players changed panes: each surface places its own afresh, hiding none
		a.mainVideo.player, a.splitVideo.player = nil, nil
	}
	a.clearDanmakuCanvases()

	if (a.mode == modeTikTok) != (next == modeTikTok) {
		a.swapVideoState(next == modeTikTok)
	}
	leftYouTube := a.mode == modeYouTube && next != modeYouTube && !(a.split.on && a.split.side == modeYouTube)
	a.recordGroupMode(out)
	a.split.prev = a.mode
	a.mode = next
	a.recordGroupMode(next)
	if leftYouTube {
		a.ytWeb.touch() // shorten idle timeout after leaving YouTube
	}
	if a.win != nil {
		a.win.SetTitle(a.windowTitle())
	}
	a.enterMode(next)
	if a.isShortVideo() && len(a.pages) > 0 {
		a.paused = a.cur().paused
		a.fill()
	}
	a.applyRate() // a.pages may now be the other short mode's, at its own speed (#217)
	if a.split.on {
		a.setVolume(a.volume, a.muted) // each player to the mute of the pane it is in now
		a.redrawerMode(next)
	}
	a.saveSettings()
	a.redraw()
}

const modeCount = int(modeIQiyi) + 1

// modeGroupID identifies one of the top-level mode groups.
type modeGroupID uint8

const (
	modeGroupShort modeGroupID = iota
	modeGroupHongguo
	modeGroupVideo
	modeGroupVOD
	modeGroupLive
	modeGroupRead
	modeGroupMusic
	modeGroupCount
)

func (id modeGroupID) String() string {
	switch id {
	case modeGroupHongguo:
		return "hongguo"
	case modeGroupVideo:
		return "video"
	case modeGroupVOD:
		return "vod"
	case modeGroupLive:
		return "live"
	case modeGroupRead:
		return "read"
	case modeGroupMusic:
		return "music"
	}
	return "short"
}

type modeGroupDef struct {
	id    modeGroupID
	name  string
	short string
	modes []appMode
}

var modeGroupDefs = [modeGroupCount]modeGroupDef{
	modeGroupShort:   {modeGroupShort, "短视频", "短视频", []appMode{modeDouyin, modeTikTok}},
	modeGroupHongguo: {modeGroupHongguo, "红果短剧", "红果", []appMode{modeHongguo}},
	modeGroupVideo:   {modeGroupVideo, "视频社区", "长视频", []appMode{modeBili, modeYouTube}},
	modeGroupVOD:     {modeGroupVOD, "影视剧集", "影视", []appMode{modeRenren, modeTVBox, modeMGTV, modeTencent, modeIQiyi}},
	modeGroupLive:    {modeGroupLive, "聚合直播", "聚合直播", []appMode{modeLive}},
	modeGroupRead:    {modeGroupRead, "阅读听书", "读听", []appMode{modeFanqie, modeXimalaya}},
	modeGroupMusic:   {modeGroupMusic, "聚合音乐", "音乐", []appMode{modeMusic}},
}

// modeGroup is one visible group derived from modeLayout.shown().
type modeGroup struct {
	id    modeGroupID
	name  string
	short string
	modes []appMode
}

func modeGroupOf(m appMode) modeGroupID {
	for _, def := range modeGroupDefs {
		if slices.Contains(def.modes, m) {
			return def.id
		}
	}
	return modeGroupShort
}

// groups derives the visible mode groups from l.shown(), filtering each
// group's members to visible modes (preserving their relative order in
// l.shown()), dropping empty groups, and ordering groups by the earliest
// visible member position (with default tail Live/Read preserving Live=5, Read=6).
func (l modeLayout) groups() []modeGroup {
	ordered := l.ordered()
	// In appMode's iota, modeFanqie(7) precedes modeLive(8), whereas Scheme B's
	// default 6-group order puts Live(5) before Read(6). Swap their sort keys
	// only when neither has been reordered away from those default slots.
	var sortKey [modeCount]int
	for i, m := range ordered {
		sortKey[m] = i
	}
	if len(ordered) > int(modeLive) && ordered[7] == modeFanqie && ordered[8] == modeLive {
		sortKey[modeLive], sortKey[modeFanqie] = 7, 8
	}

	shown := l.shown()
	pos := [modeCount]int{}
	for i := range pos {
		pos[i] = -1
	}
	for i, m := range shown {
		pos[m] = i
	}

	type rankedGroup struct {
		group modeGroup
		first int
	}
	ranked := make([]rankedGroup, 0, modeGroupCount)
	for _, def := range modeGroupDefs {
		ms := make([]appMode, 0, len(def.modes))
		for _, m := range def.modes {
			if pos[m] >= 0 {
				ms = append(ms, m)
			}
		}
		if len(ms) == 0 {
			continue
		}
		slices.SortFunc(ms, func(x, y appMode) int { return cmp.Compare(pos[x], pos[y]) })
		earliest := sortKey[ms[0]]
		for _, m := range ms[1:] {
			if sortKey[m] < earliest {
				earliest = sortKey[m]
			}
		}
		ranked = append(ranked, rankedGroup{
			group: modeGroup{id: def.id, name: def.name, short: def.short, modes: ms},
			first: earliest,
		})
	}
	slices.SortStableFunc(ranked, func(x, y rankedGroup) int { return cmp.Compare(x.first, y.first) })
	out := make([]modeGroup, len(ranked))
	for i, r := range ranked {
		out[i] = r.group
	}
	return out
}

func (a *app) visibleModeGroups() []modeGroup {
	return a.modes.groups()
}

func (a *app) visibleModeGroupOf(m appMode) (modeGroup, bool) {
	for _, g := range a.visibleModeGroups() {
		if slices.Contains(g.modes, m) {
			return g, true
		}
	}
	return modeGroup{}, false
}

func (a *app) recordGroupMode(m appMode) {
	if int(m) < 0 || int(m) >= modeCount {
		return
	}
	gid := modeGroupOf(m)
	a.groupLast[gid] = m
	a.groupLastSet[gid] = true
}

func (a *app) groupPrimary(g modeGroup) appMode {
	if len(g.modes) == 0 {
		return a.mode
	}
	if slices.Contains(g.modes, a.mode) {
		a.recordGroupMode(a.mode)
		return a.mode
	}
	if a.groupLastSet[g.id] && slices.Contains(g.modes, a.groupLast[g.id]) {
		return a.groupLast[g.id]
	}
	return g.modes[0]
}

// triggerModeGroupKey handles ⌘1..⌘9: when already inside group idx and the
// group has siblings, flip to the next visible mode in the group; otherwise
// enter the group's remembered primary mode.
func (a *app) triggerModeGroupKey(idx int) {
	groups := a.visibleModeGroups()
	if idx < 0 || idx >= len(groups) {
		return
	}
	g := groups[idx]
	if len(g.modes) == 0 {
		return
	}
	if cur := slices.Index(g.modes, a.mode); cur >= 0 {
		if len(g.modes) > 1 {
			a.switchMode(g.modes[(cur+1)%len(g.modes)])
		}
		return
	}
	a.switchMode(a.groupPrimary(g))
}

// modeLayout is the order the modes are listed in and the ones the lists
// leave out (#197), which the brand menu, the edge dock and 循环切换模式 go
// by alike. Its zero value lists every mode, in appMode's order.
type modeLayout struct {
	rank   [modeCount]int8 // where each mode is listed; ties keep appMode's order
	hidden [modeCount]bool
}

// ordered is every mode in the order the lists have them.
func (l modeLayout) ordered() []appMode {
	ms := make([]appMode, modeCount)
	for i := range ms {
		ms[i] = appMode(i)
	}
	slices.SortStableFunc(ms, func(x, y appMode) int { return cmp.Compare(l.rank[x], l.rank[y]) })
	return ms
}

// shown is the modes the lists show, in their order.
func (l modeLayout) shown() []appMode {
	return slices.DeleteFunc(l.ordered(), func(m appMode) bool { return l.hidden[m] })
}

// move swaps m with the mode d places from it, if there is one.
func (l *modeLayout) move(m appMode, d int) {
	ms := l.ordered()
	i := slices.Index(ms, m)
	if j := i + d; j >= 0 && j < len(ms) {
		ms[i], ms[j] = ms[j], ms[i]
	}
	for r, m := range ms {
		l.rank[m] = int8(r)
	}
}

// moveTo relocates from to the slot currently occupied by to, shifting
// intermediate modes and preserving relative order.
func (l *modeLayout) moveTo(from, to appMode) {
	if from == to {
		return
	}
	ms := l.ordered()
	i := slices.Index(ms, from)
	j := slices.Index(ms, to)
	if i < 0 || j < 0 || i == j {
		return
	}
	ms = slices.Delete(ms, i, i+1)
	ms = slices.Insert(ms, j, from)
	for r, m := range ms {
		l.rank[m] = int8(r)
	}
}

// hide leaves m out of the lists, or puts it back; the last mode shown
// stays, so that the lists always offer one.
func (l *modeLayout) hide(m appMode, hidden bool) {
	if hidden && !l.hidden[m] && len(l.shown()) == 1 {
		return
	}
	l.hidden[m] = hidden
}

// names is l as the settings keep it, by appMode.String: nil for the
// order and the hidden of the zero layout.
func (l modeLayout) names() (order, hidden []string) {
	ms := l.ordered()
	for i, m := range ms {
		if m != appMode(i) {
			order = make([]string, len(ms))
			for i, m := range ms {
				order[i] = m.String()
			}
			break
		}
	}
	for _, m := range ms {
		if l.hidden[m] {
			hidden = append(hidden, m.String())
		}
	}
	return order, hidden
}

// parseModeLayout reads a layout as names writes it. Modes it does not
// list come after those it does, as one added in an update; a name it
// does not know is left out; and with every mode hidden, the first shows.
func parseModeLayout(order, hidden []string) modeLayout {
	byName := func(s string) (appMode, bool) {
		for i := range modeCount {
			if appMode(i).String() == s {
				return appMode(i), true
			}
		}
		return 0, false
	}
	var ms []appMode
	listed := [modeCount]bool{}
	for _, s := range order {
		if m, ok := byName(s); ok && !listed[m] {
			listed[m] = true
			ms = append(ms, m)
		}
	}
	for i := range modeCount {
		if !listed[i] {
			ms = append(ms, appMode(i))
		}
	}
	var l modeLayout
	for r, m := range ms {
		l.rank[m] = int8(r)
	}
	for _, s := range hidden {
		if m, ok := byName(s); ok {
			l.hidden[m] = true
		}
	}
	if len(l.shown()) == 0 {
		l.hidden[l.ordered()[0]] = false
	}
	return l
}

// cycleMode switches to the mode after this one in the lists (#194), past
// the one 分屏 plays beside it and any that cannot open now, as TikTok
// without its client; from a mode they leave out, to their first.
func (a *app) cycleMode() {
	ms := a.modes.shown()
	i := slices.Index(ms, a.mode)
	for n := 1; n <= len(ms); n++ {
		next := ms[(i+n)%len(ms)]
		if a.split.on && next == a.split.side {
			continue
		}
		if a.switchMode(next); a.mode == next {
			return
		}
	}
}

// suspendMode lets m's players and streams go as it leaves the window,
// keeping where each got to for when it comes back.
func (a *app) suspendMode(m appMode) {
	switch m {
	case modeDouyin, modeTikTok:
		if len(a.pages) > 0 {
			a.cur().paused = a.paused
		}
		a.setPip(false)
		a.preload.close()
		a.clipPreload.close()
		a.closeLiveRoom()
		if a.held != nil {
			a.release(a.held)
		}
		for _, p := range a.pages {
			for _, s := range p.list {
				a.release(s)
			}
		}
		a.img.clear()
		a.photos.clear()
		a.mainVideo.hide()
		a.mainVideo.player = nil
	case modeHongguo:
		if m == a.mode { // 小窗 shows the main pane's episode, not the side's
			a.setPip(false)
		}
		a.hgSuspend()
	case modeBili:
		if m == a.mode { // as 红果's: 小窗 shows the main pane's video (#297)
			a.setPip(false)
		}
		a.biliSuspend()
	case modeYouTube:
		a.ytSuspend()
	case modeRenren:
		a.rrSuspend()
	case modeTVBox:
		a.tvSuspend()
	case modeFanqie:
		a.fqSuspend()
	case modeLive:
		a.liveSuspend()
	case modeXimalaya:
		a.xmSuspend()
	case modeMusic:
		a.musicSuspend()
	case modeMGTV:
		a.mgtvSuspend()
	case modeTencent:
		a.txiqSuspend(a.tx)
	case modeIQiyi:
		a.txiqSuspend(a.iq)
	}
}

// enterMode makes m ready to show: its service made once, what it shows
// loaded, its player opened again where it was left.
func (a *app) enterMode(m appMode) {
	switch m {
	case modeHongguo:
		a.ensureHG()
		a.hgEnsureActiveLoaded()
	case modeBili:
		a.ensureBili()
		a.biliEnsureActiveLoaded()
	case modeYouTube:
		a.ensureYT()
		a.ytEnsureActiveLoaded()
		a.ytPrewarm()
	case modeRenren:
		a.ensureRR()
		a.rrEnsureActiveLoaded()
	case modeTVBox:
		a.ensureTV()
		a.tvEnsureActiveLoaded()
	case modeFanqie:
		a.ensureFQ()
		a.fqEnsureActiveLoaded()
	case modeLive:
		a.ensureLive()
		a.liveEnsureActiveLoaded()
	case modeXimalaya:
		a.ensureXM()
		a.xmEnsureActiveLoaded()
	case modeMusic:
		a.ensureMusic()
		a.musicEnsureActiveLoaded()
	case modeMGTV:
		a.ensureMGTV()
		a.mgtvEnsureActiveLoaded()
	case modeTencent:
		a.ensureTxiq(txiqTencent)
		a.txiqEnsureActiveLoaded(txiqTencent)
	case modeIQiyi:
		a.ensureTxiq(txiqIQiyi)
		a.txiqEnsureActiveLoaded(txiqIQiyi)
	case modeTikTok:
		if a.win != nil && (!a.signedIn || a.me.ID == "") {
			a.startTikTokLogin()
		}
	default:
		a.startDouyinServices()
	}
}

func brandBarLeftFor(goos string) float32 {
	if goos == "windows" || goos == "linux" {
		return 20
	}
	return contentLeft + 8
}

func brandBarLeft() float32 {
	return brandBarLeftFor(runtime.GOOS)
}

// windowButtonsInset is how far in from the left and right edges a strip
// along a player's top edge keeps, pad clear of the window's own buttons:
// macOS's traffic lights on the left, Windows' on the right. Only 网页全屏
// puts the player under them; full screen hides them, and TitleBar is zero.
func (a *app) windowButtonsInset(c *ui.Context, pad float32) (left, right float32) {
	if !a.theater {
		return pad, pad
	}
	bar := c.TitleBar()
	rightInset := bar.Right
	if a.splitHorizontal() {
		rightInset = 0
	}
	return bar.Left + pad, rightInset + pad
}

func (a *app) brandMenuLeft() float32 {
	return brandBarLeft()
}

// brandSwitcher renders the unified top-left brand pill button that opens the
// mode-switching popover menu.
func (a *app) brandSwitcher(c *ui.Context) {
	b := ui.ButtonBase(c.Key("brand-switcher")).Row().Height(34).Padding(0, 10, 0, 6).Gap(7).Radius(10).
		AlignItems(ui.Center).FocusRing(false).Label(tl("切换模式"))
	switch {
	case a.brandMenuOpen:
		b.Background(pal.press).Border(1, pal.hairline)
	case b.Hovered():
		b.Background(pal.hover)
	}
	b.Children(func() {
		logo := a.brandLogo()
		title := a.windowTitle()
		if a.customWeb.open && a.customWeb.active.Name != "" {
			logo = a.customPlatformIcon(a.customWeb.active)
			title = a.customWeb.active.Name
		}
		ui.Image(c, logo).Size(22, 22)
		ui.Text(c, tl(title)).FontSize(16).FontWeight(700).TextColor(pal.text).SingleLine()
		ui.Icon(c, iconChevronDown).Size(13, 13).TextColor(onOff(a.brandMenuOpen || b.Hovered(), pal.text, pal.muted))
	})
	if b.Clicked() {
		a.brandMenuOpen = !a.brandMenuOpen
	}
}

// modeAbout is what the brand menu says under each mode's name, and the
// short name the edge dock gives it.
var modeAbout = [modeCount]struct{ short, sub string }{
	modeDouyin:   {"抖音", "刷抖音 · 直播 · 精选"},
	modeHongguo:  {"红果", "免费短剧 · 漫剧 · 榜单"},
	modeTikTok:   {"TikTok", "For You · 字幕翻译 · 直播"},
	modeBili:     {"Bilibili", "B站首页 · 热门 · 弹幕"},
	modeYouTube:  {"YouTube", "YouTube · 双语字幕 · 订阅"},
	modeRenren:   {"Renren", "人人视频 · 美剧韩剧 · 弹幕"},
	modeTVBox:    {"TVbox", "TVBox 订阅 · T4 / CMS · 直播"},
	modeFanqie:   {"番茄", "番茄小说 · 书架 · 阅读"},
	modeLive:     {"Live", "聚合直播 · 虎牙 · 斗鱼 · B站 · 抖音"},
	modeXimalaya: {"喜马拉雅", "喜马拉雅 · 有声书 · 播客 · 榜单"},
	modeMusic:    {"Music", "复合音乐 · 网易云 · QQ · 酷我 · B站"},
	modeMGTV:     {"芒果TV", "芒果TV · 热门综艺 · 独播剧 · 无广告直连"},
	modeTencent:  {"腾讯视频", "腾讯视频 · 独播大剧 · 院线电影 · 动漫"},
	modeIQiyi:    {"爱奇艺", "爱奇艺 · 迷雾剧场 · 热门综艺 · 电影"},
}

func modeGroupKeyName(idx int) string {
	if idx < 0 || idx >= 9 {
		return ""
	}
	return onOff(runtime.GOOS == "darwin", "⌘", "Ctrl+") + strconv.Itoa(idx+1)
}

func modeFlatKeyName(idx int) string {
	mod := onOff(runtime.GOOS == "darwin", "⌘", "Ctrl+")
	switch {
	case idx >= 0 && idx < 9:
		return mod + strconv.Itoa(idx+1)
	case idx == 9:
		return mod + "Shift+0"
	case idx == 10:
		return mod + "Shift+1"
	default:
		return ""
	}
}

func (l modeLayout) modeKeyName(m appMode) string {
	if i := slices.Index(l.shown(), m); i >= 0 {
		return modeFlatKeyName(i)
	}
	return ""
}

func (a *app) modeKeyName(m appMode) string {
	return a.modes.modeKeyName(m)
}

func modeKeyName(m appMode) string {
	return (modeLayout{}).modeKeyName(m)
}

// modeLogoWithBadge renders primary's logo with a small circular sibling badge
// tucked into its bottom-right corner so dual-source entries are recognizable.
func modeLogoWithBadge(c *ui.Context, primary, sibling appMode, size, badgeSize float32) {
	ui.Box(c).Size(size, size).Shrink(0).Children(func() {
		ui.Image(c, modeLogo(primary)).Size(size, size)
		ui.Box(c).Absolute().Right(-2).Bottom(-2).Size(badgeSize+2, badgeSize+2).Radius((badgeSize+2)/2).
			Background(pal.popover).Center().Children(func() {
			ui.Image(c, modeLogo(sibling)).Size(badgeSize, badgeSize)
		})
	})
}

const brandMenuGridCols = 4

type brandMenuSectionDef struct {
	id    string
	title string
	modes []appMode
}

var brandMenuSectionDefs = []brandMenuSectionDef{
	{"short", "短视频 · 短剧", []appMode{modeDouyin, modeHongguo, modeTikTok}},
	{"video", "影视 · 视频", []appMode{modeBili, modeYouTube, modeRenren, modeTVBox, modeMGTV, modeTencent, modeIQiyi}},
	{"live", "直播", []appMode{modeLive}},
	{"read", "阅读 · 听书", []appMode{modeFanqie, modeXimalaya}},
	{"music", "音乐", []appMode{modeMusic}},
}

type brandSectionDrag struct{ id string }

type customPlatDrag struct{ id string }

// brandFlipPos tracks an element's previous screen position so that when live
// drag-and-drop reorders tiles or sections, each displaced item smoothly glides
// from its old slot to its new slot (iOS SpringBoard FLIP spring motion).
type brandFlipPos struct {
	x, y     float32
	ox, oy   float32
	animFrom time.Time
	hasPos   bool
}

type brandDragState struct {
	activeMode    appMode
	draggingMode  bool
	nextDragMode  bool
	activeSec     string
	draggingSec   bool
	nextDragSec   bool
	activeCustom  string
	draggingCust  bool
	nextDragCust  bool
	lastSwapAt    time.Time
	lastSwapKey   string
	modePos       [modeCount]brandFlipPos
	secPos        map[string]*brandFlipPos
	customPos     map[string]*brandFlipPos
}

const (
	brandFlipDur      = 240 * time.Millisecond
	brandSwapCooldown = 220 * time.Millisecond
)

func (d *brandDragState) reset() {
	d.draggingMode = false
	d.nextDragMode = false
	d.draggingSec = false
	d.nextDragSec = false
	d.draggingCust = false
	d.nextDragCust = false
	d.activeSec = ""
	d.activeCustom = ""
	d.lastSwapKey = ""
	for i := range d.modePos {
		d.modePos[i] = brandFlipPos{}
	}
	clear(d.secPos)
	clear(d.customPos)
}

// stepSlot animates an element smoothly from its previous logical grid/list
// coordinate (gx, gy) to its new coordinate without ever reading transformed
// screen Bounds(), eliminating any transform-feedback runaway or flicker.
func (p *brandFlipPos) stepSlot(c *ui.Context, gx, gy float32, now time.Time) (dx, dy float32) {
	if p.hasPos && (p.x != gx || p.y != gy) {
		curX, curY := p.currentOffset(now)
		p.ox = curX + (p.x - gx)
		p.oy = curY + (p.y - gy)
		p.animFrom = now
	}
	p.x, p.y = gx, gy
	p.hasPos = true
	dx, dy = p.currentOffset(now)
	if math.Abs(float64(dx)) > 0.35 || math.Abs(float64(dy)) > 0.35 {
		c.AnimationFrame()
		return dx, dy
	}
	p.ox, p.oy = 0, 0
	return 0, 0
}

func (p *brandFlipPos) currentOffset(now time.Time) (float32, float32) {
	if p.animFrom.IsZero() || (p.ox == 0 && p.oy == 0) {
		return 0, 0
	}
	elapsed := now.Sub(p.animFrom)
	if elapsed >= brandFlipDur {
		return 0, 0
	}
	if elapsed <= 0 {
		return p.ox, p.oy
	}
	t := float64(elapsed) / float64(brandFlipDur)
	inv := 1.0 - t
	rem := float32(inv * inv * inv)
	return p.ox * rem, p.oy * rem
}

func brandJiggleDeg(now time.Time, seed int) float32 {
	phase := float64(now.UnixNano())/1e9*13.5 + float64(seed)*1.17
	return float32(math.Sin(phase) * 1.35)
}

func brandMenuSectionOf(m appMode) string {
	for _, def := range brandMenuSectionDefs {
		if slices.Contains(def.modes, m) {
			return def.id
		}
	}
	return ""
}

func (a *app) brandMenuReorderMode(from, to appMode) {
	if from == to || brandMenuSectionOf(from) == "" || brandMenuSectionOf(from) != brandMenuSectionOf(to) {
		return
	}
	a.modes.moveTo(from, to)
	a.saveSettings()
	a.redraw()
}

func (a *app) brandMenuReorderCustom(fromID, toID string) {
	if fromID == toID {
		return
	}
	i := slices.IndexFunc(a.customPlatforms, func(p CustomPlatform) bool { return p.ID == fromID })
	j := slices.IndexFunc(a.customPlatforms, func(p CustomPlatform) bool { return p.ID == toID })
	if i < 0 || j < 0 || i == j {
		return
	}
	item := a.customPlatforms[i]
	a.customPlatforms = slices.Delete(a.customPlatforms, i, i+1)
	a.customPlatforms = slices.Insert(a.customPlatforms, j, item)
	a.saveSettings()
	a.redraw()
}

func (a *app) brandMenuSectionIDs() []string {
	ids := make([]string, 0, len(brandMenuSectionDefs)+1)
	for _, id := range a.brandSectionOrder {
		if !slices.Contains(ids, id) {
			ids = append(ids, id)
		}
	}
	for _, def := range brandMenuSectionDefs {
		if !slices.Contains(ids, def.id) {
			ids = append(ids, def.id)
		}
	}
	if !slices.Contains(ids, "custom") {
		ids = append(ids, "custom")
	}
	return ids
}

func (a *app) brandMenuReorderSection(fromID, toID string) {
	if fromID == "" || toID == "" || fromID == toID {
		return
	}
	ids := a.brandMenuSectionIDs()
	i := slices.Index(ids, fromID)
	j := slices.Index(ids, toID)
	if i < 0 || j < 0 || i == j {
		return
	}
	ids = slices.Delete(ids, i, i+1)
	ids = slices.Insert(ids, j, fromID)
	a.brandSectionOrder = ids
	a.saveSettings()
	a.redraw()
}

func (a *app) brandMenuSections() []brandMenuSectionDef {
	shown := a.modes.shown()
	pos := [modeCount]int{}
	for i := range pos {
		pos[i] = -1
	}
	for i, m := range shown {
		pos[m] = i
	}
	byID := make(map[string]brandMenuSectionDef, len(brandMenuSectionDefs))
	for _, def := range brandMenuSectionDefs {
		ms := make([]appMode, 0, len(def.modes))
		for _, m := range def.modes {
			if pos[m] >= 0 {
				ms = append(ms, m)
			}
		}
		if len(ms) == 0 {
			continue
		}
		slices.SortFunc(ms, func(x, y appMode) int { return cmp.Compare(pos[x], pos[y]) })
		byID[def.id] = brandMenuSectionDef{
			id:    def.id,
			title: def.title,
			modes: ms,
		}
	}
	out := make([]brandMenuSectionDef, 0, len(byID))
	for _, id := range a.brandMenuSectionIDs() {
		if sec, ok := byID[id]; ok {
			out = append(out, sec)
		}
	}
	return out
}

func (a *app) brandMenuSiblingsOf(m appMode) []appMode {
	for _, sec := range a.brandMenuSections() {
		if slices.Contains(sec.modes, m) {
			out := make([]appMode, 0, len(sec.modes)-1)
			for _, other := range sec.modes {
				if other != m {
					out = append(out, other)
				}
			}
			return out
		}
	}
	return nil
}

// brandMenu renders the floating glass mode-switcher popover and an outside
// click-catcher backdrop while a.brandMenuOpen is true.
func (a *app) brandMenu(c *ui.Context, x float32) {
	if !a.brandMenuOpen {
		a.brandMenuDown = false
		a.brandMenuHover = [modeGroupCount]bool{}
		a.brandDrag.reset()
		return
	}
	// Double-buffered drag state so all tiles in the same frame see consistent
	// dragging flags (zero 1-frame alternating flicker).
	a.brandDrag.nextDragMode = false
	a.brandDrag.nextDragSec = false
	a.brandDrag.nextDragCust = false
	defer func() {
		a.brandDrag.draggingMode = a.brandDrag.nextDragMode
		a.brandDrag.draggingSec = a.brandDrag.nextDragSec
		a.brandDrag.draggingCust = a.brandDrag.nextDragCust
		if !a.brandDrag.draggingMode && !a.brandDrag.draggingSec && !a.brandDrag.draggingCust {
			a.brandDrag.lastSwapKey = ""
		}
	}()
	ui.Box(c.Key("brand-menu-backdrop")).Absolute().Top(0).Left(0).Right(0).Bottom(0).ZIndex(70).
		HandleInput(func(ev ui.InputEvent) bool {
			if ev.Kind == ui.InputPointerDown {
				a.brandMenuOpen = false
				return true
			}
			return false
		})

	_, winH := c.Size()
	maxMenuH := max(float32(280), winH-66)
	menu := ui.Column(c.Key("brand-menu")).Absolute().Top(50).Left(x).Width(350).MaxHeight(maxMenuH).Padding(9).Gap(4).Radius(14).
		Background(pal.popover).Border(1, pal.popoverBd).Shadow(0, 14, 34, -6, pal.cardShadow).ZIndex(75)
	menu.ObserveInput(func(ev ui.InputEvent) {
		switch ev.Kind {
		case ui.InputPointerDown:
			a.brandMenuDown = true
		case ui.InputPointerUp:
			a.brandMenuDown = false
		}
	})
	menu.Children(func() {
		ui.Scroll(c.Key("brand-menu-scroll")).Grow(1).MinHeight(0).Gap(8).Children(func() {
			secsByID := make(map[string]brandMenuSectionDef, len(brandMenuSectionDefs))
			for _, sec := range a.brandMenuSections() {
				secsByID[sec.id] = sec
			}
			secIdx := 0
			for _, id := range a.brandMenuSectionIDs() {
				if id == "custom" {
					if len(a.customPlatforms) > 0 {
						a.brandMenuSection(c, secIdx, "custom", "自定义平台", len(a.customPlatforms), func(i int) {
							a.brandMenuCustomTile(c, i, a.customPlatforms[i])
						})
						secIdx++
					}
					continue
				}
				if sec, ok := secsByID[id]; ok {
					a.brandMenuSection(c, secIdx, sec.id, sec.title, len(sec.modes), func(i int) {
						a.brandMenuModeTile(c, i, sec.modes[i])
					})
					secIdx++
				}
			}
			ui.Box(c).Height(1).Margin(0, 4).Background(pal.hairline)
			// 分屏 (#166): what plays in a long-video mode goes beside the main pane.
			// keys is the shortcut that does the same, shown at its right (#288).
			action := func(key string, icon *ui.SVG, title, sub, keys string) bool {
				b := ui.ButtonBase(c.Key(key)).Row().Padding(6, 8).Gap(9).Radius(10).AlignItems(ui.Center).FocusRing(false).Label(tl(title))
				if b.Hovered() {
					b.Background(pal.hover)
				}
				b.Children(func() {
					ui.Box(c).Size(24, 24).Center().Children(func() { ui.Icon(c, icon).Size(16, 16).TextColor(pal.text) })
					ui.Column(c).Gap(1).Grow(1).Shrink(1).MinWidth(0).Children(func() {
						ui.Text(c, tl(title)).FontSize(12.5).FontWeight(600).TextColor(pal.text).SingleLine()
						ui.Text(c, tl(sub)).FontSize(11).TextColor(pal.muted).SingleLine()
					})
					if keys != "" {
						ui.Text(c, tl(keys)).FontSize(11).TextColor(pal.faint).SingleLine()
					}
				})
				return b.Clicked()
			}
			ui.Column(c).Gap(2).Children(func() {
				if action("custom-plat-mgr", customIconPlus, "添加 / 管理平台", "接入腾讯/爱奇艺/优酷或自定义新平台", "") {
					a.brandMenuOpen = false
					a.customWeb.dialogOpen = true
				}
				_, playing := a.playback(a.mode)
				splitKey, pinKey, closeKey := a.splitKeyName(), "", ""
				if sideable(a.mode) && playing { // what splitKey does now
					pinKey = splitKey
				} else {
					closeKey = splitKey
				}
				if !a.split.on {
					sub := "副栏接着播上次的长视频，主栏照常用"
					if playing {
						sub = "这里在播的挪到副栏，主栏回到上一个模式"
					}
					if action("split-open", iconLayers, "分屏", sub, splitKey) {
						a.brandMenuOpen = false
						a.splitOpen()
					}
				} else {
					if sideable(a.mode) && action("split-pin", iconPin, "固定到分屏", "把这里在播的挪到副栏", pinKey) {
						a.brandMenuOpen = false
						a.splitPin()
					}
					if action("split-close", iconClose, "退出分屏", "副栏停止播放，只留主栏", closeKey) {
						a.brandMenuOpen = false
						a.splitClose()
					}
				}
				// 退出 (#261): the frameless window has no close button of its own.
				if action("quit", iconLogout, "退出 MyDouyin", "关闭窗口并退出程序", "") {
					a.brandMenuOpen = false
					a.quit()
				}
			})
		})
	})
}

func (a *app) brandMenuSection(c *ui.Context, secIdx int, id, title string, count int, renderItem func(int)) {
	now := c.Now()
	if a.brandDrag.secPos == nil {
		a.brandDrag.secPos = make(map[string]*brandFlipPos)
	}
	fp := a.brandDrag.secPos[id]
	if fp == nil {
		fp = &brandFlipPos{}
		a.brandDrag.secPos[id] = fp
	}

	secCol := ui.Column(c.Key("brand-sec:" + id)).Gap(4).Radius(10).Padding(2, 2, 4, 2)
	isSelfDragging := a.brandDrag.draggingSec && a.brandDrag.activeSec == id

	// Live iOS-style section reorder while dragging over another section.
	if v, over := ui.DragOver[brandSectionDrag](secCol); over && v.id != id {
		swapKey := "sec:" + v.id + "->" + id
		if a.brandDrag.lastSwapKey != swapKey && now.Sub(a.brandDrag.lastSwapAt) >= brandSwapCooldown {
			a.brandDrag.lastSwapAt = now
			a.brandDrag.lastSwapKey = swapKey
			a.brandMenuReorderSection(v.id, id)
		}
		secCol.Background(pal.accent.Alpha(0.08)).Border(1, pal.accent.Alpha(0.45))
	}
	if v, ok := ui.Drop[brandSectionDrag](secCol); ok && v.id != id {
		a.brandMenuReorderSection(v.id, id)
	}

	// Pure logical slot Y (zero Bounds feedback loop).
	_, dy := fp.stepSlot(c, 0, float32(secIdx)*88, now)
	if dy != 0 {
		secCol.Translate(0, dy)
	}
	secAlpha := secCol.AnimateTo("sec-drag-alpha", onOff(isSelfDragging, float32(0.45), 1), ui.Snappy)
	secScale := secCol.AnimateTo("sec-drag-scale", onOff(isSelfDragging, float32(0.97), 1), ui.Snappy)
	if secAlpha < 0.999 {
		secCol.Opacity(secAlpha)
	}
	if secScale < 0.999 {
		secCol.Scale(secScale, secScale)
	}
	if isSelfDragging {
		secCol.Background(pal.accent.Alpha(0.07)).Border(1, pal.accent.Alpha(0.35))
	}

	secCol.Children(func() {
		hdr := ui.Row(c.Key("brand-sec-hdr:"+id)).Padding(2, 6).Gap(4).Radius(6).AlignItems(ui.Center).
			Cursor(ui.CursorPointer).Drag(brandSectionDrag{id: id}).Label(tl("拖动调整分组 " + title))
		if hdr.Dragging() {
			a.brandDrag.nextDragSec = true
			a.brandDrag.activeSec = id
			c.AnimationFrame()
		}
		if hdr.Hovered() {
			hdr.Background(pal.hover)
		}
		hdr.Children(func() {
			ui.Text(c, tl(title)).FontSize(11).FontWeight(600).TextColor(onOff(hdr.Hovered(), pal.strong, pal.muted)).SingleLine().Grow(1)
			if hdr.Hovered() || hdr.Dragging() {
				ui.Text(c, tl("按住拖动")).FontSize(10).TextColor(pal.faint).SingleLine()
			}
		})
		for start := 0; start < count; start += brandMenuGridCols {
			end := min(start+brandMenuGridCols, count)
			ui.Row(c.Key("brand-sec-row:"+id+":"+strconv.Itoa(start))).Gap(6).AlignItems(ui.Center).Children(func() {
				for i := start; i < end; i++ {
					renderItem(i)
				}
			})
		}
	})
}

func (a *app) brandMenuModeTile(c *ui.Context, slotIdx int, m appMode) {
	now := c.Now()
	active := a.mode == m && !a.customWeb.open
	side := a.split.on && m == a.split.side
	keyText := a.modeKeyName(m)
	subtitle := modeAbout[m].sub
	if side {
		subtitle = "在副栏播放 · 点这里换到主栏"
	}
	tip := modeTitle(m) + " · " + subtitle
	if keyText != "" {
		tip += "（" + keyText + "）"
	}
	b := ui.ButtonBase(c.Key("mode:"+m.String())).Column().Width(78).Height(58).Padding(6, 4).Gap(4).Radius(10).
		AlignItems(ui.Center).Justify(ui.Center).FocusRing(false).
		Label(tl("切换到 " + modeTitle(m))).Tooltip(tl(tip)).Drag(modeDrag{mode: m})

	draggingSelf := b.Dragging()
	if draggingSelf {
		a.brandDrag.nextDragMode = true
		a.brandDrag.activeMode = m
		c.AnimationFrame()
	}

	// Live iOS SpringBoard reorder with anti-jitter swapKey + cooldown.
	dropHover := false
	if v, over := ui.DragOver[modeDrag](b); over && v.mode != m && brandMenuSectionOf(v.mode) == brandMenuSectionOf(m) {
		dropHover = true
		swapKey := "mode:" + v.mode.String() + "->" + m.String()
		if a.brandDrag.lastSwapKey != swapKey && now.Sub(a.brandDrag.lastSwapAt) >= brandSwapCooldown {
			a.brandDrag.lastSwapAt = now
			a.brandDrag.lastSwapKey = swapKey
			a.brandMenuReorderMode(v.mode, m)
		}
	}
	if v, ok := ui.Drop[modeDrag](b); ok && v.mode != m {
		a.brandMenuReorderMode(v.mode, m)
	}

	// Pure logical grid slot FLIP slide (zero Bounds feedback loop!).
	col := slotIdx % brandMenuGridCols
	row := slotIdx / brandMenuGridCols
	dx, dy := a.brandDrag.modePos[m].stepSlot(c, float32(col)*84, float32(row)*62, now)
	if dx != 0 || dy != 0 {
		b.Translate(dx, dy)
	}

	// iOS SpringBoard: the underlying slot becomes a clean empty placeholder
	// while the single dragged copy floats under the cursor (no duplicate icon).
	scaleTarget := float32(1.0)
	if draggingSelf {
		scaleTarget = 0.96
	} else if dropHover {
		scaleTarget = 1.04
	}
	sc := b.AnimateTo("tile-scale", scaleTarget, ui.Snappy)
	if math.Abs(float64(sc-1.0)) > 0.002 {
		b.Scale(sc, sc)
	}
	siblingJiggle := a.brandDrag.draggingMode && !draggingSelf && brandMenuSectionOf(a.brandDrag.activeMode) == brandMenuSectionOf(m)
	if siblingJiggle {
		b.Rotate(brandJiggleDeg(now, int(m)))
		c.AnimationFrame()
	}

	switch {
	case draggingSelf:
		b.Background(pal.accent.Alpha(0.07)).Border(1, pal.accent.Alpha(0.32))
	case dropHover:
		b.Background(pal.accent.Alpha(0.14)).Border(1.5, pal.accent)
	case siblingJiggle:
		b.Background(pal.raised).Border(1, pal.hairline)
	case b.Hovered():
		b.Background(pal.hover)
		if active {
			b.Border(1, pal.hairline)
		}
	case active:
		b.Background(pal.press).Border(1, pal.hairline)
	}
	b.Children(func() {
		if draggingSelf {
			return
		}
		ui.Image(c, modeLogo(m)).Size(28, 28)
		ui.Text(c, tl(modeTitle(m))).FontSize(11).FontWeight(onOff(active, 700, 500)).
			TextColor(onOff(active, pal.strong, pal.text)).SingleLine()
		if active {
			ui.Box(c).Absolute().Top(5).Right(5).Size(11, 11).Center().Children(func() {
				ui.Icon(c, iconCheck).Size(11, 11).TextColor(pal.accent)
			})
		} else if side {
			ui.Box(c).Absolute().Top(4).Right(5).Children(func() {
				ui.Text(c, tl("副")).FontSize(9.5).FontWeight(700).TextColor(pal.accent).SingleLine()
			})
		}
	})
	if b.Clicked() {
		a.switchMode(m)
	}
}

func (a *app) brandMenuCustomTile(c *ui.Context, slotIdx int, plat CustomPlatform) {
	now := c.Now()
	active := a.customWeb.open && a.customWeb.active.ID == plat.ID
	tip := plat.Name
	if plat.Subtitle != "" {
		tip += " · " + plat.Subtitle
	}
	b := ui.ButtonBase(c.Key("custom-plat:"+plat.ID)).Column().Width(78).Height(58).Padding(6, 4).Gap(4).Radius(10).
		AlignItems(ui.Center).Justify(ui.Center).FocusRing(false).
		Label(tl("打开 " + plat.Name)).Tooltip(tip).Drag(customPlatDrag{id: plat.ID})
	draggingSelf := b.Dragging()
	if draggingSelf {
		a.brandDrag.nextDragCust = true
		a.brandDrag.activeCustom = plat.ID
		c.AnimationFrame()
	}
	dropHover := false
	if v, over := ui.DragOver[customPlatDrag](b); over && v.id != plat.ID {
		dropHover = true
		swapKey := "cust:" + v.id + "->" + plat.ID
		if a.brandDrag.lastSwapKey != swapKey && now.Sub(a.brandDrag.lastSwapAt) >= brandSwapCooldown {
			a.brandDrag.lastSwapAt = now
			a.brandDrag.lastSwapKey = swapKey
			a.brandMenuReorderCustom(v.id, plat.ID)
		}
	}
	if v, ok := ui.Drop[customPlatDrag](b); ok && v.id != plat.ID {
		a.brandMenuReorderCustom(v.id, plat.ID)
	}
	if a.brandDrag.customPos == nil {
		a.brandDrag.customPos = make(map[string]*brandFlipPos)
	}
	fp := a.brandDrag.customPos[plat.ID]
	if fp == nil {
		fp = &brandFlipPos{}
		a.brandDrag.customPos[plat.ID] = fp
	}
	col := slotIdx % brandMenuGridCols
	row := slotIdx / brandMenuGridCols
	dx, dy := fp.stepSlot(c, float32(col)*84, float32(row)*62, now)
	if dx != 0 || dy != 0 {
		b.Translate(dx, dy)
	}
	sc := b.AnimateTo("cust-scale", onOff(draggingSelf, float32(0.96), onOff(dropHover, float32(1.04), 1)), ui.Snappy)
	if math.Abs(float64(sc-1.0)) > 0.002 {
		b.Scale(sc, sc)
	}
	siblingJiggle := a.brandDrag.draggingCust && !draggingSelf
	if siblingJiggle {
		seed := len(plat.ID)
		if len(plat.ID) > 0 {
			seed += int(plat.ID[0])
		}
		b.Rotate(brandJiggleDeg(now, seed))
		c.AnimationFrame()
	}
	switch {
	case draggingSelf:
		b.Background(pal.accent.Alpha(0.07)).Border(1, pal.accent.Alpha(0.32))
	case dropHover:
		b.Background(pal.accent.Alpha(0.14)).Border(1.5, pal.accent)
	case siblingJiggle:
		b.Background(pal.raised).Border(1, pal.hairline)
	case b.Hovered():
		b.Background(pal.hover)
		if active {
			b.Border(1, pal.hairline)
		}
	case active:
		b.Background(pal.press).Border(1, pal.hairline)
	}
	b.Children(func() {
		if draggingSelf {
			return
		}
		ui.Image(c, a.customPlatformIcon(plat)).Size(28, 28)
		rawText(c, plat.Name).FontSize(11).FontWeight(onOff(active, 700, 500)).
			TextColor(onOff(active, pal.strong, pal.text)).SingleLine()
		if active {
			ui.Box(c).Absolute().Top(5).Right(5).Size(11, 11).Center().Children(func() {
				ui.Icon(c, iconCheck).Size(11, 11).TextColor(pal.accent)
			})
		}
	})
	if b.Clicked() {
		a.openCustomPlatform(plat)
	}
}

func (a *app) brandMenuGroupRow(c *ui.Context, g modeGroup, groupIdx int) {
	keyText := modeGroupKeyName(groupIdx)
	if len(g.modes) == 1 {
		m := g.modes[0]
		active := a.mode == m
		subtitle := modeAbout[m].sub
		if a.split.on && m == a.split.side {
			subtitle = "在副栏播放 · 点这里换到主栏"
		}
		b := ui.ButtonBase(c.Key("mode:"+m.String())).Row().MinHeight(50).Padding(9, 10).Gap(10).Radius(10).
			AlignItems(ui.Center).FocusRing(false).Label(tl("切换到 " + modeTitle(m))).Drag(modeDrag{mode: m})
		switch {
		case b.Hovered():
			b.Background(pal.hover)
		case active:
			b.Background(pal.press)
		}
		b.Children(func() {
			ui.Image(c, modeLogo(m)).Size(28, 28)
			ui.Column(c).Gap(2).Grow(1).Shrink(1).MinWidth(0).Children(func() {
				ui.Text(c, tl(modeTitle(m))).FontSize(13.5).FontWeight(onOff(active, 700, 600)).
					TextColor(onOff(active, pal.strong, pal.text)).SingleLine()
				ui.Text(c, tl(subtitle)).FontSize(11.5).TextColor(pal.muted).SingleLine()
			})
			ui.Row(c).Gap(6).AlignItems(ui.Center).Shrink(0).Children(func() {
				if keyText != "" {
					ui.Text(c, tl(keyText)).FontSize(11).TextColor(pal.faint).SingleLine()
				}
				ui.Box(c).Size(14, 14).Center().Children(func() {
					if active {
						ui.Icon(c, iconCheck).Size(14, 14).TextColor(pal.accent)
					}
				})
			})
		})
		if b.Clicked() {
			a.switchMode(m)
		}
		if b.Dragging() { // the menu and its backdrop go, for the drop targets under them
			a.brandMenuOpen = false
		}
		return
	}

	primary := a.groupPrimary(g)
	groupActive := slices.Contains(g.modes, a.mode)
	var siblings []appMode
	for _, m := range g.modes {
		if m != primary {
			siblings = append(siblings, m)
		}
	}

	row := ui.Row(c.Key("mode-group:"+g.id.String())).Height(50).Padding(0, 10, 0, 6).Gap(6).Radius(10).AlignItems(ui.Center)
	_, _, rowOver := row.PointerPosition()
	wantHover := row.Hovered() || rowOver
	// Do not morph a row's layout while a pointer button is held down; keeping
	// the pre-press layout prevents a draggable button's X from shifting
	// mid-click and being mistaken for a drag.
	hovered := a.brandMenuHover[g.id]
	if !a.brandMenuDown {
		hovered = wantHover
		a.brandMenuHover[g.id] = hovered
	}
	switch {
	case hovered:
		row.Background(pal.hover)
	case groupActive:
		row.Background(pal.press)
	}
	row.Children(func() {
		// Keep mode buttons under one stable strip container in both unhovered
		// and hovered states so pointer press/click/drag state survives the
		// transition without unmounting or resetting widget identity.
		strip := ui.Row(c.Key("mode-strip:"+g.id.String())).Grow(1).Shrink(1).MinWidth(0).AlignItems(ui.Center)
		if !hovered {
			strip.Height(44).Gap(6)
			strip.Children(func() {
				subtitle := modeAbout[primary].sub
				if a.split.on && primary == a.split.side {
					subtitle = "在副栏播放 · 点这里换到主栏"
				}
				pb := ui.ButtonBase(c.Key("mode:"+primary.String())).Row().Grow(1).Shrink(1).MinWidth(0).Height(44).
					Padding(0, 4).Gap(9).Radius(8).AlignItems(ui.Center).FocusRing(false).
					Label(tl("切换到 " + modeTitle(primary))).Drag(modeDrag{mode: primary})
				pb.Children(func() {
					modeLogoWithBadge(c, primary, siblings[0], 28, 14)
					ui.Column(c).Gap(2).Grow(1).Shrink(1).MinWidth(0).Children(func() {
						ui.Row(c).Gap(5).AlignItems(ui.Center).Children(func() {
							ui.Text(c, tl(modeTitle(primary))).FontSize(13.5).FontWeight(onOff(groupActive, 700, 600)).
								TextColor(onOff(groupActive, pal.strong, pal.text)).SingleLine()
							ui.Box(c).Padding(1, 5).Radius(4).Background(pal.pillBg).Shrink(0).Children(func() {
								ui.Text(c, tl(g.name)).FontSize(10).TextColor(pal.muted).SingleLine()
							})
						})
						ui.Text(c, tl(subtitle)).FontSize(11.5).TextColor(pal.muted).SingleLine()
					})
				})
				if pb.Clicked() {
					a.switchMode(primary)
				}
				if pb.Dragging() {
					a.brandMenuOpen = false
				}
				for _, sib := range siblings {
					sb := ui.ButtonBase(c.Key("mode:"+sib.String())).Size(22, 22).Radius(6).Center().FocusRing(false).
						Label(tl("切换到 " + modeTitle(sib))).Tooltip(tl("切换到 " + modeTitle(sib))).Drag(modeDrag{mode: sib}).
						Background(pal.pillBg).Border(1, onOff(a.split.on && sib == a.split.side, pal.accent, pal.hairline))
					if sb.Hovered() {
						sb.Background(pal.press)
					}
					sb.Children(func() {
						ui.Image(c, modeLogo(sib)).Size(15, 15)
					})
					if sb.Clicked() {
						a.switchMode(sib)
					}
					if sb.Dragging() {
						a.brandMenuOpen = false
					}
				}
			})
		} else {
			strip.Height(38).Padding(3).Gap(3).Radius(9).Background(pal.pillBg).Border(1, pal.hairline)
			strip.Children(func() {
				for _, m := range g.modes {
					selected := m == a.mode || (!groupActive && m == primary)
					name := modeAbout[m].short
					if a.split.on && m == a.split.side {
						name = name + "·副"
					}
					tb := ui.ButtonBase(c.Key("mode:"+m.String())).Row().Grow(1).Shrink(1).MinWidth(0).Height(32).
						Padding(0, 6).Gap(5).Radius(7).AlignItems(ui.Center).Justify(ui.Center).FocusRing(false).
						Label(tl("切换到 " + modeTitle(m))).Drag(modeDrag{mode: m})
					switch {
					case tb.Hovered():
						tb.Background(pal.press)
					case selected:
						tb.Background(pal.raised).Border(1, pal.hairline)
					}
					tb.Children(func() {
						ui.Image(c, modeLogo(m)).Size(16, 16)
						ui.Text(c, tl(name)).FontSize(12.5).FontWeight(onOff(selected, 700, 500)).
							TextColor(onOff(selected || tb.Hovered(), pal.strong, pal.text)).SingleLine()
					})
					if tb.Clicked() {
						a.switchMode(m)
					}
					if tb.Dragging() {
						a.brandMenuOpen = false
					}
				}
			})
		}

		ui.Row(c).Gap(6).AlignItems(ui.Center).Shrink(0).Children(func() {
			if keyText != "" {
				ui.Text(c, tl(keyText)).FontSize(11).TextColor(pal.faint).SingleLine()
			}
			ui.Box(c).Size(14, 14).Center().Children(func() {
				if groupActive {
					ui.Icon(c, iconCheck).Size(14, 14).TextColor(pal.accent)
				}
			})
		})
	})
}

// modeDock is the mode switcher that comes out of the window's left edge
// while a player shows (#197), so that another mode is a click away however
// deep the page: the pointer resting dockDwell at the edge brings it out, and
// it goes once the pointer has been dockLinger away from it.
type modeDock struct {
	edgeAt      time.Time   // when the pointer came to the edge; zero away from it
	awayAt      time.Time   // when the pointer left the dock out; zero near it
	open        bool
	hoverOn     bool        // whether a multi-mode group's sibling flyout pill is showing
	hoverGroup  modeGroupID // active flyout group id
	hoverY      float32     // vertical center of the hovered multi-mode tile
	flyoutRect  ui.Rect     // last laid-out bounds of the flyout pill
	hoverAwayAt time.Time   // grace period before hiding flyout after pointer leaves corridor
}

const (
	dockEdge         = 6   // how near the left edge the pointer brings the dock out
	dockReach        = 96  // how near it the pointer keeps the dock out: its width and a margin
	dockFlyoutReach  = 260 // widened reach while a sibling flyout pill is open
	dockDwell        = 150 * time.Millisecond
	dockLinger       = 400 * time.Millisecond
	dockFlyoutLinger = 180 * time.Millisecond
)

var dockMotion = ui.ElementTransition{
	Duration: 160 * time.Millisecond,
	Ease:     smoothstep,
	Enter:    &ui.Motion{X: -12},
	Exit:     &ui.Motion{X: -12},
}

// edgeDock brings the dock out, or puts it away, by where the pointer is
// in the window (px, py, over), and draws it while it is out. offered is false
// where it has no place: no player showing, or a dialog or menu over it.
func (a *app) edgeDock(c *ui.Context, px, py float32, over, offered bool) {
	d := &a.edge
	if !offered || a.dockOff {
		*d = modeDock{}
		return
	}
	now := c.Now()
	wait := func(since *time.Time, dur time.Duration) bool {
		if since.IsZero() {
			*since = now
		}
		left := dur - now.Sub(*since)
		if left > 0 {
			c.After(left)
		}
		return left > 0
	}
	reach := float32(dockReach)
	if d.hoverOn {
		reach = dockFlyoutReach
	}
	switch {
	case !d.open && over && px <= dockEdge:
		if !wait(&d.edgeAt, dockDwell) {
			*d = modeDock{open: true}
		}
	case !d.open:
		d.edgeAt = time.Time{}
	case over && px <= reach:
		d.awayAt = time.Time{}
	case !wait(&d.awayAt, dockLinger):
		*d = modeDock{}
	}
	_, h := c.Size()
	groups := a.visibleModeGroups()
	var hoveredAny, hoveredMulti bool
	var hoveredGroup modeGroupID
	var hoveredY float32
	ui.Column(c.Key("mode-dock-rail")).Absolute().Top(0).Bottom(0).Left(8).Justify(ui.Center).ZIndex(65).
		HitTest(func(float32, float32, ui.Rect) bool { return false }).Children(func() {
		if !d.open {
			return
		}
		ui.Scroll(c.Key("mode-dock")).MaxHeight(h-16).Padding(6).Gap(4).Radius(14).
			Background(pal.popover).Border(1, pal.popoverBd).Shadow(0, 10, 28, -8, pal.cardShadow).
			Transition(dockMotion).Label(tl("切换模式")).Children(func() {
			for idx, g := range groups {
				if y, ok := a.dockItem(c, g, idx); ok {
					hoveredAny = true
					if len(g.modes) > 1 {
						hoveredMulti = true
						hoveredGroup = g.id
						hoveredY = y
					}
				}
			}
		})
	})
	if !d.open {
		return
	}

	switch {
	case hoveredMulti:
		d.hoverOn = true
		d.hoverGroup = hoveredGroup
		d.hoverAwayAt = time.Time{}
		if hoveredY > 0 {
			d.hoverY = hoveredY
		} else if py > 0 {
			d.hoverY = py
		}
	case hoveredAny:
		d.hoverOn = false
		d.flyoutRect = ui.Rect{}
		d.hoverAwayAt = time.Time{}
	case d.hoverOn:
		dy := py - d.hoverY
		if dy < 0 {
			dy = -dy
		}
		inFlyout := over && ((d.flyoutRect.W > 0 && nearby(d.flyoutRect, px, py, 14)) || (px <= 250 && d.hoverY > 0 && dy <= 36))
		if inFlyout {
			d.hoverAwayAt = time.Time{}
		} else if !wait(&d.hoverAwayAt, dockFlyoutLinger) {
			d.hoverOn = false
			d.flyoutRect = ui.Rect{}
			d.hoverAwayAt = time.Time{}
		}
	}
	if !d.hoverOn {
		return
	}

	var flyGroup modeGroup
	for _, g := range groups {
		if g.id == d.hoverGroup && len(g.modes) > 1 {
			flyGroup = g
			break
		}
	}
	if len(flyGroup.modes) < 2 {
		d.hoverOn = false
		d.flyoutRect = ui.Rect{}
		return
	}

	top := d.hoverY - 22
	if maxTop := max(float32(8), h-52); top > maxTop {
		top = maxTop
	}
	if top < 8 {
		top = 8
	}
	flyout := ui.Row(c.Key("mode-dock-flyout")).Absolute().Left(76).Top(top).ZIndex(66).
		Padding(5).Gap(4).Radius(12).AlignItems(ui.Center).
		Background(pal.popover).Border(1, pal.popoverBd).Shadow(0, 10, 28, -8, pal.cardShadow)
	if r := flyout.Bounds(); r.W > 0 {
		d.flyoutRect = r
	}
	flyout.Children(func() {
		for _, m := range flyGroup.modes {
			active := m == a.mode
			name := modeAbout[m].short
			about := modeAbout[m].sub
			if a.split.on && m == a.split.side {
				name, about = name+"·副", "在副栏播放 · 点这里换到主栏"
			}
			tb := ui.ButtonBase(c.Key("dock-tab:"+m.String())).Row().Height(34).Padding(0, 10).Gap(6).Radius(8).
				AlignItems(ui.Center).FocusRing(false).Label(tl("切换到 " + modeTitle(m))).
				Tooltip(tl(modeTitle(m) + " · " + about + "（" + a.modeKeyName(m) + "）")).
				Drag(modeDrag{mode: m})
			switch {
			case tb.Hovered():
				tb.Background(pal.hover)
			case active:
				tb.Background(pal.press)
			}
			tb.Children(func() {
				ui.Image(c, modeLogo(m)).Size(20, 20)
				ui.Text(c, tl(name)).FontSize(12.5).FontWeight(onOff(active, 600, 500)).
					TextColor(onOff(active, pal.strong, pal.text)).SingleLine()
			})
			if tb.Clicked() {
				a.edge = modeDock{}
				a.switchMode(m)
			}
			if tb.Dragging() {
				a.edge = modeDock{}
			}
		}
	})
}

// dockItem is g in the edge dock: its primary logo (with a corner sibling badge
// for multi-mode groups) and short name, returning its vertical center and
// whether the pointer is over it.
func (a *app) dockItem(c *ui.Context, g modeGroup, groupIdx int) (centerY float32, hovered bool) {
	primary := a.groupPrimary(g)
	active := slices.Contains(g.modes, a.mode)
	multi := len(g.modes) > 1
	name := modeAbout[primary].short
	if multi {
		name = g.short
	}
	about := modeAbout[primary].sub
	if a.split.on && primary == a.split.side {
		name, about = modeAbout[primary].short+"·副", "在副栏播放 · 点这里换到主栏"
	} else if a.split.on && slices.Contains(g.modes, a.split.side) {
		name = g.short + "·副"
	}
	b := ui.ButtonBase(c.Key("dock:" + primary.String())).Column().Width(60).PaddingY(7).Gap(4).Radius(10).
		AlignItems(ui.Center).Label(tl("切换到 " + modeTitle(primary))).Tooltip(tl(modeTitle(primary) + " · " + about + "（" + modeGroupKeyName(groupIdx) + "）")).
		Drag(modeDrag{mode: primary})
	_, _, tileOver := b.PointerPosition()
	hovered = b.Hovered() || tileOver
	if r := b.Bounds(); r.H > 0 {
		centerY = r.Y + r.H/2
	}
	switch {
	case hovered || (multi && a.edge.hoverOn && a.edge.hoverGroup == g.id):
		b.Background(pal.hover)
	case active:
		b.Background(pal.press)
	}
	b.Children(func() {
		if multi {
			sib := g.modes[0]
			if sib == primary {
				sib = g.modes[1]
			}
			modeLogoWithBadge(c, primary, sib, 26, 13)
		} else {
			ui.Image(c, modeLogo(primary)).Size(26, 26)
		}
		ui.Text(c, tl(name)).FontSize(11).FontWeight(onOff(active, 600, 400)).TextColor(onOff(active, pal.strong, pal.text)).SingleLine()
	})
	if b.Clicked() {
		a.edge = modeDock{}
		a.switchMode(primary)
	}
	if b.Dragging() {
		a.edge = modeDock{}
	}
	return centerY, hovered
}

// modeSettings is 设置 → 频道与账号's mode ordering, visibility, launch page
// and edge dock controls (#197).
func (a *app) modeSettings(c *ui.Context, group func(string, func()), row func(string, string, func()), seg func(string, string, string, []string, func(string))) {
	group("频道顺序与显示", func() {
		ms := a.modes.ordered()
		lastShown := len(a.modes.shown()) == 1
		moveBtn := func(key string, icon *ui.SVG, label string, disabled bool) bool {
			b := ui.ButtonBase(c.Key(key)).Size(26, 26).Radius(6).Center().FocusRing(false).
				Disabled(disabled).Label(tl(label)).Border(1, pal.hairline)
			if disabled {
				b.Opacity(0.32)
			} else if b.Hovered() || b.FocusVisible() {
				b.Background(pal.press)
			} else {
				b.Background(pal.pillBg)
			}
			b.Children(func() {
				ui.Icon(c, icon).Size(13, 13).TextColor(onOff(b.Hovered() && !disabled, pal.strong, pal.muted))
			})
			return !disabled && b.Clicked()
		}
		for i, m := range ms {
			row(modeTitle(m), modeAbout[m].sub, func() {
				ui.Row(c).Gap(6).AlignItems(ui.Center).Children(func() {
					if moveBtn("mode-up:"+m.String(), iconChevronUp, modeTitle(m)+" 上移", i == 0) {
						a.modes.move(m, -1)
					}
					if moveBtn("mode-down:"+m.String(), iconChevronDown, modeTitle(m)+" 下移", i == len(ms)-1) {
						a.modes.move(m, 1)
					}
					shown := !a.modes.hidden[m]
					sw := ui.Switch(c.Key("mode-shown:"+m.String()), &shown).Label(tl("显示 " + modeTitle(m))).Disabled(shown && lastShown)
					if sw.Changed() {
						a.modes.hide(m, !shown)
					}
				})
			})
		}
		row("恢复默认", "顺序和显示同时用于左上角的模式菜单、左边缘浮窗和「循环切换模式」快捷键，至少留一个", func() {
			order, hidden := a.modes.names()
			if ui.Button(c.Key("modes-reset"), tl("恢复默认")).Disabled(order == nil && hidden == nil).Clicked() {
				a.modes = modeLayout{}
			}
		})
	})
	group("启动与快捷切换", func() {
		row("左边缘呼出频道浮窗", "播放时把鼠标停在窗口最左边，弹出频道列表", func() {
			on := !a.dockOff
			if ui.Switch(c.Key("edgeDock"), &on).Label(tl("左边缘模式浮窗开关")).Changed() {
				a.dockOff = !on
			}
		})
	})
}
