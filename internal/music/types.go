package music

// SourceRef identifies a specific upstream provider's copy of a track.
type SourceRef struct {
	Provider   string `json:"provider"`   // netease, qq, kuwo, bilibili, kugou
	ProviderCN string `json:"providerCn"` // 网易云, QQ音乐, 酷我, B站音频, 酷狗
	TrackID    string `json:"trackId"`
	AlbumID    string `json:"albumId,omitempty"`
	BVID       string `json:"bvid,omitempty"`
	CID        int64  `json:"cid,omitempty"`
	Quality    string `json:"quality"`    // FLAC, 320K, 192K, 128K
	RequiresVIP bool  `json:"requiresVip"`
	DurationMs int64  `json:"durationMs"`
}

// UnifiedTrack represents a single deduplicated song aggregated across multiple music platforms.
type UnifiedTrack struct {
	ID          string      `json:"id"`          // stable composite key
	Title       string      `json:"title"`
	Artist      string      `json:"artist"`
	Album       string      `json:"album"`
	CoverURL    string      `json:"coverUrl"`
	DurationMs  int64       `json:"durationMs"`
	BestQuality string      `json:"bestQuality"` // FLAC, 320K, 192K, 128K
	Sources     []SourceRef `json:"sources"`
	Primary     SourceRef   `json:"primary"`
	SourceCount int         `json:"sourceCount"`
	Score       float64     `json:"score"`
}

// LyricLine is a timestamped lyric line with optional translation.
type LyricLine struct {
	TimeMs      int64  `json:"timeMs"`
	Text        string `json:"text"`
	Translation string `json:"translation,omitempty"`
}

// ResolvedStream contains a verified, full-length playable audio URL and metadata.
type ResolvedStream struct {
	TrackID        string            `json:"trackId"`
	StreamURL      string            `json:"streamUrl"`      // upstream URL (proxied via /api/proxy/stream)
	ProxyURL       string            `json:"proxyUrl"`       // same-origin URL for Web Audio API AnalyserNode
	Headers        map[string]string `json:"headers,omitempty"`
	MimeType       string            `json:"mimeType"`
	Quality        string            `json:"quality"`
	ResolvedFrom   string            `json:"resolvedFrom"`   // e.g. "网易云 VIP", "网易云直连", "酷我补源", "B站高码率补源"
	Unblocked      bool              `json:"unblocked"`      // true when automatically rescued from VIP/greyed source
	ContentLength  int64             `json:"contentLength"`
	CoverURL       string            `json:"coverUrl,omitempty"`
	Lyrics         []LyricLine       `json:"lyrics"`
	FallbackErrors []string          `json:"fallbackErrors,omitempty"`
}

// UnifiedPlaylist represents a curated or user-synced playlist across platforms.
type UnifiedPlaylist struct {
	ID          string         `json:"id"`
	Title       string         `json:"title"`
	Subtitle    string         `json:"subtitle"`
	CoverURL    string         `json:"coverUrl"`
	Provider    string         `json:"provider"`
	ProviderCN  string         `json:"providerCn"`
	TrackCount  int            `json:"trackCount"`
	PlayCount   int64          `json:"playCount,omitempty"`
	Tracks      []UnifiedTrack `json:"tracks,omitempty"`
	AccentColor string         `json:"accentColor,omitempty"`
}

// CookieProvider supplies logged-in cookies for music platforms.
type CookieProvider func(platform string) string
