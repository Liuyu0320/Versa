// Package core is MyDouyin's headless core for the Android TV app: the seven
// modes' pure-Go clients behind an authenticated HTTP/WebSocket API on
// 127.0.0.1, the loopback media proxy, the phone's web remote on the LAN,
// and the paired desktop companion. Wire types and routes are verified by
// internal/core/contract_test.go and tv/android ContractJsonTest.kt.
package core

import (
	"context"
	"crypto/subtle"
	"errors"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"os"
	"path/filepath"
	"runtime"
	"runtime/debug"
	"strconv"
	"strings"
	"sync"
	"time"

	"douyin/internal/hub"
	"douyin/internal/media"
	"douyin/internal/netproxy"
)

// Config is startCore's configJson.
type Config struct {
	DeviceID        string `json:"deviceId"`
	DeviceName      string `json:"deviceName"`
	AppVersion      string `json:"appVersion"`
	SystemProxy     string `json:"systemProxy"`
	EnableRemoteWeb bool   `json:"enableRemoteWeb"`
	APIPort         int    `json:"apiPort"`
	RemotePort      int    `json:"remotePort"`
}

// Info is what startCore returns.
type Info struct {
	APIBaseURL   string `json:"apiBaseUrl"`
	MediaBaseURL string `json:"mediaBaseUrl"`
	RemoteWebURL string `json:"remoteWebUrl"`
	Token        string `json:"token"`
	Error        string `json:"error"`
}

// Core is one running core.
type Core struct {
	cfg   Config
	env   *env
	modes map[Mode]*lazyMode
	info  Info

	// profileMu keeps users of an adapter's profile files out of a companion
	// import, from the old adapters' final flush through the last file write.
	profileMu sync.RWMutex

	api    *http.Server
	apiLn  net.Listener
	remote *http.Server
	// remotePort is the phone remote's port on every interface.
	remotePort string
	// remoteKey is the phone remote's secret, in the URL its QR code holds.
	remoteKey string
	comp      *companionState
	hidden    *hiddenStore
	update    tvUpdater
	cast      *castManager

	resumeMu     sync.Mutex
	mu           sync.Mutex
	stopped      bool
	sessions     []*PlayScope // newest last; the oldest beyond keepSessions are released
	sessionSpecs map[string]castSessionRecord
	sessionOrder []string
}

// keepSessions is how many play sessions keep their streams: the one
// playing, previous ones (quick back), and up to 2 preloaded ahead.
const keepSessions = 6

// Start starts a core over dataDir and cacheDir. It points the process's
// config, cache and temp directories there, as the packages find their
// files through os.UserConfigDir (Douyin's and TikTok's cookies).
func Start(dataDir, cacheDir string, cfg Config) (*Core, error) {
	if dataDir == "" || cacheDir == "" {
		return nil, errors.New("core: dataDir and cacheDir are required")
	}
	for _, d := range []string{dataDir, cacheDir} {
		if err := os.MkdirAll(d, 0o700); err != nil {
			return nil, err
		}
	}
	// An update APK has served its purpose once the core starts again (#304).
	_ = os.RemoveAll(filepath.Join(cacheDir, "update"))
	for k, v := range map[string]string{"HOME": dataDir, "XDG_CONFIG_HOME": dataDir, "XDG_CACHE_HOME": cacheDir} {
		os.Setenv(k, v)
	}
	if runtime.GOOS == "windows" {
		os.Setenv("APPDATA", dataDir)
		os.Setenv("LOCALAPPDATA", cacheDir)
	}
	if runtime.GOOS == "android" || runtime.GOOS == "ios" { // sandboxed mobile platforms cannot write /data/local/tmp or default system tmp
		os.Setenv("TMPDIR", cacheDir)
	}
	if err := netproxy.SetRuntimeSystemProxy(cfg.SystemProxy); err != nil {
		return nil, err
	}
	profile, err := os.UserConfigDir()
	if err != nil {
		profile = dataDir
	}
	log, err := hub.OpenLog(filepath.Join(dataDir, "hub.json"))
	if err != nil {
		return nil, err
	}
	c := &Core{
		cfg:          cfg,
		modes:        map[Mode]*lazyMode{},
		remoteKey:    randHex(6),
		hidden:       openHidden(filepath.Join(dataDir, "hub-hidden.json")),
		sessionSpecs: map[string]castSessionRecord{},
	}
	c.env = &env{
		dataDir:    dataDir,
		cacheDir:   cacheDir,
		profileDir: filepath.Join(profile, "Douyin"),
		token:      randHex(32),
		appVersion: cfg.AppVersion,
		settings:   openSettings(filepath.Join(dataDir, "tv-settings.json")),
		hub:        log,
		events:     &events{},
		bridge:     &bridge{},
	}
	for _, m := range modes {
		c.modes[m] = &lazyMode{mode: m}
	}
	registerEnvCore(c.env, c)
	if err := c.listen(); err != nil {
		c.Stop()
		return nil, err
	}
	c.cast = newCastManager(c)
	c.comp = newCompanionState(c)
	return c, nil
}

func (c *Core) listen() error {
	ln, err := net.Listen("tcp", net.JoinHostPort("127.0.0.1", strconv.Itoa(c.cfg.APIPort)))
	if err != nil {
		return err
	}
	apiBase := "http://" + ln.Addr().String()
	apiSrv := &http.Server{Handler: c.routes(), ReadHeaderTimeout: 10 * time.Second}
	c.mu.Lock()
	c.apiLn = ln
	c.api = apiSrv
	c.env.apiBase = apiBase
	c.mu.Unlock()
	go apiSrv.Serve(ln)

	mediaAddr, err := media.LoopbackAddr()
	if err != nil {
		return err
	}
	c.mu.Lock()
	c.info = Info{APIBaseURL: apiBase, MediaBaseURL: "http://" + mediaAddr, Token: c.env.token}
	c.mu.Unlock()

	if c.cfg.EnableRemoteWeb {
		rl, err := net.Listen("tcp", net.JoinHostPort("", strconv.Itoa(c.cfg.RemotePort)))
		if err != nil && c.cfg.RemotePort > 0 {
			// Fall back to an ephemeral port if the preferred port is already occupied.
			rl, err = net.Listen("tcp", ":0")
		}
		if err != nil {
			return err
		}
		_, c.remotePort, _ = net.SplitHostPort(rl.Addr().String())
		c.remote = &http.Server{Handler: c.remoteRoutes(), ReadHeaderTimeout: 10 * time.Second}
		go c.remote.Serve(rl)
		c.mu.Lock()
		c.info.RemoteWebURL = c.remoteWebURL()
		c.mu.Unlock()
	}
	return nil
}

// remoteWebURL is the phone remote's address for the QR code, found again
// on each call: a TV that started before its Wi-Fi came up, or moved to
// another network, still shows one the phone can reach.
func (c *Core) remoteWebURL() string {
	if c.remote == nil {
		return ""
	}
	return "http://" + net.JoinHostPort(lanIP(), c.remotePort) + "/remote?k=" + c.remoteKey
}

type lanIface struct {
	name  string
	flags net.Flags
	addrs []net.Addr
}

// lanIP finds the IPv4 address to advertise in the phone remote's QR code.
func lanIP() string {
	var routeIP net.IP
	if conn, err := net.Dial("udp4", "223.5.5.5:53"); err == nil {
		routeIP = conn.LocalAddr().(*net.UDPAddr).IP // dialing UDP sends nothing
		conn.Close()
	}
	all, _ := net.Interfaces()
	var ifaces []lanIface
	listed := false
	for _, iface := range all {
		addrs, _ := iface.Addrs()
		ifaces = append(ifaces, lanIface{iface.Name, iface.Flags, addrs})
		listed = listed || len(addrs) > 0
	}
	if !listed { // Android 11+ denies the netlink socket behind net.Interfaces (#306)
		if alt, err := ifconfIfaces(); err == nil {
			ifaces = alt
		}
	}
	return pickLANIP(routeIP, ifaces)
}

func (iface lanIface) up() bool {
	return iface.flags&net.FlagUp != 0 && iface.flags&(net.FlagLoopback|net.FlagPointToPoint) == 0
}

func (iface lanIface) virtualName() bool {
	name := strings.ToLower(iface.name)
	if strings.TrimRight(name, "0123456789") == "lo" { // lo, lo0, etc.
		return true
	}
	for _, prefix := range []string{
		"tun", "utun", "tap", "wg", "wintun", "wireguard", "tailscale", "ppp", "zt",
		"docker", "veth", "bridge", "loopback", "clash", "mihomo", "surge", "sing-box", "singbox",
	} {
		if strings.HasPrefix(name, prefix) {
			return true
		}
	}
	return false
}

var (
	benchmarkPrefix = netip.MustParsePrefix("198.18.0.0/15")
	homeLANPrefix   = netip.MustParsePrefix("192.168.0.0/16")
	cgnatPrefix     = netip.MustParsePrefix("100.64.0.0/10")
)

func pickLANIP(routeIP net.IP, ifaces []lanIface) string {
	best, bestRank := "127.0.0.1", -1
	for _, iface := range ifaces {
		if !iface.up() {
			continue
		}
		virtual := iface.virtualName()
		for _, addr := range iface.addrs {
			n, ok := addr.(*net.IPNet)
			if !ok {
				continue
			}
			ip, ok := netip.AddrFromSlice(n.IP.To4())
			if !ok || !ip.IsGlobalUnicast() || benchmarkPrefix.Contains(ip) {
				continue
			}
			onRoute := ip.IsPrivate() && n.IP.Equal(routeIP)
			if virtual && !onRoute {
				continue
			}
			rank := 1
			switch {
			case virtual:
				rank = 0
			case onRoute:
				return ip.String()
			case homeLANPrefix.Contains(ip):
				rank = 4
			case ip.IsPrivate():
				rank = 3
			case cgnatPrefix.Contains(ip):
				rank = 2
			}
			if rank > bestRank {
				best, bestRank = ip.String(), rank
			}
		}
	}
	return best
}

// Info is the running core's addresses and token.
func (c *Core) Info() Info {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.info
}

func closeDefaultIdleConnections() {
	if tr, ok := http.DefaultTransport.(*http.Transport); ok && tr != nil {
		tr.CloseIdleConnections()
	}
}

func probeCoreAPIHealth(apiBase, token string, timeout time.Duration) bool {
	tr := &http.Transport{
		Proxy:             nil,
		DisableKeepAlives: true,
		DialContext: (&net.Dialer{
			Timeout: timeout,
		}).DialContext,
	}
	defer tr.CloseIdleConnections()
	req, err := http.NewRequest(http.MethodGet, strings.TrimRight(apiBase, "/")+"/api/v1/health", nil)
	if err != nil {
		return false
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	resp, err := (&http.Client{Transport: tr, Timeout: timeout}).Do(req)
	if err != nil {
		return false
	}
	_ = resp.Body.Close()
	return resp.StatusCode == http.StatusOK
}

// Suspend prepares the core for OS background suspension (iOS): closes pooled
// idle upstream connections and drops open preflight media streams while
// keeping registered routes intact for fresh Range requests on resume.
func (c *Core) Suspend() {
	media.SuspendLoopback()
	closeDefaultIdleConnections()
	closeIdleImageConnections()
}

// Resume recovers the core after OS background suspension or network changes:
// drops stale idle connections, probes /api/v1/health and the loopback media
// proxy, and rebinds any reclaimed listener (preferring the previous port).
func (c *Core) Resume() Info {
	c.resumeMu.Lock()
	defer c.resumeMu.Unlock()

	closeDefaultIdleConnections()
	closeIdleImageConnections()
	media.DropIdleConnections()

	c.mu.Lock()
	if c.stopped {
		info := c.info
		c.mu.Unlock()
		return info
	}
	apiBase := c.env.apiBase
	token := c.env.token
	c.mu.Unlock()

	if apiBase == "" || !probeCoreAPIHealth(apiBase, token, 250*time.Millisecond) {
		c.rebindAPI(apiBase)
	}

	if mediaAddr, err := media.EnsureLoopbackAlive(); err == nil && mediaAddr != "" {
		c.mu.Lock()
		c.info.MediaBaseURL = "http://" + mediaAddr
		c.mu.Unlock()
	}

	return c.Info()
}

func (c *Core) rebindAPI(prevAPIBase string) {
	c.mu.Lock()
	if c.stopped {
		c.mu.Unlock()
		return
	}
	oldSrv := c.api
	oldLn := c.apiLn
	c.api = nil
	c.apiLn = nil
	c.mu.Unlock()

	if oldSrv != nil {
		_ = oldSrv.Close()
	}
	if oldLn != nil {
		_ = oldLn.Close()
	}

	var preferAddr string
	if u, err := url.Parse(prevAPIBase); err == nil && u.Host != "" {
		if h, port, err := net.SplitHostPort(u.Host); err == nil && port != "" && port != "0" {
			if h == "" {
				h = "127.0.0.1"
			}
			preferAddr = net.JoinHostPort(h, port)
		}
	} else if c.cfg.APIPort > 0 {
		preferAddr = net.JoinHostPort("127.0.0.1", strconv.Itoa(c.cfg.APIPort))
	}

	var (
		ln  net.Listener
		err error
	)
	if preferAddr != "" {
		ln, err = net.Listen("tcp", preferAddr)
	}
	if ln == nil || err != nil {
		ln, err = net.Listen("tcp", "127.0.0.1:0")
		if err != nil {
			return
		}
	}

	srv := &http.Server{Handler: c.routes(), ReadHeaderTimeout: 10 * time.Second}
	newBase := "http://" + ln.Addr().String()
	c.mu.Lock()
	if c.stopped {
		c.mu.Unlock()
		_ = ln.Close()
		return
	}
	c.apiLn = ln
	c.api = srv
	c.env.apiBase = newBase
	c.info.APIBaseURL = newBase
	c.mu.Unlock()

	go srv.Serve(ln)
}

// Stop saves state and closes the listeners and every mode.
func (c *Core) Stop() {
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	c.mu.Lock()
	c.stopped = true
	apiSrv := c.api
	apiLn := c.apiLn
	remoteSrv := c.remote
	c.api = nil
	c.apiLn = nil
	c.remote = nil
	sessions := c.sessions
	c.sessions = nil
	c.mu.Unlock()

	if c.cast != nil {
		c.cast.Close()
	}
	if c.comp != nil {
		c.comp.close()
	}
	for _, s := range []*http.Server{apiSrv, remoteSrv} {
		if s != nil {
			_ = s.Shutdown(ctx)
		}
	}
	if apiLn != nil {
		_ = apiLn.Close()
	}
	for _, s := range sessions {
		s.release()
	}
	c.profileMu.Lock()
	c.resetModes()
	c.profileMu.Unlock()
	unregisterEnvCore(c.env)
	if c.env.hub != nil {
		_ = c.env.hub.Flush()
	}
}

// Trim answers Android's onTrimMemory: the modes drop their caches, and the
// heap goes back to the OS.
func (c *Core) Trim(level int) {
	c.profileMu.RLock()
	for _, l := range c.modes {
		if a := l.loaded(); a != nil {
			a.Trim()
		}
	}
	c.profileMu.RUnlock()
	debug.FreeOSMemory()
}

// mode builds m for callers that only read its profile state.
func (c *Core) mode(m Mode) (adapter, error) {
	c.profileMu.RLock()
	defer c.profileMu.RUnlock()
	return c.modeLocked(m)
}

// modeLocked builds m on first use. The caller holds profileMu for as
// long as the operation can write through the adapter.
func (c *Core) modeLocked(m Mode) (adapter, error) {
	l := c.modes[m]
	if l == nil {
		return nil, errNotFound("未知模式：" + string(m))
	}
	return l.get(c.env)
}

// resetModes closes all loaded adapters while the caller holds profileMu for writing.
func (c *Core) resetModes() {
	for _, l := range c.modes {
		l.reset()
	}
}

// signInMode is m's adapter for reporting its login: the built one, else
// one built now if m has a login saved, else nil. After a restart only the
// mode opened is built, and the others still show their logins.
func (c *Core) signInMode(m Mode) adapter {
	if a := c.modes[m].loaded(); a != nil {
		return a
	}
	if m == ModeLive {
		if !hasLiveCookieFiles(c.env.profileDir) {
			return nil
		}
		a, _ := c.modeLocked(m)
		return a
	}
	f, ok := sessionFiles[m]
	if !ok {
		return nil
	}
	if _, err := os.Stat(filepath.Join(filepath.Dir(c.env.profileDir), filepath.FromSlash(f))); err != nil {
		return nil
	}
	a, _ := c.modeLocked(m)
	return a
}

var envCores sync.Map // *env -> *Core

func registerEnvCore(e *env, c *Core) {
	if e != nil && c != nil {
		envCores.Store(e, c)
	}
}

func unregisterEnvCore(e *env) {
	if e != nil {
		envCores.Delete(e)
	}
}

// peerMode returns another mode's adapter on the same Core so ModeLive shares
// Bilibili's and Douyin's configured clients without duplicating sessions.
func (e *env) peerMode(m Mode) (adapter, error) {
	v, ok := envCores.Load(e)
	if !ok {
		return nil, errors.New("core not registered")
	}
	return v.(*Core).modeLocked(m)
}

// addSession keeps s and releases the sessions it pushes out.
func (c *Core) addSession(s *PlayScope) {
	c.mu.Lock()
	c.sessions = append(c.sessions, s)
	var drop []*PlayScope
	if n := len(c.sessions) - keepSessions; n > 0 {
		drop = append(drop, c.sessions[:n]...)
		c.sessions = append([]*PlayScope(nil), c.sessions[n:]...)
	}
	c.mu.Unlock()
	for _, s := range drop {
		s.release()
	}
}

// authorized checks the Bearer token, or the token query a WebSocket, an
// image loader or a subtitle fetch carries.
func (c *Core) authorized(r *http.Request) bool {
	got := r.URL.Query().Get("token")
	if h := r.Header.Get("Authorization"); len(h) > 7 && h[:7] == "Bearer " {
		got = h[7:]
	}
	return got != "" && subtle.ConstantTimeCompare([]byte(got), []byte(c.env.token)) == 1
}
