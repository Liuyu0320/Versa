package core

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"mime"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"

	"douyin/internal/media"
	"douyin/internal/tvbox"
)

// castStateEvent is emitted over WS /api/v1/events whenever the active DLNA
// cast session changes state, position, volume, or finishes playback. Kept out
// of events.go so TV-side contract tests remain unchanged while mobile clients
// listen for it.
const castStateEvent = "cast.state"

const (
	keepCastSessionSpecs = 16
	maxRecentCastDevices = 8
	maxCastAssets        = 4
	maxCastAssetUpload   = 32 << 20 // 32 MiB
	defaultCastPollEvery = 2 * time.Second
)

// CastStartRequest is POST /api/v1/cast/start.
type CastStartRequest struct {
	Device      tvbox.CastDevice `json:"device"`
	SessionID   string           `json:"sessionId,omitempty"`
	AssetID     string           `json:"assetId,omitempty"`
	MediaURL    string           `json:"mediaUrl,omitempty"`
	Source      Mode             `json:"source,omitempty"`
	Title       string           `json:"title,omitempty"`
	Subtitle    string           `json:"subtitle,omitempty"`
	Cover       string           `json:"cover,omitempty"`
	MediaKind   string           `json:"mediaKind,omitempty"` // video | audio | image
	PositionSec int              `json:"positionSec,omitempty"`
	DurationSec int              `json:"durationSec,omitempty"`
	IsLive      bool             `json:"isLive,omitempty"`
	LocalIP     string           `json:"localIp,omitempty"`
}

// CastControlRequest is POST /api/v1/cast/control.
type CastControlRequest struct {
	Action      string `json:"action"` // pause | resume | seek | volume | mute
	PositionSec int    `json:"positionSec,omitempty"`
	Volume      int    `json:"volume,omitempty"`
	Muted       bool   `json:"muted,omitempty"`
}

// CastProbeRequest is POST /api/v1/cast/probe.
type CastProbeRequest struct {
	Location string `json:"location"`
}

// CastAssetResponse is returned by POST /api/v1/cast/asset.
type CastAssetResponse struct {
	AssetID string `json:"assetId"`
}

// CastStatus describes the current LAN TV cast session.
type CastStatus struct {
	Active         bool              `json:"active"`
	Device         *tvbox.CastDevice `json:"device,omitempty"`
	SessionID      string            `json:"sessionId,omitempty"`
	Source         Mode              `json:"source,omitempty"`
	Title          string            `json:"title,omitempty"`
	Subtitle       string            `json:"subtitle,omitempty"`
	Cover          string            `json:"cover,omitempty"`
	MediaKind      string            `json:"mediaKind,omitempty"`
	TransportState string            `json:"transportState,omitempty"`
	PositionSec    int               `json:"positionSec"`
	DurationSec    int               `json:"durationSec"`
	Volume         int               `json:"volume"`
	Muted          bool              `json:"muted"`
	CanVolume      bool              `json:"canVolume"`
	IsLive         bool              `json:"isLive"`
	Ended          bool              `json:"ended"`
	Error          string            `json:"error,omitempty"`
	MediaURL       string            `json:"mediaUrl,omitempty"`
}

type castSessionRecord struct {
	session PlaySession
	stream  castStreamSpec
}

type castAsset struct {
	id          string
	data        []byte
	contentType string
	ext         string
	mediaKind   string
}

type castOps struct {
	discover     func(ctx context.Context, localIP string) ([]tvbox.CastDevice, error)
	probe        func(ctx context.Context, location string) (tvbox.CastDevice, error)
	playMedia    func(ctx context.Context, dev tvbox.CastDevice, m tvbox.CastMedia) error
	pause        func(ctx context.Context, dev tvbox.CastDevice) error
	resume       func(ctx context.Context, dev tvbox.CastDevice) error
	stop         func(ctx context.Context, dev tvbox.CastDevice) error
	seek         func(ctx context.Context, dev tvbox.CastDevice, positionSec int) error
	getPosition  func(ctx context.Context, dev tvbox.CastDevice) (tvbox.CastPosition, error)
	getTransport func(ctx context.Context, dev tvbox.CastDevice) (tvbox.CastTransportInfo, error)
	getVolume    func(ctx context.Context, dev tvbox.CastDevice) (int, error)
	setVolume    func(ctx context.Context, dev tvbox.CastDevice, volume int) error
	setMute      func(ctx context.Context, dev tvbox.CastDevice, muted bool) error
	exposeStream func(ctx context.Context, source string, opts media.StreamOptions, vod bool, targetHost, localIPHint string) (string, func(), error)
	exposeBytes  func(data []byte, contentType, ext, targetHost, localIPHint string) (string, func(), error)
	pollInterval time.Duration
}

func defaultCastOps() castOps {
	return castOps{
		discover:     tvbox.DiscoverCastDevicesWithLocalIP,
		probe:        tvbox.ProbeCastDevice,
		playMedia:    tvbox.CastPlayMedia,
		pause:        tvbox.CastPause,
		resume:       tvbox.CastResume,
		stop:         tvbox.CastStop,
		seek:         tvbox.CastSeek,
		getPosition:  tvbox.CastGetPosition,
		getTransport: tvbox.CastGetTransportInfo,
		getVolume:    tvbox.CastGetVolume,
		setVolume:    tvbox.CastSetVolume,
		setMute:      tvbox.CastSetMute,
		exposeStream: media.ExposeCastProxy,
		exposeBytes:  media.ExposeLANBytes,
		pollInterval: defaultCastPollEvery,
	}
}

type activeCast struct {
	gen          uint64
	dev          tvbox.CastDevice
	status       CastStatus
	release      func()
	pollCancel   context.CancelFunc
	sawPlaying   bool
	pollFailures int
	seekTarget   int
	seekDone     bool
}

type castManager struct {
	core       *Core
	recentPath string

	cmdMu      sync.Mutex // serializes TV transport state mutations (Start playMedia vs Stop)
	mu         sync.Mutex
	ops        castOps
	gen        uint64
	closed     bool
	active     *activeCast
	recent     []tvbox.CastDevice
	assets     map[string]castAsset
	assetOrder []string

	wg sync.WaitGroup
}

func newCastManager(c *Core) *castManager {
	m := &castManager{
		core:       c,
		recentPath: filepath.Join(c.env.dataDir, "cast-devices.json"),
		ops:        defaultCastOps(),
		assets:     map[string]castAsset{},
	}
	m.loadRecent()
	return m
}

func (c *Core) recordSessionSpec(s PlaySession, spec castStreamSpec) {
	if s.SessionID == "" {
		return
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.sessionSpecs == nil {
		c.sessionSpecs = map[string]castSessionRecord{}
	}
	if _, exists := c.sessionSpecs[s.SessionID]; !exists {
		c.sessionOrder = append(c.sessionOrder, s.SessionID)
	}
	c.sessionSpecs[s.SessionID] = castSessionRecord{session: s, stream: spec}
	for len(c.sessionOrder) > keepCastSessionSpecs {
		drop := c.sessionOrder[0]
		c.sessionOrder = c.sessionOrder[1:]
		delete(c.sessionSpecs, drop)
	}
}

func (c *Core) sessionSpec(sessionID string) (castSessionRecord, bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	rec, ok := c.sessionSpecs[sessionID]
	return rec, ok
}

func (m *castManager) loadRecent() {
	data, err := os.ReadFile(m.recentPath)
	if err != nil {
		return
	}
	var devs []tvbox.CastDevice
	if json.Unmarshal(data, &devs) == nil {
		if len(devs) > maxRecentCastDevices {
			devs = devs[:maxRecentCastDevices]
		}
		m.recent = devs
	}
}

func (m *castManager) saveRecentLocked(dev tvbox.CastDevice) {
	if dev.ID == "" || dev.ControlURL == "" {
		return
	}
	next := make([]tvbox.CastDevice, 0, maxRecentCastDevices)
	next = append(next, dev)
	for _, d := range m.recent {
		if d.ID != dev.ID && len(next) < maxRecentCastDevices {
			next = append(next, d)
		}
	}
	m.recent = next
	raw, err := json.Marshal(next)
	if err == nil {
		_ = os.WriteFile(m.recentPath, raw, 0o600)
	}
}

func (m *castManager) Status() CastStatus {
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.active == nil {
		return CastStatus{}
	}
	return cloneCastStatus(m.active.status)
}

func cloneCastStatus(s CastStatus) CastStatus {
	if s.Device != nil {
		d := *s.Device
		s.Device = &d
	}
	return s
}

func (m *castManager) emitStatus(s CastStatus) {
	if m.core != nil && m.core.env != nil && m.core.env.events != nil {
		m.core.env.events.Emit(castStateEvent, s)
	}
}

func (m *castManager) Discover(ctx context.Context, localIP string) ([]tvbox.CastDevice, error) {
	m.mu.Lock()
	ops := m.ops
	recent := append([]tvbox.CastDevice(nil), m.recent...)
	activeDev := (*tvbox.CastDevice)(nil)
	if m.active != nil {
		d := m.active.dev
		activeDev = &d
	}
	m.mu.Unlock()

	type probeRes struct {
		dev tvbox.CastDevice
		ok  bool
	}
	probeCh := make(chan probeRes, len(recent))
	var pwg sync.WaitGroup
	for _, r := range recent {
		if strings.TrimSpace(r.Location) == "" {
			continue
		}
		pwg.Add(1)
		go func(loc string) {
			defer pwg.Done()
			pctx, cancel := context.WithTimeout(ctx, 1500*time.Millisecond)
			defer cancel()
			if d, err := ops.probe(pctx, loc); err == nil {
				probeCh <- probeRes{dev: d, ok: true}
			}
		}(r.Location)
	}

	devs, err := ops.discover(ctx, strings.TrimSpace(localIP))
	pwg.Wait()
	close(probeCh)

	seen := map[string]tvbox.CastDevice{}
	for _, d := range devs {
		if d.ID != "" {
			seen[d.ID] = d
		}
	}
	for res := range probeCh {
		if res.ok && res.dev.ID != "" {
			if _, exists := seen[res.dev.ID]; !exists {
				seen[res.dev.ID] = res.dev
			}
		}
	}
	if activeDev != nil && activeDev.ID != "" {
		if _, exists := seen[activeDev.ID]; !exists {
			seen[activeDev.ID] = *activeDev
		}
	}

	out := make([]tvbox.CastDevice, 0, len(seen))
	for _, d := range seen {
		out = append(out, d)
	}
	sort.SliceStable(out, func(i, j int) bool {
		if out[i].Name != out[j].Name {
			return out[i].Name < out[j].Name
		}
		return out[i].ID < out[j].ID
	})
	if len(out) > 0 {
		return out, nil
	}
	return out, err
}

func (m *castManager) Probe(ctx context.Context, location string) (tvbox.CastDevice, error) {
	m.mu.Lock()
	ops := m.ops
	m.mu.Unlock()

	dev, err := ops.probe(ctx, strings.TrimSpace(location))
	if err != nil {
		return tvbox.CastDevice{}, err
	}
	m.mu.Lock()
	m.saveRecentLocked(dev)
	m.mu.Unlock()
	return dev, nil
}

func (m *castManager) StoreAsset(contentType string, data []byte) (string, error) {
	if len(data) == 0 {
		return "", errBadRequest("投屏素材内容为空")
	}
	if len(data) > maxCastAssetUpload {
		return "", errBadRequest("投屏素材超出大小限制")
	}
	mt, _, err := mime.ParseMediaType(contentType)
	if err != nil || mt == "" {
		mt = http.DetectContentType(data)
	}
	mt = strings.ToLower(strings.TrimSpace(mt))
	ext, kind, ok := castAssetKind(mt)
	if !ok {
		return "", errBadRequest("不支持的投屏素材类型：" + mt)
	}
	id := "asset-" + randHex(8)
	copied := append([]byte(nil), data...)
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.closed {
		return "", errBadRequest("投屏服务已关闭")
	}
	m.assets[id] = castAsset{
		id:          id,
		data:        copied,
		contentType: mt,
		ext:         ext,
		mediaKind:   kind,
	}
	m.assetOrder = append(m.assetOrder, id)
	for len(m.assetOrder) > maxCastAssets {
		drop := m.assetOrder[0]
		m.assetOrder = m.assetOrder[1:]
		delete(m.assets, drop)
	}
	return id, nil
}

func castAssetKind(mt string) (ext, mediaKind string, ok bool) {
	switch mt {
	case "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave":
		return ".wav", "audio", true
	case "audio/mpeg":
		return ".mp3", "audio", true
	case "audio/mp4", "audio/x-m4a":
		return ".m4a", "audio", true
	case "audio/aac":
		return ".aac", "audio", true
	case "audio/ogg":
		return ".ogg", "audio", true
	case "audio/flac":
		return ".flac", "audio", true
	case "image/jpeg":
		return ".jpg", "image", true
	case "image/png":
		return ".png", "image", true
	default:
		return "", "", false
	}
}

func (m *castManager) AssetCount() int {
	m.mu.Lock()
	defer m.mu.Unlock()
	return len(m.assets)
}

func (m *castManager) Start(ctx context.Context, req CastStartRequest) (CastStatus, error) {
	dev := req.Device
	if strings.TrimSpace(dev.ControlURL) == "" {
		return CastStatus{}, errBadRequest("缺少电视设备控制地址")
	}
	if dev.Host == "" {
		if u, err := url.Parse(dev.ControlURL); err == nil {
			dev.Host = u.Hostname()
		}
	}
	if dev.ID == "" {
		dev.ID = dev.ControlURL
	}
	if dev.Name == "" {
		dev.Name = firstNonEmptyString(dev.Host, "智能电视")
	}

	m.mu.Lock()
	if m.closed {
		m.mu.Unlock()
		return CastStatus{}, errBadRequest("核心正在关闭")
	}
	ops := m.ops
	var (
		hasAsset bool
		asset    castAsset
	)
	if req.AssetID != "" {
		asset, hasAsset = m.assets[req.AssetID]
		if !hasAsset {
			m.mu.Unlock()
			return CastStatus{}, errNotFound("投屏素材不存在或已过期")
		}
	}
	m.mu.Unlock()

	// Resolve source metadata before mutating active state so bad requests fail
	// without interrupting an existing cast session.
	var (
		useStream   bool
		streamSpec  castStreamSpec
		sourceMode  = req.Source
		title       = strings.TrimSpace(req.Title)
		subtitle    = strings.TrimSpace(req.Subtitle)
		cover       = strings.TrimSpace(req.Cover)
		mediaKind   = strings.ToLower(strings.TrimSpace(req.MediaKind))
		durationSec = req.DurationSec
		isLive      = req.IsLive
		contentType = ""
	)

	switch {
	case hasAsset:
		contentType = asset.contentType
		if mediaKind == "" {
			mediaKind = asset.mediaKind
		}
		if title == "" {
			title = "Versa 投屏"
		}
	case req.SessionID != "":
		rec, ok := m.core.sessionSpec(req.SessionID)
		if !ok {
			return CastStatus{}, errNotFound("播放会话已失效，请重新播放后再投屏")
		}
		useStream = true
		streamSpec = rec.stream
		if sourceMode == "" {
			sourceMode = rec.session.Source
		}
		if title == "" {
			title = rec.session.Title
		}
		if subtitle == "" {
			subtitle = rec.session.Subtitle
		}
		if cover == "" {
			cover = rawCover(rec.session.Cover)
		}
		if durationSec <= 0 {
			durationSec = rec.session.DurationSec
		}
		if !isLive {
			isLive = rec.session.IsLive || !rec.stream.vod
		}
		if mediaKind == "" {
			if sourceMode == ModeXimalaya {
				mediaKind = "audio"
			} else {
				mediaKind = "video"
			}
		}
	case req.MediaURL != "":
		u, err := url.Parse(strings.TrimSpace(req.MediaURL))
		if err != nil || (u.Scheme != "http" && u.Scheme != "https") {
			return CastStatus{}, errBadRequest("投屏地址无效")
		}
		useStream = true
		streamSpec = castStreamSpec{
			source: strings.TrimSpace(req.MediaURL),
			vod:    !isLive,
		}
		if mediaKind == "" {
			mediaKind = "video"
		}
	default:
		return CastStatus{}, errBadRequest("缺少可投屏的内容（sessionId / assetId / mediaUrl）")
	}

	if title == "" {
		title = "Versa"
	}
	if mediaKind == "" {
		mediaKind = "video"
	}

	// Claim a new generation and tear down any prior active cast's poller & proxy.
	m.mu.Lock()
	if m.closed {
		m.mu.Unlock()
		return CastStatus{}, errBadRequest("核心正在关闭")
	}
	m.gen++
	gen := m.gen
	prev := m.active
	devCopy := dev
	initialStatus := CastStatus{
		Active:         true,
		Device:         &devCopy,
		SessionID:      req.SessionID,
		Source:         sourceMode,
		Title:          title,
		Subtitle:       subtitle,
		Cover:          cover,
		MediaKind:      mediaKind,
		TransportState: "CONNECTING",
		PositionSec:    max(0, req.PositionSec),
		DurationSec:    max(0, durationSec),
		CanVolume:      dev.RenderingControlURL != "",
		IsLive:         isLive,
	}
	m.active = &activeCast{
		gen:        gen,
		dev:        dev,
		status:     initialStatus,
		seekTarget: req.PositionSec,
		seekDone:   req.PositionSec <= 3 || isLive || mediaKind == "image",
	}
	m.mu.Unlock()

	if prev != nil {
		if prev.pollCancel != nil {
			prev.pollCancel()
		}
		if prev.release != nil {
			prev.release()
		}
		if prev.dev.ID != dev.ID && prev.dev.ControlURL != "" {
			go func(oldDev tvbox.CastDevice) {
				sctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
				defer cancel()
				_ = ops.stop(sctx, oldDev)
			}(prev.dev)
		}
	}
	m.emitStatus(cloneCastStatus(initialStatus))

	// Expose stream or asset on LAN proxy outside lock.
	var (
		lanURL  string
		release func()
		err     error
	)
	if hasAsset {
		lanURL, release, err = ops.exposeBytes(asset.data, asset.contentType, asset.ext, dev.Host, req.LocalIP)
	} else if useStream {
		lanURL, release, err = ops.exposeStream(ctx, streamSpec.source, streamSpec.opts, streamSpec.vod, dev.Host, req.LocalIP)
	}
	if err != nil {
		m.failIfGen(gen, err.Error())
		return CastStatus{}, ErrUpstream(fmt.Errorf("准备投屏流失败：%w", err))
	}
	if release == nil {
		release = func() {}
	}

	// Serialize TV-side SetAVTransportURI+Play against concurrent Start/Stop calls
	// so a slower earlier Start can never overwrite a newer Start or Stop on the TV.
	m.cmdMu.Lock()
	m.mu.Lock()
	superseded := m.closed || m.gen != gen || m.active == nil || m.active.gen != gen
	m.mu.Unlock()
	if superseded {
		m.cmdMu.Unlock()
		release()
		return m.Status(), nil
	}

	playErr := ops.playMedia(ctx, dev, tvbox.CastMedia{
		URL:         lanURL,
		Title:       title,
		Subtitle:    subtitle,
		Cover:       cover,
		MediaKind:   mediaKind,
		ContentType: contentType,
		DurationSec: durationSec,
		IsLive:      isLive,
	})
	if playErr != nil {
		m.cmdMu.Unlock()
		release()
		m.failIfGen(gen, playErr.Error())
		return CastStatus{}, ErrUpstream(fmt.Errorf("投屏到「%s」失败：%w", dev.Name, playErr))
	}

	// Commit active session if still current generation; otherwise immediately release our proxy!
	pollCtx, pollCancel := context.WithCancel(context.Background())
	m.mu.Lock()
	if m.closed || m.gen != gen || m.active == nil || m.active.gen != gen {
		m.mu.Unlock()
		m.cmdMu.Unlock()
		pollCancel()
		release()
		return m.Status(), nil
	}
	m.active.release = release
	m.active.pollCancel = pollCancel
	m.active.status.MediaURL = lanURL
	m.active.status.TransportState = "PLAYING"
	m.active.status.Error = ""
	if hasAsset {
		delete(m.assets, asset.id)
	}
	m.saveRecentLocked(dev)
	committed := cloneCastStatus(m.active.status)
	m.wg.Add(1)
	m.mu.Unlock()
	m.cmdMu.Unlock()

	m.emitStatus(committed)
	go m.pollLoop(pollCtx, gen, dev, ops)
	return committed, nil
}

func (m *castManager) failIfGen(gen uint64, errMsg string) {
	m.mu.Lock()
	changed := false
	if m.active != nil && m.active.gen == gen {
		if m.active.pollCancel != nil {
			m.active.pollCancel()
		}
		if m.active.release != nil {
			m.active.release()
		}
		m.active = nil
		changed = true
	}
	m.mu.Unlock()
	if changed {
		m.emitStatus(CastStatus{Active: false, TransportState: "ERROR", Error: errMsg})
	}
}

func (m *castManager) pollLoop(ctx context.Context, gen uint64, dev tvbox.CastDevice, ops castOps) {
	defer m.wg.Done()
	interval := ops.pollInterval
	if interval <= 0 {
		interval = defaultCastPollEvery
	}

	// Query initial volume once if supported.
	if dev.RenderingControlURL != "" {
		vctx, cancel := context.WithTimeout(ctx, 3*time.Second)
		if vol, err := ops.getVolume(vctx, dev); err == nil {
			m.updateGen(gen, func(ac *activeCast) bool {
				ac.status.Volume = vol
				return true
			})
		}
		cancel()
	}

	ticker := time.NewTicker(interval)
	defer ticker.Stop()

	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			m.pollOnce(ctx, gen, dev, ops)
		}
	}
}

func (m *castManager) pollOnce(ctx context.Context, gen uint64, dev tvbox.CastDevice, ops castOps) {
	tctx, cancel := context.WithTimeout(ctx, 4*time.Second)
	defer cancel()

	ti, tErr := ops.getTransport(tctx, dev)
	pos, pErr := ops.getPosition(tctx, dev)
	if ctx.Err() != nil {
		return
	}

	var (
		needSeekSec int
		shouldSeek  bool
		emit        *CastStatus
	)

	m.mu.Lock()
	ac := m.active
	if m.closed || ac == nil || ac.gen != gen {
		m.mu.Unlock()
		return
	}
	if tErr != nil && pErr != nil {
		ac.pollFailures++
		if ac.pollFailures >= 5 && ac.status.Error == "" {
			ac.status.Error = "电视响应超时，仍在保持投屏通道"
			st := cloneCastStatus(ac.status)
			emit = &st
		}
		m.mu.Unlock()
		if emit != nil {
			m.emitStatus(*emit)
		}
		return
	}

	ac.pollFailures = 0
	ac.status.Error = ""
	changed := false

	if tErr == nil && ti.State != "" {
		if ac.status.TransportState != ti.State {
			ac.status.TransportState = ti.State
			changed = true
		}
		if ti.State == "PLAYING" || ti.State == "PAUSED_PLAYBACK" {
			ac.sawPlaying = true
		}
		if ti.State == "PLAYING" && !ac.seekDone && ac.seekTarget > 3 {
			ac.seekDone = true
			needSeekSec = ac.seekTarget
			shouldSeek = true
		}
		if ac.sawPlaying && !ac.status.IsLive && ac.status.MediaKind != "image" &&
			(ti.State == "STOPPED" || ti.State == "NO_MEDIA_PRESENT") && !ac.status.Ended {
			ac.status.Ended = true
			changed = true
		}
	}

	if pErr == nil {
		if pos.DurationSec > 0 && ac.status.DurationSec != pos.DurationSec {
			ac.status.DurationSec = pos.DurationSec
			changed = true
		}
		if pos.PositionSec >= 0 && ac.status.PositionSec != pos.PositionSec {
			// Avoid overwriting seek target with 0 right before resume seek completes.
			if ac.seekDone || pos.PositionSec > 0 {
				ac.status.PositionSec = pos.PositionSec
				changed = true
			}
		}
	}

	if changed {
		st := cloneCastStatus(ac.status)
		emit = &st
	}
	m.mu.Unlock()

	if shouldSeek {
		sctx, scancel := context.WithTimeout(ctx, 4*time.Second)
		_ = ops.seek(sctx, dev, needSeekSec)
		scancel()
	}
	if emit != nil {
		m.emitStatus(*emit)
	}
}

func (m *castManager) updateGen(gen uint64, fn func(*activeCast) bool) {
	var emit *CastStatus
	m.mu.Lock()
	if !m.closed && m.active != nil && m.active.gen == gen {
		if fn(m.active) {
			st := cloneCastStatus(m.active.status)
			emit = &st
		}
	}
	m.mu.Unlock()
	if emit != nil {
		m.emitStatus(*emit)
	}
}

func (m *castManager) Control(ctx context.Context, req CastControlRequest) (CastStatus, error) {
	m.mu.Lock()
	if m.active == nil {
		m.mu.Unlock()
		return CastStatus{}, errBadRequest("当前没有进行中的投屏")
	}
	gen := m.active.gen
	dev := m.active.dev
	ops := m.ops
	m.mu.Unlock()

	action := strings.ToLower(strings.TrimSpace(req.Action))
	var err error
	switch action {
	case "pause":
		err = ops.pause(ctx, dev)
		if err == nil {
			m.updateGen(gen, func(ac *activeCast) bool {
				ac.status.TransportState = "PAUSED_PLAYBACK"
				return true
			})
		}
	case "resume", "play":
		err = ops.resume(ctx, dev)
		if err == nil {
			m.updateGen(gen, func(ac *activeCast) bool {
				ac.status.TransportState = "PLAYING"
				ac.status.Ended = false
				return true
			})
		}
	case "seek":
		pos := max(0, req.PositionSec)
		err = ops.seek(ctx, dev, pos)
		if err == nil {
			m.updateGen(gen, func(ac *activeCast) bool {
				ac.seekDone = true
				ac.status.PositionSec = pos
				return true
			})
		}
	case "volume":
		vol := max(0, min(100, req.Volume))
		err = ops.setVolume(ctx, dev, vol)
		if err == nil {
			m.updateGen(gen, func(ac *activeCast) bool {
				ac.status.Volume = vol
				ac.status.Muted = vol == 0
				return true
			})
		}
	case "mute":
		err = ops.setMute(ctx, dev, req.Muted)
		if err == nil {
			m.updateGen(gen, func(ac *activeCast) bool {
				ac.status.Muted = req.Muted
				return true
			})
		}
	default:
		return CastStatus{}, errBadRequest("未知的投屏控制指令：" + req.Action)
	}
	if err != nil {
		return CastStatus{}, ErrUpstream(fmt.Errorf("电视控制失败：%w", err))
	}
	return m.Status(), nil
}

func (m *castManager) Stop(ctx context.Context) CastStatus {
	m.mu.Lock()
	m.gen++
	prev := m.active
	m.active = nil
	ops := m.ops
	clear(m.assets)
	m.assetOrder = nil
	m.mu.Unlock()

	if prev != nil {
		if prev.pollCancel != nil {
			prev.pollCancel()
		}
		if prev.release != nil {
			prev.release()
		}
		if prev.dev.ControlURL != "" {
			m.cmdMu.Lock()
			sctx, cancel := context.WithTimeout(ctx, 3*time.Second)
			_ = ops.stop(sctx, prev.dev)
			cancel()
			m.cmdMu.Unlock()
		}
	}
	st := CastStatus{Active: false, TransportState: "STOPPED"}
	m.emitStatus(st)
	return st
}

func (m *castManager) Close() {
	m.mu.Lock()
	m.closed = true
	m.gen++
	prev := m.active
	m.active = nil
	ops := m.ops
	clear(m.assets)
	m.assetOrder = nil
	m.mu.Unlock()

	if prev != nil {
		if prev.pollCancel != nil {
			prev.pollCancel()
		}
		if prev.release != nil {
			prev.release()
		}
		if prev.dev.ControlURL != "" {
			sctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
			_ = ops.stop(sctx, prev.dev)
			cancel()
		}
	}
	m.wg.Wait()
}

// --- HTTP Handlers ---

func (c *Core) castDevices(r *http.Request) (any, error) {
	ctx, cancel := context.WithTimeout(r.Context(), 5*time.Second)
	defer cancel()
	localIP := strings.TrimSpace(r.URL.Query().Get("localIp"))
	devs, err := c.cast.Discover(ctx, localIP)
	if err != nil && len(devs) == 0 {
		return nil, ErrUpstream(err)
	}
	if devs == nil {
		devs = []tvbox.CastDevice{}
	}
	return map[string]any{"devices": devs}, nil
}

func (c *Core) castProbe(r *http.Request) (any, error) {
	var req CastProbeRequest
	if err := decodeBody(r, &req); err != nil {
		return nil, err
	}
	if strings.TrimSpace(req.Location) == "" {
		return nil, errBadRequest("缺少电视设备描述地址")
	}
	ctx, cancel := context.WithTimeout(r.Context(), 5*time.Second)
	defer cancel()
	dev, err := c.cast.Probe(ctx, req.Location)
	if err != nil {
		return nil, ErrUpstream(err)
	}
	return dev, nil
}

func (c *Core) castStatus(*http.Request) (any, error) {
	return c.cast.Status(), nil
}

func (c *Core) castUploadAsset(r *http.Request) (any, error) {
	data, err := io.ReadAll(io.LimitReader(r.Body, maxCastAssetUpload+1))
	if err != nil {
		return nil, errBadRequest("读取投屏素材失败：" + err.Error())
	}
	id, err := c.cast.StoreAsset(r.Header.Get("Content-Type"), data)
	if err != nil {
		return nil, err
	}
	return CastAssetResponse{AssetID: id}, nil
}

func (c *Core) castStart(r *http.Request) (any, error) {
	var req CastStartRequest
	if err := decodeBody(r, &req); err != nil {
		return nil, err
	}
	ctx, cancel := context.WithTimeout(r.Context(), 25*time.Second)
	defer cancel()
	return c.cast.Start(ctx, req)
}

func (c *Core) castControl(r *http.Request) (any, error) {
	var req CastControlRequest
	if err := decodeBody(r, &req); err != nil {
		return nil, err
	}
	ctx, cancel := context.WithTimeout(r.Context(), 8*time.Second)
	defer cancel()
	return c.cast.Control(ctx, req)
}

func (c *Core) castStop(r *http.Request) (any, error) {
	ctx, cancel := context.WithTimeout(r.Context(), 5*time.Second)
	defer cancel()
	return c.cast.Stop(ctx), nil
}
