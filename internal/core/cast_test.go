package core

import (
	"bytes"
	"context"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math/rand"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/coder/websocket"
	"github.com/coder/websocket/wsjson"

	"douyin/internal/media"
	"douyin/internal/tvbox"
)

// fakeCoreCastTV acts as a full fake LAN DLNA TV for core cast end-to-end tests:
// when CastPlayMedia is called, it optionally fetches the LAN URL over real HTTP
// just like a physical Smart TV pulling video/audio/image from the phone!
type fakeCoreCastTV struct {
	mu           sync.Mutex
	dev          tvbox.CastDevice
	state        string
	media        tvbox.CastMedia
	fetchedCode  int
	fetchedBytes []byte
	fetchedDLNA  string
	positionSec  int
	durationSec  int
	volume       int
	muted        bool
	seekHistory  []int
	failRate     float64
	delay        time.Duration
	fetchOnPlay  bool
	rng          *rand.Rand
	stopCalls    atomic.Int32
}

func newFakeCoreCastTV(id, name string, fetchOnPlay bool) *fakeCoreCastTV {
	return &fakeCoreCastTV{
		dev: tvbox.CastDevice{
			ID:                   id,
			Name:                 name,
			Location:             "http://127.0.0.1:49152/" + id + ".xml",
			ControlURL:           "http://127.0.0.1:49152/" + id + "/av",
			ServiceType:          "urn:schemas-upnp-org:service:AVTransport:1",
			Host:                 "127.0.0.1",
			RenderingControlURL:  "http://127.0.0.1:49152/" + id + "/rc",
			RenderingServiceType: "urn:schemas-upnp-org:service:RenderingControl:1",
		},
		state:       "STOPPED",
		durationSec: 1200,
		volume:      50,
		fetchOnPlay: fetchOnPlay,
		rng:         rand.New(rand.NewSource(99)),
	}
}

func attachFakeCastOps(c *Core, pollEvery time.Duration, tvs ...*fakeCoreCastTV) {
	byID := map[string]*fakeCoreCastTV{}
	for _, tv := range tvs {
		byID[tv.dev.ID] = tv
	}
	find := func(dev tvbox.CastDevice) *fakeCoreCastTV {
		if tv := byID[dev.ID]; tv != nil {
			return tv
		}
		if len(tvs) > 0 {
			return tvs[0]
		}
		return nil
	}

	ops := defaultCastOps()
	ops.pollInterval = pollEvery
	ops.discover = func(ctx context.Context, localIP string) ([]tvbox.CastDevice, error) {
		out := make([]tvbox.CastDevice, 0, len(tvs))
		for _, tv := range tvs {
			out = append(out, tv.dev)
		}
		return out, nil
	}
	ops.probe = func(ctx context.Context, location string) (tvbox.CastDevice, error) {
		for _, tv := range tvs {
			if tv.dev.Location == location {
				return tv.dev, nil
			}
		}
		return tvbox.CastDevice{}, errors.New("not found")
	}
	ops.playMedia = func(ctx context.Context, dev tvbox.CastDevice, m tvbox.CastMedia) error {
		tv := find(dev)
		tv.mu.Lock()
		delay := tv.delay
		fail := tv.failRate > 0 && tv.rng.Float64() < tv.failRate
		fetch := tv.fetchOnPlay
		tv.mu.Unlock()
		if delay > 0 {
			select {
			case <-ctx.Done():
				return ctx.Err()
			case <-time.After(delay):
			}
		}
		if fail {
			return errors.New("simulated TV busy error")
		}
		var (
			code int
			body []byte
			dlna string
		)
		if fetch {
			req, err := http.NewRequestWithContext(ctx, http.MethodGet, m.URL, nil)
			if err != nil {
				return err
			}
			resp, err := http.DefaultClient.Do(req)
			if err != nil {
				return fmt.Errorf("TV failed to fetch LAN proxy %s: %w", m.URL, err)
			}
			code = resp.StatusCode
			dlna = resp.Header.Get("transferMode.dlna.org")
			body, _ = io.ReadAll(io.LimitReader(resp.Body, 256<<10))
			resp.Body.Close()
			if code < 200 || code >= 300 {
				return fmt.Errorf("TV received HTTP %d from LAN proxy", code)
			}
		}
		tv.mu.Lock()
		tv.media = m
		tv.fetchedCode = code
		tv.fetchedBytes = body
		tv.fetchedDLNA = dlna
		tv.state = "PLAYING"
		tv.positionSec = 0
		tv.mu.Unlock()
		return nil
	}
	ops.pause = func(ctx context.Context, dev tvbox.CastDevice) error {
		tv := find(dev)
		tv.mu.Lock()
		tv.state = "PAUSED_PLAYBACK"
		tv.mu.Unlock()
		return nil
	}
	ops.resume = func(ctx context.Context, dev tvbox.CastDevice) error {
		tv := find(dev)
		tv.mu.Lock()
		tv.state = "PLAYING"
		tv.mu.Unlock()
		return nil
	}
	ops.stop = func(ctx context.Context, dev tvbox.CastDevice) error {
		tv := find(dev)
		tv.stopCalls.Add(1)
		tv.mu.Lock()
		tv.state = "STOPPED"
		tv.mu.Unlock()
		return nil
	}
	ops.seek = func(ctx context.Context, dev tvbox.CastDevice, pos int) error {
		tv := find(dev)
		tv.mu.Lock()
		tv.positionSec = pos
		tv.seekHistory = append(tv.seekHistory, pos)
		tv.mu.Unlock()
		return nil
	}
	ops.getPosition = func(ctx context.Context, dev tvbox.CastDevice) (tvbox.CastPosition, error) {
		tv := find(dev)
		tv.mu.Lock()
		defer tv.mu.Unlock()
		return tvbox.CastPosition{
			PositionSec: tv.positionSec,
			DurationSec: tv.durationSec,
			TrackURI:    tv.media.URL,
		}, nil
	}
	ops.getTransport = func(ctx context.Context, dev tvbox.CastDevice) (tvbox.CastTransportInfo, error) {
		tv := find(dev)
		tv.mu.Lock()
		defer tv.mu.Unlock()
		return tvbox.CastTransportInfo{State: tv.state, Status: "OK"}, nil
	}
	ops.getVolume = func(ctx context.Context, dev tvbox.CastDevice) (int, error) {
		tv := find(dev)
		tv.mu.Lock()
		defer tv.mu.Unlock()
		return tv.volume, nil
	}
	ops.setVolume = func(ctx context.Context, dev tvbox.CastDevice, v int) error {
		tv := find(dev)
		tv.mu.Lock()
		tv.volume = v
		tv.mu.Unlock()
		return nil
	}
	ops.setMute = func(ctx context.Context, dev tvbox.CastDevice, m bool) error {
		tv := find(dev)
		tv.mu.Lock()
		tv.muted = m
		tv.mu.Unlock()
		return nil
	}

	c.cast.mu.Lock()
	c.cast.ops = ops
	c.cast.mu.Unlock()
}

func castAPI(t *testing.T, c *Core, method, path string, body any, out any) int {
	t.Helper()
	var r io.Reader
	ct := "application/json"
	switch v := body.(type) {
	case nil:
	case []byte:
		r = bytes.NewReader(v)
	default:
		b, err := json.Marshal(v)
		if err != nil {
			t.Fatal(err)
		}
		r = bytes.NewReader(b)
	}
	req, err := http.NewRequest(method, c.Info().APIBaseURL+path, r)
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("Authorization", "Bearer "+c.Info().Token)
	if body != nil {
		req.Header.Set("Content-Type", ct)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if out != nil && resp.StatusCode >= 200 && resp.StatusCode < 300 {
		if err := json.NewDecoder(resp.Body).Decode(out); err != nil {
			t.Fatalf("decode %s %s: %v", method, path, err)
		}
	}
	return resp.StatusCode
}

func startTestCoreForCast(t *testing.T) *Core {
	t.Helper()
	t.Setenv("HOME", t.TempDir())
	t.Setenv("XDG_CONFIG_HOME", t.TempDir())
	t.Setenv("XDG_CACHE_HOME", t.TempDir())
	c, err := Start(t.TempDir(), t.TempDir(), Config{DeviceID: "cast-test", AppVersion: "1.0.2-mobile"})
	if err != nil {
		t.Fatalf("Start: %v", err)
	}
	t.Cleanup(c.Stop)
	return c
}

func tinyLiveFLV() []byte {
	var b bytes.Buffer
	b.Write([]byte{'F', 'L', 'V', 0x01, 0x05, 0x00, 0x00, 0x00, 0x09, 0, 0, 0, 0})
	writeTag := func(tagType byte, ts uint32, data []byte) {
		var hdr [11]byte
		hdr[0] = tagType
		hdr[1], hdr[2], hdr[3] = byte(len(data)>>16), byte(len(data)>>8), byte(len(data))
		hdr[4], hdr[5], hdr[6], hdr[7] = byte(ts>>16), byte(ts>>8), byte(ts), byte(ts>>24)
		b.Write(hdr[:])
		b.Write(data)
		var prev [4]byte
		binary.BigEndian.PutUint32(prev[:], uint32(11+len(data)))
		b.Write(prev[:])
	}
	sps := []byte{0x67, 0x42, 0xe0, 0x1e, 0xda, 0x02, 0x80, 0x2d, 0x8b, 0x11}
	pps := []byte{0x68, 0xce, 0x38, 0x80}
	var avcC bytes.Buffer
	avcC.Write([]byte{0x17, 0x00, 0x00, 0x00, 0x00, 0x01, 0x42, 0xe0, 0x1e, 0xff, 0xe1})
	_ = binary.Write(&avcC, binary.BigEndian, uint16(len(sps)))
	avcC.Write(sps)
	avcC.WriteByte(0x01)
	_ = binary.Write(&avcC, binary.BigEndian, uint16(len(pps)))
	avcC.Write(pps)
	writeTag(9, 0, avcC.Bytes())
	writeTag(8, 0, []byte{0xaf, 0x00, 0x11, 0x90})
	idr := []byte{0x17, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x05, 0x65, 0x88, 0x84, 0x21, 0xa0}
	aac := []byte{0xaf, 0x01, 0x21, 0x10, 0x04, 0x60, 0x8c, 0x1c}
	for ms := uint32(0); ms <= 4000; ms += 1000 {
		writeTag(9, ms, idr)
		writeTag(8, ms, aac)
		writeTag(8, ms+500, aac)
	}
	return b.Bytes()
}

// TestCastAllTenPlatformsEndToEnd verifies every single one of the 10 platforms
// (tvbox, bili, hongguo, renren, youtube, douyin, tiktok, live, ximalaya, fanqie)
// casts end-to-end through the real LAN proxy and serves playable bytes to a TV.
func TestCastAllTenPlatformsEndToEnd(t *testing.T) {
	beforeRoutes := media.LANProxyRouteCount()

	mp4Data := bytes.Repeat([]byte("MP4-VIDEO-BYTES-"), 2048)
	m4aData := bytes.Repeat([]byte("XIMALAYA-M4A-AUDIO-"), 1024)
	flvData := tinyLiveFLV()
	hlsBody := "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nseg0.ts\n#EXT-X-ENDLIST\n"

	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("X-Platform-Token") != "ok" {
			http.Error(w, "missing header", http.StatusForbidden)
			return
		}
		switch r.URL.Path {
		case "/vod.mp4":
			w.Header().Set("Content-Type", "video/mp4")
			http.ServeContent(w, r, "vod.mp4", time.Unix(1700000000, 0), bytes.NewReader(mp4Data))
		case "/vod.m3u8":
			w.Header().Set("Content-Type", "application/vnd.apple.mpegurl")
			_, _ = io.WriteString(w, hlsBody)
		case "/seg0.ts":
			w.Header().Set("Content-Type", "video/mp2t")
			_, _ = io.WriteString(w, "TS-SEGMENT-BYTES")
		case "/live.flv":
			w.Header().Set("Content-Type", "video/x-flv")
			_, _ = w.Write(flvData)
		case "/audio.m4a":
			w.Header().Set("Content-Type", "audio/mp4")
			http.ServeContent(w, r, "audio.m4a", time.Unix(1700000000, 0), bytes.NewReader(m4aData))
		default:
			http.NotFound(w, r)
		}
	}))
	defer upstream.Close()

	c := startTestCoreForCast(t)
	tv := newFakeCoreCastTV("uuid:living-tv", "客厅电视", true)
	attachFakeCastOps(c, 40*time.Millisecond, tv)

	// 1-9: All 9 AV modes through PlaySession + PlayScope.Stream -> CastStart.
	avCases := []struct {
		mode       Mode
		path       string
		vod        bool
		wantKind   string
		wantSuffix string
		wantMarker string
	}{
		{ModeTVBox, "/vod.m3u8", true, "video", ".m3u8", "#EXTM3U"},
		{ModeBili, "/vod.mp4", true, "video", ".mp4", "MP4-VIDEO-BYTES-"},
		{ModeHongguo, "/vod.mp4", true, "video", ".mp4", "MP4-VIDEO-BYTES-"},
		{ModeRenren, "/vod.m3u8", true, "video", ".m3u8", "#EXTM3U"},
		{ModeYouTube, "/vod.m3u8", true, "video", ".m3u8", "#EXTM3U"},
		{ModeDouyin, "/vod.mp4", true, "video", ".mp4", "MP4-VIDEO-BYTES-"},
		{ModeTikTok, "/vod.mp4", true, "video", ".mp4", "MP4-VIDEO-BYTES-"},
		{ModeLive, "/live.flv", false, "video", ".m3u8", "#EXTM3U"}, // HTTP-FLV live auto-transmuxed to HLS!
		{ModeXimalaya, "/audio.m4a", true, "audio", ".m4a", "XIMALAYA-M4A-AUDIO-"},
	}

	for _, tc := range avCases {
		t.Run(string(tc.mode), func(t *testing.T) {
			scope := newScope(c.env)
			opts := media.StreamOptions{Headers: map[string]string{"X-Platform-Token": "ok"}}
			localURL, err := scope.Stream(context.Background(), upstream.URL+tc.path, opts, tc.vod)
			if err != nil {
				scope.release()
				t.Fatalf("scope.Stream(%s): %v", tc.mode, err)
			}
			sess := PlaySession{
				SessionID:   scope.id,
				Source:      tc.mode,
				ID:          "item-" + string(tc.mode),
				Title:       string(tc.mode) + " 投屏验证",
				StreamURL:   localURL,
				DurationSec: 300,
				IsLive:      !tc.vod,
			}
			spec, _ := scope.streamSpecFor(localURL)
			c.recordSessionSpec(sess, spec)
			c.addSession(scope)

			var status CastStatus
			st := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{
				Device:    tv.dev,
				SessionID: sess.SessionID,
			}, &status)
			if st != http.StatusOK || !status.Active || status.MediaKind != tc.wantKind {
				t.Fatalf("cast start %s: http=%d status=%+v", tc.mode, st, status)
			}
			tv.mu.Lock()
			gotURL := tv.media.URL
			gotKind := tv.media.MediaKind
			gotBody := string(tv.fetchedBytes)
			gotDLNA := tv.fetchedDLNA
			tv.mu.Unlock()

			if !strings.HasSuffix(gotURL, tc.wantSuffix) {
				t.Fatalf("%s: TV URL = %q, want suffix %q", tc.mode, gotURL, tc.wantSuffix)
			}
			if gotKind != tc.wantKind {
				t.Fatalf("%s: TV MediaKind = %q, want %q", tc.mode, gotKind, tc.wantKind)
			}
			if !strings.Contains(gotBody, tc.wantMarker) {
				t.Fatalf("%s: TV did not receive expected media marker %q (got %d bytes)", tc.mode, tc.wantMarker, len(gotBody))
			}
			if gotDLNA != "Streaming" {
				t.Fatalf("%s: transferMode.dlna.org = %q, want Streaming", tc.mode, gotDLNA)
			}
		})
	}

	// 10a: Fanqie Novel TTS audio cast (WAV asset).
	t.Run("fanqie_tts_audio", func(t *testing.T) {
		wavBytes := append([]byte("RIFF\x24\x00\x00\x00WAVEfmt "), bytes.Repeat([]byte("TTS"), 512)...)
		req, _ := http.NewRequest(http.MethodPost, c.Info().APIBaseURL+"/api/v1/cast/asset", bytes.NewReader(wavBytes))
		req.Header.Set("Authorization", "Bearer "+c.Info().Token)
		req.Header.Set("Content-Type", "audio/wav")
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		var asset CastAssetResponse
		_ = json.NewDecoder(resp.Body).Decode(&asset)
		resp.Body.Close()
		if resp.StatusCode != http.StatusOK || asset.AssetID == "" {
			t.Fatalf("upload wav asset failed: status=%d id=%q", resp.StatusCode, asset.AssetID)
		}

		var status CastStatus
		st := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{
			Device:  tv.dev,
			AssetID: asset.AssetID,
			Source:  ModeFanqie,
			Title:   "番茄小说 · 第1章 语音听书",
		}, &status)
		if st != http.StatusOK || !status.Active || status.MediaKind != "audio" {
			t.Fatalf("fanqie TTS cast failed: http=%d status=%+v", st, status)
		}
		tv.mu.Lock()
		gotBody := tv.fetchedBytes
		gotKind := tv.media.MediaKind
		tv.mu.Unlock()
		if gotKind != "audio" || !bytes.Equal(gotBody, wavBytes) {
			t.Fatalf("fanqie TTS mismatch: kind=%q bytes=%d", gotKind, len(gotBody))
		}
	})

	// 10b: Fanqie Novel rendered big-screen page image cast (JPEG asset).
	t.Run("fanqie_page_image", func(t *testing.T) {
		jpgBytes := append([]byte{0xFF, 0xD8, 0xFF, 0xE0}, bytes.Repeat([]byte("PAGE"), 512)...)
		req, _ := http.NewRequest(http.MethodPost, c.Info().APIBaseURL+"/api/v1/cast/asset", bytes.NewReader(jpgBytes))
		req.Header.Set("Authorization", "Bearer "+c.Info().Token)
		req.Header.Set("Content-Type", "image/jpeg")
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		var asset CastAssetResponse
		_ = json.NewDecoder(resp.Body).Decode(&asset)
		resp.Body.Close()
		if resp.StatusCode != http.StatusOK || asset.AssetID == "" {
			t.Fatalf("upload jpg asset failed: status=%d", resp.StatusCode)
		}

		var status CastStatus
		st := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{
			Device:  tv.dev,
			AssetID: asset.AssetID,
			Source:  ModeFanqie,
			Title:   "番茄小说 · 第1章 第1页",
		}, &status)
		if st != http.StatusOK || !status.Active || status.MediaKind != "image" {
			t.Fatalf("fanqie image cast failed: http=%d status=%+v", st, status)
		}
		tv.mu.Lock()
		gotBody := tv.fetchedBytes
		gotDLNA := tv.fetchedDLNA
		tv.mu.Unlock()
		if !bytes.Equal(gotBody, jpgBytes) || gotDLNA != "Interactive" {
			t.Fatalf("fanqie image mismatch: bytes=%d dlna=%q", len(gotBody), gotDLNA)
		}
	})

	// Stop cleans up all LAN proxy routes!
	var stopped CastStatus
	castAPI(t, c, http.MethodPost, "/api/v1/cast/stop", nil, &stopped)
	if stopped.Active {
		t.Fatal("expected inactive after stop")
	}
	if after := media.LANProxyRouteCount(); after != beforeRoutes {
		t.Fatalf("LAN routes leaked after 10-platform suite: before=%d after=%d", beforeRoutes, after)
	}
}

// TestCastSurvivesLocalSessionEvictionAndTrimMemory proves that casting survives:
//   - switching apps (Core.Trim / Android onTrimMemory)
//   - browsing 10+ other videos past keepSessions=3 (local session eviction)
func TestCastSurvivesLocalSessionEvictionAndTrimMemory(t *testing.T) {
	movie := bytes.Repeat([]byte("BACKGROUND-SURVIVAL-MOVIE-"), 4096)
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "video/mp4")
		http.ServeContent(w, r, "film.mp4", time.Unix(1700000000, 0), bytes.NewReader(movie))
	}))
	defer upstream.Close()

	c := startTestCoreForCast(t)
	tv := newFakeCoreCastTV("uuid:tv-bg", "客厅大电视", true)
	attachFakeCastOps(c, 50*time.Millisecond, tv)

	// Start session #1 and cast it.
	scope1 := newScope(c.env)
	u1, err := scope1.Stream(context.Background(), upstream.URL+"/film.mp4", media.StreamOptions{}, true)
	if err != nil {
		t.Fatal(err)
	}
	spec1, _ := scope1.streamSpecFor(u1)
	c.recordSessionSpec(PlaySession{SessionID: scope1.id, Source: ModeTVBox, Title: "长电影", StreamURL: u1}, spec1)
	c.addSession(scope1)

	var status CastStatus
	if st := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{Device: tv.dev, SessionID: scope1.id}, &status); st != http.StatusOK {
		t.Fatalf("start cast http=%d", st)
	}

	// Evict session #1 from Core.sessions by opening 10 newer local sessions!
	for i := range 10 {
		sc := newScope(c.env)
		lu, err := sc.Stream(context.Background(), upstream.URL+"/film.mp4", media.StreamOptions{}, true)
		if err != nil {
			t.Fatal(err)
		}
		sp, _ := sc.streamSpecFor(lu)
		c.recordSessionSpec(PlaySession{SessionID: sc.id, Source: ModeDouyin, Title: fmt.Sprintf("短视频%d", i), StreamURL: lu}, sp)
		c.addSession(sc)
	}

	// Trigger aggressive Android onTrimMemory (TRIM_MEMORY_COMPLETE = 80).
	c.Trim(80)

	// Local loopback URL of session #1 should be evicted (404),
	// while the TV's LAN cast stream MUST STILL be 200 OK with exact bytes!
	if resp, err := http.Get(u1); err == nil {
		resp.Body.Close()
		if resp.StatusCode != http.StatusNotFound {
			t.Fatalf("expected local session #1 to be evicted, got %d", resp.StatusCode)
		}
	}

	tvResp, err := http.Get(status.MediaURL)
	if err != nil {
		t.Fatalf("TV LAN stream died after eviction/Trim: %v", err)
	}
	got, _ := io.ReadAll(tvResp.Body)
	tvResp.Body.Close()
	if tvResp.StatusCode != http.StatusOK || !bytes.Equal(got, movie) {
		t.Fatalf("TV LAN stream corrupted after background eviction: status=%d len=%d", tvResp.StatusCode, len(got))
	}
}

func TestCastAutoResumeSeekAndEndDetectionAndEvents(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "video/mp4")
		http.ServeContent(w, r, "ep.mp4", time.Unix(1700000000, 0), bytes.NewReader(bytes.Repeat([]byte("E"), 4096)))
	}))
	defer upstream.Close()

	c := startTestCoreForCast(t)
	tv := newFakeCoreCastTV("uuid:tv-ctrl", "影音室电视", true)
	attachFakeCastOps(c, 25*time.Millisecond, tv)

	// Connect WS /api/v1/events to verify cast.state pushes.
	wsURL := strings.Replace(c.Info().APIBaseURL, "http://", "ws://", 1) + "/api/v1/events?token=" + c.Info().Token
	wsCtx, wsCancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer wsCancel()
	wsConn, _, err := websocket.Dial(wsCtx, wsURL, nil)
	if err != nil {
		t.Fatalf("dial events ws: %v", err)
	}
	defer wsConn.Close(websocket.StatusNormalClosure, "")

	eventsCh := make(chan CastStatus, 64)
	go func() {
		for {
			var ev struct {
				Type    string          `json:"type"`
				Payload json.RawMessage `json:"payload"`
			}
			if err := wsjson.Read(wsCtx, wsConn, &ev); err != nil {
				return
			}
			if ev.Type == castStateEvent {
				var st CastStatus
				if json.Unmarshal(ev.Payload, &st) == nil {
					eventsCh <- st
				}
			}
		}
	}()

	var started CastStatus
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{
		Device:      tv.dev,
		MediaURL:    upstream.URL + "/ep.mp4",
		Title:       "断点续投测试",
		PositionSec: 325,
	}, &started); code != http.StatusOK {
		t.Fatalf("start cast http=%d", code)
	}

	// Wait for poller to auto-seek to 325s!
	deadline := time.Now().Add(2 * time.Second)
	for time.Now().Before(deadline) {
		tv.mu.Lock()
		seeks := append([]int(nil), tv.seekHistory...)
		tv.mu.Unlock()
		if len(seeks) > 0 && seeks[0] == 325 {
			break
		}
		time.Sleep(15 * time.Millisecond)
	}
	tv.mu.Lock()
	if len(tv.seekHistory) == 0 || tv.seekHistory[0] != 325 {
		t.Fatalf("expected auto-resume seek to 325s, got %v", tv.seekHistory)
	}
	tv.mu.Unlock()

	// Exercise all remote controls.
	var st CastStatus
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/control", CastControlRequest{Action: "pause"}, &st); code != http.StatusOK || st.TransportState != "PAUSED_PLAYBACK" {
		t.Fatalf("pause failed: %d %+v", code, st)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/control", CastControlRequest{Action: "resume"}, &st); code != http.StatusOK || st.TransportState != "PLAYING" {
		t.Fatalf("resume failed: %d %+v", code, st)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/control", CastControlRequest{Action: "seek", PositionSec: 600}, &st); code != http.StatusOK || st.PositionSec != 600 {
		t.Fatalf("seek failed: %d %+v", code, st)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/control", CastControlRequest{Action: "volume", Volume: 72}, &st); code != http.StatusOK || st.Volume != 72 {
		t.Fatalf("volume failed: %d %+v", code, st)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/control", CastControlRequest{Action: "mute", Muted: true}, &st); code != http.StatusOK || !st.Muted {
		t.Fatalf("mute failed: %d %+v", code, st)
	}

	// Simulate TV reaching end of video (STOPPED) -> poller must emit Ended=true!
	tv.mu.Lock()
	tv.state = "STOPPED"
	tv.mu.Unlock()

	sawEnded := false
	endWait := time.After(2 * time.Second)
	for !sawEnded {
		select {
		case ev := <-eventsCh:
			if ev.Ended {
				sawEnded = true
			}
		case <-endWait:
			t.Fatal("timed out waiting for cast.state event with ended=true")
		}
	}

	// Stop releases LAN proxy immediately.
	castAPI(t, c, http.MethodPost, "/api/v1/cast/stop", nil, &st)
	if resp, err := http.Get(started.MediaURL); err == nil {
		resp.Body.Close()
		if resp.StatusCode != http.StatusNotFound {
			t.Fatalf("expected 404 after cast stop, got %d", resp.StatusCode)
		}
	}
}

func TestCastRecentDevicePersistenceAndFallbackDiscovery(t *testing.T) {
	dataDir := t.TempDir()
	cacheDir := t.TempDir()
	t.Setenv("HOME", dataDir)
	t.Setenv("XDG_CONFIG_HOME", dataDir)
	t.Setenv("XDG_CACHE_HOME", cacheDir)

	tv := newFakeCoreCastTV("uuid:remembered-tv", "书房投影", false)

	// First run: probe device -> persisted to cast-devices.json.
	c1, err := Start(dataDir, cacheDir, Config{DeviceID: "p1", AppVersion: "1.0.2-mobile"})
	if err != nil {
		t.Fatal(err)
	}
	attachFakeCastOps(c1, 50*time.Millisecond, tv)
	var probed tvbox.CastDevice
	if code := castAPI(t, c1, http.MethodPost, "/api/v1/cast/probe", CastProbeRequest{Location: tv.dev.Location}, &probed); code != http.StatusOK || probed.ID != tv.dev.ID {
		t.Fatalf("probe failed: code=%d dev=%+v", code, probed)
	}
	c1.Stop()

	// Second run: SSDP returns empty (simulating multicast drop), but direct probe of remembered TV finds it!
	c2, err := Start(dataDir, cacheDir, Config{DeviceID: "p1", AppVersion: "1.0.2-mobile"})
	if err != nil {
		t.Fatal(err)
	}
	defer c2.Stop()
	attachFakeCastOps(c2, 50*time.Millisecond, tv)
	c2.cast.mu.Lock()
	c2.cast.ops.discover = func(ctx context.Context, localIP string) ([]tvbox.CastDevice, error) {
		return []tvbox.CastDevice{}, nil
	}
	c2.cast.mu.Unlock()

	var disc struct {
		Devices []tvbox.CastDevice `json:"devices"`
	}
	if code := castAPI(t, c2, http.MethodGet, "/api/v1/cast/devices", nil, &disc); code != http.StatusOK {
		t.Fatalf("discover http=%d", code)
	}
	if len(disc.Devices) != 1 || disc.Devices[0].ID != tv.dev.ID {
		t.Fatalf("expected remembered TV fallback, got %+v", disc.Devices)
	}
}

// TestCastBruteForceChaosStressZeroLeaks hammers every cast endpoint concurrently
// from 32 goroutines across 3 TVs (including a flaky TV with 35% errors + latency)
// and proves zero panics, zero data races, zero LAN route leaks, and zero asset leaks.
func TestCastBruteForceChaosStressZeroLeaks(t *testing.T) {
	beforeRoutes := media.LANProxyRouteCount()

	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "video/mp4")
		http.ServeContent(w, r, "chaos.mp4", time.Unix(1700000000, 0), bytes.NewReader(bytes.Repeat([]byte("CHAOS"), 1024)))
	}))
	defer upstream.Close()

	c := startTestCoreForCast(t)
	tv1 := newFakeCoreCastTV("uuid:chaos-1", "电视A", true)
	tv2 := newFakeCoreCastTV("uuid:chaos-2", "电视B", true)
	tv2.failRate = 0.35
	tv2.delay = 8 * time.Millisecond
	tv3 := newFakeCoreCastTV("uuid:chaos-3", "电视C", false)
	tv3.delay = 5 * time.Millisecond
	attachFakeCastOps(c, 15*time.Millisecond, tv1, tv2, tv3)
	tvs := []*fakeCoreCastTV{tv1, tv2, tv3}

	// Pre-register 4 sessions across different modes.
	var sessIDs []string
	for i, m := range []Mode{ModeTVBox, ModeBili, ModeDouyin, ModeXimalaya} {
		sc := newScope(c.env)
		lu, err := sc.Stream(context.Background(), upstream.URL+"/chaos.mp4", media.StreamOptions{}, true)
		if err != nil {
			t.Fatal(err)
		}
		sp, _ := sc.streamSpecFor(lu)
		c.recordSessionSpec(PlaySession{SessionID: sc.id, Source: m, Title: fmt.Sprintf("Chaos-%d", i), StreamURL: lu}, sp)
		c.addSession(sc)
		sessIDs = append(sessIDs, sc.id)
	}

	const workers = 32
	const opsPerWorker = 16
	var wg sync.WaitGroup
	for w := range workers {
		wg.Add(1)
		go func(id int) {
			defer wg.Done()
			r := rand.New(rand.NewSource(int64(id*31 + 17)))
			for range opsPerWorker {
				switch r.Intn(9) {
				case 0, 1, 2:
					tv := tvs[r.Intn(len(tvs))]
					sid := sessIDs[r.Intn(len(sessIDs))]
					castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{
						Device:      tv.dev,
						SessionID:   sid,
						PositionSec: r.Intn(120),
					}, nil)
				case 3:
					// Upload asset and cast it immediately.
					req, _ := http.NewRequest(http.MethodPost, c.Info().APIBaseURL+"/api/v1/cast/asset", bytes.NewReader([]byte("RIFF0000WAVEfmt data")))
					req.Header.Set("Authorization", "Bearer "+c.Info().Token)
					req.Header.Set("Content-Type", "audio/wav")
					if resp, err := http.DefaultClient.Do(req); err == nil {
						var ar CastAssetResponse
						_ = json.NewDecoder(resp.Body).Decode(&ar)
						resp.Body.Close()
						if ar.AssetID != "" {
							tv := tvs[r.Intn(len(tvs))]
							castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{
								Device:  tv.dev,
								AssetID: ar.AssetID,
								Source:  ModeFanqie,
								Title:   "番茄章节",
							}, nil)
						}
					}
				case 4:
					actions := []string{"pause", "resume", "seek", "volume", "mute"}
					castAPI(t, c, http.MethodPost, "/api/v1/cast/control", CastControlRequest{
						Action:      actions[r.Intn(len(actions))],
						PositionSec: r.Intn(600),
						Volume:      r.Intn(101),
						Muted:       r.Intn(2) == 0,
					}, nil)
				case 5:
					var st CastStatus
					castAPI(t, c, http.MethodGet, "/api/v1/cast/status", nil, &st)
				case 6:
					castAPI(t, c, http.MethodPost, "/api/v1/cast/stop", nil, nil)
				case 7:
					castAPI(t, c, http.MethodGet, "/api/v1/cast/devices", nil, nil)
				case 8:
					c.Trim(40)
				}
			}
		}(w)
	}
	wg.Wait()

	// Final stop must leave zero leaked routes, zero leaked assets, and inactive status!
	var final CastStatus
	castAPI(t, c, http.MethodPost, "/api/v1/cast/stop", nil, &final)
	if final.Active {
		t.Fatalf("expected inactive after final stop, got %+v", final)
	}
	if got := c.cast.AssetCount(); got != 0 {
		t.Fatalf("leaked cast assets: %d", got)
	}
	if after := media.LANProxyRouteCount(); after != beforeRoutes {
		t.Fatalf("LAN proxy leaked routes after chaos storm: before=%d after=%d", beforeRoutes, after)
	}
}

// TestCastTransientTVGlitchKeepsProxyAliveAndRecovers verifies that brief Wi-Fi
// or TV SOAP poll timeouts do NOT prematurely destroy the LAN media stream, and
// that the session recovers cleanly once the TV responds again.
func TestCastTransientTVGlitchKeepsProxyAliveAndRecovers(t *testing.T) {
	movie := bytes.Repeat([]byte("KEEP-ALIVE-STREAM-"), 1024)
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "video/mp4")
		http.ServeContent(w, r, "keep.mp4", time.Unix(1700000000, 0), bytes.NewReader(movie))
	}))
	defer upstream.Close()

	c := startTestCoreForCast(t)
	tv := newFakeCoreCastTV("uuid:glitch-tv", "客厅电视", true)
	attachFakeCastOps(c, 15*time.Millisecond, tv)

	var glitch atomic.Bool
	c.cast.mu.Lock()
	origTransport := c.cast.ops.getTransport
	origPos := c.cast.ops.getPosition
	c.cast.ops.getTransport = func(ctx context.Context, dev tvbox.CastDevice) (tvbox.CastTransportInfo, error) {
		if glitch.Load() {
			return tvbox.CastTransportInfo{}, errors.New("wifi hiccup")
		}
		return origTransport(ctx, dev)
	}
	c.cast.ops.getPosition = func(ctx context.Context, dev tvbox.CastDevice) (tvbox.CastPosition, error) {
		if glitch.Load() {
			return tvbox.CastPosition{}, errors.New("wifi hiccup")
		}
		return origPos(ctx, dev)
	}
	c.cast.mu.Unlock()

	var started CastStatus
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{
		Device:   tv.dev,
		MediaURL: upstream.URL + "/keep.mp4",
		Title:    "弱网保活测试",
	}, &started); code != http.StatusOK {
		t.Fatalf("start cast http=%d", code)
	}

	// Simulate 6+ consecutive poll timeouts.
	glitch.Store(true)
	deadline := time.Now().Add(2 * time.Second)
	for time.Now().Before(deadline) {
		if c.cast.Status().Error != "" {
			break
		}
		time.Sleep(15 * time.Millisecond)
	}
	st := c.cast.Status()
	if !st.Active || st.Error == "" {
		t.Fatalf("expected active session with soft warning during TV glitch, got %+v", st)
	}
	// LAN stream MUST still be 200 OK during glitch!
	resp, err := http.Get(started.MediaURL)
	if err != nil {
		t.Fatalf("LAN stream died during transient TV poll glitch: %v", err)
	}
	got, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !bytes.Equal(got, movie) {
		t.Fatalf("LAN stream corrupted during glitch: %d len=%d", resp.StatusCode, len(got))
	}

	// Recover TV -> warning must clear automatically!
	glitch.Store(false)
	deadline = time.Now().Add(2 * time.Second)
	for time.Now().Before(deadline) {
		if c.cast.Status().Error == "" {
			break
		}
		time.Sleep(15 * time.Millisecond)
	}
	if st := c.cast.Status(); !st.Active || st.Error != "" {
		t.Fatalf("expected clean recovery after glitch, got %+v", st)
	}
}

// TestCastAdversarialInputsAndMidFlightCoreShutdown verifies strict validation
// on malformed/unauthorized API requests and deadlock-free Core.Stop while casting.
func TestCastAdversarialInputsAndMidFlightCoreShutdown(t *testing.T) {
	beforeRoutes := media.LANProxyRouteCount()

	c := startTestCoreForCast(t)
	tv := newFakeCoreCastTV("uuid:adv-tv", "TV", false)
	attachFakeCastOps(c, 20*time.Millisecond, tv)

	// 1. Unauthorized call rejected with 401.
	resp, err := http.Get(c.Info().APIBaseURL + "/api/v1/cast/status")
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("unauthenticated status = %d, want 401", resp.StatusCode)
	}

	// 2. Bad start/control/probe/asset inputs rejected with 4xx without crashing.
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{}, nil); code != http.StatusBadRequest {
		t.Fatalf("empty start = %d, want 400", code)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{Device: tv.dev}, nil); code != http.StatusBadRequest {
		t.Fatalf("missing media start = %d, want 400", code)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{Device: tv.dev, SessionID: "nonexistent"}, nil); code != http.StatusNotFound {
		t.Fatalf("missing session start = %d, want 404", code)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{Device: tv.dev, AssetID: "missing-asset"}, nil); code != http.StatusNotFound {
		t.Fatalf("missing asset start = %d, want 404", code)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{Device: tv.dev, MediaURL: "file:///etc/passwd"}, nil); code != http.StatusBadRequest {
		t.Fatalf("file:// scheme start = %d, want 400", code)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/control", CastControlRequest{Action: "pause"}, nil); code != http.StatusBadRequest {
		t.Fatalf("control while inactive = %d, want 400", code)
	}
	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/probe", CastProbeRequest{Location: ""}, nil); code != http.StatusBadRequest {
		t.Fatalf("empty probe = %d, want 400", code)
	}
	reqBadAsset, _ := http.NewRequest(http.MethodPost, c.Info().APIBaseURL+"/api/v1/cast/asset", strings.NewReader("<html>not media</html>"))
	reqBadAsset.Header.Set("Authorization", "Bearer "+c.Info().Token)
	reqBadAsset.Header.Set("Content-Type", "text/html")
	rBad, err := http.DefaultClient.Do(reqBadAsset)
	if err != nil {
		t.Fatal(err)
	}
	rBad.Body.Close()
	if rBad.StatusCode != http.StatusBadRequest {
		t.Fatalf("html asset upload = %d, want 400", rBad.StatusCode)
	}

	// 3. Start an active cast, then immediately call Core.Stop() -> zero deadlocks, zero leaked routes!
	reqAsset, _ := http.NewRequest(http.MethodPost, c.Info().APIBaseURL+"/api/v1/cast/asset", bytes.NewReader([]byte("RIFF0000WAVEfmt ")))
	reqAsset.Header.Set("Authorization", "Bearer "+c.Info().Token)
	reqAsset.Header.Set("Content-Type", "audio/wav")
	rOk, err := http.DefaultClient.Do(reqAsset)
	if err != nil {
		t.Fatal(err)
	}
	var ar CastAssetResponse
	_ = json.NewDecoder(rOk.Body).Decode(&ar)
	rOk.Body.Close()

	if code := castAPI(t, c, http.MethodPost, "/api/v1/cast/start", CastStartRequest{Device: tv.dev, AssetID: ar.AssetID, Title: "shutdown"}, nil); code != http.StatusOK {
		t.Fatalf("start before shutdown = %d", code)
	}

	done := make(chan struct{})
	go func() {
		c.Stop()
		close(done)
	}()
	select {
	case <-done:
	case <-time.After(4 * time.Second):
		t.Fatal("Core.Stop() deadlocked while cast session was active")
	}
	if after := media.LANProxyRouteCount(); after != beforeRoutes {
		t.Fatalf("LAN route leaked after Core.Stop: before=%d after=%d", beforeRoutes, after)
	}
}
