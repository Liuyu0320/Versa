package media

import (
	"io"
	"net/http"
	"strings"
	"testing"
)

func TestLoopbackSuspendAndEnsureAliveRebindsAfterListenerClose(t *testing.T) {
	addr1, err := LoopbackAddr()
	if err != nil {
		t.Fatalf("LoopbackAddr: %v", err)
	}
	if addr1 == "" {
		t.Fatal("LoopbackAddr returned empty address")
	}

	// Register a static route to confirm route map survives Suspend/EnsureLoopbackAlive.
	localProxy.mu.Lock()
	localProxy.routes["lifecycle-test"] = &proxyRoute{
		addr:       addr1,
		staticBody: []byte("ok"),
		staticType: "text/plain",
	}
	localProxy.mu.Unlock()
	defer func() {
		localProxy.mu.Lock()
		delete(localProxy.routes, "lifecycle-test")
		localProxy.mu.Unlock()
	}()

	SuspendLoopback()

	// Simulate iOS reclaiming the listening socket while frozen in background.
	localProxy.mu.Lock()
	oldSrv := localProxy.srv
	oldLn := localProxy.ln
	localProxy.mu.Unlock()
	if oldSrv != nil {
		_ = oldSrv.Close()
	}
	if oldLn != nil {
		_ = oldLn.Close()
	}

	addr2, err := EnsureLoopbackAlive()
	if err != nil {
		t.Fatalf("EnsureLoopbackAlive: %v", err)
	}
	if addr2 == "" {
		t.Fatal("EnsureLoopbackAlive returned empty address")
	}

	resp, err := http.Get("http://" + addr2 + "/s/lifecycle-test/probe.txt")
	if err != nil {
		t.Fatalf("GET after rebind: %v", err)
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusOK || strings.TrimSpace(string(body)) != "ok" {
		t.Fatalf("GET after rebind = %d %q, want 200 ok", resp.StatusCode, string(body))
	}
}
