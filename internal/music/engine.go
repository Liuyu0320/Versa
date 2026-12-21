package music

import (
	"context"
	"crypto/sha1"
	"encoding/hex"
	"fmt"
	"io"
	"net/http"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

// ProxyRegistrar registers an upstream stream URL with headers and returns a local proxy URL.
type ProxyRegistrar func(upstreamURL string, headers map[string]string, mimeHint string) string

type cachedResolution struct {
	res       ResolvedStream
	expiresAt time.Time
}

// Engine unifies NetEase, QQ Music, Kuwo, and Bilibili Hi-Res Audio into one seamless platform.
type Engine struct {
	httpClient   *http.Client
	probeClient  *http.Client
	getCookie    CookieProvider
	register     ProxyRegistrar
	mu           sync.Mutex
	biliBuvid    string
	resolveCache map[string]cachedResolution
}

// NewEngine creates a unified multi-platform music engine.
func NewEngine(getCookie CookieProvider, register ProxyRegistrar) *Engine {
	transport := &http.Transport{
		MaxIdleConns:        64,
		MaxIdleConnsPerHost: 16,
		IdleConnTimeout:     60 * time.Second,
	}
	return &Engine{
		httpClient: &http.Client{
			Timeout:   8 * time.Second,
			Transport: transport,
		},
		probeClient: &http.Client{
			Timeout:   5 * time.Second,
			Transport: transport,
		},
		getCookie:    getCookie,
		register:     register,
		resolveCache: make(map[string]cachedResolution),
	}
}

func (e *Engine) cookie(platform string) string {
	if e.getCookie == nil {
		return ""
	}
	return strings.TrimSpace(e.getCookie(platform))
}

var nonAlnumRe = regexp.MustCompile(`[\s\-_()（）\[\]【】《》'".,!?:;/\\·•~]+`)
var parenNoiseRe = regexp.MustCompile(`(\([^)]*\)|（[^）]*）|\[[^\]]*\]|【[^】]*】)`)

func normalizeKey(s string) string {
	s = strings.ToLower(strings.TrimSpace(s))
	s = parenNoiseRe.ReplaceAllString(s, "")
	s = nonAlnumRe.ReplaceAllString(s, "")
	return s
}

func makeCompositeID(title, artist string) string {
	firstArtist := strings.Split(artist, "/")[0]
	key := normalizeKey(title) + "::" + normalizeKey(firstArtist)
	sum := sha1.Sum([]byte(key))
	return hex.EncodeToString(sum[:8])
}

func qualityRank(q string) int {
	switch strings.ToUpper(q) {
	case "FLAC", "HI-RES":
		return 4
	case "320K":
		return 3
	case "192K":
		return 2
	default:
		return 1
	}
}

// SearchByProvider queries a single upstream music platform directly and returns
// UnifiedTrack items tagged with that provider so multi-platform frontends can
// query all sources concurrently without duplicating upstream requests.
func (e *Engine) SearchByProvider(ctx context.Context, provider, query string, limit int) []UnifiedTrack {
	query = strings.TrimSpace(query)
	if query == "" {
		return nil
	}
	if limit <= 0 {
		limit = 16
	}
	sctx, cancel := context.WithTimeout(ctx, 6*time.Second)
	defer cancel()

	switch strings.ToLower(strings.TrimSpace(provider)) {
	case "netease":
		raw, err := e.searchNetEase(sctx, query, limit)
		if err != nil {
			return nil
		}
		out := make([]UnifiedTrack, 0, len(raw))
		for i, s := range raw {
			ref := SourceRef{
				Provider:    "netease",
				ProviderCN:  "网易云",
				TrackID:     strconv.FormatInt(s.ID, 10),
				Quality:     s.Quality,
				RequiresVIP: s.Fee == 1,
				DurationMs:  s.DurMs,
			}
			out = append(out, UnifiedTrack{
				ID:          "netease:" + ref.TrackID,
				Title:       strings.TrimSpace(s.Title),
				Artist:      strings.TrimSpace(s.Artist),
				Album:       strings.TrimSpace(s.Album),
				CoverURL:    s.Cover,
				DurationMs:  s.DurMs,
				BestQuality: s.Quality,
				Sources:     []SourceRef{ref},
				Primary:     ref,
				SourceCount: 1,
				Score:       80.0 - float64(i),
			})
		}
		return out

	case "qq", "qqmusic":
		raw, err := e.searchQQMusic(sctx, query, limit)
		if err != nil {
			return nil
		}
		out := make([]UnifiedTrack, 0, len(raw))
		for i, s := range raw {
			ref := SourceRef{
				Provider:    "qq",
				ProviderCN:  "QQ音乐",
				TrackID:     s.SongMid,
				AlbumID:     s.AlbumMid,
				Quality:     s.Quality,
				RequiresVIP: s.VIP,
				DurationMs:  s.DurMs,
			}
			out = append(out, UnifiedTrack{
				ID:          "qq:" + ref.TrackID,
				Title:       strings.TrimSpace(s.Title),
				Artist:      strings.TrimSpace(s.Artist),
				Album:       strings.TrimSpace(s.Album),
				CoverURL:    s.Cover,
				DurationMs:  s.DurMs,
				BestQuality: s.Quality,
				Sources:     []SourceRef{ref},
				Primary:     ref,
				SourceCount: 1,
				Score:       79.0 - float64(i),
			})
		}
		return out

	case "kugou", "kuwo":
		raw, err := e.searchKuwo(sctx, query, limit)
		if err != nil {
			return nil
		}
		out := make([]UnifiedTrack, 0, len(raw))
		for i, s := range raw {
			ref := SourceRef{
				Provider:    "kuwo",
				ProviderCN:  "酷我",
				TrackID:     s.RID,
				Quality:     s.Quality,
				RequiresVIP: false,
				DurationMs:  s.DurMs,
			}
			out = append(out, UnifiedTrack{
				ID:          "kuwo:" + ref.TrackID,
				Title:       strings.TrimSpace(s.Title),
				Artist:      strings.TrimSpace(s.Artist),
				Album:       strings.TrimSpace(s.Album),
				CoverURL:    s.Cover,
				DurationMs:  s.DurMs,
				BestQuality: s.Quality,
				Sources:     []SourceRef{ref},
				Primary:     ref,
				SourceCount: 1,
				Score:       76.0 - float64(i),
			})
		}
		return out

	case "qishui", "bilibili":
		raw, err := e.searchBilibiliAudio(sctx, query, limit)
		if err != nil {
			return nil
		}
		out := make([]UnifiedTrack, 0, len(raw))
		for i, b := range raw {
			if b.DurMs < 45_000 || b.DurMs > 12*60_000 {
				continue
			}
			ref := SourceRef{
				Provider:    "bilibili",
				ProviderCN:  "B站音频",
				TrackID:     b.BVID,
				BVID:        b.BVID,
				Quality:     "320K",
				RequiresVIP: false,
				DurationMs:  b.DurMs,
			}
			out = append(out, UnifiedTrack{
				ID:          "bilibili:" + ref.TrackID,
				Title:       strings.TrimSpace(b.Title),
				Artist:      strings.TrimSpace(b.Author),
				Album:       "",
				CoverURL:    b.Cover,
				DurationMs:  b.DurMs,
				BestQuality: "320K",
				Sources:     []SourceRef{ref},
				Primary:     ref,
				SourceCount: 1,
				Score:       72.0 - float64(i),
			})
		}
		return out

	default:
		return e.SearchUnified(sctx, query, limit)
	}
}

// SearchUnified queries NetEase, QQ Music, Kuwo, and Bilibili concurrently and deduplicates tracks.
func (e *Engine) SearchUnified(ctx context.Context, query string, limit int) []UnifiedTrack {
	query = strings.TrimSpace(query)
	if query == "" {
		return nil
	}
	if limit <= 0 {
		limit = 24
	}
	sctx, cancel := context.WithTimeout(ctx, 6*time.Second)
	defer cancel()

	var (
		wg       sync.WaitGroup
		neTracks []neteaseRawTrack
		qqTracks []qqRawTrack
		kwTracks []kuwoRawTrack
		biTracks []biliAudioCandidate
	)

	wg.Add(4)
	go func() {
		defer wg.Done()
		if res, err := e.searchNetEase(sctx, query, 16); err == nil {
			neTracks = res
		}
	}()
	go func() {
		defer wg.Done()
		if res, err := e.searchQQMusic(sctx, query, 16); err == nil {
			qqTracks = res
		}
	}()
	go func() {
		defer wg.Done()
		if res, err := e.searchKuwo(sctx, query, 10); err == nil {
			kwTracks = res
		}
	}()
	go func() {
		defer wg.Done()
		if res, err := e.searchBilibiliAudio(sctx, query+" 官方", 8); err == nil {
			biTracks = res
		}
	}()
	wg.Wait()

	merged := make(map[string]*UnifiedTrack)
	order := make([]string, 0, 48)

	addOrMerge := func(title, artist, album, cover string, durMs int64, ref SourceRef, baseScore float64) {
		if strings.TrimSpace(title) == "" {
			return
		}
		id := makeCompositeID(title, artist)
		existing, ok := merged[id]
		if !ok {
			t := &UnifiedTrack{
				ID:          id,
				Title:       strings.TrimSpace(title),
				Artist:      strings.TrimSpace(artist),
				Album:       strings.TrimSpace(album),
				CoverURL:    cover,
				DurationMs:  durMs,
				BestQuality: ref.Quality,
				Sources:     []SourceRef{ref},
				Primary:     ref,
				SourceCount: 1,
				Score:       baseScore,
			}
			merged[id] = t
			order = append(order, id)
			return
		}
		// Keep at most one best candidate per provider (prefer free & higher quality).
		for idx, s := range existing.Sources {
			if s.Provider == ref.Provider {
				better := (s.RequiresVIP && !ref.RequiresVIP) ||
					(s.RequiresVIP == ref.RequiresVIP && qualityRank(ref.Quality) > qualityRank(s.Quality))
				if better {
					existing.Sources[idx] = ref
				}
				return
			}
		}
		existing.Sources = append(existing.Sources, ref)
		existing.SourceCount = len(existing.Sources)
		if existing.CoverURL == "" && cover != "" {
			existing.CoverURL = cover
		}
		if existing.Album == "" && album != "" {
			existing.Album = album
		}
		if existing.DurationMs == 0 && durMs > 0 {
			existing.DurationMs = durMs
		}
		if qualityRank(ref.Quality) > qualityRank(existing.BestQuality) {
			existing.BestQuality = ref.Quality
		}
		existing.Score += 7.0 // Cross-platform availability boosts reliability score.
	}

	normQ := normalizeKey(query)
	qTokens := strings.Fields(strings.ToLower(query))
	matchBonus := func(title, artist string) float64 {
		nt := normalizeKey(title)
		na := normalizeKey(artist)
		lowTitle := strings.ToLower(title)
		bonus := 0.0
		if nt == normQ {
			bonus += 24
		} else if strings.Contains(nt, normQ) || strings.Contains(normQ, nt) {
			bonus += 14
		}
		for _, tok := range qTokens {
			tk := normalizeKey(tok)
			if tk == "" {
				continue
			}
			if na != "" && strings.Contains(na, tk) {
				bonus += 14
			}
			if nt != "" && strings.Contains(nt, tk) {
				bonus += 8
			}
		}
		for _, noise := range []string{"原唱", "翻唱", "伴奏", "cover", "dj版", "铃声", "片段"} {
			if strings.Contains(lowTitle, noise) {
				bonus -= 22
			}
		}
		return bonus
	}

	for i, s := range neTracks {
		ref := SourceRef{
			Provider:    "netease",
			ProviderCN:  "网易云",
			TrackID:     strconv.FormatInt(s.ID, 10),
			Quality:     s.Quality,
			RequiresVIP: s.Fee == 1,
			DurationMs:  s.DurMs,
		}
		score := 80.0 - float64(i)*1.2 + matchBonus(s.Title, s.Artist)
		if !ref.RequiresVIP {
			score += 5.0
		}
		addOrMerge(s.Title, s.Artist, s.Album, s.Cover, s.DurMs, ref, score)
	}

	for i, s := range qqTracks {
		ref := SourceRef{
			Provider:    "qq",
			ProviderCN:  "QQ音乐",
			TrackID:     s.SongMid,
			AlbumID:     s.AlbumMid,
			Quality:     s.Quality,
			RequiresVIP: s.VIP,
			DurationMs:  s.DurMs,
		}
		score := 79.0 - float64(i)*1.2 + matchBonus(s.Title, s.Artist)
		if !ref.RequiresVIP {
			score += 5.0
		}
		addOrMerge(s.Title, s.Artist, s.Album, s.Cover, s.DurMs, ref, score)
	}

	for i, s := range kwTracks {
		ref := SourceRef{
			Provider:    "kuwo",
			ProviderCN:  "酷我",
			TrackID:     s.RID,
			Quality:     s.Quality,
			RequiresVIP: false,
			DurationMs:  s.DurMs,
		}
		score := 72.0 - float64(i)*1.4 + matchBonus(s.Title, s.Artist)
		addOrMerge(s.Title, s.Artist, s.Album, s.Cover, s.DurMs, ref, score)
	}

	// Only merge Bilibili candidates onto existing tracks or add as standalone if few official results exist.
	for i, b := range biTracks {
		if b.DurMs < 45_000 || b.DurMs > 10*60_000 {
			continue
		}
		ref := SourceRef{
			Provider:    "bilibili",
			ProviderCN:  "B站音频",
			TrackID:     b.BVID,
			BVID:        b.BVID,
			Quality:     "320K",
			RequiresVIP: false,
			DurationMs:  b.DurMs,
		}
		// Attach to an existing merged track if title matches closely.
		matched := false
		nb := normalizeKey(b.Title)
		for _, id := range order {
			t := merged[id]
			nt := normalizeKey(t.Title)
			if nt != "" && strings.Contains(nb, nt) {
				hasBili := false
				for _, existingRef := range t.Sources {
					if existingRef.Provider == "bilibili" {
						hasBili = true
						break
					}
				}
				if !hasBili {
					t.Sources = append(t.Sources, ref)
					t.SourceCount = len(t.Sources)
					t.Score += 5.0
				}
				matched = true
				break
			}
		}
		if !matched && len(order) < 6 {
			score := 64.0 - float64(i)*1.5 + matchBonus(b.Title, b.Author)
			addOrMerge(b.Title, b.Author, "B站音乐", b.Cover, b.DurMs, ref, score)
		}
	}

	out := make([]UnifiedTrack, 0, len(order))
	for _, id := range order {
		t := *merged[id]
		if t.Score > 99.5 {
			t.Score = 99.5
		}
		out = append(out, t)
	}
	sort.SliceStable(out, func(i, j int) bool {
		return out[i].Score > out[j].Score
	})
	if len(out) > limit {
		out = out[:limit]
	}
	return out
}

// probeAudioStream checks that a URL actually serves real full-length audio (rejecting HTML errors and 30s VIP trials).
func (e *Engine) probeAudioStream(ctx context.Context, targetURL string, headers map[string]string, expectedDurMs int64) (contentLen int64, mime string, ok bool) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, targetURL, nil)
	if err != nil {
		return 0, "", false
	}
	req.Header.Set("Range", "bytes=0-1023")
	req.Header.Set("User-Agent", neteaseUA)
	for k, v := range headers {
		req.Header.Set(k, v)
	}
	resp, err := e.probeClient.Do(req)
	if err != nil {
		return 0, "", false
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 2048))

	if resp.StatusCode != http.StatusOK && resp.StatusCode != http.StatusPartialContent {
		return 0, "", false
	}
	ct := strings.ToLower(resp.Header.Get("Content-Type"))
	if strings.Contains(ct, "text/html") || strings.Contains(ct, "application/json") || strings.Contains(ct, "text/plain") {
		return 0, ct, false
	}
	// Parse total length from Content-Range (bytes 0-1023/TOTAL) or Content-Length.
	total := resp.ContentLength
	if cr := resp.Header.Get("Content-Range"); cr != "" {
		if idx := strings.LastIndex(cr, "/"); idx >= 0 {
			if parsed, pErr := strconv.ParseInt(strings.TrimSpace(cr[idx+1:]), 10, 64); pErr == nil && parsed > 0 {
				total = parsed
			}
		}
	}
	// Reject 30-second VIP trials: a 90s+ full song at >=128kbps is > 1.3MB; a 30s trial is ~480KB.
	if expectedDurMs >= 90_000 && total > 0 && total < 850_000 {
		return total, ct, false
	}
	if ct == "" || ct == "application/octet-stream" {
		ct = "audio/mpeg"
	}
	return total, ct, true
}

// ResolvePlayable resolves a verified full-length audio stream + synced lyrics across all music providers.
func (e *Engine) ResolvePlayable(ctx context.Context, track UnifiedTrack) (*ResolvedStream, error) {
	cacheKey := track.ID
	if cacheKey == "" {
		cacheKey = makeCompositeID(track.Title, track.Artist)
	}
	e.mu.Lock()
	if cached, ok := e.resolveCache[cacheKey]; ok && time.Now().Before(cached.expiresAt) {
		e.mu.Unlock()
		resCopy := cached.res
		return &resCopy, nil
	}
	e.mu.Unlock()

	rctx, cancel := context.WithTimeout(ctx, 14*time.Second)
	defer cancel()

	// Fetch synced lyrics concurrently while resolving audio stream.
	var (
		lyricWG sync.WaitGroup
		lyrics  []LyricLine
	)
	lyricWG.Add(1)
	go func() {
		defer lyricWG.Done()
		lyrics = e.fetchBestLyrics(rctx, track)
	}()

	var errs []string
	var chosenURL, chosenQuality, chosenFrom, chosenMime string
	var chosenHeaders map[string]string
	var chosenLen int64
	var unblocked bool

	tryCandidate := func(u, q, from string, hdrs map[string]string, isUnblock bool) bool {
		if u == "" {
			return false
		}
		clen, mime, ok := e.probeAudioStream(rctx, u, hdrs, track.DurationMs)
		if !ok {
			errs = append(errs, fmt.Sprintf("%s: 试听/失效(%dB)", from, clen))
			return false
		}
		chosenURL = u
		chosenQuality = q
		chosenFrom = from
		chosenMime = mime
		chosenHeaders = hdrs
		chosenLen = clen
		unblocked = isUnblock
		return true
	}

	// Step 1: Try attached sources in track.Sources (NetEase -> QQ -> Kuwo -> Bilibili).
	sources := track.Sources
	if len(sources) == 0 && track.Primary.Provider != "" {
		sources = []SourceRef{track.Primary}
	}

	for _, src := range sources {
		switch src.Provider {
		case "netease":
			if u, q, lbl, err := e.resolveNetEaseURL(rctx, src.TrackID); err == nil {
				if tryCandidate(u, q, lbl, map[string]string{"Referer": "https://music.163.com/"}, false) {
					goto resolved
				}
			}
		case "qq":
			if u, q, lbl, err := e.resolveQQMusicURL(rctx, src.TrackID); err == nil {
				if tryCandidate(u, q, lbl, map[string]string{"Referer": "https://y.qq.com/"}, false) {
					goto resolved
				}
			}
		case "kuwo":
			if u, q, err := e.resolveKuwoURL(rctx, src.TrackID); err == nil {
				if tryCandidate(u, q, "酷我直连", nil, false) {
					goto resolved
				}
			}
		case "bilibili":
			bvid := src.BVID
			if bvid == "" {
				bvid = src.TrackID
			}
			if u, q, hdrs, err := e.resolveBilibiliDASH(rctx, bvid); err == nil {
				if tryCandidate(u, q, "B站高码率音频", hdrs, false) {
					goto resolved
				}
			}
		}
	}

	// Step 2: Automatic Cross-Platform Unblocker (for VIP-locked / greyed tracks!).
	// 2a. Try GD Studio open aggregator for NetEase/Kuwo source IDs.
	for _, src := range sources {
		if src.Provider == "netease" || src.Provider == "kuwo" {
			if u, q, err := e.resolveGDStudioFallback(rctx, src.Provider, src.TrackID); err == nil {
				if tryCandidate(u, q, "多源自动解灰("+src.ProviderCN+")", nil, true) {
					goto resolved
				}
			}
		}
	}

	// 2b. Try Kuwo cross-search by Title + Artist.
	if track.Title != "" {
		qStr := strings.TrimSpace(track.Title + " " + strings.Split(track.Artist, "/")[0])
		if kwList, err := e.searchKuwo(rctx, qStr, 4); err == nil {
			for _, kw := range kwList {
				if u, q, rErr := e.resolveKuwoURL(rctx, kw.RID); rErr == nil {
					if tryCandidate(u, q, "酷我自动补源", nil, true) {
						goto resolved
					}
				}
			}
		}
	}

	// 2c. Ultimate Full-Length Unblocker: Bilibili Hi-Res M4A DASH Audio (never 30s clipped!).
	if track.Title != "" {
		if u, q, hdrs, err := e.findBestBilibiliUnblock(rctx, track.Title, track.Artist, track.DurationMs); err == nil {
			if tryCandidate(u, q, "B站高码率补源", hdrs, true) {
				goto resolved
			}
		}
	}

resolved:
	lyricWG.Wait()

	if chosenURL == "" {
		return nil, fmt.Errorf("未找到可用完整音源 (%s)", strings.Join(errs, "; "))
	}

	proxyURL := chosenURL
	if e.register != nil {
		proxyURL = e.register(chosenURL, chosenHeaders, chosenMime)
	}

	res := ResolvedStream{
		TrackID:        cacheKey,
		StreamURL:      chosenURL,
		ProxyURL:       proxyURL,
		Headers:        chosenHeaders,
		MimeType:       chosenMime,
		Quality:        chosenQuality,
		ResolvedFrom:   chosenFrom,
		Unblocked:      unblocked,
		ContentLength:  chosenLen,
		CoverURL:       track.CoverURL,
		Lyrics:         lyrics,
		FallbackErrors: errs,
	}

	e.mu.Lock()
	e.resolveCache[cacheKey] = cachedResolution{
		res:       res,
		expiresAt: time.Now().Add(15 * time.Minute),
	}
	e.mu.Unlock()
	return &res, nil
}

func (e *Engine) fetchBestLyrics(ctx context.Context, track UnifiedTrack) []LyricLine {
	for _, src := range track.Sources {
		if src.Provider == "netease" && src.TrackID != "" {
			if lines := e.fetchNetEaseLyric(ctx, src.TrackID); len(lines) > 0 {
				return lines
			}
		}
	}
	for _, src := range track.Sources {
		if src.Provider == "qq" && src.TrackID != "" {
			if lines := e.fetchQQMusicLyric(ctx, src.TrackID); len(lines) > 0 {
				return lines
			}
		}
	}
	// Fallback: quick NetEase lookup by title+artist to enrich lyrics for Bilibili/Kuwo tracks.
	if track.Title != "" {
		q := strings.TrimSpace(track.Title + " " + strings.Split(track.Artist, "/")[0])
		if list, err := e.searchNetEase(ctx, q, 2); err == nil && len(list) > 0 {
			if lines := e.fetchNetEaseLyric(ctx, strconv.FormatInt(list[0].ID, 10)); len(lines) > 0 {
				return lines
			}
		}
	}
	return nil
}
