package iqiyi

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"

	"douyin/internal/netproxy"
)

const userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

type Channel struct {
	ID   string
	Name string
}

var Channels = []Channel{
	{ID: "2", Name: "电视剧"},
	{ID: "1", Name: "电影"},
	{ID: "6", Name: "综艺"},
	{ID: "4", Name: "动漫"},
	{ID: "3", Name: "纪录片"},
}

type Clip struct {
	ClipID     string `json:"clipId"`
	Title      string `json:"title"`
	Subtitle   string `json:"subtitle"`
	CoverURL   string `json:"coverUrl"`
	UpdateInfo string `json:"updateInfo"`
	Tag        string `json:"tag"`
	PlayURL    string `json:"playUrl"`
}

type Episode struct {
	VideoID  string `json:"videoId"`
	Label    string `json:"label"`
	Title    string `json:"title"`
	Duration string `json:"duration"`
	PlayURL  string `json:"playUrl"`
	IsVIP    bool   `json:"isVip"`
}

type ClipDetail struct {
	ClipID   string    `json:"clipId"`
	Title    string    `json:"title"`
	Total    int       `json:"total"`
	Episodes []Episode `json:"episodes"`
}

type Client struct {
	http *http.Client
}

func New() *Client {
	return &Client{
		http: &http.Client{Timeout: 12 * time.Second},
	}
}

// SetProxy updates the HTTP transport proxy for iQIYI API requests.
// An empty string restores direct connection.
func (c *Client) SetProxy(raw string) error {
	if c == nil {
		return nil
	}
	u, err := netproxy.Parse(raw)
	if err != nil {
		return err
	}
	if u == nil {
		c.http.Transport = nil
		return nil
	}
	c.http.Transport = netproxy.NewTransport(http.ProxyURL(u))
	return nil
}

func normalizeURL(u string) string {
	u = strings.TrimSpace(u)
	if strings.HasPrefix(u, "//") {
		return "https:" + u
	}
	if strings.HasPrefix(u, "http://") {
		return "https://" + strings.TrimPrefix(u, "http://")
	}
	return u
}

func upgradeIQiyiCover(rawURL string, sizes []string) string {
	u := normalizeURL(rawURL)
	if u == "" || !strings.HasSuffix(strings.ToLower(u), ".jpg") {
		return u
	}
	// Pick a crisp 16:9 HD landscape variant advertised by the API.
	preferred := []string{"832_468", "592_333", "480_270", "1080_608"}
	for _, want := range preferred {
		for _, s := range sizes {
			if s == want {
				return u[:len(u)-4] + "_" + want + ".jpg"
			}
		}
	}
	return u
}

func (c *Client) ListChannel(ctx context.Context, channelID string, page int) ([]Clip, bool, error) {
	if page < 1 {
		page = 1
	}
	endpoint := fmt.Sprintf("https://pcw-api.iqiyi.com/search/recommend/list?channel_id=%s&data_type=1&mode=24&page_id=%d&ret_num=24",
		url.QueryEscape(channelID), page)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, false, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Referer", "https://www.iqiyi.com/")
	resp, err := c.http.Do(req)
	if err != nil {
		return nil, false, err
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil {
		return nil, false, err
	}
	var res struct {
		Code string `json:"code"`
		Data struct {
			List []struct {
				AlbumID     json.Number `json:"albumId"`
				TvID        json.Number `json:"tvId"`
				Name        string      `json:"name"`
				Description string      `json:"description"`
				Focus       string      `json:"focus"`
				ImageURL    string      `json:"imageUrl"`
				ImageSize   []string    `json:"imageSize"`
				PlayURL     string      `json:"playUrl"`
				LatestOrder int         `json:"latestOrder"`
				VideoCount  int         `json:"videoCount"`
				Score       float64     `json:"score"`
				Categories  []string    `json:"categories"`
			} `json:"list"`
		} `json:"data"`
	}
	if err := json.Unmarshal(raw, &res); err != nil {
		return nil, false, err
	}
	var out []Clip
	seen := make(map[string]struct{})
	for _, it := range res.Data.List {
		aid := strings.TrimSpace(it.AlbumID.String())
		if aid == "" || aid == "0" {
			aid = strings.TrimSpace(it.TvID.String())
		}
		title := strings.TrimSpace(it.Name)
		if aid == "" || title == "" {
			continue
		}
		if _, ok := seen[aid]; ok {
			continue
		}
		seen[aid] = struct{}{}
		sub := strings.TrimSpace(it.Focus)
		if sub == "" {
			sub = strings.TrimSpace(it.Description)
		}
		upd := ""
		if it.VideoCount > 1 && it.LatestOrder >= it.VideoCount {
			upd = fmt.Sprintf("全%d集", it.VideoCount)
		} else if it.LatestOrder > 0 {
			upd = fmt.Sprintf("更新至%d集", it.LatestOrder)
		} else if it.Score > 0 {
			upd = fmt.Sprintf("%.1f分", it.Score)
		}
		tag := ""
		if len(it.Categories) > 0 {
			tag = strings.TrimSpace(it.Categories[0])
		}
		out = append(out, Clip{
			ClipID:     aid,
			Title:      title,
			Subtitle:   sub,
			CoverURL:   upgradeIQiyiCover(it.ImageURL, it.ImageSize),
			UpdateInfo: upd,
			Tag:        tag,
			PlayURL:    normalizeURL(it.PlayURL),
		})
	}
	return out, len(out) >= 18, nil
}

func (c *Client) Search(ctx context.Context, keyword string, page int) ([]Clip, bool, error) {
	keyword = strings.TrimSpace(keyword)
	if keyword == "" {
		return nil, false, nil
	}
	if page < 1 {
		page = 1
	}
	endpoint := fmt.Sprintf("https://search.video.iqiyi.com/o?if=html5&key=%s&pageNum=%d&pageSize=24&site=iqiyi",
		url.QueryEscape(keyword), page)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, false, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Referer", "https://www.iqiyi.com/")
	resp, err := c.http.Do(req)
	if err != nil {
		return nil, false, err
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 2<<20))
	if err != nil {
		return nil, false, err
	}
	var res struct {
		Code string `json:"code"`
		Data struct {
			DocInfos []struct {
				AlbumDocInfo struct {
					AlbumID      json.Number `json:"albumId"`
					AlbumTitle   string      `json:"albumTitle"`
					AlbumImg     string      `json:"albumImg"`
					AlbumLink    string      `json:"albumLink"`
					Channel      string      `json:"channel"`
					Region       string      `json:"region"`
					ReleaseDate  string      `json:"releaseDate"`
					Score        float64     `json:"score"`
					ItemTotalNum int         `json:"itemTotalNumber"`
				} `json:"albumDocInfo"`
			} `json:"docinfos"`
		} `json:"data"`
	}
	if err := json.Unmarshal(raw, &res); err != nil {
		return nil, false, err
	}
	var out []Clip
	seen := make(map[string]struct{})
	for _, d := range res.Data.DocInfos {
		a := d.AlbumDocInfo
		aid := strings.TrimSpace(a.AlbumID.String())
		title := strings.TrimSpace(a.AlbumTitle)
		if aid == "" || aid == "0" || title == "" {
			continue
		}
		if _, ok := seen[aid]; ok {
			continue
		}
		seen[aid] = struct{}{}
		sub := strings.TrimSpace(a.Region)
		if a.ReleaseDate != "" {
			if sub != "" {
				sub += " · " + a.ReleaseDate
			} else {
				sub = a.ReleaseDate
			}
		}
		upd := ""
		if a.ItemTotalNum > 1 {
			upd = fmt.Sprintf("全%d集", a.ItemTotalNum)
		} else if a.Score > 0 {
			upd = fmt.Sprintf("%.1f分", a.Score)
		}
		tag := strings.Split(a.Channel, ",")[0]
		out = append(out, Clip{
			ClipID:     aid,
			Title:      title,
			Subtitle:   sub,
			CoverURL:   normalizeURL(a.AlbumImg),
			UpdateInfo: upd,
			Tag:        strings.TrimSpace(tag),
			PlayURL:    normalizeURL(a.AlbumLink),
		})
	}
	return out, len(out) >= 12, nil
}

func (c *Client) Episodes(ctx context.Context, albumID string, fallbackPlayURL string) (ClipDetail, error) {
	albumID = strings.TrimSpace(albumID)
	if albumID == "" {
		return ClipDetail{}, fmt.Errorf("empty albumId")
	}
	endpoint := fmt.Sprintf("https://pcw-api.iqiyi.com/albums/album/avlistinfo?aid=%s&page=1&size=100", url.QueryEscape(albumID))
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return ClipDetail{}, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Referer", "https://www.iqiyi.com/")
	resp, err := c.http.Do(req)
	if err != nil {
		return ClipDetail{}, err
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil {
		return ClipDetail{}, err
	}
	var res struct {
		Code string `json:"code"`
		Data struct {
			Total      int `json:"total"`
			EpsodeList []struct {
				TvID       json.Number `json:"tvId"`
				Order      int         `json:"order"`
				ShortTitle string      `json:"shortTitle"`
				Name       string      `json:"name"`
				PlayURL    string      `json:"playUrl"`
				Duration   string      `json:"duration"`
				PayMark    int         `json:"payMark"`
			} `json:"epsodelist"`
		} `json:"data"`
	}
	if err := json.Unmarshal(raw, &res); err != nil {
		return ClipDetail{}, err
	}
	var eps []Episode
	for i, it := range res.Data.EpsodeList {
		playURL := normalizeURL(it.PlayURL)
		if playURL == "" {
			continue
		}
		ord := it.Order
		if ord <= 0 {
			ord = i + 1
		}
		label := "第" + strconv.Itoa(ord) + "集"
		title := strings.TrimSpace(it.ShortTitle)
		if title == "" {
			title = strings.TrimSpace(it.Name)
		}
		eps = append(eps, Episode{
			VideoID:  strings.TrimSpace(it.TvID.String()),
			Label:    label,
			Title:    title,
			Duration: strings.TrimSpace(it.Duration),
			PlayURL:  playURL,
			IsVIP:    it.PayMark > 0,
		})
	}
	if len(eps) == 0 && fallbackPlayURL != "" {
		eps = []Episode{{
			VideoID: albumID,
			Label:   "正片",
			PlayURL: normalizeURL(fallbackPlayURL),
		}}
	}
	return ClipDetail{
		ClipID:   albumID,
		Total:    len(eps),
		Episodes: eps,
	}, nil
}
