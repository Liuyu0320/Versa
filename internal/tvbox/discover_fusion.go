package tvbox

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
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

	// Global streaming hot charts (Apple TV / Hollywood & overseas streaming hits)
	switch catID {
	case "movie_hot":
		if page == 1 {
			jobs = append(jobs, func(ctx context.Context) []DiscoverItem {
				return fetchAppleTVDiscover(ctx, "tw", false, 14)
			})
		}
	case "global_stream":
		if page == 1 {
			jobs = append(jobs,
				func(ctx context.Context) []DiscoverItem { return fetchAppleTVDiscover(ctx, "tw", false, 24) },
				func(ctx context.Context) []DiscoverItem { return fetchAppleTVDiscover(ctx, "us", true, 16) },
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
