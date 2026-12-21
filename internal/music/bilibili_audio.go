package music

import (
	"context"
	"encoding/json"
	"fmt"
	"html"
	"io"
	"math"
	"net/http"
	"net/url"
	"regexp"
	"sort"
	"strconv"
	"strings"
)

var htmlTagRe = regexp.MustCompile(`<[^>]+>`)

type biliAudioCandidate struct {
	BVID   string
	Title  string
	Author string
	Cover  string
	DurMs  int64
	Play   int64
}

func (e *Engine) ensureBiliCookie(ctx context.Context) string {
	e.mu.Lock()
	ck := e.biliBuvid
	e.mu.Unlock()
	if ck != "" {
		return ck
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, "https://api.bilibili.com/x/frontend/finger/spi", nil)
	if err != nil {
		return "buvid3=versa-default-buvid3"
	}
	req.Header.Set("User-Agent", neteaseUA)
	req.Header.Set("Referer", "https://www.bilibili.com/")
	resp, err := e.httpClient.Do(req)
	if err != nil {
		return "buvid3=versa-default-buvid3"
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(io.LimitReader(resp.Body, 256<<10))
	var parsed struct {
		Data struct {
			B3 string `json:"b_3"`
			B4 string `json:"b_4"`
		} `json:"data"`
	}
	if json.Unmarshal(body, &parsed) == nil && parsed.Data.B3 != "" {
		ck = fmt.Sprintf("buvid3=%s; buvid4=%s", parsed.Data.B3, parsed.Data.B4)
		e.mu.Lock()
		e.biliBuvid = ck
		e.mu.Unlock()
		return ck
	}
	return "buvid3=versa-default-buvid3"
}

func (e *Engine) searchBilibiliAudio(ctx context.Context, query string, limit int) ([]biliAudioCandidate, error) {
	if limit <= 0 {
		limit = 10
	}
	u := fmt.Sprintf("https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword=%s&page=1&page_size=%d",
		url.QueryEscape(query), limit)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", neteaseUA)
	req.Header.Set("Referer", "https://www.bilibili.com/")
	ck := e.ensureBiliCookie(ctx)
	if userCk := e.cookie("bilibili"); userCk != "" {
		ck = userCk + "; " + ck
	}
	req.Header.Set("Cookie", ck)

	resp, err := e.httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 3<<20))
	if err != nil {
		return nil, err
	}
	var parsed struct {
		Code int `json:"code"`
		Data struct {
			Result []struct {
				BVID     string `json:"bvid"`
				Title    string `json:"title"`
				Author   string `json:"author"`
				Pic      string `json:"pic"`
				Duration string `json:"duration"`
				Play     int64  `json:"play"`
			} `json:"result"`
		} `json:"data"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return nil, err
	}
	out := make([]biliAudioCandidate, 0, len(parsed.Data.Result))
	for _, r := range parsed.Data.Result {
		if r.BVID == "" {
			continue
		}
		cleanTitle := strings.TrimSpace(html.UnescapeString(htmlTagRe.ReplaceAllString(r.Title, "")))
		cover := strings.TrimSpace(r.Pic)
		if strings.HasPrefix(cover, "//") {
			cover = "https:" + cover
		} else {
			cover = strings.Replace(cover, "http://", "https://", 1)
		}
		out = append(out, biliAudioCandidate{
			BVID:   r.BVID,
			Title:  cleanTitle,
			Author: strings.TrimSpace(r.Author),
			Cover:  cover,
			DurMs:  parseColonDurationMs(r.Duration),
			Play:   r.Play,
		})
	}
	return out, nil
}

func parseColonDurationMs(s string) int64 {
	parts := strings.Split(strings.TrimSpace(s), ":")
	var totalSec int64
	for _, p := range parts {
		v, _ := strconv.ParseInt(strings.TrimSpace(p), 10, 64)
		totalSec = totalSec*60 + v
	}
	return totalSec * 1000
}

// resolveBilibiliDASH fetches the highest-bitrate pure DASH M4A audio stream for a BVID.
func (e *Engine) resolveBilibiliDASH(ctx context.Context, bvid string) (streamURL string, quality string, headers map[string]string, err error) {
	ck := e.ensureBiliCookie(ctx)
	if userCk := e.cookie("bilibili"); userCk != "" {
		ck = userCk + "; " + ck
	}
	viewURL := fmt.Sprintf("https://api.bilibili.com/x/web-interface/view?bvid=%s", url.QueryEscape(bvid))
	vreq, err := http.NewRequestWithContext(ctx, http.MethodGet, viewURL, nil)
	if err != nil {
		return "", "", nil, err
	}
	vreq.Header.Set("User-Agent", neteaseUA)
	vreq.Header.Set("Referer", "https://www.bilibili.com/")
	vreq.Header.Set("Cookie", ck)
	vresp, err := e.httpClient.Do(vreq)
	if err != nil {
		return "", "", nil, err
	}
	vbody, _ := io.ReadAll(io.LimitReader(vresp.Body, 1<<20))
	vresp.Body.Close()

	var view struct {
		Data struct {
			CID int64 `json:"cid"`
		} `json:"data"`
	}
	if err := json.Unmarshal(vbody, &view); err != nil || view.Data.CID == 0 {
		return "", "", nil, fmt.Errorf("bili cid missing for %s", bvid)
	}

	playURL := fmt.Sprintf("https://api.bilibili.com/x/player/playurl?bvid=%s&cid=%d&fnval=16&fourk=1",
		url.QueryEscape(bvid), view.Data.CID)
	preq, err := http.NewRequestWithContext(ctx, http.MethodGet, playURL, nil)
	if err != nil {
		return "", "", nil, err
	}
	preq.Header.Set("User-Agent", neteaseUA)
	preq.Header.Set("Referer", "https://www.bilibili.com/video/"+bvid)
	preq.Header.Set("Cookie", ck)
	presp, err := e.httpClient.Do(preq)
	if err != nil {
		return "", "", nil, err
	}
	pbody, _ := io.ReadAll(io.LimitReader(presp.Body, 2<<20))
	presp.Body.Close()

	var play struct {
		Data struct {
			Dash struct {
				Audio []struct {
					ID        int      `json:"id"`
					BaseURL   string   `json:"baseUrl"`
					BackupURL []string `json:"backupUrl"`
					Bandwidth int      `json:"bandwidth"`
				} `json:"audio"`
			} `json:"dash"`
		} `json:"data"`
	}
	if err := json.Unmarshal(pbody, &play); err != nil || len(play.Data.Dash.Audio) == 0 {
		return "", "", nil, fmt.Errorf("bili dash audio empty for %s", bvid)
	}
	audios := play.Data.Dash.Audio
	sort.Slice(audios, func(i, j int) bool {
		return audios[i].Bandwidth > audios[j].Bandwidth
	})
	best := audios[0]
	chosen := best.BaseURL
	if chosen == "" && len(best.BackupURL) > 0 {
		chosen = best.BackupURL[0]
	}
	q := "192K"
	if best.ID >= 30280 || best.Bandwidth >= 180000 {
		q = "320K"
	} else if best.ID <= 30216 {
		q = "128K"
	}
	hdrs := map[string]string{
		"Referer":    "https://www.bilibili.com/video/" + bvid,
		"Origin":     "https://www.bilibili.com",
		"User-Agent": neteaseUA,
	}
	return chosen, q, hdrs, nil
}

// findBestBilibiliUnblock locates the best matching full-length official/MV/Hi-Res Bilibili audio for any track.
func (e *Engine) findBestBilibiliUnblock(ctx context.Context, title, artist string, targetDurMs int64) (streamURL, quality string, headers map[string]string, err error) {
	firstArtist := strings.TrimSpace(strings.Split(artist, "/")[0])
	query := strings.TrimSpace(title + " " + firstArtist)
	cands, err := e.searchBilibiliAudio(ctx, query, 12)
	if err != nil || len(cands) == 0 {
		return "", "", nil, fmt.Errorf("no bili candidates")
	}

	normTitle := normalizeKey(title)
	normArtist := normalizeKey(firstArtist)

	type scored struct {
		c     biliAudioCandidate
		score float64
	}
	ranked := make([]scored, 0, len(cands))
	for _, c := range cands {
		if c.DurMs < 45_000 || c.DurMs > 12*60_000 {
			continue // skip shorts (<45s) and long compilations (>12m)
		}
		sc := 0.0
		low := strings.ToLower(c.Title)
		if strings.Contains(normalizeKey(c.Title), normTitle) {
			sc += 45
		}
		if normArtist != "" && (strings.Contains(normalizeKey(c.Title), normArtist) || strings.Contains(normalizeKey(c.Author), normArtist)) {
			sc += 25
		}
		// Duration closeness bonus (huge signal for matching the exact studio track!).
		if targetDurMs > 30_000 {
			diffSec := math.Abs(float64(c.DurMs-targetDurMs)) / 1000.0
			if diffSec <= 8 {
				sc += 40
			} else if diffSec <= 20 {
				sc += 25
			} else if diffSec <= 45 {
				sc += 8
			} else {
				sc -= 25
			}
		}
		// Positive keywords for clean official audio.
		for _, good := range []string{"官方", "mv", "hi-res", "无损", "纯享", "原版", "flac", "高音质", "lyric"} {
			if strings.Contains(low, good) {
				sc += 12
			}
		}
		// Penalize covers, tutorials, reactions, slowed/sped-up edits.
		for _, bad := range []string{"翻唱", "cover", "教学", "吉他", "钢琴", "伴奏", "反应", "reaction", "dj版", "0.8x", "加速", "降调", "鬼畜", "合集", "串烧"} {
			if strings.Contains(low, bad) {
				sc -= 35
			}
		}
		if c.Play > 50_000 {
			sc += 8
		}
		ranked = append(ranked, scored{c: c, score: sc})
	}
	if len(ranked) == 0 {
		return "", "", nil, fmt.Errorf("no valid duration bili candidates")
	}
	sort.Slice(ranked, func(i, j int) bool {
		return ranked[i].score > ranked[j].score
	})
	for i := 0; i < min(3, len(ranked)); i++ {
		u, q, h, rErr := e.resolveBilibiliDASH(ctx, ranked[i].c.BVID)
		if rErr == nil && u != "" {
			return u, q, h, nil
		}
	}
	return "", "", nil, fmt.Errorf("bili dash resolve failed")
}
