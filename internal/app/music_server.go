package app

import (
	"context"
	"embed"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"io/fs"
	"net"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"

	qrcode "github.com/skip2/go-qrcode"

	"douyin/internal/music"
)

//go:embed all:mineradio_web
var mineradioWebFS embed.FS

// musicLocalServer serves the authentic embedded Mineradio frontend
// (Three.js 3D particles, Emily / Beat Smoke / Sonic Topography / Sonic Workshop,
// 3D Playlist Shelf, DIY Visual Studio, Kinetic Lyrics Stage) backed by our
// native Go multi-platform music aggregation engine.
type musicLocalServer struct {
	addr string
	srv  *http.Server
	ln   net.Listener
}

func (m *musicApp) ensureServer() string {
	m.srvMu.Lock()
	defer m.srvMu.Unlock()
	if m.server != nil {
		return m.server.addr
	}
	ln, err := net.Listen("tcp", "127.0.0.1:43881")
	if err != nil {
		ln, err = net.Listen("tcp", "127.0.0.1:0")
	}
	if err != nil {
		return ""
	}
	sub, err := fs.Sub(mineradioWebFS, "mineradio_web")
	if err != nil {
		_ = ln.Close()
		return ""
	}
	fileSrv := http.FileServer(http.FS(sub))

	mux := http.NewServeMux()
	mux.HandleFunc("/api/", m.handleMineradioAPI)
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Cross-Origin-Resource-Policy", "cross-origin")
		if r.URL.Path == "/" || r.URL.Path == "/index.html" {
			w.Header().Set("Cache-Control", "no-store")
		}
		fileSrv.ServeHTTP(w, r)
	})

	srv := &http.Server{
		Handler:           mux,
		ReadHeaderTimeout: 10 * time.Second,
	}
	ls := &musicLocalServer{
		addr: "http://" + ln.Addr().String(),
		srv:  srv,
		ln:   ln,
	}
	m.server = ls
	go func() { _ = srv.Serve(ln) }()
	return ls.addr
}

func (m *musicApp) closeServer() {
	m.srvMu.Lock()
	ls := m.server
	m.server = nil
	m.srvMu.Unlock()
	if ls != nil {
		ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
		_ = ls.srv.Shutdown(ctx)
		cancel()
		_ = ls.ln.Close()
	}
}

func writeMusicJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

func (m *musicApp) cacheTrack(tr music.UnifiedTrack) {
	m.cacheMu.Lock()
	defer m.cacheMu.Unlock()
	if m.trackCache == nil {
		m.trackCache = make(map[string]music.UnifiedTrack)
	}
	if tr.ID != "" {
		m.trackCache[tr.ID] = tr
	}
	if tr.Primary.TrackID != "" {
		m.trackCache[tr.Primary.TrackID] = tr
	}
	for _, s := range tr.Sources {
		if s.TrackID != "" {
			m.trackCache[s.TrackID] = tr
		}
	}
}

func (m *musicApp) lookupTrack(id string) (music.UnifiedTrack, bool) {
	m.cacheMu.RLock()
	defer m.cacheMu.RUnlock()
	tr, ok := m.trackCache[id]
	return tr, ok
}

func (m *musicApp) cacheStreamHeaders(rawURL string, hdrs map[string]string) {
	if rawURL == "" || len(hdrs) == 0 {
		return
	}
	m.cacheMu.Lock()
	if m.streamHeaders == nil {
		m.streamHeaders = make(map[string]map[string]string)
	}
	cp := make(map[string]string, len(hdrs))
	for k, v := range hdrs {
		cp[k] = v
	}
	m.streamHeaders[rawURL] = cp
	m.cacheMu.Unlock()
}

func (m *musicApp) getCurated(ctx context.Context) []music.UnifiedPlaylist {
	m.cacheMu.RLock()
	if len(m.curatedCache) > 0 && time.Since(m.curatedAt) < 5*time.Minute {
		out := m.curatedCache
		m.cacheMu.RUnlock()
		return out
	}
	m.cacheMu.RUnlock()

	curated := m.eng.FetchCuratedPlaylists(ctx)
	for _, pl := range curated {
		for _, tr := range pl.Tracks {
			m.cacheTrack(tr)
		}
	}
	m.cacheMu.Lock()
	m.curatedCache = curated
	m.curatedAt = time.Now()
	m.cacheMu.Unlock()
	return curated
}

func splitArtists(artist string) []map[string]any {
	parts := strings.FieldsFunc(artist, func(r rune) bool {
		return r == '/' || r == '、' || r == ','
	})
	out := make([]map[string]any, 0, max(1, len(parts)))
	for i, p := range parts {
		name := strings.TrimSpace(p)
		if name == "" {
			continue
		}
		out = append(out, map[string]any{"id": i + 1, "name": name})
	}
	if len(out) == 0 {
		out = append(out, map[string]any{"id": 1, "name": strings.TrimSpace(artist)})
	}
	return out
}

func mapUnifiedToMineradioSong(tr music.UnifiedTrack, providerOverride string) map[string]any {
	prov := providerOverride
	if prov == "" {
		prov = "netease"
	}
	sid := tr.Primary.TrackID
	if sid == "" {
		sid = tr.ID
	}
	rec := map[string]any{
		"provider":   prov,
		"source":     prov,
		"type":       "song",
		"id":         sid,
		"name":       tr.Title,
		"artist":     tr.Artist,
		"artists":    splitArtists(tr.Artist),
		"artistId":   1,
		"album":      tr.Album,
		"albumId":    "",
		"cover":      tr.CoverURL,
		"duration":   tr.DurationMs,
		"popularity": 85,
		"fee":        0,
		"playable":   true,
	}
	if prov == "qq" {
		rec["mid"] = sid
		rec["mediaMid"] = sid
		rec["songmid"] = sid
		rec["qqId"] = sid
	}
	if prov == "kugou" {
		rec["hash"] = sid
	}
	return rec
}

func mapPlaylistMeta(pl music.UnifiedPlaylist, tag string) map[string]any {
	cnt := pl.TrackCount
	if cnt == 0 {
		cnt = len(pl.Tracks)
	}
	return map[string]any{
		"provider":   "netease",
		"source":     "netease",
		"type":       "playlist",
		"id":         pl.ID,
		"name":       pl.Title,
		"cover":      pl.CoverURL,
		"trackCount": cnt,
		"playCount":  0,
		"creator":    pl.Subtitle,
		"tag":        tag,
	}
}

func (m *musicApp) handleMineradioAPI(w http.ResponseWriter, r *http.Request) {
	if r.Method == http.MethodOptions {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, Range")
		w.WriteHeader(http.StatusNoContent)
		return
	}

	pn := r.URL.Path
	switch pn {
	case "/api/audio":
		m.handleAPIAudioProxy(w, r)
	case "/api/cover":
		m.handleAPICoverProxy(w, r)
	case "/api/discover/home":
		m.handleAPIDiscoverHome(w, r)
	case "/api/search":
		m.handleAPISearchNetEase(w, r)
	case "/api/qq/search":
		m.handleAPISearchQQ(w, r)
	case "/api/kugou/search":
		m.handleAPISearchKugou(w, r)
	case "/api/qishui/search":
		m.handleAPISearchQishui(w, r)
	case "/api/kuwo/search":
		m.handleAPISearchKuwo(w, r)
	case "/api/kugou/recommendations":
		m.handleAPIKugouRecs(w, r)
	case "/api/song/url":
		m.handleAPISongURL(w, r, "netease")
	case "/api/qq/song/url":
		m.handleAPISongURL(w, r, "qq")
	case "/api/kugou/song/url":
		m.handleAPISongURL(w, r, "kugou")
	case "/api/qishui/song/url":
		m.handleAPISongURL(w, r, "qishui")
	case "/api/kuwo/song/url":
		m.handleAPISongURL(w, r, "kuwo")
	case "/api/lyric", "/api/qq/lyric", "/api/kugou/lyric", "/api/qishui/lyric", "/api/kuwo/lyric":
		m.handleAPILyric(w, r)
	case "/api/user/playlists":
		m.handleAPIUserPlaylists(w, r)
	case "/api/playlist/tracks":
		m.handleAPIPlaylistTracks(w, r)
	case "/api/host/logo":
		w.Header().Set("Content-Type", "image/png")
		w.Header().Set("Cache-Control", "public, max-age=86400")
		_, _ = w.Write(musicLogoPNG)
	case "/api/host/action":
		m.handleAPIHostAction(w, r)
	case "/api/desktop/web-login":
		m.handleAPIDesktopWebLogin(w, r)
	case "/api/login/qr/key":
		m.handleAPINetEaseQRKey(w, r)
	case "/api/login/qr/create":
		m.handleAPINetEaseQRCreate(w, r)
	case "/api/login/qr/check":
		m.handleAPINetEaseQRCheck(w, r)
	case "/api/login/status":
		m.handleAPILoginStatus(w, r, "netease")
	case "/api/login/cookie":
		m.handleAPILoginCookie(w, r, "netease")
	case "/api/logout":
		m.setCookieFor("netease", "")
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true})
	case "/api/qq/login/status":
		m.handleAPILoginStatus(w, r, "qqmusic")
	case "/api/qq/login/cookie":
		m.handleAPILoginCookie(w, r, "qqmusic")
	case "/api/qq/logout":
		m.setCookieFor("qqmusic", "")
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true})
	case "/api/kugou/login/status":
		m.handleAPILoginStatus(w, r, "kugou")
	case "/api/kugou/login/cookie":
		m.handleAPILoginCookie(w, r, "kugou")
	case "/api/kugou/logout":
		m.setCookieFor("kugou", "")
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true})
	case "/api/qishui/status":
		m.handleAPILoginStatus(w, r, "qishui")
	case "/api/qishui/login/cookie":
		m.handleAPILoginCookie(w, r, "qishui")
	case "/api/qishui/logout":
		m.setCookieFor("qishui", "")
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true})
	case "/api/qishui/login/qrcode":
		m.handleAPIQishuiQRCode(w, r)
	case "/api/qishui/login/check":
		m.handleAPIQishuiQRCheck(w, r)
	case "/api/kuwo/login/status":
		m.handleAPILoginStatus(w, r, "kuwo")
	case "/api/kuwo/login/cookie":
		m.handleAPILoginCookie(w, r, "kuwo")
	case "/api/kuwo/logout":
		m.setCookieFor("kuwo", "")
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true})
	case "/api/spotify/status":
		writeMusicJSON(w, http.StatusOK, map[string]any{"loggedIn": false})
	case "/api/beatmap/cache":
		m.handleAPIBeatmapCache(w, r)
	case "/api/beatmap/cache/status":
		m.cacheMu.RLock()
		n := len(m.beatMapCache)
		m.cacheMu.RUnlock()
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true, "enabled": true, "count": n})
	case "/api/update/latest":
		writeMusicJSON(w, http.StatusOK, map[string]any{"hasUpdate": false, "currentVersion": "2.2.0"})
	case "/api/weather/ip-location":
		writeMusicJSON(w, http.StatusOK, map[string]any{
			"ok":       true,
			"location": map[string]any{"city": "本地", "latitude": 31.23, "longitude": 121.47, "timezone": "Asia/Shanghai"},
		})
	case "/api/weather/radio":
		m.handleAPIWeatherRadio(w, r)
	case "/api/song/like/check", "/api/qq/song/like/check", "/api/kugou/song/like/check":
		writeMusicJSON(w, http.StatusOK, map[string]any{"liked": false, "likedIds": []string{}})
	case "/api/song/comments", "/api/qq/song/comments", "/api/qishui/song/comments":
		writeMusicJSON(w, http.StatusOK, map[string]any{"comments": []any{}, "total": 0})
	case "/api/podcast/hot", "/api/podcast/search", "/api/podcast/my", "/api/podcast/programs", "/api/podcast/my/items":
		writeMusicJSON(w, http.StatusOK, map[string]any{"radios": []any{}, "programs": []any{}, "items": []any{}})
	case "/api/cookies":
		m.handleAPICookiesCompat(w, r)
	default:
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true})
	}
}

func (m *musicApp) handleAPIDiscoverHome(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	curated := m.getCurated(ctx)
	userLists, _ := m.eng.FetchNetEaseUserPlaylists(ctx)

	dailySongs := make([]map[string]any, 0, 24)
	playlists := make([]map[string]any, 0, 12)
	for i, pl := range curated {
		playlists = append(playlists, mapPlaylistMeta(pl, "平台精选"))
		if i == 0 {
			for _, tr := range pl.Tracks {
				dailySongs = append(dailySongs, mapUnifiedToMineradioSong(tr, "netease"))
			}
		}
	}
	for _, upl := range userLists {
		playlists = append(playlists, mapPlaylistMeta(upl, "我的歌单"))
	}

	hasNE := m.cookieFor("netease") != ""
	var userObj any
	if hasNE {
		userObj = map[string]any{"userId": 1, "nickname": "网易云已登录", "avatar": ""}
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"loggedIn":           true,
		"user":               userObj,
		"dailySongs":         dailySongs,
		"dailySongTotal":     len(dailySongs),
		"dailySongsComplete": true,
		"playlists":          playlists,
		"podcasts":           []any{},
		"mode":               "starter",
		"updatedAt":          time.Now().UnixMilli(),
	})
}

func (m *musicApp) handleAPISearchNetEase(w http.ResponseWriter, r *http.Request) {
	kw := strings.TrimSpace(r.URL.Query().Get("keywords"))
	if kw == "" {
		kw = strings.TrimSpace(r.URL.Query().Get("q"))
	}
	limit, _ := strconv.Atoi(r.URL.Query().Get("limit"))
	if limit <= 0 || limit > 50 {
		limit = 20
	}
	offset, _ := strconv.Atoi(r.URL.Query().Get("offset"))
	if kw == "" {
		writeMusicJSON(w, http.StatusOK, map[string]any{"songs": []any{}, "offset": offset, "limit": limit, "hasMore": false})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	tracks := m.eng.SearchByProvider(ctx, "netease", kw, limit)
	songs := make([]map[string]any, 0, len(tracks))
	for _, tr := range tracks {
		m.cacheTrack(tr)
		songs = append(songs, mapUnifiedToMineradioSong(tr, "netease"))
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"provider":   "netease",
		"songs":      songs,
		"offset":     offset,
		"limit":      limit,
		"nextOffset": offset + len(songs),
		"hasMore":    false,
	})
}

func (m *musicApp) handleAPISearchQQ(w http.ResponseWriter, r *http.Request) {
	kw := strings.TrimSpace(r.URL.Query().Get("keywords"))
	limit, _ := strconv.Atoi(r.URL.Query().Get("limit"))
	if limit <= 0 || limit > 30 {
		limit = 16
	}
	if kw == "" {
		writeMusicJSON(w, http.StatusOK, map[string]any{"provider": "qq", "songs": []any{}, "offset": 0, "limit": limit, "nextOffset": 0, "hasMore": false})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	tracks := m.eng.SearchByProvider(ctx, "qq", kw, limit)
	songs := make([]map[string]any, 0, len(tracks))
	for _, tr := range tracks {
		m.cacheTrack(tr)
		songs = append(songs, mapUnifiedToMineradioSong(tr, "qq"))
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"provider":   "qq",
		"songs":      songs,
		"offset":     0,
		"limit":      limit,
		"nextOffset": len(songs),
		"hasMore":    false,
	})
}

func (m *musicApp) handleAPISearchKugou(w http.ResponseWriter, r *http.Request) {
	kw := strings.TrimSpace(r.URL.Query().Get("keywords"))
	limit, _ := strconv.Atoi(r.URL.Query().Get("limit"))
	if limit <= 0 || limit > 20 {
		limit = 12
	}
	if kw == "" {
		writeMusicJSON(w, http.StatusOK, map[string]any{"provider": "kugou", "songs": []any{}, "offset": 0, "limit": limit, "nextOffset": 0, "hasMore": false})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	tracks := m.eng.SearchByProvider(ctx, "kugou", kw, limit)
	songs := make([]map[string]any, 0, len(tracks))
	for _, tr := range tracks {
		m.cacheTrack(tr)
		songs = append(songs, mapUnifiedToMineradioSong(tr, "kugou"))
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"provider":   "kugou",
		"songs":      songs,
		"offset":     0,
		"limit":      limit,
		"nextOffset": len(songs),
		"hasMore":    false,
	})
}

func (m *musicApp) handleAPISearchQishui(w http.ResponseWriter, r *http.Request) {
	kw := strings.TrimSpace(r.URL.Query().Get("keywords"))
	limit, _ := strconv.Atoi(r.URL.Query().Get("limit"))
	if limit <= 0 || limit > 20 {
		limit = 12
	}
	if kw == "" {
		writeMusicJSON(w, http.StatusOK, map[string]any{"provider": "qishui", "songs": []any{}, "offset": 0, "limit": limit, "nextOffset": 0, "hasMore": false})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	tracks := m.eng.SearchByProvider(ctx, "qishui", kw, limit)
	songs := make([]map[string]any, 0, len(tracks))
	for _, tr := range tracks {
		m.cacheTrack(tr)
		songs = append(songs, mapUnifiedToMineradioSong(tr, "qishui"))
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"provider":   "qishui",
		"songs":      songs,
		"offset":     0,
		"limit":      limit,
		"nextOffset": len(songs),
		"hasMore":    false,
	})
}

func (m *musicApp) handleAPISearchKuwo(w http.ResponseWriter, r *http.Request) {
	kw := strings.TrimSpace(r.URL.Query().Get("keywords"))
	limit, _ := strconv.Atoi(r.URL.Query().Get("limit"))
	if limit <= 0 || limit > 24 {
		limit = 14
	}
	if kw == "" {
		writeMusicJSON(w, http.StatusOK, map[string]any{"provider": "kuwo", "songs": []any{}, "offset": 0, "limit": limit, "nextOffset": 0, "hasMore": false})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	tracks := m.eng.SearchByProvider(ctx, "kuwo", kw, limit)
	songs := make([]map[string]any, 0, len(tracks))
	for _, tr := range tracks {
		m.cacheTrack(tr)
		songs = append(songs, mapUnifiedToMineradioSong(tr, "kuwo"))
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"provider":   "kuwo",
		"songs":      songs,
		"offset":     0,
		"limit":      limit,
		"nextOffset": len(songs),
		"hasMore":    false,
	})
}

func (m *musicApp) handleAPIKugouRecs(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	curated := m.getCurated(ctx)
	songs := make([]map[string]any, 0, 12)
	if len(curated) > 0 {
		for _, tr := range curated[0].Tracks {
			if len(songs) >= 12 {
				break
			}
			songs = append(songs, mapUnifiedToMineradioSong(tr, "kugou"))
		}
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{"provider": "kugou", "songs": songs})
}

func (m *musicApp) handleAPISongURL(w http.ResponseWriter, r *http.Request, prov string) {
	q := r.URL.Query()
	id := strings.TrimSpace(q.Get("id"))
	if id == "" {
		id = strings.TrimSpace(q.Get("mid"))
	}
	if id == "" {
		id = strings.TrimSpace(q.Get("hash"))
	}
	tr, ok := m.lookupTrack(id)
	if !ok {
		srcProv := "netease"
		switch prov {
		case "qq":
			srcProv = "qq"
		case "kuwo", "kugou":
			srcProv = "kuwo"
		case "qishui":
			srcProv = "bilibili"
		}
		durMs, _ := strconv.ParseInt(q.Get("duration"), 10, 64)
		tr = music.UnifiedTrack{
			ID:         srcProv + ":" + id,
			Title:      strings.TrimSpace(q.Get("name")),
			Artist:     strings.TrimSpace(q.Get("artist")),
			Album:      strings.TrimSpace(q.Get("album")),
			DurationMs: durMs,
			Primary: music.SourceRef{
				Provider: srcProv,
				TrackID:  id,
			},
		}
		tr.Sources = []music.SourceRef{tr.Primary}
	}

	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	res, err := m.eng.ResolvePlayable(ctx, tr)
	if err != nil {
		writeMusicJSON(w, http.StatusOK, map[string]any{
			"provider": prov,
			"url":      "",
			"playable": false,
			"trial":    false,
			"error":    err.Error(),
			"message":  err.Error(),
		})
		return
	}
	m.cacheStreamHeaders(res.StreamURL, res.Headers)
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"provider":    prov,
		"source":      res.ResolvedFrom,
		"url":         res.StreamURL,
		"playable":    true,
		"trial":       false,
		"br":          320000,
		"level":       res.Quality,
		"unblocked":   res.Unblocked,
		"loggedIn":    true,
		"isVip":       true,
		"vipLabel":    res.ResolvedFrom + " " + res.Quality,
		"sourceMatch": res.Unblocked,
	})
}

func (m *musicApp) handleAPILyric(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	id := strings.TrimSpace(q.Get("id"))
	if id == "" {
		id = strings.TrimSpace(q.Get("mid"))
	}
	if id == "" {
		id = strings.TrimSpace(q.Get("hash"))
	}
	if id == "" {
		writeMusicJSON(w, http.StatusOK, map[string]any{"lyric": "", "tlyric": "", "yrc": ""})
		return
	}

	ctx, cancel := context.WithTimeout(r.Context(), 10*time.Second)
	defer cancel()

	// Prefer direct NetEase lyric API when ID is numeric so Mineradio receives
	// original lrc + tlyric + word-by-word yrc verbatim.
	if _, err := strconv.ParseInt(id, 10, 64); err == nil {
		req, _ := http.NewRequestWithContext(ctx, http.MethodGet,
			"https://music.163.com/api/song/lyric?id="+url.QueryEscape(id)+"&lv=1&kv=1&tv=-1&yv=1", nil)
		req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
		req.Header.Set("Referer", "https://music.163.com/")
		if ck := m.cookieFor("netease"); ck != "" {
			req.Header.Set("Cookie", ck)
		}
		if resp, err := m.imgClient.Do(req); err == nil {
			defer resp.Body.Close()
			var raw struct {
				Lrc    struct{ Lyric string `json:"lyric"` } `json:"lrc"`
				Tlyric struct{ Lyric string `json:"lyric"` } `json:"tlyric"`
				Yrc    struct{ Lyric string `json:"lyric"` } `json:"yrc"`
				Romalrc struct{ Lyric string `json:"lyric"` } `json:"romalrc"`
			}
			if json.NewDecoder(io.LimitReader(resp.Body, 2<<20)).Decode(&raw) == nil && (raw.Lrc.Lyric != "" || raw.Yrc.Lyric != "") {
				writeMusicJSON(w, http.StatusOK, map[string]any{
					"lyric":   raw.Lrc.Lyric,
					"tlyric":  raw.Tlyric.Lyric,
					"yrc":     raw.Yrc.Lyric,
					"romalrc": raw.Romalrc.Lyric,
					"source":  "netease",
				})
				return
			}
		}
	}

	// Fallback: format lyrics from cached track resolution if available.
	if tr, ok := m.lookupTrack(id); ok {
		if res, err := m.eng.ResolvePlayable(ctx, tr); err == nil && len(res.Lyrics) > 0 {
			var lrcB, trB strings.Builder
			for _, line := range res.Lyrics {
				ts := formatLRCTime(line.TimeMs)
				lrcB.WriteString(ts + line.Text + "\n")
				if line.Translation != "" {
					trB.WriteString(ts + line.Translation + "\n")
				}
			}
			writeMusicJSON(w, http.StatusOK, map[string]any{
				"lyric":  lrcB.String(),
				"tlyric": trB.String(),
				"yrc":    "",
			})
			return
		}
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{"lyric": "", "tlyric": "", "yrc": ""})
}

func formatLRCTime(ms int64) string {
	if ms < 0 {
		ms = 0
	}
	min := ms / 60000
	sec := (ms % 60000) / 1000
	cs := (ms % 1000) / 10
	return fmt.Sprintf("[%02d:%02d.%02d]", min, sec, cs)
}

func (m *musicApp) handleAPIUserPlaylists(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	curated := m.getCurated(ctx)
	userLists, _ := m.eng.FetchNetEaseUserPlaylists(ctx)

	out := make([]map[string]any, 0, len(curated)+len(userLists))
	for _, upl := range userLists {
		out = append(out, mapPlaylistMeta(upl, "我的歌单"))
	}
	for _, pl := range curated {
		out = append(out, mapPlaylistMeta(pl, "平台精选"))
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"loggedIn":  true,
		"userId":    1,
		"playlists": out,
		"total":     len(out),
	})
}

func (m *musicApp) handleAPIPlaylistTracks(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimSpace(r.URL.Query().Get("id"))
	if id == "" {
		writeMusicJSON(w, http.StatusBadRequest, map[string]any{"error": "Missing playlist id", "tracks": []any{}})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()

	// Check curated charts first.
	for _, pl := range m.getCurated(ctx) {
		if pl.ID == id {
			tracks := make([]map[string]any, 0, len(pl.Tracks))
			for _, tr := range pl.Tracks {
				m.cacheTrack(tr)
				tracks = append(tracks, mapUnifiedToMineradioSong(tr, "netease"))
			}
			writeMusicJSON(w, http.StatusOK, map[string]any{
				"playlist": mapPlaylistMeta(pl, "平台精选"),
				"tracks":   tracks,
				"total":    len(tracks),
			})
			return
		}
	}

	// Otherwise load NetEase playlist tracks.
	pl, err := m.eng.FetchNetEasePlaylist(ctx, id, 60)
	if err != nil {
		writeMusicJSON(w, http.StatusOK, map[string]any{
			"playlist": map[string]any{"id": id, "name": "", "cover": "", "trackCount": 0},
			"tracks":   []any{},
			"error":    err.Error(),
		})
		return
	}
	tracks := make([]map[string]any, 0, len(pl.Tracks))
	for _, tr := range pl.Tracks {
		m.cacheTrack(tr)
		tracks = append(tracks, mapUnifiedToMineradioSong(tr, "netease"))
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"playlist": mapPlaylistMeta(pl, "网易云歌单"),
		"tracks":   tracks,
		"total":    len(tracks),
	})
}

func (m *musicApp) handleAPIHostAction(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeMusicJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false})
		return
	}
	var body struct {
		Action string `json:"action"`
	}
	_ = json.NewDecoder(io.LimitReader(r.Body, 16<<10)).Decode(&body)
	if m.owner != nil {
		m.owner.handleMusicHostAction(body.Action)
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (m *musicApp) handleAPIDesktopWebLogin(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeMusicJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false, "error": "POST required"})
		return
	}
	var body struct {
		Provider string `json:"provider"`
	}
	_ = json.NewDecoder(io.LimitReader(r.Body, 64<<10)).Decode(&body)
	if m.owner == nil {
		writeMusicJSON(w, http.StatusServiceUnavailable, map[string]any{"ok": false, "error": "desktop host unavailable"})
		return
	}
	cookie, err := m.owner.startMusicWebLogin(r.Context(), body.Provider)
	if err != nil {
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": false, "error": err.Error(), "message": err.Error()})
		return
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true, "cookie": cookie})
}

func makeQRDataURI(content string) (string, error) {
	pngBytes, err := qrcode.Encode(content, qrcode.Medium, 256)
	if err != nil {
		return "", err
	}
	return "data:image/png;base64," + base64.StdEncoding.EncodeToString(pngBytes), nil
}

func (m *musicApp) handleAPINetEaseQRKey(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), 10*time.Second)
	defer cancel()
	req, _ := http.NewRequestWithContext(ctx, http.MethodPost, "https://music.163.com/api/login/qrcode/unikey?type=1", nil)
	req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
	req.Header.Set("Referer", "https://music.163.com/")
	resp, err := m.imgClient.Do(req)
	if err != nil {
		writeMusicJSON(w, http.StatusBadGateway, map[string]any{"error": err.Error()})
		return
	}
	defer resp.Body.Close()
	var parsed struct {
		Code   int    `json:"code"`
		Unikey string `json:"unikey"`
	}
	_ = json.NewDecoder(io.LimitReader(resp.Body, 256<<10)).Decode(&parsed)
	if parsed.Unikey == "" {
		writeMusicJSON(w, http.StatusBadGateway, map[string]any{"error": "无法获取网易云二维码 key"})
		return
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{"key": parsed.Unikey})
}

func (m *musicApp) handleAPINetEaseQRCreate(w http.ResponseWriter, r *http.Request) {
	key := strings.TrimSpace(r.URL.Query().Get("key"))
	if key == "" {
		writeMusicJSON(w, http.StatusBadRequest, map[string]any{"error": "missing key"})
		return
	}
	qrURL := "https://music.163.com/login?codekey=" + url.QueryEscape(key)
	imgURI, err := makeQRDataURI(qrURL)
	if err != nil {
		writeMusicJSON(w, http.StatusInternalServerError, map[string]any{"error": err.Error()})
		return
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{"img": imgURI, "url": qrURL})
}

func (m *musicApp) handleAPINetEaseQRCheck(w http.ResponseWriter, r *http.Request) {
	key := strings.TrimSpace(r.URL.Query().Get("key"))
	if key == "" {
		writeMusicJSON(w, http.StatusBadRequest, map[string]any{"code": 800, "message": "missing key"})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 10*time.Second)
	defer cancel()
	req, _ := http.NewRequestWithContext(ctx, http.MethodPost,
		"https://music.163.com/api/login/qrcode/client/login?type=1&key="+url.QueryEscape(key), nil)
	req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
	req.Header.Set("Referer", "https://music.163.com/")
	resp, err := m.imgClient.Do(req)
	if err != nil {
		writeMusicJSON(w, http.StatusBadGateway, map[string]any{"code": 801, "error": err.Error()})
		return
	}
	defer resp.Body.Close()
	var parsed struct {
		Code      int    `json:"code"`
		Message   string `json:"message"`
		Nickname  string `json:"nickname"`
		AvatarURL string `json:"avatarUrl"`
	}
	_ = json.NewDecoder(io.LimitReader(resp.Body, 256<<10)).Decode(&parsed)
	if parsed.Code == 803 {
		var pairs []string
		for _, ck := range resp.Cookies() {
			if ck.Name != "" && ck.Value != "" {
				pairs = append(pairs, ck.Name+"="+ck.Value)
			}
		}
		if len(pairs) > 0 {
			m.setCookieFor("netease", strings.Join(pairs, "; "))
		}
		info := m.buildLoginStatusPayload(ctx, "netease")
		info["code"] = 803
		info["message"] = parsed.Message
		info["hasCookie"] = len(pairs) > 0
		writeMusicJSON(w, http.StatusOK, info)
		return
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"code":     parsed.Code,
		"message":  parsed.Message,
		"nickname": parsed.Nickname,
		"avatar":   parsed.AvatarURL,
	})
}

func (m *musicApp) handleAPIQishuiQRCode(w http.ResponseWriter, r *http.Request) {
	imgURI, err := makeQRDataURI("https://music.douyin.com/")
	if err != nil {
		writeMusicJSON(w, http.StatusInternalServerError, map[string]any{"error": err.Error()})
		return
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"token":  fmt.Sprintf("qs-%d", time.Now().UnixMilli()),
		"qrcode": imgURI,
	})
}

func (m *musicApp) handleAPIQishuiQRCheck(w http.ResponseWriter, r *http.Request) {
	if m.cookieFor("qishui") != "" {
		writeMusicJSON(w, http.StatusOK, m.buildLoginStatusPayload(r.Context(), "qishui"))
		return
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"provider":  "qishui",
		"loggedIn":  false,
		"status":    "waiting",
		"errorCode": 0,
	})
}

func extractCookieVal(cookie, key string) string {
	for _, part := range strings.Split(cookie, ";") {
		k, v, ok := strings.Cut(strings.TrimSpace(part), "=")
		if ok && strings.EqualFold(strings.TrimSpace(k), key) {
			return strings.TrimSpace(v)
		}
	}
	return ""
}

func (m *musicApp) fetchNetEaseProfile(ctx context.Context, cookie string) (uid int64, nick, avatar string, vip int) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, "https://music.163.com/api/nuser/account/get", nil)
	if err != nil {
		return 0, "", "", 0
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
	req.Header.Set("Referer", "https://music.163.com/")
	req.Header.Set("Cookie", cookie)
	resp, err := m.imgClient.Do(req)
	if err != nil {
		return 0, "", "", 0
	}
	defer resp.Body.Close()
	var body struct {
		Account struct {
			ID      int64 `json:"id"`
			VipType int   `json:"vipType"`
		} `json:"account"`
		Profile struct {
			UserID    int64  `json:"userId"`
			Nickname  string `json:"nickname"`
			AvatarURL string `json:"avatarUrl"`
			VipType   int    `json:"vipType"`
		} `json:"profile"`
	}
	if json.NewDecoder(io.LimitReader(resp.Body, 512<<10)).Decode(&body) != nil {
		return 0, "", "", 0
	}
	uid = body.Profile.UserID
	if uid == 0 {
		uid = body.Account.ID
	}
	vip = body.Profile.VipType
	if vip == 0 {
		vip = body.Account.VipType
	}
	return uid, body.Profile.Nickname, body.Profile.AvatarURL, vip
}

func (m *musicApp) buildLoginStatusPayload(ctx context.Context, plat string) map[string]any {
	ck := m.cookieFor(plat)
	normProv := plat
	if normProv == "qqmusic" {
		normProv = "qq"
	}
	if ck == "" {
		return map[string]any{
			"provider": normProv,
			"loggedIn": false,
		}
	}
	switch normProv {
	case "netease":
		uid, nick, avatar, vip := m.fetchNetEaseProfile(ctx, ck)
		if nick == "" {
			nick = "网易云用户"
		}
		if uid == 0 {
			uid = 1
		}
		return map[string]any{
			"provider":         "netease",
			"loggedIn":         true,
			"userId":           uid,
			"nickname":         nick,
			"avatar":           avatar,
			"vipType":          vip,
			"isVip":            vip > 0,
			"vipLabel":         onOff(vip > 0, "黑胶 VIP", "已登录"),
			"playbackKeyReady": true,
		}
	case "qq":
		uin := extractCookieVal(ck, "uin")
		if uin == "" {
			uin = extractCookieVal(ck, "wxuin")
		}
		uin = strings.TrimLeft(uin, "o0")
		if uin == "" {
			uin = "QQ用户"
		}
		return map[string]any{
			"provider":           "qq",
			"loggedIn":           true,
			"userId":             uin,
			"nickname":           "QQ音乐 · " + uin,
			"avatar":             "",
			"isVip":              true,
			"vipLevel":           "vip",
			"vipLabel":           "已联账号",
			"membershipKnown":    true,
			"membershipVerified": true,
			"playbackReady":      true,
			"playbackKeyReady":   true,
			"searchReady":        true,
		}
	case "kugou":
		uid := extractCookieVal(ck, "userid")
		if uid == "" {
			uid = "酷狗用户"
		}
		return map[string]any{
			"provider":           "kugou",
			"loggedIn":           true,
			"userId":             uid,
			"nickname":           "酷狗 · " + uid,
			"avatar":             "",
			"membershipKnown":    true,
			"membershipVerified": true,
			"playbackReady":      true,
			"playbackKeyReady":   true,
			"searchReady":        true,
		}
	case "kuwo":
		uid := extractCookieVal(ck, "userid")
		if uid == "" {
			uid = extractCookieVal(ck, "t3kwid")
		}
		if uid == "" {
			uid = "酷我用户"
		}
		return map[string]any{
			"provider":           "kuwo",
			"loggedIn":           true,
			"userId":             uid,
			"nickname":           "酷我 · " + uid,
			"avatar":             "",
			"membershipKnown":    true,
			"membershipVerified": true,
			"playbackReady":      true,
			"playbackKeyReady":   true,
			"searchReady":        true,
		}
	default: // qishui
		return map[string]any{
			"provider":           "qishui",
			"loggedIn":           true,
			"configured":         true,
			"webSession":         true,
			"cookieReady":        true,
			"membershipKnown":    true,
			"membershipVerified": true,
			"searchReady":        true,
			"userId":             "qishui",
			"nickname":           "汽水音乐用户",
			"avatar":             "",
			"playbackReady":      true,
			"playbackKeyReady":   true,
			"capabilities": map[string]any{
				"search":      true,
				"playableUrl": true,
			},
		}
	}
}

func (m *musicApp) handleAPILoginStatus(w http.ResponseWriter, r *http.Request, plat string) {
	ctx, cancel := context.WithTimeout(r.Context(), 8*time.Second)
	defer cancel()
	writeMusicJSON(w, http.StatusOK, m.buildLoginStatusPayload(ctx, plat))
}

func (m *musicApp) handleAPILoginCookie(w http.ResponseWriter, r *http.Request, plat string) {
	var body struct {
		Cookie string `json:"cookie"`
		Data   string `json:"data"`
		Text   string `json:"text"`
	}
	_ = json.NewDecoder(io.LimitReader(r.Body, 256<<10)).Decode(&body)
	raw := strings.TrimSpace(body.Cookie)
	if raw == "" {
		raw = strings.TrimSpace(body.Data)
	}
	if raw == "" {
		raw = strings.TrimSpace(body.Text)
	}
	if raw == "" {
		writeMusicJSON(w, http.StatusBadRequest, map[string]any{"loggedIn": false, "error": "Cookie 不能为空", "message": "Cookie 不能为空"})
		return
	}
	m.setCookieFor(plat, raw)
	// Invalidate curated cache so user playlists refresh immediately.
	m.cacheMu.Lock()
	m.curatedAt = time.Time{}
	m.cacheMu.Unlock()

	ctx, cancel := context.WithTimeout(r.Context(), 8*time.Second)
	defer cancel()
	info := m.buildLoginStatusPayload(ctx, plat)
	info["saved"] = true
	info["hasCookie"] = true
	writeMusicJSON(w, http.StatusOK, info)
}

func (m *musicApp) handleAPICookiesCompat(w http.ResponseWriter, r *http.Request) {
	switch r.Method {
	case http.MethodGet:
		writeMusicJSON(w, http.StatusOK, map[string]any{
			"netease":    m.cookieFor("netease"),
			"qqmusic":    m.cookieFor("qqmusic"),
			"hasNetEase": m.cookieFor("netease") != "",
			"hasQQ":      m.cookieFor("qqmusic") != "",
		})
	case http.MethodPost:
		var body struct {
			NetEase string `json:"netease"`
			QQMusic string `json:"qqmusic"`
		}
		if err := json.NewDecoder(io.LimitReader(r.Body, 256<<10)).Decode(&body); err != nil {
			writeMusicJSON(w, http.StatusBadRequest, map[string]any{"error": err.Error()})
			return
		}
		m.saveCookies(body.NetEase, body.QQMusic)
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true})
	}
}

func (m *musicApp) handleAPIBeatmapCache(w http.ResponseWriter, r *http.Request) {
	switch r.Method {
	case http.MethodGet:
		key := r.URL.Query().Get("key")
		m.cacheMu.RLock()
		raw, hit := m.beatMapCache[key]
		m.cacheMu.RUnlock()
		if !hit {
			writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true, "hit": false, "key": key})
			return
		}
		w.Header().Set("Content-Type", "application/json; charset=utf-8")
		w.Header().Set("Access-Control-Allow-Origin", "*")
		_, _ = w.Write(raw)
	case http.MethodPost:
		var body map[string]any
		if err := json.NewDecoder(io.LimitReader(r.Body, 4<<20)).Decode(&body); err != nil {
			writeMusicJSON(w, http.StatusBadRequest, map[string]any{"ok": false, "error": err.Error()})
			return
		}
		key, _ := body["key"].(string)
		if key != "" {
			resp, _ := json.Marshal(map[string]any{
				"ok":      true,
				"hit":     true,
				"key":     key,
				"map":     body["map"],
				"meta":    body["meta"],
				"savedAt": time.Now().UnixMilli(),
			})
			m.cacheMu.Lock()
			if m.beatMapCache == nil {
				m.beatMapCache = make(map[string]json.RawMessage)
			}
			m.beatMapCache[key] = resp
			m.cacheMu.Unlock()
		}
		writeMusicJSON(w, http.StatusOK, map[string]any{"ok": true, "saved": true})
	default:
		writeMusicJSON(w, http.StatusMethodNotAllowed, map[string]any{"ok": false})
	}
}

func (m *musicApp) handleAPIWeatherRadio(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), musicRequestTimeout)
	defer cancel()
	curated := m.getCurated(ctx)
	songs := make([]map[string]any, 0, 10)
	if len(curated) > 0 {
		for _, tr := range curated[0].Tracks {
			if len(songs) >= 10 {
				break
			}
			songs = append(songs, mapUnifiedToMineradioSong(tr, "netease"))
		}
	}
	writeMusicJSON(w, http.StatusOK, map[string]any{
		"ok":      true,
		"weather": map[string]any{"city": "本地", "label": "晴朗", "temperature": 22},
		"radio": map[string]any{
			"title":    "今日天气电台",
			"subtitle": "随此时此刻的氛围为你挑选",
			"songs":    songs,
		},
	})
}

func (m *musicApp) handleAPICoverProxy(w http.ResponseWriter, r *http.Request) {
	rawURL := strings.TrimSpace(r.URL.Query().Get("url"))
	if !strings.HasPrefix(rawURL, "http://") && !strings.HasPrefix(rawURL, "https://") {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		http.Error(w, "invalid cover url", http.StatusBadRequest)
		return
	}
	data, err := m.fetchCover(rawURL)
	if err != nil {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		http.Error(w, err.Error(), http.StatusBadGateway)
		return
	}
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Cross-Origin-Resource-Policy", "cross-origin")
	w.Header().Set("Cache-Control", "public, max-age=86400")
	w.Header().Set("Content-Type", http.DetectContentType(data))
	w.Header().Set("Content-Length", fmt.Sprintf("%d", len(data)))
	_, _ = w.Write(data)
}

func (m *musicApp) handleAPIAudioProxy(w http.ResponseWriter, r *http.Request) {
	rawURL := strings.TrimSpace(r.URL.Query().Get("url"))
	if !strings.HasPrefix(rawURL, "http://") && !strings.HasPrefix(rawURL, "https://") {
		http.Error(w, "invalid audio url", http.StatusBadRequest)
		return
	}
	req, err := http.NewRequestWithContext(r.Context(), http.MethodGet, rawURL, nil)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")

	m.cacheMu.RLock()
	hdrs := m.streamHeaders[rawURL]
	m.cacheMu.RUnlock()
	for k, v := range hdrs {
		req.Header.Set(k, v)
	}
	if req.Header.Get("Referer") == "" {
		low := strings.ToLower(rawURL)
		switch {
		case strings.Contains(low, "126.net") || strings.Contains(low, "163.com"):
			req.Header.Set("Referer", "https://music.163.com/")
		case strings.Contains(low, "qq.com") || strings.Contains(low, "gtimg"):
			req.Header.Set("Referer", "https://y.qq.com/")
		case strings.Contains(low, "kuwo.cn"):
			req.Header.Set("Referer", "https://www.kuwo.cn/")
		case strings.Contains(low, "bilivideo") || strings.Contains(low, "bilibili"):
			req.Header.Set("Referer", "https://www.bilibili.com/")
		}
	}
	if rng := r.Header.Get("Range"); rng != "" {
		req.Header.Set("Range", rng)
	}

	streamClient := &http.Client{Timeout: 0}
	resp, err := streamClient.Do(req)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadGateway)
		return
	}
	defer resp.Body.Close()

	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Cross-Origin-Resource-Policy", "cross-origin")
	w.Header().Set("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges")
	for _, h := range []string{"Content-Type", "Content-Length", "Content-Range", "Accept-Ranges"} {
		if v := resp.Header.Get(h); v != "" {
			w.Header().Set(h, v)
		}
	}
	if w.Header().Get("Content-Type") == "" {
		w.Header().Set("Content-Type", "audio/mpeg")
	}
	w.WriteHeader(resp.StatusCode)
	_, _ = io.Copy(w, resp.Body)
}
