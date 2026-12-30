package tvbox

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"strings"
	"sync"
	"time"

	"douyin/internal/iqiyi"
	"douyin/internal/mgtv"
	"douyin/internal/tencent"
)

// fuseDiscover blends the primary Douban/TMDB shelf with live homepage
// recommendations from Tencent Video, iQIYI, MangoTV, and global streaming
// charts (Apple TV / iTunes Top Movies & TV) into one deduplicated, balanced
// hot feed.
func (c *Client) fuseDiscover(ctx context.Context, catID string, page int, primary []DiscoverItem) []DiscoverItem {
	type bucket struct {
		items []DiscoverItem
	}
	var jobs []func(context.Context) []DiscoverItem

	// Primary Douban/TMDB items always participate.
	if len(primary) > 0 {
		p := primary
		jobs = append(jobs, func(context.Context) []DiscoverItem { return p })
	}

	// Domestic streaming homepage recommendations (Tencent / iQIYI / MangoTV)
	txCh, iqCh, mgCh, isTV := domesticChannelsForShelf(catID)
	if txCh != "" {
		jobs = append(jobs, func(ctx context.Context) []DiscoverItem {
			return fetchTencentDiscover(ctx, txCh, page, isTV)
		})
	}
	if iqCh != "" {
		jobs = append(jobs, func(ctx context.Context) []DiscoverItem {
			return fetchIQiyiDiscover(ctx, iqCh, page, isTV)
		})
	}
	if mgCh > 0 {
		jobs = append(jobs, func(ctx context.Context) []DiscoverItem {
			return fetchMGTVDiscover(ctx, mgCh, page, isTV)
		})
	}

	// Global streaming hot charts (Netflix + Apple TV / Hollywood & overseas hits)
	switch catID {
	case "movie_hot":
		if page == 1 {
			jobs = append(jobs,
				func(ctx context.Context) []DiscoverItem { return fetchNetflixDiscover(ctx, c, false, 10) },
				func(ctx context.Context) []DiscoverItem { return fetchAppleTVDiscover(ctx, "tw", false, 12) },
			)
		}
	case "tv_hot":
		if page == 1 {
			jobs = append(jobs,
				func(ctx context.Context) []DiscoverItem { return fetchNetflixDiscover(ctx, c, true, 12) },
			)
		}
	case "tv_us":
		if page == 1 {
			jobs = append(jobs,
				func(ctx context.Context) []DiscoverItem { return fetchNetflixDiscover(ctx, c, true, 14) },
				func(ctx context.Context) []DiscoverItem { return fetchAppleTVDiscover(ctx, "us", true, 12) },
			)
		}
	case "global_stream":
		if page == 1 {
			jobs = append(jobs,
				func(ctx context.Context) []DiscoverItem { return fetchNetflixDiscover(ctx, c, true, 16) },
				func(ctx context.Context) []DiscoverItem { return fetchNetflixDiscover(ctx, c, false, 12) },
				func(ctx context.Context) []DiscoverItem { return fetchAppleTVDiscover(ctx, "tw", false, 18) },
				func(ctx context.Context) []DiscoverItem { return fetchAppleTVDiscover(ctx, "us", true, 14) },
				func(ctx context.Context) []DiscoverItem {
					items, _ := c.doubanShelf(ctx, true, "美剧", "recommend", 1)
					return items
				},
				func(ctx context.Context) []DiscoverItem {
					items, _ := c.doubanShelf(ctx, true, "英剧", "recommend", 1)
					return items
				},
			)
		} else {
			jobs = append(jobs,
				func(ctx context.Context) []DiscoverItem {
					items, _ := c.doubanShelf(ctx, true, "美剧", "recommend", page)
					return items
				},
				func(ctx context.Context) []DiscoverItem {
					items, _ := c.doubanShelf(ctx, false, "欧美", "recommend", page)
					return items
				},
			)
		}
	}

	if len(jobs) == 0 {
		return primary
	}

	buckets := make([]bucket, len(jobs))
	var wg sync.WaitGroup
	for i, fn := range jobs {
		i, fn := i, fn
		wg.Add(1)
		go func() {
			defer wg.Done()
			subCtx, cancel := context.WithTimeout(ctx, 2800*time.Millisecond)
			defer cancel()
			buckets[i].items = fn(subCtx)
		}()
	}
	wg.Wait()

	// Round-robin interleave across platforms with title deduplication so every
	// row displays a rich, balanced mix of Douban + Tencent + iQIYI + MGTV + Global.
	seen := make(map[string]bool)
	var out []DiscoverItem
	cursors := make([]int, len(buckets))
	for {
		progressed := false
		for i := range buckets {
			for cursors[i] < len(buckets[i].items) {
				it := buckets[i].items[cursors[i]]
				cursors[i]++
				key := NormalizeTitle(it.Title)
				if key == "" || seen[key] {
					continue
				}
				seen[key] = true
				out = append(out, it)
				progressed = true
				break
			}
		}
		if !progressed {
			break
		}
	}
	return out
}

func domesticChannelsForShelf(catID string) (txCh, iqCh string, mgCh int, isTV bool) {
	switch catID {
	case "movie_hot", "movie_top":
		return "100173", "1", 3, false
	case "tv_hot", "tv_cn":
		return "100113", "2", 2, true
	case "variety":
		return "100109", "6", 1, true
	case "anime":
		return "100119", "4", 50, true
	case "doc":
		return "100105", "3", 51, true
	default:
		return "", "", 0, false
	}
}

func fetchTencentDiscover(ctx context.Context, chID string, page int, isTV bool) []DiscoverItem {
	clips, _, err := tencent.New().ListChannel(ctx, chID, page)
	if err != nil {
		return nil
	}
	limit := min(len(clips), 12)
	out := make([]DiscoverItem, 0, limit)
	for _, cl := range clips[:limit] {
		var genres []string
		if cl.Tag != "" {
			genres = []string{cl.Tag}
		}
		out = append(out, DiscoverItem{
			Source:   "tencent",
			ID:       cl.ClipID,
			Title:    cl.Title,
			CoverURL: cl.CoverURL,
			Area:     cl.UpdateInfo,
			Genres:   genres,
			Overview: cl.Subtitle,
			IsTV:     isTV,
		})
	}
	return out
}

func fetchIQiyiDiscover(ctx context.Context, chID string, page int, isTV bool) []DiscoverItem {
	clips, _, err := iqiyi.New().ListChannel(ctx, chID, page)
	if err != nil {
		return nil
	}
	limit := min(len(clips), 12)
	out := make([]DiscoverItem, 0, limit)
	for _, cl := range clips[:limit] {
		var genres []string
		if cl.Tag != "" {
			genres = []string{cl.Tag}
		}
		out = append(out, DiscoverItem{
			Source:   "iqiyi",
			ID:       cl.ClipID,
			Title:    cl.Title,
			CoverURL: cl.CoverURL,
			Area:     cl.UpdateInfo,
			Genres:   genres,
			Overview: cl.Subtitle,
			IsTV:     isTV,
		})
	}
	return out
}

func fetchMGTVDiscover(ctx context.Context, chID int, page int, isTV bool) []DiscoverItem {
	clips, _, err := mgtv.NewClient().ListChannel(ctx, chID, page, 12)
	if err != nil {
		return nil
	}
	limit := min(len(clips), 12)
	out := make([]DiscoverItem, 0, limit)
	for _, cl := range clips[:limit] {
		score := strings.TrimSpace(cl.Score)
		if score == "0" || score == "0.0" {
			score = ""
		}
		out = append(out, DiscoverItem{
			Source:   "mgtv",
			ID:       cl.ClipID,
			Title:    cl.Title,
			CoverURL: cl.CoverURL,
			Score:    score,
			Area:     cl.UpdateInfo,
			Overview: cl.Subtitle,
			IsTV:     isTV,
		})
	}
	return out
}

var appleArtSizeRe = regexp.MustCompile(`/\d+x\d+bb[^/]*\.(?:jpg|jpeg|png|webp)$`)

func upgradeAppleTVCover(raw string, isTV bool) string {
	u := strings.TrimSpace(raw)
	if u == "" {
		return ""
	}
	target := "/600x900bb.jpg"
	if isTV {
		target = "/600x600bb.jpg"
	}
	if appleArtSizeRe.MatchString(u) {
		return appleArtSizeRe.ReplaceAllString(u, target)
	}
	return u
}

// fetchAppleTVDiscover fetches official Apple TV / iTunes global streaming
// charts (movies or TV shows) with high-res artwork URLs.
func fetchAppleTVDiscover(ctx context.Context, region string, isTV bool, limit int) []DiscoverItem {
	kind := "topmovies"
	if isTV {
		kind = "topseasons"
	}
	endpoint := fmt.Sprintf("https://itunes.apple.com/%s/rss/%s/limit=%d/json", region, kind, limit)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil
	}
	req.Header.Set("User-Agent", DefaultUserAgent)
	cli := &http.Client{Timeout: 6 * time.Second}
	resp, err := cli.Do(req)
	if err != nil {
		return nil
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 2<<20))
	if err != nil {
		return nil
	}
	var doc struct {
		Feed struct {
			Entry []struct {
				ID struct {
					Attributes struct {
						ID string `json:"im:id"`
					} `json:"attributes"`
				} `json:"id"`
				Name struct {
					Label string `json:"label"`
				} `json:"im:name"`
				Image []struct {
					Label string `json:"label"`
				} `json:"im:image"`
				Category struct {
					Attributes struct {
						Label string `json:"label"`
					} `json:"attributes"`
				} `json:"category"`
				ReleaseDate struct {
					Label string `json:"label"`
				} `json:"im:releaseDate"`
			} `json:"entry"`
		} `json:"feed"`
	}
	if err := json.Unmarshal(raw, &doc); err != nil {
		return nil
	}
	out := make([]DiscoverItem, 0, len(doc.Feed.Entry))
	for _, e := range doc.Feed.Entry {
		title := strings.TrimSpace(e.Name.Label)
		if title == "" {
			continue
		}
		cover := ""
		if len(e.Image) > 0 {
			cover = upgradeAppleTVCover(e.Image[len(e.Image)-1].Label, isTV)
		}
		year := ""
		if len(e.ReleaseDate.Label) >= 4 {
			year = e.ReleaseDate.Label[:4]
		}
		var genres []string
		if g := strings.TrimSpace(e.Category.Attributes.Label); g != "" {
			genres = []string{g}
		}
		out = append(out, DiscoverItem{
			Source:   "appletv",
			ID:       e.ID.Attributes.ID,
			Title:    title,
			CoverURL: cover,
			Year:     year,
			Genres:   genres,
			IsTV:     isTV,
		})
	}
	return out
}

// interleaveDiscoverBuckets round-robin merges multiple DiscoverItem slices
// while deduplicating by normalized title.
func interleaveDiscoverBuckets(buckets [][]DiscoverItem) []DiscoverItem {
	seen := make(map[string]bool)
	var out []DiscoverItem
	maxLen := 0
	for _, b := range buckets {
		if len(b) > maxLen {
			maxLen = len(b)
		}
	}
	for idx := 0; idx < maxLen; idx++ {
		for _, b := range buckets {
			if idx >= len(b) {
				continue
			}
			it := b[idx]
			k := NormalizeTitle(it.Title)
			if k == "" || seen[k] {
				continue
			}
			seen[k] = true
			out = append(out, it)
		}
	}
	return out
}

type moodSeed struct {
	zhTitle string
	enQuery string
	year    string
	score   string
	isTV    bool
}

var moodCuratedSeeds = map[string][]moodSeed{
	"悬疑烧脑": {
		{"盗梦空间", "Inception", "2010", "9.4", false},
		{"看不见的客人", "The Invisible Guest", "2016", "8.8", false},
		{"利刃出鞘", "Knives Out", "2019", "8.1", false},
		{"禁闭岛", "Shutter Island", "2010", "8.9", false},
		{"记忆碎片", "Memento", "2000", "8.7", false},
		{"致命魔术", "The Prestige", "2006", "8.9", false},
		{"七宗罪", "Se7en", "1995", "8.8", false},
		{"消失的爱人", "Gone Girl", "2014", "8.7", false},
		{"控方证人", "Witness for the Prosecution", "1957", "9.6", false},
		{"漫长的季节", "The Long Season", "2023", "9.4", true},
		{"隐秘的角落", "The Bad Kids", "2020", "8.8", true},
		{"白夜追凶", "Day and Night", "2017", "8.9", true},
		{"误杀", "Sheep Without a Shepherd", "2019", "7.5", false},
		{"唐人街探案", "Detective Chinatown", "2015", "7.7", false},
	},
	"科幻": {
		{"星际穿越", "Interstellar", "2014", "9.4", false},
		{"沙丘2", "Dune Part Two", "2024", "8.2", false},
		{"流浪地球2", "The Wandering Earth II", "2023", "8.3", false},
		{"黑客帝国", "The Matrix", "1999", "9.1", false},
		{"头号玩家", "Ready Player One", "2018", "8.6", false},
		{"银翼杀手2049", "Blade Runner 2049", "2017", "8.3", false},
		{"降临", "Arrival", "2016", "7.8", false},
		{"火星救援", "The Martian", "2015", "8.5", false},
		{"瞬息全宇宙", "Everything Everywhere All at Once", "2022", "7.7", false},
		{"阿凡达", "Avatar", "2009", "8.8", false},
		{"三体", "3 Body Problem", "2024", "8.7", true},
		{"楚门的世界", "The Truman Show", "1998", "9.4", false},
	},
	"喜剧解压": {
		{"三傻大闹宝莱坞", "3 Idiots", "2009", "9.2", false},
		{"绿皮书", "Green Book", "2018", "8.9", false},
		{"功夫", "Kung Fu Hustle", "2004", "8.9", false},
		{"喜剧之王", "King of Comedy Stephen Chow", "1999", "8.8", false},
		{"布达佩斯大饭店", "The Grand Budapest Hotel", "2014", "8.9", false},
		{"疯狂动物城", "Zootopia", "2016", "9.2", false},
		{"飞驰人生2", "Pegasus 2", "2024", "7.6", false},
		{"抓娃娃", "Successor Shen Teng", "2024", "7.3", false},
		{"年会不能停！", "Johnny Keep Walking", "2023", "8.1", false},
		{"夏洛特烦恼", "Goodbye Mr Loser", "2015", "7.9", false},
		{"西虹市首富", "Hello Mr Billionaire", "2018", "6.6", false},
		{"武林外传", "My Own Swordsman", "2006", "9.6", true},
	},
	"催泪": {
		{"忠犬八公的故事", "Hachi A Dog's Tale", "2009", "9.4", false},
		{"寻梦环游记", "Coco Pixar", "2017", "9.1", false},
		{"泰坦尼克号", "Titanic", "1997", "9.5", false},
		{"美丽人生", "Life Is Beautiful", "1997", "9.5", false},
		{"奇迹男孩", "Wonder", "2017", "8.6", false},
		{"海边的曼彻斯特", "Manchester by the Sea", "2016", "8.6", false},
		{"熔炉", "Silenced", "2011", "9.4", false},
		{"素媛", "Hope Lee Joon-ik", "2013", "9.3", false},
		{"我不是药神", "Dying to Survive", "2018", "9.0", false},
		{"你好，李焕英", "Hi Mom", "2021", "7.7", false},
		{"人生大事", "Lighting Up the Stars", "2022", "7.3", false},
		{"请回答1988", "Reply 1988", "2015", "9.7", true},
	},
	"治愈": {
		{"千与千寻", "Spirited Away", "2001", "9.4", false},
		{"龙猫", "My Neighbor Totoro", "1988", "9.2", false},
		{"放牛班的春天", "The Chorus", "2004", "9.3", false},
		{"触不可及", "The Intouchables", "2011", "9.3", false},
		{"心灵奇旅", "Soul Pixar", "2020", "8.7", false},
		{"海街日记", "Our Little Sister", "2015", "8.8", false},
		{"小森林 夏秋篇", "Little Forest Summer Autumn", "2014", "9.0", false},
		{"去有风的地方", "Meet Yourself", "2023", "8.7", true},
		{"白日梦想家", "The Secret Life of Walter Mitty", "2013", "8.6", false},
		{"夏目友人帐", "Natsume's Book of Friends", "2008", "9.3", true},
	},
	"聚会": {
		{"复仇者联盟4：终局之战", "Avengers Endgame", "2019", "8.5", false},
		{"速度与激情7", "Furious 7", "2015", "8.4", false},
		{"碟中谍6：全面瓦解", "Mission Impossible Fallout", "2018", "8.1", false},
		{"疾速追杀4", "John Wick Chapter 4", "2023", "7.4", false},
		{"疯狂的麦克斯4：狂暴之路", "Mad Max Fury Road", "2015", "8.7", false},
		{"壮志凌云2：独行侠", "Top Gun Maverick", "2022", "8.0", false},
		{"死侍与金刚狼", "Deadpool and Wolverine", "2024", "7.2", false},
		{"让子弹飞", "Let the Bullets Fly", "2010", "9.0", false},
		{"红海行动", "Operation Red Sea", "2018", "8.2", false},
		{"周处除三害", "The Pig the Snake and the Pigeon", "2023", "8.1", false},
	},
}

// SearchMoodPage fetches page N (1-based) for a mood preset so 气氛 shelves
// support smooth infinite scrolling beyond page 1.
func SearchMoodPage(ctx context.Context, moodLabel string, page int) []DiscoverItem {
	if page <= 1 {
		return searchMoodMultiPlatform(ctx, ExpandMoodQuery(moodLabel))
	}
	txCh := "100173" // 电影
	switch strings.TrimSpace(moodLabel) {
	case "催泪", "治愈", "回南天", "夜宵":
		txCh = "100113" // 电视剧
	case "下饭", "背景音":
		txCh = "100109" // 综艺
	}
	mgCh := 3
	if txCh == "100113" {
		mgCh = 2
	} else if txCh == "100109" {
		mgCh = 1
	}
	buckets := make([][]DiscoverItem, 2)
	var wg sync.WaitGroup
	wg.Add(2)
	go func() {
		defer wg.Done()
		buckets[0] = fetchTencentDiscover(ctx, txCh, page+1, txCh != "100173")
	}()
	go func() {
		defer wg.Done()
		buckets[1] = fetchMGTVDiscover(ctx, mgCh, page+1, mgCh != 3)
	}()
	wg.Wait()
	return interleaveDiscoverBuckets(buckets)
}

// searchMoodMultiPlatform concurrently resolves curated high-rated genre titles
// (via MangoTV / Tencent / iQIYI search) AND blends live movies/shows from
// Tencent Video, MangoTV, and Apple TV so 气氛 shelves (悬疑烧脑, 科幻, 喜剧解压,
// 催泪, etc.) ALWAYS return rich, HD-poster items even when Douban blocks.
func searchMoodMultiPlatform(ctx context.Context, queries []string) []DiscoverItem {
	if len(queries) == 0 {
		return nil
	}
	moodLabel := strings.TrimSpace(queries[0])
	seeds := moodCuratedSeeds[moodLabel]

	buckets := make([][]DiscoverItem, 4)
	var wg sync.WaitGroup

	// Bucket 0: Resolve posters for curated on-theme titles via MangoTV search.
	if len(seeds) > 0 {
		wg.Add(1)
		go func() {
			defer wg.Done()
			mg := mgtv.NewClient()
			resolved := make([]DiscoverItem, len(seeds))
			var swg sync.WaitGroup
			sem := make(chan struct{}, 6)
			for i, sd := range seeds {
				i, sd := i, sd
				swg.Add(1)
				go func() {
					defer swg.Done()
					sem <- struct{}{}
					defer func() { <-sem }()
					sCtx, cancel := context.WithTimeout(ctx, 4*time.Second)
					defer cancel()
					cover := ""
					if clips, err := mg.Search(sCtx, sd.zhTitle); err == nil {
						for _, cl := range clips {
							if cl.CoverURL != "" {
								cover = cl.CoverURL
								break
							}
						}
					}
					if cover == "" {
						return
					}
					resolved[i] = DiscoverItem{
						Source:   "douban",
						ID:       "mood:" + sd.zhTitle,
						Title:    sd.zhTitle,
						CoverURL: cover,
						Year:     sd.year,
						Score:    sd.score,
						IsTV:     sd.isTV,
					}
				}()
			}
			swg.Wait()
			for _, it := range resolved {
				if it.Title != "" {
					buckets[0] = append(buckets[0], it)
				}
			}
		}()
	}

	// Bucket 1: Live MangoTV search by mood keyword (e.g. "悬疑", "科幻", "喜剧", "爱情").
	primary := moodLabel
	if len(queries) > 1 && strings.TrimSpace(queries[1]) != "" {
		primary = strings.TrimSpace(queries[1])
	}
	wg.Add(3)
	go func() {
		defer wg.Done()
		sCtx, cancel := context.WithTimeout(ctx, 5*time.Second)
		defer cancel()
		if clips, err := mgtv.NewClient().Search(sCtx, primary); err == nil {
			for i, cl := range clips {
				if i >= 12 {
					break
				}
				if cl.Title != "" && cl.CoverURL != "" {
					buckets[1] = append(buckets[1], DiscoverItem{
						Source: "mgtv", ID: cl.ClipID, Title: cl.Title,
						CoverURL: cl.CoverURL, Overview: cl.Subtitle, IsTV: true,
					})
				}
			}
		}
	}()

	// Bucket 2: Live Tencent Video channel feed (movies for film moods, dramas for TV moods).
	txCh := "100173" // 电影
	txPage := 1
	switch moodLabel {
	case "悬疑烧脑":
		txPage = 1
	case "科幻":
		txPage = 2
	case "喜剧解压":
		txPage = 3
	case "催泪":
		txCh, txPage = "100113", 2
	case "治愈":
		txCh, txPage = "100113", 1
	case "下饭", "背景音":
		txCh, txPage = "100109", 1
	}
	go func() {
		defer wg.Done()
		buckets[2] = fetchTencentDiscover(ctx, txCh, txPage, txCh != "100173")
	}()

	// Bucket 3: Live MangoTV channel feed (movies or dramas) as rock-solid domestic backup.
	mgCh := 3 // 电影
	mgPage := txPage
	if txCh == "100113" {
		mgCh = 2 // 电视剧
	} else if txCh == "100109" {
		mgCh = 1 // 综艺
	}
	go func() {
		defer wg.Done()
		buckets[3] = fetchMGTVDiscover(ctx, mgCh, mgPage, mgCh != 3)
	}()

	wg.Wait()
	return interleaveDiscoverBuckets(buckets)
}

type netflixSeed struct {
	zhTitle string
	enQuery string
	year    string
	score   string
}

var netflixTVSeeds = []netflixSeed{
	{"怪奇物语", "Stranger Things", "2025", "9.1"},
	{"鱿鱼游戏", "Squid Game", "2025", "8.2"},
	{"星期三", "Wednesday", "2025", "8.3"},
	{"三体", "3 Body Problem", "2024", "7.8"},
	{"黑镜", "Black Mirror", "2025", "8.9"},
	{"纸钞屋", "Money Heist", "2021", "8.6"},
	{"暗黑", "Dark Netflix", "2020", "9.2"},
	{"爱，死亡和机器人", "Love Death Robots", "2025", "9.0"},
	{"黑暗荣耀", "The Glory", "2023", "8.9"},
	{"弥留之国的爱丽丝", "Alice in Borderland", "2025", "8.4"},
	{"怒呛人生", "Beef", "2023", "8.7"},
	{"毒枭", "Narcos", "2017", "9.3"},
	{"王冠", "The Crown", "2023", "9.2"},
	{"猎魔人", "The Witcher", "2023", "7.9"},
}

var netflixMovieSeeds = []netflixSeed{
	{"利刃出鞘：玻璃洋葱", "Glass Onion", "2022", "7.5"},
	{"惊天营救", "Extraction", "2023", "7.4"},
	{"不要抬头", "Don't Look Up", "2021", "7.6"},
	{"西线无战事", "All Quiet on the Western Front", "2022", "8.5"},
	{"爱尔兰人", "The Irishman", "2019", "8.8"},
	{"红色通缉令", "Red Notice", "2021", "6.8"},
	{"灰影人", "The Gray Man", "2022", "6.9"},
	{"亚当计划", "The Adam Project", "2022", "7.0"},
	{"罗马", "Roma Alfonso Cuaron", "2018", "8.2"},
	{"婚姻故事", "Marriage Story", "2019", "8.6"},
}

// fetchNetflixDiscover returns hot Netflix series or movies: first querying
// Douban's live Netflix tag, and seamlessly supplementing with HD poster lookups
// from Apple iTunes Search when Douban is rate-limited or sparse.
func fetchNetflixDiscover(ctx context.Context, c *Client, isTV bool, limit int) []DiscoverItem {
	var out []DiscoverItem
	seen := make(map[string]bool)

	if c != nil {
		if items, err := c.doubanShelf(ctx, isTV, "Netflix", "recommend", 1); err == nil {
			for _, it := range items {
				it.Source = "netflix"
				k := NormalizeTitle(it.Title)
				if k != "" && !seen[k] {
					seen[k] = true
					out = append(out, it)
					if len(out) >= limit {
						return out
					}
				}
			}
		}
	}

	seeds := netflixMovieSeeds
	mediaType := "movie"
	if isTV {
		seeds = netflixTVSeeds
		mediaType = "tvShow"
	}
	need := limit - len(out)
	if need <= 0 {
		return out
	}
	if need > len(seeds) {
		need = len(seeds)
	}

	// Concurrently resolve crisp 600x900/600x600 posters via iTunes Search API.
	resolved := make([]DiscoverItem, need)
	var wg sync.WaitGroup
	sem := make(chan struct{}, 6)
	cli := &http.Client{Timeout: 5 * time.Second}
	for i := 0; i < need; i++ {
		i := i
		sd := seeds[i]
		wg.Add(1)
		go func() {
			defer wg.Done()
			sem <- struct{}{}
			defer func() { <-sem }()
			cover := lookupITunesPoster(ctx, cli, sd.enQuery, mediaType, isTV)
			if cover == "" {
				sCtx, cancel := context.WithTimeout(ctx, 4*time.Second)
				if clips, err := mgtv.NewClient().Search(sCtx, sd.zhTitle); err == nil {
					for _, cl := range clips {
						if cl.CoverURL != "" {
							cover = cl.CoverURL
							break
						}
					}
				}
				cancel()
			}
			if cover == "" {
				return
			}
			resolved[i] = DiscoverItem{
				Source:   "netflix",
				ID:       "nf:" + sd.enQuery,
				Title:    sd.zhTitle,
				CoverURL: cover,
				Year:     sd.year,
				Score: sd.score,
				IsTV:  isTV,
			}
		}()
	}
	wg.Wait()
	for _, it := range resolved {
		if it.Title == "" {
			continue
		}
		k := NormalizeTitle(it.Title)
		if !seen[k] {
			seen[k] = true
			out = append(out, it)
			if len(out) >= limit {
				break
			}
		}
	}
	return out
}

func lookupITunesPoster(ctx context.Context, cli *http.Client, term, mediaType string, isTV bool) string {
	endpoint := fmt.Sprintf("https://itunes.apple.com/search?term=%s&media=%s&limit=1&country=us",
		url.QueryEscape(term), url.QueryEscape(mediaType))
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return ""
	}
	req.Header.Set("User-Agent", DefaultUserAgent)
	resp, err := cli.Do(req)
	if err != nil {
		return ""
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return ""
	}
	var payload struct {
		Results []struct {
			ArtworkUrl100 string `json:"artworkUrl100"`
		} `json:"results"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 256<<10)).Decode(&payload); err != nil || len(payload.Results) == 0 {
		return ""
	}
	return upgradeAppleTVCover(payload.Results[0].ArtworkUrl100, isTV)
}
