package media

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"net"
	"net/http"
	"net/netip"
	"strings"
	"sync"
	"time"
)

const maxCastAssetBytes = 32 << 20 // 32 MiB cap for local cast assets (TTS WAV / rendered reader page)

var (
	castBenchmarkPrefix = netip.MustParsePrefix("198.18.0.0/15")
	castCGNATPrefix     = netip.MustParsePrefix("100.64.0.0/10")
)

// ExposeCastProxy exposes any core stream (VOD, Live, split DASH, YouTube SABR,
// CENC-encrypted MP4, HTTP-FLV, endless MPEG-TS, audio) on the LAN proxy so
// DLNA Smart TVs can play it reliably regardless of platform headers, cookies,
// CENC keys, overseas proxy, or codec/container quirks:
//
//   - Live streams (vod=false) keep passthrough=false so HTTP-FLV and endless
//     MPEG-TS automatically transmux into universal HLS (.m3u8).
//   - Split VOD DASH and non-live YouTube SABR try ForceMuxedFMP4 first so TVs
//     receive a single muxed audio+video HLS stream (with automatic fallback if
//     a codec cannot be muxed).
//   - localIPHint (optional, e.g. Android Wi-Fi IPv4) overrides VPN TUN routes
//     that would otherwise give the TV an unreachable 198.18.x.x address.
func ExposeCastProxy(ctx context.Context, source string, opts StreamOptions, vod bool, targetHost, localIPHint string) (string, func(), error) {
	ip, err := resolveLANIP(targetHost, localIPHint)
	if err != nil {
		return "", nil, err
	}
	if vod {
		opts.passthrough = true
		if muxed, ok := muxedForExternal(opts); ok {
			u, release, err := lanProxy.registerAt(ctx, ip, source, muxed, true)
			if !errors.Is(err, errNotMuxable) {
				return u, release, err
			}
		}
		return lanProxy.registerAt(ctx, ip, source, opts, true)
	}
	opts.passthrough = false
	return lanProxy.registerAt(ctx, ip, source, opts, false)
}

// ExposeLANBytes serves immutable media bytes (e.g. synthesized novel TTS WAV
// audio or rendered reader page JPEG) over the LAN proxy with full HTTP HEAD,
// Range, and DLNA streaming header support.
func ExposeLANBytes(data []byte, contentType, ext, targetHost, localIPHint string) (string, func(), error) {
	if len(data) == 0 {
		return "", nil, errors.New("media: empty cast asset")
	}
	if len(data) > maxCastAssetBytes {
		return "", nil, fmt.Errorf("media: cast asset exceeds %d bytes", maxCastAssetBytes)
	}
	ip, err := resolveLANIP(targetHost, localIPHint)
	if err != nil {
		return "", nil, err
	}
	if err := lanProxy.ensureStarted(); err != nil {
		return "", nil, err
	}
	_, port, _ := net.SplitHostPort(lanProxy.addr)
	addr := net.JoinHostPort(ip, port)
	token, err := newRouteToken()
	if err != nil {
		return "", nil, err
	}
	if ext == "" || !strings.HasPrefix(ext, ".") {
		ext = ".bin"
	}
	if strings.TrimSpace(contentType) == "" {
		contentType = "application/octet-stream"
	}
	copied := append([]byte(nil), data...)
	routeCtx, routeCancel := context.WithCancel(context.Background())
	route := &proxyRoute{
		addr:       addr,
		staticBody: copied,
		staticType: contentType,
		isLive:     false,
		ctx:        routeCtx,
		cancel:     routeCancel,
	}
	lanProxy.mu.Lock()
	lanProxy.routes[token] = route
	lanProxy.mu.Unlock()

	var once sync.Once
	release := func() {
		once.Do(func() {
			lanProxy.mu.Lock()
			delete(lanProxy.routes, token)
			lanProxy.mu.Unlock()
			routeCancel()
		})
	}
	u := fmt.Sprintf("http://%s/s/%s/asset%s", addr, token, ext)
	route.setPlayerURL(u)
	return u, release, nil
}

// LANProxyRouteCount returns the number of active routes on lanProxy.
func LANProxyRouteCount() int {
	lanProxy.mu.RLock()
	defer lanProxy.mu.RUnlock()
	return len(lanProxy.routes)
}

func applyDLNAHeaders(h http.Header, route *proxyRoute) {
	h.Set("Access-Control-Allow-Origin", "*")
	if strings.HasPrefix(strings.ToLower(route.staticType), "image/") {
		h.Set("transferMode.dlna.org", "Interactive")
		h.Set("contentFeatures.dlna.org", "DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=00D00000000000000000000000000000")
		return
	}
	h.Set("transferMode.dlna.org", "Streaming")
	if route.isLive {
		h.Set("contentFeatures.dlna.org", "DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000")
	} else {
		h.Set("contentFeatures.dlna.org", "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000")
	}
}

func serveStaticRoute(w http.ResponseWriter, r *http.Request, leaf string, route *proxyRoute) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	w.Header().Set("Content-Type", route.staticType)
	w.Header().Set("Cache-Control", "no-store")
	http.ServeContent(w, r, leaf, time.Time{}, bytes.NewReader(route.staticBody))
}

func parseValidPrivateIPv4(raw string) (netip.Addr, bool) {
	addr, err := netip.ParseAddr(strings.TrimSpace(raw))
	if err != nil {
		return netip.Addr{}, false
	}
	addr = addr.Unmap()
	if !addr.Is4() || !addr.IsPrivate() || castBenchmarkPrefix.Contains(addr) || castCGNATPrefix.Contains(addr) {
		return netip.Addr{}, false
	}
	return addr, true
}

func isUsableLANAddr(addr netip.Addr, targetIsLoopback bool) bool {
	if !addr.Is4() {
		return false
	}
	if targetIsLoopback {
		return addr.IsLoopback()
	}
	if addr.IsLoopback() || addr.IsLinkLocalUnicast() || castBenchmarkPrefix.Contains(addr) || castCGNATPrefix.Contains(addr) {
		return false
	}
	return addr.IsPrivate()
}

func sameSlash24(a, b netip.Addr) bool {
	if !a.Is4() || !b.Is4() {
		return false
	}
	ab, bb := a.As4(), b.As4()
	return ab[0] == bb[0] && ab[1] == bb[1] && ab[2] == bb[2]
}

// resolveLANIP chooses the IPv4 address advertised to targetHost. It defeats
// VPN/TUN hijacking on phones by preferring a non-virtual LAN address in the
// same subnet as targetHost or falling back to localIPHint (from Android's
// active Wi-Fi LinkProperties).
func resolveLANIP(targetHost, localIPHint string) (string, error) {
	host := strings.TrimSpace(targetHost)
	if h, _, err := net.SplitHostPort(host); err == nil {
		host = h
	}
	host = strings.Trim(host, "[]")
	targetAddr, hasTargetAddr := netip.Addr{}, false
	if a, err := netip.ParseAddr(host); err == nil {
		targetAddr = a.Unmap()
		hasTargetAddr = true
		if !targetAddr.Is4() {
			return "", fmt.Errorf("media: no IPv4 address on the route to %s", host)
		}
		if targetAddr.IsLoopback() {
			return "127.0.0.1", nil
		}
	}

	hintAddr, hasHint := parseValidPrivateIPv4(localIPHint)

	routeIPStr, routeErr := lanIPFor(host)
	var routeAddr netip.Addr
	hasRoute := false
	if routeErr == nil {
		if a, err := netip.ParseAddr(routeIPStr); err == nil {
			routeAddr = a.Unmap()
			hasRoute = isUsableLANAddr(routeAddr, false)
		}
	}

	// Best case: route IP is a real LAN address and in the same /24 as the TV.
	if hasRoute && (!hasTargetAddr || sameSlash24(routeAddr, targetAddr)) {
		return routeAddr.String(), nil
	}
	// If Android explicitly gave us the active Wi-Fi IPv4 and it shares /24 with the TV
	// (or the kernel route fell into a VPN TUN), prefer the Wi-Fi hint.
	if hasHint && (!hasRoute || (hasTargetAddr && sameSlash24(hintAddr, targetAddr))) {
		return hintAddr.String(), nil
	}
	if hasRoute {
		return routeAddr.String(), nil
	}
	if hasHint {
		return hintAddr.String(), nil
	}
	if routeErr != nil {
		return "", routeErr
	}
	return routeIPStr, nil
}
