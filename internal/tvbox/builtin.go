package tvbox

import (
	"fmt"
	"strings"
)

const (
	// BuiltinAllSourcesURL is the virtual subscription URL that aggregates all
	// configured TVBox subscriptions and their sites/lives into one unified pool.
	BuiltinAllSourcesURL = "builtin://all-sources"
	// BuiltinAllSourcesName is the display name for the unified all-sources mode.
	BuiltinAllSourcesName = "全源聚合"

	// BuiltinCineFlowURL is the virtual subscription URL for the built-in
	// MacCMS JSON source pack ported from CineFlow.
	BuiltinCineFlowURL = "builtin://cineflow"
	// BuiltinCineFlowName is the default display name when adding the pack.
	BuiltinCineFlowName = "CineFlow 内置源"
)

type builtinSiteSpec struct {
	key  string
	name string
	api  string
}

// cineFlowSpecs mirrors CineFlow's RESOURCE_SOURCES (electron/main.cjs) and
// EXTRA_BUILTIN_SOURCES (electron/source-compat.cjs).
var cineFlowSpecs = []builtinSiteSpec{
	{key: "dyttzy", name: "电影天堂", api: "http://caiji.dyttzyapi.com/api.php/provide/vod"},
	{key: "ffzy", name: "非凡资源", api: "http://ffzy5.tv/api.php/provide/vod"},
	{key: "zy360", name: "360资源", api: "https://360zy.com/api.php/provide/vod"},
	{key: "zuid", name: "最大资源", api: "https://api.zuidapi.com/api.php/provide/vod"},
	{key: "wujin", name: "无尽资源", api: "https://api.wujinapi.me/api.php/provide/vod"},
	{key: "bfzy", name: "暴风资源", api: "https://bfzyapi.com/api.php/provide/vod"},
	{key: "lzi", name: "量子资源", api: "https://cj.lziapi.com/api.php/provide/vod"},
	{key: "ruyi", name: "如意资源", api: "https://cj.rycjapi.com/api.php/provide/vod"},
	{key: "1080zyk", name: "1080资源", api: "https://api.1080zyku.com/inc/apijson.php/"},
	{key: "aqyzy", name: "爱奇艺资源", api: "https://iqiyizyapi.com/api.php/provide/vod/"},
	{key: "myzy", name: "猫眼资源", api: "https://api.maoyanapi.top/api.php/provide/vod/"},
}

// BuiltinCineFlowSites returns a fresh slice of CineFlow's 11 built-in
// MacCMS JSON VOD sources.
func BuiltinCineFlowSites() []Site {
	sites := make([]Site, len(cineFlowSpecs))
	for i, spec := range cineFlowSpecs {
		sites[i] = Site{
			Key:         spec.key,
			Name:        spec.name,
			Type:        SiteCMSJSON,
			API:         spec.api,
			Searchable:  1,
			QuickSearch: 1,
			Filterable:  1,
			Changeable:  1,
		}
	}
	return sites
}

// BuiltinSubscription describes a verified built-in TVBox subscription URL.
type BuiltinSubscription struct {
	Name string
	URL  string
}

// BuiltinSubscriptions lists the verified built-in TVBox config sources merged
// from CineFlow and live-tested XiugouTV sources (dead/timeout URLs removed).
var BuiltinSubscriptions = []BuiltinSubscription{
	{Name: BuiltinAllSourcesName, URL: BuiltinAllSourcesURL},
	{Name: "春盈 / Fun 精选源（39站+40直播）", URL: "https://clun.top/fun.json"},
	{Name: BuiltinCineFlowName, URL: BuiltinCineFlowURL},
	{Name: "CYao 精选源", URL: "https://cyao2q.github.io/files/m.json"},
	{Name: "摸鱼 4K 源", URL: "https://6800.kstore.vip/fish.json"},
	{Name: "阳光 4K 源", URL: "https://9877.kstore.space/sun.json"},
	{Name: "饭太硬主线", URL: "http://www.饭太硬.cc/tv"},
	{Name: "饭太硬镜像", URL: "https://fty.888484.xyz/tv"},
	{Name: "肥猫主线", URL: "http://肥猫.net/tv"},
	{Name: "IP 精选源", URL: "https://124.71.19.220/c/1"},
}

// BuiltinCineFlowConfig builds the LoadedConfig for BuiltinCineFlowURL.
func BuiltinCineFlowConfig() *LoadedConfig {
	sites := BuiltinCineFlowSites()
	return &LoadedConfig{
		SourceURL: BuiltinCineFlowURL,
		Sites:     sites,
		Lives: []LiveSource{
			{Name: "IPTV 高清直播（337台）", URL: "https://live.hacks.tools/tv/iptv4.m3u"},
		},
		Diag: LoadDiagnostics{
			TotalSites:     len(sites),
			SupportedSites: len(sites),
		},
	}
}

// IsBuiltinCineFlowURL reports whether raw refers to the built-in CineFlow pack.
func IsBuiltinCineFlowURL(raw string) bool {
	return strings.EqualFold(strings.TrimSpace(raw), BuiltinCineFlowURL)
}

// IsBuiltinAllSourcesURL reports whether raw refers to the unified all-sources mode.
func IsBuiltinAllSourcesURL(raw string) bool {
	return strings.EqualFold(strings.TrimSpace(raw), BuiltinAllSourcesURL)
}

// MergeConfigs combines multiple loaded TVBox subscriptions into a single
// deduplicated LoadedConfig (sites, live playlists, parses, ads, flags) so the
// user never has to switch between subscriptions or sites manually.
func MergeConfigs(configs []*LoadedConfig) *LoadedConfig {
	out := &LoadedConfig{
		SourceURL: BuiltinAllSourcesURL,
	}
	seenAPI := make(map[string]bool)
	seenKey := make(map[string]int)
	seenLive := make(map[string]bool)
	seenParse := make(map[string]bool)
	seenFlag := make(map[string]bool)

	for _, cfg := range configs {
		if cfg == nil {
			continue
		}
		out.Diag.TotalSites += cfg.Diag.TotalSites
		for _, s := range cfg.Sites {
			api := strings.TrimSpace(s.API)
			if api == "" || (!s.Type.Supported() && s.Type != SiteSpider) {
				continue
			}
			apiNorm := strings.ToLower(api)
			if seenAPI[apiNorm] {
				continue
			}
			seenAPI[apiNorm] = true
			key := strings.TrimSpace(s.Key)
			if key == "" {
				key = fmt.Sprintf("site-%d", len(out.Sites)+1)
			}
			if n := seenKey[key]; n > 0 {
				seenKey[key] = n + 1
				s.Key = fmt.Sprintf("%s#%d", key, n+1)
			} else {
				seenKey[key] = 1
				s.Key = key
			}
			out.Sites = append(out.Sites, s)
		}
		for _, lv := range cfg.Lives {
			u := strings.TrimSpace(lv.URL)
			if u == "" || seenLive[u] {
				continue
			}
			seenLive[u] = true
			out.Lives = append(out.Lives, lv)
		}
		for _, p := range cfg.Parses {
			u := strings.TrimSpace(p.URL)
			if u == "" || seenParse[u] {
				continue
			}
			seenParse[u] = true
			out.Parses = append(out.Parses, p)
		}
		for _, fl := range cfg.Flags {
			if fl != "" && !seenFlag[fl] {
				seenFlag[fl] = true
				out.Flags = append(out.Flags, fl)
			}
		}
	}
	out.Diag.SupportedSites = len(out.Sites)
	if out.Diag.TotalSites < len(out.Sites) {
		out.Diag.TotalSites = len(out.Sites)
	}
	return out
}
