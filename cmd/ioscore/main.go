//go:build ios

// The CA store an app may read on iOS varies by sandbox: Go's HTTPS clients
// verify against the bundled roots when the system ones fail.
//go:debug x509usefallbackroots=1

// Command ioscore is libversa_core.a, the Versa iOS app's Go core: six C
// functions start, stop, trim, suspend, resume and free strings for
// internal/core inside the app's process. Build it with
// scripts/build-ios-core.sh (-buildmode=c-archive), which wraps it in
// VersaCore.xcframework with the header versa_core.h.
package main

/*
#include <stdlib.h>
*/
import "C"

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"runtime/debug"
	"strings"
	"sync"
	"unsafe"

	"douyin/internal/core"

	_ "golang.org/x/crypto/x509roots/fallback" // Registers the CA bundle used by Go HTTPS clients.
)

var (
	mu      sync.Mutex
	running *core.Core
)

func infoJSON(info core.Info) string {
	b, _ := json.Marshal(info)
	return string(b)
}

// VersaCoreStart starts the core once and returns its core.Info as JSON in a
// heap-allocated C string that the caller must release via VersaCoreFreeString.
//
//export VersaCoreStart
func VersaCoreStart(dataDir, cacheDir, configJSON *C.char) *C.char {
	return C.CString(startCore(C.GoString(dataDir), C.GoString(cacheDir), C.GoString(configJSON)))
}

func startCore(dataDir, cacheDir, configJSON string) (out string) {
	defer func() {
		if r := recover(); r != nil {
			out = infoJSON(core.Info{Error: fmt.Sprint("core panic: ", r)})
		}
	}()
	mu.Lock()
	defer mu.Unlock()
	if running != nil {
		return infoJSON(running.Info())
	}
	if err := os.MkdirAll(dataDir, 0o700); err == nil {
		if f, err := os.OpenFile(filepath.Join(dataDir, "crash.log"), os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o600); err == nil {
			_ = debug.SetCrashOutput(f, debug.CrashOptions{})
			f.Close() // SetCrashOutput keeps its own descriptor.
			debug.SetTraceback("all")
		}
	}
	var cfg core.Config
	if strings.TrimSpace(configJSON) != "" {
		if err := json.Unmarshal([]byte(configJSON), &cfg); err != nil {
			return infoJSON(core.Info{Error: "configJson: " + err.Error()})
		}
	}
	// iOS aggressively jetsams apps exceeding memory budgets: keep Go's heap
	// near 96 MiB and collect early alongside AVPlayer and cover image caches.
	debug.SetGCPercent(25)
	debug.SetMemoryLimit(96 << 20)
	c, err := core.Start(dataDir, cacheDir, cfg)
	if err != nil {
		return infoJSON(core.Info{Error: err.Error()})
	}
	running = c
	return infoJSON(c.Info())
}

//export VersaCoreStop
func VersaCoreStop() {
	mu.Lock()
	defer mu.Unlock()
	if running != nil {
		running.Stop()
		running = nil
	}
}

//export VersaCoreTrim
func VersaCoreTrim(level C.int) {
	mu.Lock()
	c := running
	mu.Unlock()
	if c != nil {
		c.Trim(int(level))
	} else {
		debug.FreeOSMemory()
	}
}

//export VersaCoreSuspend
func VersaCoreSuspend() {
	mu.Lock()
	c := running
	mu.Unlock()
	if c != nil {
		c.Suspend()
	}
}

// VersaCoreResume recovers the running core after iOS background suspension
// and returns its updated core.Info as JSON in a C string freed via
// VersaCoreFreeString.
//
//export VersaCoreResume
func VersaCoreResume() *C.char {
	return C.CString(resumeCore())
}

func resumeCore() (out string) {
	defer func() {
		if r := recover(); r != nil {
			out = infoJSON(core.Info{Error: fmt.Sprint("core panic: ", r)})
		}
	}()
	mu.Lock()
	c := running
	mu.Unlock()
	if c == nil {
		return infoJSON(core.Info{Error: "core not running"})
	}
	return infoJSON(c.Resume())
}

//export VersaCoreFreeString
func VersaCoreFreeString(s *C.char) {
	C.free(unsafe.Pointer(s))
}

func main() {}
