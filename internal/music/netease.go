package music

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
)

const neteaseUA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

type neteaseRawTrack struct {
	ID      int64
	Title   string
	Artist  string
	Album   string
	Cover   string
	DurMs   int64
	Fee     int
	Quality string
}

func (e *Engine) searchNetEase(ctx context.Context, query string, limit int) ([]neteaseRawTrack, error) {
	if limit <= 0 {
		limit = 16
	}
	form := url.Values{}
	form.Set("s", query)
	form.Set("type", "1")
	form.Set("limit", strconv.Itoa(limit))
	form.Set("offset", "0")
	form.Set("total", "true")

	req, err := http.NewRequestWithContext(ctx, http.MethodPost, "https://music.163.com/api/cloudsearch/pc", strings.NewReader(form.Encode()))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("Referer", "https://music.163.com/")
	req.Header.Set("User-Agent", neteaseUA)
	if ck := e.cookie("netease"); ck != "" {
		req.Header.Set("Cookie", ck)
	}

	resp, err := e.httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil {
		return nil, err
	}

	var parsed struct {
		Code   int `json:"code"`
		Result struct {
			Songs []struct {
				ID  int64  `json:"id"`
				Name string `json:"name"`
				Fee int    `json:"fee"`
				DT  int64  `json:"dt"`
				Ar  []struct {
					Name string `json:"name"`
				} `json:"ar"`
				Al struct {
					Name   string `json:"name"`
					PicURL string `json:"picUrl"`
				} `json:"al"`
				SQ *struct{} `json:"sq"`
				HR *struct{} `json:"hr"`
				H  *struct{} `json:"h"`
			} `json:"songs"`
		} `json:"result"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return nil, err
	}
	out := make([]neteaseRawTrack, 0, len(parsed.Result.Songs))
	for _, s := range parsed.Result.Songs {
		if s.ID == 0 || strings.TrimSpace(s.Name) == "" {
			continue
		}
		artists := make([]string, 0, len(s.Ar))
		for _, a := range s.Ar {
			if strings.TrimSpace(a.Name) != "" {
				artists = append(artists, strings.TrimSpace(a.Name))
			}
		}
		q := "128K"
		if s.HR != nil || s.SQ != nil {
			q = "FLAC"
		} else if s.H != nil {
			q = "320K"
		}
		cover := strings.Replace(s.Al.PicURL, "http://", "https://", 1)
		if cover != "" && !strings.Contains(cover, "param=") {
			cover += "?param=500y500"
		}
		out = append(out, neteaseRawTrack{
			ID:      s.ID,
			Title:   strings.TrimSpace(s.Name),
			Artist:  strings.Join(artists, " / "),
			Album:   strings.TrimSpace(s.Al.Name),
			Cover:   cover,
			DurMs:   s.DT,
			Fee:     s.Fee,
			Quality: q,
		})
	}
	return out, nil
}

func (e *Engine) fetchNetEaseLyric(ctx context.Context, songID string) []LyricLine {
	if strings.TrimSpace(songID) == "" {
		return nil
	}
	u := fmt.Sprintf("https://music.163.com/api/song/lyric?id=%s&lv=1&kv=1&tv=1", url.QueryEscape(songID))
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
	if err != nil {
		return nil
	}
	req.Header.Set("Referer", "https://music.163.com/")
	req.Header.Set("User-Agent", neteaseUA)
	resp, err := e.httpClient.Do(req)
	if err != nil {
		return nil
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 1<<20))
	if err != nil {
		return nil
	}
	var parsed struct {
		Lrc struct {
			Lyric string `json:"lyric"`
		} `json:"lrc"`
		Tlyric struct {
			Lyric string `json:"lyric"`
		} `json:"tlyric"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return nil
	}
	return ParseLRC(parsed.Lrc.Lyric, parsed.Tlyric.Lyric)
}

func (e *Engine) resolveNetEaseURL(ctx context.Context, songID string) (streamURL string, quality string, fromLabel string, err error) {
	ck := e.cookie("netease")
	if ck != "" {
		// Try official authenticated player URL first when logged in.
		u := fmt.Sprintf("https://music.163.com/api/song/enhance/player/url/v1?ids=[%s]&level=exhigh&encodeType=flac", url.QueryEscape(songID))
		req, rErr := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
		if rErr == nil {
			req.Header.Set("Referer", "https://music.163.com/")
			req.Header.Set("User-Agent", neteaseUA)
			req.Header.Set("Cookie", ck)
			if resp, dErr := e.httpClient.Do(req); dErr == nil {
				body, _ := io.ReadAll(io.LimitReader(resp.Body, 512<<10))
				resp.Body.Close()
				var parsed struct {
					Data []struct {
						URL           string `json:"url"`
						Level         string `json:"level"`
						FreeTrialInfo any    `json:"freeTrialInfo"`
					} `json:"data"`
				}
				if json.Unmarshal(body, &parsed) == nil && len(parsed.Data) > 0 {
					d := parsed.Data[0]
					if strings.HasPrefix(d.URL, "http") && d.FreeTrialInfo == nil {
						q := "320K"
						if d.Level == "lossless" || d.Level == "hires" {
							q = "FLAC"
						}
						return strings.Replace(d.URL, "http://", "https://", 1), q, "网易云 VIP", nil
					}
				}
			}
		}
	}
	// Outer free direct URL (probe will reject 30s VIP trials automatically).
	outer := fmt.Sprintf("https://music.163.com/song/media/outer/url?id=%s.mp3", url.QueryEscape(songID))
	return outer, "128K", "网易云直连", nil
}

// FetchCuratedPlaylists returns curated playlists for the Mineradio 3D showcase.
func (e *Engine) FetchCuratedPlaylists(ctx context.Context) []UnifiedPlaylist {
	type seed struct {
		id       string
		title    string
		subtitle string
		accent   string
	}
	seeds := []seed{
		{id: "3778678", title: "热歌风向标", subtitle: "全网实时热门单曲 · 多源自动解灰", accent: "#E85D75"},
		{id: "3779629", title: "新歌首发台", subtitle: "华语与欧美最新发行 · 无损优先", accent: "#4E8CFF"},
		{id: "19723756", title: "飙升原声带", subtitle: "今日全网热度飙升 · 电影级聆听", accent: "#9B6BFF"},
		{id: "2884035", title: "原创独立之声", subtitle: "深夜氛围与独立音乐人精选", accent: "#2AC9A0"},
		{id: "71385702", title: "古典与纯音乐", subtitle: "专注、思考与深夜放空", accent: "#E0A44D"},
	}

	out := make([]UnifiedPlaylist, 0, len(seeds))
	for _, s := range seeds {
		pl, err := e.FetchNetEasePlaylist(ctx, s.id, 18)
		if err != nil || len(pl.Tracks) == 0 {
			continue
		}
		pl.Title = s.title
		pl.Subtitle = s.subtitle
		pl.AccentColor = s.accent
		out = append(out, pl)
	}
	return out
}

// FetchNetEasePlaylist loads tracks from a NetEase playlist ID and enriches them into UnifiedTracks.
func (e *Engine) FetchNetEasePlaylist(ctx context.Context, playlistID string, limit int) (UnifiedPlaylist, error) {
	if limit <= 0 {
		limit = 30
	}
	u := fmt.Sprintf("https://music.163.com/api/v6/playlist/detail?id=%s&n=%d", url.QueryEscape(playlistID), limit)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
	if err != nil {
		return UnifiedPlaylist{}, err
	}
	req.Header.Set("Referer", "https://music.163.com/")
	req.Header.Set("User-Agent", neteaseUA)
	if ck := e.cookie("netease"); ck != "" {
		req.Header.Set("Cookie", ck)
	}
	resp, err := e.httpClient.Do(req)
	if err != nil {
		return UnifiedPlaylist{}, err
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil {
		return UnifiedPlaylist{}, err
	}
	var parsed struct {
		Playlist struct {
			ID          int64  `json:"id"`
			Name        string `json:"name"`
			Description string `json:"description"`
			CoverImgURL string `json:"coverImgUrl"`
			TrackCount  int    `json:"trackCount"`
			PlayCount   int64  `json:"playCount"`
			Tracks      []struct {
				ID   int64  `json:"id"`
				Name string `json:"name"`
				DT   int64  `json:"dt"`
				Fee  int    `json:"fee"`
				Ar   []struct {
					Name string `json:"name"`
				} `json:"ar"`
				Al struct {
					Name   string `json:"name"`
					PicURL string `json:"picUrl"`
				} `json:"al"`
				SQ *struct{} `json:"sq"`
				H  *struct{} `json:"h"`
			} `json:"tracks"`
		} `json:"playlist"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return UnifiedPlaylist{}, err
	}
	p := parsed.Playlist
	cover := strings.Replace(p.CoverImgURL, "http://", "https://", 1)
	if cover != "" && !strings.Contains(cover, "param=") {
		cover += "?param=500y500"
	}
	tracks := make([]UnifiedTrack, 0, min(len(p.Tracks), limit))
	for i, t := range p.Tracks {
		if i >= limit {
			break
		}
		artists := make([]string, 0, len(t.Ar))
		for _, a := range t.Ar {
			if strings.TrimSpace(a.Name) != "" {
				artists = append(artists, strings.TrimSpace(a.Name))
			}
		}
		q := "128K"
		if t.SQ != nil {
			q = "FLAC"
		} else if t.H != nil {
			q = "320K"
		}
		tCover := strings.Replace(t.Al.PicURL, "http://", "https://", 1)
		if tCover != "" && !strings.Contains(tCover, "param=") {
			tCover += "?param=500y500"
		}
		ref := SourceRef{
			Provider:    "netease",
			ProviderCN:  "网易云",
			TrackID:     strconv.FormatInt(t.ID, 10),
			Quality:     q,
			RequiresVIP: t.Fee == 1,
			DurationMs:  t.DT,
		}
		tracks = append(tracks, UnifiedTrack{
			ID:          makeCompositeID(t.Name, strings.Join(artists, " / ")),
			Title:       strings.TrimSpace(t.Name),
			Artist:      strings.Join(artists, " / "),
			Album:       strings.TrimSpace(t.Al.Name),
			CoverURL:    tCover,
			DurationMs:  t.DT,
			BestQuality: q,
			Sources:     []SourceRef{ref},
			Primary:     ref,
			SourceCount: 1,
			Score:       92.0,
		})
	}
	return UnifiedPlaylist{
		ID:         strconv.FormatInt(p.ID, 10),
		Title:      strings.TrimSpace(p.Name),
		Subtitle:   strings.TrimSpace(p.Description),
		CoverURL:   cover,
		Provider:   "netease",
		ProviderCN: "网易云",
		TrackCount: p.TrackCount,
		PlayCount:  p.PlayCount,
		Tracks:     tracks,
	}, nil
}

// FetchNetEaseUserPlaylists returns the logged-in user's synced playlists (including Liked Songs).
func (e *Engine) FetchNetEaseUserPlaylists(ctx context.Context) ([]UnifiedPlaylist, error) {
	ck := e.cookie("netease")
	if ck == "" {
		return nil, nil
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, "https://music.163.com/api/nuser/account/get", nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Referer", "https://music.163.com/")
	req.Header.Set("User-Agent", neteaseUA)
	req.Header.Set("Cookie", ck)
	resp, err := e.httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	body, _ := io.ReadAll(io.LimitReader(resp.Body, 512<<10))
	resp.Body.Close()

	var acct struct {
		Account *struct {
			ID int64 `json:"id"`
		} `json:"account"`
	}
	if json.Unmarshal(body, &acct) != nil || acct.Account == nil || acct.Account.ID == 0 {
		return nil, nil
	}

	pu := fmt.Sprintf("https://music.163.com/api/user/playlist?uid=%d&limit=20&offset=0", acct.Account.ID)
	preq, err := http.NewRequestWithContext(ctx, http.MethodGet, pu, nil)
	if err != nil {
		return nil, err
	}
	preq.Header.Set("Referer", "https://music.163.com/")
	preq.Header.Set("User-Agent", neteaseUA)
	preq.Header.Set("Cookie", ck)
	presp, err := e.httpClient.Do(preq)
	if err != nil {
		return nil, err
	}
	defer presp.Body.Close()
	pbody, _ := io.ReadAll(io.LimitReader(presp.Body, 2<<20))
	var plResp struct {
		Playlist []struct {
			ID          int64  `json:"id"`
			Name        string `json:"name"`
			CoverImgURL string `json:"coverImgUrl"`
			TrackCount  int    `json:"trackCount"`
		} `json:"playlist"`
	}
	if err := json.Unmarshal(pbody, &plResp); err != nil {
		return nil, err
	}
	out := make([]UnifiedPlaylist, 0, len(plResp.Playlist))
	for _, item := range plResp.Playlist {
		cover := strings.Replace(item.CoverImgURL, "http://", "https://", 1)
		if cover != "" && !strings.Contains(cover, "param=") {
			cover += "?param=400y400"
		}
		out = append(out, UnifiedPlaylist{
			ID:         strconv.FormatInt(item.ID, 10),
			Title:      item.Name,
			Subtitle:   fmt.Sprintf("网易云同步 · %d 首", item.TrackCount),
			CoverURL:   cover,
			Provider:   "netease",
			ProviderCN: "网易云",
			TrackCount: item.TrackCount,
		})
	}
	return out, nil
}
