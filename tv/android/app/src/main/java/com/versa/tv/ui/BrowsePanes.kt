package com.versa.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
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
import com.versa.tv.remote.RemoteState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors
import com.versa.tv.ui.theme.TvFeedSkeleton
import com.versa.tv.ui.theme.TvMotion
import com.versa.tv.ui.theme.horizontalFadingEdge
import com.versa.tv.ui.theme.liquidGlass
import com.versa.tv.ui.theme.verticalFadingEdge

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
    val state = vm.feeds[key] ?: return TvFeedSkeleton(vertical = vm.mode.vertical)
    when (val load = state.load) {
        Load.Loading -> TvFeedSkeleton(vertical = vm.mode.vertical)
        is Load.Failed -> ErrorPane(vm, load.error) { vm.reloadFeed() }
        is Load.Ready -> {
            val page = load.value
            // Entering Douyin 推荐 immediately plays the first video ONCE (guarded in ViewModel so Back never loops!)
            if (vm.mode == Mode.DOUYIN && tab.id == "recommend") {
                val items = remember(page) { page.items.ifEmpty { page.shelves.flatMap { it.items } } }
                LaunchedEffect(vm.douyinAutoPlayGen, items.firstOrNull()?.id) {
                    val first = items.firstOrNull()
                    if (first != null && vm.remote is RemoteState.Browse && vm.page == Page.FEED && vm.consumeDouyinAutoPlay()) {
                        vm.openCard(first, items, key)
                    }
                }
            }
            val asGrid = tab.kind == ChannelKind.GRID || tab.kind == ChannelKind.SHORT_FEED || tab.kind == ChannelKind.LIVE ||
                page.shelves.isEmpty()
            if (asGrid) GridFeed(vm, key, tab, page, state) else ShelvesFeed(vm, key, page)
        }
    }
}

/** Cinema full-bleed poster backdrop behind the hero header; defaults to the first recommendation immediately and tracks focus with a settle debounce. */
@Composable
fun HeroBackdrop(vm: AppViewModel) {
    val rawHero = vm.activeFeedHeroCard() ?: return
    var hero by remember { mutableStateOf(rawHero) }
    LaunchedEffect(rawHero.source, rawHero.id) {
        if (hero.source != rawHero.source || hero.id != rawHero.id) {
            kotlinx.coroutines.delay(140L)
            hero = rawHero
        }
    }
    val display = LocalTvDisplay.current
    val ground = display.groundColor
    val accent = LocalAccent.current
    val posterAlpha = when {
        display.pureBlack -> 0.40f
        display.highContrast -> 0.34f
        display.isLight -> 0.44f
        else -> 0.56f
    }
    val render: @Composable (MediaCard) -> Unit = { card ->
        Box(Modifier.fillMaxSize()) {
            Cover(
                url = LocalCoverUrl.current(card),
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .fillMaxHeight(0.68f)
                    .align(Alignment.TopEnd),
                alignment = Alignment.TopCenter,
                alpha = posterAlpha,
                maxSizePx = 640,
            )
            // Single-pass GPU scrim replacing 3 stacked full-screen Boxes.
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val hScrim = Brush.horizontalGradient(
                            0.0f to ground,
                            0.24f to ground,
                            0.58f to ground.copy(alpha = if (display.isLight) 0.55f else 0.58f),
                            1.0f to Color.Transparent,
                        )
                        val vScrim = Brush.verticalGradient(
                            0.0f to ground.copy(alpha = if (display.isLight) 0.28f else 0.32f),
                            0.26f to Color.Transparent,
                            0.58f to ground.copy(alpha = 0.90f),
                            0.68f to ground,
                        )
                        val tintScrim = if (!display.pureBlack && !display.lowMemoryMode) {
                            Brush.horizontalGradient(
                                0.0f to accent.copy(alpha = 0.10f),
                                0.42f to Color.Transparent,
                            )
                        } else null
                        onDrawBehind {
                            drawRect(hScrim)
                            drawRect(vScrim)
                            if (tintScrim != null) drawRect(tintScrim)
                        }
                    },
            )
        }
    }
    if (display.lowMemoryMode) {
        render(hero)
    } else {
        Crossfade(hero, animationSpec = TvMotion.cinemaTween(TvMotion.HERO_CROSSFADE_MS), label = "backdrop") { card -> render(card) }
    }
}

@Composable
private fun HeroHeader(vm: AppViewModel, fallbackCard: MediaCard?, cinemaShowcase: Boolean = false) {
    val rawCard = vm.hero ?: fallbackCard
    var card by remember { mutableStateOf(rawCard) }
    LaunchedEffect(rawCard?.id) {
        if (card == null || rawCard == null) {
            card = rawCard
        } else if (card?.id != rawCard.id) {
            kotlinx.coroutines.delay(90L)
            card = rawCard
        }
    }
    val accent = LocalAccent.current
    val display = LocalTvDisplay.current
    val stageHeight = if (cinemaShowcase) 226.dp else 126.dp
    Box(
        Modifier
            .fillMaxWidth()
            .height(stageHeight)
            .clipToBounds()
            .padding(top = 4.dp, bottom = if (cinemaShowcase) 8.dp else 10.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        AnimatedContent(
            targetState = card,
            transitionSpec = {
                if (display.lowMemoryMode) {
                    fadeIn(TvMotion.cinemaTween(80)) togetherWith fadeOut(TvMotion.cinemaTween(60))
                } else {
                    (fadeIn(TvMotion.cinemaTween(220)) + slideInVertically(TvMotion.overlaySpring()) { 8 }) togetherWith
                        fadeOut(TvMotion.cinemaTween(110))
                }
            },
            contentKey = { it?.id ?: "none" },
            label = "heroHeader",
        ) { activeCard ->
            if (activeCard == null) return@AnimatedContent
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = if (cinemaShowcase) 8.dp else 220.dp, bottom = if (cinemaShowcase) 8.dp else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(if (cinemaShowcase) 6.dp else 3.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            desktopModeName(activeCard.source, vm.modeInfo(activeCard.source).label),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (display.isLight) display.textColor else Color.White,
                            modifier = Modifier
                                .liquidGlass(shape = RoundedCornerShape(8.dp), isLight = display.isLight, tint = accent)
                                .padding(horizontal = 9.dp, vertical = 2.dp),
                        )
                        validRating(activeCard.score)?.let { rating ->
                            Text(
                                "★ $rating",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (display.isLight) Color(0xFFB45309) else TvColors.gold,
                                modifier = Modifier
                                    .background(if (display.isLight) Color(0x22F59E0B) else Color(0xB80A0D16), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                        if (activeCard.badge.isNotEmpty()) {
                            Text(
                                activeCard.badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = display.textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .liquidGlass(shape = RoundedCornerShape(8.dp), isLight = display.isLight)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                        if (activeCard.author.isNotEmpty() && activeCard.source != Mode.TVBOX) {
                            Text(
                                activeCard.author,
                                style = MaterialTheme.typography.labelMedium,
                                color = display.dimTextColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        activeCard.title,
                        style = if (cinemaShowcase) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                        color = display.textColor,
                        maxLines = if (cinemaShowcase) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (activeCard.subtitle.isNotEmpty()) {
                        Text(
                            activeCard.subtitle,
                            style = if (cinemaShowcase) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                            color = display.dimTextColor,
                            maxLines = if (cinemaShowcase) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (activeCard.progressSec > 0) {
                        val verb = if (activeCard.source == Mode.XIMALAYA) "听到" else "看到"
                        val epText = if (activeCard.totalEpisodes > 0) " · 第 ${activeCard.episode.coerceAtLeast(1)}/${activeCard.totalEpisodes} 集" else ""
                        Row(
                            Modifier.padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "▶ $verb ${formatTime(activeCard.progressSec.toLong())}$epText",
                                style = MaterialTheme.typography.labelSmall,
                                color = display.textColor,
                            )
                            if (activeCard.durationSec > 0) {
                                val frac = (activeCard.progressSec.toFloat() / activeCard.durationSec.coerceAtLeast(1)).coerceIn(0f, 1f)
                                Box(Modifier.width(110.dp).height(3.5.dp).background(display.glassBorderColor, RoundedCornerShape(2.dp))) {
                                    Box(Modifier.fillMaxWidth(frac).height(3.5.dp).background(accent, RoundedCornerShape(2.dp)))
                                }
                            }
                        }
                    }
                }
                if (cinemaShowcase) {
                    val coverUrl = LocalCoverUrl.current(activeCard)
                    val isWide = activeCard.aspect == Aspect.LANDSCAPE
                    val cardW = if (isWide) 288.dp else 140.dp
                    val cardH = if (isWide) 162.dp else 202.dp
                    Box(
                        modifier = Modifier
                            .padding(end = 10.dp, bottom = 4.dp)
                            .width(cardW)
                            .height(cardH)
                            .clip(RoundedCornerShape(16.dp))
                            .background(display.surfaceColor)
                            .border(1.2.dp, display.glassBorderColor, RoundedCornerShape(16.dp)),
                    ) {
                        Cover(
                            url = coverUrl,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            maxSizePx = 480,
                        )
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
    val cinemaShowcase = isTv && horizontal && vm.mode == Mode.TVBOX
    val shelves = remember(page) {
        buildList {
            // History / continue-watching now lives in the dedicated top-right History button.
            addAll(
                page.shelves.filter { sh ->
                    sh.items.isNotEmpty() &&
                        !sh.id.equals("history", ignoreCase = true) &&
                        !sh.id.equals("continue", ignoreCase = true) &&
                        !sh.title.contains("继续观看")
                },
            )
            if (page.items.isNotEmpty()) add(Shelf("all", "全部", page.items.first().aspect, page.items))
        }
    }
    if (shelves.isEmpty()) {
        StatusMessage("这里还没有内容")
        return
    }
    val display = LocalTvDisplay.current
    Column(Modifier.fillMaxSize()) {
        if (isTv && horizontal) {
            HeroHeader(
                vm = vm,
                fallbackCard = page.hero ?: shelves.firstOrNull()?.items?.firstOrNull(),
                cinemaShowcase = cinemaShowcase,
            )
        }
        if (cinemaShowcase) {
            // Discrete whole-shelf switching: each category title + its single poster row move
            // as ONE atomic unit on Up/Down, so titles NEVER clip or peek half-cut at edges.
            var activeShelfIdx by rememberSaveable(key) { mutableIntStateOf(0) }
            val clampedIdx = activeShelfIdx.coerceIn(0, shelves.lastIndex)
            val topBarFocus = LocalTopBarFocus.current
            var shelfSwitchTick by remember { mutableIntStateOf(0) }
            val activeShelf = shelves[clampedIdx]
            LaunchedEffect(clampedIdx, activeShelf.id) {
                activeShelf.items.firstOrNull()?.let { firstCard ->
                    vm.onCardFocused(firstCard, "$key/${activeShelf.id}/${firstCard.id}/0")
                }
            }
            AnimatedContent(
                targetState = clampedIdx,
                transitionSpec = {
                    if (display.lowMemoryMode) {
                        fadeIn(TvMotion.cinemaTween(90)) togetherWith fadeOut(TvMotion.cinemaTween(70))
                    } else {
                        val dir = if (targetState > initialState) 1 else -1
                        (fadeIn(TvMotion.cinemaTween(200)) + slideInVertically(TvMotion.overlaySpring()) { dir * 28 }) togetherWith
                            fadeOut(TvMotion.cinemaTween(120))
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.DirectionDown -> {
                                if (clampedIdx < shelves.lastIndex) {
                                    activeShelfIdx = clampedIdx + 1
                                    shelfSwitchTick++
                                }
                                true
                            }
                            Key.DirectionUp -> {
                                if (clampedIdx > 0) {
                                    activeShelfIdx = clampedIdx - 1
                                    shelfSwitchTick++
                                    true
                                } else {
                                    if (topBarFocus != null) {
                                        runCatching { topBarFocus.requestFocus() }
                                        true
                                    } else false
                                }
                            }
                            else -> false
                        }
                    },
                label = "cinemaShelfSwitch",
            ) { idx ->
                val shelf = shelves[idx.coerceIn(0, shelves.lastIndex)]
                ShelfRow(
                    vm = vm,
                    key = key,
                    shelf = shelf,
                    first = idx == 0,
                    last = idx == shelves.lastIndex,
                    compactPoster = true,
                    pageIndicator = "${idx + 1} / ${shelves.size}",
                    autoFocusFirstTick = shelfSwitchTick,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            val listState = rememberLazyListState()
            CompositionLocalProvider(LocalBringIntoViewSpec provides ColumnPivot) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().focusRestorer().verticalFadingEdge(listState, 16.dp),
                    contentPadding = PaddingValues(top = 14.dp, bottom = if (isTv) 100.dp else 20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    itemsIndexed(shelves, key = { i, s -> "${s.id}#$i" }) { row, shelf ->
                        ShelfRow(
                            vm = vm,
                            key = key,
                            shelf = shelf,
                            first = row == 0,
                            last = row == shelves.lastIndex,
                            compactPoster = false,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfRow(
    vm: AppViewModel,
    key: String,
    shelf: Shelf,
    first: Boolean,
    last: Boolean = false,
    compactPoster: Boolean = false,
    pageIndicator: String? = null,
    autoFocusFirstTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val aspect = if (vm.mode.vertical && shelf.aspect == Aspect.LANDSCAPE) Aspect.VERTICAL else shelf.aspect
    val cardW = if (compactPoster && aspect == Aspect.POSTER) 114.dp else cardWidth(aspect)
    val rowState = rememberLazyListState()
    val railFocus = LocalActiveRailFocus.current
    val topBarFocus = LocalTopBarFocus.current
    val firstCardFocus = remember(shelf.id) { FocusRequester() }
    LaunchedEffect(shelf.id, autoFocusFirstTick) {
        if (autoFocusFirstTick > 0) {
            kotlinx.coroutines.delay(40L)
            runCatching { firstCardFocus.requestFocus() }
        }
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.Top) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = if (compactPoster) 4.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle(shelf.title)
            if (pageIndicator != null) {
                Text(
                    text = pageIndicator,
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalTvDisplay.current.dimTextColor,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides RowPivot) {
            LazyRow(
                state = rowState,
                modifier = Modifier.focusRestorer().horizontalFadingEdge(rowState, 28.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = if (compactPoster) 6.dp else 10.dp, horizontal = 14.dp),
            ) {
                itemsIndexed(shelf.items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { i, card ->
                    val focusKey = "$key/${shelf.id}/${card.id}/$i"
                    val isLeftEdge = i == 0
                    val isRightEdge = i == shelf.items.lastIndex
                    MediaCardView(
                        card = card,
                        aspect = aspect,
                        width = cardW,
                        onClick = { vm.openCard(card, shelf.items, if (shelf.id == "all") key else null) },
                        onFocused = { vm.onCardFocused(card, focusKey) },
                        restoreFocus = vm.restoreFocusKey == focusKey || (first && i == 0 && vm.restoreFocusKey == FOCUS_FIRST),
                        onRestored = { vm.restoreFocusKey = null },
                        modifier = Modifier
                            .then(if (i == 0 && pageIndicator != null) Modifier.focusRequester(firstCardFocus) else Modifier)
                            .focusProperties {
                                if (isLeftEdge && railFocus != null) left = railFocus
                                if (isRightEdge) right = FocusRequester.Cancel
                                if (first && topBarFocus != null && pageIndicator == null) up = topBarFocus
                                if (last && pageIndicator == null) down = FocusRequester.Cancel
                            },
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
    val items = remember(page) { page.items.ifEmpty { page.shelves.flatMap { it.items } } }
    val aspect = when {
        vm.mode.vertical -> Aspect.VERTICAL
        items.isNotEmpty() -> items.first().aspect
        else -> Aspect.LANDSCAPE
    }
    val isTv = LocalIsTv.current
    val mode = vm.mode
    val railFocus = LocalActiveRailFocus.current
    val topBarFocus = LocalTopBarFocus.current
    val filterRowRequesters = remember(page.filters.size) { List(page.filters.size) { FocusRequester() } }
    val gridFocus = remember { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        if (page.filters.isNotEmpty()) {
            val deadSites = vm.deadTvboxSites
            val rankedSites = vm.rankedTvboxSites
            Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                page.filters.forEachIndexed { gIdx, group ->
                    val rawOpts = group.options
                    val filteredOpts = remember(rawOpts, deadSites, rankedSites, mode, group.key) {
                        if (mode == Mode.TVBOX && group.key == "site") {
                            val alive = if (deadSites.isNotEmpty()) rawOpts.filterNot { it.value in deadSites }.ifEmpty { rawOpts } else rawOpts
                            if (rankedSites.isNotEmpty()) {
                                val rankIdx = rankedSites.withIndex().associate { it.value to it.index }
                                alive.sortedBy { rankIdx[it.value] ?: Int.MAX_VALUE }
                            } else alive
                        } else rawOpts
                    }
                    val chipState = rememberLazyListState()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            group.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalTvDisplay.current.dimTextColor,
                            modifier = Modifier.width(38.dp),
                        )
                        LazyRow(
                            state = chipState,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(filterRowRequesters[gIdx])
                                .focusRestorer()
                                .horizontalFadingEdge(chipState, 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(vertical = 2.dp, horizontal = 12.dp),
                        ) {
                            itemsIndexed(filteredOpts, key = { idx, opt -> "${opt.value}#$idx" }) { idx, opt ->
                                val selected = (state.filter[group.key] ?: filteredOpts.first().value) == opt.value
                                val isLeftEdge = idx == 0
                                val isRightEdge = idx == filteredOpts.lastIndex
                                CompactFilterChip(
                                    label = opt.label,
                                    selected = selected,
                                    onClick = { vm.setFilter(group.key, opt.value) },
                                    modifier = Modifier.focusProperties {
                                        if (isLeftEdge && railFocus != null) left = railFocus
                                        if (isRightEdge) right = FocusRequester.Cancel
                                        if (gIdx == 0) {
                                            if (topBarFocus != null) up = topBarFocus
                                        } else {
                                            up = filterRowRequesters[gIdx - 1]
                                        }
                                        if (gIdx < filterRowRequesters.lastIndex) {
                                            down = filterRowRequesters[gIdx + 1]
                                        } else if (items.isNotEmpty()) {
                                            down = gridFocus
                                        }
                                    },
                                )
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
                    modifier = Modifier.fillMaxSize().focusRequester(gridFocus).focusRestorer(),
                    state = grid,
                    contentPadding = PaddingValues(top = 10.dp, bottom = if (isTv) 120.dp else 20.dp, start = 6.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    itemsIndexed(items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { i, card ->
                        val focusKey = "$key/grid/${card.id}/$i"
                        val isTopRow = i < columns
                        val isLeftEdge = i % columns == 0
                        val isRightEdge = (i % columns == columns - 1) || (i == items.lastIndex)
                        val isBottomRow = i >= items.size - columns && !page.hasMore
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
                            modifier = Modifier.focusProperties {
                                if (isTopRow) {
                                    val upTarget = filterRowRequesters.lastOrNull() ?: topBarFocus
                                    if (upTarget != null) up = upTarget
                                }
                                if (isLeftEdge && railFocus != null) left = railFocus
                                if (isRightEdge) right = FocusRequester.Cancel
                                if (isBottomRow) down = FocusRequester.Cancel
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    TvSurface(
        onClick = onClick,
        modifier = modifier.height(28.dp),
        shape = RoundedCornerShape(50),
        container = if (selected) accent.copy(alpha = if (display.isLight) 0.18f else 0.30f) else display.surfaceColor,
        focusedContainer = if (selected) accent.copy(alpha = 0.34f) else display.focusFillColor,
    ) {
        Box(
            modifier = Modifier.fillMaxHeight().padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) accent else display.textColor,
                maxLines = 1,
            )
        }
    }
}

internal fun tabletColumns(width: Dp, cardWidth: Dp, spacing: Dp): Int =
    ((width + spacing) / (cardWidth + spacing)).toInt().coerceAtLeast(1)

internal fun nearGridEnd(lastVisible: Int?, total: Int, columns: Int): Boolean =
    lastVisible != null && total > 0 && lastVisible >= total - columns * 2
