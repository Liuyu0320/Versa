package core

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestCoreSuspendAndResumeRebindsAfterListenerClose(t *testing.T) {
	dir := t.TempDir()
	cache := t.TempDir()
	c, err := Start(dir, cache, Config{
		DeviceID:   "ios-test-device",
		DeviceName: "iPhone Test",
		AppVersion: "1.0.2-ios",
	})
	if err != nil {
		t.Fatalf("core.Start: %v", err)
	}
	defer c.Stop()

	before := c.Info()
	if before.APIBaseURL == "" || before.MediaBaseURL == "" || before.Token == "" {
		t.Fatalf("unexpected initial info: %+v", before)
	}

	c.Suspend()

	// Simulate OS reclaiming the local API listening socket during iOS background suspension.
	c.mu.Lock()
	oldSrv := c.api
	oldLn := c.apiLn
	c.mu.Unlock()
	if oldSrv != nil {
		_ = oldSrv.Close()
	}
	if oldLn != nil {
		_ = oldLn.Close()
	}

	after := c.Resume()
	if after.APIBaseURL == "" || after.MediaBaseURL == "" {
		t.Fatalf("Resume returned empty endpoints: %+v", after)
	}
	if !probeCoreAPIHealth(after.APIBaseURL, after.Token, 2_000_000_000) {
		t.Fatalf("rebound core API at %s failed health probe", after.APIBaseURL)
	}
}

func TestIOSUpdateAssetSelection(t *testing.T) {
	sums := map[string]string{
		"versa-ios-1.0.3-unsigned.ipa":     strings.Repeat("a", 64),
		"versa-android-1.0.4-arm64-v8a.apk": strings.Repeat("b", 64),
		"mydouyin-tv-0.9.9-universal.apk":  strings.Repeat("c", 64),
	}
	if !iosBuild("1.0.2-ios") {
		t.Fatal("expected iosBuild(1.0.2-ios) = true")
	}
	if got := apkPrefix("1.0.2-ios"); got != "versa-ios-" {
		t.Fatalf("apkPrefix(1.0.2-ios) = %q, want versa-ios-", got)
	}
	if got := latestAssetVersion(sums, apkPrefix("1.0.2-ios"), assetSuffix("1.0.2-ios")); got != "1.0.3" {
		t.Fatalf("latestAssetVersion for iOS = %q, want 1.0.3", got)
	}
	if got := pickReleaseAsset(sums, "1.0.3", "1.0.2-ios", nil); got != "versa-ios-1.0.3-unsigned.ipa" {
		t.Fatalf("pickReleaseAsset for iOS = %q, want versa-ios-1.0.3-unsigned.ipa", got)
	}

	// End-to-end checkUpdate handler test against a mock iOS CDN manifest server.
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/releases/ios.json":
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{
				"version":"1.0.3",
				"tag":"ios-latest",
				"notes":"iOS notes",
				"mirrors":["https://ghproxy.cn/"],
				"assets":{
					"versa-ios-1.0.3-unsigned.ipa":{
						"sha256":"` + strings.Repeat("a", 64) + `",
						"size":123456,
						"url":"https://github.com/Liuyu0320/Versa/releases/download/ios-latest/versa-ios-1.0.3-unsigned.ipa"
					}
				}
			}`))
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	prevManifests := versaIOSManifestURLs
	prevAPIBase := versaGitHubAPIBase
	prevWebBase := versaGitHubWebBase
	versaIOSManifestURLs = []string{srv.URL + "/releases/ios.json"}
	versaGitHubAPIBase = srv.URL
	versaGitHubWebBase = srv.URL
	defer func() {
		versaIOSManifestURLs = prevManifests
		versaGitHubAPIBase = prevAPIBase
		versaGitHubWebBase = prevWebBase
	}()

	c, err := Start(t.TempDir(), t.TempDir(), Config{
		DeviceID:   "ios-update-test",
		DeviceName: "iPhone",
		AppVersion: "1.0.2-ios",
	})
	if err != nil {
		t.Fatalf("core.Start: %v", err)
	}
	defer c.Stop()

	var upd TVUpdate
	if status := call(t, c, http.MethodGet, "/api/v1/update", nil, &upd); status != http.StatusOK {
		t.Fatalf("GET /api/v1/update status = %d, want 200", status)
	}
	if !upd.Newer || upd.Latest != "1.0.3" || upd.Asset != "versa-ios-1.0.3-unsigned.ipa" {
		t.Fatalf("unexpected iOS update response: %+v", upd)
	}
}
