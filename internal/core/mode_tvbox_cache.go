package core

import (
	"encoding/json"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"time"
)

const (
	tvboxDiskHealthFile   = "tvbox_site_health.json"
	tvboxDiskDiscoverFile = "tvbox_discover_snapshot.json"
	tvboxDiskHealthTTL    = 6 * time.Hour
	tvboxDiskDiscoverTTL  = 24 * time.Hour
)

type diskSiteHealth struct {
	Alive     bool  `json:"alive"`
	IsAdult   bool  `json:"isAdult,omitempty"`
	Score     int   `json:"score"`
	LatencyMs int64 `json:"latencyMs"`
}

type diskSiteHealthSnapshot struct {
	CfgKey  string                    `json:"cfgKey"`
	SavedAt time.Time                 `json:"savedAt"`
	Sites   map[string]diskSiteHealth `json:"sites"`
}

type diskDiscoverSnapshot struct {
	SavedAt    time.Time `json:"savedAt"`
	Restricted bool      `json:"restricted"`
	Shelves    []Shelf   `json:"shelves"`
}

func writeJSONAtomic(path string, v any) {
	if path == "" {
		return
	}
	data, err := json.Marshal(v)
	if err != nil {
		return
	}
	_ = os.MkdirAll(filepath.Dir(path), 0o755)
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, data, 0o600); err != nil {
		return
	}
	_ = os.Rename(tmp, path)
}

func (t *tvboxMode) diskHealthPath() string {
	if t.e == nil || t.e.cacheDir == "" {
		return ""
	}
	return filepath.Join(t.e.cacheDir, tvboxDiskHealthFile)
}

func (t *tvboxMode) diskDiscoverPath() string {
	if t.e == nil || t.e.cacheDir == "" {
		return ""
	}
	return filepath.Join(t.e.cacheDir, tvboxDiskDiscoverFile)
}

// loadDiskSiteHealth restores previously benchmarked site reachability and quality
// scores from disk on startup so 冷启动 doesn't have to re-probe every site.
func (t *tvboxMode) loadDiskSiteHealth() {
	p := t.diskHealthPath()
	if p == "" {
		return
	}
	data, err := os.ReadFile(p)
	if err != nil {
		return
	}
	var snap diskSiteHealthSnapshot
	if err := json.Unmarshal(data, &snap); err != nil || len(snap.Sites) == 0 {
		return
	}
	if time.Since(snap.SavedAt) > tvboxDiskDiscoverTTL {
		return
	}
	t.mu.Lock()
	if t.siteHealth == nil {
		t.siteHealth = map[string]tvboxSiteHealth{}
	}
	for k, v := range snap.Sites {
		t.siteHealth[k] = tvboxSiteHealth{
			alive:     v.Alive,
			isAdult:   v.IsAdult,
			score:     v.Score,
			latencyMs: v.LatencyMs,
			at:        snap.SavedAt,
		}
	}
	t.diskHealthCfgKey = snap.CfgKey
	t.diskHealthAt = snap.SavedAt
	t.mu.Unlock()
}

func (t *tvboxMode) saveDiskSiteHealth(cfgKey string) {
	p := t.diskHealthPath()
	if p == "" {
		return
	}
	now := time.Now()
	t.mu.Lock()
	sites := make(map[string]diskSiteHealth, len(t.siteHealth))
	for k, v := range t.siteHealth {
		sites[k] = diskSiteHealth{
			Alive:     v.alive,
			IsAdult:   v.isAdult,
			Score:     v.score,
			LatencyMs: v.latencyMs,
		}
	}
	t.diskHealthCfgKey = cfgKey
	t.diskHealthAt = now
	t.mu.Unlock()
	if len(sites) == 0 {
		return
	}
	writeJSONAtomic(p, diskSiteHealthSnapshot{
		CfgKey:  cfgKey,
		SavedAt: now,
		Sites:   sites,
	})
}

func (t *tvboxMode) hasFreshDiskSiteHealth(cfgKey string) bool {
	t.mu.Lock()
	defer t.mu.Unlock()
	if t.diskHealthCfgKey != cfgKey || time.Since(t.diskHealthAt) > tvboxDiskHealthTTL {
		return false
	}
	alive := 0
	for _, h := range t.siteHealth {
		if h.alive {
			alive++
		}
	}
	return alive >= 2
}

// rewriteCoverURL normalizes a persisted proxy URL (/api/v1/image?url=...) so it
// points to the current core instance's dynamic loopback port and Bearer token.
func (t *tvboxMode) rewriteCoverURL(mode Mode, raw string) string {
	raw = strings.TrimSpace(raw)
	if raw == "" || t.e == nil {
		return raw
	}
	if strings.Contains(raw, "/api/v1/image?") {
		if u, err := url.Parse(raw); err == nil {
			if orig := strings.TrimSpace(u.Query().Get("url")); orig != "" {
				src := mode
				if s := strings.TrimSpace(u.Query().Get("source")); s != "" {
					src = Mode(s)
				}
				return t.e.ImageURL(src, orig)
			}
		}
	}
	return raw
}

func (t *tvboxMode) loadDiskDiscoverSnapshot() ([]Shelf, bool) {
	p := t.diskDiscoverPath()
	if p == "" {
		return nil, false
	}
	data, err := os.ReadFile(p)
	if err != nil {
		return nil, false
	}
	var snap diskDiscoverSnapshot
	if err := json.Unmarshal(data, &snap); err != nil || len(snap.Shelves) == 0 {
		return nil, false
	}
	if time.Since(snap.SavedAt) > tvboxDiskDiscoverTTL {
		return nil, false
	}
	if snap.Restricted != t.contentRestricted() {
		return nil, false
	}
	for i := range snap.Shelves {
		for j := range snap.Shelves[i].Items {
			c := &snap.Shelves[i].Items[j]
			c.Cover = t.rewriteCoverURL(c.Source, c.Cover)
		}
	}
	return snap.Shelves, true
}

func (t *tvboxMode) saveDiskDiscoverSnapshot(shelves []Shelf) {
	p := t.diskDiscoverPath()
	if p == "" || len(shelves) == 0 {
		return
	}
	filtered := make([]Shelf, 0, len(shelves))
	for _, sh := range shelves {
		if sh.ID == "history" || len(sh.Items) == 0 {
			continue
		}
		filtered = append(filtered, sh)
	}
	if len(filtered) == 0 {
		return
	}
	writeJSONAtomic(p, diskDiscoverSnapshot{
		SavedAt:    time.Now(),
		Restricted: t.contentRestricted(),
		Shelves:    filtered,
	})
}

func (t *tvboxMode) clearDiskDiscoverSnapshot() {
	if p := t.diskDiscoverPath(); p != "" {
		_ = os.Remove(p)
	}
}
