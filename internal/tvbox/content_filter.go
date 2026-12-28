package tvbox

import (
	"regexp"
	"strings"
)

// Adult / pornographic-ONLY content filter for TVBox sources.
// Deliberately scoped strictly to pornographic / sexually explicit adult content
// so normal movies, dramas, romance, thriller, horror, crime, war, anime, and
// documentaries are never falsely hidden.

var (
	// Unambiguous Chinese / CJK pornographic & adult-industry terms used across
	// TVBox sites, CMS categories, VOD titles, and IPTV playlists.
	adultCJKSubstrings = []string{
		"成人", "色情", "黄片", "毛片", "情色", "三级片", "三级",
		"伦理片", "理论片", "福利片", "福利视频", "午夜福利", "午夜影院", "午夜剧场", "午夜直播",
		"里番", "禁漫", "本子", "工口", "肉番",
		"无码", "有码", "中文字幕av", "日本av", "国产av", "欧美av", "韩国av", "av女优", "av解说",
		"国产自拍", "偷拍自拍", "国产传媒", "国产情色", "欧美性爱", "日韩性爱",
		"人妻熟女", "少妇人妻", "制服诱惑", "丝袜美腿", "美腿丝袜", "主播秀色", "大秀直播", "色播",
		"色站", "涩站", "撸管", "老司机", "羞羞", "啪啪", "做爱", "性爱", "群p", "乱伦", "强奸", "迷奸", "调教", "巨乳", "波多野", "苍井空",
		"麻豆传媒", "麻豆视频", "91制片厂", "91传媒", "天美传媒", "星空无限传媒", "果冻传媒", "精东影业", "蜜桃影像", "皇家华人", "糖心vlog", "杏吧",
		"十八禁", "18禁", "禁片", "限制级",
	}

	// Extra category-exact or site-name-only adult terms (e.g. "伦理" / "福利" as
	// standalone TVBox CMS category names or site labels, without affecting
	// normal movie titles that happen to contain "福利" like "动物福利").
	adultCategoryOrSiteExact = []string{
		"伦理", "福利", "理论", "写真", "美女写真", "热舞写真", "诱惑", "激情", "夜色",
		"日本有码", "日本无码", "中文字幕", "欧美情色", "动漫精品", "成人动漫", "国产精品",
		"偷拍", "自拍", "熟女", "人妻", "巨乳", "丝袜", "制服", "SM", "性爱", "情色",
	}

	// Whole-word ASCII / alphanumeric adult tokens (word-bounded so "Avatar",
	// "Java", "Save", "Wave", "Brave", "Marvel", "Travel", "911", "1991" never match).
	adultTokenRe = regexp.MustCompile(`(?i)(?:^|[^a-z0-9])(porn|pornhub|xvideos|xnxx|xhamster|redtube|youporn|hentai|nsfw|xxx|r18|r-18|18\+|adult|erotic|jav|javhd|javbus|javdb|fc2|uncensored|censored|camgirl|stripchat|chaturbate|brazzers|onlyfans|sex|sexy|av)(?:$|[^a-z0-9])`)

	// Explicit adult domain/path hints in site keys or API URLs.
	adultURLRe = regexp.MustCompile(`(?i)(?:^|[./_-])(porn|xxx|hentai|nsfw|jav|18\+|r18|adult|se8|91porn|madou|huangse|fuli|lunli|avzy|sezy|hsck|lebo|senlin|didi|caoliu)(?:$|[./_-])`)
)

func matchesAdultCore(text string) bool {
	s := strings.TrimSpace(text)
	if s == "" {
		return false
	}
	low := strings.ToLower(s)
	for _, kw := range adultCJKSubstrings {
		if strings.Contains(low, kw) {
			return true
		}
	}
	return adultTokenRe.MatchString(low)
}

func matchesAdultCategoryOrSite(text string) bool {
	if matchesAdultCore(text) {
		return true
	}
	s := strings.TrimSpace(text)
	if s == "" {
		return false
	}
	low := strings.ToLower(s)
	for _, kw := range adultCategoryOrSiteExact {
		kwLow := strings.ToLower(kw)
		if low == kwLow || strings.Contains(low, kwLow+"片") || strings.Contains(low, kwLow+"区") ||
			strings.Contains(low, kwLow+"站") || strings.Contains(low, kwLow+"资源") ||
			strings.Contains(low, kwLow+"影院") || strings.Contains(low, kwLow+"影视") ||
			strings.Contains(low, kwLow+"直播") || strings.Contains(low, kwLow+"频道") {
			return true
		}
	}
	return false
}

// IsAdultSite reports whether a TVBox site is an adult/pornographic source.
func IsAdultSite(s Site) bool {
	if matchesAdultCategoryOrSite(s.Name) || matchesAdultCore(s.Key) {
		return true
	}
	if adultURLRe.MatchString(s.Key) || adultURLRe.MatchString(s.API) {
		return true
	}
	return false
}

// IsAdultCategory reports whether a TVBox site category is an adult/pornographic category.
func IsAdultCategory(cat Category) bool {
	return matchesAdultCategoryOrSite(cat.Name)
}

// IsAdultVod reports whether a VOD item is adult/pornographic based on its
// category label (TypeName) or title.
func IsAdultVod(v Vod) bool {
	if matchesAdultCategoryOrSite(v.TypeName) {
		return true
	}
	return matchesAdultCore(v.Title)
}

// IsAdultLiveGroup reports whether an IPTV live group name is adult/pornographic.
func IsAdultLiveGroup(name string) bool {
	return matchesAdultCategoryOrSite(name)
}

// IsAdultLiveChannel reports whether an IPTV live channel is adult/pornographic.
func IsAdultLiveChannel(groupName string, ch LiveChannel) bool {
	if IsAdultLiveGroup(groupName) {
		return true
	}
	if matchesAdultCategoryOrSite(ch.Name) {
		return true
	}
	return false
}

// FilterAdultSites returns sites with adult/pornographic sites removed.
func FilterAdultSites(sites []Site) []Site {
	out := make([]Site, 0, len(sites))
	for _, s := range sites {
		if !IsAdultSite(s) {
			out = append(out, s)
		}
	}
	return out
}

// FilterAdultCategories returns categories with adult/pornographic tabs removed.
func FilterAdultCategories(cats []Category) []Category {
	out := make([]Category, 0, len(cats))
	for _, c := range cats {
		if !IsAdultCategory(c) {
			out = append(out, c)
		}
	}
	return out
}

// FilterAdultVods returns VOD items with adult/pornographic entries removed.
func FilterAdultVods(items []Vod) []Vod {
	out := make([]Vod, 0, len(items))
	for _, v := range items {
		if !IsAdultVod(v) {
			out = append(out, v)
		}
	}
	return out
}

// FilterAdultLiveGroups returns live groups and channels with adult/pornographic
// entries removed. Groups that become empty are omitted.
func FilterAdultLiveGroups(groups []LiveGroup) []LiveGroup {
	out := make([]LiveGroup, 0, len(groups))
	for _, g := range groups {
		if IsAdultLiveGroup(g.Name) {
			continue
		}
		chs := make([]LiveChannel, 0, len(g.Channels))
		for _, ch := range g.Channels {
			if !IsAdultLiveChannel(g.Name, ch) {
				chs = append(chs, ch)
			}
		}
		if len(chs) > 0 {
			g.Channels = chs
			out = append(out, g)
		}
	}
	return out
}
