package tvbox

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestIsShareablePublicSourceURL(t *testing.T) {
	t.Parallel()
	cases := []struct {
		url  string
		want bool
	}{
		{"https://6800.kstore.vip/fish.json", true},
		{"http://www.饭太硬.cc/tv", true},
		{"builtin://all-sources", false},
		{"builtin://cineflow", false},
		{"file:///C:/tv.json", false},
		{"http://localhost:8080/tv.json", false},
		{"http://127.0.0.1:9978/tv.json", false},
		{"http://192.168.1.10/tv.json", false},
		{"http://10.0.0.5/tv.json", false},
		{"https://user:pass@example.com/tv.json", false},
		{"https://example.com/tv.json?token=secret123", false},
		{"https://example.com/tv.json?auth=abc", false},
		{"https://example.com/tv.json?api_key=xyz", false},
	}
	for _, tc := range cases {
		if got := IsShareablePublicSourceURL(tc.url); got != tc.want {
			t.Errorf("IsShareablePublicSourceURL(%q) = %v, want %v", tc.url, got, tc.want)
		}
	}
}

func TestEmbeddedCommunitySourceURLs(t *testing.T) {
	t.Parallel()
	urls := EmbeddedCommunitySourceURLs()
	if len(urls) == 0 {
		t.Fatal("expected embedded community_sources.json to contain at least one valid URL")
	}
	for _, u := range urls {
		if !IsShareablePublicSourceURL(u) {
			t.Errorf("embedded URL %q failed public validation", u)
		}
	}
}

func TestSubmitCommunitySourceWithKind(t *testing.T) {
	var got map[string]string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		defer r.Body.Close()
		if err := json.NewDecoder(r.Body).Decode(&got); err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte(`{"ok":true}`))
	}))
	defer srv.Close()

	prev := CommunitySubmitEndpoint
	CommunitySubmitEndpoint = srv.URL
	defer func() { CommunitySubmitEndpoint = prev }()

	// Built-in/curated URLs and private URLs must be skipped silently.
	if ok, err := SubmitCommunitySourceWithKind(t.Context(), "sub", "https://6800.kstore.vip/fish.json", "摸鱼", "1.0.0"); ok || err != nil {
		t.Fatalf("curated URL should be skipped: ok=%v err=%v", ok, err)
	}
	if ok, err := SubmitCommunitySourceWithKind(t.Context(), "live", "http://192.168.1.2/live.m3u", "内网", "1.0.0"); ok || err != nil {
		t.Fatalf("private live URL should be skipped: ok=%v err=%v", ok, err)
	}

	// New public live M3U URL must be submitted with kind="live".
	ok, err := SubmitCommunitySourceWithKind(t.Context(), "live", "https://example.org/public-iptv.m3u", "公共直播", "1.0.28")
	if err != nil || !ok {
		t.Fatalf("expected live submission to succeed: ok=%v err=%v", ok, err)
	}
	if got["kind"] != "live" || got["url"] != "https://example.org/public-iptv.m3u" || got["name"] != "公共直播" {
		t.Fatalf("unexpected relay payload: %+v", got)
	}
}

func TestFetchCommunityManifestConcurrentMirrors(t *testing.T) {
	good := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{
			"updatedAt":"2026-12-28T00:00:00Z",
			"sources":[{"name":"公测源","url":"https://example.org/tv.json"},{"name":"私密源","url":"https://example.org/priv.json?token=abc"}],
			"lives":[{"name":"公测直播","url":"https://example.org/live.m3u"}]
		}`))
	}))
	defer good.Close()

	bad := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.Error(w, "bad gateway", http.StatusBadGateway)
	}))
	defer bad.Close()

	prev := communityManifestURLs
	communityManifestURLs = []string{bad.URL, good.URL}
	defer func() { communityManifestURLs = prev }()

	m, err := FetchCommunityManifest(t.Context())
	if err != nil {
		t.Fatalf("FetchCommunityManifest: %v", err)
	}
	if len(m.Sources) != 1 || m.Sources[0].URL != "https://example.org/tv.json" {
		t.Fatalf("unexpected sources: %+v", m.Sources)
	}
	if len(m.Lives) != 1 || m.Lives[0].URL != "https://example.org/live.m3u" {
		t.Fatalf("unexpected lives: %+v", m.Lives)
	}
}

func TestSearchDiscoverMoodsLive(t *testing.T) {
	if testing.Short() {
		t.Skip("live network test")
	}
	c := New(Config{})
	for _, mood := range []string{"悬疑烧脑", "科幻", "喜剧解压", "催泪"} {
		items, err := c.SearchDiscover(t.Context(), mood, "")
		t.Logf("mood=%s count=%d err=%v", mood, len(items), err)
		if len(items) == 0 {
			t.Errorf("mood %q returned 0 items (err=%v)", mood, err)
		}
	}
}
