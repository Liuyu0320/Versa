package tvbox

import (
	"bufio"
	"bytes"
	"context"
	"encoding/xml"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"path"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"golang.org/x/net/ipv4"
)

const (
	avTransportService      = "urn:schemas-upnp-org:service:AVTransport:1"
	renderingControlService = "urn:schemas-upnp-org:service:RenderingControl:1"
	castListenWindow        = 3 * time.Second
	castDescribeLimit       = 1 << 20
	maxCastLocations        = 64
	maxCastDescribeConns    = 8
)

// ssdpAddr is where M-SEARCH goes; tests point it at a loopback responder.
var ssdpAddr = &net.UDPAddr{IP: net.IPv4(239, 255, 255, 250), Port: 1900}

var castSearchTargets = []string{
	"urn:schemas-upnp-org:device:MediaRenderer:1",
	avTransportService,
	"upnp:rootdevice",
}

// castClient talks to LAN renderers directly: an environment proxy cannot
// reach a TV on the local network.
var castClient = &http.Client{
	Timeout: 8 * time.Second,
	CheckRedirect: func(*http.Request, []*http.Request) error {
		return http.ErrUseLastResponse
	},
	Transport: &http.Transport{
		DialContext:     (&net.Dialer{Timeout: 3 * time.Second}).DialContext,
		IdleConnTimeout: 30 * time.Second,
	},
}

// UPnPError represents a structured UPnP SOAP fault returned by a renderer.
type UPnPError struct {
	Action string
	Code   string
	Desc   string
}

func (e *UPnPError) Error() string {
	return fmt.Sprintf("tvbox: cast %s: UPnP error %s %s", e.Action, e.Code, strings.TrimSpace(e.Desc))
}

// DiscoverCastDevices scans the LAN via SSDP for UPnP MediaRenderer devices
// with an AVTransport service. It listens until ctx's deadline or for
// castListenWindow, whichever is sooner, and returns an empty slice when no
// renderer answers.
func DiscoverCastDevices(ctx context.Context) ([]CastDevice, error) {
	return DiscoverCastDevicesWithLocalIP(ctx, "")
}

// DiscoverCastDevicesWithLocalIP works like DiscoverCastDevices but also binds
// an optional local Wi-Fi IPv4 address (useful on Android with an active VPN
// TUN route) when sending M-SEARCH packets.
func DiscoverCastDevicesWithLocalIP(ctx context.Context, localIP string) ([]CastDevice, error) {
	conn, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4zero})
	if err != nil {
		return nil, fmt.Errorf("tvbox: SSDP listen: %w", err)
	}
	defer conn.Close()

	// Optionally open a second socket bound specifically to localIP so VPN
	// default routes cannot intercept M-SEARCH packets on Android.
	var extraConn *net.UDPConn
	if lip := parsePrivateIPv4(localIP); lip != nil && ssdpAddr != nil && !ssdpAddr.IP.IsLoopback() {
		if c2, err2 := net.ListenUDP("udp4", &net.UDPAddr{IP: lip}); err2 == nil {
			extraConn = c2
			defer extraConn.Close()
		}
	}

	if err := sendMSearch(conn, localIP); err != nil && extraConn == nil {
		return nil, err
	}
	if extraConn != nil {
		_ = sendMSearchDirect(extraConn)
	}

	end := time.Now().Add(castListenWindow)
	if d, ok := ctx.Deadline(); ok && d.Before(end) {
		end = d
	}

	// Send a second M-SEARCH burst after 300ms to overcome Wi-Fi multicast drops.
	retryCtx, cancelRetry := context.WithCancel(ctx)
	defer cancelRetry()
	go func() {
		wait := 300 * time.Millisecond
		if rem := time.Until(end); rem < 500*time.Millisecond {
			return
		}
		t := time.NewTimer(wait)
		defer t.Stop()
		select {
		case <-retryCtx.Done():
		case <-t.C:
			_ = sendMSearch(conn, localIP)
			if extraConn != nil {
				_ = sendMSearchDirect(extraConn)
			}
		}
	}()

	var (
		wg      sync.WaitGroup
		mu      sync.Mutex
		devices []CastDevice
		seen    = map[string]bool{}
		sem     = make(chan struct{}, maxCastDescribeConns)
	)

	readLoop := func(c *net.UDPConn) {
		defer wg.Done()
		_ = c.SetReadDeadline(end)
		stop := context.AfterFunc(ctx, func() { _ = c.SetReadDeadline(time.Now()) })
		defer stop()
		buf := make([]byte, 8<<10)
		for {
			n, raddr, err := c.ReadFromUDP(buf)
			if err != nil {
				return
			}
			loc := ssdpLocation(buf[:n], raddr)
			if loc == "" {
				continue
			}
			mu.Lock()
			if seen[loc] || len(seen) >= maxCastLocations {
				mu.Unlock()
				continue
			}
			seen[loc] = true
			mu.Unlock()

			wg.Add(1)
			go func(loc string) {
				defer wg.Done()
				select {
				case sem <- struct{}{}:
					defer func() { <-sem }()
				case <-ctx.Done():
					return
				}
				if dev, err := describeCastDevice(ctx, loc); err == nil {
					mu.Lock()
					devices = append(devices, dev)
					mu.Unlock()
				}
			}(loc)
		}
	}

	wg.Add(1)
	go readLoop(conn)
	if extraConn != nil {
		wg.Add(1)
		go readLoop(extraConn)
	}
	wg.Wait()
	return uniqueCastDevices(devices), nil
}

// ProbeCastDevice directly fetches and validates a UPnP MediaRenderer
// description XML at location (e.g. a previously remembered TV or manual URL).
// Only private/link-local LAN hosts (or loopback during tests) are permitted.
func ProbeCastDevice(ctx context.Context, location string) (CastDevice, error) {
	loc := strings.TrimSpace(location)
	u, err := url.Parse(loc)
	if err != nil || (u.Scheme != "http" && u.Scheme != "https") || u.Hostname() == "" {
		return CastDevice{}, fmt.Errorf("tvbox: invalid cast device URL %q", location)
	}
	if !castHostAllowed(u.Hostname(), nil) {
		return CastDevice{}, fmt.Errorf("tvbox: cast device host %q is not on the local network", u.Hostname())
	}
	return describeCastDevice(ctx, loc)
}

func parsePrivateIPv4(raw string) net.IP {
	addr, err := netip.ParseAddr(strings.TrimSpace(raw))
	if err != nil {
		return nil
	}
	addr = addr.Unmap()
	if !addr.Is4() || !addr.IsPrivate() {
		return nil
	}
	b := addr.As4()
	return net.IPv4(b[0], b[1], b[2], b[3])
}

func sendMSearchDirect(conn *net.UDPConn) error {
	var lastErr error
	sent := 0
	for _, st := range castSearchTargets {
		if _, err := conn.WriteToUDP([]byte(msearchPacket(st)), ssdpAddr); err != nil {
			lastErr = err
		} else {
			sent++
		}
	}
	if sent == 0 && lastErr != nil {
		return lastErr
	}
	return nil
}

func msearchPacket(st string) string {
	return "M-SEARCH * HTTP/1.1\r\n" +
		"HOST: 239.255.255.250:1900\r\n" +
		"MAN: \"ssdp:discover\"\r\n" +
		"MX: 2\r\n" +
		"ST: " + st + "\r\n" +
		"USER-AGENT: Versa/1.0 UPnP/1.1\r\n\r\n"
}

// sendMSearch sends one M-SEARCH per search target out of every multicast
// IPv4 interface, so a VPN or TUN default route does not swallow it.
func sendMSearch(conn *net.UDPConn, localIP string) error {
	var ifaces []*net.Interface
	if ssdpAddr.IP.IsMulticast() {
		all, _ := net.Interfaces()
		for i := range all {
			ifi := &all[i]
			if ifi.Flags&net.FlagUp != 0 && ifi.Flags&net.FlagMulticast != 0 && ifi.Flags&net.FlagLoopback == 0 && hasIPv4(ifi) {
				ifaces = append(ifaces, ifi)
			}
		}
		if len(ifaces) == 0 {
			ifaces = multicastIfacesFallback()
		}
		if lip := parsePrivateIPv4(localIP); lip != nil && len(ifaces) > 1 {
			// Put the interface holding localIP first if identifiable.
			for i, ifi := range ifaces {
				if ifaceHasIP(ifi, lip) && i > 0 {
					ifaces[0], ifaces[i] = ifaces[i], ifaces[0]
					break
				}
			}
		}
	}
	pc := ipv4.NewPacketConn(conn)
	_ = pc.SetMulticastTTL(2)
	var lastErr error
	sent := 0
	send := func() {
		for _, st := range castSearchTargets {
			if _, err := conn.WriteToUDP([]byte(msearchPacket(st)), ssdpAddr); err != nil {
				lastErr = err
			} else {
				sent++
			}
		}
	}
	send() // default route
	for _, ifi := range ifaces {
		if pc.SetMulticastInterface(ifi) == nil {
			send()
		}
	}
	if sent == 0 {
		return fmt.Errorf("tvbox: SSDP M-SEARCH: %w", lastErr)
	}
	return nil
}

func hasIPv4(ifi *net.Interface) bool {
	addrs, _ := ifi.Addrs()
	for _, a := range addrs {
		if ipn, ok := a.(*net.IPNet); ok && ipn.IP.To4() != nil {
			return true
		}
	}
	return false
}

func ifaceHasIP(ifi *net.Interface, target net.IP) bool {
	addrs, _ := ifi.Addrs()
	for _, a := range addrs {
		if ipn, ok := a.(*net.IPNet); ok && ipn.IP.Equal(target) {
			return true
		}
	}
	return false
}

func castHostAllowed(host string, sender *net.UDPAddr) bool {
	ip, err := netip.ParseAddr(strings.TrimSpace(host))
	if err != nil {
		return false
	}
	ip = ip.Unmap()
	if sender != nil && sender.IP != nil {
		if sip, ok := netip.AddrFromSlice(sender.IP); ok && sip.Unmap() != ip {
			return false
		}
	}
	if ip.IsLoopback() {
		return ssdpAddr != nil && ssdpAddr.IP.IsLoopback()
	}
	return ip.IsPrivate() || ip.IsLinkLocalUnicast()
}

// ssdpLocation returns the LOCATION of an SSDP search response if it is a
// same-host LAN http(s) URL matching sender, or "".
func ssdpLocation(packet []byte, sender *net.UDPAddr) string {
	resp, err := http.ReadResponse(bufio.NewReader(bytes.NewReader(packet)), nil)
	if err != nil {
		return ""
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return ""
	}
	loc := strings.TrimSpace(resp.Header.Get("Location"))
	u, err := url.Parse(loc)
	if err != nil || (u.Scheme != "http" && u.Scheme != "https") || !castHostAllowed(u.Hostname(), sender) {
		return ""
	}
	return loc
}

type upnpRoot struct {
	URLBase string     `xml:"URLBase"`
	Device  upnpDevice `xml:"device"`
}

type upnpDevice struct {
	FriendlyName string        `xml:"friendlyName"`
	Manufacturer string        `xml:"manufacturer"`
	ModelName    string        `xml:"modelName"`
	UDN          string        `xml:"UDN"`
	Services     []upnpService `xml:"serviceList>service"`
	Devices      []upnpDevice  `xml:"deviceList>device"`
}

type upnpService struct {
	ServiceType string `xml:"serviceType"`
	ControlURL  string `xml:"controlURL"`
}

// findService finds the first service whose ServiceType has prefix in d or its
// embedded devices, returning the owning device and service.
func (d *upnpDevice) findService(prefix string) (*upnpDevice, *upnpService) {
	for i := range d.Services {
		if strings.HasPrefix(strings.TrimSpace(d.Services[i].ServiceType), prefix) {
			return d, &d.Services[i]
		}
	}
	for i := range d.Devices {
		if dev, svc := d.Devices[i].findService(prefix); svc != nil {
			return dev, svc
		}
	}
	return nil, nil
}

func (d *upnpDevice) avTransport() (*upnpDevice, *upnpService) {
	return d.findService("urn:schemas-upnp-org:service:AVTransport:")
}

func (d *upnpDevice) renderingControl() *upnpService {
	_, svc := d.findService("urn:schemas-upnp-org:service:RenderingControl:")
	return svc
}

// describeCastDevice fetches the UPnP device description at location and
// returns its AVTransport renderer.
func describeCastDevice(ctx context.Context, location string) (CastDevice, error) {
	ctx, cancel := context.WithTimeout(ctx, 4*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, location, nil)
	if err != nil {
		return CastDevice{}, err
	}
	resp, err := castClient.Do(req)
	if err != nil {
		return CastDevice{}, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return CastDevice{}, fmt.Errorf("tvbox: device description HTTP %d", resp.StatusCode)
	}
	data, err := io.ReadAll(io.LimitReader(resp.Body, castDescribeLimit))
	if err != nil {
		return CastDevice{}, err
	}
	return parseCastDescription(location, data)
}

func resolveSameHostControlURL(locURL, base *url.URL, rawControl string) (string, error) {
	ref, err := url.Parse(strings.TrimSpace(rawControl))
	if err != nil {
		return "", err
	}
	control := base.ResolveReference(ref)
	if (control.Scheme != "http" && control.Scheme != "https") || !strings.EqualFold(control.Hostname(), locURL.Hostname()) {
		return "", fmt.Errorf("tvbox: cast control URL %q does not match device host %q", control.String(), locURL.Hostname())
	}
	return control.String(), nil
}

func parseCastDescription(location string, data []byte) (CastDevice, error) {
	var root upnpRoot
	if err := xml.Unmarshal(data, &root); err != nil {
		return CastDevice{}, fmt.Errorf("tvbox: device description: %w", err)
	}
	dev, svc := root.Device.avTransport()
	if svc == nil || strings.TrimSpace(svc.ControlURL) == "" {
		return CastDevice{}, fmt.Errorf("tvbox: %s has no AVTransport service", location)
	}
	locURL, err := url.Parse(location)
	if err != nil {
		return CastDevice{}, err
	}
	base, err := url.Parse(firstNonEmpty(root.URLBase, location))
	if err != nil {
		return CastDevice{}, err
	}
	controlStr, err := resolveSameHostControlURL(locURL, base, svc.ControlURL)
	if err != nil {
		return CastDevice{}, err
	}
	controlURL, _ := url.Parse(controlStr)

	out := CastDevice{
		ID:           firstNonEmpty(dev.UDN, root.Device.UDN, location),
		Name:         firstNonEmpty(dev.FriendlyName, root.Device.FriendlyName, controlURL.Hostname()),
		Location:     location,
		ControlURL:   controlStr,
		ServiceType:  strings.TrimSpace(svc.ServiceType),
		Host:         controlURL.Hostname(),
		Manufacturer: strings.TrimSpace(firstNonEmpty(dev.Manufacturer, root.Device.Manufacturer)),
		ModelName:    strings.TrimSpace(firstNonEmpty(dev.ModelName, root.Device.ModelName)),
	}
	if rc := dev.renderingControl(); rc != nil && strings.TrimSpace(rc.ControlURL) != "" {
		if rcURL, err := resolveSameHostControlURL(locURL, base, rc.ControlURL); err == nil {
			out.RenderingControlURL = rcURL
			out.RenderingServiceType = strings.TrimSpace(rc.ServiceType)
		}
	} else if rc := root.Device.renderingControl(); rc != nil && strings.TrimSpace(rc.ControlURL) != "" {
		if rcURL, err := resolveSameHostControlURL(locURL, base, rc.ControlURL); err == nil {
			out.RenderingControlURL = rcURL
			out.RenderingServiceType = strings.TrimSpace(rc.ServiceType)
		}
	}
	return out, nil
}

// uniqueCastDevices drops repeats of one device (it answers once per search
// target and per interface) and sorts by name.
func uniqueCastDevices(devices []CastDevice) []CastDevice {
	out := []CastDevice{}
	seen := map[string]bool{}
	for _, d := range devices {
		if !seen[d.ID] {
			seen[d.ID] = true
			out = append(out, d)
		}
	}
	sort.SliceStable(out, func(i, j int) bool {
		if out[i].Name != out[j].Name {
			return out[i].Name < out[j].Name
		}
		return out[i].ID < out[j].ID
	})
	return out
}

// CastPlay pushes mediaURL (with optional title) to dev via UPnP AVTransport
// SetAVTransportURI + Play.
func CastPlay(ctx context.Context, dev CastDevice, mediaURL, title string) error {
	if strings.TrimSpace(title) == "" {
		title = "MyTV"
	}
	_, err := soapCall(ctx, dev.ControlURL, firstNonEmpty(dev.ServiceType, avTransportService), "SetAVTransportURI",
		"<InstanceID>0</InstanceID>"+
			"<CurrentURI>"+xmlText(mediaURL)+"</CurrentURI>"+
			"<CurrentURIMetaData>"+xmlText(didlLite(mediaURL, title))+"</CurrentURIMetaData>")
	if err != nil {
		return err
	}
	_, err = soapCall(ctx, dev.ControlURL, firstNonEmpty(dev.ServiceType, avTransportService), "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
	return err
}

// CastPlayMedia pushes rich video, audio, or image media to dev with smart
// compatibility fallbacks for quirky DLNA renderers (retrying with empty
// DIDL-Lite metadata when a TV rejects strict metadata with UPnP error 714/501/402).
func CastPlayMedia(ctx context.Context, dev CastDevice, m CastMedia) error {
	if strings.TrimSpace(m.URL) == "" {
		return errors.New("tvbox: cast media URL is empty")
	}
	if strings.TrimSpace(m.Title) == "" {
		m.Title = "Versa"
	}
	service := firstNonEmpty(dev.ServiceType, avTransportService)
	meta := didlLiteMedia(m)
	_, err := soapCall(ctx, dev.ControlURL, service, "SetAVTransportURI",
		"<InstanceID>0</InstanceID>"+
			"<CurrentURI>"+xmlText(m.URL)+"</CurrentURI>"+
			"<CurrentURIMetaData>"+xmlText(meta)+"</CurrentURIMetaData>")
	if err != nil {
		var uerr *UPnPError
		if errors.As(err, &uerr) {
			// Some TVs reject transitions without Stop first, or reject strict DIDL-Lite metadata.
			stopCtx, cancel := context.WithTimeout(ctx, 1500*time.Millisecond)
			_, _ = soapCall(stopCtx, dev.ControlURL, service, "Stop", "<InstanceID>0</InstanceID>")
			cancel()
			_, retryErr := soapCall(ctx, dev.ControlURL, service, "SetAVTransportURI",
				"<InstanceID>0</InstanceID>"+
					"<CurrentURI>"+xmlText(m.URL)+"</CurrentURI>"+
					"<CurrentURIMetaData></CurrentURIMetaData>")
			if retryErr != nil {
				return retryErr
			}
		} else {
			return err
		}
	}
	_, playErr := soapCall(ctx, dev.ControlURL, service, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
	if playErr != nil && strings.EqualFold(m.MediaKind, "image") {
		// Many DLNA TVs render still images immediately on SetAVTransportURI
		// and return UPnP 701/716 on Play.
		var uerr *UPnPError
		if errors.As(playErr, &uerr) {
			return nil
		}
	}
	return playErr
}

// CastPause pauses playback on dev.
func CastPause(ctx context.Context, dev CastDevice) error {
	_, err := soapCall(ctx, dev.ControlURL, firstNonEmpty(dev.ServiceType, avTransportService), "Pause", "<InstanceID>0</InstanceID>")
	return err
}

// CastResume resumes playback on dev.
func CastResume(ctx context.Context, dev CastDevice) error {
	_, err := soapCall(ctx, dev.ControlURL, firstNonEmpty(dev.ServiceType, avTransportService), "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
	return err
}

// CastStop sends UPnP AVTransport Stop to dev.
func CastStop(ctx context.Context, dev CastDevice) error {
	_, err := soapCall(ctx, dev.ControlURL, firstNonEmpty(dev.ServiceType, avTransportService), "Stop", "<InstanceID>0</InstanceID>")
	return err
}

// CastSeek jumps playback on dev to positionSec using UPnP REL_TIME.
func CastSeek(ctx context.Context, dev CastDevice, positionSec int) error {
	if positionSec < 0 {
		positionSec = 0
	}
	target := formatUPnPTime(positionSec)
	_, err := soapCall(ctx, dev.ControlURL, firstNonEmpty(dev.ServiceType, avTransportService), "Seek",
		"<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>"+target+"</Target>")
	return err
}

// CastGetPosition queries the current playback position and track duration.
func CastGetPosition(ctx context.Context, dev CastDevice) (CastPosition, error) {
	data, err := soapCall(ctx, dev.ControlURL, firstNonEmpty(dev.ServiceType, avTransportService), "GetPositionInfo", "<InstanceID>0</InstanceID>")
	if err != nil {
		return CastPosition{}, err
	}
	vals := parseSOAPResponseValues(data)
	return CastPosition{
		PositionSec: parseUPnPTime(vals["reltime"]),
		DurationSec: parseUPnPTime(vals["trackduration"]),
		TrackURI:    strings.TrimSpace(vals["trackuri"]),
	}, nil
}

// CastGetTransportInfo queries the current transport state (PLAYING, PAUSED_PLAYBACK, STOPPED, etc.).
func CastGetTransportInfo(ctx context.Context, dev CastDevice) (CastTransportInfo, error) {
	data, err := soapCall(ctx, dev.ControlURL, firstNonEmpty(dev.ServiceType, avTransportService), "GetTransportInfo", "<InstanceID>0</InstanceID>")
	if err != nil {
		return CastTransportInfo{}, err
	}
	vals := parseSOAPResponseValues(data)
	return CastTransportInfo{
		State:  strings.ToUpper(strings.TrimSpace(vals["currenttransportstate"])),
		Status: strings.ToUpper(strings.TrimSpace(vals["currenttransportstatus"])),
	}, nil
}

// CastGetVolume queries the renderer's master volume (0..100).
func CastGetVolume(ctx context.Context, dev CastDevice) (int, error) {
	if dev.RenderingControlURL == "" {
		return 0, errors.New("tvbox: device does not support RenderingControl volume")
	}
	data, err := soapCall(ctx, dev.RenderingControlURL, firstNonEmpty(dev.RenderingServiceType, renderingControlService), "GetVolume",
		"<InstanceID>0</InstanceID><Channel>Master</Channel>")
	if err != nil {
		return 0, err
	}
	vals := parseSOAPResponseValues(data)
	v, err := strconv.Atoi(strings.TrimSpace(vals["currentvolume"]))
	if err != nil {
		return 0, fmt.Errorf("tvbox: invalid volume %q", vals["currentvolume"])
	}
	return max(0, min(100, v)), nil
}

// CastSetVolume sets the renderer's master volume (clamped to 0..100).
func CastSetVolume(ctx context.Context, dev CastDevice, volume int) error {
	if dev.RenderingControlURL == "" {
		return errors.New("tvbox: device does not support RenderingControl volume")
	}
	volume = max(0, min(100, volume))
	_, err := soapCall(ctx, dev.RenderingControlURL, firstNonEmpty(dev.RenderingServiceType, renderingControlService), "SetVolume",
		"<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>"+strconv.Itoa(volume)+"</DesiredVolume>")
	return err
}

// CastSetMute sets the renderer's master mute state.
func CastSetMute(ctx context.Context, dev CastDevice, muted bool) error {
	if dev.RenderingControlURL == "" {
		return errors.New("tvbox: device does not support RenderingControl mute")
	}
	val := "0"
	if muted {
		val = "1"
	}
	_, err := soapCall(ctx, dev.RenderingControlURL, firstNonEmpty(dev.RenderingServiceType, renderingControlService), "SetMute",
		"<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredMute>"+val+"</DesiredMute>")
	return err
}

func formatUPnPTime(sec int) string {
	if sec < 0 {
		sec = 0
	}
	h := sec / 3600
	m := (sec % 3600) / 60
	s := sec % 60
	return fmt.Sprintf("%02d:%02d:%02d", h, m, s)
}

func parseUPnPTime(raw string) int {
	s := strings.TrimSpace(raw)
	if s == "" || strings.EqualFold(s, "NOT_IMPLEMENTED") {
		return 0
	}
	if dot := strings.IndexByte(s, '.'); dot >= 0 {
		s = s[:dot]
	}
	parts := strings.Split(s, ":")
	if len(parts) != 3 {
		return 0
	}
	h, err1 := strconv.Atoi(strings.TrimSpace(parts[0]))
	m, err2 := strconv.Atoi(strings.TrimSpace(parts[1]))
	sec, err3 := strconv.Atoi(strings.TrimSpace(parts[2]))
	if err1 != nil || err2 != nil || err3 != nil || h < 0 || m < 0 || sec < 0 {
		return 0
	}
	return h*3600 + m*60 + sec
}

// parseSOAPResponseValues walks a SOAP response XML tree and collects leaf
// element text keyed by lower-cased local tag name, regardless of XML namespaces.
func parseSOAPResponseValues(data []byte) map[string]string {
	out := map[string]string{}
	dec := xml.NewDecoder(bytes.NewReader(data))
	var stack []string
	var buf strings.Builder
	for {
		tok, err := dec.Token()
		if err != nil {
			break
		}
		switch t := tok.(type) {
		case xml.StartElement:
			stack = append(stack, strings.ToLower(t.Name.Local))
			buf.Reset()
		case xml.CharData:
			if len(stack) > 0 {
				buf.Write(t)
			}
		case xml.EndElement:
			if len(stack) > 0 {
				key := stack[len(stack)-1]
				if val := strings.TrimSpace(buf.String()); val != "" {
					if _, exists := out[key]; !exists {
						out[key] = val
					}
				}
				stack = stack[:len(stack)-1]
				buf.Reset()
			}
		}
	}
	return out
}

func didlLite(mediaURL, title string) string {
	return `<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">` +
		`<item id="0" parentID="-1" restricted="1">` +
		`<dc:title>` + xmlText(title) + `</dc:title>` +
		`<upnp:class>object.item.videoItem</upnp:class>` +
		`<res protocolInfo="http-get:*:` + castMIME(mediaURL) + `:*">` + xmlText(mediaURL) + `</res>` +
		`</item></DIDL-Lite>`
}

func didlLiteMedia(m CastMedia) string {
	upnpClass := "object.item.videoItem"
	switch strings.ToLower(strings.TrimSpace(m.MediaKind)) {
	case "audio":
		upnpClass = "object.item.audioItem.musicTrack"
	case "image":
		upnpClass = "object.item.imageItem.photo"
	}
	mime := strings.TrimSpace(m.ContentType)
	if mime == "" {
		mime = castMIME(m.URL)
	}
	if mime == "*" {
		switch strings.ToLower(strings.TrimSpace(m.MediaKind)) {
		case "audio":
			mime = "audio/mp4"
		case "image":
			mime = "image/jpeg"
		}
	}
	var b strings.Builder
	b.WriteString(`<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">`)
	b.WriteString(`<item id="0" parentID="-1" restricted="1">`)
	b.WriteString(`<dc:title>`)
	b.WriteString(xmlText(m.Title))
	b.WriteString(`</dc:title>`)
	if strings.TrimSpace(m.Subtitle) != "" {
		b.WriteString(`<dc:creator>`)
		b.WriteString(xmlText(m.Subtitle))
		b.WriteString(`</dc:creator>`)
	}
	if strings.HasPrefix(m.Cover, "http://") || strings.HasPrefix(m.Cover, "https://") {
		b.WriteString(`<upnp:albumArtURI>`)
		b.WriteString(xmlText(m.Cover))
		b.WriteString(`</upnp:albumArtURI>`)
	}
	b.WriteString(`<upnp:class>`)
	b.WriteString(upnpClass)
	b.WriteString(`</upnp:class>`)
	b.WriteString(`<res protocolInfo="http-get:*:`)
	b.WriteString(xmlText(mime))
	b.WriteString(`:*"`)
	if m.DurationSec > 0 && !m.IsLive {
		b.WriteString(` duration="`)
		b.WriteString(formatUPnPTime(m.DurationSec))
		b.WriteString(`"`)
	}
	b.WriteString(`>`)
	b.WriteString(xmlText(m.URL))
	b.WriteString(`</res></item></DIDL-Lite>`)
	return b.String()
}

func castMIME(mediaURL string) string {
	ext := ""
	if u, err := url.Parse(mediaURL); err == nil {
		ext = strings.ToLower(path.Ext(u.Path))
	}
	switch ext {
	case ".m3u8":
		return "application/vnd.apple.mpegurl"
	case ".mp4", ".m4v":
		return "video/mp4"
	case ".mkv":
		return "video/x-matroska"
	case ".ts":
		return "video/mp2t"
	case ".webm":
		return "video/webm"
	case ".flv":
		return "video/x-flv"
	case ".mp3":
		return "audio/mpeg"
	case ".m4a":
		return "audio/mp4"
	case ".aac":
		return "audio/aac"
	case ".wav":
		return "audio/wav"
	case ".flac":
		return "audio/flac"
	case ".ogg":
		return "audio/ogg"
	case ".jpg", ".jpeg":
		return "image/jpeg"
	case ".png":
		return "image/png"
	}
	return "*"
}

// xmlText escapes s for XML 1.0 text content and strips illegal XML 1.0
// control characters that cause strict TV SOAP parsers to reject requests.
func xmlText(s string) string {
	cleaned := strings.Map(func(r rune) rune {
		if r == 0x09 || r == 0x0A || r == 0x0D || (r >= 0x20 && r <= 0xD7FF) || (r >= 0xE000 && r <= 0xFFFD) || (r >= 0x10000 && r <= 0x10FFFF) {
			return r
		}
		return -1
	}, s)
	var b strings.Builder
	_ = xml.EscapeText(&b, []byte(cleaned))
	return b.String()
}

func soapCall(ctx context.Context, controlURL, service, action, args string) ([]byte, error) {
	if strings.TrimSpace(controlURL) == "" {
		return nil, fmt.Errorf("tvbox: cast %s: device has no control URL", action)
	}
	body := `<?xml version="1.0" encoding="utf-8"?>` +
		`<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">` +
		`<s:Body><u:` + action + ` xmlns:u="` + xmlText(service) + `">` + args + `</u:` + action + `></s:Body></s:Envelope>`
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, controlURL, strings.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", `text/xml; charset="utf-8"`)
	req.Header.Set("SOAPACTION", `"`+service+"#"+action+`"`)
	resp, err := castClient.Do(req)
	if err != nil {
		return nil, fmt.Errorf("tvbox: cast %s: %w", action, err)
	}
	defer resp.Body.Close()
	data, _ := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
	if resp.StatusCode >= 200 && resp.StatusCode < 300 {
		return data, nil
	}
	var fault struct {
		Code string `xml:"Body>Fault>detail>UPnPError>errorCode"`
		Desc string `xml:"Body>Fault>detail>UPnPError>errorDescription"`
	}
	if xml.Unmarshal(data, &fault) == nil && fault.Code != "" {
		return data, &UPnPError{Action: action, Code: strings.TrimSpace(fault.Code), Desc: strings.TrimSpace(fault.Desc)}
	}
	// Fallback: parse errorCode/errorDescription regardless of XML namespace nesting.
	vals := parseSOAPResponseValues(data)
	if code := vals["errorcode"]; code != "" {
		return data, &UPnPError{Action: action, Code: code, Desc: vals["errordescription"]}
	}
	return data, fmt.Errorf("tvbox: cast %s: HTTP %d", action, resp.StatusCode)
}
