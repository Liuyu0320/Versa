package media

import (
	"bytes"
	"context"
	"crypto/aes"
	"crypto/cipher"
	"encoding/binary"
	"fmt"
	"io"
	"math/rand"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"
)

func TestResolveLANIPDefeatsVPNAndTUN(t *testing.T) {
	if ip, err := resolveLANIP("127.0.0.1:49152", "192.168.1.50"); err != nil || ip != "127.0.0.1" {
		t.Fatalf("loopback target = %q, %v; want 127.0.0.1", ip, err)
	}
	if _, err := resolveLANIP("[::1]", "192.168.1.50"); err == nil {
		t.Fatal("expected IPv6-only target to fail")
	}
	// Rejects TUN benchmark & CGNAT hints when parsing private hints.
	for _, bad := range []string{"198.18.0.1", "100.64.0.5", "127.0.0.1", "8.8.8.8", "not-an-ip", ""} {
		if _, ok := parseValidPrivateIPv4(bad); ok {
			t.Errorf("parseValidPrivateIPv4(%q) = true, want false", bad)
		}
	}
	if a, ok := parseValidPrivateIPv4("192.168.31.42"); !ok || a.String() != "192.168.31.42" {
		t.Fatalf("parseValidPrivateIPv4(192.168.31.42) = %v, %v", a, ok)
	}
	// Same /24 hint wins over mismatched subnet route when targeting TV on 192.168.250.99.
	ip, err := resolveLANIP("192.168.250.99:49152", "192.168.250.10")
	if err != nil {
		t.Fatalf("resolveLANIP with matching /24 hint: %v", err)
	}
	if ip != "192.168.250.10" {
		t.Fatalf("resolveLANIP = %q, want 192.168.250.10", ip)
	}
}

func TestExposeCastProxyVODProgressiveHeadersRangeAndDLNA(t *testing.T) {
	payload := bytes.Repeat([]byte("VERSA-MP4-CAST-BLOCK-"), 20000) // ~420 KiB
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Referer") != "https://video.example/" || r.Header.Get("Cookie") != "sid=secret" {
			http.Error(w, "unauthorized", http.StatusForbidden)
			return
		}
		w.Header().Set("Content-Type", "video/mp4")
		http.ServeContent(w, r, "movie.mp4", time.Unix(1700000000, 0), bytes.NewReader(payload))
	}))
	defer srv.Close()

	u, release, err := ExposeCastProxy(context.Background(), srv.URL+"/movie.mp4", StreamOptions{
		Headers: map[string]string{
			"Referer": "https://video.example/",
			"Cookie":  "sid=secret",
		},
	}, true, "127.0.0.1:49152", "")
	if err != nil {
		t.Fatalf("ExposeCastProxy VOD: %v", err)
	}

	// 1. HEAD request returns DLNA headers + Content-Length + Accept-Ranges.
	headReq, _ := http.NewRequest(http.MethodHead, u, nil)
	headReq.Header.Set("getcontentFeatures.dlna.org", "1")
	headResp, err := http.DefaultClient.Do(headReq)
	if err != nil {
		t.Fatal(err)
	}
	headResp.Body.Close()
	if headResp.StatusCode != http.StatusOK {
		t.Fatalf("HEAD status = %d", headResp.StatusCode)
	}
	if got := headResp.Header.Get("transferMode.dlna.org"); got != "Streaming" {
		t.Fatalf("transferMode.dlna.org = %q, want Streaming", got)
	}
	if !strings.Contains(headResp.Header.Get("contentFeatures.dlna.org"), "DLNA.ORG_OP=01") {
		t.Fatalf("contentFeatures.dlna.org = %q, want OP=01 for seekable VOD", headResp.Header.Get("contentFeatures.dlna.org"))
	}

	// 2. Random Range reads across head cache and uncached tail return byte-exact data.
	ranges := [][2]int{{0, 1023}, {10000, 18191}, {300000, 350000}, {len(payload) - 512, len(payload) - 1}}
	for _, rg := range ranges {
		req, _ := http.NewRequest(http.MethodGet, u, nil)
		req.Header.Set("Range", fmt.Sprintf("bytes=%d-%d", rg[0], rg[1]))
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatalf("range %v: %v", rg, err)
		}
		got, _ := io.ReadAll(resp.Body)
		resp.Body.Close()
		if resp.StatusCode != http.StatusPartialContent {
			t.Fatalf("range %v status = %d", rg, resp.StatusCode)
		}
		if !bytes.Equal(got, payload[rg[0]:rg[1]+1]) {
			t.Fatalf("range %v byte mismatch (len=%d)", rg, len(got))
		}
	}

	// 3. After release, LAN route immediately returns 404.
	release()
	resp, err := http.Get(u)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusNotFound {
		t.Fatalf("after release status = %d, want 404", resp.StatusCode)
	}
}

func TestExposeCastProxyLiveFLVTransmuxedToHLS(t *testing.T) {
	// Build a minimal valid H.264+AAC FLV stream (same helper pattern as flv_test.go).
	flvBytes := buildMinimalLiveFLVStream()
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Referer") != "https://live.example/" {
			http.Error(w, "forbidden", http.StatusForbidden)
			return
		}
		w.Header().Set("Content-Type", "video/x-flv")
		w.WriteHeader(http.StatusOK)
		fl, _ := w.(http.Flusher)
		_, _ = w.Write(flvBytes)
		if fl != nil {
			fl.Flush()
		}
	}))
	defer srv.Close()

	u, release, err := ExposeCastProxy(context.Background(), srv.URL+"/room/1001.flv", StreamOptions{
		Headers: map[string]string{"Referer": "https://live.example/"},
	}, false, "127.0.0.1:49152", "")
	if err != nil {
		t.Fatalf("ExposeCastProxy live FLV: %v", err)
	}
	defer release()

	if !strings.HasSuffix(u, "/stream.m3u8") {
		t.Fatalf("live FLV cast URL = %q, want transmuxed /stream.m3u8", u)
	}
	resp, err := http.Get(u)
	if err != nil {
		t.Fatal(err)
	}
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("live HLS status = %d body=%s", resp.StatusCode, body)
	}
	if !strings.Contains(string(body), "#EXTM3U") {
		t.Fatalf("expected #EXTM3U playlist, got:\n%s", body)
	}
	if !strings.Contains(resp.Header.Get("contentFeatures.dlna.org"), "DLNA.ORG_OP=00") {
		t.Fatalf("live contentFeatures = %q, want OP=00", resp.Header.Get("contentFeatures.dlna.org"))
	}
}

// buildMinimalLiveFLVStream constructs a tiny valid FLV with AVC+AAC sequence
// headers and 3 seconds of keyframes so newFLVPlan produces at least 2 HLS segments.
func buildMinimalLiveFLVStream() []byte {
	var b bytes.Buffer
	b.Write([]byte{'F', 'L', 'V', 0x01, 0x05, 0x00, 0x00, 0x00, 0x09})
	writePrev := func(n int) {
		var p [4]byte
		binary.BigEndian.PutUint32(p[:], uint32(n))
		b.Write(p[:])
	}
	writePrev(0)
	writeTag := func(tagType byte, ts uint32, data []byte) {
		var hdr [11]byte
		hdr[0] = tagType
		hdr[1] = byte(len(data) >> 16)
		hdr[2] = byte(len(data) >> 8)
		hdr[3] = byte(len(data))
		hdr[4] = byte(ts >> 16)
		hdr[5] = byte(ts >> 8)
		hdr[6] = byte(ts)
		hdr[7] = byte(ts >> 24)
		b.Write(hdr[:])
		b.Write(data)
		writePrev(11 + len(data))
	}

	// Minimal SPS + PPS inside AVCDecoderConfigurationRecord.
	sps := []byte{0x67, 0x42, 0xe0, 0x1e, 0xda, 0x02, 0x80, 0x2d, 0x8b, 0x11}
	pps := []byte{0x68, 0xce, 0x38, 0x80}
	var avcC bytes.Buffer
	avcC.Write([]byte{0x17, 0x00, 0x00, 0x00, 0x00}) // keyframe AVC seq header
	avcC.Write([]byte{0x01, 0x42, 0xe0, 0x1e, 0xff, 0xe1})
	_ = binary.Write(&avcC, binary.BigEndian, uint16(len(sps)))
	avcC.Write(sps)
	avcC.WriteByte(0x01)
	_ = binary.Write(&avcC, binary.BigEndian, uint16(len(pps)))
	avcC.Write(pps)
	writeTag(9, 0, avcC.Bytes())

	// Minimal AAC-LC 48kHz stereo AudioSpecificConfig (0x11 0x90).
	writeTag(8, 0, []byte{0xaf, 0x00, 0x11, 0x90})

	// Minimal IDR NALU payload.
	idr := []byte{0x17, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x05, 0x65, 0x88, 0x84, 0x21, 0xa0}
	aacFrame := []byte{0xaf, 0x01, 0x21, 0x10, 0x04, 0x60, 0x8c, 0x1c}

	// Emit keyframes every 1000ms for 4 seconds so flvPlan seals multiple segments.
	for ms := uint32(0); ms <= 4000; ms += 1000 {
		writeTag(9, ms, idr)
		writeTag(8, ms, aacFrame)
		writeTag(8, ms+250, aacFrame)
		writeTag(8, ms+500, aacFrame)
	}
	return b.Bytes()
}

func TestExposeCastProxyCENCTransparentDecryption(t *testing.T) {
	// Verify Hongguo AES-128-CTR (CENC) encrypted MP4 is served decrypted over LAN proxy.
	key := []byte("0123456789abcdef")
	plainSample := []byte("HONGGUO-DECRYPTED-VIDEO-SAMPLE-1234567890ABCDEF")
	iv := []byte{0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88}

	encSample := make([]byte, len(plainSample))
	block, _ := aes.NewCipher(key)
	var ctrIV [16]byte
	copy(ctrIV[:8], iv)
	cipher.NewCTR(block, ctrIV[:]).XORKeyStream(encSample, plainSample)

	mp4 := buildMinimalCENCMP4(t, encSample, iv)
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "video/mp4")
		http.ServeContent(w, r, "drama.mp4", time.Unix(1700000000, 0), bytes.NewReader(mp4))
	}))
	defer srv.Close()

	u, release, err := ExposeCastProxy(context.Background(), srv.URL+"/drama.mp4", StreamOptions{
		DecryptKey: key,
	}, true, "127.0.0.1:49152", "")
	if err != nil {
		t.Fatalf("ExposeCastProxy CENC: %v", err)
	}
	defer release()

	resp, err := http.Get(u)
	if err != nil {
		t.Fatal(err)
	}
	got, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("CENC LAN status = %d", resp.StatusCode)
	}
	if !bytes.Contains(got, plainSample) {
		t.Fatalf("LAN CENC proxy did not transparently decrypt sample for TV")
	}
	if bytes.Contains(got, []byte("encv")) {
		t.Fatalf("LAN CENC proxy left encv box unrewritten")
	}
}

func buildMinimalCENCMP4(t *testing.T, encSample, iv8 []byte) []byte {
	t.Helper()
	box := func(typ string, payload []byte) []byte {
		out := make([]byte, 8+len(payload))
		binary.BigEndian.PutUint32(out[0:4], uint32(len(out)))
		copy(out[4:8], typ)
		copy(out[8:], payload)
		return out
	}
	fullBox := func(typ string, ver byte, flags uint32, payload []byte) []byte {
		p := make([]byte, 4+len(payload))
		p[0] = ver
		p[1] = byte(flags >> 16)
		p[2] = byte(flags >> 8)
		p[3] = byte(flags)
		copy(p[4:], payload)
		return box(typ, p)
	}

	ftyp := box("ftyp", []byte("isom\x00\x00\x02\x00isommp41"))

	// sinf: frma(avc1) + schm(cenc) + schi(tenc with default_IsEncrypted=1, IV_size=8)
	frma := box("frma", []byte("avc1"))
	schm := fullBox("schm", 0, 0, []byte("cenc\x00\x01\x00\x00"))
	tencPayload := make([]byte, 20)
	tencPayload[2] = 1 // isEncrypted
	tencPayload[3] = 8 // ivSize
	tenc := fullBox("tenc", 0, 0, tencPayload)
	sinf := box("sinf", append(append(frma, schm...), box("schi", tenc)...))

	// encv visual sample entry (78 bytes header + sinf)
	encvBody := make([]byte, 78)
	binary.BigEndian.PutUint16(encvBody[6:8], 1) // data_ref_idx
	encv := box("encv", append(encvBody, sinf...))
	stsdPayload := make([]byte, 4)
	binary.BigEndian.PutUint32(stsdPayload, 1)
	stsd := fullBox("stsd", 0, 0, append(stsdPayload, encv...))

	// stsz: 1 sample of len(encSample)
	stszPayload := make([]byte, 12)
	binary.BigEndian.PutUint32(stszPayload[4:8], 1)
	binary.BigEndian.PutUint32(stszPayload[8:12], uint32(len(encSample)))
	stsz := fullBox("stsz", 0, 0, stszPayload)

	// stsc: 1 entry (first_chunk=1, samples_per_chunk=1, desc=1)
	stscPayload := make([]byte, 16)
	binary.BigEndian.PutUint32(stscPayload[0:4], 1)
	binary.BigEndian.PutUint32(stscPayload[4:8], 1)
	binary.BigEndian.PutUint32(stscPayload[8:12], 1)
	binary.BigEndian.PutUint32(stscPayload[12:16], 1)
	stsc := fullBox("stsc", 0, 0, stscPayload)

	// senc: 1 sample with 8-byte IV
	sencPayload := make([]byte, 4+8)
	binary.BigEndian.PutUint32(sencPayload[0:4], 1)
	copy(sencPayload[4:12], iv8)
	senc := fullBox("senc", 0, 0, sencPayload)

	// Placeholder stco (will patch offset after building moov).
	stcoPlaceholder := fullBox("stco", 0, 0, make([]byte, 8))
	buildMoov := func(mdatDataOffset uint32) []byte {
		stcoP := make([]byte, 8)
		binary.BigEndian.PutUint32(stcoP[0:4], 1)
		binary.BigEndian.PutUint32(stcoP[4:8], mdatDataOffset)
		stco := fullBox("stco", 0, 0, stcoP)
		stbl := box("stbl", bytes.Join([][]byte{stsd, stsz, stsc, stco, senc}, nil))
		minf := box("minf", stbl)
		mdia := box("mdia", minf)
		trak := box("trak", mdia)
		return box("moov", trak)
	}
	probeMoov := buildMoov(0)
	_ = stcoPlaceholder
	mdatOffset := uint32(len(ftyp) + len(probeMoov) + 8)
	moov := buildMoov(mdatOffset)
	mdat := box("mdat", encSample)
	return bytes.Join([][]byte{ftyp, moov, mdat}, nil)
}

func TestExposeLANBytesForFanqieAudioAndImage(t *testing.T) {
	// 1. WAV audio asset (Fanqie TTS cast)
	wav := append([]byte("RIFF\x24\x00\x00\x00WAVEfmt "), bytes.Repeat([]byte{0x55}, 4096)...)
	uWav, relWav, err := ExposeLANBytes(wav, "audio/wav", ".wav", "127.0.0.1:49152", "")
	if err != nil {
		t.Fatalf("ExposeLANBytes wav: %v", err)
	}
	if !strings.HasSuffix(uWav, "/asset.wav") {
		t.Fatalf("uWav = %q", uWav)
	}
	req, _ := http.NewRequest(http.MethodGet, uWav, nil)
	req.Header.Set("Range", "bytes=100-599")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	part, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusPartialContent || !bytes.Equal(part, wav[100:600]) {
		t.Fatalf("wav range status=%d len=%d", resp.StatusCode, len(part))
	}
	if got := resp.Header.Get("transferMode.dlna.org"); got != "Streaming" {
		t.Fatalf("wav transferMode = %q", got)
	}
	relWav()

	// 2. JPEG image asset (Fanqie page image cast)
	jpg := append([]byte{0xFF, 0xD8, 0xFF, 0xE0}, bytes.Repeat([]byte{0xAB}, 2048)...)
	uJpg, relJpg, err := ExposeLANBytes(jpg, "image/jpeg", ".jpg", "127.0.0.1:49152", "")
	if err != nil {
		t.Fatalf("ExposeLANBytes jpg: %v", err)
	}
	resp2, err := http.Get(uJpg)
	if err != nil {
		t.Fatal(err)
	}
	gotJpg, _ := io.ReadAll(resp2.Body)
	resp2.Body.Close()
	if resp2.StatusCode != http.StatusOK || !bytes.Equal(gotJpg, jpg) {
		t.Fatalf("jpg status=%d len=%d", resp2.StatusCode, len(gotJpg))
	}
	if got := resp2.Header.Get("transferMode.dlna.org"); got != "Interactive" {
		t.Fatalf("jpg transferMode = %q, want Interactive", got)
	}
	relJpg()

	// 3. Reject empty and oversized (>32 MiB) assets.
	if _, _, err := ExposeLANBytes(nil, "audio/wav", ".wav", "127.0.0.1", ""); err == nil {
		t.Fatal("expected error for empty asset")
	}
	if _, _, err := ExposeLANBytes(make([]byte, maxCastAssetBytes+1), "audio/wav", ".wav", "127.0.0.1", ""); err == nil {
		t.Fatal("expected error for oversized asset")
	}
}

func TestExposeCastProxyBruteForceStressAndZeroRouteLeaks(t *testing.T) {
	before := LANProxyRouteCount()

	payload := bytes.Repeat([]byte("STRESS-CHUNK-0123456789-"), 15000) // 360 KiB
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "video/mp4")
		http.ServeContent(w, r, "stress.mp4", time.Unix(1700000000, 0), bytes.NewReader(payload))
	}))
	defer srv.Close()

	// Phase 1: 24 concurrent clients hammering a single LAN route with random HEAD/GET/Range
	// and sudden release mid-flight.
	u, release, err := ExposeCastProxy(context.Background(), srv.URL+"/stress.mp4", StreamOptions{}, true, "127.0.0.1:49152", "")
	if err != nil {
		t.Fatal(err)
	}
	var wg sync.WaitGroup
	for w := range 24 {
		wg.Add(1)
		go func(id int) {
			defer wg.Done()
			r := rand.New(rand.NewSource(int64(id + 7)))
			for range 12 {
				start := r.Intn(len(payload) - 2048)
				end := start + r.Intn(2048)
				method := http.MethodGet
				if r.Intn(4) == 0 {
					method = http.MethodHead
				}
				ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
				req, _ := http.NewRequestWithContext(ctx, method, u, nil)
				req.Header.Set("Range", fmt.Sprintf("bytes=%d-%d", start, end))
				resp, err := http.DefaultClient.Do(req)
				if err == nil {
					if resp.StatusCode == http.StatusPartialContent && method == http.MethodGet {
						got, _ := io.ReadAll(resp.Body)
						if len(got) == end-start+1 && !bytes.Equal(got, payload[start:end+1]) {
							t.Errorf("corrupted bytes under concurrent load")
						}
					} else {
						_, _ = io.Copy(io.Discard, resp.Body)
					}
					resp.Body.Close()
				}
				cancel()
			}
		}(w)
	}
	time.Sleep(25 * time.Millisecond)
	release() // release mid-storm!
	wg.Wait()

	// Phase 2: 60 concurrent create-fetch-release cycles -> zero leaked routes.
	for i := range 60 {
		wg.Add(1)
		go func(n int) {
			defer wg.Done()
			if n%2 == 0 {
				ru, rel, err := ExposeCastProxy(context.Background(), srv.URL+"/stress.mp4", StreamOptions{}, true, "127.0.0.1:49152", "")
				if err != nil {
					t.Errorf("cycle %d expose: %v", n, err)
					return
				}
				req, _ := http.NewRequest(http.MethodHead, ru, nil)
				if resp, err := http.DefaultClient.Do(req); err == nil {
					resp.Body.Close()
				}
				rel()
				rel() // idempotent double release
			} else {
				ru, rel, err := ExposeLANBytes([]byte("RIFF0000WAVE"), "audio/wav", ".wav", "127.0.0.1:49152", "")
				if err != nil {
					t.Errorf("cycle %d asset: %v", n, err)
					return
				}
				if resp, err := http.Get(ru); err == nil {
					_, _ = io.Copy(io.Discard, resp.Body)
					resp.Body.Close()
				}
				rel()
				rel()
			}
		}(i)
	}
	wg.Wait()

	if after := LANProxyRouteCount(); after != before {
		t.Fatalf("LAN proxy leaked routes: before=%d after=%d", before, after)
	}
}
