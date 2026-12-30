package com.versa.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.versa.tv.core.Aspect
import com.versa.tv.core.Detail
import com.versa.tv.core.InteractAction
import com.versa.tv.core.Mode
import com.versa.tv.remote.KeyInput
import com.versa.tv.remote.KeyPhase
import com.versa.tv.remote.RemoteKey
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors
import com.versa.tv.ui.theme.TvDetailSkeleton
import com.versa.tv.ui.theme.TvMotion
import com.versa.tv.ui.theme.liquidGlass

const val EPISODES_PER_GROUP = 30

/** Rich detail: resume CTA, routes, grouped episodes and related titles. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(vm: AppViewModel, blocked: Boolean) {
    val ui = vm.detail ?: return
    val det = ui.load.valueOrNull
    val card = det?.card ?: ui.card
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val ground = display.groundColor
    val overscan = display.overscan
    val play = remember { FocusRequester() }
    var reverseEpisodes by rememberSaveable(card.id) { mutableStateOf(false) }
    var entered by remember(card.id) { mutableStateOf(display.lowMemoryMode) }
    LaunchedEffect(card.id) { entered = true }
    val enterAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = TvMotion.cinemaTween(300),
        label = "detailEnterAlpha",
    )
    val enterOffsetY by animateFloatAsState(
        targetValue = if (entered) 0f else 20f,
        animationSpec = TvMotion.overlaySpring(),
        label = "detailEnterOffset",
    )
    val posterScale by animateFloatAsState(
        targetValue = if (entered) 1f else 1.05f,
        animationSpec = TvMotion.cinemaTween(640),
        label = "detailPosterSettle",
    )
    Box(Modifier.fillMaxSize().background(ground).focusProperties { onEnter = { if (blocked) cancelFocusChange() } }) {
        Cover(
            LocalCoverUrl.current(card),
            Modifier
                .fillMaxWidth(0.70f)
                .fillMaxHeight(0.80f)
                .align(Alignment.TopEnd)
                .graphicsLayer {
                    scaleX = posterScale
                    scaleY = posterScale
                },
            alpha = if (display.pureBlack) 0.42f else 0.58f,
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.28f to ground, 0.72f to ground.copy(alpha = 0.52f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 0.82f to ground)))
        CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.4f)) {
            LazyColumn(
                modifier = (if (isTv) Modifier.fillMaxSize().padding(start = overscan.h + 24.dp, end = overscan.h)
                else Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp))
                    .graphicsLayer {
                        alpha = enterAlpha
                        translationY = enterOffsetY
                    },
                contentPadding = PaddingValues(top = if (isTv) overscan.v + 20.dp else 8.dp, bottom = if (isTv) 120.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (!isTv) item("back") {
                    TvSurface(
                        onClick = { vm.onKey(KeyInput(RemoteKey.BACK, KeyPhase.DOWN)) },
                        shape = CircleShape,
                        container = Color.Transparent,
                        focusedContainer = Color.Transparent,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(
                            Modifier.fillMaxSize().liquidGlass(shape = CircleShape, isLight = display.isLight),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "返回",
                                colorFilter = ColorFilter.tint(display.textColor),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                item("head") {
                    Column(Modifier.width(580.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(card.title, style = MaterialTheme.typography.displaySmall, color = display.textColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val ratingChip = validRating(card.score)?.let { "★ $it" }
                        val metaChips = listOfNotNull(
                            card.author.takeIf { (card.source == Mode.FANQIE || card.source == Mode.XIMALAYA) && it.isNotEmpty() },
                            det?.year?.takeIf { it.isNotEmpty() },
                            det?.area?.takeIf { it.isNotEmpty() },
                            card.badge.takeIf { it.isNotEmpty() },
                        ) + det?.tags.orEmpty().take(4)
                        if (ratingChip != null || metaChips.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (ratingChip != null) {
                                    Text(
                                        ratingChip,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (display.isLight) Color(0xFFB45309) else TvColors.gold,
                                        modifier = Modifier
                                            .liquidGlass(shape = RoundedCornerShape(8.dp), isLight = display.isLight, tint = TvColors.gold)
                                            .padding(horizontal = 9.dp, vertical = 3.dp),
                                    )
                                }
                                metaChips.forEach { chip ->
                                    Text(
                                        chip,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = display.textColor,
                                        modifier = Modifier
                                            .liquidGlass(shape = RoundedCornerShape(8.dp), isLight = display.isLight)
                                            .padding(horizontal = 9.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                        if (det != null && det.description.isNotEmpty()) {
                            Text(det.description, style = MaterialTheme.typography.bodyMedium, color = display.textColor, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                        if (det != null && det.actors.isNotEmpty()) {
                            val roleLabel = if (card.source == Mode.XIMALAYA) "主播：" else "主演："
                            Text(roleLabel + det.actors.take(6).joinToString(" / "), style = MaterialTheme.typography.bodySmall, color = display.dimTextColor, maxLines = 1)
                        }
                    }
                }
                when (val load = ui.load) {
                    Load.Loading -> Unit
                    is Load.Failed -> item("error") { ErrorPane(vm, load.error, autoFocus = true) { vm.openDetail(ui.card) } }
                    is Load.Ready -> detailBody(vm, ui, load.value, play, reverseEpisodes) { reverseEpisodes = !reverseEpisodes }
                }
            }
        }
        if (ui.load == Load.Loading) {
            TvDetailSkeleton(Modifier.align(Alignment.Center))
        }
    }
    if (isTv) LaunchedEffect(det != null) {
        if (det != null) {
            withFrameNanos { }
            runCatching { play.requestFocus() }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.detailBody(
    vm: AppViewModel,
    ui: DetailUi,
    det: Detail,
    play: FocusRequester,
    reverseEpisodes: Boolean,
    onToggleReverse: () -> Unit,
) {
    val route = det.routes.firstOrNull { it.id == ui.routeId } ?: det.routes.firstOrNull()
    val episodes = route?.episodes.orEmpty()
    val resumeEp = episodes.firstOrNull { it.index == det.resumeEpisodeIndex }
    val source = (det.card ?: ui.card).source
    // A book (MyFanqie) reads its chapters; it has been read when the core names a resume route.
    val book = source == Mode.FANQIE
    val audio = source == Mode.XIMALAYA
    val canResume = resumeEp != null && if (book) det.resumeRouteId.isNotEmpty() else det.resumePositionSec > 0
    item("actions") {
        val modifier = if (LocalIsTv.current) Modifier.focusRestorer() else Modifier.horizontalScroll(rememberScrollState())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier) {
            PillButton(
                when {
                    book && canResume -> "继续阅读 ${resumeEp.title}"
                    book -> "开始阅读"
                    canResume -> "继续播放 ${resumeEp.title.ifEmpty { "第${resumeEp.index + 1}集" }} ${formatTime(det.resumePositionSec.toLong())}"
                    audio && resumeEp != null && det.resumeEpisodeIndex > 0 -> "播放 ${resumeEp.title.ifEmpty { "第${resumeEp.index + 1}集" }}"
                    else -> "播放"
                },
                { vm.playFromDetail(resumeEp?.index ?: episodes.firstOrNull()?.index ?: 0, resume = canResume) },
                Modifier.focusRequester(play),
                selected = true,
                leading = "▶",
            )
            if (canResume) PillButton(if (book) "从第一章读" else "从头播放", { vm.playFromDetail(episodes.firstOrNull()?.index ?: 0, resume = false) })
            if (det.canCollect) {
                val label = when {
                    book -> if (det.collected) "已在书架" else "加入书架"
                    audio -> if (det.collected) "已订阅" else "订阅"
                    else -> if (det.collected) "已收藏" else "收藏"
                }
                PillButton(label, { vm.toggleDetailAction(InteractAction.COLLECT) }, selected = det.collected, leading = if (det.collected) "★" else "☆")
            }
            if (det.canFollow) {
                val followText = if (source == Mode.LIVE) {
                    if (det.followed) "已关注" else "关注主播"
                } else {
                    if (det.followed) "已追" else "追剧"
                }
                PillButton(followText, { vm.toggleDetailAction(InteractAction.FOLLOW) }, selected = det.followed)
            }
            if (source == Mode.TVBOX || source == Mode.RENREN || source == Mode.BILI) {
                val searchTitle = (det.card ?: ui.card).title.trim()
                if (searchTitle.isNotEmpty()) {
                    PillButton("跨源搜同片", { vm.searchSameTitleAcrossSources(searchTitle) }, leading = "⌕")
                }
            }
        }
    }
    if (ui.searchingAltSources || ui.altSources.size > 1) {
        item("alt-sources") {
            val activeCard = det.card ?: ui.card
            val display = LocalTvDisplay.current
            val accent = LocalAccent.current
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SectionTitle("全网片源 · ${ui.altSources.size}")
                    if (ui.searchingAltSources) {
                        Text(
                            "检索中…",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }
                if (ui.altSources.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(4.dp),
                        modifier = Modifier.focusRestorer(),
                    ) {
                        itemsIndexed(ui.altSources, key = { i, it -> "${it.card.source.id}:${it.card.id}#$i" }) { _, alt ->
                            val isCurrent = alt.card.source == activeCard.source && alt.card.id == activeCard.id
                            val metaParts = buildList {
                                add("${alt.score}分")
                                if (alt.qualityTag.isNotEmpty()) add(alt.qualityTag)
                                if (alt.episodeCount > 0) add("${alt.episodeCount}集")
                                add("${alt.latencyMs}ms")
                            }.joinToString(" · ")
                            TvSurface(
                                onClick = { if (!isCurrent) vm.switchDetailToAltSource(alt) },
                                shape = RoundedCornerShape(14.dp),
                                specularSheen = true,
                                container = if (isCurrent) accent.copy(alpha = if (display.isLight) 0.18f else 0.28f) else display.surfaceColor,
                                focusedContainer = if (isCurrent) accent.copy(alpha = 0.36f) else display.focusFillColor,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .liquidGlass(
                                            shape = RoundedCornerShape(14.dp),
                                            isLight = display.isLight,
                                            focused = false,
                                            tint = if (isCurrent) accent else Color.Unspecified,
                                        )
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = (if (isCurrent) "✓ " else "") + alt.siteName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isCurrent) accent else display.textColor,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = metaParts,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = display.dimTextColor,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (det.routes.size > 1) {
        item("routes") {
            Column {
                val routeTitle = when {
                    audio -> "选集区间"
                    else -> "线路 · ${det.routes.size}"
                }
                SectionTitle(routeTitle)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(4.dp), modifier = Modifier.focusRestorer()) {
                    itemsIndexed(det.routes, key = { i, r -> "${r.id}#$i" }) { _, r ->
                        PillButton("${r.name.ifEmpty { r.id }} (${r.episodes.size})", { vm.selectRoute(r.id) }, selected = r.id == route?.id)
                    }
                }
            }
        }
    }
    if (episodes.size > 1) {
        val ordered = if (reverseEpisodes) episodes.asReversed() else episodes
        val groups = (ordered.size + EPISODES_PER_GROUP - 1) / EPISODES_PER_GROUP
        item("episodes") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionTitle(if (book) "目录 · 共 ${ordered.size} 章" else "选集 · 共 ${ordered.size} 集")
                    PillButton(
                        text = if (reverseEpisodes) "倒序（最新在前）" else "正序",
                        onClick = onToggleReverse,
                        selected = reverseEpisodes,
                        leading = if (reverseEpisodes) "↓" else "↑",
                    )
                }
                if (groups > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(4.dp), modifier = Modifier.focusRestorer()) {
                        items(groups, key = { it }) { g ->
                            val from = g * EPISODES_PER_GROUP + 1
                            val to = minOf(ordered.size, (g + 1) * EPISODES_PER_GROUP)
                            PillButton("$from-$to", { vm.selectEpisodeGroup(g) }, selected = g == ui.group)
                        }
                    }
                }
                val shown = ordered.drop(ui.group * EPISODES_PER_GROUP).take(EPISODES_PER_GROUP)
                val epCols = if (book) 5 else 8
                val epRows = shown.chunked(epCols)
                Column(
                    modifier = Modifier.fillMaxWidth().focusRestorer(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    epRows.forEach { rowEps ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowEps.forEachIndexed { colIdx, ep ->
                                val here = canResume && ep.index == det.resumeEpisodeIndex
                                val isLeftEdge = colIdx == 0
                                val isRightEdge = colIdx == rowEps.lastIndex
                                PillButton(
                                    text = ep.title.ifEmpty { "第${ep.index + 1}集" },
                                    onClick = { vm.playFromDetail(ep.index, resume = here) },
                                    selected = here,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusProperties {
                                            if (isLeftEdge) left = FocusRequester.Cancel
                                            if (isRightEdge) right = FocusRequester.Cancel
                                        },
                                )
                            }
                            repeat(epCols - rowEps.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
    if (det.related.isNotEmpty()) {
        item("related") {
            Column {
                SectionTitle(if (source == Mode.HONGGUO) "相关作品" else "相关推荐")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 10.dp, horizontal = 6.dp), modifier = Modifier.focusRestorer()) {
                    itemsIndexed(det.related, key = { i, it -> "${it.source.id}:${it.id}#$i" }) { _, c ->
                        MediaCardView(c, if (c.aspect == Aspect.LANDSCAPE) Aspect.LANDSCAPE else Aspect.POSTER, onClick = { vm.openDetail(c) })
                    }
                }
            }
        }
    }
}
