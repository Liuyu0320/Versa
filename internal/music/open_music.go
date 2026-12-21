package music

import (
	"context"
	"encoding/json"
	"fmt"
	"html"
	"io"
	"net/http"
	"net/url"
	"strings"
)

type kuwoRawTrack struct {
	RID     string
	Title   string
	Artist  string
	Album   string
	Cover   string
	DurMs   int64
	Quality string
}

// searchKuwo searches Kuwo's public mobile search endpoint for broad Chinese music coverage.
func (e *Engine) searchKuwo(ctx context.Context, query string, limit int) ([]kuwoRawTrack, error) {
	if limit <= 0 {
		limit = 12
	}
	u := fmt.Sprintf("https://search.kuwo.cn/r.s?all=%s&ft=music&rformat=json&encoding=utf8&rn=%d&pn=0&vipver=MUSIC_9.1.1.2_BCS2",
		url.QueryEscape(query), limit)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", neteaseUA)
	resp, err := e.httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 2<<20))
	if err != nil {
		return nil, err
	}
	// Kuwo occasionally returns single-quoted JSON keys; normalize lightly.
	raw := strings.ReplaceAll(string(body), "'", `"`)
	var parsed struct {
		AbsList []struct {
			MusicRID string `json:"MUSICRID"`
			Name     string `json:"NAME"`
			Artist   string `json:"ARTIST"`
			Album    string `json:"ALBUM"`
			Duration string `json:"DURATION"`
			Pic      string `json:"hts_MVPIC"`
		} `json:"abslist"`
	}
	if err := json.Unmarshal([]byte(raw), &parsed); err != nil {
		return nil, err
	}
	out := make([]kuwoRawTrack, 0, len(parsed.AbsList))
	for _, item := range parsed.AbsList {
		rid := strings.TrimPrefix(strings.TrimSpace(item.MusicRID), "MUSIC_")
		if rid == "" || strings.TrimSpace(item.Name) == "" {
			continue
		}
		var durSec int64
		fmt.Sscanf(strings.TrimSpace(item.Duration), "%d", &durSec)
		cleanStr := func(v string) string {
			v = strings.ReplaceAll(v, "&nbsp;", " ")
			return strings.TrimSpace(html.UnescapeString(v))
		}
		out = append(out, kuwoRawTrack{
			RID:     rid,
			Title:   cleanStr(item.Name),
			Artist:  strings.ReplaceAll(cleanStr(item.Artist), "&", " / "),
			Album:   cleanStr(item.Album),
			Cover:   strings.TrimSpace(item.Pic),
			DurMs:   durSec * 1000,
			Quality: "320K",
		})
	}
	return out, nil
}

// resolveKuwoURL resolves a Kuwo track ID via Kuwo's public audio URL endpoint.
func (e *Engine) resolveKuwoURL(ctx context.Context, rid string) (string, string, error) {
	u := fmt.Sprintf("https://antiserver.kuwo.cn/anti.s?type=convert_url3&rid=%s&format=mp3", url.QueryEscape(rid))
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
	if err != nil {
		return "", "", err
	}
	req.Header.Set("User-Agent", neteaseUA)
	resp, err := e.httpClient.Do(req)
	if err != nil {
		return "", "", err
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 256<<10))
	if err != nil {
		return "", "", err
	}
	var parsed struct {
		Code int    `json:"code"`
		URL  string `json:"url"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil || !strings.HasPrefix(parsed.URL, "http") {
		return "", "", fmt.Errorf("kuwo url unavailable")
	}
	return strings.Replace(parsed.URL, "http://", "https://", 1), "192K", nil
}

// resolveGDStudioFallback queries the GD Studio open music API (netease/kuwo/joox) for free high-bitrate fallback.
func (e *Engine) resolveGDStudioFallback(ctx context.Context, source string, trackID string) (string, string, error) {
	if source == "" || trackID == "" {
		return "", "", fmt.Errorf("missing args")
	}
	u := fmt.Sprintf("https://music-api.gdstudio.xyz/api.php?types=url&source=%s&id=%s&br=320",
		url.QueryEscape(source), url.QueryEscape(trackID))
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
	if err != nil {
		return "", "", err
	}
	req.Header.Set("User-Agent", neteaseUA)
	resp, err := e.httpClient.Do(req)
	if err != nil {
		return "", "", err
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 256<<10))
	if err != nil {
		return "", "", err
	}
	var parsed struct {
		URL string `json:"url"`
		BR  int    `json:"br"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil || !strings.HasPrefix(parsed.URL, "http") {
		return "", "", fmt.Errorf("gdstudio empty")
	}
	q := "320K"
	if parsed.BR >= 740 {
		q = "FLAC"
	} else if parsed.BR > 0 && parsed.BR <= 128 {
		q = "128K"
	}
	return strings.Replace(parsed.URL, "http://", "https://", 1), q, nil
}
