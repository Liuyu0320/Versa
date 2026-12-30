package com.versa.tv.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.versa.tv.core.ChannelKind
import com.versa.tv.core.Mode
import com.versa.tv.core.ModeInfo
import com.versa.tv.core.ToastLevel
import com.versa.tv.core.WebLoginSite
import com.versa.tv.player.LongPlayerScreen
import com.versa.tv.player.ShortFeedScreen
import com.versa.tv.remote.Effect
import com.versa.tv.remote.ModalKind
import com.versa.tv.remote.RemoteState
import com.versa.tv.remote.UiIntent
import com.versa.tv.remote.KeyInput
import com.versa.tv.remote.KeyPhase
import com.versa.tv.remote.RemoteKey
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors
import com.versa.tv.ui.theme.TvDims
import com.versa.tv.ui.theme.TvFeedSkeleton
import com.versa.tv.ui.theme.TvMotion
import com.versa.tv.ui.theme.VersaTvTheme
import com.versa.tv.ui.theme.accentOf
import com.versa.tv.ui.theme.liquidGlass
import java.io.File
import kotlinx.coroutines.delay

@Composable
fun AppRoot(vm: AppViewModel) {
    val isTv = LocalIsTv.current
    LaunchedEffect(Unit) {
        while (true) {
            vm.refreshDayNightClock()
            val idleMin = vm.screensaverPrefs.idleTimeoutMin
            if (idleMin > 0 && !vm.screensaverActive && !vm.isMediaActivelyPlaying()) {
                val idleMs = SystemClock.uptimeMillis() - vm.lastInteractionMs
                if (idleMs >= idleMin * 60_000L) {
                    vm.enterScreensaver()
                }
            }
            delay(10_000L)
        }
    }
    VersaTvTheme(accentOf(vm.mode, vm.modeInfo()), vm.displayPrefs) {
        val display = LocalTvDisplay.current
        val accent = LocalAccent.current
        val ground = display.groundColor
        val bgFile = remember(display.bgImagePath) {
            display.bgImagePath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
        }
        CompositionLocalProvider(LocalImageLoader provides vm.imageLoader, LocalCoverUrl provides vm::coverUrl) {
            Box(Modifier.fillMaxSize().background(ground)) {
                AppAmbientBackground(bgFile = bgFile, display = display, accent = accent)
                when (val core = vm.core) {
                    CoreUi.Starting -> StatusMessage("正在启动 Versa TV 内核…", applyOpticalOffset = false)
                    is CoreUi.Missing -> CoreProblem(
                        "这个安装包没有带内核（libversa_tv_core.so）",
                        "用 scripts/build-android-tv.sh 不带 --skip-core 重新打包后再装。\n${core.reason}",
                        vm::startCore,
                    )
                    is CoreUi.Failed -> CoreProblem("内核启动失败", core.message, vm::startCore)
                    is CoreUi.Crashed -> CoreProblem("内核上次启动时崩溃了", core.report, vm::startCore, log = true)
                    CoreUi.Ready -> ReadyRoot(vm)
                }
                ToastOverlay(vm, Modifier.align(Alignment.BottomCenter).then(if (isTv) Modifier else Modifier.safeDrawingPadding()))
                ScreensaverLayer(vm)
            }
        }
    }
}

/** Isolated full-screen ambient background using cached GPU brushes so toast/hero updates never redraw/reallocate it. */
@Composable
private fun AppAmbientBackground(
    bgFile: File?,
    display: com.versa.tv.ui.theme.TvDisplayPrefs,
    accent: Color,
) {
    val ground = display.groundColor
    if (bgFile != null) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val bgReq = remember(bgFile) {
            coil3.request.ImageRequest.Builder(ctx)
                .data(bgFile)
                .size(960, 540)
                .precision(coil3.size.Precision.INEXACT)
                .build()
        }
        val blurMod = if (!display.lowMemoryMode && display.bgGlassBlurDp > 0.5f) {
            Modifier.blur(display.bgGlassBlurDp.dp)
        } else Modifier
        val bgMod = if (blurMod === Modifier) Modifier.fillMaxSize() else Modifier.fillMaxSize().then(blurMod)
        AsyncImage(
            model = bgReq,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = bgMod,
        )
        Box(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val alpha = display.bgGlassOpacity.coerceIn(0f, 1f)
                    val veil = Brush.verticalGradient(
                        colors = listOf(
                            ground.copy(alpha = (alpha + 0.04f).coerceAtMost(1f)),
                            ground.copy(alpha = alpha),
                            ground.copy(alpha = (alpha + 0.03f).coerceAtMost(1f)),
                        ),
                    )
                    onDrawBehind { drawRect(veil) }
                },
        )
    } else {
        val ambientTint = display.palette.ambientTint
        if (ambientTint != null && !display.lowMemoryMode) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val topLeftGlow = Brush.radialGradient(
                            colors = listOf(
                                ambientTint.copy(alpha = 0.42f),
                                accent.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.12f, size.height * 0.08f),
                            radius = size.maxDimension * 0.52f,
                        )
                        val bottomRightGlow = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.20f),
                                ambientTint.copy(alpha = 0.10f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.78f, size.height * 0.76f),
                            radius = size.maxDimension * 0.48f,
                        )
                        onDrawBehind {
                            drawRect(topLeftGlow)
                            drawRect(bottomRightGlow)
                        }
                    },
            )
        }
    }
}

@Composable
private fun ToastOverlay(vm: AppViewModel, modifier: Modifier) {
    ToastHost(vm.toast, modifier)
}

@Composable
private fun ScreensaverLayer(vm: AppViewModel) {
    if (vm.screensaverActive) {
        ScreensaverOverlay(vm)
    }
}

@Composable
private fun CoreProblem(title: String, detail: String, retry: () -> Unit, log: Boolean = false) {
    val focus = remember { FocusRequester() }
    val display = LocalTvDisplay.current
    Column(
        Modifier.fillMaxSize().padding(horizontal = if (LocalIsTv.current) 120.dp else 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, color = display.textColor)
        if (log) {
            // The report can outgrow a 540dp-tall TV screen: it scrolls, and 重试 stays on screen.
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = display.dimTextColor,
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
            )
        } else {
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = display.dimTextColor, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 20.dp))
        }
        PillButton("重试", retry, Modifier.focusRequester(focus))
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
}

/** Unwraps modals to the layer underneath them. */
private fun baseOf(state: RemoteState): RemoteState = if (state is RemoteState.Modal) baseOf(state.returnTo) else state

@Composable
private fun ReadyRoot(vm: AppViewModel) {
    val isTv = LocalIsTv.current
    val remote = vm.remote
    val base = baseOf(remote)
    val holder = rememberSaveableStateHolder()
    val railFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }

    if (isTv) LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { railFocus.requestFocus() }
        vm.focusEffects.collect { effect ->
            // The target layer may be composing in this very frame.
            withFrameNanos { }
            withFrameNanos { }
            when (effect) {
                Effect.FocusRail -> runCatching { railFocus.requestFocus() }
                // A feed still loading takes focus itself through FOCUS_FIRST; other panes take it here.
                Effect.FocusContent -> {
                    val isCardFeed = vm.page == Page.FEED && vm.currentChannel()?.kind.let {
                        it != ChannelKind.DISK && it != ChannelKind.LIVE && it != ChannelKind.SOURCES
                    }
                    if (!isCardFeed) {
                        if (runCatching { contentFocus.requestFocus() }.getOrDefault(false) && vm.restoreFocusKey == FOCUS_FIRST) {
                            vm.restoreFocusKey = null
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    val browseVisible = base is RemoteState.Browse || base is RemoteState.ModePicker
    if (browseVisible) {
        holder.SaveableStateProvider("browse") {
            BrowseLayout(vm, railFocus, contentFocus, blocked = remote !is RemoteState.Browse)
        }
    }
    if (remote is RemoteState.ModePicker) ModePickerOverlay(vm)
    if (base == RemoteState.DetailSheet) holder.SaveableStateProvider("detail") { DetailScreen(vm, blocked = remote is RemoteState.Modal) }
    if (base is RemoteState.LongPlayer) LongPlayerScreen(vm, base)
    if (base is RemoteState.ShortFeed) ShortFeedScreen(vm, base)
    if (base is RemoteState.Reader) ReaderScreen(vm, base)
    if (remote is RemoteState.Modal) {
        when (remote.kind) {
            ModalKind.PHONE_REMOTE -> PhoneRemoteModal(vm)
            ModalKind.LOGIN -> LoginModal(vm)
            ModalKind.LOGOUT -> AccountModal(vm)
        }
    }
    WebLoginDialog(vm)
    StartupUpdatePromptModal(vm)
}

@Composable
private fun BrowseLayout(vm: AppViewModel, railFocus: FocusRequester, contentFocus: FocusRequester, blocked: Boolean) {
    val showRail = vm.page != Page.SETTINGS && vm.page != Page.SEARCH
    if (!LocalIsTv.current) {
        Row(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (showRail) Rail(vm, railFocus, contentFocus)
            Column(Modifier.weight(1f).fillMaxSize().padding(start = if (showRail) 8.dp else 14.dp, end = 14.dp, top = 8.dp)) {
                CinemaTopBar(vm)
                Box(Modifier.weight(1f).fillMaxWidth()) { ContentPane(vm) }
            }
        }
        return
    }
    val overscan = LocalTvDisplay.current.overscan
    var railExpanded by remember { mutableStateOf(false) }
    val activeRailFocus = remember { FocusRequester() }
    val railLogoFocus = remember { FocusRequester() }
    val topBarEntryFocus = remember { FocusRequester() }
    val contentStartPadding = if (showRail) overscan.h + TvDims.railCollapsed + TvDims.gap else overscan.h
    val opticalOffset = androidx.compose.ui.unit.DpOffset(
        x = if (showRail) -(TvDims.railCollapsed + TvDims.gap) / 2 else 0.dp,
        y = (-40).dp,
    )
    Box(
        Modifier.fillMaxSize().focusProperties {
            // While a modal or the mode picker is up, D-pad focus cannot wander into the page beneath.
            onEnter = { if (blocked) cancelFocusChange() }
        },
    ) {
        if (vm.page == Page.FEED && !vm.mode.vertical) HeroBackdrop(vm)
        CompositionLocalProvider(com.versa.tv.ui.theme.LocalOpticalCenterOffset provides opticalOffset) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(start = contentStartPadding, end = overscan.h, top = overscan.v)
                    .onFocusChanged { if (it.hasFocus) vm.intent(UiIntent.FocusedContent) },
            ) {
                CinemaTopBar(
                    vm = vm,
                    railExpanded = railExpanded,
                    logoFocus = if (showRail) railLogoFocus else null,
                    contentFocus = contentFocus,
                    topBarEntryFocus = topBarEntryFocus,
                )
                CompositionLocalProvider(
                    LocalActiveRailFocus provides if (showRail) activeRailFocus else null,
                    LocalTopBarFocus provides topBarEntryFocus,
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .focusRequester(contentFocus)
                            .focusRestorer(),
                    ) {
                        ContentPane(vm)
                    }
                }
            }
        }
        if (showRail) {
            Rail(
                vm = vm,
                requester = railFocus,
                content = contentFocus,
                logoRequester = railLogoFocus,
                topBarRequester = topBarEntryFocus,
                activeChannelRequester = activeRailFocus,
                onExpandedChange = { railExpanded = it },
            )
        }
    }
}

@Composable
private fun ContentPane(vm: AppViewModel) {
    val feedHolder = rememberSaveableStateHolder()
    val display = LocalTvDisplay.current
    AnimatedContent(
        targetState = vm.page,
        transitionSpec = {
            if (display.lowMemoryMode) {
                fadeIn(TvMotion.cinemaTween(80)) togetherWith fadeOut(TvMotion.cinemaTween(60))
            } else {
                (fadeIn(TvMotion.cinemaTween(TvMotion.PAGE_CROSSFADE_MS)) + scaleIn(initialScale = 0.985f, animationSpec = TvMotion.overlaySpring())) togetherWith
                    fadeOut(TvMotion.cinemaTween(140))
            }
        },
        label = "contentPanePage",
    ) { page ->
        when (page) {
            Page.SEARCH -> SearchPane(vm)
            Page.HISTORY -> HistoryPane(vm)
            Page.SETTINGS -> SettingsPane(vm)
            Page.COMPANION -> CompanionPane(vm)
            Page.FEED -> when (val ch = vm.channels) {
                Load.Loading -> TvFeedSkeleton(vertical = vm.mode.vertical)
                is Load.Failed -> ErrorPane(vm, ch.error) { vm.selectMode(vm.mode) }
                is Load.Ready -> {
                    val tab = vm.currentChannel()
                    if (tab == null) {
                        StatusMessage(if (ch.value.isEmpty()) "这个模式还没有频道" else "选择一个频道")
                    } else {
                        feedHolder.SaveableStateProvider(vm.feedKey(vm.mode, tab.id)) { ChannelPane(vm, tab) }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ overlays

internal val MODE_PICKER_CARD_WIDTH = 148.dp
internal val MODE_PICKER_CARD_HEIGHT = 124.dp
internal val MODE_PICKER_SUB_PILL_HEIGHT_TV = 32.dp
internal val MODE_PICKER_SUB_PILL_HEIGHT_TOUCH = 36.dp
internal val MODE_PICKER_SUB_PILL_GAP = 6.dp
internal val MODE_PICKER_H_SPACING = 16.dp
internal val MODE_PICKER_V_SPACING = 14.dp
internal const val MODE_PICKER_MAX_COLUMNS = 3

/** Columns per row for the mode picker: fits [availableWidth] without horizontal scrolling, capped at [maxColumns]. */
internal fun modePickerColumns(
    availableWidth: Dp,
    count: Int,
    cardWidth: Dp = MODE_PICKER_CARD_WIDTH,
    spacing: Dp = MODE_PICKER_H_SPACING,
    maxColumns: Int = MODE_PICKER_MAX_COLUMNS,
): Int {
    if (count <= 0) return 0
    val step = cardWidth.value + spacing.value
    val fitting = if (step <= 0f) 1 else ((availableWidth.value + spacing.value) / step).toInt().coerceAtLeast(1)
    return minOf(count, maxColumns.coerceAtLeast(1), fitting)
}

/** Splits [groups] into eagerly composed rows so every group card mounts on frame 1 (no off-screen LazyRow, #385). */
internal fun modePickerGroupRows(groups: List<ModeGroup>, availableWidth: Dp): List<List<ModeGroup>> {
    val columns = modePickerColumns(availableWidth, groups.size)
    return if (columns <= 0) emptyList() else groups.chunked(columns)
}

/** Initial focus target when opening the mode picker: the group containing [current], else the first group. */
internal fun modePickerInitialFocusGroup(groups: List<ModeGroup>, current: Mode): ModeGroup? =
    groups.firstOrNull { current in it.modes } ?: groups.firstOrNull()

/** Desktop-aligned platform display names so TV and Desktop match 1:1. */
internal fun desktopModeName(mode: Mode, fallback: String = mode.fallbackLabel): String = when (mode) {
    Mode.DOUYIN -> "抖音"
    Mode.HONGGUO -> "红果短剧"
    Mode.TIKTOK -> "TikTok"
    Mode.TVBOX -> "TVbox"
    Mode.BILI -> "Bilibili"
    Mode.YOUTUBE -> "YouTube"
    Mode.RENREN -> "Renren"
    Mode.LIVE -> "聚合直播"
    Mode.FANQIE -> "番茄小说"
    Mode.XIMALAYA -> "喜马拉雅"
}.ifEmpty { fallback }

private data class ModeCategorySection(val title: String, val modes: List<Mode>)

/**
 * 4-quadrant Mode Picker layout:
 * - Top-Left: 短视频 · 短剧 (抖音, 红果短剧, TikTok)
 * - Top-Right: 影视 (TVbox, Bilibili, YouTube, Renren)
 * - Bottom-Left: 直播 (聚合直播)
 * - Bottom-Right: 听书 (番茄小说, 喜马拉雅)
 */
private val QUADRANT_TOP_LEFT = ModeCategorySection("短视频 · 短剧", listOf(Mode.DOUYIN, Mode.HONGGUO, Mode.TIKTOK))
private val QUADRANT_TOP_RIGHT = ModeCategorySection("影视", listOf(Mode.TVBOX, Mode.BILI, Mode.YOUTUBE, Mode.RENREN))
private val QUADRANT_BOTTOM_LEFT = ModeCategorySection("直播", listOf(Mode.LIVE))
private val QUADRANT_BOTTOM_RIGHT = ModeCategorySection("听书", listOf(Mode.FANQIE, Mode.XIMALAYA))

/** Builds the deterministic 2D focus matrix matching the 4-quadrant visual grid for circular wrap-around D-pad navigation. */
internal fun modePickerFocusGrid(hiddenModes: Set<Mode>): List<List<Mode>> {
    val tl = QUADRANT_TOP_LEFT.modes.filter { it !in hiddenModes }
    val tr = QUADRANT_TOP_RIGHT.modes.filter { it !in hiddenModes }
    val bl = QUADRANT_BOTTOM_LEFT.modes.filter { it !in hiddenModes }
    val br = QUADRANT_BOTTOM_RIGHT.modes.filter { it !in hiddenModes }
    val row0 = tl.take(2) + tr.take(2)
    val row1 = tl.drop(2) + tr.drop(2)
    val row2 = bl + br
    return listOf(row0, row1, row2).filter { it.isNotEmpty() }
}

/** Circular 4-way D-pad wrap-around navigation inside the 4-quadrant mode picker. */
internal fun modePickerWrapTarget(grid: List<List<Mode>>, current: Mode, direction: RemoteKey): Mode? {
    if (grid.isEmpty()) return null
    val rIdx = grid.indexOfFirst { current in it }
    if (rIdx < 0) return grid.first().firstOrNull()
    val row = grid[rIdx]
    val cIdx = row.indexOf(current)
    return when (direction) {
        RemoteKey.RIGHT -> row[(cIdx + 1) % row.size]
        RemoteKey.LEFT -> row[(cIdx - 1 + row.size) % row.size]
        RemoteKey.DOWN -> {
            val nextRow = grid[(rIdx + 1) % grid.size]
            val ratio = if (row.size <= 1) 0f else cIdx.toFloat() / (row.size - 1)
            val targetCol = (ratio * (nextRow.size - 1)).toInt().coerceIn(0, nextRow.lastIndex)
            nextRow[targetCol]
        }
        RemoteKey.UP -> {
            val prevRow = grid[(rIdx - 1 + grid.size) % grid.size]
            val ratio = if (row.size <= 1) 0f else cIdx.toFloat() / (row.size - 1)
            val targetCol = (ratio * (prevRow.size - 1)).toInt().coerceIn(0, prevRow.lastIndex)
            prevRow[targetCol]
        }
        else -> null
    }
}

private fun modeStatusText(info: ModeInfo): String = when {
    !info.ready -> "未就绪"
    info.needsProxy -> "需要代理"
    info.signedIn -> "已登录"
    info.needsLogin -> "需要登录"
    else -> "免登录"
}

@Composable
private fun ModePickerOverlay(vm: AppViewModel) {
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    val hidden = vm.hiddenModes
    val tl = remember(hidden) { QUADRANT_TOP_LEFT.copy(modes = QUADRANT_TOP_LEFT.modes.filter { it !in hidden }) }
    val tr = remember(hidden) { QUADRANT_TOP_RIGHT.copy(modes = QUADRANT_TOP_RIGHT.modes.filter { it !in hidden }) }
    val bl = remember(hidden) { QUADRANT_BOTTOM_LEFT.copy(modes = QUADRANT_BOTTOM_LEFT.modes.filter { it !in hidden }) }
    val br = remember(hidden) { QUADRANT_BOTTOM_RIGHT.copy(modes = QUADRANT_BOTTOM_RIGHT.modes.filter { it !in hidden }) }
    val focusGrid = remember(hidden) { modePickerFocusGrid(hidden) }
    val allVisible = remember(focusGrid) { focusGrid.flatten() }
    val requesters = remember(allVisible) { allVisible.associateWith { FocusRequester() } }
    val targetMode = if (vm.mode in allVisible) vm.mode else allVisible.firstOrNull()
    val targetFocus = targetMode?.let { requesters[it] }
    val fallbackFocus = allVisible.firstOrNull()?.let { requesters[it] }
    val scrim = if (display.isLight) Color(0xDCE8EEF5) else Color(0xEB080A12)

    fun pick(m: Mode) {
        vm.chooseMode(m)
        vm.intent(UiIntent.ModeChosen)
    }

    fun onWrapKey(current: Mode, key: Key): Boolean {
        val dir = when (key) {
            Key.DirectionLeft -> RemoteKey.LEFT
            Key.DirectionRight -> RemoteKey.RIGHT
            Key.DirectionUp -> RemoteKey.UP
            Key.DirectionDown -> RemoteKey.DOWN
            else -> return false
        }
        val next = modePickerWrapTarget(focusGrid, current, dir) ?: return false
        runCatching { requesters[next]?.requestFocus() }
        return true
    }

    OverlayFrame(scrim, { vm.onKey(KeyInput(RemoteKey.BACK, KeyPhase.DOWN)) }) {
        val overscan = display.overscan
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isTv) overscan.h + 16.dp else 12.dp, vertical = if (isTv) overscan.v + 12.dp else 12.dp)
                .pointerInput(Unit) { detectTapGestures {} }
                .then(if (targetFocus != null) Modifier.focusRestorer(targetFocus) else Modifier),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Top half: Left = 短视频 · 短剧 | Right = 影视
            Row(
                modifier = Modifier.weight(1.35f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ModeQuadrantBox(
                    vm = vm,
                    section = tl,
                    requesters = requesters,
                    onPick = ::pick,
                    onWrapKey = ::onWrapKey,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                ModeQuadrantBox(
                    vm = vm,
                    section = tr,
                    requesters = requesters,
                    onPick = ::pick,
                    onWrapKey = ::onWrapKey,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
            // Bottom half: Left = 直播 | Right = 听书
            Row(
                modifier = Modifier.weight(0.95f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ModeQuadrantBox(
                    vm = vm,
                    section = bl,
                    requesters = requesters,
                    onPick = ::pick,
                    onWrapKey = ::onWrapKey,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                ModeQuadrantBox(
                    vm = vm,
                    section = br,
                    requesters = requesters,
                    onPick = ::pick,
                    onWrapKey = ::onWrapKey,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
    if (isTv) LaunchedEffect(targetMode) {
        if (targetFocus != null) {
            repeat(3) {
                withFrameNanos { }
                if (runCatching { targetFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
        if (fallbackFocus != null && fallbackFocus !== targetFocus) {
            withFrameNanos { }
            runCatching { fallbackFocus.requestFocus() }
        }
    }
}

@Composable
private fun ModeQuadrantBox(
    vm: AppViewModel,
    section: ModeCategorySection,
    requesters: Map<Mode, FocusRequester>,
    onPick: (Mode) -> Unit,
    onWrapKey: (Mode, Key) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val display = LocalTvDisplay.current
    Column(
        modifier = modifier
            .liquidGlass(shape = RoundedCornerShape(22.dp), isLight = display.isLight)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = section.title,
            style = MaterialTheme.typography.titleMedium,
            color = display.textColor,
        )
        val rows = section.modes.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { mode ->
                        ModeCardTile(
                            vm = vm,
                            mode = mode,
                            requester = requesters.getValue(mode),
                            onPick = onPick,
                            onWrapKey = onWrapKey,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (row.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeCardTile(
    vm: AppViewModel,
    mode: Mode,
    requester: FocusRequester,
    onPick: (Mode) -> Unit,
    onWrapKey: (Mode, Key) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val display = LocalTvDisplay.current
    val info = vm.modeInfo(mode)
    val accent = accentOf(mode, info)
    val active = vm.mode == mode
    CompositionLocalProvider(LocalAccent provides accent) {
        TvSurface(
            onClick = { onPick(mode) },
            modifier = modifier
                .height(82.dp)
                .focusRequester(requester)
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown) onWrapKey(mode, e.key) else false
                },
            shape = RoundedCornerShape(TvDims.cardRadius),
            specularSheen = true,
            container = if (active) accent.copy(alpha = if (display.isLight) 0.18f else 0.24f) else display.surfaceColor,
        ) {
            Row(
                Modifier
                    .fillMaxSize()
                    .border(
                        width = 1.dp,
                        color = if (active) accent.copy(alpha = 0.55f) else display.glassBorderColor,
                        shape = RoundedCornerShape(TvDims.cardRadius),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(
                    painterResource(mode.icon),
                    contentDescription = desktopModeName(mode, info.label),
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)),
                )
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = desktopModeName(mode, info.label),
                            style = MaterialTheme.typography.titleSmall,
                            color = display.textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (active) {
                            Box(Modifier.size(8.dp).background(accent, CircleShape))
                        }
                    }
                    Text(
                        text = modeStatusText(info),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (info.signedIn) TvColors.ok else display.dimTextColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlayFrame(color: Color, onClose: () -> Unit, content: @Composable () -> Unit) {
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    var shown by remember { mutableStateOf(display.lowMemoryMode) }
    LaunchedEffect(Unit) { shown = true }
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = TvMotion.cinemaTween(TvMotion.OVERLAY_FADE_MS),
        label = "overlayAlpha",
    )
    val scale by animateFloatAsState(
        targetValue = if (shown) 1f else 0.94f,
        animationSpec = TvMotion.overlaySpring(),
        label = "overlayScale",
    )
    Box(Modifier.fillMaxSize().background(color.copy(alpha = color.alpha * alpha)), contentAlignment = Alignment.Center) {
        val backdrop = Modifier.matchParentSize()
        if (isTv) Box(backdrop.tvPointerClick(onClick = onClose))
        else Box(backdrop.pointerInput(onClose) { detectTapGestures { onClose() } })
        Box(
            modifier = (if (isTv) Modifier else Modifier.safeDrawingPadding().padding(16.dp))
                .graphicsLayer {
                    this.alpha = alpha
                    scaleX = scale
                    scaleY = scale
                },
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@Composable
private fun ModalFrame(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val close = remember { FocusRequester() }
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    val scrim = if (display.isLight) Color(0xCCE8EEF5) else Color(0xEB000000)
    val modalShape = RoundedCornerShape(TvDims.modalRadius)
    OverlayFrame(scrim, onClose) {
        Column(
            Modifier.width(620.dp)
                .background(display.surfaceColor, modalShape)
                .border(1.dp, display.glassBorderColor, modalShape)
                .pointerInput(Unit) { detectTapGestures {} }
                .then(if (isTv) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(if (isTv) 28.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = display.textColor)
            content()
            PillButton("关闭", onClose, Modifier.focusRequester(close))
        }
    }
    if (isTv) LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { close.requestFocus() }
    }
}

@Composable
private fun AccountModal(vm: AppViewModel) {
    val mode = vm.accountMode
    val display = LocalTvDisplay.current
    ModalFrame(desktopModeName(mode, vm.modeInfo(mode).label), vm::closeModal) {
        val account = vm.auth.modes[mode.id]?.account.orEmpty()
        Text(account.ifBlank { "已登录" }, color = display.textColor)
        PillButton("退出登录", { vm.logout(mode) })
    }
}

@Composable
private fun PhoneRemoteModal(vm: AppViewModel) {
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val loginMode = vm.phoneRemoteLoginMode
    val loginLabel = loginMode?.let { desktopModeName(it, vm.modeInfo(it).label) }
    val title = if (loginLabel != null) "登录 $loginLabel" else "手机扫码助手"
    val activeUrl = vm.effectiveRemoteWebUrl
    val activeHost = extractUrlHost(activeUrl)
    val emulatorNat = isEmulatorNatIp(activeHost)
    val candidateIps = remember(vm.remoteCandidateIps, vm.remoteWebUrl) {
        val coreHost = extractUrlHost(vm.remoteWebUrl)
        (vm.remoteCandidateIps + listOfNotNull(coreHost.takeIf { it.isNotBlank() && it != "127.0.0.1" }))
            .distinct()
    }
    var customOpen by remember { mutableStateOf(false) }
    var customInput by remember(vm.customRemoteHost) { mutableStateOf(vm.customRemoteHost) }

    ModalFrame(title, vm::closeModal) {
        when {
            activeUrl.isEmpty() -> Text("内核没有开启局域网助手", color = display.dimTextColor)
            !phoneCanReach(activeUrl) -> Text(
                "电视还没有局域网地址，手机扫码会连不上。请确认电视已连上 Wi-Fi 或网线，再点「重新获取地址」。",
                style = MaterialTheme.typography.bodyMedium,
                color = TvColors.danger,
            )
            else -> Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode(activeUrl, 196.dp)
                Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.weight(1f)) {
                    if (emulatorNat) {
                        Text(
                            "检测到模拟器内网地址（$activeHost），手机无法直连该地址。请在真机电视/投影仪上直接扫码，或点下方「自定义 IP」填入电脑局域网 IP（需转发端口 18962）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFD97706),
                        )
                    } else if (loginLabel != null) {
                        Text("$loginLabel 暂不支持直接扫码，可用以下两种方式登录：", style = MaterialTheme.typography.bodyMedium, color = display.textColor)
                        listOf(
                            "手机扫码打开遥控页 → 切到「导入登录」→ 选择「$loginLabel」粘贴 Cookie",
                            "或在「设置 → 平台 → 桌面伴侣」一键同步电脑上已登录的账号",
                        ).forEach {
                            Text("· $it", style = MaterialTheme.typography.bodySmall, color = display.dimTextColor)
                        }
                    } else {
                        Text("手机与电视连同一 Wi-Fi，扫码直开（无需装 App）：", style = MaterialTheme.typography.bodyMedium, color = display.textColor)
                        listOf("推送中文搜索 / 粘贴视频链接直达播放", "添加 TVBox 订阅、网盘、直播源与代理", "手机遥控器与导入平台 Cookie").forEach {
                            Text("· $it", style = MaterialTheme.typography.bodySmall, color = display.dimTextColor)
                        }
                    }
                    Text(
                        activeUrl,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = accent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!emulatorNat) {
                        Text(
                            "连不上请确认手机与电视在同一 Wi-Fi（非访客网络），且手机已关闭代理/VPN。",
                            style = MaterialTheme.typography.labelSmall,
                            color = display.dimTextColor,
                        )
                    }
                }
            }
        }
        if (candidateIps.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("切换网卡：", style = MaterialTheme.typography.labelSmall, color = display.dimTextColor)
                candidateIps.take(3).forEach { ip ->
                    PillButton(
                        text = ip,
                        onClick = { vm.selectRemoteHost(ip) },
                        selected = activeHost == ip,
                    )
                }
            }
        }
        if (customOpen) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BasicTextField(
                    value = customInput,
                    onValueChange = { customInput = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = display.textColor, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (customInput.isNotBlank()) {
                            vm.selectRemoteHost(customInput)
                            customOpen = false
                        }
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .background(display.groundColor, RoundedCornerShape(10.dp))
                        .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    decorationBox = { inner ->
                        if (customInput.isEmpty()) {
                            Text("输入局域网 IP，例如 192.168.1.100", style = MaterialTheme.typography.bodySmall, color = display.faintTextColor)
                        }
                        inner()
                    },
                )
                PillButton("应用", {
                    if (customInput.isNotBlank()) {
                        vm.selectRemoteHost(customInput)
                        customOpen = false
                    }
                }, selected = true)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (loginMode != null) {
                PillButton("去桌面伴侣同步", {
                    vm.openSettings(SettingsCategory.PLATFORMS_ACCOUNTS, SettingsSubPage.COMPANION)
                }, selected = true)
                if (WebLoginSite.forMode(loginMode) != null) {
                    PillButton("网页登录", {
                        vm.closeModal()
                        vm.startLogin(loginMode, preferWeb = true)
                    })
                }
            }
            if (activeUrl.isNotEmpty()) {
                PillButton("重新获取地址", vm::refreshRemoteUrl)
                PillButton(if (customOpen) "收起自定义" else "自定义 IP", { customOpen = !customOpen })
                if (vm.customRemoteHost.isNotBlank()) {
                    PillButton("恢复自动", vm::clearCustomRemoteHost)
                }
            }
        }
    }
}

@Composable
private fun StartupUpdatePromptModal(vm: AppViewModel) {
    if (vm.updatePromptDismissed) return
    if (vm.remote !is RemoteState.Browse || vm.page == Page.SETTINGS) return
    val u = vm.update
    val release = u.release ?: return
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val primaryFocus = remember { FocusRequester() }
    val dismissFocus = remember { FocusRequester() }
    LaunchedEffect(release.latest) {
        withFrameNanos { }
        runCatching { primaryFocus.requestFocus() }
    }
    ModalFrame("发现新版本 v${release.latest.removePrefix("v")}", { vm.updatePromptDismissed = true }) {
        Column(
            modifier = Modifier.width(480.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "当前版本 v${release.current.removePrefix("v")} · 支持国内多镜像自动下载与覆盖安装（保留所有数据）",
                style = MaterialTheme.typography.bodySmall,
                color = display.dimTextColor,
            )
            val notes = release.notes.trim()
            if (notes.isNotEmpty()) {
                Text(
                    notes.lines().take(5).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = display.textColor,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (u) {
                is UpdateUi.Downloading -> {
                    val frac = if (u.total > 0) (u.done.toFloat() / u.total).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().height(6.dp).background(display.surfaceHighColor, RoundedCornerShape(3.dp))) {
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(accent, RoundedCornerShape(3.dp)))
                    }
                    Text(
                        if (u.total > 0) "正在下载 ${(frac * 100).toInt()}%…" else "正在下载更新包…",
                        style = MaterialTheme.typography.bodySmall,
                        color = display.dimTextColor,
                    )
                }
                is UpdateUi.Ready -> Text(
                    if (u.needsPermission) "请先允许「安装未知应用」权限，返回后自动安装。" else "更新包已校验就绪，点击立即安装。",
                    style = MaterialTheme.typography.bodySmall,
                    color = accent,
                )
                is UpdateUi.Failed -> Text(u.message, style = MaterialTheme.typography.bodySmall, color = TvColors.danger)
                else -> Unit
            }
            val (btnLabel, btnAction) = when (u) {
                is UpdateUi.Downloading -> "取消下载" to { vm.cancelUpdate() }
                is UpdateUi.Ready -> when {
                    u.needsPermission -> "去允许安装" to { vm.allowInstalls() }
                    u.installing -> "准备安装中…" to {}
                    else -> "立即安装" to { vm.installUpdate() }
                }
                is UpdateUi.Failed -> "重试下载" to { vm.downloadUpdate() }
                else -> "立即更新" to { vm.downloadUpdate() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(
                    text = btnLabel,
                    onClick = btnAction,
                    modifier = Modifier
                        .focusRequester(primaryFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                            left = FocusRequester.Cancel
                            right = dismissFocus
                        },
                    selected = true,
                )
                PillButton(
                    text = "稍后再说",
                    onClick = { vm.updatePromptDismissed = true },
                    modifier = Modifier
                        .focusRequester(dismissFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                            left = primaryFocus
                            right = FocusRequester.Cancel
                        },
                )
            }
        }
    }
}

@Composable
private fun LoginModal(vm: AppViewModel) {
    val login = vm.login ?: return
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    ModalFrame("扫码登录 ${desktopModeName(login.mode, vm.modeInfo(login.mode).label)}", vm::closeLogin) {
        when (val s = login.start) {
            Load.Loading -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    com.versa.tv.ui.theme.FlipHourglassLoader(size = 38.dp)
                    Text("正在获取二维码…", color = display.dimTextColor)
                }
            }
            is Load.Failed -> Text(s.error.message, color = TvColors.danger)
            is Load.Ready -> {
                val q = s.value
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    val code = q.qrUrl.ifEmpty { q.verificationUrl }
                    if (code.isNotEmpty() && !login.retry) QrCode(code, 220.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.width(300.dp)) {
                        if (q.userCode.isNotEmpty()) {
                            Text("设备码", style = MaterialTheme.typography.labelMedium, color = display.dimTextColor)
                            Text(q.userCode, style = MaterialTheme.typography.displaySmall, color = LocalAccent.current)
                            if (q.verificationUrl.isNotEmpty()) Text(q.verificationUrl, style = MaterialTheme.typography.bodySmall, color = display.dimTextColor)
                        }
                        Text(q.hint.ifEmpty { "打开对应 App 扫一扫" }, style = MaterialTheme.typography.bodyMedium, color = display.textColor)
                        Text(login.message.ifEmpty { "等待扫码…" }, style = MaterialTheme.typography.bodySmall, color = display.dimTextColor)
                    }
                }
            }
        }
        if (login.retry || login.start is Load.Failed) {
            PillButton("刷新二维码", { vm.startLogin(login.mode, preferWeb = !isTv) })
        }
    }
}

@Composable
private fun ToastHost(toast: ToastUi?, modifier: Modifier) {
    val display = LocalTvDisplay.current
    AnimatedVisibility(
        visible = toast != null,
        modifier = modifier.padding(bottom = if (LocalIsTv.current) 48.dp else 16.dp),
        enter = fadeIn(TvMotion.cinemaTween(200)) + slideInVertically(TvMotion.overlaySpring()) { it / 2 },
        exit = fadeOut(TvMotion.cinemaTween(160)) + slideOutVertically(TvMotion.cinemaTween(160)) { it / 3 },
    ) {
        val t = toast ?: return@AnimatedVisibility
        val tint = when (t.level) {
            ToastLevel.ERROR -> Color(0xFFDC2626)
            ToastLevel.WARN -> Color(0xFFD97706)
            ToastLevel.INFO -> Color.Unspecified
        }
        val bgColor = when (t.level) {
            ToastLevel.ERROR -> Color(0xF0B91C1C)
            ToastLevel.WARN -> Color(0xF092400E)
            ToastLevel.INFO -> if (display.isLight) Color(0xF0111827) else Color(0xEB1C2030)
        }
        Text(
            t.message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            modifier = Modifier
                .background(bgColor, RoundedCornerShape(50))
                .liquidGlass(shape = RoundedCornerShape(50), isLight = false, tint = tint)
                .padding(horizontal = 26.dp, vertical = 12.dp),
        )
    }
}

@Composable
fun ErrorPane(vm: AppViewModel, error: com.versa.tv.core.ErrorDetail, autoFocus: Boolean = false, retry: () -> Unit) {
    if (error.code == NEED_SOURCE) {
        StatusMessage(
            error.message.ifEmpty { "还没有添加片源" }, Modifier.fillMaxSize(),
            "去片源管理", vm::openSources, autoFocus, secondLabel = "用手机添加", onSecond = vm::openPhoneRemote,
        )
        return
    }
    val isTv = LocalIsTv.current
    val webLogin = !isTv && WebLoginSite.forMode(vm.mode) != null
    val loginLabel = when {
        webLogin -> "网页登录"
        !modeSupportsQrLogin(vm.mode) -> "登录 ${vm.modeInfo(vm.mode).label}"
        else -> "扫码登录"
    }
    val (label, action) = when (error.action) {
        com.versa.tv.core.ErrorAction.LOGIN -> loginLabel to { vm.startLogin(vm.mode, preferWeb = !isTv) }
        com.versa.tv.core.ErrorAction.PROXY -> "用手机填写代理" to { vm.openPhoneRemote() }
        com.versa.tv.core.ErrorAction.COMPANION -> "连接桌面伴侣" to { vm.showPage(Page.COMPANION) }
        else -> "重试" to retry
    }
    StatusMessage(error.message.ifEmpty { "加载失败" }, Modifier.fillMaxSize(), label, action, autoFocus)
}
