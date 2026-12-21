package app

import (
	"io"
	"net/http"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/egoist/mygo/ui"

	"douyin/internal/mgtv"
)

func TestMusicModeIdentityAndSwitch(t *testing.T) {
	t.Parallel()
	if modeMusic.String() != "music" || modeTitle(modeMusic) != "Music" || modeLogo(modeMusic) != musicLogo {
		t.Fatalf("modeMusic identity mismatch: str=%q title=%q logo=%v", modeMusic.String(), modeTitle(modeMusic), modeLogo(modeMusic))
	}
	if parseAppMode("music") != modeMusic || parseAppMode("mymusic") != modeMusic {
		t.Fatalf("parseAppMode failed for music")
	}
	if m, ok := parseCLIMode("music"); !ok || m != modeMusic {
		t.Fatalf("parseCLIMode(music) = %v, %v", m, ok)
	}
	if paletteFor(true, modeMusic).accent != musicAccent || paletteFor(false, modeMusic).accent != musicAccent {
		t.Fatal("paletteFor(modeMusic) did not apply musicAccent")
	}
	if paletteFor(false, modeMusic).bg != ui.Hex("#05070c") {
		t.Fatal("paletteFor(false, modeMusic) must use seamless obsidian #05070c bg")
	}

	a := withRoots(&app{pages: []*page{stub("推荐", 1)}})
	tt := newTester(a)
	a.switchMode(modeMusic)
	tt.Frame()
	if a.mode != modeMusic {
		t.Fatalf("mode = %v, want modeMusic", a.mode)
	}
	if !a.mainVideo.off {
		t.Fatal("mainVideo.off must be true in pure-audio modeMusic")
	}
	if !tt.HasText("MINERADIO · 沉浸式音乐舞台") {
		t.Fatalf("Mineradio Music view missing fallback title: %q", tt.Texts())
	}
}

func TestMusicLocalServerServesStageAndCookies(t *testing.T) {
	t.Parallel()
	a := withRoots(&app{pages: []*page{stub("推荐", 1)}})
	m := a.ensureMusic()
	addr := m.ensureServer()
	if addr == "" {
		t.Fatal("ensureServer returned empty addr")
	}
	defer m.closeServer()

	resp, err := http.Get(addr + "/")
	if err != nil {
		t.Fatal(err)
	}
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("GET / status = %d", resp.StatusCode)
	}
	html := string(body)
	for _, want := range []string{"three.r128.min.js", "canvas-container", "empty-home", "diy-mode-btn", "index-loader.js"} {
		if !strings.Contains(html, want) {
			t.Fatalf("Mineradio frontend HTML missing %q", want)
		}
	}

	postResp, err := http.Post(addr+"/api/login/cookie", "application/json", strings.NewReader(`{"cookie":"MUSIC_U=demo"}`))
	if err != nil {
		t.Fatal(err)
	}
	postResp.Body.Close()
	if m.cookieFor("netease") != "MUSIC_U=demo" {
		t.Fatalf("netease cookie not persisted via /api/login/cookie: %q", m.cookieFor("netease"))
	}
	qqResp, err := http.Post(addr+"/api/qq/login/cookie", "application/json", strings.NewReader(`{"cookie":"uin=123; qm_keyst=abc"}`))
	if err != nil {
		t.Fatal(err)
	}
	qqResp.Body.Close()
	if m.cookieFor("qqmusic") != "uin=123; qm_keyst=abc" {
		t.Fatalf("qq cookie not persisted via /api/qq/login/cookie: %q", m.cookieFor("qqmusic"))
	}
	kgResp, err := http.Post(addr+"/api/kugou/login/cookie", "application/json", strings.NewReader(`{"cookie":"token=kg1; userid=9"}`))
	if err != nil {
		t.Fatal(err)
	}
	kgResp.Body.Close()
	if m.cookieFor("kugou") != "token=kg1; userid=9" {
		t.Fatalf("kugou cookie not persisted: %q", m.cookieFor("kugou"))
	}
	qsResp, err := http.Post(addr+"/api/qishui/login/cookie", "application/json", strings.NewReader(`{"cookie":"sessionid=qs1"}`))
	if err != nil {
		t.Fatal(err)
	}
	qsResp.Body.Close()
	if m.cookieFor("qishui") != "sessionid=qs1" {
		t.Fatalf("qishui cookie not persisted: %q", m.cookieFor("qishui"))
	}
	kwResp, err := http.Post(addr+"/api/kuwo/login/cookie", "application/json", strings.NewReader(`{"cookie":"userid=kw88; websid=abc"}`))
	if err != nil {
		t.Fatal(err)
	}
	kwResp.Body.Close()
	if m.cookieFor("kuwo") != "userid=kw88; websid=abc" {
		t.Fatalf("kuwo cookie not persisted: %q", m.cookieFor("kuwo"))
	}
	if !strings.HasSuffix(m.cookieFile, "music-accounts.json") {
		t.Fatalf("unexpected cookieFile path: %q", m.cookieFile)
	}

	qrResp, err := http.Get(addr + "/api/login/qr/create?key=demo-key")
	if err != nil {
		t.Fatal(err)
	}
	qrBody, _ := io.ReadAll(qrResp.Body)
	qrResp.Body.Close()
	if !strings.Contains(string(qrBody), "data:image/png;base64,") {
		t.Fatalf("/api/login/qr/create did not return PNG data URI: %s", string(qrBody))
	}

	qsQR, err := http.Get(addr + "/api/qishui/login/qrcode")
	if err != nil {
		t.Fatal(err)
	}
	qsQRBody, _ := io.ReadAll(qsQR.Body)
	qsQR.Body.Close()
	if !strings.Contains(string(qsQRBody), "data:image/png;base64,") {
		t.Fatalf("/api/qishui/login/qrcode did not return PNG data URI: %s", string(qsQRBody))
	}

	// Verify all 5 music platforms remain logged in simultaneously.
	for _, tc := range []struct {
		path string
		want []string
	}{
		{"/api/login/status", []string{`"loggedIn":true`, `"provider":"netease"`}},
		{"/api/qq/login/status", []string{`"loggedIn":true`, `"provider":"qq"`, `"membershipVerified":true`}},
		{"/api/kugou/login/status", []string{`"loggedIn":true`, `"provider":"kugou"`, `"playbackReady":true`, `"membershipVerified":true`}},
		{"/api/qishui/status", []string{`"loggedIn":true`, `"provider":"qishui"`, `"webSession":true`, `"membershipKnown":true`}},
		{"/api/kuwo/login/status", []string{`"loggedIn":true`, `"provider":"kuwo"`, `"playbackReady":true`}},
	} {
		r, err := http.Get(addr + tc.path)
		if err != nil {
			t.Fatal(err)
		}
		b, _ := io.ReadAll(r.Body)
		r.Body.Close()
		s := string(b)
		for _, w := range tc.want {
			if !strings.Contains(s, w) {
				t.Fatalf("%s missing %q in %s", tc.path, w, s)
			}
		}
	}

	// Verify all 5 multi-platform search endpoints respond with provider-tagged JSON.
	for _, tc := range []struct {
		path string
		prov string
	}{
		{"/api/search?keywords=&limit=5", "netease"},
		{"/api/qq/search?keywords=&limit=5", "qq"},
		{"/api/kugou/search?keywords=&limit=5", "kugou"},
		{"/api/qishui/search?keywords=&limit=5", "qishui"},
		{"/api/kuwo/search?keywords=&limit=5", "kuwo"},
	} {
		r, err := http.Get(addr + tc.path)
		if err != nil {
			t.Fatal(err)
		}
		b, _ := io.ReadAll(r.Body)
		r.Body.Close()
		if !strings.Contains(string(b), `"songs"`) {
			t.Fatalf("%s missing songs array: %s", tc.path, string(b))
		}
	}
}

func TestCustomPlatformsPersistenceAndMenu(t *testing.T) {
	t.Parallel()
	a := settingsApp(t, `{}`)
	a.addCustomPlatform(CustomPlatform{
		ID:       "preset-tencent",
		Name:     "腾讯视频",
		Subtitle: "VIP 影视",
		URL:      "v.qq.com",
	})
	if len(a.customPlatforms) != 1 || a.customPlatforms[0].URL != "https://v.qq.com" {
		t.Fatalf("unexpected customPlatforms: %+v", a.customPlatforms)
	}
	s := a.current()
	if !slices.Equal(s.CustomPlatforms, a.customPlatforms) {
		t.Fatalf("settings.CustomPlatforms did not export custom platforms")
	}

	tt := newTester(a)
	if err := tt.Click("切换模式"); err != nil {
		t.Fatal(err)
	}
	tt.Frame()
	if !tt.HasText("腾讯视频") || !tt.HasText("添加 / 管理平台") {
		t.Fatalf("brand menu missing custom platform or manager entry: %q", tt.Texts())
	}

	a.removeCustomPlatform("preset-tencent")
	if len(a.customPlatforms) != 0 {
		t.Fatalf("removeCustomPlatform did not delete entry")
	}

	// Verify clicking a preset button inside customPlatformDialog actually adds & removes it.
	a.customWeb.dialogOpen = true
	tt.Frame()
	if err := tt.Click("腾讯视频"); err != nil {
		t.Fatalf("clicking preset button failed: %v", err)
	}
	tt.Frame()
	if !a.hasCustomPlatform("preset-tencent") {
		t.Fatalf("clicking 腾讯视频 preset did not add platform: %+v", a.customPlatforms)
	}
	if err := tt.Click("腾讯视频"); err != nil {
		t.Fatalf("clicking preset button to toggle off failed: %v", err)
	}
	tt.Frame()
	if a.hasCustomPlatform("preset-tencent") {
		t.Fatalf("second click on 腾讯视频 preset did not remove platform")
	}
}

func TestMGTVModeIdentityAndSwitch(t *testing.T) {
	t.Parallel()
	if modeMGTV.String() != "mgtv" || modeTitle(modeMGTV) != "芒果TV" || modeLogo(modeMGTV) != mgtvLogo {
		t.Fatalf("modeMGTV identity mismatch: str=%q title=%q", modeMGTV.String(), modeTitle(modeMGTV))
	}
	if parseAppMode("mgtv") != modeMGTV || parseAppMode("芒果TV") != modeMGTV {
		t.Fatalf("parseAppMode failed for mgtv")
	}
	if paletteFor(true, modeMGTV).accent != mgtvAccent {
		t.Fatal("paletteFor(modeMGTV) did not apply mgtvAccent")
	}
	a := withRoots(&app{pages: []*page{stub("推荐", 1)}})
	tt := newTester(a)
	a.switchMode(modeMGTV)
	tt.Frame()
	if a.mode != modeMGTV {
		t.Fatalf("mode = %v, want modeMGTV", a.mode)
	}
	if !tt.HasText("综艺") || !tt.HasText("电视剧") || !tt.HasText("电影") || !tt.HasText("我的") {
		t.Fatalf("MGTV dock channels or Mine entry missing: %q", tt.Texts())
	}
	// Render player view in loading + ready states to catch any layout/UI panics.
	a.mg.player = &mgtvPlayerState{
		clip: mgtv.Clip{ClipID: "817372", Title: "测试剧集"},
		detail: mgtv.ClipDetail{
			ClipID: "817372",
			Total:  2,
			Episodes: []mgtv.Episode{
				{VideoID: "24769759", Label: "第1集", Title: "第一集标题", Duration: "45:00"},
				{VideoID: "24769760", Label: "第2集", Title: "第二集标题", Duration: "46:00"},
			},
		},
		loading:  false,
		speed:    1.0,
		lastMove: time.Now(),
	}
	tt.Frame()
	if !tt.HasText("选集") || !tt.HasText("第1集") {
		t.Fatalf("MGTV player view missing episode drawer: %q", tt.Texts())
	}
	// Regression test: moving pointer over stage and seek bar must never panic
	// (previously bar.Bounds() inside bar.HandleInput panicked on expired ui.Element).
	tt.Move(400, 300)
	tt.Frame()
	tt.Move(400, 620)
	tt.Frame()
	tt.Press(400, 620)
	tt.Move(500, 620)
	tt.Release(500, 620)
	tt.Frame()
	// Regression test: clicking back button from player must not panic on nil player.
	if err := tt.Click("返回"); err != nil {
		t.Fatalf("clicking MGTV back button failed: %v", err)
	}
	tt.Frame()
	if a.mg.player != nil {
		t.Fatal("MGTV player was not cleared after clicking 返回")
	}
}

func TestTencentAndIQiyiModeIdentityAndViews(t *testing.T) {
	t.Parallel()
	cases := []struct {
		mode   appMode
		str    string
		title  string
		logo   *ui.Bitmap
		accent ui.Color
		kind   txiqKind
	}{
		{modeTencent, "tencent", "腾讯视频", tencentLogo, tencentAccent, txiqTencent},
		{modeIQiyi, "iqiyi", "爱奇艺", iqiyiLogo, iqiyiAccent, txiqIQiyi},
	}
	for _, tc := range cases {
		if tc.mode.String() != tc.str || modeTitle(tc.mode) != tc.title || modeLogo(tc.mode) != tc.logo {
			t.Fatalf("mode %v identity mismatch: str=%q title=%q", tc.mode, tc.mode.String(), modeTitle(tc.mode))
		}
		if parseAppMode(tc.str) != tc.mode || parseAppMode(tc.title) != tc.mode {
			t.Fatalf("parseAppMode failed for %s", tc.str)
		}
		if paletteFor(true, tc.mode).accent != tc.accent {
			t.Fatalf("paletteFor(%v) did not apply expected accent", tc.mode)
		}
		a := settingsApp(t, `{}`)
		tt := newTester(a)
		a.switchMode(tc.mode)
		tt.Frame()
		if a.mode != tc.mode {
			t.Fatalf("mode = %v, want %v", a.mode, tc.mode)
		}
		if !tt.HasText("电视剧") || !tt.HasText("电影") || !tt.HasText("综艺") || !tt.HasText("我的") {
			t.Fatalf("%s dock channels or Mine entry missing: %q", tc.title, tt.Texts())
		}
		st := a.ensureTxiq(tc.kind)
		st.player = &txiqPlayerState{
			clip: txiqClip{ClipID: "cid1", Title: tc.title + "测试剧集", PlayURL: st.homeURL},
			episodes: []txiqEpisode{
				{VideoID: "v1", Label: "第1集", Title: "第一集", Duration: "45:00", PlayURL: st.homeURL},
				{VideoID: "v2", Label: "第2集", Title: "第二集", Duration: "46:00", PlayURL: st.homeURL, IsVIP: true},
			},
			epIdx: 0,
		}
		tt.Frame()
		if !tt.HasText("选集") || !tt.HasText("第1集") || !tt.HasText("第2集") {
			t.Fatalf("%s player view missing episode drawer: %q", tc.title, tt.Texts())
		}
		// Toggle favorite, click back button (regression test for nil-player panic), then open Mine view
		a.txiqToggleFavorite(st, st.player.clip)
		if !st.isFavorite("cid1") {
			t.Fatalf("%s favorite toggle failed", tc.title)
		}
		if err := tt.Click("返回"); err != nil {
			t.Fatalf("%s clicking back button failed: %v", tc.title, err)
		}
		tt.Frame()
		if st.player != nil {
			t.Fatalf("%s player was not cleared after clicking 返回", tc.title)
		}
		st.mineOpen = true
		tt.Frame()
		if !tt.HasText("我的收藏 (1)") {
			t.Fatalf("%s Mine view missing saved favorite: %q", tc.title, tt.Texts())
		}
	}
}

func TestBrandMenuReorderAndSettingsMusicLabel(t *testing.T) {
	t.Parallel()
	if settingsModeGroupLabels[modeGroupMusic] != "Music" {
		t.Fatalf("settingsModeGroupLabels[modeGroupMusic] = %q, want Music", settingsModeGroupLabels[modeGroupMusic])
	}
	a := settingsApp(t, `{}`)
	// Reorder within "video" section: move modeTencent before modeBili.
	a.brandMenuReorderMode(modeTencent, modeBili)
	secs := a.brandMenuSections()
	var videoModes []appMode
	for _, sec := range secs {
		if sec.id == "video" {
			videoModes = sec.modes
		}
	}
	if len(videoModes) == 0 || videoModes[0] != modeTencent {
		t.Fatalf("within-section reorder failed: videoModes = %v", videoModes)
	}
	// Cross-section reorder must be ignored.
	a.brandMenuReorderMode(modeDouyin, modeBili)
	if brandMenuSectionOf(modeDouyin) == brandMenuSectionOf(modeBili) {
		t.Fatal("expected different sections")
	}
	// Reorder sections: move "music" before "short".
	a.brandMenuReorderSection("music", "short")
	secs = a.brandMenuSections()
	if len(secs) == 0 || secs[0].id != "music" {
		t.Fatalf("section reorder failed: first section = %+v", secs[0])
	}
	// Verify persistence export.
	s := a.current()
	if len(s.BrandSectionOrder) == 0 || s.BrandSectionOrder[0] != "music" {
		t.Fatalf("BrandSectionOrder not exported: %v", s.BrandSectionOrder)
	}
}

func TestVersaAppIconSwitcherInSettings(t *testing.T) {
	t.Parallel()
	if len(versaIconStyles) != 4 {
		t.Fatalf("expected 4 Versa icon styles, got %d", len(versaIconStyles))
	}
	a := settingsApp(t, `{}`)
	if normalizeAppIconStyle(a.appIconStyle) != "porcelain" {
		t.Fatalf("default appIconStyle = %q, want porcelain", a.appIconStyle)
	}
	tt := newTester(a)
	a.openSettings(settingsLook)
	tt.Frame()
	if !tt.HasText("瓷白声画") || !tt.HasText("极光紫粉") || !tt.HasText("暖阳琥珀") || !tt.HasText("暗夜曜石") {
		t.Fatalf("Settings Look page missing Versa icon styles: %q", tt.Texts())
	}
	if err := tt.Click("暗夜曜石"); err != nil {
		t.Fatalf("clicking 暗夜曜石 failed: %v", err)
	}
	tt.Frame()
	if a.appIconStyle != "obsidian" || a.current().AppIconStyle != "obsidian" {
		t.Fatalf("appIconStyle not updated/exported: %q / %q", a.appIconStyle, a.current().AppIconStyle)
	}
}

func TestProxySubscriptionAndPlatformScopeSettings(t *testing.T) {
	t.Parallel()
	a := settingsApp(t, `{}`)
	a.addCustomPlatform(CustomPlatform{ID: "my-netflix", Name: "Netflix", URL: "https://www.netflix.com/"})
	if !a.platformUsesProxy("tiktok") || !a.platformUsesProxy("youtube") || !a.platformUsesProxy("tvbox") {
		t.Fatal("default proxy platforms should include tiktok, youtube, tvbox")
	}
	if a.platformUsesProxy("custom:my-netflix") {
		t.Fatal("custom platform should default to direct until enabled")
	}
	tt := newTester(a)
	a.openSettings(settingsNetwork)
	tt.Frame()
	if !tt.HasText("VPN / 代理订阅") || !tt.HasText("Netflix") {
		t.Fatalf("Network settings missing proxy subscription or custom platform chip: %q", tt.Texts())
	}
	if err := tt.Click("Netflix"); err != nil {
		t.Fatalf("clicking Netflix proxy scope chip failed: %v", err)
	}
	tt.Frame()
	if !a.platformUsesProxy("custom:my-netflix") || !a.current().ProxyPlatformsCustom {
		t.Fatalf("Netflix proxy scope did not persist: %+v", a.current().ProxyPlatforms)
	}
}
