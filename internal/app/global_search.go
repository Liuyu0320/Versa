package app

import (
	"context"
	"fmt"
	"sort"
	"strings"
	"sync"
	"time"

	"douyin/internal/bili"
	"douyin/internal/iqiyi"
	"douyin/internal/mgtv"
	"douyin/internal/music"
	"douyin/internal/tencent"
	"douyin/internal/tvbox"
	"douyin/internal/yt"
	"github.com/egoist/mygo/ui"
)

type globalSearchHit struct {
	Platform   string // "TVbox", "Bilibili", "腾讯视频", "爱奇艺", "芒果TV", "YouTube", "Music"
	AccentHex  string
	Title      string
	Subtitle   string
	Timestamp  int64
	Mode       appMode
	MGClip     *mgtv.Clip
	TXClip     *txiqClip
	IQClip     *txiqClip
	BiliVideo  *bili.Video
	YTVideo    *yt.Video
	TVMerged   *tvbox.MergedVod
	TVTitle    string
	MusicQuery string
	EpIdx      int
}

type globalSearchState struct {
	open         bool
	query        string
	draft        string
	busy         bool
	pending      int
	gen          int
	activeFilter string // "" = 全部, or platform name
	hits         []globalSearchHit
	inputBox     ui.Handle
}

var iconGlobalSearch = strokeIcon(`<circle cx="11" cy="11" r="7.5"/><path d="M11 3.5a11 11 0 0 0 0 15"/><path d="M11 3.5a11 11 0 0 1 0 15"/><path d="M4 11h14"/><path d="M16.5 16.5L21 21"/>`)

// globalSearchIconButton renders a compact icon-only button positioned directly
// in front of a platform's centered top search bar.
func (a *app) globalSearchIconButton(c *ui.Context, searchLeft float32) {
	btnLeft := searchLeft - 42
	if btnLeft < a.topLeftEnd+6 {
		return
	}
	b := ui.ButtonBase(c.Key("global-search-trigger")).Absolute().Top(10).Left(btnLeft).
		Size(36, 36).Radius(10).Center().FocusRing(false).Cursor(ui.CursorPointer).
		Label(tl("全局搜索")).Tooltip(tl("全局搜索 (Ctrl+K)")).
		Background(onOff(a.globalSearch.open, pal.accent.Alpha(0.16), pal.searchTint)).
		Border(1, onOff(a.globalSearch.open, pal.accent.Alpha(0.55), pal.searchBorder))
	if b.Hovered() && !a.globalSearch.open {
		b.Background(pal.hover)
	}
	b.Children(func() {
		ui.Icon(c, iconGlobalSearch).Size(16, 16).TextColor(onOff(a.globalSearch.open || b.Hovered(), pal.accent, pal.muted))
	})
	if b.Clicked() {
		a.toggleGlobalSearch()
	}
}

// globalSearchInlineButton renders the same icon-only global search trigger for
// flow-laid-out top bars (such as Live and custom platforms).
func (a *app) globalSearchInlineButton(c *ui.Context) {
	b := ui.ButtonBase(c.Key("global-search-trigger-inline")).Size(32, 32).Radius(9).Center().
		FocusRing(false).Cursor(ui.CursorPointer).
		Label(tl("全局搜索")).Tooltip(tl("全局搜索 (Ctrl+K)")).
		Background(onOff(a.globalSearch.open, pal.accent.Alpha(0.16), pal.pillBg)).
		Border(1, onOff(a.globalSearch.open, pal.accent.Alpha(0.55), pal.pillBorder))
	if b.Hovered() && !a.globalSearch.open {
		b.Background(pal.hover)
	}
	b.Children(func() {
		ui.Icon(c, iconGlobalSearch).Size(15, 15).TextColor(onOff(a.globalSearch.open || b.Hovered(), pal.accent, pal.muted))
	})
	if b.Clicked() {
		a.toggleGlobalSearch()
	}
}

func (a *app) toggleGlobalSearch() {
	if a.globalSearch.open {
		a.globalSearch.open = false
		a.redraw()
		return
	}
	a.brandMenuOpen = false
	a.globalSearch.open = true
	a.redraw()
}

func (a *app) collectUnifiedHistory() []globalSearchHit {
	var out []globalSearchHit
	if a.tv != nil && a.tv.store != nil {
		for _, h := range a.tv.store.History() {
			sub := strings.TrimSpace(h.EpisodeName)
			if sub == "" {
				sub = "TVbox 续播"
			}
			out = append(out, globalSearchHit{
				Platform:  "TVbox",
				AccentHex: "#6D5DF6",
				Title:     h.Title,
				Subtitle:  sub,
				Timestamp: h.UpdatedAt.Unix(),
				Mode:      modeTVBox,
				TVTitle:   h.Title,
			})
		}
	}
	if a.mg != nil {
		for _, h := range a.mg.history {
			clip := h.Clip
			sub := strings.TrimSpace(h.EpLabel)
			if sub == "" {
				sub = clip.UpdateInfo
			}
			out = append(out, globalSearchHit{
				Platform:  "芒果TV",
				AccentHex: "#FF6A00",
				Title:     clip.Title,
				Subtitle:  sub,
				Timestamp: h.WatchedAt,
				Mode:      modeMGTV,
				MGClip:    &clip,
				EpIdx:     h.EpIndex,
			})
		}
	}
	if a.tx != nil {
		for _, h := range a.tx.lib.History {
			clip := h.Clip
			sub := strings.TrimSpace(h.EpLabel)
			if sub == "" {
				sub = clip.UpdateInfo
			}
			out = append(out, globalSearchHit{
				Platform:  "腾讯视频",
				AccentHex: "#1A9BFF",
				Title:     clip.Title,
				Subtitle:  sub,
				Timestamp: h.WatchedAt.Unix(),
				Mode:      modeTencent,
				TXClip:    &clip,
				EpIdx:     h.EpIdx,
			})
		}
	}
	if a.iq != nil {
		for _, h := range a.iq.lib.History {
			clip := h.Clip
			sub := strings.TrimSpace(h.EpLabel)
			if sub == "" {
				sub = clip.UpdateInfo
			}
			out = append(out, globalSearchHit{
				Platform:  "爱奇艺",
				AccentHex: "#00BE06",
				Title:     clip.Title,
				Subtitle:  sub,
				Timestamp: h.WatchedAt.Unix(),
				Mode:      modeIQiyi,
				IQClip:    &clip,
				EpIdx:     h.EpIdx,
			})
		}
	}
	sort.SliceStable(out, func(i, j int) bool {
		return out[i].Timestamp > out[j].Timestamp
	})
	if len(out) > 16 {
		out = out[:16]
	}
	return out
}

// runGlobalSearch concurrently queries live search APIs across TVbox, Bilibili,
// 腾讯视频, 爱奇艺, 芒果TV, YouTube, and Music, streaming real playable items
// directly into the popup as each platform completes.
func (a *app) runGlobalSearch(raw string) {
	q := strings.TrimSpace(raw)
	a.globalSearch.query = q
	a.globalSearch.draft = q
	a.globalSearch.activeFilter = ""
	if q == "" {
		a.globalSearch.busy = false
		a.globalSearch.pending = 0
		a.globalSearch.hits = nil
		a.redraw()
		return
	}
	a.globalSearch.busy = true
	a.globalSearch.gen++
	gen := a.globalSearch.gen
	a.globalSearch.hits = nil
	a.globalSearch.pending = 7
	a.redraw()

	txProxy := a.effectiveProxyFor("tencent")
	iqProxy := a.effectiveProxyFor("iqiyi")
	mgProxy := a.effectiveProxyFor("mgtv")
	ytProxy := a.effectiveProxyFor("youtube")

	// Snapshot TVbox service & sites on the UI thread if loaded (or ensureTV).
	t := a.ensureTV()
	type tvSearcher interface {
		SearchSites(context.Context, []tvbox.Site, string, func(tvbox.SearchHit)) []tvbox.SearchHit
	}
	var tvSvc tvSearcher
	var tvSites []tvbox.Site
	if t != nil && t.svc != nil {
		tvSvc = t.svc
		tvSites = t.sites()
		if len(tvSites) > 16 {
			tvSites = tvSites[:16]
		}
	}

	appendBatch := func(batch []globalSearchHit) {
		a.post(func() {
			if a.globalSearch.gen != gen {
				return
			}
			if len(batch) > 0 {
				a.globalSearch.hits = append(a.globalSearch.hits, batch...)
			}
			a.globalSearch.pending--
			if a.globalSearch.pending <= 0 {
				a.globalSearch.pending = 0
				a.globalSearch.busy = false
			}
			a.redraw()
		})
	}

	// 1. TVbox 全源聚合 live multi-site search
	go func() {
		if tvSvc == nil || len(tvSites) == 0 {
			appendBatch(nil)
			return
		}
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		rawHits := tvSvc.SearchSites(ctx, tvSites, q, nil)
		merged := tvbox.MergeSearchHits(q, rawHits)
		if len(merged) > 10 {
			merged = merged[:10]
		}
		batch := make([]globalSearchHit, 0, len(merged))
		for _, m := range merged {
			mc := m
			sub := strings.TrimSpace(mc.Remarks)
			if len(mc.Hits) > 1 {
				if sub != "" {
					sub = fmt.Sprintf("%s · %d 条片源", sub, len(mc.Hits))
				} else {
					sub = fmt.Sprintf("%d 条片源可切换", len(mc.Hits))
				}
			} else if sub == "" && len(mc.Hits) > 0 {
				sub = tvFirst(mc.Hits[0].SiteName, mc.Hits[0].SiteKey)
			}
			batch = append(batch, globalSearchHit{
				Platform:  "TVbox",
				AccentHex: "#6D5DF6",
				Title:     mc.Title,
				Subtitle:  sub,
				Mode:      modeTVBox,
				TVMerged:  &mc,
			})
		}
		appendBatch(batch)
	}()

	// 2. Bilibili live search
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		cli := bili.New(bili.Config{})
		vids, _, err := cli.Search(ctx, q, 1)
		if err != nil {
			appendBatch(nil)
			return
		}
		if len(vids) > 8 {
			vids = vids[:8]
		}
		batch := make([]globalSearchHit, 0, len(vids))
		for _, v := range vids {
			vc := v
			sub := strings.TrimSpace(vc.Owner.Name)
			if sec := int(vc.Duration.Seconds()); sec > 0 {
				dur := fmt.Sprintf("%d:%02d", sec/60, sec%60)
				if sub != "" {
					sub = sub + " · " + dur
				} else {
					sub = dur
				}
			}
			batch = append(batch, globalSearchHit{
				Platform:  "Bilibili",
				AccentHex: "#FB7299",
				Title:     vc.Title,
				Subtitle:  sub,
				Mode:      modeBili,
				BiliVideo: &vc,
			})
		}
		appendBatch(batch)
	}()

	// 3. 腾讯视频 live search
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		cli := tencent.New()
		_ = cli.SetProxy(txProxy)
		clips, _, err := cli.Search(ctx, q, 1)
		if err != nil {
			appendBatch(nil)
			return
		}
		if len(clips) > 8 {
			clips = clips[:8]
		}
		batch := make([]globalSearchHit, 0, len(clips))
		for _, cl := range clips {
			tc := txiqClip{
				ClipID:     cl.ClipID,
				Title:      cl.Title,
				Subtitle:   cl.Subtitle,
				CoverURL:   cl.CoverURL,
				UpdateInfo: cl.UpdateInfo,
				Tag:        cl.Tag,
				PlayURL:    cl.PlayURL,
			}
			sub := tc.UpdateInfo
			if sub == "" {
				sub = tc.Subtitle
			}
			batch = append(batch, globalSearchHit{
				Platform:  "腾讯视频",
				AccentHex: "#1A9BFF",
				Title:     tc.Title,
				Subtitle:  sub,
				Mode:      modeTencent,
				TXClip:    &tc,
			})
		}
		appendBatch(batch)
	}()

	// 4. 爱奇艺 live search
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		cli := iqiyi.New()
		_ = cli.SetProxy(iqProxy)
		clips, _, err := cli.Search(ctx, q, 1)
		if err != nil {
			appendBatch(nil)
			return
		}
		if len(clips) > 8 {
			clips = clips[:8]
		}
		batch := make([]globalSearchHit, 0, len(clips))
		for _, cl := range clips {
			ic := txiqClip{
				ClipID:     cl.ClipID,
				Title:      cl.Title,
				Subtitle:   cl.Subtitle,
				CoverURL:   cl.CoverURL,
				UpdateInfo: cl.UpdateInfo,
				Tag:        cl.Tag,
				PlayURL:    cl.PlayURL,
			}
			sub := ic.UpdateInfo
			if sub == "" {
				sub = ic.Subtitle
			}
			batch = append(batch, globalSearchHit{
				Platform:  "爱奇艺",
				AccentHex: "#00BE06",
				Title:     ic.Title,
				Subtitle:  sub,
				Mode:      modeIQiyi,
				IQClip:    &ic,
			})
		}
		appendBatch(batch)
	}()

	// 5. 芒果TV live search
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		cli := mgtv.NewClient()
		_ = cli.SetProxy(mgProxy)
		clips, err := cli.Search(ctx, q)
		if err != nil {
			appendBatch(nil)
			return
		}
		if len(clips) > 8 {
			clips = clips[:8]
		}
		batch := make([]globalSearchHit, 0, len(clips))
		for _, cl := range clips {
			mc := cl
			sub := mc.UpdateInfo
			if sub == "" {
				sub = mc.Subtitle
			}
			batch = append(batch, globalSearchHit{
				Platform:  "芒果TV",
				AccentHex: "#FF6A00",
				Title:     mc.Title,
				Subtitle:  sub,
				Mode:      modeMGTV,
				MGClip:    &mc,
			})
		}
		appendBatch(batch)
	}()

	// 6. YouTube live search
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		cli := yt.New(yt.Config{})
		_ = cli.SetProxy(ytProxy)
		page, err := cli.Search(ctx, q, "")
		if err != nil {
			appendBatch(nil)
			return
		}
		vids := page.Items
		if len(vids) > 8 {
			vids = vids[:8]
		}
		batch := make([]globalSearchHit, 0, len(vids))
		for _, v := range vids {
			vc := v
			sub := strings.TrimSpace(vc.Author)
			if vc.DurationText != "" {
				if sub != "" {
					sub = sub + " · " + vc.DurationText
				} else {
					sub = vc.DurationText
				}
			}
			batch = append(batch, globalSearchHit{
				Platform:  "YouTube",
				AccentHex: "#FF0000",
				Title:     vc.Title,
				Subtitle:  sub,
				Mode:      modeYouTube,
				YTVideo:   &vc,
			})
		}
		appendBatch(batch)
	}()

	// 7. Music live unified search
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		eng := music.NewEngine(nil, nil)
		tracks := eng.SearchUnified(ctx, q, 6)
		batch := make([]globalSearchHit, 0, len(tracks))
		for _, tr := range tracks {
			sub := strings.TrimSpace(tr.Artist)
			if tr.Album != "" {
				if sub != "" {
					sub = sub + " · " + tr.Album
				} else {
					sub = tr.Album
				}
			}
			mq := strings.TrimSpace(tr.Title + " " + tr.Artist)
			batch = append(batch, globalSearchHit{
				Platform:   "Music",
				AccentHex:  "#EC4899",
				Title:      tr.Title,
				Subtitle:   sub,
				Mode:       modeMusic,
				MusicQuery: mq,
			})
		}
		appendBatch(batch)
	}()
}

// Keep unused sync import guard unnecessary; remove if unused.
var _ sync.Locker

func (a *app) openGlobalSearchHit(hit globalSearchHit) {
	a.globalSearch.open = false
	switch hit.Mode {
	case modeTVBox:
		a.switchMode(modeTVBox)
		if hit.TVMerged != nil {
			a.tvOpenMergedVod(*hit.TVMerged)
		} else if hit.TVTitle != "" {
			a.tvOpenDiscoverItem(tvbox.DiscoverItem{Title: hit.TVTitle})
		}
	case modeBili:
		a.switchMode(modeBili)
		if hit.BiliVideo != nil {
			a.biliOpenVideo(*hit.BiliVideo)
		}
	case modeYouTube:
		a.switchMode(modeYouTube)
		if hit.YTVideo != nil {
			a.ytOpenVideo(*hit.YTVideo)
		}
	case modeMusic:
		a.switchMode(modeMusic)
		if hit.MusicQuery != "" {
			a.musicSearch(hit.MusicQuery)
		}
	case modeMGTV:
		a.switchMode(modeMGTV)
		if hit.MGClip != nil {
			a.mgtvOpenClip(*hit.MGClip)
		}
	case modeTencent:
		a.switchMode(modeTencent)
		if hit.TXClip != nil {
			a.txiqOpenClip(a.ensureTxiq(txiqTencent), *hit.TXClip, hit.EpIdx)
		}
	case modeIQiyi:
		a.switchMode(modeIQiyi)
		if hit.IQClip != nil {
			a.txiqOpenClip(a.ensureTxiq(txiqIQiyi), *hit.IQClip, hit.EpIdx)
		}
	default:
		a.switchMode(hit.Mode)
	}
	a.redraw()
}

func (a *app) globalSearchDialog(c *ui.Context) {
	panelW, panelH, topPad := dialogSafeSize(c, 680, 560, 32, 48)
	ui.DialogBase(c.Key("global-search"), &a.globalSearch.open, func(back, panel ui.Element) {
		back.Background(ui.RGBA(0, 0, 0, 0.45))
		if topPad > 0 {
			back.Padding(topPad, 0, 16, 0)
		}
		panel.Width(panelW).Height(panelH).Radius(16).Clip().Background(pal.popover).
			Border(1, pal.popoverBd).Shadow(0, 10, 30, -6, pal.cardShadow).Label(tl("全局搜索"))
		dlgTheme := *c.Theme()
		dlgTheme.Background = pal.popover
		ui.Themed(c, &dlgTheme).Grow(1).Background(ui.Transparent).Children(func() {
			ui.Column(c.Key("global-search-card")).Grow(1).Children(func() {
				// Search header row
				ui.Row(c.Key("gs-header")).Padding(14, 16, 12, 16).Gap(10).AlignItems(ui.Center).Children(func() {
					ui.Icon(c, iconSearch).Size(16, 16).TextColor(pal.accent)
					submitted := false
					ui.Row(c.Key("gs-input-wrap")).Grow(1).MinWidth(0).Height(34).PaddingX(10).Radius(9).
						AlignItems(ui.Center).Background(pal.searchTint).
						Border(1, onOff(c.Focused(a.globalSearch.inputBox), pal.focusBorder, pal.searchBorder)).Children(func() {
						in := ui.TextInputBase(c.Key("gs-input"), &a.globalSearch.draft).Bind(&a.globalSearch.inputBox).
							Grow(1).MinWidth(0).FontSize(13.5).
							Placeholder(tl("全局搜片 / 搜视频 / 搜歌，直接展示各平台可播放结果…")).Label(tl("全局搜索"))
						submitted = in.Submitted()
					})
					btnLbl := onOff(a.globalSearch.busy, "搜索中…", "搜全网")
					if (ui.Button(c.Key("gs-go"), tl(btnLbl)).Clicked() || submitted) && strings.TrimSpace(a.globalSearch.draft) != "" {
						a.runGlobalSearch(a.globalSearch.draft)
					}
					if iconButton(c.Key("gs-close"), iconClose, 13, pal.muted, "关闭 (Esc)").Clicked() {
						a.globalSearch.open = false
						a.redraw()
					}
				})

				// Body scroll list
				ui.Box(c).Height(1).Background(pal.hairline)
				ui.Scroll(c.Key("gs-scroll")).Grow(1).MinHeight(120).Children(func() {
					ui.Column(c.Key("gs-body")).Padding(12, 16, 16, 16).Gap(8).Children(func() {
						if strings.TrimSpace(a.globalSearch.query) != "" {
							// Count hits per platform for filter pills
							platOrder := []string{"TVbox", "Bilibili", "腾讯视频", "爱奇艺", "芒果TV", "YouTube", "Music"}
							counts := make(map[string]int, len(platOrder))
							for _, h := range a.globalSearch.hits {
								counts[h.Platform]++
							}

							header := fmt.Sprintf("全网搜索「%s」", a.globalSearch.query)
							if a.globalSearch.busy {
								header += fmt.Sprintf(" · 正在并发检索（已返回 %d 条，剩余 %d 个平台）…", len(a.globalSearch.hits), a.globalSearch.pending)
							} else {
								header += fmt.Sprintf(" · 共 %d 条可播结果", len(a.globalSearch.hits))
							}
							ui.Text(c, header).FontSize(11.5).FontWeight(600).TextColor(pal.muted).Padding(0, 0, 2, 0)

							if len(a.globalSearch.hits) > 0 {
								ui.Row(c.Key("gs-filter-bar")).Wrap().Gap(6).Padding(0, 0, 4, 0).Children(func() {
									renderTab := func(id, label string) {
										on := a.globalSearch.activeFilter == id
										chip := ui.ButtonBase(c.Key("gs-flt-"+id)).Height(24).PaddingX(10).Radius(12).
											Center().FocusRing(false).Cursor(ui.CursorPointer).Label(label)
										if on {
											chip.Background(pal.accent.Alpha(0.16)).Border(1, pal.accent.Alpha(0.55))
										} else if chip.Hovered() {
											chip.Background(pal.hover).Border(1, pal.hairline)
										} else {
											chip.Background(pal.raised).Border(1, pal.hairline)
										}
										chip.Children(func() {
											ui.Text(c, label).FontSize(11.5).FontWeight(onOff(on, 600, 400)).
												TextColor(onOff(on, pal.accent, pal.muted)).SingleLine()
										})
										if chip.Clicked() {
											a.globalSearch.activeFilter = id
											a.redraw()
										}
									}
									renderTab("", fmt.Sprintf("全部 (%d)", len(a.globalSearch.hits)))
									for _, pl := range platOrder {
										if n := counts[pl]; n > 0 {
											renderTab(pl, fmt.Sprintf("%s (%d)", pl, n))
										}
									}
								})
							}

							shown := 0
							for i, h := range a.globalSearch.hits {
								if a.globalSearch.activeFilter != "" && h.Platform != a.globalSearch.activeFilter {
									continue
								}
								hit := h
								a.renderGlobalSearchRow(c, fmt.Sprintf("gs-hit-%d", i), hit)
								shown++
							}
							if shown == 0 && !a.globalSearch.busy {
								ui.Text(c, tl("未在各平台检索到匹配内容，可以换个关键词再试")).
									FontSize(12.5).TextColor(pal.muted).Padding(16, 0, 16, 0)
							}
						} else {
							recent := a.collectUnifiedHistory()
							if len(recent) > 0 {
								ui.Text(c, tl("最近观看 · 跨平台一键续播")).FontSize(11.5).FontWeight(600).TextColor(pal.muted).Padding(0, 0, 4, 0)
								for i, h := range recent {
									hit := h
									a.renderGlobalSearchRow(c, fmt.Sprintf("gs-hist-%d", i), hit)
								}
							} else {
								ui.Text(c, tl("输入剧名、视频名或歌名按回车，直接在此展示全网各平台可播放结果")).
									FontSize(12.5).TextColor(pal.muted).Padding(8, 0, 8, 0)
							}

							ui.Text(c, tl("快速切换平台")).FontSize(11.5).FontWeight(600).TextColor(pal.muted).Padding(8, 0, 4, 0)
							ui.Row(c.Key("gs-quick-modes")).Wrap().Gap(6).Children(func() {
								for _, m := range a.modes.shown() {
									target := m
									on := a.mode == target
									chip := ui.ButtonBase(c.Key("gs-mode-"+target.String())).Height(28).PaddingX(11).Radius(14).
										Center().FocusRing(false).Cursor(ui.CursorPointer).Label(modeTitle(target))
									if on {
										chip.Background(pal.accent.Alpha(0.16)).Border(1, pal.accent.Alpha(0.55))
									} else if chip.Hovered() {
										chip.Background(pal.hover).Border(1, pal.hairline)
									} else {
										chip.Background(pal.raised).Border(1, pal.hairline)
									}
									chip.Children(func() {
										ui.Text(c, modeTitle(target)).FontSize(12).FontWeight(onOff(on, 600, 400)).
											TextColor(onOff(on, pal.accent, pal.strong)).SingleLine()
									})
									if chip.Clicked() {
										a.globalSearch.open = false
										a.switchMode(target)
									}
								}
							})
						}
					})
				})

				// Footer hint
				ui.Box(c).Height(1).Background(pal.hairline)
				ui.Row(c.Key("gs-footer")).Padding(8, 16, 10, 16).
					Justify(ui.SpaceBetween).AlignItems(ui.Center).Children(func() {
					ui.Text(c, tl("快捷键 Ctrl+K 随时唤起 · Esc 关闭")).FontSize(11).TextColor(pal.muted)
					ui.Text(c, tl("点击任意条目直接播放，无需二次搜索")).FontSize(11).TextColor(pal.muted)
				})
			})
		})
	})
}

func (a *app) renderGlobalSearchRow(c *ui.Context, key string, hit globalSearchHit) {
	row := ui.ButtonBase(c.Key(key)).Row().AlignItems(ui.Center).Gap(10).
		Padding(9, 12, 9, 12).Radius(10).FocusRing(false).Cursor(ui.CursorPointer).Label(hit.Title)
	if row.Hovered() {
		row.Background(pal.hover)
	} else {
		row.Background(pal.raised.Alpha(0.55))
	}
	row.Children(func() {
		acc := ui.Hex(hit.AccentHex)
		ui.Box(c).Height(22).PaddingX(8).Radius(6).Center().Background(acc.Alpha(0.14)).Children(func() {
			ui.Text(c, hit.Platform).FontSize(11).FontWeight(600).TextColor(acc).SingleLine()
		})
		ui.Column(c).Grow(1).MinWidth(0).Gap(2).Children(func() {
			ui.Text(c, hit.Title).FontSize(13).FontWeight(600).TextColor(pal.strong).SingleLine()
			if strings.TrimSpace(hit.Subtitle) != "" {
				ui.Text(c, hit.Subtitle).FontSize(11.5).TextColor(pal.muted).SingleLine()
			}
		})
		ui.Text(c, tl("立即播放")).FontSize(11.5).TextColor(pal.accent).SingleLine()
	})
	if row.Clicked() {
		a.openGlobalSearchHit(hit)
	}
}
