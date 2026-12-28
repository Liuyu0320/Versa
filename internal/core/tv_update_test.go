package core

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
)

func TestVersaTVVersionClassificationAndPrefix(t *testing.T) {
	for _, tc := range []struct {
		ver        string
		wantVersa  bool
		wantLegacy bool
		wantPrefix string
	}{
		{"1.0.0-versatv", true, false, "versa-tv-"},
		{"1.0.0-versatv-api22", true, true, "versa-tv-api22-"},
		{"1.0.28-mobile", false, false, "versa-android-"},
		{"0.2.91-tv", false, false, "mydouyin-tv-"},
		{"0.2.91-tv-api22", false, true, "mydouyin-tv-api22-"},
	} {
		if got := versaTVBuild(tc.ver); got != tc.wantVersa {
			t.Errorf("versaTVBuild(%q) = %v, want %v", tc.ver, got, tc.wantVersa)
		}
		if got := legacyBuild(tc.ver); got != tc.wantLegacy {
			t.Errorf("legacyBuild(%q) = %v, want %v", tc.ver, got, tc.wantLegacy)
		}
		if got := apkPrefix(tc.ver); got != tc.wantPrefix {
			t.Errorf("apkPrefix(%q) = %q, want %q", tc.ver, got, tc.wantPrefix)
		}
	}
}

func TestVersaTVManifestUpdateIsolatesStandardAndAPI22(t *testing.T) {
	stdBytes := append([]byte{'P', 'K', 0x03, 0x04}, []byte(strings.Repeat("versa-tv-standard-apk", 500))...)
	stdSum := sha256.Sum256(stdBytes)
	stdHex := hex.EncodeToString(stdSum[:])

	api22Bytes := append([]byte{'P', 'K', 0x03, 0x04}, []byte(strings.Repeat("versa-tv-api22-apk", 500))...)
	api22Sum := sha256.Sum256(api22Bytes)
	api22Hex := hex.EncodeToString(api22Sum[:])

	var srv *httptest.Server
	srv = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/manifest/android-tv.json":
			payload := mobileManifestPayload{
				Version: "1.1.0",
				Tag:     "tv-latest",
				Notes:   "Versa TV 1.1.0 影院升级",
				Assets: map[string]mobileManifestAsset{
					"versa-tv-1.1.0-arm64-v8a.apk": {
						SHA256: stdHex,
						Size:   int64(len(stdBytes)),
						URL:    srv.URL + "/dl/versa-tv-1.1.0-arm64-v8a.apk",
					},
					"versa-tv-api22-1.1.0-armeabi-v7a.apk": {
						SHA256: api22Hex,
						Size:   int64(len(api22Bytes)),
						URL:    srv.URL + "/dl/versa-tv-api22-1.1.0-armeabi-v7a.apk",
					},
				},
			}
			_ = json.NewEncoder(w).Encode(payload)
		case "/dl/versa-tv-1.1.0-arm64-v8a.apk":
			_, _ = w.Write(stdBytes)
		case "/dl/versa-tv-api22-1.1.0-armeabi-v7a.apk":
			_, _ = w.Write(api22Bytes)
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	oldManifests := versaTVManifestURLs
	oldAPI := versaGitHubAPIBase
	oldWeb := versaGitHubWebBase
	versaTVManifestURLs = []string{srv.URL + "/manifest/android-tv.json"}
	versaGitHubAPIBase = srv.URL + "/disabled-api"
	versaGitHubWebBase = srv.URL + "/disabled-web"
	t.Cleanup(func() {
		versaTVManifestURLs = oldManifests
		versaGitHubAPIBase = oldAPI
		versaGitHubWebBase = oldWeb
	})

	// Standard Versa TV picks versa-tv-1.1.0-arm64-v8a.apk and rejects api22 asset download.
	stdCore := startCore(t, Config{AppVersion: "1.0.0-versatv"})
	var u TVUpdate
	if st := call(t, stdCore, "GET", "/api/v1/update?abis=arm64-v8a,armeabi-v7a", nil, &u); st != 200 {
		t.Fatalf("standard check = %d", st)
	}
	if !u.Newer || u.Latest != "1.1.0" || u.Asset != "versa-tv-1.1.0-arm64-v8a.apk" {
		t.Fatalf("standard update = %+v", u)
	}
	// Cross-variant download must be rejected.
	if st := call(t, stdCore, "POST", "/api/v1/update/download", map[string]string{"asset": "versa-tv-api22-1.1.0-armeabi-v7a.apk"}, nil); st != 400 {
		t.Fatalf("cross-variant download status = %d, want 400", st)
	}
	call(t, stdCore, "POST", "/api/v1/update/download", map[string]string{"asset": u.Asset}, nil)
	d := waitDownload(t, stdCore, dlReady)
	gotBytes, err := os.ReadFile(d.Path)
	if err != nil || string(gotBytes) != string(stdBytes) {
		t.Fatalf("downloaded standard APK mismatch: err=%v len=%d", err, len(gotBytes))
	}

	// Legacy API 22 Versa TV picks only versa-tv-api22-1.1.0-armeabi-v7a.apk.
	api22Core := startCore(t, Config{AppVersion: "1.0.0-versatv-api22"})
	var u22 TVUpdate
	if st := call(t, api22Core, "GET", "/api/v1/update?abis=armeabi-v7a", nil, &u22); st != 200 {
		t.Fatalf("api22 check = %d", st)
	}
	if !u22.Newer || u22.Latest != "1.1.0" || u22.Asset != "versa-tv-api22-1.1.0-armeabi-v7a.apk" {
		t.Fatalf("api22 update = %+v", u22)
	}
	call(t, api22Core, "POST", "/api/v1/update/download", map[string]string{"asset": u22.Asset}, nil)
	d22 := waitDownload(t, api22Core, dlReady)
	got22, err := os.ReadFile(d22.Path)
	if err != nil || string(got22) != string(api22Bytes) {
		t.Fatalf("downloaded api22 APK mismatch: err=%v len=%d", err, len(got22))
	}
}

func TestVersaTVWebFallbackChecksTVLatestTag(t *testing.T) {
	apkBytes := append([]byte{'P', 'K', 0x03, 0x04}, []byte(strings.Repeat("versa-tv-web", 400))...)
	sum := sha256.Sum256(apkBytes)
	sumHex := hex.EncodeToString(sum[:])

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/Liuyu0320/Versa/releases/download/tv-latest/SHA256SUMS":
			fmt.Fprintf(w, "%s  versa-tv-1.2.0-universal.apk\n", sumHex)
			fmt.Fprintf(w, "%s  versa-tv-api22-1.2.0-universal.apk\n", sumHex)
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	oldManifests := versaTVManifestURLs
	oldAPI := versaGitHubAPIBase
	oldWeb := versaGitHubWebBase
	versaTVManifestURLs = nil
	versaGitHubAPIBase = srv.URL + "/broken-api"
	versaGitHubWebBase = srv.URL
	t.Cleanup(func() {
		versaTVManifestURLs = oldManifests
		versaGitHubAPIBase = oldAPI
		versaGitHubWebBase = oldWeb
	})

	c := startCore(t, Config{AppVersion: "1.0.0-versatv-api22"})
	var u TVUpdate
	if st := call(t, c, "GET", "/api/v1/update?abis=x86_64", nil, &u); st != 200 {
		t.Fatalf("web fallback check = %d", st)
	}
	if !u.Newer || u.Latest != "1.2.0" || u.Asset != "versa-tv-api22-1.2.0-universal.apk" {
		t.Fatalf("web fallback update = %+v", u)
	}
}
