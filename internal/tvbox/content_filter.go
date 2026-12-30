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
		"伦理片", "理论片", "福利片", "福利视频", "午夜福利", "午夜影院", "午夜剧场", "午夜直播", "午夜片",
		"韩国伦理", "日本伦理", "香港伦理", "港台伦理", "台湾伦理", "欧美伦理", "伦理电影", "伦理剧",
		"国产福利", "日韩福利", "欧美福利", "美女福利", "福利电影", "福利剧", "深夜福利", "宅男福利",
		"三级电影", "香港三级", "韩国三级", "日本三级", "港产三级", "台湾三级", "三级艳情", "艳情片", "风月片",
		"色情电影", "情色电影", "情色片", "色情片", "成人电影", "成人视频", "成人片", "成人动漫", "成人频道",
		"里番", "裏番", "里番动画", "禁漫", "本子", "工口", "肉番", "h动漫", "h漫", "绅士番", "禁番",
		"无码", "有码", "中文字幕av", "日本av", "国产av", "欧美av", "韩国av", "日韩av", "av女优", "av解说",
		"国产自拍", "偷拍自拍", "国产传媒", "国产情色", "欧美性爱", "日韩性爱",
		"人妻熟女", "少妇人妻", "制服诱惑", "丝袜美腿", "美腿丝袜", "主播秀色", "主播大秀", "大秀直播", "色播",
		"美女热舞", "性感写真", "抖阴", "探花", "约炮", "国模", "网曝", "黑料", "门事件", "福利姬",
		"色站", "涩站", "撸管", "老司机", "羞羞", "啪啪", "做爱", "性爱", "群p", "乱伦", "强奸", "迷奸", "调教",
		"捆绑调教", "sm调教", "痴汉", "凌辱", "肛交", "口交", "颜射", "潮吹", "内射", "中出",
		"巨乳", "爆乳", "美乳", "丰乳", "白虎", "嫩逼", "操逼", "自慰", "喷水", "淫荡", "骚逼", "母狗", "绿帽", "换妻", "猥琐", "偷窥", "抄底", "走光", "露点", "无圣光",
		"波多野", "苍井空", "肉蒲团", "玉蒲团",
		"麻豆传媒", "麻豆视频", "91制片厂", "91传媒", "天美传媒", "星空无限传媒", "果冻传媒", "精东影业", "蜜桃影像", "皇家华人", "糖心vlog", "杏吧",
		"十八禁", "18禁", "禁片", "限制级", "r级",
	}

	// Extra category or site-name adult terms (applied to CMS category tabs,
	// site names, VOD TypeName, and IPTV group names — never to normal movie
	// titles so normal films aren't falsely hit).
	adultCategoryOrSiteTerms = []string{
		"伦理", "福利", "理论", "写真", "热舞", "诱惑", "激情", "夜色", "午夜",
		"日本有码", "日本无码", "中文字幕", "欧美情色", "动漫精品", "成人动漫", "国产精品",
		"偷拍", "自拍", "熟女", "人妻", "少妇", "巨乳", "丝袜", "制服", "情趣", "大秀",
		"SM", "性爱", "情色", "色情", "三级", "女优", "网红主播", "美女主播", "极品美女",
		// Well-known Chinese adult TVBox CMS site names & aggregator prefixes
		"美少女", "香奶", "奶香", "沙鱼", "鲨鱼", "番号", "水机", "玉兔", "奥斯卡",
		"色南国", "色猫", "辣椒", "老鸭", "草榴", "森林", "滴滴", "杏吧", "抖阴",
		"麻豆", "糖心", "探花", "国模", "网曝", "黑料", "吃瓜", "精品|采集", "精品 | 采集",
		"155|采集", "155 | 采集", "155资源", "91资源",
	}

	// Whole-word ASCII / alphanumeric adult tokens (word-bounded so "Avatar",
	// "Java", "Save", "Wave", "Brave", "Marvel", "Travel", "911", "1991" never match).
	adultTokenRe = regexp.MustCompile(`(?i)(?:^|[^a-z0-9])(porn|pornhub|xvideos|xnxx|xhamster|redtube|youporn|hentai|nsfw|xxx|r18|r-18|18\+|adult|erotic|jav|javhd|javbus|javdb|fc2|uncensored|censored|camgirl|stripchat|chaturbate|brazzers|onlyfans|sex|sexy|av)(?:$|[^a-z0-9])`)

	// Standard JAV & domestic adult studio catalog codes (e.g. SSIS-123, IPX-456, GANA-2866, FC2-PPV-123456, MD-0123).
	javCodeRe = regexp.MustCompile(`(?i)(?:^|[^a-z0-9])(ssis|ssni|snis|sone|ipx|ipzz|ipz|abp|abw|abf|midv|mide|miaa|meyd|pred|start|stars|sdde|sdnm|sdjs|jul|juq|jur|juy|cawd|ebod|ebwh|hnd|hmn|dldss|fsdss|fns|gana|siro|luxu|mium|maan|ntk|ara|adn|atid|shkd|rbd|nsfs|same|dass|waaa|mimk|blk|pppd|pppe|vrtm|gvh|venx|roe|mond|vec|docp|nhdtb|mcsr|fc2[-_ ]?ppv|heyzo|carib|tokyo[-_ ]?hot|1pondo|md[-_ ]?0\d|mky[-_ ]|tmw[-_ ]|xk[-_ ]?8\d|mtvq|pmc[-_ ]?0\d|jvid|swag)[-_ ]?\d{2,6}(?:$|[^a-z0-9])`)

	// Explicit adult domain/path hints in site keys or API URLs.
	adultURLRe = regexp.MustCompile(`(?i)(?:^|[./_-])(porn|xxx|hentai|nsfw|jav|18\+|r18|adult|se8|91porn|91zy|155zy|155api|madou|huangse|fuli|lunli|avzy|avdb|sezy|sebo|sewu|seku|hsck|lebo|senlin|didi|caoliu|aosika|jkun|siwa|shayu|naixiang|xiangnai|msnii|meishaonv|fanhao|yutu|tangxin|xingba|lajiao|shuiji|jingpin)(?:$|[./_-])`)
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
	return adultTokenRe.MatchString(low) || javCodeRe.MatchString(low)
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
	for _, kw := range adultCategoryOrSiteTerms {
		kwLow := strings.ToLower(kw)
		if strings.Contains(low, kwLow) {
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
// category label (TypeName), site metadata, title, or remarks.
func IsAdultVod(v Vod) bool {
	if matchesAdultCategoryOrSite(v.TypeName) || matchesAdultCategoryOrSite(v.SiteName) {
		return true
	}
	if adultURLRe.MatchString(v.SiteKey) {
		return true
	}
	if matchesAdultCore(v.Title) || matchesAdultCore(v.Remarks) {
		return true
	}
	return false
}

// IsAdultHomeResult inspects a site's fetched HomeResult (categories and sample
// items) to detect disguised adult/pornographic sites whose site name/URL looks
// benign (e.g. "美少女", "精品 | 采集"). Normal mainstream sites that merely include
// 1-2 adult tabs among 15+ regular movie/TV tabs are NOT flagged as adult sites.
func IsAdultHomeResult(home *HomeResult) bool {
	if home == nil {
		return false
	}
	if len(home.Categories) > 0 {
		adultCats := 0
		for _, c := range home.Categories {
			if IsAdultCategory(c) {
				adultCats++
			}
		}
		// If every category is adult (leaving 0 normal categories) or >= 40% are adult,
		// the entire site is an adult/pornographic CMS.
		if adultCats == len(home.Categories) || (len(home.Categories) >= 3 && adultCats*100 >= len(home.Categories)*40) {
			return true
		}
	}
	if len(home.Items) >= 4 {
		adultItems := 0
		for _, it := range home.Items {
			if IsAdultVod(it) {
				adultItems++
			}
		}
		if adultItems*100 >= len(home.Items)*30 {
			return true
		}
	}
	return false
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
