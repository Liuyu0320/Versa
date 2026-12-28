package com.versa.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.versa.tv.core.Aspect
import com.versa.tv.core.ChannelKind
import com.versa.tv.core.ChannelTab
import com.versa.tv.core.FeedPage
import com.versa.tv.core.MediaCard
import com.versa.tv.core.Mode
import com.versa.tv.core.Shelf
import com.versa.tv.core.WebLoginSite
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors

@OptIn(ExperimentalFoundationApi::class)
private val ColumnPivot = PivotSpec(0.42f)

@OptIn(ExperimentalFoundationApi::class)
private val RowPivot = PivotSpec(0.2f)

/** What a channel shows depends on its kind (contract §5 ChannelTab). */
@Composable
fun ChannelPane(vm: AppViewModel, tab: ChannelTab) {
    when {
        tab.kind == ChannelKind.SOURCES -> SourcesPane(vm)
        tab.kind == ChannelKind.DISK -> DiskPane(vm)
        tab.kind == ChannelKind.LIVE && vm.mode == Mode.TVBOX -> LivePane(vm)
        else -> FeedPane(vm, tab)
    }
}

@Composable
private fun FeedPane(vm: AppViewModel, tab: ChannelTab) {
    val key = vm.feedKey(vm.mode, tab.id)
    val state = vm.feeds[key] ?: return StatusMessage("加载中…")
    when (val load = state.load) {
        Load.Loading -> StatusMessage("加载中…")
        is Load.Failed -> ErrorPane(vm, load.error) { vm.reloadFeed() }
        is Load.Ready -> {
            val page = load.value
            val asGrid = tab.kind == ChannelKind.GRID || tab.kind == ChannelKind.SHORT_FEED || tab.kind == ChannelKind.LIVE ||
                page.shelves.isEmpty()
            if (asGrid) GridFeed(vm, key, tab, page, state) else ShelvesFeed(vm, key, page)
        }
    }
}

/** Cinema full-bleed poster backdrop behind the hero header; follows the debounced focused card. */
@Composable
fun HeroBackdrop(vm: AppViewModel) {
    val hero = vm.hero ?: return
    val display = LocalTvDisplay.current
    val ground = display.groundColor
    val accent = LocalAccent.current
    val posterAlpha = when {
        display.pureBlack -> 0.42f
        display.highContrast -> 0.36f
        else -> 0.62f
    }
    val render: @Composable (MediaCard) -> Unit = { card ->
        Box(Modifier.fillMaxSize()) {
            Cover(
                LocalCoverUrl.current(card),
                Modifier.fillMaxWidth(0.76f).fillMaxHeight(0.74f).align(Alignment.TopEnd),
                alpha = posterAlpha,
            )
            // Left cinema scrim ensures crystal-clear hero title legibility across the room.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0.0f to ground,
                        0.28f to ground,
                        0.62f to ground.copy(alpha = 0.68f),
                        1.0f to Color.Transparent,
                    ),
                ),
            )
            // Bottom dissolve blends seamlessly into the poster shelves below.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to ground.copy(alpha = 0.35f),
                        0.28f to Color.Transparent,
                        0.64f to ground.copy(alpha = 0.94f),
                        0.76f to ground,
                    ),
                ),
            )
            if (!display.pureBlack && !display.lowMemoryMode) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            0.0f to accent.copy(alpha = 0.12f),
                            0.45f to Color.Transparent,
                        ),
                    ),
                )
            }
        }
    }
    if (display.lowMemoryMode) {
        render(hero)
    } else {
        Crossfade(hero, label = "backdrop") { card -> render(card) }
    }
}

@Composable
private fun HeroHeader(vm: AppViewModel, card: MediaCard?) {
    val accent = LocalAccent.current
    val display = LocalTvDisplay.current
    Column(
        Modifier.fillMaxWidth().height(152.dp).padding(top = 4.dp, end = 240.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        if (card == null) return@Column
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 6.dp),
        ) {
            Text(
                vm.modeInfo(card.source).label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .background(accent.copy(alpha = 0.34f), RoundedCornerShape(6.dp))
                    .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
            if (card.score.isNotEmpty()) {
                Text(
                    "★ ${card.score}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TvColors.gold,
                    modifier = Modifier
                        .background(Color(0xB80A0D16), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (card.badge.isNotEmpty()) {
                Text(
                    card.badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = TvColors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(TvColors.glassSurface, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (card.author.isNotEmpty()) {
                Text(
                    card.author,
                    style = MaterialTheme.typography.labelMedium,
                    color = display.dimTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            card.title,
            style = MaterialTheme.typography.headlineMedium,
            color = TvColors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (card.subtitle.isNotEmpty()) {
            Text(
                card.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = display.dimTextColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (card.progressSec > 0) {
            val verb = if (card.source == Mode.XIMALAYA) "听到" else "看到"
            val epText = if (card.totalEpisodes > 0) " · 第 ${card.episode.coerceAtLeast(1)}/${card.totalEpisodes} 集" else ""
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "▶ $verb ${formatTime(card.progressSec.toLong())}$epText",
                    style = MaterialTheme.typography.labelMedium,
                    color = TvColors.text,
                )
                if (card.durationSec > 0) {
                    val frac = (card.progressSec.toFloat() / card.durationSec.coerceAtLeast(1)).coerceIn(0f, 1f)
                    Box(Modifier.width(120.dp).height(4.dp).background(Color(0x44FFFFFF), RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth(frac).height(4.dp).background(accent, RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
    }
}

/** Horizontal modes: cinema hero showcase plus poster shelves; vertical modes: rows of 9:16 covers. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelvesFeed(vm: AppViewModel, key: String, page: FeedPage) {
    val isTv = LocalIsTv.current
    val horizontal = !vm.mode.vertical
    val continueRow = vm.history.valueOrNull?.filter { it.source == vm.mode && it.progressSec > 0 }.orEmpty()
    val shelves = buildList {
        if (horizontal && continueRow.isNotEmpty()) add(Shelf("continue", "继续观看", Aspect.LANDSCAPE, continueRow.take(20)))
        addAll(page.shelves.filter { it.items.isNotEmpty() })
        if (page.items.isNotEmpty()) add(Shelf("all", "全部", page.items.first().aspect, page.items))
    }
    if (shelves.isEmpty()) {
        StatusMessage("这里还没有内容")
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (isTv && horizontal) HeroHeader(vm, vm.hero ?: page.hero ?: shelves.firstOrNull()?.items?.firstOrNull())
        CompositionLocalProvider(LocalBringIntoViewSpec provides ColumnPivot) {
            LazyColumn(
                Modifier.fillMaxSize().focusRestorer(),
                contentPadding = PaddingValues(top = 12.dp, bottom = if (isTv) 120.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                itemsIndexed(shelves, key = { _, s -> s.id }) { row, shelf -> ShelfRow(vm, key, shelf, first = row == 0) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfRow(vm: AppViewModel, key: String, shelf: Shelf, first: Boolean) {
    val aspect = if (vm.mode.vertical && shelf.aspect == Aspect.LANDSCAPE) Aspect.VERTICAL else shelf.aspect
    Column {
        SectionTitle(shelf.title)
        CompositionLocalProvider(LocalBringIntoViewSpec provides RowPivot) {
            LazyRow(
                Modifier.focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 6.dp),
            ) {
                itemsIndexed(shelf.items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { i, card ->
                    val focusKey = "$key/${shelf.id}/${card.id}/$i"
                    MediaCardView(
                        card = card,
                        aspect = aspect,
                        onClick = { vm.openCard(card, shelf.items, if (shelf.id == "all") key else null) },
                        onFocused = { vm.onCardFocused(card, focusKey) },
                        restoreFocus = vm.restoreFocusKey == focusKey || (first && i == 0 && vm.restoreFocusKey == FOCUS_FIRST),
                        onRestored = { vm.restoreFocusKey = null },
                    )
                }
            }
        }
    }
}

/** Filterable, paging grid: 4 landscape or 6 portrait cards per row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridFeed(vm: AppViewModel, key: String, tab: ChannelTab, page: FeedPage, state: FeedState) {
    val items = page.items.ifEmpty { page.shelves.flatMap { it.items } }
    val aspect = when {
        vm.mode.vertical -> Aspect.VERTICAL
        items.isNotEmpty() -> items.first().aspect
        else -> Aspect.LANDSCAPE
    }
    val isTv = LocalIsTv.current
    val mode = vm.mode
    Column(Modifier.fillMaxSize()) {
        if (page.filters.isNotEmpty()) {
            Column(Modifier.padding(bottom = 8.dp).focusRestorer(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                page.filters.forEach { group ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(group.label, style = MaterialTheme.typography.labelMedium, color = TvColors.textDim, modifier = Modifier.width(56.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)) {
                            items(group.options, key = { it.value }) { opt ->
                                val selected = (state.filter[group.key] ?: group.options.first().value) == opt.value
                                PillButton(opt.label, { vm.setFilter(group.key, opt.value) }, selected = selected)
                            }
                        }
                    }
                }
            }
        }
        // A page left with less than a row once live rooms and 图文 are dropped fetches the next
        // at once: a TV loads more only as focus nears the end, which one card never asks for (#377).
        if (page.hasMore && items.size < 6) LaunchedEffect(key, page.nextCursor) { vm.loadMore(mode, tab.id) }
        if (items.isEmpty()) {
            if (mode == Mode.FANQIE && tab.id == "shelf" && !vm.isSignedIn(Mode.FANQIE)) {
                StatusMessage(
                    "书架还是空的。登录番茄小说账号可同步云端书架与阅读进度。",
                    actionLabel = if (!isTv && WebLoginSite.forMode(Mode.FANQIE) != null) "网页登录" else "登录番茄小说",
                    onAction = { vm.startLogin(Mode.FANQIE, preferWeb = !isTv) },
                    secondLabel = "桌面伴侣同步",
                    onSecond = { vm.showPage(Page.COMPANION) },
                )
            } else {
                StatusMessage("这里还没有内容")
            }
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = if (isTv) {
                if (aspect == Aspect.LANDSCAPE) 4 else 6
            } else tabletColumns(maxWidth - 12.dp, cardWidth(aspect), 16.dp)
            val grid = rememberLazyGridState()
            if (!isTv && page.hasMore) {
                LaunchedEffect(grid, key, page.nextCursor, columns, items.size) {
                    snapshotFlow {
                        val layout = grid.layoutInfo
                        layout.totalItemsCount == items.size && nearGridEnd(layout.visibleItemsInfo.lastOrNull()?.index, items.size, columns)
                    }.collect { nearEnd ->
                        if (nearEnd) vm.loadMore(mode, tab.id)
                    }
                }
            }
            CompositionLocalProvider(LocalBringIntoViewSpec provides ColumnPivot) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize().focusRestorer(),
                    state = grid,
                    contentPadding = PaddingValues(top = 10.dp, bottom = if (isTv) 120.dp else 20.dp, start = 6.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    itemsIndexed(items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { i, card ->
                        val focusKey = "$key/grid/${card.id}/$i"
                        MediaCardView(
                            card = card,
                            aspect = aspect,
                            width = null,
                            onClick = { vm.openCard(card, items, key) },
                            onFocused = {
                                vm.onCardFocused(card, focusKey)
                                if (isTv && nearGridEnd(i, items.size, columns)) vm.loadMore(mode, tab.id)
                            },
                            restoreFocus = vm.restoreFocusKey == focusKey || (i == 0 && vm.restoreFocusKey == FOCUS_FIRST),
                            onRestored = { vm.restoreFocusKey = null },
                        )
                    }
                }
            }
        }
    }
}

internal fun tabletColumns(width: Dp, cardWidth: Dp, spacing: Dp): Int =
    ((width + spacing) / (cardWidth + spacing)).toInt().coerceAtLeast(1)

internal fun nearGridEnd(lastVisible: Int?, total: Int, columns: Int): Boolean =
    lastVisible != null && total > 0 && lastVisible >= total - columns * 2
