package mgtv

import (
	"context"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"douyin/internal/netproxy"
)

const defaultUA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

// Channel represents a MangoTV top-level category channel.
type Channel struct {
	ID   int
	Name string
}

// Channels lists the main MangoTV PC Web channels.
var Channels = []Channel{
	{ID: 1, Name: "综艺"},
	{ID: 2, Name: "电视剧"},
	{ID: 3, Name: "电影"},
	{ID: 50, Name: "动漫"},
	{ID: 51, Name: "纪录片"},
	{ID: 10, Name: "少儿"},
}

// Clip is a series, variety show, or movie card in a feed or search result.
type Clip struct {
	ClipID     string
	VideoID    string
	Title      string
	Subtitle   string
	CoverURL   string
	UpdateInfo string
	Score      string
	Tags       []string
	IsVIP      bool
}

// Episode is one playable video item inside a Clip collection.
type Episode struct {
	VideoID  string
	ClipID   string
	Label    string // e.g. "第1集" or "2026-03-27期"
	Title    string // episode subtitle
	Duration string // e.g. "46:20"
	CoverURL string
	IsVIP    bool
}

// ClipDetail holds metadata and episode list for a collection.
type ClipDetail struct {
	ClipID   string
	Title    string
	Total    int
	Episodes []Episode
}

// StreamOption is one selectable quality tier (e.g. 蓝光, 超清, 高清, 标清).
type StreamOption struct {
	Name   string
	APIURL string
}

// PlayInfo holds the resolved HLS stream URL and available quality tiers.
type PlayInfo struct {
	VideoID   string
	Title     string
	Quality   string
	StreamURL string
	Headers   map[string]string
	Options   []StreamOption
}

// Client talks directly to MangoTV's PC Web JSON APIs.
type Client struct {
	http *http.Client
	mu   sync.RWMutex
	cook string
	did  string
}

// NewClient creates a MangoTV API client.
func NewClient() *Client {
	return &Client{
		http: &http.Client{Timeout: 12 * time.Second},
		did:  newUUID(),
	}
}

// SetProxy updates the HTTP transport proxy for MangoTV API requests.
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

func (c *Client) SetCookie(raw string) {
	c.mu.Lock()
	c.cook = strings.TrimSpace(raw)
	c.mu.Unlock()
}

func (c *Client) Cookie() string {
	c.mu.RLock()
	defer c.mu.RUnlock()
	return c.cook
}

func (c *Client) LoggedIn() bool {
	ck := c.Cookie()
	return strings.Contains(ck, "mgtv_session") || strings.Contains(ck, "HDCN") || strings.Contains(ck, "uuid=") || len(ck) > 40
}

func newUUID() string {
	var b [16]byte
	_, _ = rand.Read(b[:])
	b[6] = (b[6] & 0x0f) | 0x40
	b[8] = (b[8] & 0x3f) | 0x80
	return fmt.Sprintf("%x-%x-%x-%x-%x", b[0:4], b[4:6], b[6:8], b[8:10], b[10:16])
}

func encodeTK2(did string, ts int64) string {
	raw := fmt.Sprintf("did=%s|pno=1030|ver=0.3.0301|clit=%d", did, ts)
	b64 := base64.StdEncoding.EncodeToString([]byte(raw))
	b64 = strings.NewReplacer("+", "_", "/", "~", "=", "-").Replace(b64)
	runes := []rune(b64)
	for i, j := 0, len(runes)-1; i < j; i, j = i+1, j-1 {
		runes[i], runes[j] = runes[j], runes[i]
	}
	return string(runes)
}

func (c *Client) getJSON(ctx context.Context, rawURL string, out any) error {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, rawURL, nil)
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", defaultUA)
	req.Header.Set("Referer", "https://www.mgtv.com/")
	req.Header.Set("Origin", "https://www.mgtv.com")
	if ck := c.Cookie(); ck != "" {
		req.Header.Set("Cookie", ck)
	}
	resp, err := c.http.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("mgtv http %d", resp.StatusCode)
	}
	return json.NewDecoder(io.LimitReader(resp.Body, 4<<20)).Decode(out)
}

func normalizeImgURL(raw string) string {
	s := strings.TrimSpace(raw)
	if s == "" {
		return ""
	}
	if strings.HasPrefix(s, "//") {
		return "https:" + s
	}
	if strings.HasPrefix(s, "http://") {
		return "https://" + strings.TrimPrefix(s, "http://")
	}
	return s
}

// ListChannel fetches one page of MangoTV's channel library feed.
func (c *Client) ListChannel(ctx context.Context, channelID, page, pageSize int) ([]Clip, bool, error) {
	if page <= 0 {
		page = 1
	}
	if pageSize <= 0 || pageSize > 48 {
		pageSize = 24
	}
	u := fmt.Sprintf(
		"https://pianku.api.mgtv.com/rider/list/pcweb/v3?allowedRC=1&platform=pcweb&channelId=%d&pn=%d&pc=%d&hudong=1&_support=10000000",
		channelID, page, pageSize,
	)
	var resp struct {
		Code int    `json:"code"`
		Msg  string `json:"msg"`
		Data struct {
			HasMore bool `json:"hasMore"`
			HitDocs []struct {
				ClipID     string   `json:"clipId"`
				PlayPartID string   `json:"playPartId"`
				Title      string   `json:"title"`
				Story      string   `json:"story"`
				Subtitle   string   `json:"subtitle"`
				Img        string   `json:"img"`
				ImgH       string   `json:"imgUrlH"`
				UpdateInfo string   `json:"updateInfo"`
				Score      string   `json:"zhihuScore"`
				Kind       []string `json:"kind"`
				RightTop   struct {
					Text string `json:"text"`
				} `json:"rightCorner"`
			} `json:"hitDocs"`
		} `json:"data"`
	}
	if err := c.getJSON(ctx, u, &resp); err != nil {
		return nil, false, err
	}
	if resp.Code != 200 {
		return nil, false, fmt.Errorf("mgtv list error %d: %s", resp.Code, resp.Msg)
	}
	out := make([]Clip, 0, len(resp.Data.HitDocs))
	for _, d := range resp.Data.HitDocs {
		if d.ClipID == "" || d.Title == "" {
			continue
		}
		cover := normalizeImgURL(d.Img)
		if cover == "" {
			cover = normalizeImgURL(d.ImgH)
		}
		sub := strings.TrimSpace(d.Subtitle)
		if sub == "" {
			sub = strings.TrimSpace(d.Story)
		}
		if sub == "" && len(d.Kind) > 0 {
			sub = strings.Join(d.Kind, " · ")
		}
		out = append(out, Clip{
			ClipID:     d.ClipID,
			VideoID:    d.PlayPartID,
			Title:      strings.TrimSpace(d.Title),
			Subtitle:   sub,
			CoverURL:   cover,
			UpdateInfo: strings.TrimSpace(d.UpdateInfo),
			Score:      strings.TrimSpace(d.Score),
			Tags:       d.Kind,
			IsVIP:      strings.Contains(strings.ToUpper(d.RightTop.Text), "VIP"),
		})
	}
	return out, resp.Data.HasMore, nil
}

var (
	htmlTagRe = regexp.MustCompile(`<[^>]+>`)
	clipURLRe = regexp.MustCompile(`/(?:h|b)/(\d+)`)
)

// Search queries MangoTV's PC suggest/search endpoint and returns matching clips.
func (c *Client) Search(ctx context.Context, query string) ([]Clip, error) {
	q := strings.TrimSpace(query)
	if q == "" {
		return nil, nil
	}
	u := "https://mobileso.bz.mgtv.com/pc/suggest/v1?q=" + url.QueryEscape(q)
	var resp struct {
		Code int `json:"code"`
		Data struct {
			Suggest []struct {
				ID        any    `json:"id"`
				CID       any    `json:"cid"`
				Title     string `json:"title"`
				ShowTitle string `json:"showTitle"`
				Hit       string `json:"hit"`
				Desc      string `json:"desc"`
				TypeName  string `json:"typeName"`
				Img       string `json:"img"`
				Cover     string `json:"cover"`
				URL       string `json:"url"`
			} `json:"suggest"`
		} `json:"data"`
	}
	if err := c.getJSON(ctx, u, &resp); err != nil {
		return nil, err
	}
	seen := make(map[string]bool)
	out := make([]Clip, 0, len(resp.Data.Suggest))
	for _, it := range resp.Data.Suggest {
		clipID := ""
		if m := clipURLRe.FindStringSubmatch(it.URL); len(m) == 2 {
			clipID = m[1]
		}
		if clipID == "" {
			if s := jsonIDStr(it.CID); s != "" && s != "0" {
				clipID = s
			} else if s := jsonIDStr(it.ID); s != "" && s != "0" {
				clipID = s
			}
		}
		if clipID == "" || seen[clipID] {
			continue
		}
		seen[clipID] = true
		title := strings.TrimSpace(it.ShowTitle)
		if title == "" {
			title = strings.TrimSpace(it.Title)
		}
		if title == "" {
			title = strings.TrimSpace(htmlTagRe.ReplaceAllString(it.Hit, ""))
		}
		if title == "" {
			continue
		}
		cover := normalizeImgURL(it.Img)
		if cover == "" {
			cover = normalizeImgURL(it.Cover)
		}
		sub := strings.TrimSpace(it.Desc)
		if sub == "" {
			sub = strings.TrimSpace(it.TypeName)
		}
		out = append(out, Clip{
			ClipID:   clipID,
			Title:    title,
			Subtitle: sub,
			CoverURL: cover,
		})
	}
	return out, nil
}

func jsonIDStr(v any) string {
	switch x := v.(type) {
	case string:
		return strings.TrimSpace(x)
	case float64:
		if x <= 0 {
			return ""
		}
		return strconv.FormatInt(int64(x), 10)
	default:
		return ""
	}
}

// Episodes fetches the playable episode list for a collection clipID.
func (c *Client) Episodes(ctx context.Context, clipID string, page, size int) (ClipDetail, error) {
	if page <= 0 {
		page = 1
	}
	if size <= 0 || size > 60 {
		size = 50
	}
	u := fmt.Sprintf(
		"https://pcweb.api.mgtv.com/episode/list?collection_id=%s&page=%d&size=%d&_support=10000000",
		url.QueryEscape(clipID), page, size,
	)
	var resp struct {
		Code int `json:"code"`
		Data struct {
			Total int `json:"total"`
			List  []struct {
				VideoID string `json:"video_id"`
				ClipID  string `json:"clip_id"`
				T1      string `json:"t1"`
				T2      string `json:"t2"`
				T4      string `json:"t4"`
				Time    string `json:"time"`
				Img     string `json:"img"`
				IsVIP   string `json:"isvip"`
				URL     string `json:"url"`
			} `json:"list"`
		} `json:"data"`
	}
	if err := c.getJSON(ctx, u, &resp); err != nil {
		return ClipDetail{}, err
	}
	eps := make([]Episode, 0, len(resp.Data.List))
	for _, it := range resp.Data.List {
		vid := strings.TrimSpace(it.VideoID)
		if vid == "" {
			if idx := strings.LastIndex(it.URL, "/"); idx >= 0 {
				tail := strings.TrimSuffix(it.URL[idx+1:], ".html")
				if tail != "" {
					vid = tail
				}
			}
		}
		if vid == "" {
			continue
		}
		lbl := strings.TrimSpace(it.T4)
		if lbl == "" {
			lbl = strings.TrimSpace(it.T1)
		}
		if lbl == "" {
			lbl = "正片"
		}
		eps = append(eps, Episode{
			VideoID:  vid,
			ClipID:   clipID,
			Label:    lbl,
			Title:    strings.TrimSpace(it.T2),
			Duration: strings.TrimSpace(it.Time),
			CoverURL: normalizeImgURL(it.Img),
			IsVIP:    it.IsVIP == "1",
		})
	}
	return ClipDetail{
		ClipID:   clipID,
		Total:    resp.Data.Total,
		Episodes: eps,
	}, nil
}

// ResolveStream resolves a MangoTV videoID into a direct playable HLS .m3u8 URL
// and returns all available quality options.
func (c *Client) ResolveStream(ctx context.Context, videoID, preferQuality string) (PlayInfo, error) {
	videoID = strings.TrimSpace(videoID)
	if videoID == "" {
		return PlayInfo{}, errors.New("mgtv: empty video_id")
	}
	tk2 := encodeTK2(c.did, time.Now().Unix())

	// Step 1: player/video -> pm2 + info
	pvURL := fmt.Sprintf(
		"https://pcweb.api.mgtv.com/player/video?did=%s&suuid=%s&cxid=&tk2=%s&video_id=%s&type=pch5&_support=10000000",
		url.QueryEscape(c.did), url.QueryEscape(c.did), url.QueryEscape(tk2), url.QueryEscape(videoID),
	)
	var pv struct {
		Code int    `json:"code"`
		Msg  string `json:"msg"`
		Data struct {
			Atc struct {
				PM2 string `json:"pm2"`
			} `json:"atc"`
			Info struct {
				Title string `json:"title"`
			} `json:"info"`
		} `json:"data"`
	}
	if err := c.getJSON(ctx, pvURL, &pv); err != nil {
		return PlayInfo{}, err
	}
	if pv.Data.Atc.PM2 == "" {
		return PlayInfo{}, fmt.Errorf("mgtv: 无法获取播放凭证 (%s)", pv.Msg)
	}

	// Step 2: player/getSource -> stream_domain + quality list
	gsURL := fmt.Sprintf(
		"https://pcweb.api.mgtv.com/player/getSource?_support=10000000&tk2=%s&pm2=%s&video_id=%s&type=pch5",
		url.QueryEscape(tk2), url.QueryEscape(pv.Data.Atc.PM2), url.QueryEscape(videoID),
	)
	var gs struct {
		Code int    `json:"code"`
		Msg  string `json:"msg"`
		Data struct {
			StreamDomain []string `json:"stream_domain"`
			Stream       []struct {
				Name string `json:"name"`
				URL  string `json:"url"`
			} `json:"stream"`
		} `json:"data"`
	}
	if err := c.getJSON(ctx, gsURL, &gs); err != nil {
		return PlayInfo{}, err
	}
	if len(gs.Data.StreamDomain) == 0 {
		return PlayInfo{}, errors.New("mgtv: 未返回流媒体域名")
	}
	domain := strings.TrimRight(gs.Data.StreamDomain[0], "/")
	var opts []StreamOption
	for _, s := range gs.Data.Stream {
		if strings.TrimSpace(s.URL) == "" {
			continue
		}
		opts = append(opts, StreamOption{
			Name:   strings.TrimSpace(s.Name),
			APIURL: domain + s.URL,
		})
	}
	if len(opts) == 0 {
		return PlayInfo{}, errors.New("mgtv: 该集需要登录芒果TV会员账号观看")
	}

	// Pick requested quality or highest available quality.
	chosen := opts[len(opts)-1]
	if preferQuality != "" {
		for _, o := range opts {
			if o.Name == preferQuality {
				chosen = o
				break
			}
		}
	}

	// Step 3: resolve dispatch URL -> final direct HLS .m3u8 URL
	var disp struct {
		Status string `json:"status"`
		Info   string `json:"info"`
	}
	if err := c.getJSON(ctx, chosen.APIURL, &disp); err != nil {
		return PlayInfo{}, err
	}
	streamURL := strings.TrimSpace(disp.Info)
	if streamURL == "" {
		return PlayInfo{}, errors.New("mgtv: 解析直链为空")
	}
	return PlayInfo{
		VideoID:   videoID,
		Title:     strings.TrimSpace(pv.Data.Info.Title),
		Quality:   chosen.Name,
		StreamURL: streamURL,
		Headers: map[string]string{
			"User-Agent": defaultUA,
			"Referer":    "https://www.mgtv.com/",
		},
		Options: opts,
	}, nil
}

// UserProfile describes a logged-in MangoTV account.
type UserProfile struct {
	Nickname  string
	AvatarURL string
	UUID      string
	IsVIP     bool
	VIPLabel  string
}

func extractCookieField(cookie, key string) string {
	for _, part := range strings.Split(cookie, ";") {
		k, v, ok := strings.Cut(strings.TrimSpace(part), "=")
		if ok && strings.EqualFold(strings.TrimSpace(k), key) {
			if unesc, err := url.QueryUnescape(strings.TrimSpace(v)); err == nil && unesc != "" {
				return unesc
			}
			return strings.TrimSpace(v)
		}
	}
	return ""
}

// FetchProfile fetches the signed-in MangoTV user's nickname, avatar and VIP tier.
func (c *Client) FetchProfile(ctx context.Context) (UserProfile, error) {
	ck := c.Cookie()
	if ck == "" {
		return UserProfile{}, errors.New("not logged in")
	}
	prof := UserProfile{
		UUID:     extractCookieField(ck, "uuid"),
		Nickname: extractCookieField(ck, "nickname"),
	}
	if prof.UUID == "" {
		prof.UUID = extractCookieField(ck, "HDCN")
	}

	var resp struct {
		Code int `json:"code"`
		Data struct {
			Nickname  string `json:"nickname"`
			Avatar    string `json:"avatar"`
			HeadImg   string `json:"headImg"`
			IsVIP     any    `json:"isVip"`
			VipExpire string `json:"vipExpire"`
			UUID      string `json:"uuid"`
		} `json:"data"`
	}
	for _, ep := range []string{
		"https://i.mgtv.com/user/info?_support=10000000",
		"https://uc.api.mgtv.com/v1/user/getUserInfo?platform=pcweb&_support=10000000",
	} {
		if err := c.getJSON(ctx, ep, &resp); err == nil && (resp.Data.Nickname != "" || resp.Data.UUID != "") {
			if resp.Data.Nickname != "" {
				prof.Nickname = strings.TrimSpace(resp.Data.Nickname)
			}
			if resp.Data.Avatar != "" {
				prof.AvatarURL = normalizeImgURL(resp.Data.Avatar)
			} else if resp.Data.HeadImg != "" {
				prof.AvatarURL = normalizeImgURL(resp.Data.HeadImg)
			}
			if resp.Data.UUID != "" {
				prof.UUID = resp.Data.UUID
			}
			switch v := resp.Data.IsVIP.(type) {
			case bool:
				prof.IsVIP = v
			case float64:
				prof.IsVIP = v > 0
			case string:
				prof.IsVIP = v == "1" || strings.EqualFold(v, "true")
			}
			if prof.IsVIP {
				prof.VIPLabel = "芒果 VIP"
			} else {
				prof.VIPLabel = "已登录"
			}
			break
		}
	}
	if prof.Nickname == "" {
		if prof.UUID != "" && len(prof.UUID) > 6 {
			prof.Nickname = "芒果用户 · " + prof.UUID[:6]
		} else {
			prof.Nickname = "芒果TV用户"
		}
	}
	if prof.VIPLabel == "" {
		prof.VIPLabel = "已登录"
	}
	return prof, nil
}

// FetchCollections retrieves cloud-synced favorite/collected shows for the signed-in account.
func (c *Client) FetchCollections(ctx context.Context) ([]Clip, error) {
	if !c.LoggedIn() {
		return nil, nil
	}
	var resp struct {
		Code int `json:"code"`
		Data struct {
			List []struct {
				ClipID     any    `json:"clipId"`
				Collection any    `json:"collectionId"`
				VideoID    any    `json:"videoId"`
				Title      string `json:"title"`
				Name       string `json:"name"`
				ClipName   string `json:"clipName"`
				Subtitle   string `json:"subtitle"`
				Img        string `json:"img"`
				Image      string `json:"image"`
				Cover      string `json:"cover"`
				UpdateInfo string `json:"updateInfo"`
			} `json:"list"`
		} `json:"data"`
	}
	var out []Clip
	for _, ep := range []string{
		"https://nuc.api.mgtv.com/v1/collect/list?pageNum=1&pageSize=40&platform=pcweb&_support=10000000",
		"https://pcweb.api.mgtv.com/user/collect/list?page=1&size=40&_support=10000000",
	} {
		if err := c.getJSON(ctx, ep, &resp); err == nil && len(resp.Data.List) > 0 {
			for _, it := range resp.Data.List {
				cid := jsonIDStr(it.ClipID)
				if cid == "" {
					cid = jsonIDStr(it.Collection)
				}
				title := strings.TrimSpace(it.ClipName)
				if title == "" {
					title = strings.TrimSpace(it.Title)
				}
				if title == "" {
					title = strings.TrimSpace(it.Name)
				}
				if cid == "" || title == "" {
					continue
				}
				cover := normalizeImgURL(it.Img)
				if cover == "" {
					cover = normalizeImgURL(it.Image)
				}
				if cover == "" {
					cover = normalizeImgURL(it.Cover)
				}
				out = append(out, Clip{
					ClipID:     cid,
					VideoID:    jsonIDStr(it.VideoID),
					Title:      title,
					Subtitle:   strings.TrimSpace(it.Subtitle),
					CoverURL:   cover,
					UpdateInfo: strings.TrimSpace(it.UpdateInfo),
				})
			}
			break
		}
	}
	return out, nil
}

// FetchWatchHistory retrieves cloud watch history for the signed-in account.
func (c *Client) FetchWatchHistory(ctx context.Context) ([]Clip, error) {
	if !c.LoggedIn() {
		return nil, nil
	}
	var resp struct {
		Code int `json:"code"`
		Data struct {
			List []struct {
				ClipID     any    `json:"clipId"`
				Collection any    `json:"collectionId"`
				VideoID    any    `json:"videoId"`
				Title      string `json:"title"`
				ClipName   string `json:"clipName"`
				VideoName  string `json:"videoName"`
				Img        string `json:"img"`
				Image      string `json:"image"`
				Cover      string `json:"cover"`
			} `json:"list"`
		} `json:"data"`
	}
	var out []Clip
	for _, ep := range []string{
		"https://nuc.api.mgtv.com/v1/history/list?pageNum=1&pageSize=40&platform=pcweb&_support=10000000",
		"https://pcweb.api.mgtv.com/history/get?page=1&size=40&_support=10000000",
	} {
		if err := c.getJSON(ctx, ep, &resp); err == nil && len(resp.Data.List) > 0 {
			for _, it := range resp.Data.List {
				cid := jsonIDStr(it.ClipID)
				if cid == "" {
					cid = jsonIDStr(it.Collection)
				}
				title := strings.TrimSpace(it.ClipName)
				if title == "" {
					title = strings.TrimSpace(it.Title)
				}
				if cid == "" || title == "" {
					continue
				}
				cover := normalizeImgURL(it.Img)
				if cover == "" {
					cover = normalizeImgURL(it.Image)
				}
				if cover == "" {
					cover = normalizeImgURL(it.Cover)
				}
				out = append(out, Clip{
					ClipID:     cid,
					VideoID:    jsonIDStr(it.VideoID),
					Title:      title,
					Subtitle:   strings.TrimSpace(it.VideoName),
					CoverURL:   cover,
					UpdateInfo: strings.TrimSpace(it.VideoName),
				})
			}
			break
		}
	}
	return out, nil
}
