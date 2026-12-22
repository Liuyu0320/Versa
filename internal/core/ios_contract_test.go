package core

import (
	"os"
	"path/filepath"
	"reflect"
	"regexp"
	"slices"
	"strings"
	"testing"
)

// TestIOSCoreBridgeCExportsMatchSwiftAndBuildScript verifies that
// cmd/ioscore/main.go, scripts/build-ios-core.sh, and
// mobile/ios/Versa/Core/CoreRuntime.swift agree on all six C ABI symbols.
func TestIOSCoreBridgeCExportsMatchSwiftAndBuildScript(t *testing.T) {
	goSrc, err := os.ReadFile(filepath.Join("..", "..", "cmd", "ioscore", "main.go"))
	if err != nil {
		t.Fatalf("read cmd/ioscore/main.go: %v", err)
	}
	shSrc, err := os.ReadFile(filepath.Join("..", "..", "scripts", "build-ios-core.sh"))
	if err != nil {
		t.Fatalf("read scripts/build-ios-core.sh: %v", err)
	}
	swiftSrc, err := os.ReadFile(filepath.Join("..", "..", "mobile", "ios", "Versa", "Core", "CoreRuntime.swift"))
	if err != nil {
		t.Fatalf("read CoreRuntime.swift: %v", err)
	}

	goSyms := extractMatches(string(goSrc), `//export\s+(VersaCore\w+)`)
	shSyms := extractMatches(string(shSrc), `_(VersaCore\w+)`)
	swiftSyms := extractMatches(string(swiftSrc), `\b(VersaCore\w+)\s*\(`)

	if len(goSyms) != 6 {
		t.Fatalf("cmd/ioscore exports %v, want 6 symbols", goSyms)
	}
	if !reflect.DeepEqual(goSyms, shSyms) {
		t.Errorf("iOS C ABI mismatch: cmd/ioscore=%v vs build-ios-core.sh=%v", goSyms, shSyms)
	}
	if !reflect.DeepEqual(goSyms, swiftSyms) {
		t.Errorf("iOS C ABI mismatch: cmd/ioscore=%v vs CoreRuntime.swift=%v", goSyms, swiftSyms)
	}
}

// TestIOSCoreRoutesCoverSwiftClientPaths verifies every HTTP method + /api/v1/*
// route called by mobile/ios CoreClient.swift is registered in server.go.
func TestIOSCoreRoutesCoverSwiftClientPaths(t *testing.T) {
	srvSrc, err := os.ReadFile("server.go")
	if err != nil {
		t.Fatalf("read server.go: %v", err)
	}
	swiftSrc, err := os.ReadFile(filepath.Join("..", "..", "mobile", "ios", "Versa", "Core", "CoreClient.swift"))
	if err != nil {
		t.Fatalf("read CoreClient.swift: %v", err)
	}

	routeRe := regexp.MustCompile(`"(GET|POST|PUT|DELETE)\s+(/api/v1/[^"]+)"`)
	paramRe := regexp.MustCompile(`\{[^}]+\}`)
	routes := map[string]bool{}
	for _, m := range routeRe.FindAllStringSubmatch(string(srvSrc), -1) {
		routes[m[1]+" "+paramRe.ReplaceAllString(m[2], "{*}")] = true
	}

	sw := string(swiftSrc)
	v1Re := regexp.MustCompile(`v1\(([^)]+)\)`)
	locs := v1Re.FindAllStringSubmatchIndex(sw, -1)
	if len(locs) == 0 {
		t.Fatal("no v1(...) calls found in CoreClient.swift")
	}

	checked := 0
	for _, loc := range locs {
		argsStr := sw[loc[2]:loc[3]]
		if strings.Contains(argsStr, "_ segments:") {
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
		prefix := sw[max(0, loc[0]-64):loc[0]]
		suffix := sw[loc[1]:min(len(sw), loc[1]+300)]
		method := "GET"
		switch {
		case strings.Contains(prefix, `"DELETE"`):
			method = "DELETE"
		case strings.Contains(prefix, `"PUT"`):
			method = "PUT"
		case strings.Contains(prefix, `"POST"`):
			method = "POST"
		case strings.Contains(suffix, `executeDecoded("POST"`):
			method = "POST"
		}
		checked++
		key := method + " /api/v1/" + strings.Join(segs, "/")
		if !routes[key] {
			t.Errorf("iOS CoreClient.swift calls %q (from v1(%s)) which is not registered in internal/core/server.go", key, argsStr)
		}
	}
	if checked < 25 {
		t.Fatalf("expected at least 25 iOS CoreClient routes verified, got %d", checked)
	}
}

// TestIOSCoreEventsMatchSwiftParser verifies every WS /api/v1/events event type
// emitted by internal/core/events.go (and cast.state) is handled in CoreModels.swift.
func TestIOSCoreEventsMatchSwiftParser(t *testing.T) {
	goSrc, err := os.ReadFile("events.go")
	if err != nil {
		t.Fatalf("read events.go: %v", err)
	}
	swiftSrc, err := os.ReadFile(filepath.Join("..", "..", "mobile", "ios", "Versa", "Core", "CoreModels.swift"))
	if err != nil {
		t.Fatalf("read CoreModels.swift: %v", err)
	}

	goEvs := extractMatches(string(goSrc), `Ev\w+\s*=\s*"([^"]+)"`)
	goEvs = append(goEvs, castStateEvent)
	slices.Sort(goEvs)

	swText := string(swiftSrc)
	startIdx := strings.Index(swText, "switch frame.type {")
	if startIdx < 0 {
		t.Fatal("switch frame.type not found in CoreModels.swift")
	}
	endIdx := strings.Index(swText[startIdx:], "default:")
	if endIdx < 0 {
		t.Fatal("default: not found in CoreEvent.parse switch")
	}
	swiftEvs := extractMatches(swText[startIdx:startIdx+endIdx], `case\s+"([a-z][a-z0-9._]*)":`)
	if len(swiftEvs) == 0 {
		t.Fatal("no CoreEvent cases parsed from CoreModels.swift")
	}
	if !reflect.DeepEqual(goEvs, swiftEvs) {
		t.Errorf("iOS WS event mismatch: Go=%v vs Swift=%v", goEvs, swiftEvs)
	}
}
