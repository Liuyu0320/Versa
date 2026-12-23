package core

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

func TestMobileGitHubUpdateAPIWithAndWithoutChecksums(t *testing.T) {
	apkBytes := []byte("PK\x03\x04versa-android-1.0.5-arm64-v8a-fake-apk-payload")
	sumHex := fmt.Sprintf("%x", sha256.Sum256(apkBytes))

	var srv *httptest.Server
	var serveSums atomic.Bool
	serveSums.Store(true)
	srv = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/repos/Liuyu0320/Versa/releases":
			assets := []ghReleaseAsset{
				{Name: "versa-android-1.0.5-arm64-v8a.apk", BrowserDownloadURL: srv.URL + "/dl/versa-android-1.0.5-arm64-v8a.apk"},
			}
			if serveSums.Load() {
				assets = append(assets, ghReleaseAsset{Name: "SHA256SUMS", BrowserDownloadURL: srv.URL + "/dl/SHA256SUMS"})
			}
			_ = json.NewEncoder(w).Encode([]ghReleasePayload{
				{
					TagName: "v1.0.5",
					Name:    "Versa v1.0.5",
					Body:    "- Apple HIG 风格全新设计\n- 全平台后台投屏优化",
					Assets:  assets,
				},
			})
		case "/dl/SHA256SUMS":
			_, _ = fmt.Fprintf(w, "%s  versa-android-1.0.5-arm64-v8a.apk\n", sumHex)
		case "/dl/versa-android-1.0.5-arm64-v8a.apk":
			w.Header().Set("Content-Type", "application/vnd.android.package-archive")
			_, _ = w.Write(apkBytes)
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	oldAPI, oldWeb, oldMan, oldMir := versaGitHubAPIBase, versaGitHubWebBase, versaManifestURLs, versaDefaultMirrors
	versaGitHubAPIBase, versaGitHubWebBase, versaManifestURLs, versaDefaultMirrors = srv.URL, srv.URL, nil, nil
	t.Cleanup(func() {
		versaGitHubAPIBase, versaGitHubWebBase, versaManifestURLs, versaDefaultMirrors = oldAPI, oldWeb, oldMan, oldMir
	})

	for _, withSums := range []bool{true, false} {
		serveSums.Store(withSums)
		t.Run(fmt.Sprintf("withSums=%v", withSums), func(t *testing.T) {
			c := startCore(t, Config{AppVersion: "1.0.3-mobile"})

			var upd TVUpdate
			if code := castAPI(t, c, http.MethodGet, "/api/v1/update?abis=arm64-v8a,armeabi-v7a", nil, &upd); code != http.StatusOK {
				t.Fatalf("GET /api/v1/update http=%d", code)
			}
			if !upd.Newer || upd.Latest != "1.0.5" || upd.Asset != "versa-android-1.0.5-arm64-v8a.apk" {
				t.Fatalf("unexpected update = %+v", upd)
			}

			var dl TVDownload
			if code := castAPI(t, c, http.MethodPost, "/api/v1/update/download", map[string]string{"asset": upd.Asset}, &dl); code != http.StatusOK {
				t.Fatalf("POST /api/v1/update/download http=%d", code)
			}

			deadline := time.Now().Add(3 * time.Second)
			for time.Now().Before(deadline) {
				castAPI(t, c, http.MethodGet, "/api/v1/update/download", nil, &dl)
				if dl.State == dlReady || dl.State == dlFailed {
					break
				}
				time.Sleep(15 * time.Millisecond)
			}
			if dl.State != dlReady || dl.Path == "" {
				t.Fatalf("download did not reach ready: %+v", dl)
			}
			got, err := os.ReadFile(dl.Path)
			if err != nil || string(got) != string(apkBytes) {
				t.Fatalf("downloaded file mismatch: err=%v len=%d", err, len(got))
			}
		})
	}
}

func TestMobileGitHubUpdateWebFallbackOnAPIRateLimit(t *testing.T) {
	apkBytes := []byte("PK\x03\x04fallback-apk")
	sumHex := fmt.Sprintf("%x", sha256.Sum256(apkBytes))

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/repos/Liuyu0320/Versa/releases":
			http.Error(w, "rate limit exceeded", http.StatusForbidden)
		case "/Liuyu0320/Versa/releases/download/android-latest/SHA256SUMS":
			_, _ = fmt.Fprintf(w, "%s  versa-android-1.0.6-arm64-v8a.apk\n", sumHex)
		case "/Liuyu0320/Versa/releases/download/android-latest/versa-android-1.0.6-arm64-v8a.apk":
			_, _ = w.Write(apkBytes)
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	oldAPI, oldWeb, oldMan, oldMir := versaGitHubAPIBase, versaGitHubWebBase, versaManifestURLs, versaDefaultMirrors
	versaGitHubAPIBase, versaGitHubWebBase, versaManifestURLs, versaDefaultMirrors = srv.URL, srv.URL, nil, nil
	t.Cleanup(func() {
		versaGitHubAPIBase, versaGitHubWebBase, versaManifestURLs, versaDefaultMirrors = oldAPI, oldWeb, oldMan, oldMir
	})

	c := startCore(t, Config{AppVersion: "1.0.4-mobile"})

	var upd TVUpdate
	if code := castAPI(t, c, http.MethodGet, "/api/v1/update?abis=arm64-v8a", nil, &upd); code != http.StatusOK {
		t.Fatalf("fallback update http=%d", code)
	}
	if !upd.Newer || upd.Latest != "1.0.6" || upd.Asset != "versa-android-1.0.6-arm64-v8a.apk" {
		t.Fatalf("unexpected fallback update = %+v", upd)
	}
}

// TestMobileCDNManifestAndMirrorFailoverRejectsHTMLAndTamperedAPK proves that:
//  1. China-mainland users without VPN detect updates directly from the CDN manifest
//     even when api.github.com and github.com are completely unreachable.
//  2. During APK download, a mirror returning an HTML error page (mirror1) and a
//     mirror returning a tampered APK with wrong SHA-256 (mirror2) are both rejected
//     automatically, and the updater seamlessly fails over to mirror3 and succeeds.
func TestMobileCDNManifestAndMirrorFailoverRejectsHTMLAndTamperedAPK(t *testing.T) {
	goodAPK := []byte("PK\x03\x04versa-android-1.0.9-arm64-v8a-genuine-verified-apk")
	goodSum := fmt.Sprintf("%x", sha256.Sum256(goodAPK))
	tamperedAPK := []byte("PK\x03\x04versa-android-1.0.9-TAMPERED-MALICIOUS-PAYLOAD")

	var hitsMirror1, hitsMirror2, hitsMirror3 atomic.Int32
	var srv *httptest.Server
	srv = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.URL.Path == "/cdn/android-mobile.json":
			_ = json.NewEncoder(w).Encode(mobileManifestPayload{
				Version: "1.0.9",
				Tag:     "android-latest",
				Notes:   "国内免代理极速更新测试",
				Mirrors: []string{
					srv.URL + "/mirror1/",
					srv.URL + "/mirror2/",
					srv.URL + "/mirror3/",
				},
				Assets: map[string]mobileManifestAsset{
					"versa-android-1.0.9-arm64-v8a.apk": {
						SHA256: goodSum,
						Size:   int64(len(goodAPK)),
						URL:    "https://github.com/Liuyu0320/Versa/releases/download/android-latest/versa-android-1.0.9-arm64-v8a.apk",
					},
				},
			})
		case strings.HasPrefix(r.URL.Path, "/mirror1/"):
			hitsMirror1.Add(1)
			// Dead mirror returning HTTP 200 HTML page -> must be rejected immediately on magic check.
			w.Header().Set("Content-Type", "text/html")
			_, _ = w.Write([]byte("<html><body>502 Bad Gateway</body></html>"))
		case strings.HasPrefix(r.URL.Path, "/mirror2/"):
			hitsMirror2.Add(1)
			// Tampered mirror returning valid ZIP header but wrong SHA-256 -> must be rejected!
			_, _ = w.Write(tamperedAPK)
		case strings.HasPrefix(r.URL.Path, "/mirror3/"):
			hitsMirror3.Add(1)
			_, _ = w.Write(goodAPK)
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	oldAPI, oldWeb, oldMan, oldMir := versaGitHubAPIBase, versaGitHubWebBase, versaManifestURLs, versaDefaultMirrors
	// Point GitHub API/Web to an unreachable blackhole; only CDN manifest + mirrors work.
	versaGitHubAPIBase = "http://127.0.0.1:1"
	versaGitHubWebBase = "http://127.0.0.1:1"
	versaManifestURLs = []string{srv.URL + "/cdn/android-mobile.json"}
	versaDefaultMirrors = nil
	t.Cleanup(func() {
		versaGitHubAPIBase, versaGitHubWebBase, versaManifestURLs, versaDefaultMirrors = oldAPI, oldWeb, oldMan, oldMir
	})

	c := startCore(t, Config{AppVersion: "1.0.7-mobile"})

	var upd TVUpdate
	if code := castAPI(t, c, http.MethodGet, "/api/v1/update?abis=arm64-v8a", nil, &upd); code != http.StatusOK {
		t.Fatalf("CDN manifest update check failed: http=%d", code)
	}
	if !upd.Newer || upd.Latest != "1.0.9" || upd.Asset != "versa-android-1.0.9-arm64-v8a.apk" {
		t.Fatalf("unexpected CDN update = %+v", upd)
	}

	var dl TVDownload
	if code := castAPI(t, c, http.MethodPost, "/api/v1/update/download", map[string]string{"asset": upd.Asset}, &dl); code != http.StatusOK {
		t.Fatalf("start download http=%d", code)
	}

	deadline := time.Now().Add(4 * time.Second)
	for time.Now().Before(deadline) {
		castAPI(t, c, http.MethodGet, "/api/v1/update/download", nil, &dl)
		if dl.State == dlReady || dl.State == dlFailed {
			break
		}
		time.Sleep(15 * time.Millisecond)
	}
	if dl.State != dlReady || dl.Path == "" {
		t.Fatalf("mirror failover did not succeed: %+v", dl)
	}
	if hitsMirror1.Load() != 1 || hitsMirror2.Load() != 1 || hitsMirror3.Load() != 1 {
		t.Fatalf("expected failover chain 1->2->3, got hits=(%d,%d,%d)", hitsMirror1.Load(), hitsMirror2.Load(), hitsMirror3.Load())
	}
	got, err := os.ReadFile(dl.Path)
	if err != nil || string(got) != string(goodAPK) {
		t.Fatalf("final downloaded APK mismatch: err=%v len=%d", err, len(got))
	}
}

func TestMobileDownloadRangeResumeAcrossMirrors(t *testing.T) {
	// Construct a 192KB synthetic APK starting with ZIP magic PK\x03\x04.
	fullAPK := make([]byte, 192*1024)
	copy(fullAPK[:4], []byte{'P', 'K', 0x03, 0x04})
	for i := 4; i < len(fullAPK); i++ {
		fullAPK[i] = byte((i * 31) & 0xff)
	}
	sum := sha256.Sum256(fullAPK)
	sumHex := hex.EncodeToString(sum[:])

	var mirror2SawRange atomic.Bool
	const cutoff = 100 * 1024

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case strings.HasPrefix(r.URL.Path, "/m1/"):
			// Mirror 1 advertises full length but truncates mid-stream after 100KB.
			w.Header().Set("Content-Length", strconv.Itoa(len(fullAPK)))
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(fullAPK[:cutoff])
		case strings.HasPrefix(r.URL.Path, "/m2/"):
			rng := r.Header.Get("Range")
			if rng == fmt.Sprintf("bytes=%d-", cutoff) {
				mirror2SawRange.Store(true)
				w.Header().Set("Content-Range", fmt.Sprintf("bytes %d-%d/%d", cutoff, len(fullAPK)-1, len(fullAPK)))
				w.Header().Set("Content-Length", strconv.Itoa(len(fullAPK)-cutoff))
				w.WriteHeader(http.StatusPartialContent)
				_, _ = w.Write(fullAPK[cutoff:])
				return
			}
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(fullAPK)
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	dir := t.TempDir()
	candidates := []string{srv.URL + "/m1/app.apk", srv.URL + "/m2/app.apk"}
	path, err := downloadAPKWithCandidates(context.Background(), filepath.Join(dir, "root"), filepath.Join(dir, "root", "1"), "app.apk", candidates, sumHex, func(int64, int64) {})
	if err != nil {
		t.Fatalf("downloadAPKWithCandidates failed: %v", err)
	}
	if !mirror2SawRange.Load() {
		t.Fatalf("expected mirror 2 to receive Range resume header bytes=%d-", cutoff)
	}
	got, err := os.ReadFile(path)
	if err != nil || len(got) != len(fullAPK) {
		t.Fatalf("resumed APK mismatch: err=%v len=%d want=%d", err, len(got), len(fullAPK))
	}
}
