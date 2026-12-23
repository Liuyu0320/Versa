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
			subCtx, cancel := context.WithTimeout(ctx, 6*time.Second)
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
	case "movie_hot":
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

// searchMoodMultiPlatform concurrently queries Tencent Video, iQIYI, and
// MangoTV for mood keywords so 气氛 shelves (悬疑烧脑, 科幻, 治愈, etc.) never
// render empty when Douban rate-limits or returns no items.
func searchMoodMultiPlatform(ctx context.Context, queries []string) []DiscoverItem {
	// Pick up to 2 concise keywords for fast concurrent lookup.
	var kws []string
	for _, q := range queries {
		q = strings.TrimSpace(q)
		if q != "" {
			kws = append(kws, q)
			if len(kws) >= 2 {
				break
			}
		}
	}
	if len(kws) == 0 {
		return nil
	}
	primary := kws[0]
	if len(kws) > 1 {
		primary = kws[1] // e.g. for "悬疑烧脑", queries[1] is "悬疑" which yields far richer hits
	}

	buckets := make([][]DiscoverItem, 3)
	var wg sync.WaitGroup
	wg.Add(3)

	go func() {
		defer wg.Done()
		sCtx, cancel := context.WithTimeout(ctx, 5*time.Second)
		defer cancel()
		clips, _, err := tencent.New().Search(sCtx, primary, 1)
		if err != nil {
			return
		}
		items := make([]DiscoverItem, 0, min(14, len(clips)))
		for i, cl := range clips {
			if i >= 14 {
				break
			}
			if strings.TrimSpace(cl.Title) == "" || strings.TrimSpace(cl.CoverURL) == "" {
				continue
			}
			items = append(items, DiscoverItem{
				Source:   "tencent",
				ID:       cl.ClipID,
				Title:    cl.Title,
				CoverURL: cl.CoverURL,
				Overview: cl.Subtitle,
				IsTV:     true,
			})
		}
		buckets[0] = items
	}()

	go func() {
		defer wg.Done()
		sCtx, cancel := context.WithTimeout(ctx, 5*time.Second)
		defer cancel()
		clips, _, err := iqiyi.New().Search(sCtx, primary, 1)
		if err != nil {
			return
		}
		items := make([]DiscoverItem, 0, min(14, len(clips)))
		for i, cl := range clips {
			if i >= 14 {
				break
			}
			if strings.TrimSpace(cl.Title) == "" || strings.TrimSpace(cl.CoverURL) == "" {
				continue
			}
			items = append(items, DiscoverItem{
				Source:   "iqiyi",
				ID:       cl.ClipID,
				Title:    cl.Title,
				CoverURL: cl.CoverURL,
				Overview: cl.Subtitle,
				IsTV:     true,
			})
		}
		buckets[1] = items
	}()

	go func() {
		defer wg.Done()
		sCtx, cancel := context.WithTimeout(ctx, 5*time.Second)
		defer cancel()
		clips, err := mgtv.NewClient().Search(sCtx, primary)
		if err != nil {
			return
		}
		items := make([]DiscoverItem, 0, min(14, len(clips)))
		for i, cl := range clips {
			if i >= 14 {
				break
			}
			if strings.TrimSpace(cl.Title) == "" || strings.TrimSpace(cl.CoverURL) == "" {
				continue
			}
			items = append(items, DiscoverItem{
				Source:   "mgtv",
				ID:       cl.ClipID,
				Title:    cl.Title,
				CoverURL: cl.CoverURL,
				Overview: cl.Subtitle,
				IsTV:     true,
			})
		}
		buckets[2] = items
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
