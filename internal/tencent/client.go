package tencent

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"regexp"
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
	{ID: "100113", Name: "电视剧"},
	{ID: "100173", Name: "电影"},
	{ID: "100109", Name: "综艺"},
	{ID: "100119", Name: "动漫"},
	{ID: "100105", Name: "纪录片"},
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

// SetProxy updates the HTTP transport proxy for Tencent API requests.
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

func (c *Client) ListChannel(ctx context.Context, channelID string, page int) ([]Clip, bool, error) {
	if page < 1 {
		page = 1
	}
	pageIdx := fmt.Sprintf("%d", page-1)
	payload := map[string]any{
		"page_context": map[string]string{
			"page_index": pageIdx,
		},
		"page_params": map[string]string{
			"page_id":       "channel_list_second_page",
			"page_type":     "operation",
			"channel_id":    channelID,
			"filter_params": "sort=75",
			"page":          pageIdx,
		},
		"page_bypass_params": map[string]any{
			"params": map[string]string{
				"page_id":       "channel_list_second_page",
				"page_type":     "operation",
				"channel_id":    channelID,
				"filter_params": "sort=75",
				"caller_id":     "3000010",
				"platform_id":   "2",
				"data_mode":     "default",
				"user_mode":     "default",
			},
			"scene":           "operation",
			"abtest_bypass_id": "123",
		},
	}
	body, err := json.Marshal(payload)
	if err != nil {
		return nil, false, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost,
		"https://pbaccess.video.qq.com/trpc.vector_layout.page_view.PageService/getPage?video_appid=3000010",
		bytes.NewReader(body))
	if err != nil {
		return nil, false, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Referer", "https://v.qq.com/")
	req.Header.Set("Origin", "https://v.qq.com")
	req.Header.Set("Content-Type", "application/json")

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
		Ret  int `json:"ret"`
		Data struct {
			HasNextPage bool `json:"has_next_page"`
			CardList    []struct {
				ChildrenList struct {
					List struct {
						Cards []struct {
							Params map[string]string `json:"params"`
						} `json:"cards"`
					} `json:"list"`
				} `json:"children_list"`
			} `json:"CardList"`
		} `json:"data"`
	}
	if err := json.Unmarshal(raw, &res); err != nil {
		return nil, false, err
	}
	seen := make(map[string]struct{})
	var out []Clip
	for _, block := range res.Data.CardList {
		for _, card := range block.ChildrenList.List.Cards {
			p := card.Params
			cid := strings.TrimSpace(p["cid"])
			title := strings.TrimSpace(p["title"])
			if cid == "" || title == "" {
				continue
			}
			if _, ok := seen[cid]; ok {
				continue
			}
			seen[cid] = struct{}{}
			cover := normalizeURL(p["new_pic_hz"])
			if cover == "" {
				cover = normalizeURL(p["new_pic_vt"])
			}
			tag := strings.TrimSpace(p["main_genre"])
			if tag == "" {
				tag = strings.TrimSpace(p["area_name"])
			}
			out = append(out, Clip{
				ClipID:     cid,
				Title:      title,
				Subtitle:   strings.TrimSpace(p["second_title"]),
				CoverURL:   cover,
				UpdateInfo: strings.TrimSpace(p["timelong"]),
				Tag:        tag,
				PlayURL:    fmt.Sprintf("https://v.qq.com/x/cover/%s.html", cid),
			})
		}
	}
	return out, res.Data.HasNextPage && len(out) > 0, nil
}

var reQQCoverCID = regexp.MustCompile(`/vcover_(?:vt|hz)_pic/0/([a-zA-Z0-9]{15})`)

func (c *Client) Search(ctx context.Context, keyword string, page int) ([]Clip, bool, error) {
	keyword = strings.TrimSpace(keyword)
	if keyword == "" {
		return nil, false, nil
	}
	if page < 1 {
		page = 1
	}
	endpoint := fmt.Sprintf("https://search.video.iqiyi.com/o?if=html5&key=%s&pageNum=%d&pageSize=24&site=qq",
		url.QueryEscape(keyword), page)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, false, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Referer", "https://v.qq.com/")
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
					AlbumTitle   string `json:"albumTitle"`
					AlbumImg     string `json:"albumImg"`
					AlbumLink    string `json:"albumLink"`
					Channel      string `json:"channel"`
					Region       string `json:"region"`
					ReleaseDate  string `json:"releaseDate"`
					ItemTotalNum int    `json:"itemTotalNumber"`
				} `json:"albumDocInfo"`
			} `json:"docinfos"`
		} `json:"data"`
	}
	if err := json.Unmarshal(raw, &res); err != nil {
		return nil, false, err
	}
	seen := make(map[string]struct{})
	var out []Clip
	for _, d := range res.Data.DocInfos {
		a := d.AlbumDocInfo
		title := strings.TrimSpace(a.AlbumTitle)
		if title == "" {
			continue
		}
		cid := ""
		if m := reQQCoverCID.FindStringSubmatch(a.AlbumImg); len(m) == 2 {
			cid = m[1]
		}
		if cid == "" {
			continue
		}
		if _, ok := seen[cid]; ok {
			continue
		}
		seen[cid] = struct{}{}
		upd := ""
		if a.ItemTotalNum > 1 {
			upd = fmt.Sprintf("共%d集", a.ItemTotalNum)
		}
		sub := strings.TrimSpace(a.Region)
		if a.ReleaseDate != "" {
			if sub != "" {
				sub += " · " + a.ReleaseDate
			} else {
				sub = a.ReleaseDate
			}
		}
		tag := strings.Split(a.Channel, ",")[0]
		out = append(out, Clip{
			ClipID:     cid,
			Title:      title,
			Subtitle:   sub,
			CoverURL:   normalizeURL(a.AlbumImg),
			UpdateInfo: upd,
			Tag:        strings.TrimSpace(tag),
			PlayURL:    fmt.Sprintf("https://v.qq.com/x/cover/%s.html", cid),
		})
	}
	return out, len(out) >= 12, nil
}

func (c *Client) Episodes(ctx context.Context, clipID string) (ClipDetail, error) {
	clipID = strings.TrimSpace(clipID)
	if clipID == "" {
		return ClipDetail{}, fmt.Errorf("empty clipId")
	}
	payload := map[string]any{
		"page_params": map[string]string{
			"req_from":         "web_vsite",
			"page_id":          "vsite_episode_list",
			"page_type":        "detail_operation",
			"id_type":          "1",
			"page_size":        "100",
			"cid":              clipID,
			"vid":              "",
			"lid":              "",
			"page_num":         "",
			"page_context":     "",
			"detail_page_type": "1",
		},
		"has_cache": 1,
	}
	body, err := json.Marshal(payload)
	if err != nil {
		return ClipDetail{}, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost,
		"https://pbaccess.video.qq.com/trpc.universal_backend_service.page_server_rpc.PageServer/GetPageData?video_appid=3000010&vplatform=2",
		bytes.NewReader(body))
	if err != nil {
		return ClipDetail{}, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Referer", "https://v.qq.com/")
	req.Header.Set("Origin", "https://v.qq.com")
	req.Header.Set("Content-Type", "application/json")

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
		Ret  int `json:"ret"`
		Data struct {
			ModuleListDatas []struct {
				ModuleDatas []struct {
					ItemDataLists struct {
						ItemDatas []struct {
							ItemParams map[string]string `json:"item_params"`
						} `json:"item_datas"`
					} `json:"item_data_lists"`
				} `json:"module_datas"`
			} `json:"module_list_datas"`
		} `json:"data"`
	}
	if err := json.Unmarshal(raw, &res); err != nil {
		return ClipDetail{}, err
	}
	var eps []Episode
	seen := make(map[string]struct{})
	for _, m := range res.Data.ModuleListDatas {
		for _, md := range m.ModuleDatas {
			for _, it := range md.ItemDataLists.ItemDatas {
				p := it.ItemParams
				vid := strings.TrimSpace(p["vid"])
				if vid == "" {
					continue
				}
				if _, ok := seen[vid]; ok {
					continue
				}
				// Skip trailers when full episodes exist unless it's the only item.
				if p["is_trailer"] == "1" {
					continue
				}
				seen[vid] = struct{}{}
				label := strings.TrimSpace(p["c_title_output"])
				if label == "" {
					label = strings.TrimSpace(p["title"])
				}
				if label != "" && len(label) <= 4 && label[0] >= '0' && label[0] <= '9' {
					label = "第" + strings.TrimLeft(label, "0") + "集"
				}
				if label == "" {
					label = fmt.Sprintf("第%d集", len(eps)+1)
				}
				title := strings.TrimSpace(p["union_title"])
				if title == "" {
					title = strings.TrimSpace(p["play_title"])
				}
				isVIP := strings.Contains(strings.ToUpper(p["image_url_vertical"]), "VIP") ||
					p["is_vip"] == "1" || strings.Contains(strings.ToUpper(p["uni_imgtag"]), "VIP")
				eps = append(eps, Episode{
					VideoID:  vid,
					Label:    label,
					Title:    title,
					Duration: strings.TrimSpace(p["duration"]),
					PlayURL:  fmt.Sprintf("https://v.qq.com/x/cover/%s/%s.html", clipID, vid),
					IsVIP:    isVIP,
				})
			}
		}
	}
	if len(eps) == 0 {
		eps = []Episode{{
			VideoID: clipID,
			Label:   "正片",
			PlayURL: fmt.Sprintf("https://v.qq.com/x/cover/%s.html", clipID),
		}}
	}
	return ClipDetail{
		ClipID:   clipID,
		Total:    len(eps),
		Episodes: eps,
	}, nil
}
