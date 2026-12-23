package com.versa.mobile.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.versa.mobile.core.Aspect
import com.versa.mobile.core.ChannelKind
import com.versa.mobile.core.ChannelTab
import com.versa.mobile.core.FeedPage
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import com.versa.mobile.core.ModeInfo
import com.versa.mobile.core.Shelf
import com.versa.mobile.player.ShortFeedPlayerContent
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import com.versa.mobile.ui.theme.accentOf

/**
 * Platform-authentic homepage:
 * - Top-left icon ALWAYS opens PlatformPickerSheet to switch platforms.
 * - Each platform adopts its native mobile app header, tabs, and feed card style:
 *   * TVbox & Bilibili: Bilibili search pill header + pink/accent underline tabs + 2-col/3-col cards
 *   * Douyin / TikTok / Hongguo: Minimal centered channel tabs + 2-col immersive vertical discovery cards
 *   * YouTube: Brand wordmark + Cast/Search icons + rounded-rect chips + 1-col full-width 16:9 feed cards
 *   * Fanqie: Bookstore search bar + 1-col horizontal book cards (cover + synopsis + gold score)
 *   * Ximalaya: Square 1:1 rounded podcast album covers
 *   * Live / Renren: Native live-room & cinema-poster feeds
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(vm: MobileViewModel) {
    val mode = vm.mode
    val info = vm.modeInfo()
    val accent = LocalAccent.current
    val isDouyinTikTok = mode == Mode.DOUYIN || mode == Mode.TIKTOK
    val channelsReady = (vm.channels as? Load.Ready)?.value.orEmpty()

    // Native Douyin / TikTok homepage: immediate full-screen immersive vertical swipeable video player
    // with transparent floating top tabs (推荐 / 关注 / 直播) overlaid on the video!
    if (isDouyinTikTok) {
        DouyinTikTokImmersiveHome(vm, channelsReady)
        return
    }

    Column(Modifier.fillMaxSize()) {
        // Platform-tailored Top Header (Top-left logo ALWAYS switches platforms!)
        when {
            mode == Mode.YOUTUBE -> YouTubeTopHeader(vm)
            else -> BilibiliStyleTopHeader(vm, info)
        }

        // Update notice pill when a newer GitHub APK is ready
        val foundUpdate = (vm.update as? UpdateUi.Found)?.update
        if (foundUpdate != null) {
            Surface(
                onClick = { vm.openSettingsSubPage(SettingsSubPage.UPDATE) },
                shape = RoundedCornerShape(10.dp),
                color = VersaColors.systemBlue.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 5.dp)
                    .border(0.5.dp, VersaColors.systemBlue.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "发现新版本 v${foundUpdate.latest} · 点击一键更新",
                        style = MaterialTheme.typography.labelMedium,
                        color = VersaColors.systemBlue,
                        modifier = Modifier.weight(1f),
                    )
                    Text("更新 ›", style = MaterialTheme.typography.labelMedium, color = VersaColors.systemBlue)
                }
            }
        }

        // Subtle auto-import progress banner on TVbox
        if (vm.batchImport.running && mode == Mode.TVBOX) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = accent.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    "正在自动导入片源 (${vm.batchImport.done}/${vm.batchImport.total}) · ${vm.batchImport.currentName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        when (val ch = vm.channels) {
            Load.Loading -> LoadingView("正在加载 ${info.label}…")
            is Load.Failed -> ErrorView(vm, ch.error) { vm.selectMode(mode) }
            is Load.Ready -> {
                if (ch.value.isEmpty()) {
                    StatusView("该平台暂无可用频道")
                } else {
                    PlatformChannelBar(
                        mode = mode,
                        tabs = ch.value,
                        selectedId = vm.channelId,
                        onSelect = { vm.selectChannel(it) },
                    )
                    val activeTab = vm.currentChannel() ?: ch.value.first()
                    val feedKey = vm.feedKey(mode, activeTab.id)
                    val isRefreshing = vm.feeds[feedKey]?.load is Load.Loading && activeTab.kind != ChannelKind.SOURCES
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = vm::reloadFeed,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        when {
                            activeTab.kind == ChannelKind.SOURCES -> TvboxSourcesPane(vm)
                            activeTab.kind == ChannelKind.DISK -> TvboxDiskPane(vm)
                            activeTab.kind == ChannelKind.LIVE && mode == Mode.TVBOX -> TvboxLiveGroupsPane(vm)
                            else -> FeedPane(vm, activeTab)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Authentic native Douyin / TikTok homepage:
 * - Non-live tabs render an immediate edge-to-edge vertical swipeable short-video feed
 *   right inside the Browse tab with transparent floating top tabs & search icon.
 * - Live tab renders a sleek dark 2-column live-room grid.
 * - Leaving the Browse tab or switching platforms pauses inline playback cleanly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DouyinTikTokImmersiveHome(vm: MobileViewModel, channelsReady: List<ChannelTab>) {
    val mode = vm.mode
    val info = vm.modeInfo()

    DisposableEffect(mode) {
        onDispose { vm.pauseInlineShortFeed() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val ch = vm.channels) {
            Load.Loading -> {
                LoadingView("正在加载 ${info.label}…")
                ImmersiveDouyinTopBar(vm, emptyList())
            }
            is Load.Failed -> {
                ErrorView(vm, ch.error) { vm.selectMode(mode) }
                ImmersiveDouyinTopBar(vm, emptyList())
            }
            is Load.Ready -> {
                if (ch.value.isEmpty()) {
                    StatusView("该平台暂无可用频道")
                    ImmersiveDouyinTopBar(vm, emptyList())
                } else {
                    val activeTab = vm.currentChannel() ?: ch.value.first()
                    val feedKey = vm.feedKey(mode, activeTab.id)
                    val feedState = vm.feeds[feedKey]

                    if (activeTab.kind == ChannelKind.LIVE) {
                        Column(Modifier.fillMaxSize().background(Color(0xFF0E0E12))) {
                            ImmersiveDouyinTopBar(vm, ch.value)
                            PullToRefreshBox(
                                isRefreshing = feedState?.load is Load.Loading,
                                onRefresh = vm::reloadFeed,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            ) {
                                FeedPane(vm, activeTab)
                            }
                        }
                    } else {
                        when (val load = feedState?.load) {
                            null, Load.Loading -> {
                                LoadingView("正在刷 ${info.label} 推荐…")
                                ImmersiveDouyinTopBar(vm, ch.value)
                            }
                            is Load.Failed -> {
                                ErrorView(vm, load.error, retry = vm::reloadFeed)
                                ImmersiveDouyinTopBar(vm, ch.value)
                            }
                            is Load.Ready -> {
                                val items = load.value.items.ifEmpty { load.value.shelves.flatMap { it.items } }
                                if (items.isEmpty()) {
                                    StatusView("暂无推荐视频，下拉或点击重试", actionLabel = "刷新", onAction = vm::reloadFeed)
                                    ImmersiveDouyinTopBar(vm, ch.value)
                                } else {
                                    LaunchedEffect(feedKey, items.size) {
                                        vm.ensureInlineShortFeed(items, feedKey)
                                    }
                                    ShortFeedPlayerContent(
                                        vm = vm,
                                        embedded = true,
                                        topOverlay = { ImmersiveDouyinTopBar(vm, ch.value) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Floating transparent Douyin / TikTok top navigation bar overlaid directly on the full-screen video. */
@Composable
private fun ImmersiveDouyinTopBar(vm: MobileViewModel, tabs: List<ChannelTab>) {
    val shadow = remember { Shadow(Color(0xB3000000), Offset(0f, 1.5f), 4f) }
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PlatformSwitchCornerChip(vm, showLabel = false)
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = 6.dp),
        ) {
            items(tabs, key = { it.id }) { tab ->
                val selected = tab.id == vm.channelId
                Column(
                    modifier = Modifier.clickable { vm.selectChannel(tab) }.padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = tab.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = if (selected) 17.sp else 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            shadow = shadow,
                        ),
                        color = if (selected) Color.White else Color(0xB3FFFFFF),
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .width(if (selected) 24.dp else 0.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) Color.White else Color.Transparent),
                    )
                }
            }
        }
        CupertinoCircleButton(
            icon = Icons.Outlined.Search,
            contentDescription = "搜索",
            tint = Color.White,
            containerColor = Color(0x33000000),
            size = 34.dp,
            onClick = { vm.openSearch() },
        )
    }
}

/** Bilibili / Hongguo Theater style top bar (used by TVbox, Bilibili, Hongguo, Live, Renren, Ximalaya, Fanqie). */
@Composable
private fun BilibiliStyleTopHeader(vm: MobileViewModel, info: ModeInfo) {
    val accent = LocalAccent.current
    val hint = when (vm.mode) {
        Mode.TVBOX -> "搜索 TVbox 全源电影、电视剧、动漫…"
        Mode.BILI -> "搜索哔哩哔哩视频、番剧、UP主…"
        Mode.HONGGUO -> "搜热播短剧、男频、女频、漫剧…"
        Mode.FANQIE -> "搜索小说书名、作者、主角…"
        Mode.XIMALAYA -> "搜索有声书、相声、播客…"
        Mode.LIVE -> "搜索主播、直播间…"
        else -> "搜索 ${info.label} 热门内容…"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .appleFrostedGlass(RectangleShape)
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlatformSwitchCornerChip(vm, showLabel = false)
        Row(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(VersaColors.surfaceHigh)
                .clickable { vm.openSearch() }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = VersaColors.textDim, modifier = Modifier.size(17.dp))
            Text(hint, style = MaterialTheme.typography.bodySmall, color = VersaColors.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CupertinoCircleButton(
            icon = if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
            contentDescription = "投屏到电视",
            tint = if (vm.cast.active) accent else VersaColors.text,
            containerColor = if (vm.cast.active) accent.copy(alpha = 0.2f) else VersaColors.surfaceHigh,
            size = 34.dp,
            onClick = { if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker() },
        )
    }
}

/** YouTube native top bar: Left platform logo + bold YouTube wordmark, Right Cast + Search icons. */
@Composable
private fun YouTubeTopHeader(vm: MobileViewModel) {
    val accent = LocalAccent.current
    Row(
        Modifier
            .fillMaxWidth()
            .appleFrostedGlass(RectangleShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PlatformSwitchCornerChip(vm, showLabel = true)
        Spacer(Modifier.weight(1f))
        CupertinoCircleButton(
            icon = if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
            contentDescription = "投屏",
            tint = if (vm.cast.active) accent else VersaColors.text,
            containerColor = Color.Transparent,
            size = 36.dp,
            onClick = { if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker() },
        )
        CupertinoCircleButton(
            icon = Icons.Outlined.Search,
            contentDescription = "搜索",
            tint = VersaColors.text,
            containerColor = Color.Transparent,
            size = 36.dp,
            onClick = { vm.openSearch() },
        )
    }
}

/** Platform-native channel tab strip: Bilibili underline tabs vs YouTube rounded-rect chips. */
@Composable
private fun PlatformChannelBar(
    mode: Mode,
    tabs: List<ChannelTab>,
    selectedId: String?,
    onSelect: (ChannelTab) -> Unit,
) {
    val accent = LocalAccent.current
    val useUnderline = mode == Mode.TVBOX || mode == Mode.BILI || mode == Mode.HONGGUO || mode == Mode.FANQIE || mode == Mode.XIMALAYA
    if (useUnderline) {
        Column(Modifier.fillMaxWidth().background(VersaColors.surface)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val selected = tab.id == selectedId
                    Column(
                        modifier = Modifier
                            .clickable { onSelect(tab) }
                            .padding(top = 8.dp, bottom = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = tab.title,
                            style = if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) accent else VersaColors.textDim,
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(
                            Modifier
                                .width(if (selected) 20.dp else 0.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (selected) accent else Color.Transparent),
                        )
                    }
                }
            }
            CupertinoHairline()
        }
    } else {
        // YouTube / Live / Renren rounded-rectangle chip strip
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().background(VersaColors.surface),
        ) {
            items(tabs, key = { it.id }) { tab ->
                val selected = tab.id == selectedId
                val chipShape = if (mode == Mode.YOUTUBE) RoundedCornerShape(8.dp) else RoundedCornerShape(16.dp)
                val bg = when {
                    selected && mode == Mode.YOUTUBE -> VersaColors.text
                    selected -> accent.copy(alpha = 0.2f)
                    else -> VersaColors.surfaceHigh
                }
                val fg = when {
                    selected && mode == Mode.YOUTUBE -> VersaColors.ground
                    selected -> accent
                    else -> VersaColors.textDim
                }
                Surface(onClick = { onSelect(tab) }, shape = chipShape, color = bg) {
                    Text(
                        text = tab.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                        color = fg,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        CupertinoHairline()
    }
}

@Composable
private fun FeedPane(vm: MobileViewModel, tab: ChannelTab) {
    val key = vm.feedKey(vm.mode, tab.id)
    val state = vm.feeds[key] ?: return LoadingView()
    when (val load = state.load) {
        Load.Loading -> LoadingView()
        is Load.Failed -> ErrorView(vm, load.error, retry = vm::reloadFeed)
        is Load.Ready -> {
            val page = load.value
            val asGrid = tab.kind == ChannelKind.GRID || tab.kind == ChannelKind.SHORT_FEED ||
                tab.kind == ChannelKind.LIVE || page.shelves.isEmpty()
            if (asGrid) GridFeed(vm, key, tab, page, state) else ShelvesFeed(vm, key, page)
        }
    }
}

@Composable
private fun ShelvesFeed(vm: MobileViewModel, key: String, page: FeedPage) {
    val continueRow = vm.history.valueOrNull?.filter { it.source == vm.mode && it.progressSec > 0 }.orEmpty()
    val shelves = buildList {
        // Requirement: Do not show "继续观看" shelf on Renren or TVbox homepages (filter both local and server shelves).
        val hideContinue = vm.mode == Mode.TVBOX || vm.mode == Mode.RENREN
        if (!vm.mode.vertical && !hideContinue && continueRow.isNotEmpty()) {
            add(Shelf("continue", "继续观看", Aspect.LANDSCAPE, continueRow.take(15)))
        }
        addAll(
            page.shelves.filter { sh ->
                sh.items.isNotEmpty() &&
                    !(hideContinue && (sh.id.equals("history", ignoreCase = true) || sh.id.equals("continue", ignoreCase = true) || sh.title.contains("继续观看")))
            },
        )
        if (page.items.isNotEmpty()) add(Shelf("all", "猜你喜欢", page.items.first().aspect, page.items))
    }
    if (shelves.isEmpty()) {
        StatusView("这里还没有内容")
        return
    }
    val localFavEnabled = isLoginFreeMode(vm.mode)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        page.hero?.let { hero ->
            item("hero") {
                HeroBannerCard(hero) { vm.openCard(hero, listOf(hero)) }
            }
        }
        items(shelves, key = { it.id }) { shelf ->
            val aspect = if (vm.mode.vertical && shelf.aspect == Aspect.LANDSCAPE) Aspect.VERTICAL else shelf.aspect
            val cardW = when {
                vm.mode == Mode.XIMALAYA -> 112.dp
                aspect == Aspect.LANDSCAPE -> 196.dp
                else -> 112.dp
            }
            Column {
                SectionHeader(shelf.title)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(shelf.items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { idx, card ->
                        when (vm.mode) {
                            Mode.XIMALAYA -> XimalayaAlbumCard(
                                card = card,
                                width = cardW,
                                onClick = { vm.openCard(card, shelf.items, if (shelf.id == "all") key else null) },
                            )
                            Mode.FANQIE -> FanqieShelfBookCard(
                                card = card,
                                rank = if (shelf.title.contains("榜") || shelf.title.contains("热")) idx + 1 else 0,
                                width = 104.dp,
                                onClick = { vm.openCard(card, shelf.items, if (shelf.id == "all") key else null) },
                            )
                            else -> MediaPosterCard(
                                card = card,
                                aspect = aspect,
                                width = cardW,
                                onClick = { vm.openCard(card, shelf.items, if (shelf.id == "all") key else null) },
                                onLongClick = if (localFavEnabled) ({ vm.toggleLocalFavorite(card) }) else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBannerCard(card: MediaCard, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .aspectRatio(2.0f)
            .clip(RoundedCornerShape(12.dp))
            .background(VersaColors.surfaceCard)
            .clickable(onClick = onClick),
    ) {
        CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(BottomScrim))
        if (card.badge.isNotEmpty()) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .background(accent.copy(alpha = 0.9f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.5.dp),
            ) {
                Text(card.badge, style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(card.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOf(card.score.takeIf { it.isNotEmpty() }?.let { "★ $it" }, card.author, card.subtitle)
                    .filter { !it.isNullOrEmpty() }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), color = accent) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text("播放", style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
            }
        }
    }
}

internal fun phoneGridColumns(width: Dp, aspect: Aspect): Int {
    val landscape = aspect == Aspect.LANDSCAPE
    return when {
        width >= 760.dp -> if (landscape) 4 else 6
        width >= 540.dp -> if (landscape) 3 else 4
        else -> if (landscape) 2 else 3
    }
}

internal fun nearGridEnd(lastVisible: Int?, total: Int, columns: Int): Boolean =
    lastVisible != null && total > 0 && lastVisible >= total - columns * 2

@Composable
private fun GridFeed(vm: MobileViewModel, key: String, tab: ChannelTab, page: FeedPage, state: FeedState) {
    val items = page.items.ifEmpty { page.shelves.flatMap { it.items } }
    val aspect = when {
        vm.mode.vertical -> Aspect.VERTICAL
        items.isNotEmpty() -> items.first().aspect
        else -> Aspect.LANDSCAPE
    }
    val mode = vm.mode
    val accent = LocalAccent.current
    val localFavEnabled = isLoginFreeMode(mode)

    Column(Modifier.fillMaxSize()) {
        if (page.filters.isNotEmpty()) {
            Column(Modifier.padding(top = 6.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                page.filters.forEach { group ->
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(group.options, key = { it.value }) { opt ->
                            val selected = (state.filter[group.key] ?: group.options.first().value) == opt.value
                            Surface(
                                onClick = { vm.setFilter(group.key, opt.value) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) accent.copy(alpha = 0.2f) else VersaColors.surfaceCard,
                            ) {
                                Text(
                                    opt.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) accent else VersaColors.textDim,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (page.hasMore && items.size < 6) {
            LaunchedEffect(key, page.nextCursor) { vm.loadMore(mode, tab.id) }
        }
        if (items.isEmpty()) {
            if (mode == Mode.FANQIE && tab.id == "shelf" && !vm.isSignedIn(Mode.FANQIE)) {
                StatusView(
                    message = "书架还是空的。登录番茄小说账号可同步云端书架与阅读进度。",
                    actionLabel = "网页登录番茄",
                    onAction = { vm.startLogin(Mode.FANQIE, preferWeb = true) },
                    secondLabel = "桌面伴侣同步",
                    onSecond = { vm.companionSheetOpen = true },
                )
            } else {
                StatusView("这里还没有内容")
            }
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val singleColYouTube = mode == Mode.YOUTUBE && maxWidth < 600.dp
            val singleColFanqie = mode == Mode.FANQIE && maxWidth < 600.dp
            val twoColDouyin = (mode == Mode.DOUYIN || mode == Mode.TIKTOK) && maxWidth < 600.dp
            val threeColHongguo = mode == Mode.HONGGUO && maxWidth < 600.dp
            val threeColXimalaya = mode == Mode.XIMALAYA && maxWidth < 600.dp
            val columns = when {
                singleColYouTube || singleColFanqie -> 1
                twoColDouyin -> 2
                threeColHongguo || threeColXimalaya -> 3
                else -> phoneGridColumns(maxWidth, aspect)
            }
            val grid = rememberLazyGridState()
            if (page.hasMore) {
                LaunchedEffect(grid, key, page.nextCursor, columns, items.size) {
                    snapshotFlow {
                        val layout = grid.layoutInfo
                        layout.totalItemsCount == items.size &&
                            nearGridEnd(layout.visibleItemsInfo.lastOrNull()?.index, items.size, columns)
                    }.collect { nearEnd ->
                        if (nearEnd) vm.loadMore(mode, tab.id)
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = if (singleColYouTube) 0.dp else 10.dp,
                    end = if (singleColYouTube) 0.dp else 10.dp,
                    top = 8.dp,
                    bottom = 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (singleColYouTube) 0.dp else 9.dp),
                verticalArrangement = Arrangement.spacedBy(if (singleColYouTube) 14.dp else 11.dp),
            ) {
                itemsIndexed(
                    items = items,
                    key = { i, c -> "${c.source.id}:${c.id}:$i" },
                    contentType = { _, _ -> mode.id },
                ) { _, card ->
                    when {
                        singleColYouTube -> YouTubeFeedCard(card) { vm.openCard(card, items, key) }
                        singleColFanqie -> FanqieBookRowCard(card) { vm.openCard(card, items, key) }
                        threeColHongguo -> HongguoDramaCard(card) { vm.openCard(card, items, key) }
                        twoColDouyin -> DouyinVerticalCard(card) { vm.openCard(card, items, key) }
                        mode == Mode.XIMALAYA -> XimalayaAlbumCard(card) { vm.openCard(card, items, key) }
                        else -> MediaPosterCard(
                            card = card,
                            aspect = aspect,
                            onClick = { vm.openCard(card, items, key) },
                            onLongClick = if (localFavEnabled) ({ vm.toggleLocalFavorite(card) }) else null,
                        )
                    }
                }
            }
        }
    }
}

/** Authentic YouTube 1-column full-width 16:9 card with channel avatar and metadata. */
@Composable
private fun YouTubeFeedCard(card: MediaCard, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(VersaColors.ground),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(VersaColors.surfaceCard)) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            if (card.isLive) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(VersaColors.danger, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("LIVE", style = MaterialTheme.typography.labelSmall, color = Color.White, fontWeight = FontWeight.Bold)
                }
            } else if (card.durationSec > 0) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(formatTime(card.durationSec.toLong()), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(VersaColors.surfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    card.author.ifBlank { "Y" }.take(1).uppercase(),
                    style = MaterialTheme.typography.titleSmall,
                    color = VersaColors.text,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    card.title.ifBlank { "未命名" },
                    style = MaterialTheme.typography.titleMedium,
                    color = VersaColors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOf(card.author, card.subtitle, card.badge).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Douyin / TikTok native 2-column immersive card: tall 9:14 cover + circular author badge & bottom scrim. */
@Composable
private fun DouyinVerticalCard(card: MediaCard, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 14f)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF121216))
            .clickable(onClick = onClick),
    ) {
        CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(BottomScrim))
        if (card.badge.isNotEmpty() || card.isLive) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .background(if (card.isLive) Color(0xFFFE2C55) else Color(0x99000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(if (card.isLive) "● 直播中" else card.badge, style = MaterialTheme.typography.labelSmall, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                card.title.ifBlank { "未命名" },
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (card.author.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Color(0x55FFFFFF)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(card.author.take(1), style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
                Text(
                    card.author.ifBlank { card.subtitle },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xDDFFFFFF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (card.durationSec > 0 && !card.isLive) {
                    Text(formatTime(card.durationSec.toLong()), style = MaterialTheme.typography.labelSmall, color = Color(0xBBFFFFFF))
                }
            }
        }
    }
}

/** Hongguo Short Drama native Theater 3-column poster card: crisp 3:4.2 poster + coral hot tag + episode count + title below. */
@Composable
private fun HongguoDramaCard(card: MediaCard, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4.2f)
                .clip(RoundedCornerShape(8.dp))
                .background(VersaColors.surfaceHigh),
        ) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(34.dp).background(CardBottomScrim))
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .background(Color(0xEBFF3B30), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
            ) {
                Text(
                    card.badge.ifBlank { "免费" },
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = when {
                    card.score.isNotEmpty() -> "★ ${card.score}"
                    card.totalEpisodes > 0 -> "全${card.totalEpisodes}集"
                    else -> "热播"
                },
                fontSize = 10.sp,
                lineHeight = 12.sp,
                color = if (card.score.isNotEmpty()) VersaColors.gold else Color.White,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 5.dp, vertical = 4.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                card.title.ifBlank { "未命名短剧" },
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = VersaColors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOf(card.subtitle, card.author).firstOrNull { it.isNotBlank() }.orEmpty()
            if (sub.isNotEmpty()) {
                Text(
                    sub,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = VersaColors.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Fanqie Novel native bookstore horizontal card (left 3:4 book cover + bold title, warm gold score, synopsis, tags & 阅读 pill). */
@Composable
private fun FanqieBookRowCard(card: MediaCard, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(VersaColors.surfaceCard)
            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 76.dp, height = 102.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(VersaColors.surfaceHigh),
        ) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            if (card.badge.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .background(Color(0xDDFF5A36), RoundedCornerShape(bottomEnd = 6.dp))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp),
                ) {
                    Text(card.badge, fontSize = 9.sp, lineHeight = 11.sp, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    card.title.ifBlank { "未命名" },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = VersaColors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (card.score.isNotEmpty()) {
                    Text(
                        "${card.score}分",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFFFF7A00),
                    )
                }
            }
            if (card.subtitle.isNotEmpty()) {
                Text(
                    card.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = VersaColors.textDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    card.author.ifBlank { "免费小说" },
                    style = MaterialTheme.typography.labelSmall,
                    color = VersaColors.textFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 2.5.dp),
                ) {
                    Text("免费读 ›", fontSize = 10.sp, lineHeight = 12.sp, color = accent, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Fanqie Novel native vertical bookstore shelf card with optional TOP 1/2/3 rank badge and warm gold score. */
@Composable
private fun FanqieShelfBookCard(card: MediaCard, rank: Int = 0, width: Dp = 104.dp, onClick: () -> Unit) {
    Column(
        Modifier
            .width(width)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(8.dp))
                .background(VersaColors.surfaceHigh),
        ) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            if (rank in 1..3) {
                val badgeBg = when (rank) {
                    1 -> Color(0xFFE63946)
                    2 -> Color(0xFFFF7A00)
                    else -> Color(0xFFD99B26)
                }
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .background(badgeBg, RoundedCornerShape(bottomEnd = 6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("TOP $rank", fontSize = 9.sp, lineHeight = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
            if (card.score.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(Color(0xB8000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text("${card.score}分", fontSize = 9.sp, lineHeight = 11.sp, color = Color(0xFFFFB703), fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(
            card.title.ifBlank { "未命名" },
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = VersaColors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = card.badge.ifBlank { card.author }
        if (sub.isNotEmpty()) {
            Text(sub, fontSize = 10.sp, lineHeight = 12.sp, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Ximalaya native square 1:1 audio/podcast album card with headphone count pill and circular play badge. */
@Composable
private fun XimalayaAlbumCard(card: MediaCard, width: Dp? = null, onClick: () -> Unit) {
    val mod = if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()
    Column(mod.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(VersaColors.surfaceCard),
        ) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp).background(CardBottomScrim))
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = 5.dp, end = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Outlined.Headphones, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
                Text(
                    card.badge.ifBlank { if (card.totalEpisodes > 0) "${card.totalEpisodes}集" else "有声书" },
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Signature native Ximalaya translucent play circle on bottom-right of album cover
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color(0xCCFFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = Color(0xFFF86442), modifier = Modifier.size(15.dp))
            }
        }
        Text(
            card.title.ifBlank { "未命名" },
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = VersaColors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = card.author.ifBlank { card.subtitle }
        if (sub.isNotEmpty()) {
            Text(sub, fontSize = 10.sp, lineHeight = 12.sp, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun modeBadgeText(info: ModeInfo): String = when {
    !info.ready -> "未就绪"
    info.needsProxy -> "需代理"
    info.signedIn -> "已登录"
    info.needsLogin -> "需登录"
    else -> "免登录"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformPickerSheet(vm: MobileViewModel) {
    if (!vm.modePickerOpen) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val groups = ModeGroup.visibleGroups(vm.hiddenModes)
    ModalBottomSheet(
        onDismissRequest = { vm.modePickerOpen = false },
        sheetState = sheetState,
        containerColor = VersaColors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("切换平台", style = MaterialTheme.typography.headlineSmall, color = VersaColors.text)
            groups.forEach { group ->
                val visible = group.visibleModes(vm.hiddenModes)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        group.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = VersaColors.textDim,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    visible.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { m ->
                                val info = vm.modeInfo(m)
                                val accent = accentOf(m, info)
                                val active = vm.mode == m
                                Surface(
                                    onClick = { vm.chooseMode(m) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) accent.copy(alpha = 0.16f) else VersaColors.surfaceCard,
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            width = if (active) 1.dp else 0.5.dp,
                                            color = if (active) accent.copy(alpha = 0.85f) else VersaColors.glassBorder,
                                            shape = RoundedCornerShape(12.dp),
                                        ),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 11.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Image(
                                            painterResource(m.icon),
                                            contentDescription = null,
                                            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)),
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                info.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = VersaColors.text,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                modeBadgeText(info),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (info.signedIn) VersaColors.ok else VersaColors.textFaint,
                                            )
                                        }
                                        if (active) {
                                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
