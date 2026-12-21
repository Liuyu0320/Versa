package app

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"runtime/debug"
	"strings"
	"time"

	"github.com/egoist/mygo/ui"
)

const idleWebViewTimeout = 10 * time.Minute

type maintenanceState struct {
	lastCheck  time.Time
	lastActive map[string]time.Time
}

func (a *app) touchWebViewActivity(key string) {
	if a.maint.lastActive == nil {
		a.maint.lastActive = make(map[string]time.Time)
	}
	a.maint.lastActive[key] = time.Now()
}

// tickIdleWebViews records active WebView usage and, at most once every 30s,
// automatically closes background WebViews that have been idle for >10 minutes
// to keep long-running RAM usage low while preserving all login cookies.
func (a *app) tickIdleWebViews() {
	now := time.Now()
	if a.customWeb.open {
		a.touchWebViewActivity("custom")
	}
	if a.mode == modeTencent {
		a.touchWebViewActivity("tx")
	}
	if a.mode == modeIQiyi {
		a.touchWebViewActivity("iq")
	}
	if !a.maint.lastCheck.IsZero() && now.Sub(a.maint.lastCheck) < 30*time.Second {
		return
	}
	a.maint.lastCheck = now
	a.reclaimIdleWebViews(false)
}

// reclaimIdleWebViews closes idle background WebViews. When force is true, all
// currently hidden/inactive WebViews are released immediately.
func (a *app) reclaimIdleWebViews(force bool) int {
	now := time.Now()
	reclaimed := 0
	isIdle := func(key string) bool {
		if force {
			return true
		}
		if a.maint.lastActive == nil {
			return false
		}
		t, ok := a.maint.lastActive[key]
		return ok && now.Sub(t) >= idleWebViewTimeout
	}

	if !a.customWeb.open && a.customWeb.v != nil && isIdle("custom") {
		a.customWeb.v.Destroy()
		a.customWeb.v = nil
		a.customWeb.active = CustomPlatform{}
		reclaimed++
	}
	if a.mode != modeTencent && a.tx != nil && a.tx.player == nil && a.tx.playerWV != nil && isIdle("tx") {
		a.tx.playerWV.Destroy()
		a.tx.playerWV = nil
		reclaimed++
	}
	if a.mode != modeIQiyi && a.iq != nil && a.iq.player == nil && a.iq.playerWV != nil && isIdle("iq") {
		a.iq.playerWV.Destroy()
		a.iq.playerWV = nil
		reclaimed++
	}
	if reclaimed > 0 {
		runtime.GC()
		debug.FreeOSMemory()
	}
	return reclaimed
}

func (a *app) clearTempCaches() (int64, int) {
	var freedBytes int64
	reclaimedWV := a.reclaimIdleWebViews(true)

	// Remove temporary files inside the app private data directory without
	// touching login cookies, libraries, settings, or proxy-core binary.
	dataDir := filepath.Dir(appPrivateDataPath("", "settings.json"))
	if dataDir != "" {
		cacheDirs := []string{
			filepath.Join(dataDir, "cache"),
			filepath.Join(dataDir, "tmp"),
		}
		for _, cd := range cacheDirs {
			_ = filepath.Walk(cd, func(p string, info os.FileInfo, err error) error {
				if err != nil || info == nil || info.IsDir() {
					return nil
				}
				sz := info.Size()
				if os.Remove(p) == nil {
					freedBytes += sz
				}
				return nil
			})
		}
		// Clean stray .tmp files in dataDir.
		if entries, err := os.ReadDir(dataDir); err == nil {
			for _, e := range entries {
				if !e.IsDir() && strings.HasSuffix(strings.ToLower(e.Name()), ".tmp") {
					p := filepath.Join(dataDir, e.Name())
					if info, err := e.Info(); err == nil {
						if os.Remove(p) == nil {
							freedBytes += info.Size()
						}
					}
				}
			}
		}
	}
	runtime.GC()
	debug.FreeOSMemory()
	return freedBytes, reclaimedWV
}

func (a *app) openLogsFolder() {
	logPath := LogFile()
	dir := ""
	if logPath != "" {
		dir = filepath.Dir(logPath)
	}
	if dir == "" {
		dir = filepath.Join(filepath.Dir(appPrivateDataPath("", "settings.json")), "logs")
	}
	_ = os.MkdirAll(dir, 0o755)
	switch runtime.GOOS {
	case "windows":
		_ = exec.Command("explorer.exe", dir).Start()
	case "darwin":
		_ = exec.Command("open", dir).Start()
	default:
		_ = exec.Command("xdg-open", dir).Start()
	}
	a.toast = "已打开日志目录"
	a.redraw()
}

func (a *app) maintenanceRows(c *ui.Context, row func(title, desc string, control func())) {
	row("释放后台内存", "自动休眠闲置超过 10 分钟的后台 WebView，也可手动立即释放（保留所有登录态）", func() {
		if ui.Button(c.Key("maint-reclaim-wv"), tl("立即释放")).Clicked() {
			n := a.reclaimIdleWebViews(true)
			if n > 0 {
				a.toast = fmt.Sprintf("已休眠 %d 个闲置后台页面并释放内存", n)
			} else {
				a.toast = "已触发内存回收（当前无闲置后台页面）"
			}
			a.redraw()
		}
	})
	row("清理临时缓存", "清理图片与临时缓存文件，不影响账号登录、收藏与观看记录", func() {
		if ui.Button(c.Key("maint-clear-cache"), tl("清理缓存")).Clicked() {
			freed, wv := a.clearTempCaches()
			mb := float64(freed) / (1024 * 1024)
			a.toast = fmt.Sprintf("清理完成（释放 %.1f MB 缓存，休眠 %d 个后台页面）", mb, wv)
			a.redraw()
		}
	})
	row("诊断日志目录", "打开崩溃与运行日志文件夹，便于排查播放或网络问题", func() {
		if ui.Button(c.Key("maint-open-logs"), tl("打开目录")).Clicked() {
			a.openLogsFolder()
		}
	})
}
