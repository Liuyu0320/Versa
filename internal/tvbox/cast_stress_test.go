package tvbox

import (
	"context"
	"encoding/xml"
	"errors"
	"fmt"
	"io"
	"math/rand"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

// mockDLNATV simulates a real UPnP MediaRenderer with AVTransport + RenderingControl,
// configurable quirk modes (legacy 714 metadata rejection, flaky errors, slow responses).
type mockDLNATV struct {
	mu              sync.Mutex
	name            string
	udn             string
	rejectMetadata  bool // legacy TV quirk: rejects SetAVTransportURI if CurrentURIMetaData != ""
	imageRejectPlay bool // TV renders still image on SetAVTransportURI and returns 701 on Play
	failRate        float64
	extraDelay      time.Duration
	state           string
	uri             string
	meta            string
	positionSec     int
	durationSec     int
	volume          int
	muted           bool
	actions         []soapRequest
	rng             *rand.Rand
	srv             *httptest.Server
	activeSOAPCalls atomic.Int32
}

func newMockDLNATV(t *testing.T, name, udn string) *mockDLNATV {
	t.Helper()
	tv := &mockDLNATV{
		name:        name,
		udn:         udn,
		state:       "STOPPED",
		durationSec: 600,
		volume:      45,
		rng:         rand.New(rand.NewSource(42)),
	}
	tv.srv = httptest.NewServer(http.HandlerFunc(tv.handle))
	t.Cleanup(tv.srv.Close)
	return tv
}

func (tv *mockDLNATV) device() CastDevice {
	return CastDevice{
		ID:                   tv.udn,
		Name:                 tv.name,
		Location:             tv.srv.URL + "/desc.xml",
		ControlURL:           tv.srv.URL + "/av",
		ServiceType:          avTransportService,
		Host:                 "127.0.0.1",
		RenderingControlURL:  tv.srv.URL + "/rc",
		RenderingServiceType: renderingControlService,
		Manufacturer:         "VersaLab",
		ModelName:            "MockTV-4K",
	}
}

func (tv *mockDLNATV) handle(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path == "/desc.xml" {
		fmt.Fprintf(w, `<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
  <device>
    <friendlyName>%s</friendlyName>
    <manufacturer>VersaLab</manufacturer>
    <modelName>MockTV-4K</modelName>
    <UDN>%s</UDN>
    <serviceList>
      <service><serviceType>%s</serviceType><controlURL>/av</controlURL></service>
      <service><serviceType>%s</serviceType><controlURL>/rc</controlURL></service>
    </serviceList>
  </device>
</root>`, xmlText(tv.name), xmlText(tv.udn), avTransportService, renderingControlService)
		return
	}

	tv.activeSOAPCalls.Add(1)
	defer tv.activeSOAPCalls.Add(-1)

	tv.mu.Lock()
	delay := tv.extraDelay
	fail := tv.failRate > 0 && tv.rng.Float64() < tv.failRate
	tv.mu.Unlock()

	if delay > 0 {
		select {
		case <-r.Context().Done():
			return
		case <-time.After(delay):
		}
	}
	if fail {
		w.WriteHeader(http.StatusInternalServerError)
		fmt.Fprint(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault><detail><UPnPError><errorCode>501</errorCode><errorDescription>Transient TV Busy</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>`)
		return
	}

	body, _ := io.ReadAll(r.Body)
	var env struct {
		Body struct {
			Action struct {
				XMLName xml.Name
				Args    []struct {
					XMLName xml.Name
					Value   string `xml:",chardata"`
				} `xml:",any"`
			} `xml:",any"`
		} `xml:"Body"`
	}
	if xml.Unmarshal(body, &env) != nil {
		http.Error(w, "malformed xml", http.StatusBadRequest)
		return
	}
	action := env.Body.Action.XMLName.Local
	args := map[string]string{}
	for _, a := range env.Body.Action.Args {
		args[a.XMLName.Local] = a.Value
	}

	tv.mu.Lock()
	defer tv.mu.Unlock()
	tv.actions = append(tv.actions, soapRequest{action: action, args: args})

	writeFault := func(code, desc string) {
		w.WriteHeader(http.StatusInternalServerError)
		fmt.Fprintf(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>%s</errorCode><errorDescription>%s</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>`, code, desc)
	}

	switch r.URL.Path {
	case "/av":
		switch action {
		case "SetAVTransportURI":
			if tv.rejectMetadata && strings.TrimSpace(args["CurrentURIMetaData"]) != "" {
				writeFault("714", "Illegal MIME-type")
				return
			}
			tv.uri = args["CurrentURI"]
			tv.meta = args["CurrentURIMetaData"]
			tv.state = "TRANSITIONING"
			tv.positionSec = 0
			fmt.Fprint(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:SetAVTransportURIResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"/></s:Body></s:Envelope>`)
		case "Play":
			if tv.imageRejectPlay && strings.Contains(tv.meta, "imageItem") {
				writeFault("701", "Transition not available")
				return
			}
			tv.state = "PLAYING"
			fmt.Fprint(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:PlayResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"/></s:Body></s:Envelope>`)
		case "Pause":
			tv.state = "PAUSED_PLAYBACK"
			fmt.Fprint(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:PauseResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"/></s:Body></s:Envelope>`)
		case "Stop":
			tv.state = "STOPPED"
			fmt.Fprint(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:StopResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"/></s:Body></s:Envelope>`)
		case "Seek":
			tv.positionSec = parseUPnPTime(args["Target"])
			fmt.Fprint(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:SeekResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"/></s:Body></s:Envelope>`)
		case "GetPositionInfo":
			fmt.Fprintf(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><ns1:GetPositionInfoResponse xmlns:ns1="urn:schemas-upnp-org:service:AVTransport:1"><Track>1</Track><TrackDuration>%s.500</TrackDuration><TrackURI>%s</TrackURI><RelTime>%s.250</RelTime></ns1:GetPositionInfoResponse></s:Body></s:Envelope>`,
				formatUPnPTime(tv.durationSec), xmlText(tv.uri), formatUPnPTime(tv.positionSec))
		case "GetTransportInfo":
			fmt.Fprintf(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:GetTransportInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><CurrentTransportState>%s</CurrentTransportState><CurrentTransportStatus>OK</CurrentTransportStatus><CurrentSpeed>1</CurrentSpeed></u:GetTransportInfoResponse></s:Body></s:Envelope>`, tv.state)
		default:
			writeFault("401", "Invalid Action")
		}
	case "/rc":
		switch action {
		case "GetVolume":
			fmt.Fprintf(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:GetVolumeResponse xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1"><CurrentVolume>%d</CurrentVolume></u:GetVolumeResponse></s:Body></s:Envelope>`, tv.volume)
		case "SetVolume":
			if v, err := strconv.Atoi(args["DesiredVolume"]); err == nil {
				tv.volume = v
			}
			fmt.Fprint(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:SetVolumeResponse xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1"/></s:Body></s:Envelope>`)
		case "SetMute":
			tv.muted = args["DesiredMute"] == "1"
			fmt.Fprint(w, `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:SetMuteResponse xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1"/></s:Body></s:Envelope>`)
		default:
			writeFault("401", "Invalid Action")
		}
	default:
		http.NotFound(w, r)
	}
}

func TestCastPlayMediaAllMediaKindsAndMetadata(t *testing.T) {
	t.Parallel()
	tv := newMockDLNATV(t, "客厅索尼电视", "uuid:sony-1")
	dev := tv.device()

	cases := []struct {
		name      string
		media     CastMedia
		wantClass string
		wantMIME  string
	}{
		{
			name: "video HLS with illegal XML control chars in title",
			media: CastMedia{
				URL:         "http://192.168.1.2:9000/s/tok/stream.m3u8?a=1&b=2",
				Title:       "三体\x00\x07 <第1集> & \"4K\" 🎬",
				Subtitle:    "TVBox",
				Cover:       "https://img.example/cover.jpg",
				MediaKind:   "video",
				DurationSec: 2715,
			},
			wantClass: "object.item.videoItem",
			wantMIME:  "application/vnd.apple.mpegurl",
		},
		{
			name: "audio ximalaya m4a",
			media: CastMedia{
				URL:         "http://192.168.1.2:9000/s/tok/stream.m4a",
				Title:       "郭德纲相声选集",
				MediaKind:   "audio",
				DurationSec: 1800,
			},
			wantClass: "object.item.audioItem.musicTrack",
			wantMIME:  "audio/mp4",
		},
		{
			name: "audio fanqie TTS wav",
			media: CastMedia{
				URL:         "http://192.168.1.2:9000/s/tok/asset.wav",
				Title:       "第一章 启程",
				MediaKind:   "audio",
				ContentType: "audio/wav",
			},
			wantClass: "object.item.audioItem.musicTrack",
			wantMIME:  "audio/wav",
		},
		{
			name: "image fanqie reader page jpeg",
			media: CastMedia{
				URL:         "http://192.168.1.2:9000/s/tok/asset.jpg",
				Title:       "第一章 第1页",
				MediaKind:   "image",
				ContentType: "image/jpeg",
			},
			wantClass: "object.item.imageItem.photo",
			wantMIME:  "image/jpeg",
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if err := CastPlayMedia(context.Background(), dev, tc.media); err != nil {
				t.Fatalf("CastPlayMedia: %v", err)
			}
			tv.mu.Lock()
			meta := tv.meta
			uri := tv.uri
			tv.mu.Unlock()

			if uri != tc.media.URL {
				t.Fatalf("uri = %q, want %q", uri, tc.media.URL)
			}
			if !strings.Contains(meta, "<upnp:class>"+tc.wantClass+"</upnp:class>") {
				t.Fatalf("metadata missing class %s:\n%s", tc.wantClass, meta)
			}
			if !strings.Contains(meta, "http-get:*:"+tc.wantMIME+":*") {
				t.Fatalf("metadata missing MIME %s:\n%s", tc.wantMIME, meta)
			}
			// Verify DIDL-Lite itself parses cleanly as valid XML 1.0 even with control chars stripped.
			var parsed any
			if err := xml.Unmarshal([]byte(meta), &parsed); err != nil {
				t.Fatalf("DIDL-Lite invalid XML: %v\n%s", err, meta)
			}
		})
	}
}

func TestCastPlayMediaFallbackOnLegacyTVError714(t *testing.T) {
	t.Parallel()
	tv := newMockDLNATV(t, "老款小米电视", "uuid:legacy-mi")
	tv.rejectMetadata = true

	err := CastPlayMedia(context.Background(), tv.device(), CastMedia{
		URL:       "http://192.168.1.9:8888/s/t/stream.m3u8",
		Title:     "测试影片",
		MediaKind: "video",
	})
	if err != nil {
		t.Fatalf("expected legacy metadata fallback to succeed, got: %v", err)
	}
	tv.mu.Lock()
	defer tv.mu.Unlock()
	if tv.state != "PLAYING" || tv.meta != "" {
		t.Fatalf("state=%q meta=%q, want PLAYING with empty fallback metadata", tv.state, tv.meta)
	}
	// Expected sequence: SetAVTransportURI (714) -> Stop -> SetAVTransportURI (empty meta) -> Play.
	if len(tv.actions) != 4 || tv.actions[1].action != "Stop" || tv.actions[2].action != "SetAVTransportURI" || tv.actions[3].action != "Play" {
		t.Fatalf("unexpected fallback action sequence: %+v", tv.actions)
	}
}

func TestCastPlayMediaImageIgnoresPlayFault701(t *testing.T) {
	t.Parallel()
	tv := newMockDLNATV(t, "海信电视", "uuid:hisense-img")
	tv.imageRejectPlay = true

	err := CastPlayMedia(context.Background(), tv.device(), CastMedia{
		URL:       "http://192.168.1.9:8888/s/t/asset.jpg",
		Title:     "小说第3页",
		MediaKind: "image",
	})
	if err != nil {
		t.Fatalf("image cast should tolerate UPnP 701 on Play, got: %v", err)
	}
}

func TestCastFullTransportAndVolumeControls(t *testing.T) {
	t.Parallel()
	tv := newMockDLNATV(t, "卧室电视", "uuid:bed-tv")
	dev := tv.device()
	ctx := context.Background()

	if err := CastPlayMedia(ctx, dev, CastMedia{URL: "http://192.168.1.5/v.mp4", Title: "电影", MediaKind: "video"}); err != nil {
		t.Fatal(err)
	}
	if err := CastSeek(ctx, dev, 3665); err != nil {
		t.Fatal(err)
	}
	pos, err := CastGetPosition(ctx, dev)
	if err != nil {
		t.Fatal(err)
	}
	if pos.PositionSec != 3665 || pos.DurationSec != 600 || pos.TrackURI != "http://192.168.1.5/v.mp4" {
		t.Fatalf("pos = %+v", pos)
	}
	if err := CastPause(ctx, dev); err != nil {
		t.Fatal(err)
	}
	ti, err := CastGetTransportInfo(ctx, dev)
	if err != nil || ti.State != "PAUSED_PLAYBACK" {
		t.Fatalf("transport = %+v, err=%v", ti, err)
	}
	if err := CastResume(ctx, dev); err != nil {
		t.Fatal(err)
	}
	if err := CastSetVolume(ctx, dev, 150); err != nil {
		t.Fatal(err)
	}
	vol, err := CastGetVolume(ctx, dev)
	if err != nil || vol != 100 {
		t.Fatalf("vol = %d, err=%v; want 100", vol, err)
	}
	if err := CastSetVolume(ctx, dev, -25); err != nil {
		t.Fatal(err)
	}
	vol, err = CastGetVolume(ctx, dev)
	if err != nil || vol != 0 {
		t.Fatalf("vol = %d, err=%v; want 0", vol, err)
	}
	if err := CastSetMute(ctx, dev, true); err != nil {
		t.Fatal(err)
	}
	tv.mu.Lock()
	muted := tv.muted
	tv.mu.Unlock()
	if !muted {
		t.Fatal("expected muted=true")
	}

	// Device without RenderingControl returns clear error instead of panicking.
	noRC := dev
	noRC.RenderingControlURL = ""
	if _, err := CastGetVolume(ctx, noRC); err == nil {
		t.Fatal("expected error when RenderingControlURL is empty")
	}
	if err := CastSetVolume(ctx, noRC, 50); err == nil {
		t.Fatal("expected error on SetVolume without RenderingControlURL")
	}
	if err := CastSetMute(ctx, noRC, false); err == nil {
		t.Fatal("expected error on SetMute without RenderingControlURL")
	}

	// Time parser edge cases.
	if parseUPnPTime("NOT_IMPLEMENTED") != 0 || parseUPnPTime("") != 0 || parseUPnPTime("bad") != 0 || parseUPnPTime("-1:00:00") != 0 {
		t.Fatal("parseUPnPTime did not reject invalid inputs")
	}
	if parseUPnPTime("1:02:03.999") != 3723 {
		t.Fatalf("parseUPnPTime(1:02:03.999) = %d, want 3723", parseUPnPTime("1:02:03.999"))
	}
}

func TestCastProbeDeviceAndSSRFGuard(t *testing.T) {
	tv := newMockDLNATV(t, "极米投影仪", "uuid:xgimi-9")
	fakeSSDP(t, tv.srv.URL+"/desc.xml")

	// Valid local probe succeeds and populates RenderingControl + Manufacturer + ModelName.
	dev, err := ProbeCastDevice(context.Background(), tv.srv.URL+"/desc.xml")
	if err != nil {
		t.Fatalf("ProbeCastDevice: %v", err)
	}
	if dev.Name != "极米投影仪" || dev.RenderingControlURL == "" || dev.Manufacturer != "VersaLab" || dev.ModelName != "MockTV-4K" {
		t.Fatalf("probed device incomplete: %+v", dev)
	}

	// Reject public, cloud metadata, and invalid URLs.
	for _, bad := range []string{
		"",
		"ftp://192.168.1.5/desc.xml",
		"http://8.8.8.8/desc.xml",
		"http://169.254.169.254/latest/meta-data/",
		"http://example.com/desc.xml",
	} {
		if _, err := ProbeCastDevice(context.Background(), bad); err == nil {
			t.Errorf("ProbeCastDevice accepted forbidden URL %q", bad)
		}
	}
}

func TestCastBruteForceConcurrencyAndFaultInjection(t *testing.T) {
	normalTV := newMockDLNATV(t, "NormalTV", "uuid:normal")
	flakyTV := newMockDLNATV(t, "FlakyTV", "uuid:flaky")
	flakyTV.failRate = 0.45
	flakyTV.rejectMetadata = true
	slowTV := newMockDLNATV(t, "SlowTV", "uuid:slow")
	slowTV.extraDelay = 250 * time.Millisecond

	fakeSSDP(t, normalTV.srv.URL+"/desc.xml", flakyTV.srv.URL+"/desc.xml")

	devs := []CastDevice{normalTV.device(), flakyTV.device(), slowTV.device()}
	const workers = 32
	const iters = 15

	var wg sync.WaitGroup
	var timeoutCanceled atomic.Int32
	var normalSuccess atomic.Int32

	for w := range workers {
		wg.Add(1)
		go func(id int) {
			defer wg.Done()
			r := rand.New(rand.NewSource(int64(id + 100)))
			for i := range iters {
				dev := devs[r.Intn(len(devs))]
				timeout := 800 * time.Millisecond
				if dev.ID == "uuid:slow" {
					timeout = 30 * time.Millisecond // intentionally force mid-flight timeouts
				}
				ctx, cancel := context.WithTimeout(context.Background(), timeout)
				var err error
				switch i % 8 {
				case 0:
					err = CastPlayMedia(ctx, dev, CastMedia{
						URL:       fmt.Sprintf("http://192.168.1.10:8080/s/%d/stream.m3u8", i),
						Title:     fmt.Sprintf("暴力测试 #%d-%d", id, i),
						MediaKind: "video",
					})
				case 1:
					err = CastPause(ctx, dev)
				case 2:
					err = CastResume(ctx, dev)
				case 3:
					err = CastSeek(ctx, dev, r.Intn(3600))
				case 4:
					_, err = CastGetPosition(ctx, dev)
				case 5:
					_, err = CastGetTransportInfo(ctx, dev)
				case 6:
					err = CastSetVolume(ctx, dev, r.Intn(120)-10)
				case 7:
					err = CastStop(ctx, dev)
				}
				cancel()
				if dev.ID == "uuid:slow" && errors.Is(err, context.DeadlineExceeded) {
					timeoutCanceled.Add(1)
				}
				if dev.ID == "uuid:normal" && err == nil {
					normalSuccess.Add(1)
				}
			}
		}(w)
	}

	// Concurrent SSDP discovery storm alongside SOAP hammering.
	for range 6 {
		wg.Add(1)
		go func() {
			defer wg.Done()
			ctx, cancel := context.WithTimeout(context.Background(), 220*time.Millisecond)
			defer cancel()
			found, err := DiscoverCastDevicesWithLocalIP(ctx, "192.168.1.88")
			if err != nil {
				t.Errorf("concurrent discover error: %v", err)
			}
			if len(found) == 0 {
				t.Errorf("concurrent discover returned 0 devices")
			}
		}()
	}

	wg.Wait()
	if normalSuccess.Load() == 0 {
		t.Fatal("expected normal TV SOAP operations to succeed under concurrency")
	}
	if timeoutCanceled.Load() == 0 {
		t.Fatal("expected slow TV operations to honor context deadline")
	}
}
