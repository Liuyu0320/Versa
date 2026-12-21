package core

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"reflect"
	"regexp"
	"strings"
	"testing"

	"douyin/internal/tvbox"
)

// TestMobileCoreBridgeJNIExportsMatchKotlinAndBuildScript verifies that
// cmd/mobilecore/main.go, mobile/android CoreBridge.kt, and
// scripts/build-android-mobile-core.sh agree on the exact JNI symbols.
func TestMobileCoreBridgeJNIExportsMatchKotlinAndBuildScript(t *testing.T) {
	goSrc, err := os.ReadFile(filepath.Join("..", "..", "cmd", "mobilecore", "main.go"))
	if err != nil {
		t.Fatalf("read cmd/mobilecore/main.go: %v", err)
	}
	ktSrc, err := os.ReadFile(filepath.Join("..", "..", "mobile", "android", "app", "src", "main", "java", "com", "versa", "mobile", "core", "CoreBridge.kt"))
	if err != nil {
		t.Fatalf("read mobile CoreBridge.kt: %v", err)
	}
	shSrc, err := os.ReadFile(filepath.Join("..", "..", "scripts", "build-android-mobile-core.sh"))
	if err != nil {
		t.Fatalf("read scripts/build-android-mobile-core.sh: %v", err)
	}

	prefix := "Java_com_versa_mobile_core_CoreBridge_"
	goSyms := extractMatches(string(goSrc), `//export\s+`+prefix+`(\w+)`)
	ktSyms := extractMatches(string(ktSrc), `external\s+fun\s+(\w+)\s*\(`)
	shSyms := extractMatches(string(shSrc), prefix+`(\w+)`)

	if len(goSyms) == 0 {
		t.Fatal("no JNI exports found in cmd/mobilecore/main.go")
	}
	if !reflect.DeepEqual(goSyms, ktSyms) {
		t.Errorf("mobile JNI mismatch: cmd/mobilecore=%v vs CoreBridge.kt=%v", goSyms, ktSyms)
	}
	if !reflect.DeepEqual(goSyms, shSyms) {
		t.Errorf("mobile JNI mismatch: cmd/mobilecore=%v vs build-android-mobile-core.sh=%v", goSyms, shSyms)
	}
}

// TestMobileCoreRoutesCoverKotlinClientPaths verifies every HTTP method +
// /api/v1/* path called by mobile CoreClient.kt is registered in server.go.
func TestMobileCoreRoutesCoverKotlinClientPaths(t *testing.T) {
	srvSrc, err := os.ReadFile("server.go")
	if err != nil {
		t.Fatalf("read server.go: %v", err)
	}
	ktSrc, err := os.ReadFile(filepath.Join("..", "..", "mobile", "android", "app", "src", "main", "java", "com", "versa", "mobile", "core", "CoreClient.kt"))
	if err != nil {
		t.Fatalf("read mobile CoreClient.kt: %v", err)
	}

	routeRe := regexp.MustCompile(`"(GET|POST|PUT|DELETE)\s+(/api/v1/[^"]+)"`)
	paramRe := regexp.MustCompile(`\{[^}]+\}`)
	routes := map[string]bool{}
	for _, m := range routeRe.FindAllStringSubmatch(string(srvSrc), -1) {
		routes[m[1]+" "+paramRe.ReplaceAllString(m[2], "{*}")] = true
	}

	kt := string(ktSrc)
	v1CallRe := regexp.MustCompile(`v1\(([^)]+)\)`)
	locs := v1CallRe.FindAllStringSubmatchIndex(kt, -1)
	if len(locs) == 0 {
		t.Fatal("no v1(...) calls parsed from mobile CoreClient.kt")
	}
	checked := 0
	for _, loc := range locs {
		argsStr := kt[loc[2]:loc[3]]
		if strings.Contains(argsStr, "vararg ") {
			continue
		}
		rawArgs := strings.Split(argsStr, ",")
		var segs []string
		for _, a := range rawArgs {
			a = strings.TrimSpace(a)
			if strings.HasPrefix(a, `"`) && strings.HasSuffix(a, `"`) {
				segs = append(segs, strings.Trim(a, `"`))
			} else if a != "" {
				segs = append(segs, "{*}")
			}
		}
		if len(segs) == 0 {
			continue
		}
		prefixStart := max(0, loc[0]-64)
		prefix := kt[prefixStart:loc[0]]
		method := "GET"
		switch {
		case strings.Contains(prefix, `"DELETE"`):
			method = "DELETE"
		case strings.Contains(prefix, `"PUT"`):
			method = "PUT"
		case strings.Contains(prefix, `"POST"`), regexp.MustCompile(`\bpost\s*(<.*>)?\s*\(\s*$`).MatchString(prefix):
			method = "POST"
		case strings.Contains(prefix, "importAuth"):
			method = "POST"
		}
		suffixEnd := min(len(kt), loc[1]+120)
		suffix := kt[loc[1]:suffixEnd]
		if m := regexp.MustCompile(`execute\(\s*"(GET|POST|PUT|DELETE)"`).FindStringSubmatch(suffix); len(m) == 2 {
			method = m[1]
		}
		checked++
		key := method + " /api/v1/" + strings.Join(segs, "/")
		if !routes[key] {
			t.Errorf("mobile CoreClient.kt calls %q (from v1(%s)) which is not registered in internal/core/server.go", key, argsStr)
		}
	}
	if checked == 0 {
		t.Fatal("no v1(...) calls verified")
	}
}

// TestMobileContractFixturesCoverCoreClientModels ensures every @Serializable
// model referenced by mobile CoreClient.kt is tested in mobile ContractJsonTest.kt.
func TestMobileContractFixturesCoverCoreClientModels(t *testing.T) {
	base := filepath.Join("..", "..", "mobile", "android", "app", "src")
	modelsSrc, err := os.ReadFile(filepath.Join(base, "main", "java", "com", "versa", "mobile", "core", "Models.kt"))
	if err != nil {
		t.Fatalf("read mobile Models.kt: %v", err)
	}
	clientSrc, err := os.ReadFile(filepath.Join(base, "main", "java", "com", "versa", "mobile", "core", "CoreClient.kt"))
	if err != nil {
		t.Fatalf("read mobile CoreClient.kt: %v", err)
	}
	testSrc, err := os.ReadFile(filepath.Join(base, "test", "java", "com", "versa", "mobile", "core", "ContractJsonTest.kt"))
	if err != nil {
		t.Fatalf("read mobile ContractJsonTest.kt: %v", err)
	}

	modelRe := regexp.MustCompile(`@Serializable\s+data\s+class\s+(\w+)`)
	models := modelRe.FindAllStringSubmatch(string(modelsSrc), -1)
	if len(models) == 0 {
		t.Fatal("no @Serializable data classes found in mobile Models.kt")
	}
	clientText := string(clientSrc)
	testText := string(testSrc)
	for _, m := range models {
		name := m[1]
		wordRe := regexp.MustCompile(`\b` + regexp.QuoteMeta(name) + `\b`)
		if !wordRe.MatchString(clientText) {
			continue
		}
		if !wordRe.MatchString(testText) {
			t.Errorf("mobile CoreClient.kt uses @Serializable model %q, but mobile ContractJsonTest.kt does not test it", name)
		}
	}
}

// TestMobileCoreEventsMatchKotlinParser verifies WS /api/v1/events alignment.
func TestMobileCoreEventsMatchKotlinParser(t *testing.T) {
	goSrc, err := os.ReadFile("events.go")
	if err != nil {
		t.Fatalf("read events.go: %v", err)
	}
	ktSrc, err := os.ReadFile(filepath.Join("..", "..", "mobile", "android", "app", "src", "main", "java", "com", "versa", "mobile", "core", "Events.kt"))
	if err != nil {
		t.Fatalf("read mobile Events.kt: %v", err)
	}

	goEvs := extractMatches(string(goSrc), `Ev\w+\s*=\s*"([^"]+)"`)
	ktEvs := extractMatches(string(ktSrc), `"([^"]+)"\s*->\s*CoreJson\.decodeFromJsonElement`)

	if !reflect.DeepEqual(goEvs, ktEvs) {
		t.Errorf("mobile WS event mismatch: Go events.go=%v vs mobile Events.kt=%v", goEvs, ktEvs)
	}
}

func TestTVBoxPresetsAndAllSourcesAggregation(t *testing.T) {
	t.Setenv("HOME", t.TempDir())
	t.Setenv("XDG_CONFIG_HOME", t.TempDir())
	t.Setenv("XDG_CACHE_HOME", t.TempDir())

	c, err := Start(t.TempDir(), t.TempDir(), Config{DeviceID: "mobile-test", AppVersion: "1.0.2-mobile"})
	if err != nil {
		t.Fatalf("Start: %v", err)
	}
	defer c.Stop()

	// 1. GET /api/v1/tvbox/presets returns Versa's built-in subscriptions.
	req, _ := http.NewRequest(http.MethodGet, c.Info().APIBaseURL+"/api/v1/tvbox/presets", nil)
	req.Header.Set("Authorization", "Bearer "+c.Info().Token)
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("GET /tvbox/presets: %v", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", resp.StatusCode)
	}
	var presetsBody struct {
		Presets []TVPreset `json:"presets"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&presetsBody); err != nil {
		t.Fatalf("decode presets: %v", err)
	}
	if len(presetsBody.Presets) != len(tvbox.BuiltinSubscriptions) {
		t.Fatalf("got %d presets, want %d", len(presetsBody.Presets), len(tvbox.BuiltinSubscriptions))
	}

	// 2. builtin://all-sources aggregates built-in CineFlow sites + custom remote subscription.
	remoteSub := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"sites":[{"key":"extra_site","name":"扩展影视","type":1,"api":"https://example.invalid/vod","searchable":1}]}`))
	}))
	defer remoteSub.Close()

	a, err := c.mode(ModeTVBox)
	if err != nil {
		t.Fatalf("mode(tvbox): %v", err)
	}
	tm := a.(*tvboxMode)
	if _, err := tm.AddSource(context.Background(), TVSourceInput{Kind: "sub", Name: "扩展", URL: remoteSub.URL}); err != nil {
		t.Fatalf("add remote sub: %v", err)
	}
	if _, err := tm.AddSource(context.Background(), TVSourceInput{Kind: "sub", Name: "全源聚合", URL: tvbox.BuiltinAllSourcesURL}); err != nil {
		t.Fatalf("add all-sources sub: %v", err)
	}
	cfg, err := tm.config(context.Background())
	if err != nil {
		t.Fatalf("config(all-sources): %v", err)
	}
	foundExtra := false
	for _, s := range cfg.Sites {
		if s.Key == "extra_site" {
			foundExtra = true
			break
		}
	}
	if !foundExtra {
		t.Errorf("builtin://all-sources did not merge remote subscription site 'extra_site' (got %d sites)", len(cfg.Sites))
	}
	if len(cfg.Sites) < len(tvbox.BuiltinCineFlowSites())+1 {
		t.Errorf("expected at least %d merged sites, got %d", len(tvbox.BuiltinCineFlowSites())+1, len(cfg.Sites))
	}
}

func TestMobileUpdateAssetSelection(t *testing.T) {
	sums := sumsOf(
		"versa-android-1.0.3-arm64-v8a.apk",
		"versa-android-1.0.3-armeabi-v7a.apk",
		"versa-android-1.0.3-universal.apk",
		"mydouyin-tv-2.0.0-arm64-v8a.apk",
	)
	if got := apkPrefix("1.0.2-mobile"); got != "versa-android-" {
		t.Fatalf("apkPrefix(1.0.2-mobile) = %q, want versa-android-", got)
	}
	if got := latestAPKVersion(sums, "versa-android-"); got != "1.0.3" {
		t.Fatalf("latestAPKVersion(versa-android-) = %q, want 1.0.3", got)
	}
	if got := pickAPKAsset(sums, "1.0.3", "versa-android-", []string{"arm64-v8a", "armeabi-v7a"}); got != "versa-android-1.0.3-arm64-v8a.apk" {
		t.Fatalf("pickAPKAsset(arm64) = %q", got)
	}
	if got := pickAPKAsset(sums, "1.0.3", "versa-android-", []string{"x86_64"}); got != "versa-android-1.0.3-universal.apk" {
		t.Fatalf("pickAPKAsset(x86_64 fallback) = %q", got)
	}
}
