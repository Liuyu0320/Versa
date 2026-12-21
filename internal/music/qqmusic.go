package music

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"html"
	"io"
	"net/http"
	"net/url"
	"strings"
)

type qqRawTrack struct {
	SongMid  string
	AlbumMid string
	Title    string
	Artist   string
	Album    string
	Cover    string
	DurMs    int64
	VIP      bool
	Quality  string
}

func (e *Engine) searchQQMusic(ctx context.Context, query string, limit int) ([]qqRawTrack, error) {
	if limit <= 0 {
		limit = 16
	}
	payload := map[string]any{
		"comm": map[string]any{
			"ct": "19",
			"cv": "1859",
			"uin": "0",
		},
		"req": map[string]any{
			"method": "DoSearchForQQMusicDesktop",
			"module": "music.search.SearchCgiService",
			"param": map[string]any{
				"grp":           1,
				"num_per_page":  limit,
				"page_num":      1,
				"query":         query,
				"search_type":   0,
			},
		},
	}
	rawBody, _ := json.Marshal(payload)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, "https://u.y.qq.com/cgi-bin/musicu.fcg", bytes.NewReader(rawBody))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json; charset=utf-8")
	req.Header.Set("Referer", "https://y.qq.com/")
	req.Header.Set("User-Agent", neteaseUA)
	if ck := e.cookie("qqmusic"); ck != "" {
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
		Req struct {
			Data struct {
				Body struct {
					Song struct {
						List []struct {
							Mid      string `json:"mid"`
							Name     string `json:"name"`
							Interval int64  `json:"interval"`
							Singer   []struct {
								Name string `json:"name"`
							} `json:"singer"`
							Album struct {
								Mid  string `json:"mid"`
								Name string `json:"name"`
							} `json:"album"`
							Pay struct {
								PayPlay int `json:"pay_play"`
							} `json:"pay"`
							File struct {
								SizeFlac int64 `json:"size_flac"`
								Size320  int64 `json:"size_320mp3"`
							} `json:"file"`
						} `json:"list"`
					} `json:"song"`
				} `json:"body"`
			} `json:"data"`
		} `json:"req"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return nil, err
	}
	list := parsed.Req.Data.Body.Song.List
	out := make([]qqRawTrack, 0, len(list))
	for _, s := range list {
		if s.Mid == "" || strings.TrimSpace(s.Name) == "" {
			continue
		}
		singers := make([]string, 0, len(s.Singer))
		for _, sg := range s.Singer {
			if strings.TrimSpace(sg.Name) != "" {
				singers = append(singers, strings.TrimSpace(sg.Name))
			}
		}
		q := "128K"
		if s.File.SizeFlac > 0 {
			q = "FLAC"
		} else if s.File.Size320 > 0 {
			q = "320K"
		}
		cover := ""
		if s.Album.Mid != "" {
			cover = fmt.Sprintf("https://y.gtimg.cn/music/photo_new/T002R500x500M000%s.jpg", s.Album.Mid)
		}
		cleanQQ := func(v string) string {
			v = strings.ReplaceAll(v, "&nbsp;", " ")
			return strings.TrimSpace(html.UnescapeString(v))
		}
		out = append(out, qqRawTrack{
			SongMid:  s.Mid,
			AlbumMid: s.Album.Mid,
			Title:    cleanQQ(s.Name),
			Artist:   cleanQQ(strings.Join(singers, " / ")),
			Album:    cleanQQ(s.Album.Name),
			Cover:    cover,
			DurMs:    s.Interval * 1000,
			VIP:      s.Pay.PayPlay == 1,
			Quality:  q,
		})
	}
	return out, nil
}

func (e *Engine) fetchQQMusicLyric(ctx context.Context, songMid string) []LyricLine {
	if strings.TrimSpace(songMid) == "" {
		return nil
	}
	u := fmt.Sprintf("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=%s&format=json&nobase64=1", url.QueryEscape(songMid))
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
	if err != nil {
		return nil
	}
	req.Header.Set("Referer", "https://y.qq.com/")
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
		Lyric string `json:"lyric"`
		Trans string `json:"trans"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return nil
	}
	return ParseLRC(parsed.Lyric, parsed.Trans)
}

func (e *Engine) resolveQQMusicURL(ctx context.Context, songMid string) (streamURL string, quality string, fromLabel string, err error) {
	ck := e.cookie("qqmusic")
	uin := "0"
	if ck != "" {
		for _, part := range strings.Split(ck, ";") {
			kv := strings.SplitN(strings.TrimSpace(part), "=", 2)
			if len(kv) == 2 && (kv[0] == "uin" || kv[0] == "p_uin") {
				uin = strings.TrimLeft(kv[1], "o")
			}
		}
	}
	candidates := []struct {
		prefix string
		ext    string
		q      string
	}{
		{"M800", "mp3", "320K"},
		{"M500", "mp3", "128K"},
		{"C400", "m4a", "128K"},
	}
	for _, cand := range candidates {
		filename := fmt.Sprintf("%s%s%s.%s", cand.prefix, songMid, songMid, cand.ext)
		payload := map[string]any{
			"req_0": map[string]any{
				"module": "vkey.GetVkeyServer",
				"method": "CgiGetVkey",
				"param": map[string]any{
					"guid":      "10000",
					"songmid":   []string{songMid},
					"filename":  []string{filename},
					"songtype":  []int{0},
					"uin":       uin,
					"loginflag": 1,
					"platform":  "20",
				},
			},
			"comm": map[string]any{"uin": uin, "format": "json", "ct": 24, "cv": 0},
		}
		rawBody, _ := json.Marshal(payload)
		req, rErr := http.NewRequestWithContext(ctx, http.MethodPost, "https://u.y.qq.com/cgi-bin/musicu.fcg", bytes.NewReader(rawBody))
		if rErr != nil {
			continue
		}
		req.Header.Set("Content-Type", "application/json")
		req.Header.Set("Referer", "https://y.qq.com/")
		req.Header.Set("User-Agent", neteaseUA)
		if ck != "" {
			req.Header.Set("Cookie", ck)
		}
		resp, dErr := e.httpClient.Do(req)
		if dErr != nil {
			continue
		}
		body, _ := io.ReadAll(io.LimitReader(resp.Body, 512<<10))
		resp.Body.Close()

		var parsed struct {
			Req0 struct {
				Data struct {
					SIP        []string `json:"sip"`
					MidURLInfo []struct {
						PURL string `json:"purl"`
					} `json:"midurlinfo"`
				} `json:"data"`
			} `json:"req_0"`
		}
		if json.Unmarshal(body, &parsed) != nil || len(parsed.Req0.Data.MidURLInfo) == 0 {
			continue
		}
		purl := parsed.Req0.Data.MidURLInfo[0].PURL
		if purl == "" {
			continue
		}
		sip := "https://ws.stream.qqmusic.qq.com/"
		if len(parsed.Req0.Data.SIP) > 0 && parsed.Req0.Data.SIP[0] != "" {
			sip = strings.Replace(parsed.Req0.Data.SIP[0], "http://", "https://", 1)
		}
		lbl := "QQ音乐直连"
		if ck != "" {
			lbl = "QQ音乐 VIP"
		}
		return sip + purl, cand.q, lbl, nil
	}
	return "", "", "", fmt.Errorf("qq music vkey empty")
}
