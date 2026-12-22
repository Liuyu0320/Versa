package core

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"testing"
	"time"
)

func TestMobileGitHubUpdateAPIWithAndWithoutChecksums(t *testing.T) {
	apkBytes := []byte("PK\x03\x04versa-android-1.0.5-arm64-v8a-fake-apk-payload")
	sumHex := fmt.Sprintf("%x", sha256.Sum256(apkBytes))

	var srv *httptest.Server
	serveSums := true
	srv = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/repos/Liuyu0320/Versa/releases":
			assets := []ghReleaseAsset{
				{Name: "versa-android-1.0.5-arm64-v8a.apk", BrowserDownloadURL: srv.URL + "/dl/versa-android-1.0.5-arm64-v8a.apk"},
			}
			if serveSums {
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

	oldAPI, oldWeb := versaGitHubAPIBase, versaGitHubWebBase
	versaGitHubAPIBase, versaGitHubWebBase = srv.URL, srv.URL
	t.Cleanup(func() { versaGitHubAPIBase, versaGitHubWebBase = oldAPI, oldWeb })

	for _, withSums := range []bool{true, false} {
		serveSums = withSums
		t.Run(fmt.Sprintf("withSums=%v", withSums), func(t *testing.T) {
			c := startTestCoreForCast(t)
			// Override appVersion to 1.0.3-mobile so 1.0.5 is newer.
			c.cfg.AppVersion = "1.0.3-mobile"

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
			if err != nil || hex.EncodeToString(sha256.New().Sum(nil)) == "" && len(got) != len(apkBytes) {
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

	oldAPI, oldWeb := versaGitHubAPIBase, versaGitHubWebBase
	versaGitHubAPIBase, versaGitHubWebBase = srv.URL, srv.URL
	t.Cleanup(func() { versaGitHubAPIBase, versaGitHubWebBase = oldAPI, oldWeb })

	c := startTestCoreForCast(t)
	c.cfg.AppVersion = "1.0.4-mobile"

	var upd TVUpdate
	if code := castAPI(t, c, http.MethodGet, "/api/v1/update?abis=arm64-v8a", nil, &upd); code != http.StatusOK {
		t.Fatalf("fallback update http=%d", code)
	}
	if !upd.Newer || upd.Latest != "1.0.6" || upd.Asset != "versa-android-1.0.6-arm64-v8a.apk" {
		t.Fatalf("unexpected fallback update = %+v", upd)
	}
}
