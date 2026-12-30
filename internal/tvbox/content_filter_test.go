package tvbox

import "testing"

func TestAdultContentFilterPrecision(t *testing.T) {
	t.Parallel()

	// Sites that MUST be filtered when ContentRestrict is ON.
	adultSites := []Site{
		{Key: "avzy", Name: "老司机资源", API: "https://example.com/api.php/provide/vod"},
		{Key: "normal", Name: "成人福利影院", API: "https://example.com/api"},
		{Key: "s3", Name: "普通站", API: "https://madou.example.com/api.php/provide/vod"},
		{Key: "s4", Name: "18+ HD Porn", API: "https://example.com/vod"},
		{Key: "s5", Name: "麻豆传媒专区", API: "https://example.com/vod"},
		{Key: "s6", Name: "里番动漫", API: "https://example.com/vod"},
		{Key: "s7", Name: "美少女", API: "https://example.com/vod"},
		{Key: "s8", Name: "香奶 | 采集", API: "https://example.com/vod"},
		{Key: "s9", Name: "沙鱼 | 采集", API: "https://example.com/vod"},
		{Key: "s10", Name: "番号 | 采集", API: "https://example.com/vod"},
		{Key: "s11", Name: "155 | 采集", API: "https://example.com/vod"},
		{Key: "s12", Name: "水机 | 采集", API: "https://example.com/vod"},
		{Key: "s13", Name: "精品 | 采集", API: "https://example.com/vod"},
	}
	for _, s := range adultSites {
		if !IsAdultSite(s) {
			t.Errorf("expected IsAdultSite(%+v) = true", s)
		}
	}

	// Normal sites that MUST NOT be filtered (no false positives!).
	safeSites := []Site{
		{Key: "ffzy", Name: "非凡资源", API: "https://ffzy5.tv/api.php/provide/vod"},
		{Key: "lzi", Name: "量子资源", API: "https://cj.lziapi.com/api.php/provide/vod"},
		{Key: "java_vod", Name: "Avatar 4K 影视", API: "https://travel.example.com/api"},
		{Key: "marvel", Name: "Brave Movie Hub", API: "https://wave.example.com/vod"},
		{Key: "911tv", Name: "911 急救剧场", API: "https://example.com/1991/vod"},
	}
	for _, s := range safeSites {
		if IsAdultSite(s) {
			t.Errorf("unexpected false positive IsAdultSite(%+v) = true", s)
		}
	}

	// Categories: adult vs non-adult (including romance, horror, thriller, crime).
	cats := []Category{
		{ID: "1", Name: "动作片"},
		{ID: "2", Name: "爱情片"},
		{ID: "3", Name: "恐怖片"},
		{ID: "4", Name: "犯罪片"},
		{ID: "5", Name: "伦理片"},
		{ID: "6", Name: "福利片"},
		{ID: "7", Name: "伦理"},
		{ID: "8", Name: "日本无码"},
		{ID: "9", Name: "纪录片"},
		{ID: "10", Name: "悬疑惊悚"},
		{ID: "11", Name: "韩国伦理"},
		{ID: "12", Name: "港台伦理"},
		{ID: "13", Name: "国产福利"},
		{ID: "14", Name: "美女热舞"},
		{ID: "15", Name: "3D动漫"},
	}
	keptCats := FilterAdultCategories(cats)
	if len(keptCats) != 7 {
		t.Fatalf("FilterAdultCategories kept %d categories (%+v), want 7", len(keptCats), keptCats)
	}

	// VOD items: adult vs normal movies/dramas.
	vods := []Vod{
		{ID: "1", Title: "阿凡达 Avatar: The Way of Water", TypeName: "科幻片"},
		{ID: "2", Title: "肖申克的救赎", TypeName: "剧情片"},
		{ID: "3", Title: "狂飙", TypeName: "国产剧"},
		{ID: "4", Title: "咒怨", TypeName: "恐怖片"},
		{ID: "5", Title: "某部普通爱情电影", TypeName: "爱情片"},
		{ID: "6", Title: "某部无码精选", TypeName: "电影"},
		{ID: "7", Title: "普通标题", TypeName: "伦理片"},
		{ID: "8", Title: "Hentai Special R18", TypeName: "动漫"},
		{ID: "9", Title: "18岁的天空", TypeName: "国产剧"},
		{ID: "10", Title: "SSIS-888 新作", TypeName: "电影"},
		{ID: "11", Title: "FC2-PPV-1234567", TypeName: "电影"},
		{ID: "12", Title: "MD-0123 剧情", TypeName: "电影"},
		{ID: "13", Title: "普通标题", TypeName: "韩国伦理"},
		{ID: "14", Title: "动物福利纪录片", TypeName: "纪录片"},
		{ID: "15", Title: "GANA-2866 マジ軟派", TypeName: "推荐"},
		{ID: "16", Title: "最新网曝事件站长推荐", TypeName: "推荐"},
		{ID: "17", Title: "国模遭猥琐眼镜摄影师", TypeName: "推荐"},
	}
	keptVods := FilterAdultVods(vods)
	if len(keptVods) != 7 {
		t.Fatalf("FilterAdultVods kept %d items (%+v), want 7", len(keptVods), keptVods)
	}

	// Dynamic content-based site classification: disguised adult site vs mainstream site with 1 adult tab.
	disguisedAdultHome := &HomeResult{
		Categories: []Category{{ID: "1", Name: "国产精品"}, {ID: "2", Name: "日本无码"}, {ID: "3", Name: "人妻熟女"}},
	}
	if !IsAdultHomeResult(disguisedAdultHome) {
		t.Fatal("expected disguised adult HomeResult to be detected as adult")
	}
	mainstreamHome := &HomeResult{
		Categories: []Category{
			{ID: "1", Name: "电影"}, {ID: "2", Name: "连续剧"}, {ID: "3", Name: "综艺"},
			{ID: "4", Name: "动漫"}, {ID: "5", Name: "伦理片"}, {ID: "6", Name: "动作片"},
		},
	}
	if IsAdultHomeResult(mainstreamHome) {
		t.Fatal("unexpected false positive: mainstream site with 1 adult tab flagged as adult site")
	}

	// Live groups & channels.
	groups := []LiveGroup{
		{Name: "央视", Channels: []LiveChannel{{Name: "CCTV-1 综合"}, {Name: "CCTV-6 电影"}}},
		{Name: "午夜福利", Channels: []LiveChannel{{Name: "频道1"}}},
		{Name: "综合", Channels: []LiveChannel{{Name: "凤凰中文"}, {Name: "18+ 成人频道"}}},
	}
	keptGroups := FilterAdultLiveGroups(groups)
	if len(keptGroups) != 2 {
		t.Fatalf("FilterAdultLiveGroups kept %d groups (%+v), want 2", len(keptGroups), keptGroups)
	}
	if len(keptGroups[1].Channels) != 1 || keptGroups[1].Channels[0].Name != "凤凰中文" {
		t.Fatalf("expected only 凤凰中文 in 综合 group, got %+v", keptGroups[1].Channels)
	}
}

func TestStoreContentRestrictDefaultAndToggle(t *testing.T) {
	t.Parallel()
	s := NewStore(t.TempDir())
	if !s.LoadState().ContentRestricted() {
		t.Fatal("ContentRestricted() should default to true")
	}
	st, err := s.SetContentRestrict(false)
	if err != nil {
		t.Fatalf("SetContentRestrict(false): %v", err)
	}
	if st.ContentRestricted() {
		t.Fatal("expected ContentRestricted() = false after toggle")
	}
	// Reload from disk to verify persistence.
	s2 := NewStore(s.dir)
	if s2.LoadState().ContentRestricted() {
		t.Fatal("expected persisted ContentRestricted() = false")
	}
}
