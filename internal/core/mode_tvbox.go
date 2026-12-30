package core

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"net/url"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"douyin/internal/hub"
	"douyin/internal/tvbox"
)

// MyTV (影视): the desktop's pure-Go TVBox client and store behind the
// core's API. Its data lives where the desktop keeps it (profileDir/tvbox),
// so what a paired desktop exports reads as the desktop wrote it.

func init() { constructors[ModeTVBox] = newTVBoxMode }

const (
	tvboxRequestTimeout = 20 * time.Second
	tvboxSpiderTimeout  = 45 * time.Second // a T3 engine may wait on a netdisk login
	tvboxConfigTimeout  = 30 * time.Second
	tvboxSearchTimeout  = 15 * time.Second
	tvboxSearchSites    = 24
	tvboxCacheTTL       = 15 * time.Minute
	tvboxDetailCache    = 32

	// Card ids are the desktop hub's siteKey::vodID. A site key with one of
	// these prefixes is not a site: a netdisk library (the desktop's own
	// prefix), a live channel, or a title to find by searching the sites.
	tvboxRemotePrefix = "remote:"
	tvboxLivePrefix   = "live:"
	tvboxSearchPrefix = "search:"

	tvboxNeedCompanion = "该片源需要电脑端伴侣的安卓源引擎：在电脑上打开 MyDouyin 的客厅伴侣服务并与电视配对后再试"
)

type tvboxMode struct {
	base
	e     *env
	svc   *tvbox.Client
	store *tvbox.Store
	dir   string
	// noEngineDir never holds the engine's jar: the client looks for a local
	// Java engine there and finds none, so T3 sites run only on an external
	// engine (a paired desktop's), never on the TV.
	noEngineDir string

	// discover is one page of a 发现 shelf (Douban, or TMDB with a key).
	discover func(ctx context.Context, catID string, page int, tmdbKey string) ([]tvbox.DiscoverItem, bool, error)

	cfgMu sync.Mutex // one config load at a time

	mu       sync.Mutex
	cfg      *tvbox.LoadedConfig
	cfgKey   string // subscription URL and depot cfg was loaded for
	homes    map[string]tvboxHome
	details  map[string]tvboxDetail
	liveData map[string]tvboxLiveData
	disc     map[string]tvboxDisc
	sessions map[string]tvboxSession // by play session id, for Report
	lives    []tvboxLive             // live playlists added on the TV

	siteHealth           map[string]tvboxSiteHealth // per-site reachability + quality score
	probedCfgKey         string                     // cfgKey whose background site probe already ran
	diskHealthCfgKey     string
	diskHealthAt         time.Time
	bgDiscoverRefreshing bool
}

type tvboxSiteHealth struct {
	alive     bool
	isAdult   bool
	score     int
	latencyMs int64
	at        time.Time
}

type tvboxHome struct {
	res *tvbox.HomeResult
	at  time.Time
}

type tvboxDetail struct {
	d  *tvbox.VodDetail
	at time.Time
}

type tvboxDisc struct {
	items []tvbox.DiscoverItem
	more  bool
	at    time.Time
}

// tvboxSession is what a progress report of a play session leaves out.
type tvboxSession struct {
	siteName, flag, epName, title, cover string
}

func newTVBoxMode(e *env) (adapter, error) {
	dir := filepath.Join(e.profileDir, "tvbox")
	svc := tvbox.New(tvbox.Config{ProfileDir: dir, ProxyURL: strings.TrimSpace(e.settings.Get().ProxyURL)})
	t := &tvboxMode{
		e:           e,
		svc:         svc,
		store:       tvbox.NewStore(dir),
		dir:         dir,
		noEngineDir: filepath.Join(e.cacheDir, "tvbox-no-local-engine"),
		discover:    svc.Discover,
		homes:       map[string]tvboxHome{},
		details:     map[string]tvboxDetail{},
		liveData:    map[string]tvboxLiveData{},
		disc:        map[string]tvboxDisc{},
		sessions:    map[string]tvboxSession{},
		lives:       readTVBoxLives(filepath.Join(dir, tvboxLivesFile)),
		siteHealth:  map[string]tvboxSiteHealth{},
	}
	svc.ConfigureCompanion(t.noEngineDir, "", t.store.LoadState().CompanionURL)
	t.loadDiskSiteHealth()
	return t, nil
}

func (t *tvboxMode) Info(context.Context) ModeInfo { return ModeInfo{Ready: true} }

func (t *tvboxMode) SetProxy(raw string) error { return t.svc.SetProxy(strings.TrimSpace(raw)) }

// Trim drops every cache; the next call fetches again.
func (t *tvboxMode) Trim() {
	t.mu.Lock()
	t.cfg, t.cfgKey = nil, ""
	t.homes = map[string]tvboxHome{}
	t.details = map[string]tvboxDetail{}
	t.liveData = map[string]tvboxLiveData{}
	t.disc = map[string]tvboxDisc{}
	t.siteHealth = map[string]tvboxSiteHealth{}
	t.probedCfgKey = ""
	t.mu.Unlock()
}

func (t *tvboxMode) Close() {
	_ = t.store.Flush()
	_ = t.svc.Close()
}

// --- config and sites ---

func errTVBoxNoSource() *Error {
	return &Error{Status: http.StatusConflict, Code: "need_source", Message: "还没有添加片源：先在「片源」里添加一个 TVBox 订阅", Action: ActionNone}
}

func activeSubscription(st tvbox.State) (tvbox.Subscription, bool) {
	for _, s := range st.Subscriptions {
		if s.ID == st.ActiveSubID {
			return s, true
		}
	}
	if len(st.Subscriptions) > 0 {
		return st.Subscriptions[0], true
	}
	return tvbox.Subscription{}, false
}

// config is the active subscription's config, loaded once per subscription
// and depot; nil with no subscription.
func (t *tvboxMode) config(ctx context.Context) (*tvbox.LoadedConfig, error) {
	st := t.store.LoadState()
	sub, ok := activeSubscription(st)
	if !ok {
		return nil, nil
	}
	key := sub.URL + "\x00" + st.ActiveDepotURL
	if tvbox.IsBuiltinAllSourcesURL(sub.URL) {
		var b strings.Builder
		b.WriteString(sub.URL)
		for _, s := range st.Subscriptions {
			b.WriteByte('\x00')
			b.WriteString(s.URL)
		}
		key = b.String()
	}
	if cfg := t.cachedConfig(key); cfg != nil {
		return cfg, nil
	}
	t.cfgMu.Lock()
	defer t.cfgMu.Unlock()
	if cfg := t.cachedConfig(key); cfg != nil {
		return cfg, nil
	}
	ctx, cancel := context.WithTimeout(ctx, tvboxConfigTimeout)
	defer cancel()
	var (
		cfg *tvbox.LoadedConfig
		err error
	)
	if tvbox.IsBuiltinAllSourcesURL(sub.URL) {
		cfg = t.loadAllSourcesConfig(ctx, st)
	} else {
		cfg, err = t.svc.LoadConfig(ctx, sub.URL, st.ActiveDepotURL)
	}
	if err == nil && cfg == nil {
		err = tvbox.ErrEmptySubscription
	}
	if err != nil {
		return nil, tvboxErr(fmt.Errorf("订阅「%s」载入失败：%w", sub.Name, err))
	}
	if cfg.ActiveDepot != "" && cfg.ActiveDepot != st.ActiveDepotURL && !tvbox.IsBuiltinAllSourcesURL(sub.URL) {
		st.ActiveDepotURL = cfg.ActiveDepot
		_ = t.store.SaveState(st)
		key = sub.URL + "\x00" + cfg.ActiveDepot
	}
	t.setConfig(key, cfg)
	return cfg, nil
}

// loadAllSourcesConfig aggregates the built-in CineFlow source pack, compiled
// community sources, live-fetched community sources/lives, and every other
// configured subscription concurrently, matching the desktop's 全源聚合.
func (t *tvboxMode) loadAllSourcesConfig(ctx context.Context, st tvbox.State) *tvbox.LoadedConfig {
	var urls []string
	seen := map[string]bool{strings.ToLower(tvbox.BuiltinCineFlowURL): true}
	addURL := func(raw string) {
		u := strings.TrimSpace(raw)
		low := strings.ToLower(u)
		if u == "" || tvbox.IsBuiltinAllSourcesURL(u) || seen[low] {
			return
		}
		seen[low] = true
		urls = append(urls, u)
	}
	for _, s := range st.Subscriptions {
		addURL(s.URL)
	}
	for _, u := range tvbox.EmbeddedCommunitySourceURLs() {
		addURL(u)
	}

	communityLives := tvbox.EmbeddedCommunityLiveSources()
	commCtx, commCancel := context.WithTimeout(ctx, 1800*time.Millisecond)
	if m, err := tvbox.FetchCommunityManifest(commCtx); err == nil {
		for _, item := range m.Sources {
			addURL(item.URL)
		}
		for _, lv := range m.Lives {
			name := strings.TrimSpace(lv.Name)
			if name == "" {
				name = "社区直播源"
			}
			communityLives = append(communityLives, tvbox.LiveSource{Name: name, URL: lv.URL})
		}
	}
	commCancel()

	loaded := make([]*tvbox.LoadedConfig, len(urls)+2)
	loaded[0] = tvbox.BuiltinCineFlowConfig()
	if len(communityLives) > 0 {
		loaded[1] = &tvbox.LoadedConfig{Lives: communityLives}
	}
	if len(urls) > 0 {
		lctx, cancel := context.WithTimeout(ctx, 3200*time.Millisecond)
		defer cancel()
		var wg sync.WaitGroup
		for i, u := range urls {
			wg.Add(1)
			go func(idx int, subURL string) {
				defer wg.Done()
				if c, err := t.svc.LoadConfig(lctx, subURL, ""); err == nil && c != nil {
					loaded[idx+2] = c
				}
			}(i, u)
		}
		wg.Wait()
	}
	return tvbox.MergeConfigs(loaded)
}

func (t *tvboxMode) cachedConfig(key string) *tvbox.LoadedConfig {
	t.mu.Lock()
	defer t.mu.Unlock()
	if t.cfgKey == key {
		return t.cfg
	}
	return nil
}

func (t *tvboxMode) setConfig(key string, cfg *tvbox.LoadedConfig) {
	t.mu.Lock()
	t.cfg, t.cfgKey = cfg, key
	t.homes = map[string]tvboxHome{}
	t.details = map[string]tvboxDetail{}
	t.liveData = map[string]tvboxLiveData{}
	if t.diskHealthCfgKey != key {
		t.siteHealth = map[string]tvboxSiteHealth{}
		t.probedCfgKey = ""
	}
	t.mu.Unlock()
	t.startSiteProbe(key, cfg)
}

// startSiteProbe benchmarks every visible site in cfg concurrently in the background,
// warming t.homes while recording reachability, latency, item richness, and cover quality.
// Failed/empty sites are automatically hidden from 片库/搜索 and high-quality sites float to the top.
func (t *tvboxMode) startSiteProbe(cfgKey string, cfg *tvbox.LoadedConfig) {
	if cfg == nil || len(cfg.Sites) == 0 {
		return
	}
	if t.hasFreshDiskSiteHealth(cfgKey) {
		return
	}
	t.mu.Lock()
	if t.probedCfgKey == cfgKey {
		t.mu.Unlock()
		return
	}
	t.probedCfgKey = cfgKey
	t.mu.Unlock()

	go func() {
		// Give initial Discover feed & first-row posters full bandwidth before background site probing.
		time.Sleep(3500 * time.Millisecond)
		t.runSiteProbeSync(context.Background(), cfgKey, cfg)
	}()
}

func (t *tvboxMode) runSiteProbeSync(ctx context.Context, cfgKey string, cfg *tvbox.LoadedConfig) {
	if cfg == nil || len(cfg.Sites) == 0 {
		return
	}
	sites := tvboxSites(cfg)
	if t.contentRestricted() {
		sites = tvbox.FilterAdultSites(sites)
	}
	sem := make(chan struct{}, 6)
	var wg sync.WaitGroup
	for _, s := range sites {
		if s.Hide != 0 || s.Type == tvbox.SiteSpider {
			continue
		}
		wg.Add(1)
		go func(site tvbox.Site) {
			defer wg.Done()
			select {
			case sem <- struct{}{}:
			case <-ctx.Done():
				return
			}
			defer func() { <-sem }()
			pctx, cancel := context.WithTimeout(ctx, 4500*time.Millisecond)
			t0 := time.Now()
			res, err := t.home(pctx, site)
			elapsed := time.Since(t0).Milliseconds()
			cancel()
			t.recordSiteHealth(site.Key, res, err, elapsed)
		}(s)
	}
	wg.Wait()
	if ctx.Err() == nil {
		t.saveDiskSiteHealth(cfgKey)
	}
}

func (t *tvboxMode) recordSiteHealth(siteKey string, res *tvbox.HomeResult, err error, latencyMs int64) {
	h := tvboxSiteHealth{at: time.Now(), latencyMs: latencyMs}
	if err == nil && res != nil && (len(res.Items) > 0 || len(res.Categories) > 0) {
		h.alive = true
		h.isAdult = tvbox.IsAdultHomeResult(res)
		speedPts := 45 - int(latencyMs/100)
		if speedPts < 5 {
			speedPts = 5
		}
		richPts := min(len(res.Items), 20) + min(len(res.Categories), 10)
		coverPts := 0
		if len(res.Items) > 0 {
			withCover := 0
			for _, it := range res.Items {
				if strings.TrimSpace(it.CoverURL) != "" {
					withCover++
				}
			}
			coverPts = (25 * withCover) / len(res.Items)
		} else {
			coverPts = 10
		}
		h.score = speedPts + richPts + coverPts
	}
	t.mu.Lock()
	if t.siteHealth == nil {
		t.siteHealth = map[string]tvboxSiteHealth{}
	}
	t.siteHealth[siteKey] = h
	t.mu.Unlock()
}

// tvboxSites are cfg's sites the client can query; type-3 ones are there
// only while an external engine is set.
func tvboxSites(cfg *tvbox.LoadedConfig) []tvbox.Site {
	if cfg == nil {
		return nil
	}
	out := make([]tvbox.Site, 0, len(cfg.Sites))
	for _, s := range cfg.Sites {
		if (s.Type.Supported() || s.Type == tvbox.SiteSpider) && s.API != "" {
			out = append(out, s)
		}
	}
	return out
}

func (t *tvboxMode) contentRestricted() bool {
	if t.e == nil || t.e.settings == nil {
		return true
	}
	return t.e.settings.Get().ContentRestrict
}

// sites returns cfg's usable sites, filtering adult/pornographic sites when
// ContentRestrict is enabled, hiding confirmed unreachable sites, and ranking
// high-quality fast sites first.
func (t *tvboxMode) sites(cfg *tvbox.LoadedConfig) []tvbox.Site {
	sites := tvboxSites(cfg)
	if t.contentRestricted() {
		sites = tvbox.FilterAdultSites(sites)
	}
	if len(sites) <= 1 {
		return sites
	}
	t.mu.Lock()
	health := make(map[string]tvboxSiteHealth, len(t.siteHealth))
	for k, v := range t.siteHealth {
		health[k] = v
	}
	t.mu.Unlock()
	if len(health) == 0 {
		return sites
	}
	// Filter out sites confirmed unreachable, and (when ContentRestrict is ON)
	// sites whose fetched HomeResult was dynamically detected as adult/pornographic.
	restricted := t.contentRestricted()
	filtered := make([]tvbox.Site, 0, len(sites))
	for _, s := range sites {
		if h, ok := health[s.Key]; ok {
			if !h.alive {
				continue
			}
			if restricted && h.isAdult {
				continue
			}
		}
		filtered = append(filtered, s)
	}
	if len(filtered) == 0 {
		filtered = sites
	}
	// Stable-sort healthy sites by composite quality+speed score descending;
	// unprobed sites stay in their original relative order after high-score probed sites.
	sort.SliceStable(filtered, func(i, j int) bool {
		hi, oki := health[filtered[i].Key]
		hj, okj := health[filtered[j].Key]
		if oki && okj {
			if hi.score != hj.score {
				return hi.score > hj.score
			}
			return hi.latencyMs < hj.latencyMs
		}
		if oki && hi.alive {
			return true
		}
		if okj && hj.alive {
			return false
		}
		return false
	})
	return filtered
}

// activeSite is the site 片库 shows: the one chosen last, else the first
// visible one.
func (t *tvboxMode) activeSite(cfg *tvbox.LoadedConfig) (tvbox.Site, bool) {
	sites := t.sites(cfg)
	key := t.store.LoadState().ActiveSiteKey
	for _, s := range sites {
		if s.Key == key {
			return s, true
		}
	}
	for _, s := range sites {
		if s.Hide == 0 {
			return s, true
		}
	}
	if len(sites) > 0 {
		return sites[0], true
	}
	return tvbox.Site{}, false
}

// site is the active subscription's site key. A key it lacks while the
// config skipped type-3 sites is most likely one of them.
func (t *tvboxMode) site(ctx context.Context, key string) (tvbox.Site, error) {
	cfg, err := t.config(ctx)
	if err != nil {
		return tvbox.Site{}, err
	}
	if cfg == nil {
		return tvbox.Site{}, errTVBoxNoSource()
	}
	for _, s := range t.sites(cfg) {
		if s.Key == key {
			return s, nil
		}
	}
	if cfg.Diag.SkippedType3 > 0 {
		return tvbox.Site{}, ErrNeedCompanion(tvboxNeedCompanion)
	}
	return tvbox.Site{}, errNotFound("当前订阅中没有站点「" + key + "」")
}

// searchSites are the searchable sites, the active one first.
func (t *tvboxMode) searchSites(cfg *tvbox.LoadedConfig) []tvbox.Site {
	var out []tvbox.Site
	active, ok := t.activeSite(cfg)
	if ok && active.CanSearch() {
		out = append(out, active)
	}
	for _, s := range t.sites(cfg) {
		if len(out) >= tvboxSearchSites {
			break
		}
		if s.CanSearch() && (!ok || s.Key != active.Key) {
			out = append(out, s)
		}
	}
	return out
}

func (t *tvboxMode) home(ctx context.Context, site tvbox.Site) (*tvbox.HomeResult, error) {
	t.mu.Lock()
	h, ok := t.homes[site.Key]
	t.mu.Unlock()
	if ok && time.Since(h.at) < tvboxCacheTTL {
		return h.res, nil
	}
	ctx, cancel := context.WithTimeout(ctx, siteTimeout(site))
	defer cancel()
	t0 := time.Now()
	res, err := t.svc.Home(ctx, site)
	elapsed := time.Since(t0).Milliseconds()
	if err != nil {
		if ctx.Err() == nil || errors.Is(err, context.DeadlineExceeded) {
			t.recordSiteHealth(site.Key, nil, err, elapsed)
		}
		return nil, t.siteErr(site, err)
	}
	if res == nil {
		res = &tvbox.HomeResult{}
	}
	t.recordSiteHealth(site.Key, res, nil, elapsed)
	t.mu.Lock()
	t.homes[site.Key] = tvboxHome{res: res, at: time.Now()}
	t.mu.Unlock()
	return res, nil
}

func siteTimeout(site tvbox.Site) time.Duration {
	if site.Type == tvbox.SiteSpider {
		return tvboxSpiderTimeout
	}
	return tvboxRequestTimeout
}

// --- errors ---

// siteErr is err from site: a type-3 site whose engine does not answer asks
// for the companion.
func (t *tvboxMode) siteErr(site tvbox.Site, err error) error {
	var e *Error
	if errors.As(err, &e) {
		return err
	}
	if site.Type == tvbox.SiteSpider && (errors.Is(err, tvbox.ErrUnsupportedType3) || !t.svc.CompanionStatus().Running) {
		return ErrNeedCompanion(tvboxNeedCompanion)
	}
	return tvboxErr(err)
}

// tvboxErr is the client's known errors in the TV's words.
func tvboxErr(err error) error {
	switch {
	case errors.Is(err, context.DeadlineExceeded), errors.Is(err, context.Canceled):
		return err
	case errors.Is(err, tvbox.ErrUnsupportedType3):
		return ErrNeedCompanion(tvboxNeedCompanion)
	case errors.Is(err, tvbox.ErrNeedInteraction):
		return &Error{Status: http.StatusBadGateway, Code: "upstream", Action: ActionRetry,
			Message: "片源要先扫码登录网盘或完成网页验证，这台设备上暂时做不了：请在电脑端 MyDouyin 打开 MyTV，二维码会在电脑上弹出，扫码授权后回来重试"}
	case errors.Is(err, tvbox.ErrNeedWebSniff):
		return ErrUnsupported("这条线路要网页嗅探才能播放，电视端暂不支持，请换一条线路")
	case errors.Is(err, tvbox.ErrNoPlayableURL):
		return &Error{Status: http.StatusBadGateway, Code: "upstream", Message: "片源没有给出可播放的地址，换一条线路试试", Action: ActionRetry}
	case errors.Is(err, tvbox.ErrRemoteAuth):
		return &Error{Status: http.StatusBadGateway, Code: "upstream", Message: "网盘拒绝了账号、密码或令牌", Action: ActionNone}
	case errors.Is(err, tvbox.ErrNotSubscription):
		return errBadRequest("这不是 TVBox 订阅：需要 TVBox JSON、站点数组、M3U/TXT 直播列表或「名称|接口地址」")
	case errors.Is(err, tvbox.ErrEmptySubscription):
		return errBadRequest("订阅里没有片源")
	}
	return ErrUpstream(err)
}

// --- ids and cards ---

func tvboxID(siteKey, vodID string) string { return siteKey + "::" + vodID }

func splitTVBoxID(id, siteKey string) (string, string, error) {
	if k, v, ok := strings.Cut(id, "::"); ok && k != "" && v != "" {
		return k, v, nil
	}
	if siteKey != "" && id != "" {
		return siteKey, id, nil
	}
	return "", "", errBadRequest("MyTV 的 id 应为「站点::影片」")
}

func tvFirst(vals ...string) string {
	for _, v := range vals {
		if s := strings.TrimSpace(v); s != "" {
			return s
		}
	}
	return ""
}

func tvJoin(vals ...string) string {
	var parts []string
	for _, v := range vals {
		if s := strings.TrimSpace(v); s != "" {
			parts = append(parts, s)
		}
	}
	return strings.Join(parts, " · ")
}

// resolveSiteCoverURL normalizes relative, protocol-relative, and mac:// poster URLs
// returned by third-party TVBox CMS APIs against the originating site's API URL.
func resolveSiteCoverURL(siteAPI, raw string) string {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return ""
	}
	if strings.HasPrefix(raw, "mac://") {
		raw = "https://" + strings.TrimPrefix(raw, "mac://")
	} else if strings.HasPrefix(raw, "//") {
		raw = "https:" + raw
	} else if !strings.Contains(raw, "://") && !strings.HasPrefix(raw, "data:") {
		if base, err := url.Parse(strings.TrimSpace(siteAPI)); err == nil && (base.Scheme == "http" || base.Scheme == "https") && base.Host != "" {
			if ref, err := url.Parse(strings.ReplaceAll(raw, " ", "%20")); err == nil {
				raw = base.ResolveReference(ref).String()
			}
		}
	}
	return strings.ReplaceAll(raw, " ", "%20")
}

// vodCard is a site's item as a poster. An item without an id (a
// recommendation wall's) opens by searching its title.
func (t *tvboxMode) vodCard(v tvbox.Vod) MediaCard {
	id := tvboxID(v.SiteKey, v.ID)
	if v.ID == "" || v.ID == "msearchdetail" || v.ID == "no_data" {
		id = tvboxID(tvboxSearchPrefix+"site", v.Title)
	}
	cover := strings.ReplaceAll(strings.TrimSpace(v.CoverURL), " ", "%20")
	if strings.HasPrefix(cover, "mac://") {
		cover = "https://" + strings.TrimPrefix(cover, "mac://")
	}
	c := MediaCard{
		Source: ModeTVBox, ID: id, Title: v.Title, Subtitle: tvJoin(v.Year, v.Area, v.TypeName),
		Author: v.SiteName, AuthorID: v.SiteKey, Cover: t.e.ImageURL(ModeTVBox, cover), CoverFormat: "auto",
		Aspect: Aspect2x3, Badge: v.Remarks, Score: v.Score,
		Extra: map[string]any{"siteKey": v.SiteKey, "vodId": v.ID},
	}
	if v.Folder {
		c.Extra["folder"] = true
	}
	return c
}

// vodCards are the items a TV can open: not a spider's login or config
// action, which runs only on the desktop. When adultTypeIDs is provided and
// ContentRestrict is enabled, items whose TypeID belongs to an adult category
// are also filtered out even if the upstream omitted TypeName.
func (t *tvboxMode) vodCards(items []tvbox.Vod, site tvbox.Site) []MediaCard {
	return t.vodCardsFiltered(items, site, nil)
}

func (t *tvboxMode) vodCardsFiltered(items []tvbox.Vod, site tvbox.Site, homeCats []tvbox.Category) []MediaCard {
	restricted := t.contentRestricted()
	var adultCatNames map[string]bool
	if restricted && len(homeCats) > 0 {
		for _, c := range homeCats {
			if name := strings.TrimSpace(c.Name); name != "" && tvbox.IsAdultCategory(c) {
				if adultCatNames == nil {
					adultCatNames = map[string]bool{}
				}
				adultCatNames[strings.ToLower(name)] = true
			}
		}
	}
	out := make([]MediaCard, 0, len(items))
	for _, v := range items {
		if v.Action != "" {
			continue
		}
		if v.SiteKey == "" {
			v.SiteKey = site.Key
		}
		if v.SiteName == "" {
			v.SiteName = site.Name
		}
		if restricted && (tvbox.IsAdultVod(v) || (adultCatNames != nil && adultCatNames[strings.ToLower(strings.TrimSpace(v.TypeName))])) {
			continue
		}
		if v.CoverURL != "" && site.API != "" {
			v.CoverURL = resolveSiteCoverURL(site.API, v.CoverURL)
		}
		out = append(out, t.vodCard(v))
	}
	return out
}

func (t *tvboxMode) discoverCard(it tvbox.DiscoverItem) MediaCard {
	return MediaCard{
		Source: ModeTVBox, ID: tvboxID(tvboxSearchPrefix+it.Source, it.Title), Title: it.Title,
		Subtitle: tvJoin(it.Year, it.Area, strings.Join(it.Genres, "/")), Cover: t.e.ImageURL(ModeTVBox, it.CoverURL),
		CoverFormat: "auto", Aspect: Aspect2x3, Score: it.Score,
		Extra: map[string]any{"query": it.Title, "overview": it.Overview},
	}
}

func historyCard(t *tvboxMode, h tvbox.HistoryEntry) MediaCard {
	at := h.UpdatedAt.UTC()
	return MediaCard{
		Source: ModeTVBox, ID: tvboxID(h.SiteKey, h.VodID), Title: h.Title, Subtitle: h.EpisodeName,
		Author: h.SiteName, AuthorID: h.SiteKey, Cover: t.e.ImageURL(ModeTVBox, h.CoverURL), CoverFormat: "auto",
		Aspect: Aspect2x3, DurationSec: int(h.Duration.Seconds()), ProgressSec: int(h.Position.Seconds()),
		Episode: h.EpisodeIdx + 1, WatchedAt: &at, Extra: map[string]any{"siteKey": h.SiteKey, "vodId": h.VodID},
	}
}

// --- channels and feeds ---

func (t *tvboxMode) Channels(context.Context) ([]ChannelTab, error) {
	return []ChannelTab{
		{ID: "discover", Title: "发现", Kind: "shelves"},
		{ID: "library", Title: "片库", Kind: "grid"},
		{ID: "disk", Title: "网盘", Kind: "disk"},
		{ID: "live", Title: "直播", Kind: "live"},
		{ID: "sources", Title: "片源", Kind: "sources"},
	}, nil
}

func (t *tvboxMode) Feed(ctx context.Context, q FeedQuery) (FeedPage, error) {
	var p FeedPage
	var err error
	switch q.Channel {
	case "", "discover":
		if q.Filter.Get("refresh") == "1" {
			t.clearDiscoverCache()
			t.clearDiskDiscoverSnapshot()
		}
		if q.Filter.Get("prewarm") == "1" {
			p, err = t.prewarmDiscover(ctx)
		} else if q.Cursor != "" {
			p, err = t.discoverPage(ctx, q.Cursor)
		} else {
			p, err = t.discoverFeed(ctx, q.Filter.Get("refresh") == "1")
		}
	case "library":
		p, err = t.libraryFeed(ctx, q)
	case "disk":
		p = t.diskFeed()
	case "live":
		p, err = t.liveFeed(ctx, q.Filter.Get("group"))
	case "sources":
	default:
		return FeedPage{}, errNotFound("MyTV 没有频道「" + q.Channel + "」")
	}
	if err != nil {
		return FeedPage{}, err
	}
	return filledPage(p), nil
}

// filledPage gives the TV lists where Go has nil.
func filledPage(p FeedPage) FeedPage {
	if p.Shelves == nil {
		p.Shelves = []Shelf{}
	}
	if p.Items == nil {
		p.Items = []MediaCard{}
	}
	if p.Filters == nil {
		p.Filters = []FilterGroup{}
	}
	for i := range p.Shelves {
		if p.Shelves[i].Items == nil {
			p.Shelves[i].Items = []MediaCard{}
		}
	}
	return p
}

// prewarmDiscover is invoked by TV boot-time background prewarming:
// it loads the subscription config, synchronously benchmarks sites and persists
// site health scores, then builds and persists a fresh Discover homepage snapshot.
func (t *tvboxMode) prewarmDiscover(ctx context.Context) (FeedPage, error) {
	if cfg, err := t.config(ctx); err == nil && cfg != nil {
		t.mu.Lock()
		key := t.cfgKey
		t.probedCfgKey = key
		t.mu.Unlock()
		pctx, cancel := context.WithTimeout(ctx, 18*time.Second)
		t.runSiteProbeSync(pctx, key, cfg)
		cancel()
	}
	t.clearDiscoverCache()
	return t.discoverFeed(ctx, true)
}

func (t *tvboxMode) refreshDiscoverInBackground() {
	t.mu.Lock()
	if t.bgDiscoverRefreshing {
		t.mu.Unlock()
		return
	}
	t.bgDiscoverRefreshing = true
	t.mu.Unlock()
	go func() {
		defer func() {
			t.mu.Lock()
			t.bgDiscoverRefreshing = false
			t.mu.Unlock()
		}()
		time.Sleep(1200 * time.Millisecond)
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		defer cancel()
		_, _ = t.discoverFeedLive(ctx)
	}()
}

// discoverFeed is 发现: returns an instant disk-cached SWR snapshot when available
// (warmed at TV boot or previous launch) while silently refreshing in the background.
func (t *tvboxMode) discoverFeed(ctx context.Context, forceRefresh bool) (FeedPage, error) {
	if !forceRefresh {
		if cachedShelves, ok := t.loadDiskDiscoverSnapshot(); ok {
			var page FeedPage
			if hist := t.store.History(); len(hist) > 0 {
				sh := Shelf{ID: "history", Title: "继续观看", Aspect: Aspect2x3}
				for _, h := range hist[:min(len(hist), 20)] {
					sh.Items = append(sh.Items, historyCard(t, h))
				}
				page.Shelves = append(page.Shelves, sh)
			}
			page.Shelves = append(page.Shelves, cachedShelves...)
			t.refreshDiscoverInBackground()
			return page, nil
		}
	}
	return t.discoverFeedLive(ctx)
}

func (t *tvboxMode) discoverFeedLive(ctx context.Context) (FeedPage, error) {
	var page FeedPage
	if hist := t.store.History(); len(hist) > 0 {
		sh := Shelf{ID: "history", Title: "继续观看", Aspect: Aspect2x3}
		for _, h := range hist[:min(len(hist), 20)] {
			sh.Items = append(sh.Items, historyCard(t, h))
		}
		page.Shelves = append(page.Shelves, sh)
	}
	cats := tvbox.DiscoverCategories()
	shelves := make([]Shelf, len(cats)+1)
	ctx, cancel := context.WithTimeout(ctx, 4500*time.Millisecond)
	defer cancel()
	var wg sync.WaitGroup
	wg.Add(1)
	go func() {
		defer wg.Done()
		cfg, err := t.config(ctx)
		if err != nil || cfg == nil {
			return
		}
		// Aggregate real-time hot recommendations across up to 4 healthy sites
		// instead of being locked to a single TVBox source.
		sites := t.sites(cfg)
		var pickSites []tvbox.Site
		for _, s := range sites {
			if s.Hide != 0 || s.Type == tvbox.SiteSpider {
				continue
			}
			pickSites = append(pickSites, s)
			if len(pickSites) >= 4 {
				break
			}
		}
		if len(pickSites) == 0 {
			if s, ok := t.activeSite(cfg); ok {
				pickSites = []tvbox.Site{s}
			}
		}
		if len(pickSites) == 0 {
			return
		}
		buckets := make([][]MediaCard, len(pickSites))
		hctx, hcancel := context.WithTimeout(ctx, 3200*time.Millisecond)
		defer hcancel()
		var hwg sync.WaitGroup
		for i, s := range pickSites {
			hwg.Add(1)
			go func(idx int, site tvbox.Site) {
				defer hwg.Done()
				if h, err := t.home(hctx, site); err == nil && h != nil && len(h.Items) > 0 {
					if t.contentRestricted() && tvbox.IsAdultHomeResult(h) {
						return
					}
					cards := t.vodCardsFiltered(h.Items, site, h.Categories)
					// Prefer cards with valid covers and higher ratings first within each bucket.
					sort.SliceStable(cards, func(a, b int) bool {
						ca := cards[a].Cover != ""
						cb := cards[b].Cover != ""
						if ca != cb {
							return ca
						}
						sa, _ := strconv.ParseFloat(cards[a].Score, 64)
						sb, _ := strconv.ParseFloat(cards[b].Score, 64)
						return sa > sb
					})
					buckets[idx] = cards
				}
			}(i, s)
		}
		hwg.Wait()
		// Round-robin interleave across sites with title deduplication.
		seen := map[string]bool{}
		cursors := make([]int, len(buckets))
		var blended []MediaCard
		for len(blended) < 28 {
			progressed := false
			for i := range buckets {
				for cursors[i] < len(buckets[i]) {
					c := buckets[i][cursors[i]]
					cursors[i]++
					norm := tvbox.NormalizeTitle(c.Title)
					if norm == "" || seen[norm] {
						continue
					}
					seen[norm] = true
					blended = append(blended, c)
					progressed = true
					break
				}
				if len(blended) >= 28 {
					break
				}
			}
			if !progressed {
				break
			}
		}
		if len(blended) > 0 {
			shelves[0] = Shelf{ID: "home", Title: "全网热播", Aspect: Aspect2x3, Items: blended}
		}
	}()
	for i, cat := range cats {
		wg.Add(1)
		go func() {
			defer wg.Done()
			items, more, err := t.discoverItems(ctx, cat.ID, 1)
			if err != nil {
				return
			}
			sh := Shelf{ID: "disc-" + cat.ID, Title: cat.Name, Aspect: Aspect2x3, HasMore: more}
			if more {
				sh.Cursor = "disc:" + cat.ID + ":2"
			}
			for _, it := range items {
				if t.contentRestricted() && tvbox.IsAdultVod(tvbox.Vod{Title: it.Title, TypeName: strings.Join(it.Genres, " ")}) {
					continue
				}
				sh.Items = append(sh.Items, t.discoverCard(it))
			}
			shelves[i+1] = sh
		}()
	}
	wg.Wait()
	for _, sh := range shelves {
		if len(sh.Items) > 0 {
			page.Shelves = append(page.Shelves, sh)
		}
	}
	t.saveDiskDiscoverSnapshot(page.Shelves)
	return page, nil
}

// discoverPage is the next page of one 发现 shelf, by its cursor
// disc:<category>:<page>.
func (t *tvboxMode) discoverPage(ctx context.Context, cursor string) (FeedPage, error) {
	parts := strings.Split(cursor, ":")
	n, err := strconv.Atoi(parts[len(parts)-1])
	if len(parts) != 3 || parts[0] != "disc" || err != nil || n < 1 {
		return FeedPage{}, errBadRequest("cursor 无效")
	}
	items, more, err := t.discoverItems(ctx, parts[1], n)
	if err != nil {
		return FeedPage{}, tvboxErr(err)
	}
	var p FeedPage
	for _, it := range items {
		p.Items = append(p.Items, t.discoverCard(it))
	}
	if more {
		p.HasMore, p.NextCursor = true, fmt.Sprintf("disc:%s:%d", parts[1], n+1)
	}
	return p, nil
}

func (t *tvboxMode) discoverItems(ctx context.Context, catID string, page int) ([]tvbox.DiscoverItem, bool, error) {
	key := catID + ":" + strconv.Itoa(page)
	t.mu.Lock()
	d, ok := t.disc[key]
	t.mu.Unlock()
	if ok && time.Since(d.at) < tvboxCacheTTL {
		return d.items, d.more, nil
	}
	items, more, err := t.discover(ctx, catID, page, t.store.LoadState().TMDBKey)
	if err != nil {
		return nil, false, err
	}
	t.mu.Lock()
	t.disc[key] = tvboxDisc{items: items, more: more, at: time.Now()}
	t.mu.Unlock()
	return items, more, nil
}

func (t *tvboxMode) clearDiscoverCache() {
	t.mu.Lock()
	clear(t.disc)
	clear(t.homes)
	t.mu.Unlock()
}

// libraryFeed is 片库: one site's categories as a grid. Filter keys: site
// (switches the site), type (the category, "" its recommendations), folder
// (a folder card's vodId, listed in its place), refresh=1 (bypasses home cache),
// and the category's own filter keys; the cursor is the page.
func (t *tvboxMode) libraryFeed(ctx context.Context, q FeedQuery) (FeedPage, error) {
	cfg, err := t.config(ctx)
	if err != nil {
		return FeedPage{}, err
	}
	if cfg == nil {
		return FeedPage{}, errTVBoxNoSource()
	}
	sites := t.sites(cfg)
	if len(sites) == 0 {
		if cfg.Diag.SkippedType3 > 0 {
			return FeedPage{}, ErrNeedCompanion(tvboxNeedCompanion)
		}
		return FeedPage{}, ErrUnsupported("这个订阅没有点播站点，去「直播」看看")
	}
	forceRefresh := q.Filter.Get("refresh") == "1"
	explicitSite := q.Filter.Get("site")
	site, _ := t.activeSite(cfg)
	if explicitSite != "" && explicitSite != site.Key {
		for _, s := range sites {
			if s.Key == explicitSite {
				site = s
				st := t.store.LoadState()
				st.ActiveSiteKey = s.Key
				_ = t.store.SaveState(st)
			}
		}
	}
	if forceRefresh {
		t.mu.Lock()
		delete(t.homes, site.Key)
		t.mu.Unlock()
	}
	homeCtx, homeCancel := context.WithTimeout(ctx, 7*time.Second)
	home, err := t.home(homeCtx, site)
	homeCancel()
	if err == nil && t.contentRestricted() && tvbox.IsAdultHomeResult(home) {
		err = errNotFound("当前站点属于内容限制范围")
		home = nil
		explicitSite = "" // auto-switch to a clean non-adult site below
	}
	// When no explicit site was forced (or on explicit refresh of a broken/adult site) and the active site
	// fails or is empty, race up to 6 candidate sites in parallel so 片库 recovers in <=8s.
	if (explicitSite == "" || forceRefresh) && (err != nil || home == nil || (len(home.Categories) == 0 && len(home.Items) == 0)) {
		var cands []tvbox.Site
		for _, cand := range sites {
			if cand.Key == site.Key || cand.Hide != 0 {
				continue
			}
			cands = append(cands, cand)
			if len(cands) >= 6 {
				break
			}
		}
		if len(cands) > 0 {
			type homePick struct {
				site tvbox.Site
				home *tvbox.HomeResult
			}
			raceCtx, raceCancel := context.WithTimeout(ctx, 8*time.Second)
			ch := make(chan homePick, len(cands))
			var wg sync.WaitGroup
			for _, cand := range cands {
				if forceRefresh {
					t.mu.Lock()
					delete(t.homes, cand.Key)
					t.mu.Unlock()
				}
				wg.Add(1)
				go func(s tvbox.Site) {
					defer wg.Done()
					h, herr := t.home(raceCtx, s)
					if herr == nil && h != nil && (len(h.Categories) > 0 || len(h.Items) > 0) {
						if t.contentRestricted() && tvbox.IsAdultHomeResult(h) {
							return
						}
						select {
						case ch <- homePick{site: s, home: h}:
						default:
						}
					}
				}(cand)
			}
			go func() {
				wg.Wait()
				close(ch)
			}()
			if pick, ok := <-ch; ok {
				raceCancel()
				site, home, err = pick.site, pick.home, nil
				st := t.store.LoadState()
				st.ActiveSiteKey = pick.site.Key
				_ = t.store.SaveState(st)
			} else {
				raceCancel()
			}
		}
	}
	if err != nil {
		return FeedPage{}, err
	}
	cats := home.Categories
	if t.contentRestricted() {
		cats = tvbox.FilterAdultCategories(cats)
	}
	tid := q.Filter.Get("type")
	// Validate requested category ID against the active site's categories so switching sites never stalls on stale type IDs.
	var cat tvbox.Category
	foundCat := false
	if tid != "" {
		for _, c := range cats {
			if c.ID == tid {
				cat = c
				foundCat = true
				break
			}
		}
		if !foundCat && q.Filter.Get("folder") == "" {
			tid = ""
		}
	}
	if tid == "" && len(home.Items) == 0 && len(cats) > 0 {
		tid = cats[0].ID
		cat = cats[0]
	}
	page := FeedPage{Filters: libraryFilters(sites, site, home, cats, cat)}
	if folder := q.Filter.Get("folder"); folder != "" {
		tid = folder
	} else if tid == "" {
		page.Items = t.vodCardsFiltered(home.Items, site, home.Categories)
		return page, nil
	}
	pg, _ := strconv.Atoi(q.Cursor)
	pg = max(pg, 1)
	filters := map[string]string{}
	if q.Filter.Get("folder") == "" { // a folder is not the category its filters belong to
		for k := range q.Filter {
			if v := q.Filter.Get(k); v != "" && k != "site" && k != "type" && k != "folder" && k != "refresh" {
				filters[k] = v
			}
		}
	}
	ctx, cancel := context.WithTimeout(ctx, siteTimeout(site))
	defer cancel()
	res, err := t.svc.Category(ctx, site, tid, pg, filters)
	if err != nil {
		// Keep site/category filters visible on empty/failed category if we have home items as fallback on page 1.
		if pg == 1 && len(home.Items) > 0 {
			page.Items = t.vodCardsFiltered(home.Items, site, home.Categories)
			return page, nil
		}
		return FeedPage{}, t.siteErr(site, err)
	}
	if res == nil {
		res = &tvbox.PageResult{}
	}
	page.Items = t.vodCardsFiltered(res.Items, site, home.Categories)
	if len(res.Items) > 0 && (res.HasMore || (res.PageCount > 0 && pg < res.PageCount)) {
		page.HasMore, page.NextCursor = true, strconv.Itoa(pg+1)
	}
	return page, nil
}

func libraryFilters(sites []tvbox.Site, site tvbox.Site, home *tvbox.HomeResult, cats []tvbox.Category, cat tvbox.Category) []FilterGroup {
	sg := FilterGroup{Key: "site", Label: "站点"}
	for _, s := range sites {
		if s.Hide == 0 || s.Key == site.Key {
			sg.Options = append(sg.Options, FilterOption{Value: s.Key, Label: s.Name})
		}
	}
	tg := FilterGroup{Key: "type", Label: "分类"}
	if len(home.Items) > 0 {
		tg.Options = append(tg.Options, FilterOption{Value: "", Label: "推荐"})
	}
	for _, c := range cats {
		tg.Options = append(tg.Options, FilterOption{Value: c.ID, Label: c.Name})
	}
	out := []FilterGroup{sg, tg}
	for _, f := range cat.Filters {
		g := FilterGroup{Key: f.Key, Label: f.Name, Options: []FilterOption{}}
		for _, o := range f.Options {
			g.Options = append(g.Options, FilterOption{Value: o.Value, Label: o.Name})
		}
		out = append(out, g)
	}
	return out
}

// diskFeed is 网盘: the libraries, each opened by /tvbox/disk/list.
func (t *tvboxMode) diskFeed() FeedPage {
	var p FeedPage
	for _, lib := range t.store.LoadState().Libraries {
		p.Items = append(p.Items, MediaCard{
			Source: ModeTVBox, ID: lib.ID, Title: lib.Name, Subtitle: lib.Kind.Label(), Aspect: Aspect16x9,
			CoverFormat: "auto", Extra: map[string]any{"sourceId": lib.ID, "kind": string(lib.Kind), "isDir": true},
		})
	}
	return p
}

// --- search, images, history ---

func (t *tvboxMode) isPaired() bool {
	return t.e != nil && t.e.paired != nil && t.e.paired()
}

func (t *tvboxMode) needSearchEngineErr() *Error {
	if t.isPaired() {
		return ErrNeedCompanion("这个订阅的站点需要安卓源引擎：请确认已配对的电脑在线且已在 MyTV 安装安卓源引擎")
	}
	return ErrNeedCompanion("这个订阅的站点需要安卓源引擎：请在左侧「桌面伴侣」配对开着客厅伴侣服务的电脑，或换用 CMS / T4 订阅")
}

func allSpiderSites(sites []tvbox.Site) bool {
	if len(sites) == 0 {
		return false
	}
	for _, s := range sites {
		if s.Type != tvbox.SiteSpider {
			return false
		}
	}
	return true
}

func (t *tvboxMode) Search(ctx context.Context, q, cursor string) (SearchSection, error) {
	if cursor != "" {
		return SearchSection{}, nil
	}
	cfg, err := t.config(ctx)
	if err != nil {
		return SearchSection{}, err
	}
	if cfg == nil {
		return SearchSection{}, errTVBoxNoSource()
	}
	sites := t.searchSites(cfg)
	if len(sites) == 0 {
		if cfg.Diag.SkippedType3 > 0 {
			return SearchSection{}, t.needSearchEngineErr()
		}
		return SearchSection{}, ErrUnsupported("这个订阅没有能搜索的站点")
	}
	_, _ = t.store.AddSearchHistory(q)
	ctx, cancel := context.WithTimeout(ctx, tvboxSearchTimeout)
	defer cancel()
	hits := t.svc.SearchSites(ctx, sites, q, nil)
	var out SearchSection
	succeeded := false
	for _, h := range hits {
		if h.Err == "" {
			succeeded = true
		}
		site := tvbox.Site{Key: h.SiteKey, Name: h.SiteName}
		for _, c := range t.vodCards(h.Items, site) {
			if !strings.HasPrefix(c.ID, tvboxSearchPrefix) && c.Extra["folder"] == nil {
				out.Items = append(out.Items, c)
			}
		}
	}
	if len(out.Items) == 0 && !succeeded && allSpiderSites(sites) && !t.svc.CompanionStatus().Running {
		return SearchSection{}, t.needSearchEngineErr()
	}
	return out, nil
}

// Image fetches a cover as a TVBox client does: its inline @Referer=
// headers, Douban's Referer, the proxy rules of the client.
func (t *tvboxMode) Image(ctx context.Context, raw string) ([]byte, string, bool, error) {
	data, err := t.svc.FetchImage(ctx, raw, nil)
	if err != nil {
		return nil, "", false, ErrUpstream(err)
	}
	return data, http.DetectContentType(data), true, nil
}

// Recent is MyTV's own history, the desktop's when a companion synced it.
func (t *tvboxMode) Recent(context.Context) ([]hub.Item, error) {
	hist := t.store.History()
	out := make([]hub.Item, 0, len(hist))
	for _, h := range hist {
		if h.SiteKey == "" || h.VodID == "" {
			continue
		}
		out = append(out, hub.Item{
			Source: hub.TVBox, ID: tvboxID(h.SiteKey, h.VodID), Episode: h.EpisodeIdx + 1,
			Title: h.Title, Author: tvJoin(h.SiteName, h.EpisodeName), Cover: h.CoverURL,
			Duration: h.Duration, Progress: h.Position, WatchedAt: h.UpdatedAt,
		})
	}
	return out, nil
}

// validHTTPURL is raw with a scheme added when it has none, if it is an
// http(s) address.
func validHTTPURL(raw string) (string, bool) {
	raw = strings.TrimRight(strings.TrimSpace(raw), "/")
	if raw != "" && !strings.Contains(raw, "://") {
		raw = "http://" + raw
	}
	u, err := url.Parse(raw)
	return raw, err == nil && (u.Scheme == "http" || u.Scheme == "https") && u.Host != ""
}
