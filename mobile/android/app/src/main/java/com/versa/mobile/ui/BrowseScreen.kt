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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.versa.mobile.ui.theme.VersaColors
import com.versa.mobile.ui.theme.accentOf

@Composable
fun BrowseScreen(vm: MobileViewModel) {
    val info = vm.modeInfo()
    Column(Modifier.fillMaxSize()) {
        // Apple TV–style Large Title navigation bar with platform switcher pill
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { vm.modePickerOpen = true }
                    .padding(vertical = 2.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painterResource(vm.mode.icon),
                    contentDescription = null,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(8.dp)),
                )
                Text(
                    text = info.label,
                    style = MaterialTheme.typography.headlineMedium,
                    color = VersaColors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(VersaColors.surfaceCard),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "切换平台",
                        tint = VersaColors.textDim,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            CupertinoCircleButton(
                icon = Icons.Outlined.Search,
                contentDescription = "搜索",
                onClick = { vm.selectTab(HomeTab.SEARCH) },
            )
            CupertinoCircleButton(
                icon = Icons.Outlined.Refresh,
                contentDescription = "刷新",
                onClick = vm::reloadFeed,
                tint = VersaColors.textDim,
            )
        }

        // Subtle dismissible update notice pill when a newer GitHub APK is ready
        val foundUpdate = (vm.update as? UpdateUi.Found)?.update
        if (foundUpdate != null) {
            Surface(
                onClick = { vm.selectTab(HomeTab.SETTINGS) },
                shape = RoundedCornerShape(12.dp),
                color = VersaColors.systemBlue.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .border(0.5.dp, VersaColors.systemBlue.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "发现新版本 v${foundUpdate.latest} · 点击前往设置立即更新",
                        style = MaterialTheme.typography.labelMedium,
                        color = VersaColors.systemBlue,
                        modifier = Modifier.weight(1f),
                    )
                    Text("查看 ›", style = MaterialTheme.typography.labelMedium, color = VersaColors.systemBlue)
                }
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
                    Box(Modifier.weight(1f).fillMaxWidth()) {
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

/** High-contrast Apple TV pill bar: crisp white selected pill, subtle #1C1C1E inactive pills. */
@Composable
private fun ChannelTabStrip(
    tabs: List<ChannelTab>,
    selectedId: String?,
    onSelect: (ChannelTab) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(tabs, key = { it.id }) { tab ->
            val selected = tab.id == selectedId
            Surface(
                onClick = { onSelect(tab) },
                shape = RoundedCornerShape(20.dp),
                color = if (selected) Color.White else VersaColors.surfaceCard,
            ) {
                Text(
                    text = tab.title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected) Color.Black else VersaColors.textDim,
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 7.dp),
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
        if (page.items.isNotEmpty()) add(Shelf("all", "为你推荐", page.items.first().aspect, page.items))
    }
    if (shelves.isEmpty()) {
        StatusView("这里还没有内容")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        page.hero?.let { hero ->
            item("hero") {
                HeroBannerCard(hero) { vm.openCard(hero, listOf(hero)) }
            }
        }
        items(shelves, key = { it.id }) { shelf ->
            val aspect = if (vm.mode.vertical && shelf.aspect == Aspect.LANDSCAPE) Aspect.VERTICAL else shelf.aspect
            val cardW = if (aspect == Aspect.LANDSCAPE) 210.dp else 122.dp
            Column {
                SectionHeader(shelf.title)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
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

/** Cinematic Apple TV+ Showcase Hero Card with high-contrast white Play CTA. */
@Composable
private fun HeroBannerCard(card: MediaCard, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .aspectRatio(16f / 10f)
            .clip(RoundedCornerShape(20.dp))
            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
    ) {
        CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(BottomScrim))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (card.badge.isNotEmpty()) {
                Text(
                    card.badge.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = VersaColors.textDim,
                )
            }
            Text(
                card.title,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOf(card.score.takeIf { it.isNotEmpty() }?.let { "★ $it" }, card.author, card.subtitle)
                .filter { !it.isNullOrEmpty() }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Surface(
                onClick = onClick,
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                    Text("立即播放", style = MaterialTheme.typography.labelLarge, color = Color.Black)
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
    Column(Modifier.fillMaxSize()) {
        if (page.filters.isNotEmpty()) {
            Column(Modifier.padding(top = 2.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                page.filters.forEach { group ->
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(group.options, key = { it.value }) { opt ->
                            val selected = (state.filter[group.key] ?: group.options.first().value) == opt.value
                            Surface(
                                onClick = { vm.setFilter(group.key, opt.value) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) VersaColors.pillFill else VersaColors.surfaceCard,
                            ) {
                                Text(
                                    opt.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Color.White else VersaColors.textDim,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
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
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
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
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (active) VersaColors.surfaceHigh else VersaColors.surfaceCard,
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            width = if (active) 1.dp else 0.5.dp,
                                            color = if (active) accent.copy(alpha = 0.85f) else VersaColors.glassBorder,
                                            shape = RoundedCornerShape(14.dp),
                                        ),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Image(
                                            painterResource(m.icon),
                                            contentDescription = null,
                                            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)),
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
