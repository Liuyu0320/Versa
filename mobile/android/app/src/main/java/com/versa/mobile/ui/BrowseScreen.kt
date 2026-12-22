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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.CheckCircle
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Aspect
import com.versa.mobile.core.ChannelKind
import com.versa.mobile.core.ChannelTab
import com.versa.mobile.core.FeedPage
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import com.versa.mobile.core.ModeInfo
import com.versa.mobile.core.Shelf
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import com.versa.mobile.ui.theme.accentOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(vm: MobileViewModel) {
    val info = vm.modeInfo()
    val visibleModes = ModeGroup.visibleModes(vm.hiddenModes)
    val accent = LocalAccent.current

    Column(Modifier.fillMaxSize()) {
        // Row 1: Bilibili / Tencent Video top bar (Brand icon + Search pill + Cast + All Platforms)
        Row(
            Modifier
                .fillMaxWidth()
                .background(VersaColors.surface)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(
                painterResource(vm.mode.icon),
                contentDescription = info.label,
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { vm.modePickerOpen = true },
            )
            // Integrated search pill bar (tapping opens Search directly)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(VersaColors.surfaceHigh)
                    .clickable { vm.selectTab(HomeTab.SEARCH) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = VersaColors.textDim, modifier = Modifier.size(17.dp))
                Text(
                    text = "搜索 ${info.label}、全网影视、番剧、直播…",
                    style = MaterialTheme.typography.bodySmall,
                    color = VersaColors.textFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CupertinoCircleButton(
                icon = if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                contentDescription = "投屏到电视",
                tint = if (vm.cast.active) accent else VersaColors.text,
                containerColor = if (vm.cast.active) accent.copy(alpha = 0.2f) else VersaColors.surfaceHigh,
                size = 34.dp,
                onClick = {
                    if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker()
                },
            )
            CupertinoCircleButton(
                icon = Icons.Outlined.Apps,
                contentDescription = "全部平台",
                tint = VersaColors.textDim,
                size = 34.dp,
                onClick = { vm.modePickerOpen = true },
            )
        }

        // Row 2: Direct scrollable platform switcher tabs (1-tap switch between TVBox/B站/抖音/红果/直播...)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(VersaColors.surface),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(visibleModes, key = { it.id }) { m ->
                val mInfo = vm.modeInfo(m)
                val selected = vm.mode == m
                val mAccent = accentOf(m, mInfo)
                Column(
                    modifier = Modifier
                        .clickable { vm.chooseMode(m) }
                        .padding(top = 4.dp, bottom = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = mInfo.label,
                        style = if (selected) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) VersaColors.text else VersaColors.textDim,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .width(if (selected) 18.dp else 0.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) mAccent else Color.Transparent),
                    )
                }
            }
        }
        CupertinoHairline()

        // Update notice pill if GitHub has a newer APK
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
                        "发现新版本 v${foundUpdate.latest} · 点击立即更新",
                        style = MaterialTheme.typography.labelMedium,
                        color = VersaColors.systemBlue,
                        modifier = Modifier.weight(1f),
                    )
                    Text("更新 ›", style = MaterialTheme.typography.labelMedium, color = VersaColors.systemBlue)
                }
            }
        }

        // Batch source auto-import subtle progress banner
        if (vm.batchImport.running && vm.mode == Mode.TVBOX) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = accent.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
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
            is Load.Failed -> ErrorView(vm, ch.error) { vm.selectMode(vm.mode) }
            is Load.Ready -> {
                if (ch.value.isEmpty()) {
                    StatusView("该平台暂无可用频道")
                } else {
                    ChannelTabStrip(
                        tabs = ch.value,
                        selectedId = vm.channelId,
                        onSelect = { vm.selectChannel(it) },
                    )
                    val activeTab = vm.currentChannel() ?: ch.value.first()
                    val feedKey = vm.feedKey(vm.mode, activeTab.id)
                    val isRefreshing = vm.feeds[feedKey]?.load is Load.Loading && activeTab.kind != ChannelKind.SOURCES
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = vm::reloadFeed,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        when {
                            activeTab.kind == ChannelKind.SOURCES -> TvboxSourcesPane(vm)
                            activeTab.kind == ChannelKind.DISK -> TvboxDiskPane(vm)
                            activeTab.kind == ChannelKind.LIVE && vm.mode == Mode.TVBOX -> TvboxLiveGroupsPane(vm)
                            else -> FeedPane(vm, activeTab)
                        }
                    }
                }
            }
        }
    }
}

/** Compact Bilibili/Tencent-style channel pill strip with soft accent highlight. */
@Composable
private fun ChannelTabStrip(
    tabs: List<ChannelTab>,
    selectedId: String?,
    onSelect: (ChannelTab) -> Unit,
) {
    val accent = LocalAccent.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(tabs, key = { it.id }) { tab ->
            val selected = tab.id == selectedId
            Surface(
                onClick = { onSelect(tab) },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) accent.copy(alpha = 0.2f) else VersaColors.surfaceCard,
            ) {
                Text(
                    text = tab.title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (selected) accent else VersaColors.textDim,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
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
        if (!vm.mode.vertical && continueRow.isNotEmpty()) {
            add(Shelf("continue", "继续观看", Aspect.LANDSCAPE, continueRow.take(15)))
        }
        addAll(page.shelves.filter { it.items.isNotEmpty() })
        if (page.items.isNotEmpty()) add(Shelf("all", "猜你喜欢", page.items.first().aspect, page.items))
    }
    if (shelves.isEmpty()) {
        StatusView("这里还没有内容")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        page.hero?.let { hero ->
            item("hero") {
                HeroBannerCard(hero) { vm.openCard(hero, listOf(hero)) }
            }
        }
        items(shelves, key = { it.id }) { shelf ->
            val aspect = if (vm.mode.vertical && shelf.aspect == Aspect.LANDSCAPE) Aspect.VERTICAL else shelf.aspect
            val cardW = if (aspect == Aspect.LANDSCAPE) 196.dp else 112.dp
            Column {
                SectionHeader(shelf.title)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(shelf.items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { _, card ->
                        MediaPosterCard(
                            card = card,
                            aspect = aspect,
                            width = cardW,
                            onClick = { vm.openCard(card, shelf.items, if (shelf.id == "all") key else null) },
                        )
                    }
                }
            }
        }
    }
}

/** Compact Tencent Video style hero showcase banner (2:1 cinema aspect). */
@Composable
private fun HeroBannerCard(card: MediaCard, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .aspectRatio(2.0f)
            .clip(RoundedCornerShape(14.dp))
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
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    card.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOf(card.score.takeIf { it.isNotEmpty() }?.let { "★ $it" }, card.author, card.subtitle)
                    .filter { !it.isNullOrEmpty() }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Surface(
                onClick = onClick,
                shape = RoundedCornerShape(18.dp),
                color = accent,
            ) {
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
    Column(Modifier.fillMaxSize()) {
        if (page.filters.isNotEmpty()) {
            Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
            val columns = phoneGridColumns(maxWidth, aspect)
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
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { _, card ->
                    MediaPosterCard(
                        card = card,
                        aspect = aspect,
                        onClick = { vm.openCard(card, items, key) },
                    )
                }
            }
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
            Text("全部内容平台", style = MaterialTheme.typography.headlineSmall, color = VersaColors.text)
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
