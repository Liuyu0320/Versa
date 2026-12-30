package com.versa.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.versa.tv.core.Aspect
import com.versa.tv.core.Mode
import com.versa.tv.core.TvSettings
import com.versa.tv.core.TvUpdate
import com.versa.tv.core.WebLoginSite
import androidx.compose.foundation.shape.CircleShape
import com.versa.tv.ui.theme.CUSTOM_ACCENT_SWATCHES
import com.versa.tv.ui.theme.CinemaDisplayProfile
import com.versa.tv.ui.theme.LiquidGooeySwitch
import com.versa.tv.ui.theme.LiquidMetaballVerticalDockIndicator
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.OverscanPreset
import com.versa.tv.ui.theme.TvColors
import com.versa.tv.ui.theme.TvMotion
import com.versa.tv.ui.theme.liquidGlass
import com.versa.tv.ui.theme.liquidGlassRim
import com.versa.tv.ui.theme.parseHex
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ------------------------------------------------------------------ history

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryPane(vm: AppViewModel) {
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("历史记录", style = MaterialTheme.typography.headlineSmall, color = display.textColor)
        }
        when (val h = vm.history) {
            Load.Loading -> StatusMessage("加载中…")
            is Load.Failed -> ErrorPane(vm, h.error, retry = vm::refreshHistory)
            is Load.Ready -> if (h.value.isEmpty()) {
                StatusMessage("还没有观看记录")
            } else {
                val railFocus = LocalActiveRailFocus.current
                val topBarFocus = LocalTopBarFocus.current
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val columns = if (isTv) 4 else tabletColumns(maxWidth - 12.dp, cardWidth(Aspect.LANDSCAPE), 16.dp)
                    CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.4f)) {
                        val deduped = remember(h.value) { h.value.distinctBy { "${it.source.id}:${it.id}" } }
                        LazyVerticalGrid(
                            GridCells.Fixed(columns),
                            Modifier.fillMaxSize().focusRestorer(),
                            contentPadding = PaddingValues(top = 16.dp, bottom = if (isTv) 120.dp else 20.dp, start = 6.dp, end = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(deduped, key = { _, c -> "${c.source.id}:${c.id}" }) { i, card ->
                                val focusKey = "history/${card.source.id}/${card.id}"
                                val isTopRow = i < columns
                                val isLeftEdge = i % columns == 0
                                val isRightEdge = (i % columns == columns - 1) || (i == deduped.lastIndex)
                                val isBottomRow = i >= deduped.size - columns
                                MediaCardView(
                                    card.copy(badge = card.badge.ifEmpty { vm.modeInfo(card.source).label }),
                                    Aspect.LANDSCAPE,
                                    width = null,
                                    onClick = { vm.openCard(card) },
                                    onLongClick = { vm.deleteHistory(card) },
                                    onFocused = { vm.onCardFocused(card, focusKey) },
                                    restoreFocus = vm.restoreFocusKey == focusKey,
                                    onRestored = { vm.restoreFocusKey = null },
                                    modifier = Modifier.focusProperties {
                                        if (isTopRow && topBarFocus != null) up = topBarFocus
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
    }
}

// ------------------------------------------------------------------ settings

private fun <T> cycle(options: List<T>, current: T): T = options[(options.indexOf(current) + 1).mod(options.size)]

private fun pct(v: Float) = "${(v * 100).toInt()}%"

/** Settings.PreferredQuality's values (internal/core qualityRank), "" for 自动 (Douyin's 智能). */
private val PREFERRED_QUALITIES = listOf("", "4K", "2K", "1080P", "720P", "540P")

internal enum class SettingsCategory(
    val title: String,
    val fullTitle: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    APPEARANCE("外观", "外观与显示", "主题风格、自由调色、安全区边距与时钟显示", Icons.Outlined.Palette),
    PLAYBACK("播放", "播放与画质", "启动平台、连播跳片头及短视频偏好设置", Icons.Outlined.PlayCircle),
    DANMAKU_SUBTITLE("字幕", "弹幕与字幕", "弹幕密度字号与双语字幕样式调节", Icons.Outlined.Subtitles),
    SOURCES("片源", "片源与内容", "全源聚合、成人内容限制与公开片源社区汇总", Icons.Outlined.VideoLibrary),
    PLATFORMS_ACCOUNTS("平台", "平台与账号", "桌面伴侣、网络代理、账号登录及平台显示开关", Icons.Outlined.Apps),
    SYSTEM("系统", "系统与关于", "老设备性能优化、版本信息与软件内自动更新", Icons.Outlined.Info),
}

/** Pure-Kotlin HSV (h in 0..360, s in 0..1, v in 0..1) -> "#RRGGBB" conversion for custom theme colors. */
internal fun hsvToHex(h: Float, s: Float, v: Float): String {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val value = v.coerceIn(0f, 1f)
    val c = value * sat
    val x = c * (1f - abs((hue / 60f) % 2f - 1f))
    val m = value - c
    val (r1, g1, b1) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return "#%02X%02X%02X".format(r, g, b)
}

/** Pure-Kotlin "#RRGGBB" -> HSV Triple(h in 0..360, s in 0..1, v in 0..1). */
internal fun hexToHsv(hex: String): Triple<Float, Float, Float> {
    val clean = hex.trim().removePrefix("#")
    val rgb = clean.takeLast(6).toIntOrNull(16) ?: 0x38BDF8
    val r = ((rgb shr 16) and 0xFF) / 255f
    val g = ((rgb shr 8) and 0xFF) / 255f
    val b = (rgb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val h = when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val s = if (max == 0f) 0f else delta / max
    return Triple(h, s, max)
}

internal data class PlatformSettingsVisibility(
    val showShortVideoQuality: Boolean,
    val showShortVideoSkipLive: Boolean,
    val showTikTokRegion: Boolean,
    val accountModes: List<Mode>,
)

internal fun platformSettingsVisibility(hiddenModes: Set<Mode>): PlatformSettingsVisibility {
    val shortVideoVisible = Mode.DOUYIN !in hiddenModes || Mode.TIKTOK !in hiddenModes
    return PlatformSettingsVisibility(
        showShortVideoQuality = shortVideoVisible,
        showShortVideoSkipLive = shortVideoVisible,
        showTikTokRegion = Mode.TIKTOK !in hiddenModes,
        accountModes = accountSettingsModes(hiddenModes),
    )
}

internal fun shortVideoSettingsHeader(hiddenModes: Set<Mode>): String = when {
    Mode.DOUYIN !in hiddenModes && Mode.TIKTOK !in hiddenModes -> "抖音 / TikTok"
    Mode.DOUYIN !in hiddenModes -> "抖音"
    else -> "TikTok"
}

internal fun nextDefaultMode(current: Mode, hiddenModes: Set<Mode>): Mode {
    val visible = ModeGroup.visibleModes(hiddenModes)
    if (visible.isEmpty()) return current
    val idx = visible.indexOf(current)
    return if (idx < 0) visible.first() else visible[(idx + 1).mod(visible.size)]
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsPane(vm: AppViewModel) {
    val display = LocalTvDisplay.current
    AnimatedContent(
        targetState = vm.settingsSubPage,
        transitionSpec = {
            if (display.lowMemoryMode) {
                fadeIn(TvMotion.cinemaTween(80)) togetherWith fadeOut(TvMotion.cinemaTween(60))
            } else {
                val forward = targetState != SettingsSubPage.MAIN
                (fadeIn(TvMotion.cinemaTween(220)) + slideInHorizontally(TvMotion.overlaySpring()) { if (forward) 36 else -36 }) togetherWith
                    fadeOut(TvMotion.cinemaTween(140))
            }
        },
        label = "settingsSubPage",
    ) { subPage ->
        when (subPage) {
            SettingsSubPage.THEMES -> ThemeSettingsSubPane(vm)
            SettingsSubPage.SCREENSAVER -> ScreensaverSettingsSubPane(vm)
            SettingsSubPage.COMPANION -> CompanionPane(vm)
            SettingsSubPage.MAIN -> SettingsMainPane(vm)
        }
    }
}

/**
 * Apple TV two-column Settings layout:
 * Left narrow floating Liquid Glass capsule dock holds all 6 categories (icon above compact label),
 * while the right panel presents a clean 2-column Liquid Glass card grid with deterministic Left/Right focus routing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsMainPane(vm: AppViewModel) {
    val s = vm.settings
    val hidden = vm.hiddenModes
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val category = vm.settingsCategory
    var pendingTab by remember { mutableStateOf<SettingsCategory?>(null) }
    val tabRequesters = remember { SettingsCategory.entries.associateWith { FocusRequester() } }
    val detailFocus = remember { FocusRequester() }
    fun set(t: (TvSettings) -> TvSettings) = vm.updateSettings(t)

    if (isTv) {
        LaunchedEffect(pendingTab) {
            val next = pendingTab ?: return@LaunchedEffect
            delay(80L)
            if (vm.settingsCategory != next) {
                vm.settingsCategory = next
                vm.sourceSubPage = SourceSubPage.NONE
            }
        }
    }
    LaunchedEffect(category) {
        if (category == SettingsCategory.SOURCES && vm.sources !is Load.Ready) {
            vm.refreshSources()
        }
    }

    val leftToDock: () -> Boolean = {
        runCatching { tabRequesters.getValue(category).requestFocus() }
        true
    }

    Row(
        modifier = Modifier.fillMaxSize().padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 26.dp else 14.dp),
    ) {
        // Left narrow floating Liquid Glass capsule dock matching outer Home Rail dimensions (56dp capsule, 48x50dp items)
        Box(
            modifier = Modifier
                .width(60.dp)
                .fillMaxHeight()
                .padding(bottom = if (isTv) 16.dp else 8.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            val tabCount = SettingsCategory.entries.size
            val selectedTabIdx = SettingsCategory.entries.indexOf(category).coerceAtLeast(0)
            var focusedTabIdx by remember { mutableStateOf(-1) }
            var dockFlowing by remember { mutableStateOf(false) }
            val indicatorTabIdx = if (focusedTabIdx in 0 until tabCount) focusedTabIdx else selectedTabIdx
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .liquidGlass(shape = RoundedCornerShape(28.dp), isLight = display.isLight)
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            ) {
                LiquidMetaballVerticalDockIndicator(
                    selectedIndex = indicatorTabIdx,
                    itemCount = tabCount,
                    itemHeight = 50.dp,
                    itemSpacing = 4.dp,
                    pillWidth = 48.dp,
                    cornerRadius = 18.dp,
                    onFlowingChange = { dockFlowing = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp * tabCount + 4.dp * (tabCount - 1)),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusGroup()
                        .focusRestorer(tabRequesters.getValue(category)),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SettingsCategory.entries.forEachIndexed { idx, tab ->
                        val selected = category == tab
                        var focused by remember { mutableStateOf(false) }
                        val active = selected || focused
                        TvSurface(
                            onClick = {
                                pendingTab = null
                                vm.settingsCategory = tab
                                vm.sourceSubPage = SourceSubPage.NONE
                            },
                            onFocus = { f ->
                                focused = f
                                if (f) {
                                    focusedTabIdx = idx
                                    if (isTv) pendingTab = tab
                                } else {
                                    if (focusedTabIdx == idx) focusedTabIdx = -1
                                    if (pendingTab == tab) pendingTab = null
                                }
                            },
                            modifier = Modifier
                                .width(48.dp)
                                .height(50.dp)
                                .focusRequester(tabRequesters.getValue(tab))
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) {
                                        pendingTab?.let { pt ->
                                            pendingTab = null
                                            if (vm.settingsCategory != pt) {
                                                vm.settingsCategory = pt
                                                vm.sourceSubPage = SourceSubPage.NONE
                                            }
                                        }
                                        runCatching { detailFocus.requestFocus() }
                                        true
                                    } else false
                                },
                            shape = RoundedCornerShape(18.dp),
                            focusScale = 1.0f,
                            showFlowlight = !dockFlowing,
                            container = Color.Transparent,
                            focusedContainer = Color.Transparent,
                        ) {
                            Column(
                                Modifier.fillMaxSize().padding(vertical = 5.dp, horizontal = 2.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Image(
                                    tab.icon,
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(if (active) accent else display.dimTextColor),
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    tab.title,
                                    fontSize = 10.5.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) accent else display.dimTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Right grouped 2-column Settings detail panel
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(end = if (isTv) 24.dp else 0.dp),
        ) {
            key(category) {
                if (category == SettingsCategory.SOURCES) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .focusRequester(detailFocus)
                            .focusRestorer(),
                    ) {
                        SourcesPane(vm, embeddedInSettings = true)
                    }
                } else {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.38f)) {
                        LazyColumn(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .focusRequester(detailFocus)
                                .focusRestorer(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp).let {
                                PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = if (isTv) 100.dp else 20.dp)
                            },
                        ) {
                            when (category) {
                                SettingsCategory.APPEARANCE -> appearanceSettingsItems(vm, leftToDock)
                                SettingsCategory.PLAYBACK -> playbackSettingsItems(vm, s, hidden, ::set, leftToDock)
                                SettingsCategory.DANMAKU_SUBTITLE -> danmakuSubtitleSettingsItems(s, ::set, leftToDock)
                                SettingsCategory.SOURCES -> Unit
                                SettingsCategory.PLATFORMS_ACCOUNTS -> platformAccountSettingsItems(vm, s, hidden, isTv, ::set, leftToDock)
                                SettingsCategory.SYSTEM -> systemSettingsItems(vm, leftToDock)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.leftEdgeBackToDock(onLeftEdge: () -> Boolean): Modifier =
    onKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) onLeftEdge() else false
    }

private data class SettingsGridEntry(
    val key: String,
    val content: @Composable (Modifier) -> Unit,
)

private fun LazyListScope.settingsTwoColGrid(
    prefix: String,
    entries: List<SettingsGridEntry>,
    onLeftEdge: () -> Boolean,
) {
    val rows = entries.chunked(2)
    rows.forEachIndexed { rowIdx, pair ->
        item(key = "$prefix-r-$rowIdx-${pair.first().key}") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val singleCol = pair.size == 1
                pair[0].content(
                    Modifier
                        .weight(1f)
                        .leftEdgeBackToDock(onLeftEdge)
                        .then(if (singleCol) Modifier.focusProperties { right = FocusRequester.Cancel } else Modifier),
                )
                if (pair.size > 1) {
                    pair[1].content(
                        Modifier
                            .weight(1f)
                            .focusProperties { right = FocusRequester.Cancel },
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private fun LazyListScope.appearanceSettingsItems(vm: AppViewModel, onLeftEdge: () -> Boolean) {
    val d = vm.displayPrefs
    val themeSummary = if (d.autoDayNight) {
        "自动 · ${d.dayProfile.label} / ${d.nightProfile.label} ›"
    } else {
        val accentName = when {
            d.customAccentHex.isBlank() -> "跟随主题"
            else -> CUSTOM_ACCENT_SWATCHES.firstOrNull { it.hex.equals(d.customAccentHex, ignoreCase = true) }?.label
                ?: d.customAccentHex.uppercase()
        }
        "${d.profile.label} · $accentName ›"
    }
    val sp = vm.screensaverPrefs
    val imgCount = vm.screensaverImages.size
    val vidCount = vm.screensaverVideos.size
    val ssSummary = if (imgCount == 0 && vidCount == 0) {
        "${sp.mode.label} · 未下载 ›"
    } else {
        "${sp.mode.label} · ${imgCount}图/${vidCount}视频 ›"
    }

    item("app-h-theme") { SettingsHeader("主题与屏保") }
    settingsTwoColGrid(
        prefix = "app-theme",
        onLeftEdge = onLeftEdge,
        entries = listOf(
            SettingsGridEntry("theme") { mod ->
                SettingCard("主题", themeSummary, valueColor = LocalAccent.current, modifier = mod) {
                    vm.settingsSubPage = SettingsSubPage.THEMES
                }
            },
            SettingsGridEntry("screensaver") { mod ->
                SettingCard("屏保", ssSummary, valueColor = LocalAccent.current, modifier = mod) {
                    vm.refreshScreensaverFiles()
                    vm.settingsSubPage = SettingsSubPage.SCREENSAVER
                }
            },
        ),
    )

    item("app-h-screen") { SettingsHeader("屏幕适配") }
    settingsTwoColGrid(
        prefix = "app-screen",
        onLeftEdge = onLeftEdge,
        entries = listOf(
            SettingsGridEntry("overscan") { mod ->
                DropdownSettingCard(
                    label = "屏幕安全区",
                    selected = d.overscan,
                    options = OverscanPreset.entries,
                    labelOf = { it.label },
                    onSelect = { preset -> vm.updateDisplayPrefs { it.copy(overscan = preset) } },
                    modifier = mod,
                )
            },
            SettingsGridEntry("clock") { mod ->
                ToggleSettingCard("实时时钟", d.showClock, modifier = mod) {
                    vm.updateDisplayPrefs { it.copy(showClock = !it.showClock) }
                }
            },
        ),
    )
}

private fun LazyListScope.playbackSettingsItems(
    vm: AppViewModel,
    s: TvSettings,
    hidden: Set<Mode>,
    set: ((TvSettings) -> TvSettings) -> Unit,
    onLeftEdge: () -> Boolean,
) {
    val visibleModes = ModeGroup.visibleModes(hidden).ifEmpty { listOf(s.defaultMode) }
    val effectiveDefault = if (s.defaultMode in visibleModes) s.defaultMode else visibleModes.first()
    item("pb-h-startup") { SettingsHeader("启动") }
    settingsTwoColGrid(
        prefix = "pb-top",
        onLeftEdge = onLeftEdge,
        entries = listOf(
            SettingsGridEntry("default-mode") { mod ->
                DropdownSettingCard(
                    label = "默认启动平台",
                    selected = effectiveDefault,
                    options = visibleModes,
                    labelOf = { desktopModeName(it, vm.modeInfo(it).label) },
                    leadingIcon = { mode ->
                        Image(
                            painterResource(mode.icon),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)),
                        )
                    },
                    onSelect = { picked -> set { it.copy(defaultMode = picked) } },
                    modifier = mod,
                )
            },
        ),
    )

    item("pb-h-long") { SettingsHeader("长视频") }
    settingsTwoColGrid(
        prefix = "pb-long",
        onLeftEdge = onLeftEdge,
        entries = listOf(
            SettingsGridEntry("autoplay-next") { mod ->
                ToggleSettingCard("自动连播下一集", s.autoplayNext, modifier = mod) {
                    set { it.copy(autoplayNext = !it.autoplayNext) }
                }
            },
            SettingsGridEntry("skip-intro") { mod ->
                ToggleSettingCard("跳过片头片尾", s.skipIntroOutro, modifier = mod) {
                    set { it.copy(skipIntroOutro = !it.skipIntroOutro) }
                }
            },
        ),
    )

    val vis = platformSettingsVisibility(hidden)
    if (vis.showShortVideoQuality || vis.showShortVideoSkipLive || vis.showTikTokRegion) {
        item("pb-h-short") { SettingsHeader("短视频") }
        val shortEntries = buildList {
            if (vis.showShortVideoQuality) {
                add(
                    SettingsGridEntry("sv-quality") { mod ->
                        DropdownSettingCard(
                            label = "偏好分辨率",
                            selected = s.preferredQuality,
                            options = PREFERRED_QUALITIES,
                            labelOf = { it.ifEmpty { "自动" } },
                            onSelect = { q -> set { it.copy(preferredQuality = q) } },
                            modifier = mod,
                        )
                    },
                )
            }
            if (vis.showShortVideoSkipLive) {
                add(
                    SettingsGridEntry("sv-skip-live") { mod ->
                        ToggleSettingCard("刷视频跳过直播", s.skipLive, modifier = mod) {
                            set { it.copy(skipLive = !it.skipLive) }
                        }
                    },
                )
            }
            if (vis.showTikTokRegion) {
                add(
                    SettingsGridEntry("tt-region") { mod ->
                        val regions = listOf("US", "JP", "GB", "SG", "TW", "KR", "DE")
                        DropdownSettingCard(
                            label = "TikTok 地区",
                            selected = s.tiktokRegion,
                            options = regions,
                            labelOf = ::tiktokRegionLabel,
                            onSelect = { r -> set { it.copy(tiktokRegion = r) } },
                            modifier = mod,
                        )
                    },
                )
            }
        }
        settingsTwoColGrid(prefix = "pb-short", entries = shortEntries, onLeftEdge = onLeftEdge)
    }
}

private fun tiktokRegionLabel(code: String): String = when (code.uppercase()) {
    "US" -> "US 美国"
    "JP" -> "JP 日本"
    "GB" -> "GB 英国"
    "SG" -> "SG 新加坡"
    "TW" -> "TW 台湾"
    "KR" -> "KR 韩国"
    "DE" -> "DE 德国"
    else -> code
}

private fun LazyListScope.systemSettingsItems(vm: AppViewModel, onLeftEdge: () -> Boolean) {
    val d = vm.displayPrefs
    item("sys-h-perf") { SettingsHeader("性能与版本") }
    settingsTwoColGrid(
        prefix = "sys-main",
        onLeftEdge = onLeftEdge,
        entries = listOf(
            SettingsGridEntry("low-mem") { mod ->
                ToggleSettingCard(
                    label = "省内存流畅模式",
                    checked = d.lowMemoryMode,
                    statusText = if (d.lowMemoryMode) "开启" else "关闭",
                    modifier = mod,
                ) {
                    vm.updateDisplayPrefs { it.copy(lowMemoryMode = !it.lowMemoryMode) }
                }
            },
            SettingsGridEntry("version") { mod ->
                SettingCard("当前版本", appVersionLine(), modifier = mod) { vm.checkUpdate() }
            },
            SettingsGridEntry("update") { mod ->
                SettingCard("检查更新", updateLabel(vm.update), modifier = mod) {
                    if (vm.update.release == null) vm.checkUpdate()
                }
            },
        ),
    )
    vm.update.release?.let { release ->
        item(key = "update-card") {
            Box(Modifier.fillMaxWidth().leftEdgeBackToDock(onLeftEdge)) {
                UpdateCard(vm, vm.update, release)
            }
        }
    }
}

/** Dedicated second-level theme & sunrise-sunset auto switch & custom HSV color picker inside Settings. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThemeSettingsSubPane(vm: AppViewModel) {
    val d = vm.displayPrefs
    val isTv = LocalIsTv.current
    Column(
        Modifier.fillMaxSize().padding(top = 6.dp, end = if (isTv) 24.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.38f)) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().focusRestorer(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = if (isTv) 100.dp else 20.dp),
            ) {
                item("auto-day-night") {
                    ToggleSettingRow(
                        label = "日出日落自动切换",
                        checked = d.autoDayNight,
                        statusText = if (d.autoDayNight) {
                            "${d.dayProfile.label} / ${d.nightProfile.label}"
                        } else {
                            "手动"
                        },
                    ) {
                        vm.updateDisplayPrefs { it.copy(autoDayNight = !it.autoDayNight) }
                    }
                }

                item("light-header") {
                    SettingsHeader("亮色主题")
                }
                item("light-row") {
                    ThemeSwatchRow(
                        themes = CinemaDisplayProfile.lightThemes,
                        active = d.effectiveProfile,
                        selectedRoleProfile = if (d.autoDayNight) d.dayProfile else d.profile,
                        roleBadge = if (d.autoDayNight) "☀ 白天主题" else "✓ 使用中",
                    ) { t ->
                        if (d.autoDayNight) {
                            vm.updateDisplayPrefs { it.copy(dayProfile = t) }
                        } else {
                            vm.updateDisplayPrefs { it.copy(profile = t) }
                        }
                    }
                }

                item("dark-header") {
                    SettingsHeader("暗色主题")
                }
                item("dark-row") {
                    ThemeSwatchRow(
                        themes = CinemaDisplayProfile.darkThemes,
                        active = d.effectiveProfile,
                        selectedRoleProfile = if (d.autoDayNight) d.nightProfile else d.profile,
                        roleBadge = if (d.autoDayNight) "🌙 夜间主题" else "✓ 使用中",
                    ) { t ->
                        if (d.autoDayNight) {
                            vm.updateDisplayPrefs { it.copy(nightProfile = t) }
                        } else {
                            vm.updateDisplayPrefs { it.copy(profile = t) }
                        }
                    }
                }

                item("accent-header") { SettingsHeader("主题色") }
                item("accent-row") {
                    val accentListState = rememberLazyListState()
                    val accentScope = rememberCoroutineScope()
                    val accentRequesters = remember(CUSTOM_ACCENT_SWATCHES.size) {
                        List(CUSTOM_ACCENT_SWATCHES.size) { FocusRequester() }
                    }
                    LazyRow(
                        state = accentListState,
                        modifier = Modifier.fillMaxWidth().focusRestorer(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp),
                    ) {
                        items(CUSTOM_ACCENT_SWATCHES.indices.toList(), key = { idx -> CUSTOM_ACCENT_SWATCHES[idx].id }) { idx ->
                            val swatch = CUSTOM_ACCENT_SWATCHES[idx]
                            val selected = d.customAccentHex.equals(swatch.hex, ignoreCase = true)
                            val dotColor = swatch.color ?: d.effectiveProfile.palette.previewAccent
                            val wrapMod = Modifier
                                .focusRequester(accentRequesters[idx])
                                .onPreviewKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when {
                                        e.key == Key.DirectionLeft && idx == 0 -> {
                                            accentScope.launch {
                                                accentListState.scrollToItem(accentRequesters.lastIndex)
                                                withFrameNanos { }
                                                runCatching { accentRequesters.last().requestFocus() }
                                            }
                                            true
                                        }
                                        e.key == Key.DirectionRight && idx == accentRequesters.lastIndex -> {
                                            accentScope.launch {
                                                accentListState.scrollToItem(0)
                                                withFrameNanos { }
                                                runCatching { accentRequesters.first().requestFocus() }
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                            if (swatch.color == null) {
                                // First pill: 「主题」
                                TvSurface(
                                    onClick = { vm.updateDisplayPrefs { it.copy(customAccentHex = "") } },
                                    modifier = wrapMod.height(34.dp),
                                    shape = RoundedCornerShape(50),
                                    container = if (selected) dotColor.copy(alpha = if (d.isLight) 0.22f else 0.30f) else d.surfaceColor,
                                    focusedContainer = if (selected) dotColor.copy(alpha = 0.40f) else d.focusFillColor,
                                ) {
                                    Row(
                                        Modifier
                                            .fillMaxHeight()
                                            .border(
                                                width = if (selected) 1.5.dp else 1.dp,
                                                color = if (selected) dotColor else d.glassBorderColor,
                                                shape = RoundedCornerShape(50),
                                            )
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(12.dp)
                                                .background(dotColor, CircleShape)
                                                .border(1.dp, Color.White.copy(alpha = 0.65f), CircleShape),
                                        )
                                        Text(
                                            "主题",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = d.textColor,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            } else {
                                // Pure color capsule (10 curated swatches, no color name text)
                                TvSurface(
                                    onClick = { vm.updateDisplayPrefs { it.copy(customAccentHex = swatch.hex) } },
                                    modifier = wrapMod.size(width = 48.dp, height = 34.dp),
                                    shape = RoundedCornerShape(50),
                                    liquidGlassEligible = false,
                                    container = dotColor,
                                    focusedContainer = dotColor,
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .border(
                                                width = if (selected) 2.5.dp else 1.dp,
                                                color = if (selected) Color.White else Color.White.copy(alpha = 0.42f),
                                                shape = RoundedCornerShape(50),
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Image(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = null,
                                                colorFilter = ColorFilter.tint(Color.White),
                                                modifier = Modifier.size(17.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item("custom-picker-header") { SettingsHeader("自由调色") }
                item("custom-picker-card") {
                    CustomColorPickerCard(
                        currentHex = d.customAccentHex,
                        fallbackColor = d.effectiveProfile.palette.previewAccent,
                        onSelectHex = { hex -> vm.updateDisplayPrefs { it.copy(customAccentHex = hex) } },
                    )
                }

                item("custom-bg-header") { SettingsHeader("背景") }
                item("custom-bg-card") {
                    CustomBackgroundGlassCard(vm)
                }
            }
        }
    }
}

/** Custom background image + frosted glass veil controls inside Theme Settings. */
@Composable
private fun CustomBackgroundGlassCard(vm: AppViewModel) {
    val d = vm.displayPrefs
    val accent = LocalAccent.current
    val hasBg = remember(d.bgImagePath) { d.bgImagePath.isNotBlank() && File(d.bgImagePath).exists() }
    val blurPct = ((d.bgGlassBlurDp / 36f) * 100f).roundToInt().coerceIn(0, 100)
    val opacityPct = (d.bgGlassOpacity * 100f).roundToInt().coerceIn(0, 100)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(shape = RoundedCornerShape(18.dp), isLight = d.isLight)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ScreensaverIconActionButton(
                icon = Icons.Outlined.AddPhotoAlternate,
                label = "上传背景",
                selected = true,
                onClick = { vm.requestMediaPicker(MediaPickerRequest.BACKGROUND_IMAGE) },
            )
            if (hasBg) {
                PillButton(
                    text = "清除背景",
                    onClick = {
                        vm.updateDisplayPrefs { it.copy(bgImagePath = "") }
                        vm.showToast("已恢复纯色主题背景")
                    },
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (hasBg) "已启用自定义背景" else "未设置背景图",
                style = MaterialTheme.typography.labelMedium,
                color = if (hasBg) accent else d.dimTextColor,
            )
        }

        if (vm.screensaverImages.isNotEmpty()) {
            Text("直接选用屏保图片作为背景", style = MaterialTheme.typography.labelMedium, color = d.dimTextColor)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 2.dp, horizontal = 2.dp),
                modifier = Modifier.fillMaxWidth().focusRestorer(),
            ) {
                items(vm.screensaverImages, key = { "bg-${it.id}" }) { img ->
                    val selected = d.bgImagePath == img.filePath
                    TvSurface(
                        onClick = {
                            vm.updateDisplayPrefs { it.copy(bgImagePath = img.filePath) }
                            vm.showToast("已将「${img.name}」设为背景壁纸")
                        },
                        modifier = Modifier.size(width = 132.dp, height = 74.dp),
                        shape = RoundedCornerShape(12.dp),
                        specularSheen = true,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) accent else d.glassBorderColor,
                                    shape = RoundedCornerShape(12.dp),
                                ),
                        ) {
                            AsyncImage(
                                model = File(img.filePath),
                                contentDescription = img.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Text(
                                if (selected) "✓ ${img.name}" else img.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .background(Color(0x99000000))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }

        // 模糊 + 透明 combined in a single 2-column row (0–100 stepless)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ColorSliderRow(
                label = "模糊",
                valueLabel = "$blurPct",
                fraction = (blurPct / 100f).coerceIn(0f, 1f),
                gradient = listOf(d.surfaceHighColor, accent.copy(alpha = 0.75f)),
                thumbColor = accent,
                onStep = { delta ->
                    val next = (blurPct + delta * 2).coerceIn(0, 100)
                    vm.updateDisplayPrefs { it.copy(bgGlassBlurDp = (next / 100f) * 36f) }
                },
                onSeek = { f ->
                    vm.updateDisplayPrefs { it.copy(bgGlassBlurDp = (f.coerceIn(0f, 1f) * 36f)) }
                },
                modifier = Modifier.weight(1f),
            )
            ColorSliderRow(
                label = "遮罩",
                valueLabel = "$opacityPct%",
                fraction = (opacityPct / 100f).coerceIn(0f, 1f),
                gradient = listOf(d.surfaceColor.copy(alpha = 0.15f), d.groundColor),
                thumbColor = accent,
                onStep = { delta ->
                    val next = (opacityPct + delta * 2).coerceIn(0, 100)
                    vm.updateDisplayPrefs { it.copy(bgGlassOpacity = next / 100f) }
                },
                onSeek = { f ->
                    vm.updateDisplayPrefs { it.copy(bgGlassOpacity = f.coerceIn(0f, 1f)) }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CustomColorPickerCard(
    currentHex: String,
    fallbackColor: Color,
    onSelectHex: (String) -> Unit,
) {
    val display = LocalTvDisplay.current
    val initialHex = remember(currentHex, fallbackColor) {
        currentHex.ifBlank {
            val r = (fallbackColor.red * 255f).roundToInt().coerceIn(0, 255)
            val g = (fallbackColor.green * 255f).roundToInt().coerceIn(0, 255)
            val b = (fallbackColor.blue * 255f).roundToInt().coerceIn(0, 255)
            "#%02X%02X%02X".format(r, g, b)
        }
    }
    val initialHsv = remember(initialHex) { hexToHsv(initialHex) }
    var hue by remember { mutableFloatStateOf(initialHsv.first) }
    var sat by remember { mutableFloatStateOf(initialHsv.second.coerceIn(0.15f, 1f)) }
    var value by remember { mutableFloatStateOf(initialHsv.third.coerceIn(0.35f, 1f)) }

    // Keep sliders synced when user clicks one of the preset swatches above.
    LaunchedEffect(currentHex) {
        if (currentHex.isNotBlank()) {
            val (h, s, v) = hexToHsv(currentHex)
            if (hsvToHex(hue, sat, value) != currentHex.uppercase()) {
                hue = h
                sat = s.coerceIn(0.15f, 1f)
                value = v.coerceIn(0.35f, 1f)
            }
        }
    }

    val liveHex = hsvToHex(hue, sat, value)
    val liveColor = parseHex(liveHex) ?: fallbackColor

    fun applyHsv(newH: Float = hue, newS: Float = sat, newV: Float = value) {
        hue = ((newH % 360f) + 360f) % 360f
        sat = newS.coerceIn(0.15f, 1f)
        value = newV.coerceIn(0.35f, 1f)
        onSelectHex(hsvToHex(hue, sat, value))
    }

    val rainbowStops = remember {
        listOf(
            Color(0xFFFF3B30),
            Color(0xFFFFCC00),
            Color(0xFF34C759),
            Color(0xFF00C7BE),
            Color(0xFF007AFF),
            Color(0xFFAF52DE),
            Color(0xFFFF2D55),
            Color(0xFFFF3B30),
        )
    }
    val pureHueColor = parseHex(hsvToHex(hue, 1f, value)) ?: liveColor
    val mutedColor = parseHex(hsvToHex(hue, 0.15f, value)) ?: display.surfaceHighColor
    val darkValColor = parseHex(hsvToHex(hue, sat, 0.35f)) ?: liveColor
    val brightValColor = parseHex(hsvToHex(hue, sat, 1f)) ?: liveColor

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(shape = RoundedCornerShape(18.dp), isLight = display.isLight)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(liveColor, CircleShape)
                    .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
            )
            ColorSliderRow(
                label = "色相",
                valueLabel = "${hue.roundToInt()}°",
                fraction = (hue / 360f).coerceIn(0f, 1f),
                gradient = rainbowStops,
                thumbColor = liveColor,
                onStep = { delta -> applyHsv(newH = hue + delta * 6f) },
                onSeek = { f -> applyHsv(newH = f * 359f) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ColorSliderRow(
                label = "饱和度",
                valueLabel = "${(sat * 100f).roundToInt()}%",
                fraction = sat.coerceIn(0f, 1f),
                gradient = listOf(mutedColor, pureHueColor),
                thumbColor = liveColor,
                onStep = { delta -> applyHsv(newS = (sat + delta * 0.02f).coerceIn(0f, 1f)) },
                onSeek = { f -> applyHsv(newS = f.coerceIn(0f, 1f)) },
                modifier = Modifier.weight(1f),
            )
            ColorSliderRow(
                label = "明度",
                valueLabel = "${(value * 100f).roundToInt()}%",
                fraction = value.coerceIn(0f, 1f),
                gradient = listOf(darkValColor, brightValColor),
                thumbColor = liveColor,
                onStep = { delta -> applyHsv(newV = (value + delta * 0.02f).coerceIn(0f, 1f)) },
                onSeek = { f -> applyHsv(newV = f.coerceIn(0f, 1f)) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    valueLabel: String,
    fraction: Float,
    gradient: List<Color>,
    thumbColor: Color,
    onStep: (Int) -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val thumbFrac = fraction.coerceIn(0f, 1f)

    TvSurface(
        onClick = { editing = !editing },
        onFocus = { f ->
            focused = f
            if (!f) editing = false
        },
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (!editing) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> {
                        onStep(-1)
                        true
                    }
                    Key.DirectionRight -> {
                        onStep(1)
                        true
                    }
                    Key.Back, Key.Escape -> {
                        editing = false
                        true
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        editing = false
                        false
                    }
                    else -> false
                }
            },
        shape = RoundedCornerShape(12.dp),
        container = when {
            editing -> accent.copy(alpha = if (display.isLight) 0.16f else 0.24f)
            focused -> display.focusFillColor.copy(alpha = 0.45f)
            else -> display.surfaceColor.copy(alpha = 0.7f)
        },
        focusedContainer = if (editing) accent.copy(alpha = if (display.isLight) 0.20f else 0.30f) else display.focusFillColor.copy(alpha = 0.65f),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .then(
                    if (editing) Modifier.border(1.5.dp, accent, RoundedCornerShape(12.dp))
                    else Modifier,
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (editing) accent else display.textColor,
                modifier = Modifier.width(52.dp),
            )
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp)
                    .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1).toFloat() }
                    .pointerInput(onSeek) {
                        detectTapGestures { offset ->
                            onSeek((offset.x / trackWidthPx).coerceIn(0f, 1f))
                        }
                    }
                    .pointerInput(onSeek) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            onSeek((change.position.x / trackWidthPx).coerceIn(0f, 1f))
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(gradient))
                        .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(50)),
                )
                val travel = (maxWidth - 22.dp).coerceAtLeast(0.dp)
                Box(
                    Modifier
                        .offset(x = travel * thumbFrac)
                        .size(22.dp)
                        .background(Color.White, CircleShape)
                        .border(2.5.dp, thumbColor, CircleShape),
                )
            }
            Text(
                valueLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = display.dimTextColor,
                textAlign = TextAlign.End,
                modifier = Modifier.width(46.dp),
            )
        }
    }
}

@Composable
private fun ThemeSwatchRow(
    themes: List<CinemaDisplayProfile>,
    active: CinemaDisplayProfile,
    selectedRoleProfile: CinemaDisplayProfile = active,
    roleBadge: String = "✓ 使用中",
    onPick: (CinemaDisplayProfile) -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val requesters = remember(themes.size) { List(themes.size) { FocusRequester() } }
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().focusRestorer(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 10.dp),
    ) {
        items(themes.indices.toList(), key = { idx -> themes[idx].name }) { idx ->
            val theme = themes[idx]
            val selected = selectedRoleProfile == theme
            val isLive = active == theme
            val pal = theme.palette
            TvSurface(
                onClick = { onPick(theme) },
                modifier = Modifier
                    .size(width = 176.dp, height = 100.dp)
                    .focusRequester(requesters[idx])
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            e.key == Key.DirectionLeft && idx == 0 -> {
                                scope.launch {
                                    listState.scrollToItem(requesters.lastIndex)
                                    withFrameNanos { }
                                    runCatching { requesters.last().requestFocus() }
                                }
                                true
                            }
                            e.key == Key.DirectionRight && idx == requesters.lastIndex -> {
                                scope.launch {
                                    listState.scrollToItem(0)
                                    withFrameNanos { }
                                    runCatching { requesters.first().requestFocus() }
                                }
                                true
                            }
                            else -> false
                        }
                    },
                shape = RoundedCornerShape(14.dp),
                specularSheen = true,
                liquidGlassEligible = false,
                container = pal.ground,
                focusedContainer = pal.surfaceHigh,
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) pal.previewAccent else pal.glassBorder,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(15.dp).background(pal.surface, RoundedCornerShape(4.dp)).border(1.dp, pal.glassBorder, RoundedCornerShape(4.dp)))
                            Box(Modifier.size(15.dp).background(pal.previewAccent, RoundedCornerShape(4.dp)))
                            Box(Modifier.size(15.dp).background(pal.text, RoundedCornerShape(4.dp)))
                        }
                        if (selected) {
                            Text(
                                if (isLive && roleBadge != "✓ 使用中") "$roleBadge · 当前" else roleBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = pal.previewAccent,
                            )
                        }
                    }
                    Column {
                        Text(theme.label, style = MaterialTheme.typography.titleSmall, color = pal.text, maxLines = 1)
                        Text(theme.subtitle, style = MaterialTheme.typography.labelSmall, color = pal.textDim, maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.danmakuSubtitleSettingsItems(
    s: TvSettings,
    set: ((TvSettings) -> TvSettings) -> Unit,
    onLeftEdge: () -> Boolean,
) {
    item("dm-h-danmaku") { SettingsHeader("弹幕") }
    settingsTwoColGrid(
        prefix = "dm-barrage",
        onLeftEdge = onLeftEdge,
        entries = listOf(
            SettingsGridEntry("dm-on") { mod ->
                ToggleSettingCard("弹幕开关", s.danmakuEnabled, modifier = mod) {
                    set { it.copy(danmakuEnabled = !it.danmakuEnabled) }
                }
            },
            SettingsGridEntry("dm-density") { mod ->
                val v = (s.danmakuDensity * 100f).roundToInt().coerceIn(0, 100)
                SteplessSliderCard(
                    label = "密度",
                    value = v,
                    suffix = "%",
                    onValueChange = { nv -> set { it.copy(danmakuDensity = (nv / 100f).coerceIn(0.05f, 1f)) } },
                    modifier = mod,
                )
            },
            SettingsGridEntry("dm-font") { mod ->
                val v = (((s.danmakuFontScale - 0.6f) / 1.0f) * 100f).roundToInt().coerceIn(0, 100)
                SteplessSliderCard(
                    label = "字号",
                    value = v,
                    suffix = "",
                    onValueChange = { nv -> set { it.copy(danmakuFontScale = 0.6f + (nv / 100f) * 1.0f) } },
                    modifier = mod,
                )
            },
            SettingsGridEntry("dm-opacity") { mod ->
                val v = (s.danmakuOpacity * 100f).roundToInt().coerceIn(0, 100)
                SteplessSliderCard(
                    label = "不透明度",
                    value = v,
                    suffix = "%",
                    onValueChange = { nv -> set { it.copy(danmakuOpacity = (nv / 100f).coerceIn(0f, 1f)) } },
                    modifier = mod,
                )
            },
            SettingsGridEntry("dm-area") { mod ->
                val v = (s.danmakuArea * 100f).roundToInt().coerceIn(0, 100)
                SteplessSliderCard(
                    label = "显示区域",
                    value = v,
                    suffix = "%",
                    onValueChange = { nv -> set { it.copy(danmakuArea = (nv / 100f).coerceIn(0.1f, 1f)) } },
                    modifier = mod,
                )
            },
        ),
    )

    item("dm-h-sub") { SettingsHeader("字幕") }
    settingsTwoColGrid(
        prefix = "dm-sub",
        onLeftEdge = onLeftEdge,
        entries = listOf(
            SettingsGridEntry("sub-on") { mod ->
                ToggleSettingCard("字幕开关", s.subtitlesEnabled, modifier = mod) {
                    set { it.copy(subtitlesEnabled = !it.subtitlesEnabled) }
                }
            },
            SettingsGridEntry("sub-bi") { mod ->
                ToggleSettingCard("中英双语", s.subtitlesBilingual, modifier = mod) {
                    set { it.copy(subtitlesBilingual = !it.subtitlesBilingual) }
                }
            },
            SettingsGridEntry("sub-font") { mod ->
                val v = (((s.subtitleFontScale - 0.6f) / 1.0f) * 100f).roundToInt().coerceIn(0, 100)
                SteplessSliderCard(
                    label = "字幕字号",
                    value = v,
                    suffix = "",
                    onValueChange = { nv -> set { it.copy(subtitleFontScale = 0.6f + (nv / 100f) * 1.0f) } },
                    modifier = mod,
                )
            },
        ),
    )
}

/**
 * Floating Popup dropdown trigger whose width matches the longest option label and whose Popup panel
 * shares the exact same width, expanding cleanly below (or above when near the bottom edge) without
 * ever covering the trigger or shifting surrounding elements.
 */
@Composable
internal fun <T> FloatingDropdownTrigger(
    selected: T,
    options: List<T>,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    leadingIcon: (@Composable (T) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val itemStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
    val hasIcon = leadingIcon != null
    val uniformWidth = remember(options, itemStyle, hasIcon, density) {
        val maxTextPx = options.maxOfOrNull { opt ->
            textMeasurer.measure(AnnotatedString(labelOf(opt)), style = itemStyle).size.width
        } ?: 0
        val textDp = with(density) { maxTextPx.toDp() }
        val iconExtra = if (hasIcon) 28.dp else 0.dp
        // 24dp horizontal padding + 16dp chevron/check + 10dp spacing + 14dp breathing room
        // Unified minimum width (168dp) so all dropdowns on a settings page align cleanly on the same vertical edge.
        (textDp + iconExtra + 64.dp).coerceIn(168.dp, 260.dp)
    }

    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        TvSurface(
            onClick = { expanded = !expanded },
            shape = RoundedCornerShape(10.dp),
            container = if (expanded) accent.copy(alpha = if (d.isLight) 0.16f else 0.24f) else d.surfaceHighColor,
            focusedContainer = accent.copy(alpha = if (d.isLight) 0.26f else 0.36f),
            modifier = Modifier.width(uniformWidth),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = if (expanded) 1.5.dp else 1.dp,
                        color = if (expanded) accent else d.glassBorderColor,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (leadingIcon != null) {
                    leadingIcon(selected)
                }
                Text(
                    labelOf(selected),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = d.textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Image(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(accent),
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        if (expanded) {
            val gapPx = with(density) { 4.dp.roundToPx() }
            val marginPx = with(density) { 12.dp.roundToPx() }
            val positionProvider = remember(gapPx, marginPx) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset {
                        val x = anchorBounds.left.coerceIn(
                            marginPx,
                            (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx),
                        )
                        val spaceBelow = windowSize.height - anchorBounds.bottom - gapPx - marginPx
                        val spaceAbove = anchorBounds.top - gapPx - marginPx
                        val y = if (popupContentSize.height <= spaceBelow || spaceBelow >= spaceAbove) {
                            (anchorBounds.bottom + gapPx).coerceAtMost(
                                (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx),
                            )
                        } else {
                            (anchorBounds.top - gapPx - popupContentSize.height).coerceAtLeast(marginPx)
                        }
                        return IntOffset(x, y)
                    }
                }
            }
            val selectedRequester = remember { FocusRequester() }
            val hasExactSelected = options.any { it == selected }
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                val popupBg = when {
                    d.liquidGlass && d.isLight -> Color(0xE8FFFFFF)
                    d.liquidGlass && !d.isLight -> Color(0xE8121A2E)
                    d.isLight -> Color(0xFAFFFFFF)
                    else -> Color(0xFA171E32)
                }
                Column(
                    modifier = Modifier
                        .width(uniformWidth)
                        .heightIn(max = 216.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(popupBg)
                        .then(
                            if (d.liquidGlass) {
                                Modifier.liquidGlassRim(
                                    shape = RoundedCornerShape(12.dp),
                                    isLight = d.isLight,
                                    focused = false,
                                    accent = accent,
                                )
                            } else {
                                Modifier.border(1.dp, if (d.isLight) Color(0x330F172A) else Color(0x40FFFFFF), RoundedCornerShape(12.dp))
                            },
                        )
                        .verticalScroll(rememberScrollState())
                        .padding(5.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    options.forEachIndexed { idx, opt ->
                        val chosen = opt == selected
                        val focusTarget = chosen || (!hasExactSelected && idx == 0)
                        TvSurface(
                            onClick = {
                                onSelect(opt)
                                expanded = false
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (focusTarget) Modifier.focusRequester(selectedRequester) else Modifier),
                            shape = RoundedCornerShape(8.dp),
                            container = if (chosen) accent.copy(alpha = if (d.isLight) 0.18f else 0.28f) else Color.Transparent,
                            focusedContainer = accent.copy(alpha = if (d.isLight) 0.28f else 0.42f),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (leadingIcon != null) {
                                    leadingIcon(opt)
                                }
                                Text(
                                    labelOf(opt),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (chosen) accent else d.textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (chosen) {
                                    Image(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(accent),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    runCatching { selectedRequester.requestFocus() }
                }
            }
        }
    }
}

/** 2-column Settings card with floating Popup dropdown on the trailing edge (zero layout shift!). */
@Composable
internal fun <T> DropdownSettingCard(
    label: String,
    selected: T,
    options: List<T>,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    leadingIcon: (@Composable (T) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val d = LocalTvDisplay.current
    Row(
        modifier = modifier
            .height(58.dp)
            .liquidGlass(shape = RoundedCornerShape(14.dp), isLight = d.isLight, focused = false)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = d.textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        FloatingDropdownTrigger(
            selected = selected,
            options = options,
            labelOf = labelOf,
            leadingIcon = leadingIcon,
            onSelect = onSelect,
        )
    }
}

/**
 * 2-column Settings card with stepless 0–100 slider:
 * TV D-pad requires pressing OK to enter active adjustment mode (so Left/Right moves freely across cards when not editing);
 * pointer tap/drag adjusts directly.
 */
@Composable
private fun SteplessSliderCard(
    label: String,
    value: Int,
    suffix: String = "%",
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    val clamped = value.coerceIn(0, 100)
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val thumbFrac = clamped / 100f

    TvSurface(
        onClick = { editing = !editing },
        onFocus = { f ->
            focused = f
            if (!f) editing = false
        },
        modifier = modifier
            .height(58.dp)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (!editing) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> {
                        if (clamped > 0) onValueChange((clamped - 2).coerceAtLeast(0))
                        true
                    }
                    Key.DirectionRight -> {
                        if (clamped < 100) onValueChange((clamped + 2).coerceAtMost(100))
                        true
                    }
                    Key.Back, Key.Escape -> {
                        editing = false
                        true
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        editing = false
                        false
                    }
                    else -> false
                }
            },
        shape = RoundedCornerShape(14.dp),
        container = when {
            editing -> accent.copy(alpha = if (d.isLight) 0.16f else 0.24f)
            focused -> d.focusFillColor.copy(alpha = 0.48f)
            else -> d.surfaceColor
        },
        focusedContainer = if (editing) accent.copy(alpha = if (d.isLight) 0.20f else 0.30f) else d.focusFillColor.copy(alpha = 0.65f),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .then(
                    if (editing) Modifier.border(1.5.dp, accent, RoundedCornerShape(14.dp))
                    else Modifier,
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (editing) accent else d.textColor,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 56.dp, max = 92.dp),
            )
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp)
                    .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1).toFloat() }
                    .pointerInput(onValueChange) {
                        detectTapGestures { offset ->
                            onValueChange(((offset.x / trackWidthPx) * 100f).roundToInt().coerceIn(0, 100))
                        }
                    }
                    .pointerInput(onValueChange) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            onValueChange(((change.position.x / trackWidthPx) * 100f).roundToInt().coerceIn(0, 100))
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(d.surfaceHighColor)
                        .border(1.dp, if (editing) accent else d.glassBorderColor, RoundedCornerShape(50)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(thumbFrac)
                            .fillMaxHeight()
                            .background(accent, RoundedCornerShape(50)),
                    )
                }
                val thumbSize = if (editing) 22.dp else 20.dp
                val travel = (maxWidth - thumbSize).coerceAtLeast(0.dp)
                Box(
                    Modifier
                        .offset(x = travel * thumbFrac)
                        .size(thumbSize)
                        .background(Color.White, CircleShape)
                        .border(if (editing) 3.dp else 2.5.dp, accent, CircleShape),
                )
            }
            Text(
                if (editing) "◀ $clamped$suffix ▶" else "$clamped$suffix",
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = accent,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 42.dp),
            )
        }
    }
}

private fun LazyListScope.platformAccountSettingsItems(
    vm: AppViewModel,
    s: TvSettings,
    hidden: Set<Mode>,
    isTv: Boolean,
    set: ((TvSettings) -> TvSettings) -> Unit,
    onLeftEdge: () -> Boolean,
) {
    val vis = platformSettingsVisibility(hidden)
    item("pa-h-net") { SettingsHeader("互联与网络") }
    val compStatus = when {
        vm.companion.online -> "已连接 · ${vm.companion.peerName} ›"
        vm.companion.paired -> "已配对（离线）›"
        else -> "搜索 / 配对 ›"
    }
    settingsTwoColGrid(
        prefix = "pa-net",
        onLeftEdge = onLeftEdge,
        entries = listOf(
            SettingsGridEntry("companion") { mod ->
                SettingCard(
                    label = "桌面 / NAS 伴侣",
                    value = compStatus,
                    valueColor = if (vm.companion.online) TvColors.ok else LocalTvDisplay.current.dimTextColor,
                    modifier = mod,
                ) {
                    vm.settingsSubPage = SettingsSubPage.COMPANION
                    vm.discoverCompanions()
                }
            },
            SettingsGridEntry("proxy") { mod ->
                SettingCard("网络代理", s.proxyUrl.ifEmpty { "跟随系统" }, modifier = mod) {
                    vm.openPhoneRemote()
                }
            },
        ),
    )

    if (vis.accountModes.isNotEmpty()) {
        item("pa-h-acct") { SettingsHeader("平台账号登录") }
        val acctEntries = vis.accountModes.map { m ->
            val st = vm.auth.modes[m.id]
            val info = vm.modeInfo(m)
            val signedIn = st?.signedIn ?: info.signedIn
            val action = when {
                signedIn -> listOfNotNull("已登录", st?.account?.takeIf { it.isNotBlank() }).joinToString(" · ")
                m == Mode.LIVE -> "手机导入"
                !isTv && WebLoginSite.forMode(m) != null -> "网页登录"
                !modeSupportsQrLogin(m) -> "扫码 / 伴侣"
                else -> "扫码登录"
            }
            SettingsGridEntry("acct-${m.id}") { mod ->
                SettingCard(
                    label = desktopModeName(m, info.label),
                    value = action,
                    valueColor = if (signedIn) TvColors.ok else LocalTvDisplay.current.dimTextColor,
                    modifier = mod,
                ) {
                    when {
                        signedIn -> vm.openAccount(m)
                        m == Mode.LIVE -> vm.openPhoneRemote()
                        !isTv && WebLoginSite.forMode(m) != null -> vm.startLogin(m, preferWeb = true)
                        !modeSupportsQrLogin(m) -> vm.openPhoneRemote(m)
                        else -> vm.startLogin(m, preferWeb = !isTv)
                    }
                }
            }
        }
        settingsTwoColGrid(prefix = "pa-acct", entries = acctEntries, onLeftEdge = onLeftEdge)
    }

    item("pa-h-vis") { SettingsHeader("平台显示管理") }
    val visEntries = buildList {
        add(
            SettingsGridEntry("vis-new-default") { mod ->
                ToggleSettingCard(
                    label = "新增平台默认启用",
                    checked = !s.newModesDisabled,
                    statusText = if (s.newModesDisabled) "隐藏" else "启用",
                    modifier = mod,
                ) {
                    set { it.copy(newModesDisabled = !it.newModesDisabled) }
                }
            },
        )
        ModeGroup.entries.forEach { group ->
            group.modes.forEach { m ->
                val enabled = m !in hidden
                val info = vm.modeInfo(m)
                add(
                    SettingsGridEntry("vis-${m.id}") { mod ->
                        ToggleSettingCard(
                            label = desktopModeName(m, info.label),
                            checked = enabled,
                            statusText = group.title,
                            modifier = mod,
                        ) {
                            vm.toggleModeVisibility(m)
                        }
                    },
                )
            }
        }
    }
    settingsTwoColGrid(prefix = "pa-vis", entries = visEntries, onLeftEdge = onLeftEdge)
}

private fun updateLabel(u: UpdateUi): String = when (u) {
    UpdateUi.Idle -> "检查"
    UpdateUi.Checking -> "检查中…"
    is UpdateUi.Latest -> "已是最新（v${u.version.removePrefix("v")}）"
    is UpdateUi.Found -> "发现新版本 v${u.update.latest.removePrefix("v")}"
    is UpdateUi.Downloading -> "下载中"
    is UpdateUi.Ready -> when {
        u.needsPermission -> "等待允许安装"
        u.installing -> "准备安装中…"
        else -> "已下载"
    }
    is UpdateUi.Failed -> if (u.update == null) "${u.message} · 重试" else "更新出错"
}

private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1048576.0)

/** The found release: its notes, and one button whose action follows the download, so focus stays on it. */
@Composable
private fun UpdateCard(vm: AppViewModel, u: UpdateUi, release: TvUpdate) {
    val display = LocalTvDisplay.current
    val (label: String, action: () -> Unit) = when (u) {
        is UpdateUi.Downloading -> "取消下载" to { vm.cancelUpdate() }
        is UpdateUi.Ready -> when {
            u.needsPermission -> "去允许安装" to { vm.allowInstalls() }
            u.installing -> "准备安装中…" to {}
            else -> "立即安装" to { vm.installUpdate() }
        }
        is UpdateUi.Failed -> "重试下载" to { vm.downloadUpdate() }
        else -> "下载并安装" to { vm.downloadUpdate() }
    }
    Column(
        Modifier.fillMaxWidth().background(display.surfaceColor, RoundedCornerShape(12.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Place the primary update action button right at the top for effortless one-click TV access
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("新版本 ${release.latest}（当前 ${release.current}）", style = MaterialTheme.typography.titleMedium, color = display.textColor)
                Text("覆盖安装，设置、登录和观看记录都会保留。", style = MaterialTheme.typography.bodySmall, color = display.dimTextColor)
            }
            Spacer(Modifier.width(12.dp))
            PillButton(label, action, selected = u !is UpdateUi.Downloading)
        }
        when (u) {
            is UpdateUi.Downloading -> {
                val fraction = if (u.total > 0) (u.done.toFloat() / u.total).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth().height(6.dp).background(display.surfaceHighColor, RoundedCornerShape(3.dp))) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(LocalAccent.current, RoundedCornerShape(3.dp)))
                }
                Text(
                    if (u.total > 0) "${(fraction * 100).toInt()}% · ${mb(u.done)} / ${mb(u.total)}" else mb(u.done),
                    style = MaterialTheme.typography.bodySmall,
                    color = display.dimTextColor,
                )
            }
            is UpdateUi.Ready -> when {
                u.needsPermission -> Text(
                    "系统还没允许 Versa TV 安装应用：在打开的设置页里允许「安装未知应用」，返回后会自动继续安装。",
                    style = MaterialTheme.typography.bodySmall,
                    color = display.dimTextColor,
                )
                u.installing -> Text(
                    "正在校验并写入系统安装程序…",
                    style = MaterialTheme.typography.bodySmall,
                    color = display.dimTextColor,
                )
            }
            is UpdateUi.Failed -> Text(u.message, style = MaterialTheme.typography.bodySmall, color = TvColors.danger)
            else -> Unit
        }
        ReleaseNotes(plainNotes(release.notes))
    }
}

/** Release notes in a box the remote scrolls: Up and Down move the text until it ends, then move focus on. */
@Composable
private fun ReleaseNotes(notes: String) {
    val display = LocalTvDisplay.current
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().heightIn(max = 240.dp)
            .background(display.groundColor, RoundedCornerShape(10.dp))
            .border(1.5.dp, if (focused) LocalAccent.current.copy(alpha = 0.7f) else Color.Transparent, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val step = scroll.viewportSize * 0.8f
                when {
                    e.key == Key.DirectionDown && scroll.value < scroll.maxValue -> { scope.launch { scroll.animateScrollBy(step) }; true }
                    e.key == Key.DirectionUp && scroll.value > 0 -> { scope.launch { scroll.animateScrollBy(-step) }; true }
                    else -> false
                }
            }
            .focusable()
            .verticalScroll(scroll)
            .padding(14.dp),
    ) {
        Text(notes.ifEmpty { "这个版本没有更新说明" }, style = MaterialTheme.typography.bodySmall, color = display.dimTextColor)
    }
}

private fun onOff(v: Boolean) = if (v) "开" else "关"

internal fun accountSettingsModes(hiddenModes: Set<Mode> = emptySet()): List<Mode> =
    Mode.entries.filter { it != Mode.TVBOX && it !in hiddenModes }

@Composable
internal fun SettingsHeader(text: String) {
    val accent = LocalAccent.current
    Row(
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp, start = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(15.dp)
                .clip(RoundedCornerShape(50))
                .background(accent),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
        )
    }
}

@Composable
internal fun ToggleSettingCard(
    label: String,
    checked: Boolean,
    statusText: String = "",
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    val display = LocalTvDisplay.current
    TvSurface(onClick = onToggle, modifier = modifier.height(58.dp), shape = RoundedCornerShape(14.dp)) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = display.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (statusText.isNotEmpty()) {
                Text(statusText, style = MaterialTheme.typography.labelSmall, color = display.dimTextColor, maxLines = 1)
            }
            LiquidGooeySwitch(checked = checked)
        }
    }
}

@Composable
internal fun SettingCard(
    label: String,
    value: String,
    valueColor: Color = LocalTvDisplay.current.dimTextColor,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val display = LocalTvDisplay.current
    TvSurface(onClick = onClick, modifier = modifier.height(58.dp), shape = RoundedCornerShape(14.dp)) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = display.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun ToggleSettingRow(
    label: String,
    checked: Boolean,
    statusText: String = "",
    onToggle: () -> Unit,
) {
    ToggleSettingCard(
        label = label,
        checked = checked,
        statusText = statusText,
        modifier = Modifier.fillMaxWidth(),
        onToggle = onToggle,
    )
}

@Composable
private fun SettingRow(
    label: String,
    value: String,
    valueColor: Color = LocalTvDisplay.current.dimTextColor,
    onClick: () -> Unit,
) {
    SettingCard(
        label = label,
        value = value,
        valueColor = valueColor,
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    )
}

// ------------------------------------------------------------------ companion

@Composable
fun CompanionPane(vm: AppViewModel) {
    val c = vm.companion
    val pairing = vm.pairing
    val display = LocalTvDisplay.current
    var manualOpen by remember { mutableStateOf(false) }
    var manualInput by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp, end = if (LocalIsTv.current) 80.dp else 0.dp, bottom = 24.dp)
            .focusRestorer(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("桌面 / NAS 伴侣", style = MaterialTheme.typography.headlineSmall, color = display.textColor)
        Text(
            "电脑上的 Versa 打开「客厅伴侣服务」后，电视和投影仪可以一键同步订阅、登录与观看记录，并把 YouTube 签名、抖音/TikTok 签名和 TVBox 安卓源引擎交给电脑来跑。电脑关机时电视照常单机使用。",
            style = MaterialTheme.typography.bodyMedium,
            color = display.dimTextColor,
        )
        Row(
            Modifier.background(display.surfaceColor, RoundedCornerShape(14.dp)).padding(18.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).background(if (c.online) TvColors.ok else if (c.paired) Color(0xFFFFB020) else display.faintTextColor, RoundedCornerShape(6.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        c.online -> "已连接 ${c.peerName}"
                        c.paired -> "已配对 ${c.peerName}，当前离线"
                        else -> "未配对"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = display.textColor,
                )
                if (c.capabilities.isNotEmpty()) Text("能力：" + c.capabilities.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = display.dimTextColor)
                if (c.lastSyncAt.isNotEmpty()) Text("上次同步：${c.lastSyncAt}", style = MaterialTheme.typography.bodySmall, color = display.dimTextColor)
            }
            if (c.paired) {
                PillButton("立即同步", vm::syncCompanion, selected = true)
                Spacer(Modifier.width(10.dp))
                PillButton("解除配对", vm::unpairCompanion)
            }
        }
        if (pairing != null) {
            PairingPad(vm, pairing)
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(
                if (vm.peers == Load.Loading) "正在搜索局域网…" else "搜索局域网里的电脑",
                {
                    manualOpen = false
                    vm.discoverCompanions()
                },
                leading = "⌕",
            )
            PillButton(
                "手动输入地址",
                {
                    manualError = ""
                    manualOpen = !manualOpen
                },
                selected = manualOpen,
            )
        }
        if (manualOpen) {
            ManualCompanionPad(
                value = manualInput,
                onValueChange = { manualInput = it },
                error = manualError,
                onError = { manualError = it },
                onConfirm = { peer ->
                    manualOpen = false
                    vm.beginPairing(peer)
                },
                onCancel = {
                    manualError = ""
                    manualOpen = false
                },
            )
        }
        when (val p = vm.peers) {
            null, Load.Loading -> Unit
            is Load.Failed -> Text(p.error.message, color = TvColors.danger)
            is Load.Ready -> if (p.value.isEmpty()) {
                Text(
                    "没找到。确认电脑和电视在同一个 Wi-Fi 且已开启「客厅伴侣服务」；若 5G Wi-Fi 下搜不到，点「手动输入地址」填写电脑显示的 IP:端口。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = display.dimTextColor,
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(4.dp)) {
                    items(p.value, key = { "${it.host}:${it.port}" }) { peer ->
                        TvSurface(onClick = { vm.beginPairing(peer) }, modifier = Modifier.size(width = 220.dp, height = 84.dp), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(14.dp)) {
                                Text(peer.name.ifEmpty { peer.host }, style = MaterialTheme.typography.titleSmall, color = display.textColor)
                                Text("${peer.host}:${peer.port} · ${peer.version}", style = MaterialTheme.typography.labelSmall, color = display.dimTextColor)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 6-digit pairing code typed with the D-pad (and the number keys on remotes that have them). */
@Composable
private fun PairingPad(vm: AppViewModel, p: PairUi) {
    val display = LocalTvDisplay.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("输入「${p.peer.name.ifEmpty { p.peer.host }}」上显示的 6 位配对码", style = MaterialTheme.typography.titleMedium, color = display.textColor)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            (0 until 6).forEach { i ->
                Text(
                    p.code.getOrNull(i)?.toString() ?: "",
                    style = MaterialTheme.typography.headlineMedium,
                    color = display.textColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.size(width = 52.dp, height = 64.dp).background(display.surfaceColor, RoundedCornerShape(10.dp)).padding(top = 10.dp),
                )
            }
        }
        if (p.error.isNotEmpty()) Text(p.error, color = TvColors.danger, style = MaterialTheme.typography.bodySmall)
        if (p.busy) Text("正在配对…", color = display.dimTextColor, style = MaterialTheme.typography.bodySmall)
        listOf(listOf("1", "2", "3", "4", "5"), listOf("6", "7", "8", "9", "0", "⌫")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { d -> PillButton(d, { vm.pairDigit(d) }) }
            }
        }
        PillButton("取消", vm::cancelPairing)
    }
}
