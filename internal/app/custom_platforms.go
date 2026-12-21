package app

import (
	"context"
	"encoding/json"
	"fmt"
	"os"
	"slices"
	"strings"
	"sync"
	"time"

	"github.com/egoist/mygo"
	"github.com/egoist/mygo/ui"
)

// CustomPlatform represents a user-added extensible platform entry in the
// top-left brand menu, persisted in settings.json.
type CustomPlatform struct {
	ID       string `json:"id"`
	Name     string `json:"name"`
	Subtitle string `json:"subtitle,omitempty"`
	URL      string `json:"url"`
}

var customPlatformPresets = []CustomPlatform{
	{ID: "preset-tencent", Name: "腾讯视频", Subtitle: "VIP 影视 · 独播剧集 · 动漫", URL: "https://v.qq.com/"},
	{ID: "preset-iqiyi", Name: "爱奇艺", Subtitle: "迷雾剧场 · 热门综艺 · 电影", URL: "https://www.iqiyi.com/"},
	{ID: "preset-youku", Name: "优酷视频", Subtitle: "独播剧集 · 港剧 · 纪录片", URL: "https://www.youku.com/"},
	{ID: "preset-mgtv", Name: "芒果TV", Subtitle: "热门综艺 · 剧集 · 动漫", URL: "https://www.mgtv.com/"},
}

var (
	customIconPlus  = strokeIcon(`<path d="M12 5v14"/><path d="M5 12h14"/>`)
	customIconGlobe = strokeIcon(`<circle cx="12" cy="12" r="9"/><path d="M3 12h18"/><path d="M12 3a14 14 0 0 1 0 18"/><path d="M12 3a14 14 0 0 0 0 18"/>`)
	customIconTrash = strokeIcon(`<path d="M3 6h18"/><path d="M8 6V4h8v2"/><path d="M6 6l1 14h10l1-14"/>`)
)

// customWebState manages the native embedded WebView overlay for user-added
// custom platforms and the "+ 添加/管理平台" modal dialog.
type customWebState struct {
	v             *mygo.WebView
	session       *mygo.Session
	cookiesLoaded bool
	open          bool
	active        CustomPlatform
	pageFS        bool
	fsCancel      context.CancelFunc
	hoverAt       time.Time
	iconMu        sync.Mutex
	icons         map[string]*ui.Bitmap
	iconFetching  map[string]bool
	dialogOpen    bool
	draftName     string
	draftSub      string
	draftURL      string
	nameBox       ui.Handle
	subBox        ui.Handle
	urlBox        ui.Handle
	errMsg        string
}

func (a *app) customInputFocused(c *ui.Context) bool {
	if !a.customWeb.dialogOpen {
		return false
	}
	return c.Focused(a.customWeb.nameBox) || c.Focused(a.customWeb.subBox) || c.Focused(a.customWeb.urlBox)
}

const customPlatformSameTabJS = `(function(){
  if (window.__mdCustomBridgeInstalled) return;
  window.__mdCustomBridgeInstalled = true;
  // 1. Keep all clicks and window.open inside the app WebView.
  var origOpen = window.open;
  window.open = function(url) {
    if (url && typeof url === 'string' && !/^javascript:/i.test(url)) {
      try { window.location.href = new URL(url, window.location.href).href; } catch (_) { window.location.href = url; }
      return window;
    }
    return origOpen ? origOpen.apply(this, arguments) : null;
  };
  document.addEventListener('click', function(e) {
    var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
    if (!a) return;
    var t = (a.getAttribute('target') || '').toLowerCase();
    if (t === '_blank' || t === '_new') a.removeAttribute('target');
  }, true);

  // 2. Cosmetic ad-blocking stylesheet for video & general sites.
  var adCSS = [
    '.ad-banner, .ad-wrapper, .ad-box, .ad-container, .ads-container, .advert, .advertisement,',
    '[id*="google_ads"], [class*="google-ad"], ins.adsbygoogle, iframe[src*="doubleclick"], iframe[src*="googlesyndication"],',
    '.txp_ad, .txp_ad_control, .txp_ad_skip, .txp_pause_ad, .mod_ad, .site_ad, .mod_vip_popup, .download_client_tip,',
    '.iqp-ad, .iqp-player-ad, .cupid-pause-max-box, .qy-ad-wrap, .qy-download-tip, .qy-float-ad,',
    '.mgtv-ad, .mgtv-player-ad, .mango-ad, .mg-pause-ad, .m-download-guide, .m-app-guide,',
    '.youku-ad, .h5-ext-layer-ad, .yk-ad, .advertise-wrap, .pause-ad-container, .corner-ad, .float-ad',
    '{ display: none !important; opacity: 0 !important; pointer-events: none !important; }'
  ].join('\n');
  function injectAdCSS() {
    try {
      var root = document.head || document.documentElement;
      if (!root || document.getElementById('__md_adblock_css')) return;
      var st = document.createElement('style');
      st.id = '__md_adblock_css';
      st.textContent = adCSS;
      root.appendChild(st);
    } catch (_) {}
  }
  injectAdCSS();
  document.addEventListener('DOMContentLoaded', injectAdCSS, { once: true });
  window.addEventListener('load', injectAdCSS, { once: true });

  // 3. Gentle pre-roll video ad skipper (clicks skip buttons & fast-forwards active ad overlays).
  setInterval(function() {
    try {
      var skipBtns = document.querySelectorAll('.txp_ad_skip, .iqp-ad-skip, .mgtv-ad-skip, [class*="ad-skip"], [class*="skip-ad"]');
      for (var i = 0; i < skipBtns.length; i++) {
        if (skipBtns[i] && skipBtns[i].offsetParent !== null) skipBtns[i].click();
      }
      var adActive = document.querySelector('.txp_ad_visible, .iqp-ad-showing, .mgtv-ad-playing, .ad-showing');
      if (adActive) {
        var vids = adActive.querySelectorAll('video');
        for (var j = 0; j < vids.length; j++) {
          var v = vids[j];
          v.muted = true;
          if (isFinite(v.duration) && v.duration > 0 && v.duration <= 180) {
            v.currentTime = v.duration;
          } else {
            v.playbackRate = 16;
          }
        }
      }
    } catch (_) {}
  }, 500);

  // 4. Built-in uBlock-style Element Blocker (Right-click menu + Visual Element Picker + Per-site persistence).
  var RULES_KEY = '__md_adblock_rules_v1';
  function loadUserRules() {
    try {
      var arr = JSON.parse(localStorage.getItem(RULES_KEY) || '[]');
      return Array.isArray(arr) ? arr.filter(function(s){ return typeof s === 'string' && s.trim(); }) : [];
    } catch (_) { return []; }
  }
  function saveUserRules(arr) {
    try { localStorage.setItem(RULES_KEY, JSON.stringify(arr)); } catch (_) {}
    applyUserRules(arr);
  }
  function applyUserRules(arr) {
    try {
      var root = document.head || document.documentElement;
      if (!root) return;
      var rules = arr || loadUserRules();
      var st = document.getElementById('__md_user_adblock_css');
      if (!st) {
        st = document.createElement('style');
        st.id = '__md_user_adblock_css';
        root.appendChild(st);
      }
      st.textContent = rules.length
        ? rules.join(',\n') + ' { display: none !important; opacity: 0 !important; pointer-events: none !important; }'
        : '';
    } catch (_) {}
  }
  applyUserRules();
  document.addEventListener('DOMContentLoaded', function(){ applyUserRules(); }, { once: true });
  window.addEventListener('load', function(){ applyUserRules(); }, { once: true });

  function cssEsc(s) {
    if (window.CSS && CSS.escape) return CSS.escape(s);
    return String(s).replace(/([^\w-])/g, '\\$1');
  }
  function buildSelector(el) {
    if (!el || el === document.body || el === document.documentElement) return '';
    if (el.id && !/^\d+$/.test(el.id) && el.id.length < 48) {
      return '#' + cssEsc(el.id);
    }
    var parts = [];
    var cur = el;
    for (var depth = 0; depth < 4 && cur && cur.nodeType === 1 && cur !== document.body && cur !== document.documentElement; depth++) {
      var tag = cur.tagName.toLowerCase();
      if (cur.id && !/^\d+$/.test(cur.id) && cur.id.length < 48) {
        parts.unshift('#' + cssEsc(cur.id));
        break;
      }
      var cls = Array.prototype.slice.call(cur.classList || []).filter(function(c){
        return c && c.length < 36 && !/^(active|hover|focus|selected|open|show|visible|__md_)/.test(c);
      }).slice(0, 2);
      var seg = tag + (cls.length ? '.' + cls.map(cssEsc).join('.') : '');
      if (cur.parentElement) {
        var sibs = Array.prototype.filter.call(cur.parentElement.children, function(n){ return n.tagName === cur.tagName; });
        if (sibs.length > 1) seg += ':nth-of-type(' + (sibs.indexOf(cur) + 1) + ')';
      }
      parts.unshift(seg);
      cur = cur.parentElement;
    }
    return parts.join(' > ');
  }
  function showToast(msg) {
    var old = document.getElementById('__md_ad_toast');
    if (old) old.remove();
    var t = document.createElement('div');
    t.id = '__md_ad_toast';
    t.textContent = msg;
    t.style.cssText = 'position:fixed;bottom:24px;left:50%;transform:translateX(-50%);z-index:2147483647;padding:8px 16px;border-radius:10px;background:rgba(15,18,26,0.92);color:#f3f6fc;font:600 13px/1.4 "Segoe UI Variable","Microsoft YaHei UI",sans-serif;border:1px solid rgba(255,255,255,0.14);box-shadow:0 10px 28px rgba(0,0,0,0.45);backdrop-filter:blur(12px);pointer-events:none;';
    (document.body || document.documentElement).appendChild(t);
    setTimeout(function(){ if (t.parentNode) t.remove(); }, 2200);
  }
  function blockElement(el) {
    var sel = buildSelector(el);
    if (!sel) { showToast('无法屏蔽根节点'); return; }
    var rules = loadUserRules();
    if (rules.indexOf(sel) < 0) {
      rules.push(sel);
      saveUserRules(rules);
    }
    showToast('已屏蔽元素（共 ' + rules.length + ' 条规则，已自动记忆）');
  }

  // Visual element picker (uBlock-style)
  var pickerActive = false, pickerTarget = null, pickerBox = null, pickerTip = null;
  function stopPicker() {
    pickerActive = false;
    pickerTarget = null;
    if (pickerBox) { pickerBox.remove(); pickerBox = null; }
    if (pickerTip) { pickerTip.remove(); pickerTip = null; }
    document.removeEventListener('mousemove', onPickerMove, true);
    document.removeEventListener('click', onPickerClick, true);
    document.removeEventListener('wheel', onPickerWheel, true);
    document.removeEventListener('keydown', onPickerKey, true);
  }
  function updatePickerRect(el) {
    if (!el || !pickerBox || !pickerTip) return;
    pickerTarget = el;
    var r = el.getBoundingClientRect();
    pickerBox.style.left = r.left + 'px';
    pickerBox.style.top = r.top + 'px';
    pickerBox.style.width = Math.max(2, r.width) + 'px';
    pickerBox.style.height = Math.max(2, r.height) + 'px';
    var sel = buildSelector(el) || el.tagName.toLowerCase();
    pickerTip.textContent = '点击屏蔽: ' + sel + '  |  滚轮扩大范围  |  Esc 退出';
  }
  function onPickerMove(e) {
    if (!pickerActive) return;
    var el = document.elementFromPoint(e.clientX, e.clientY);
    if (!el || el.id === '__md_picker_box' || el.id === '__md_picker_tip' || el.closest('#__md_ctx_menu')) return;
    updatePickerRect(el);
  }
  function onPickerClick(e) {
    if (!pickerActive) return;
    e.preventDefault();
    e.stopPropagation();
    var target = pickerTarget;
    stopPicker();
    if (target) blockElement(target);
  }
  function onPickerWheel(e) {
    if (!pickerActive || !pickerTarget) return;
    e.preventDefault();
    e.stopPropagation();
    if (e.deltaY < 0 && pickerTarget.parentElement && pickerTarget.parentElement !== document.body && pickerTarget.parentElement !== document.documentElement) {
      updatePickerRect(pickerTarget.parentElement);
    } else if (e.deltaY > 0 && pickerTarget.firstElementChild) {
      updatePickerRect(pickerTarget.firstElementChild);
    }
  }
  function onPickerKey(e) {
    if (e.key === 'Escape') { e.preventDefault(); stopPicker(); showToast('已退出选区屏蔽'); }
  }
  function startPicker() {
    closeCtxMenu();
    if (pickerActive) { stopPicker(); return; }
    pickerActive = true;
    pickerBox = document.createElement('div');
    pickerBox.id = '__md_picker_box';
    pickerBox.style.cssText = 'position:fixed;z-index:2147483646;pointer-events:none;border:2px dashed #ff4d6d;background:rgba(255,77,109,0.16);border-radius:4px;transition:all 60ms ease;';
    pickerTip = document.createElement('div');
    pickerTip.id = '__md_picker_tip';
    pickerTip.textContent = '移动鼠标选择要屏蔽的广告元素  |  滚轮扩大范围  |  Esc 退出';
    pickerTip.style.cssText = 'position:fixed;top:12px;left:50%;transform:translateX(-50%);z-index:2147483647;padding:7px 14px;border-radius:10px;background:rgba(15,18,26,0.92);color:#ffd6df;font:600 12.5px/1.3 "Segoe UI Variable","Microsoft YaHei UI",sans-serif;border:1px solid rgba(255,77,109,0.5);box-shadow:0 8px 24px rgba(0,0,0,0.45);pointer-events:none;';
    (document.body || document.documentElement).appendChild(pickerBox);
    (document.body || document.documentElement).appendChild(pickerTip);
    document.addEventListener('mousemove', onPickerMove, true);
    document.addEventListener('click', onPickerClick, true);
    document.addEventListener('wheel', onPickerWheel, { capture: true, passive: false });
    document.addEventListener('keydown', onPickerKey, true);
  }
  window.__mdStartAdPicker = startPicker;

  // Custom right-click menu
  var ctxTarget = null;
  function closeCtxMenu() {
    var m = document.getElementById('__md_ctx_menu');
    if (m) m.remove();
  }
  window.addEventListener('click', function(e){
    if (!e.target || !e.target.closest || !e.target.closest('#__md_ctx_menu')) closeCtxMenu();
  }, true);
  window.addEventListener('keydown', function(e){ if (e.key === 'Escape') closeCtxMenu(); }, true);
  window.addEventListener('contextmenu', function(e) {
    if (pickerActive) { e.preventDefault(); e.stopImmediatePropagation(); stopPicker(); return; }
    // Allow native menu inside text inputs for copy/paste.
    var tag = e.target && e.target.tagName ? e.target.tagName.toLowerCase() : '';
    if (tag === 'input' || tag === 'textarea' || (e.target && e.target.isContentEditable)) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    closeCtxMenu();
    ctxTarget = e.target;
    var rules = loadUserRules();
    var menu = document.createElement('div');
    menu.id = '__md_ctx_menu';
    menu.style.cssText = 'position:fixed;z-index:2147483647;min-width:196px;padding:6px;border-radius:12px;background:rgba(18,21,30,0.94);border:1px solid rgba(255,255,255,0.14);box-shadow:0 16px 40px rgba(0,0,0,0.55);backdrop-filter:blur(18px);font:500 13px/1.3 "Segoe UI Variable","Microsoft YaHei UI",sans-serif;color:#eef2fa;';
    function addItem(label, accent, onClick) {
      var btn = document.createElement('div');
      btn.textContent = label;
      btn.style.cssText = 'padding:8px 12px;border-radius:8px;cursor:pointer;white-space:nowrap;' + (accent ? 'color:#ff7a90;font-weight:600;' : 'color:#e6ecf7;');
      btn.onmouseenter = function(){ btn.style.background = 'rgba(255,255,255,0.10)'; };
      btn.onmouseleave = function(){ btn.style.background = 'transparent'; };
      btn.onclick = function(ev){ ev.stopPropagation(); closeCtxMenu(); onClick(); };
      menu.appendChild(btn);
    }
    function addSep() {
      var sep = document.createElement('div');
      sep.style.cssText = 'height:1px;margin:4px 6px;background:rgba(255,255,255,0.10);';
      menu.appendChild(sep);
    }
    addItem('屏蔽此元素', true, function(){ blockElement(ctxTarget); });
    addItem('框选屏蔽广告元素', false, function(){ startPicker(); });
    if (rules.length > 0) {
      addSep();
      addItem('撤销上次屏蔽', false, function(){
        var cur = loadUserRules();
        cur.pop();
        saveUserRules(cur);
        showToast('已撤销上次屏蔽（剩余 ' + cur.length + ' 条）');
      });
      addItem('恢复本页全部已屏蔽 (' + rules.length + ')', false, function(){
        saveUserRules([]);
        showToast('已恢复本页全部被屏蔽元素');
      });
    }
    addSep();
    addItem('返回上一页', false, function(){ window.history.back(); });
    addItem('刷新页面', false, function(){ window.location.reload(); });
    (document.body || document.documentElement).appendChild(menu);
    var mw = menu.offsetWidth || 200, mh = menu.offsetHeight || 180;
    var x = Math.min(e.clientX, window.innerWidth - mw - 10);
    var y = Math.min(e.clientY, window.innerHeight - mh - 10);
    menu.style.left = Math.max(8, x) + 'px';
    menu.style.top = Math.max(8, y) + 'px';
  }, true);
})();`

var customAdBlockRules = sync.OnceValues(func() (*mygo.ContentRules, error) {
	return mygo.CompileContentRules("mydouyin-custom-adblock", `[
		{"trigger":{"url-filter":"^https?://[^/]*doubleclick\\.net/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://[^/]*googlesyndication\\.com/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://[^/]*googleadservices\\.com/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://[^/]*adservice\\.google\\.com/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://(cpro|pos)\\.baidu\\.com/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://(ad|da|v2\\.da)\\.mgtv\\.com/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://(l|livew\\.l|btrace)\\.qq\\.com/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://(cupid|t7z\\.cupid)\\.iqiyi\\.com/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://(atm|valf\\.atm)\\.youku\\.com/"},"action":{"type":"block"}},
		{"trigger":{"url-filter":"^https?://[^/]*(tanx\\.com|alimama\\.com|pangolin-sdk-toutiao\\.com)/"},"action":{"type":"block"}}
	]`)
})

var (
	customIconHome   = strokeIcon(`<path d="m3 10.5 9-7.5 9 7.5"/><path d="M5.5 9.5V20h13V9.5"/>`)
	customIconExt    = strokeIcon(`<path d="M14 5h5v5"/><path d="M10 14 19 5"/><path d="M19 13v5a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h5"/>`)
	customIconShield = strokeIcon(`<path d="M12 3l7 3v5c0 4.5-3 8.2-7 10-4-1.8-7-5.5-7-10V6l7-3z"/><path d="m9 12 2 2 4-4"/>`)
)

func (a *app) ensureCustomSession() *mygo.Session {
	if a.customWeb.session == nil {
		a.customWeb.session = mygo.NewSession("custom-platforms")
	}
	return a.customWeb.session
}

func (a *app) restoreCustomPlatformCookies() {
	if a.customWeb.cookiesLoaded {
		return
	}
	a.customWeb.cookiesLoaded = true
	raw, err := os.ReadFile(customPlatformCookiesPath())
	if err != nil || len(raw) == 0 {
		return
	}
	var list []mygo.Cookie
	if json.Unmarshal(raw, &list) != nil || len(list) == 0 {
		return
	}
	sess := a.ensureCustomSession()
	now := time.Now()
	go func() {
		for _, ck := range list {
			if !ck.Expires.IsZero() && !ck.Expires.After(now) {
				continue
			}
			_ = sess.Cookies.Set(ck)
		}
	}()
}

func (a *app) saveCustomPlatformCookies() {
	if a.customWeb.session == nil {
		return
	}
	sess := a.customWeb.session
	go func() {
		list, err := sess.Cookies.List(mygo.CookieFilter{})
		if err != nil || len(list) == 0 {
			return
		}
		if raw, err := json.MarshalIndent(list, "", "  "); err == nil {
			_ = os.WriteFile(customPlatformCookiesPath(), raw, 0o600)
		}
	}()
}

func (a *app) openCustomPlatform(p CustomPlatform) {
	u := normalizeCustomURL(p.URL)
	if u == "" {
		a.toast = "平台网址无效"
		return
	}
	// Stop any active fullscreen watcher BEFORE touching WebView navigation to
	// avoid WebView2 STA re-entrancy deadlocks during platform switching.
	if a.customWeb.fsCancel != nil {
		a.customWeb.fsCancel()
		a.customWeb.fsCancel = nil
	}
	// Pause whatever built-in platform task/playback is currently running.
	if !a.customWeb.open {
		a.suspendMode(a.mode)
	}
	if a.customWeb.pageFS {
		a.customWeb.pageFS = false
		if a.fullScreen() {
			a.setFullScreen(false)
		}
	}
	p.URL = u
	a.customWeb.active = p
	a.customWeb.open = true
	a.customWeb.dialogOpen = false
	a.brandMenuOpen = false
	_ = a.customPlatformIcon(p)

	if a.win == nil {
		return
	}
	sess := a.ensureCustomSession()
	a.restoreCustomPlatformCookies()
	if a.customWeb.v == nil {
		pageOpts := mygo.PageOptions{
			Session:         sess,
			UserAgentSuffix: safariUA,
			PreloadScript:   customPlatformSameTabJS,
		}
		if rules, err := customAdBlockRules(); err == nil && rules != nil {
			pageOpts.ContentRules = []*mygo.ContentRules{rules}
		}
		v, err := a.win.NewWebView(mygo.WebViewOptions{
			URL:             u,
			Page:            pageOpts,
			BackgroundColor: onOff(pal.dark, "#0f1014", "#ffffff"),
		})
		if err != nil {
			a.customWeb.open = false
			a.toast = "打开内置页面失败：" + err.Error()
			return
		}
		v.Page().SetWindowOpenHandler(func(req mygo.WindowOpenRequest) *mygo.WindowOptions {
			target := strings.TrimSpace(req.URL)
			if strings.HasPrefix(target, "http://") || strings.HasPrefix(target, "https://") {
				a.post(func() {
					if a.customWeb.v == v && a.customWeb.open {
						_ = v.Page().LoadURL(target)
					}
				})
			}
			return nil
		})
		a.customWeb.v = v
	} else {
		v := a.customWeb.v
		targetURL := u
		// Dispatch LoadURL asynchronously outside the Clicked() render pass so
		// WebView2 never deadlocks on UI-thread re-entrancy when switching platforms.
		a.post(func() {
			if a.customWeb.v == v && a.customWeb.open {
				_ = v.Page().LoadURL(targetURL)
			}
		})
	}
	a.startCustomPlatformFSWatch()
	a.syncWindowButtons()
	a.redraw()
}

func (a *app) startCustomPlatformFSWatch() {
	if a.customWeb.fsCancel != nil {
		a.customWeb.fsCancel()
		a.customWeb.fsCancel = nil
	}
	ctx, cancel := context.WithCancel(context.Background())
	a.customWeb.fsCancel = cancel
	go func() {
		// Give newly navigated pages 1.2s to settle before polling fullscreen state.
		select {
		case <-ctx.Done():
			return
		case <-time.After(1200 * time.Millisecond):
		}
		tk := time.NewTicker(600 * time.Millisecond)
		defer tk.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case <-tk.C:
				v := a.customWeb.v
				if v == nil || !a.customWeb.open {
					return
				}
				res, err := v.Page().Eval(`Boolean(document.fullscreenElement || document.webkitFullscreenElement)`)
				if err != nil {
					continue
				}
				isFS, ok := res.(bool)
				if !ok {
					isFS = strings.EqualFold(strings.TrimSpace(fmt.Sprint(res)), "true")
				}
				if isFS != a.customWeb.pageFS {
					fsVal := isFS
					a.post(func() {
						if !a.customWeb.open {
							return
						}
						a.customWeb.pageFS = fsVal
						if fsVal != a.fullScreen() {
							a.setFullScreen(fsVal)
						}
						a.syncWindowButtons()
						a.redraw()
					})
				}
			}
		}
	}()
}

func (a *app) closeCustomPlatform() {
	a.saveCustomPlatformCookies()
	if a.customWeb.fsCancel != nil {
		a.customWeb.fsCancel()
		a.customWeb.fsCancel = nil
	}
	wasFS := a.customWeb.pageFS
	a.customWeb.pageFS = false
	a.customWeb.open = false
	if wasFS && a.fullScreen() {
		a.setFullScreen(false)
	}
	if a.customWeb.v != nil {
		// Pause background page media by navigating to blank when closed.
		_ = a.customWeb.v.Page().LoadURL("about:blank")
	}
	a.syncWindowButtons()
	a.redraw()
}

func normalizeCustomURL(raw string) string {
	s := strings.TrimSpace(raw)
	if s == "" {
		return ""
	}
	if !strings.HasPrefix(s, "http://") && !strings.HasPrefix(s, "https://") {
		s = "https://" + s
	}
	return s
}

func (a *app) hasCustomPlatform(id string) bool {
	for _, p := range a.customPlatforms {
		if p.ID == id {
			return true
		}
	}
	return false
}

func (a *app) addCustomPlatform(p CustomPlatform) {
	p.Name = strings.TrimSpace(p.Name)
	p.Subtitle = strings.TrimSpace(p.Subtitle)
	p.URL = normalizeCustomURL(p.URL)
	if p.Name == "" || p.URL == "" {
		a.customWeb.errMsg = "请填写平台名称和有效网址"
		return
	}
	if p.ID == "" {
		p.ID = fmt.Sprintf("custom-%d", time.Now().UnixNano())
	}
	if p.Subtitle == "" {
		p.Subtitle = p.URL
	}
	if !a.hasCustomPlatform(p.ID) {
		a.customPlatforms = append(a.customPlatforms, p)
	}
	a.customWeb.errMsg = ""
	a.customWeb.draftName = ""
	a.customWeb.draftSub = ""
	a.customWeb.draftURL = ""
	a.saveSettings()
	a.toast = "已将「" + p.Name + "」加入左上角平台菜单"
}

func (a *app) removeCustomPlatform(id string) {
	a.customPlatforms = slices.DeleteFunc(a.customPlatforms, func(p CustomPlatform) bool {
		return p.ID == id
	})
	if a.customWeb.open && a.customWeb.active.ID == id {
		a.closeCustomPlatform()
	}
	a.saveSettings()
}

const customBarHeight float32 = 46

// customWebOverlay renders the embedded platform WebView above the active mode
// in a Bilibili-inspired airy top chrome with real site icons, sibling quick-switch,
// ad-block protection, and true edge-to-edge fullscreen.
func (a *app) customWebOverlay(c *ui.Context) {
	if !a.customWeb.open {
		return
	}
	p := a.customWeb.active
	inFS := a.fullScreen() || a.customWeb.pageFS
	rightPad := windowTitleBarRight(c) + 12
	ui.Column(c.Key("custom-web-overlay")).Absolute().Top(0).Left(0).Right(0).Bottom(0).
		Background(onOff(inFS, ui.Hex("#000000"), pal.bg)).ZIndex(58).Children(func() {
		if !inFS {
			// Native Windows — ❐ × buttons are centered at y=28 (topBarHeight/2);
			// using 46px height with 10px top padding aligns our icons to y=28
			// with zero clipping and zero duplicate window buttons.
			ui.Row(c.Key("custom-web-bar")).Height(customBarHeight).Padding(10, rightPad, 0, brandBarLeft()).Gap(6).
				AlignItems(ui.Center).Background(pal.bg).DragWindow().Children(func() {
				// Left: active custom platform pill
				b := ui.ButtonBase(c.Key("brand-switcher")).Row().Height(28).Padding(0, 9, 0, 5).Gap(6).Radius(9).
					AlignItems(ui.Center).FocusRing(false).Label(tl("切换模式"))
				switch {
				case a.brandMenuOpen:
					b.Background(pal.press).Border(1, pal.hairline)
				case b.Hovered():
					b.Background(pal.hover)
				}
				b.Children(func() {
					ui.Image(c, a.customPlatformIcon(p)).Size(19, 19)
					rawText(c, p.Name).FontSize(14).FontWeight(700).TextColor(pal.text).SingleLine()
					ui.Icon(c, iconChevronDown).Size(12, 12).TextColor(onOff(a.brandMenuOpen || b.Hovered(), pal.text, pal.muted))
				})
				if b.Clicked() {
					a.brandMenuOpen = !a.brandMenuOpen
				}
				a.globalSearchInlineButton(c)

				// Bilibili-style glass pill navigation cluster
				ui.Row(c.Key("custom-nav-pill")).Height(28).Padding(2, 4).Gap(2).Radius(14).
					AlignItems(ui.Center).Background(pal.pillBg).Border(1, pal.pillBorder).Children(func() {
					navBtn := func(key string, ic *ui.SVG, tip string, fn func()) {
						nb := ui.ButtonBase(c.Key(key)).Size(24, 22).Radius(11).Center().FocusRing(false).Label(tl(tip)).Tooltip(tl(tip))
						if nb.Hovered() {
							nb.Background(pal.pillHoverBg)
						}
						nb.Children(func() {
							ui.Icon(c, ic).Size(13, 13).TextColor(onOff(nb.Hovered(), pal.text, pal.muted))
						})
						if nb.Clicked() && a.customWeb.v != nil {
							fn()
						}
					}
					navBtn("custom-web-back", iconBack, "返回上一页", func() {
						v := a.customWeb.v
						a.post(func() {
							if v != nil {
								_, _ = v.Page().Eval("window.history.back()")
							}
						})
					})
					navBtn("custom-web-home", customIconHome, "回到平台首页", func() {
						v, target := a.customWeb.v, p.URL
						a.post(func() {
							if v != nil {
								_ = v.Page().LoadURL(target)
							}
						})
					})
					navBtn("custom-web-reload", iconRefresh, "刷新页面", func() {
						v := a.customWeb.v
						a.post(func() {
							if v != nil {
								_, _ = v.Page().Eval("window.location.reload()")
							}
						})
					})
				})

				ui.Box(c).Grow(1)

				// Clickable ad-block shield pill -> launches uBlock-style visual element picker
				adBtn := ui.ButtonBase(c.Key("custom-adblock-pill")).Row().Height(24).Padding(0, 8).Gap(4).Radius(12).
					AlignItems(ui.Center).FocusRing(false).Cursor(ui.CursorPointer).
					Label(tl("选区屏蔽广告")).Tooltip(tl("点击进入框选屏蔽模式（也可直接在页面右键“屏蔽此元素”）")).
					Background(pal.pillBg).Border(1, pal.pillBorder)
				if adBtn.Hovered() {
					adBtn.Background(pal.pillHoverBg)
				}
				adBtn.Children(func() {
					ui.Icon(c, customIconShield).Size(12, 12).TextColor(pal.accent)
					ui.Text(c, tl("广告拦截 · 选区")).FontSize(11).FontWeight(500).TextColor(onOff(adBtn.Hovered(), pal.text, pal.muted)).SingleLine()
				})
				if adBtn.Clicked() && a.customWeb.v != nil {
					v := a.customWeb.v
					a.post(func() {
						if v != nil {
							_, _ = v.Page().Eval("if(!window.__mdStartAdPicker){" + customPlatformSameTabJS + "} window.__mdStartAdPicker && window.__mdStartAdPicker()")
						}
					})
				}

				if iconButton(c.Key("custom-web-full"), iconExpand, 14, pal.muted, "全屏").Clicked() {
					a.toggleFullScreen()
				}
				if iconButton(c.Key("custom-web-ext"), customIconExt, 14, pal.muted, "在外部浏览器打开").Clicked() {
					_ = mygo.Shell.OpenExternal(p.URL)
				}
				themeIcon := onOff(pal.dark, iconSun, iconMoon)
				themeLabel := onOff(pal.dark, "切换浅色主题", "切换深色主题")
				if iconButton(c.Key("custom-web-theme"), themeIcon, 14, pal.muted, themeLabel).Clicked() {
					a.toggleOrbitTheme()
				}
				if a.pinButton(c).Clicked() {
					a.toggleAlwaysOnTop()
				}
				if iconButton(c.Key("custom-web-settings"), iconSettings, 14, pal.muted, "设置").Clicked() {
					a.settingsOpen = !a.settingsOpen
				}
			})
			ui.Box(c).Height(1).Background(pal.hairline)
		}
		parkWV := a.brandMenuOpen || a.settingsOpen || a.globalSearch.open || a.customWeb.dialogOpen
		if a.customWeb.v != nil {
			if parkWV {
				ui.WebView(c.Key("custom-web-view"), a.customWeb.v).Size(1, 1)
				ui.Box(c).Grow(1).Background(pal.bg)
			} else {
				ui.WebView(c.Key("custom-web-view"), a.customWeb.v).Grow(1)
			}
		} else {
			ui.Box(c).Grow(1).Center().Children(func() {
				ui.Text(c, tl("正在加载平台页面…")).FontSize(13.5).TextColor(pal.muted)
			})
		}
	})
}

// customPlatformDialog renders the native MyDouyin-style modal to toggle
// preset platforms or add any custom URL platform to the brand menu.
func (a *app) customPlatformDialog(c *ui.Context) {
	if !a.customWeb.dialogOpen {
		return
	}
	scrim := ui.ButtonBase(c.Key("custom-plat-backdrop")).Absolute().Top(0).Left(0).Right(0).Bottom(0).
		Background(ui.RGBA(0, 0, 0, 0.48)).ZIndex(85).FocusRing(false).Label(tl("关闭扩展平台弹窗"))
	if scrim.Clicked() {
		a.customWeb.dialogOpen = false
	}
	ui.Box(c.Key("custom-plat-wrap")).Absolute().Top(0).Left(0).Right(0).Bottom(0).
		ZIndex(86).Center().PassThrough().Children(func() {
		card := ui.Column(c.Key("custom-plat-card")).Width(520).MaxHeight(620).Padding(20).Gap(14).Radius(16).
			Background(pal.popover).Border(1, pal.popoverBd).Shadow(0, 18, 42, -8, pal.cardShadow)
		card.Children(func() {
			ui.Row(c).AlignItems(ui.Center).Children(func() {
				ui.Column(c).Gap(2).Grow(1).Children(func() {
					ui.Text(c, tl("添加 / 管理扩展平台")).FontSize(16).FontWeight(700).TextColor(pal.strong)
					ui.Text(c, tl("保留可扩展入口：一键添加常用视频平台，或接入任意网址到左上角菜单")).FontSize(12).TextColor(pal.muted)
				})
				if iconButton(c.Key("custom-plat-x"), iconClose, 16, pal.muted, "关闭").Clicked() {
					a.customWeb.dialogOpen = false
				}
			})

			// Quick presets row
			ui.Column(c).Gap(8).Children(func() {
				ui.Text(c, tl("常用平台快速接入")).FontSize(12).FontWeight(600).TextColor(pal.muted)
				ui.Row(c).Gap(8).Wrap().Children(func() {
					for _, pr := range customPlatformPresets {
						preset := pr
						added := a.hasCustomPlatform(preset.ID)
						btn := ui.ButtonBase(c.Key("preset:" + preset.ID)).Row().Height(32).PaddingX(12).Gap(6).Radius(8).
							AlignItems(ui.Center).FocusRing(false).Cursor(ui.CursorPointer).Label(tl(preset.Name)).
							Border(1, onOff(added, pal.accent, pal.hairline))
						btn.Background(onOff(added, pal.accent.Alpha(0.14), onOff(btn.Hovered(), pal.press, pal.hover)))
						btn.Children(func() {
							ui.Text(c, tl(preset.Name)).FontSize(12.5).FontWeight(600).
								TextColor(onOff(added, pal.accent, pal.text)).SingleLine()
							ui.Text(c, tl(onOff(added, "已添加", "+ 添加"))).FontSize(11).
								TextColor(onOff(added, pal.accent, pal.muted)).SingleLine()
						})
						if btn.Clicked() {
							if added {
								a.removeCustomPlatform(preset.ID)
							} else {
								a.addCustomPlatform(preset)
							}
						}
					}
				})
			})

			// Already added custom platforms
			if len(a.customPlatforms) > 0 {
				ui.Column(c).Gap(6).Children(func() {
					ui.Text(c, tl("已添加的扩展平台")).FontSize(12).FontWeight(600).TextColor(pal.muted)
					ui.Scroll(c.Key("custom-plat-list")).MaxHeight(160).Gap(6).Children(func() {
						for _, item := range a.customPlatforms {
							pl := item
							ui.Row(c.Key("cplat-row:"+pl.ID)).Padding(8, 10).Gap(10).Radius(10).AlignItems(ui.Center).
								Background(pal.hover).Border(1, pal.hairline).Children(func() {
								ui.Image(c, a.customPlatformIcon(pl)).Size(24, 24)
								ui.Column(c).Gap(2).Grow(1).Shrink(1).MinWidth(0).Children(func() {
									rawText(c, pl.Name).FontSize(13).FontWeight(600).TextColor(pal.strong).SingleLine()
									rawText(c, pl.Subtitle).FontSize(11.5).TextColor(pal.muted).SingleLine()
								})
								if ui.Button(c.Key("cplat-open:"+pl.ID), tl("打开")).Clicked() {
									a.openCustomPlatform(pl)
								}
								if iconButton(c.Key("cplat-del:"+pl.ID), customIconTrash, 14, pal.muted, "移除").Clicked() {
									a.removeCustomPlatform(pl.ID)
								}
							})
						}
					})
				})
			}

			ui.Box(c).Height(1).Background(pal.hairline)

			// Custom URL platform form
			ui.Column(c).Gap(8).Children(func() {
				ui.Text(c, tl("接入自定义新平台")).FontSize(12).FontWeight(600).TextColor(pal.muted)
				ui.TextInput(c.Key("cplat-name"), &a.customWeb.draftName).Bind(&a.customWeb.nameBox).Height(34).
					Placeholder(tl("平台名称（如：央视影音 / Netflix / 豆瓣FM）"))
				ui.TextInput(c.Key("cplat-sub"), &a.customWeb.draftSub).Bind(&a.customWeb.subBox).Height(34).
					Placeholder(tl("一句话简介（可选）"))
				ui.TextInput(c.Key("cplat-url"), &a.customWeb.draftURL).Bind(&a.customWeb.urlBox).Height(34).
					Placeholder(tl("平台网址（https://...）"))
				if a.customWeb.errMsg != "" {
					rawText(c, a.customWeb.errMsg).FontSize(12).TextColor(pal.accent)
				}
				ui.Row(c).Justify(ui.End).Gap(8).Children(func() {
					if ui.Button(c.Key("cplat-cancel"), tl("完成")).Clicked() {
						a.customWeb.dialogOpen = false
					}
					addBtn := ui.ButtonBase(c.Key("cplat-add")).Height(34).PaddingX(16).Radius(8).Center().
						Background(pal.accent).FocusRing(false)
					addBtn.Children(func() {
						ui.Text(c, tl("添加到切换菜单")).FontSize(13).FontWeight(600).TextColor(white).SingleLine()
					})
					if addBtn.Clicked() {
						a.addCustomPlatform(CustomPlatform{
							Name:     a.customWeb.draftName,
							Subtitle: a.customWeb.draftSub,
							URL:      a.customWeb.draftURL,
						})
					}
				})
			})
		})
	})
}
