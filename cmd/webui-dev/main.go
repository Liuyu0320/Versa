// Command webui-dev runs a zero-dependency local live-reload dev server on Windows
// (or macOS/Linux) for Versa's Hybrid iOS Web UI (mobile/web-ui/):
//   - Serves mobile/web-ui/ over LAN (default :5173) with no-cache headers
//   - Broadcasts SSE /__livereload whenever any file under mobile/web-ui/ changes
//   - Embeds internal/core and proxies /api/v1/* so Windows Chrome/Edge can preview
//     the mobile UI with live data, while iPhone real devices use their embedded Go core.
package main

import (
	"flag"
	"fmt"
	"io"
	"io/fs"
	"log"
	"net"
	"net/http"
	"net/http/httputil"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"douyin/internal/core"
)

type reloadBroker struct {
	mu   sync.Mutex
	subs map[chan struct{}]struct{}
}

func (b *reloadBroker) subscribe() (chan struct{}, func()) {
	ch := make(chan struct{}, 2)
	b.mu.Lock()
	if b.subs == nil {
		b.subs = make(map[chan struct{}]struct{})
	}
	b.subs[ch] = struct{}{}
	b.mu.Unlock()
	return ch, func() {
		b.mu.Lock()
		delete(b.subs, ch)
		b.mu.Unlock()
	}
}

func (b *reloadBroker) notify() {
	b.mu.Lock()
	defer b.mu.Unlock()
	for ch := range b.subs {
		select {
		case ch <- struct{}{}:
		default:
		}
	}
}

func dirFingerprint(root string) string {
	var b strings.Builder
	_ = filepath.WalkDir(root, func(path string, d fs.DirEntry, err error) error {
		if err != nil || d.IsDir() {
			return nil
		}
		if info, err := d.Info(); err == nil {
			fmt.Fprintf(&b, "%s:%d:%d;", path, info.Size(), info.ModTime().UnixNano())
		}
		return nil
	})
	return b.String()
}

func detectLANIP() string {
	conn, err := net.Dial("udp4", "223.5.5.5:53")
	if err == nil {
		defer conn.Close()
		if addr, ok := conn.LocalAddr().(*net.UDPAddr); ok && addr.IP != nil {
			return addr.IP.String()
		}
	}
	return "127.0.0.1"
}

func main() {
	port := flag.Int("port", 5173, "HTTP listen port for LAN hot-reload")
	webDir := flag.String("dir", filepath.Join("mobile", "web-ui"), "Web UI source directory")
	flag.Parse()

	absWeb, err := filepath.Abs(*webDir)
	if err != nil {
		log.Fatalf("resolve web dir: %v", err)
	}
	if _, err := os.Stat(filepath.Join(absWeb, "index.html")); err != nil {
		log.Fatalf("missing index.html in %s: %v", absWeb, err)
	}

	tmpBase, err := os.MkdirTemp("", "versa-webui-dev-*")
	if err != nil {
		log.Fatalf("create temp dir: %v", err)
	}
	defer os.RemoveAll(tmpBase)

	c, err := core.Start(filepath.Join(tmpBase, "data"), filepath.Join(tmpBase, "cache"), core.Config{
		DeviceID:   "versa-webui-dev",
		DeviceName: "Versa WebUI Dev",
		AppVersion: "1.0.2-ios",
	})
	if err != nil {
		log.Fatalf("start local core: %v", err)
	}
	defer c.Stop()

	info := c.Info()
	apiTarget, _ := url.Parse(info.APIBaseURL)
	proxy := httputil.NewSingleHostReverseProxy(apiTarget)
	origDirector := proxy.Director
	proxy.Director = func(r *http.Request) {
		origDirector(r)
		if r.Header.Get("Authorization") == "" && !strings.Contains(r.URL.RawQuery, "token=") {
			r.Header.Set("Authorization", "Bearer "+info.Token)
		}
	}

	broker := &reloadBroker{}
	go func() {
		last := dirFingerprint(absWeb)
		ticker := time.NewTicker(300 * time.Millisecond)
		defer ticker.Stop()
		for range ticker.C {
			cur := dirFingerprint(absWeb)
			if cur != last {
				last = cur
				log.Printf("[HotReload] 检测到 %s 变更，通知真机/浏览器刷新", *webDir)
				broker.notify()
			}
		}
	}()

	fsHandler := http.FileServer(http.Dir(absWeb))
	mux := http.NewServeMux()
	mux.HandleFunc("/__livereload", func(w http.ResponseWriter, r *http.Request) {
		flusher, ok := w.(http.Flusher)
		if !ok {
			http.Error(w, "streaming unsupported", http.StatusInternalServerError)
			return
		}
		w.Header().Set("Content-Type", "text/event-stream")
		w.Header().Set("Cache-Control", "no-cache")
		w.Header().Set("Connection", "keep-alive")
		w.Header().Set("Access-Control-Allow-Origin", "*")
		_, _ = io.WriteString(w, ": connected\n\n")
		flusher.Flush()

		ch, unsub := broker.subscribe()
		defer unsub()
		for {
			select {
			case <-r.Context().Done():
				return
			case <-ch:
				_, _ = io.WriteString(w, "data: reload\n\n")
				flusher.Flush()
			}
		}
	})
	mux.Handle("/api/", proxy)
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Cache-Control", "no-store, no-cache, must-revalidate")
		fsHandler.ServeHTTP(w, r)
	})

	addr := fmt.Sprintf("0.0.0.0:%d", *port)
	lanIP := detectLANIP()
	fmt.Printf("\n============================================================\n")
	fmt.Printf("  Versa iOS Hybrid Web UI 秒级热重载服务已启动\n")
	fmt.Printf("  本机浏览器预览:  http://127.0.0.1:%d\n", *port)
	fmt.Printf("  iPhone 局域网地址: http://%s:%d\n", lanIP, *port)
	fmt.Printf("  监听目录:        %s\n", absWeb)
	fmt.Printf("  用法: 在 iPhone Versa「设置 -> 热更新」填入上方局域网地址，\n")
	fmt.Printf("        编辑 mobile/web-ui/ 下任意文件保存即自动秒级刷新！\n")
	fmt.Printf("============================================================\n\n")

	log.Fatal(http.ListenAndServe(addr, mux))
}
