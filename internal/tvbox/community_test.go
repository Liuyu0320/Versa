package tvbox

import "testing"

func TestIsShareablePublicSourceURL(t *testing.T) {
	t.Parallel()
	cases := []struct {
		url  string
		want bool
	}{
		{"https://6800.kstore.vip/fish.json", true},
		{"http://www.饭太硬.cc/tv", true},
		{"builtin://all-sources", false},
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
