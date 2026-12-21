package tvbox

import "testing"

func TestMergeConfigsDeduplicatesSitesAndLives(t *testing.T) {
	t.Parallel()
	c1 := &LoadedConfig{
		SourceURL: "https://a.example/tv.json",
		Sites: []Site{
			{Key: "s1", Name: "站A", Type: SiteCMSJSON, API: "https://api.one.test/vod"},
			{Key: "dup", Name: "站B", Type: SiteCMSJSON, API: "https://api.two.test/vod"},
		},
		Lives: []LiveSource{
			{Name: "直播1", URL: "https://live.example/1.m3u"},
		},
	}
	c2 := &LoadedConfig{
		SourceURL: "https://b.example/tv.json",
		Sites: []Site{
			// Duplicate API should be deduplicated
			{Key: "s1_copy", Name: "站A重复", Type: SiteCMSJSON, API: "https://api.one.test/vod"},
			// Same Key with different API should get disambiguated Key
			{Key: "dup", Name: "站C", Type: SiteCMSJSON, API: "https://api.three.test/vod"},
		},
		Lives: []LiveSource{
			{Name: "直播1重复", URL: "https://live.example/1.m3u"},
			{Name: "直播2", URL: "https://live.example/2.m3u"},
		},
	}

	merged := MergeConfigs([]*LoadedConfig{c1, c2})
	if merged.SourceURL != BuiltinAllSourcesURL {
		t.Fatalf("SourceURL = %q, want %q", merged.SourceURL, BuiltinAllSourcesURL)
	}
	if len(merged.Sites) != 3 {
		t.Fatalf("merged.Sites = %d, want 3: %+v", len(merged.Sites), merged.Sites)
	}
	if merged.Sites[1].Key == merged.Sites[2].Key {
		t.Fatalf("expected unique site keys on collision, both got %q", merged.Sites[1].Key)
	}
	if len(merged.Lives) != 2 {
		t.Fatalf("merged.Lives = %d, want 2: %+v", len(merged.Lives), merged.Lives)
	}
}

func TestMergeSearchHitsRanksRelevanceAndQualityFirst(t *testing.T) {
	t.Parallel()
	hits := []SearchHit{
		{
			SiteKey: "s1", SiteName: "源1",
			Items: []Vod{
				{ID: "1", Title: "三体 预告片解说", Remarks: "TC枪版"},
				{ID: "2", Title: "三体", Remarks: "TC抢先版"},
			},
		},
		{
			SiteKey: "s2", SiteName: "源2",
			Items: []Vod{
				{ID: "3", Title: "三体", Remarks: "4K 蓝光 完结 国语中字", CoverURL: "https://img/1.jpg"},
			},
		},
	}
	res := MergeSearchHits("三体", hits)
	if len(res) < 2 {
		t.Fatalf("expected >= 2 merged groups, got %d", len(res))
	}
	if res[0].Title != "三体" {
		t.Fatalf("top group = %q, want exact match 三体", res[0].Title)
	}
	if len(res[0].Hits) != 2 || res[0].Hits[0].ID != "3" {
		t.Fatalf("expected 4K 蓝光 hit first inside group, got %+v", res[0].Hits)
	}
}

func TestDiscoverFusedLive(t *testing.T) {
	if testing.Short() {
		t.Skip("skipping live discover fusion test in -short mode")
	}
	c := New(Config{})
	items, _, err := c.Discover(t.Context(), "movie_hot", 1, "")
	if err != nil {
		t.Fatalf("Discover movie_hot: %v", err)
	}
	sources := map[string]int{}
	for _, it := range items {
		sources[it.Source]++
	}
	t.Logf("movie_hot fused: total=%d sources=%v", len(items), sources)
	if len(sources) < 2 {
		t.Fatalf("expected multi-platform fused results, got sources=%v", sources)
	}

	gItems, _, err := c.Discover(t.Context(), "global_stream", 1, "")
	if err != nil {
		t.Fatalf("Discover global_stream: %v", err)
	}
	gSources := map[string]int{}
	for _, it := range gItems {
		gSources[it.Source]++
	}
	t.Logf("global_stream fused: total=%d sources=%v", len(gItems), gSources)
	if len(gItems) == 0 {
		t.Fatalf("global_stream returned 0 items")
	}
}
