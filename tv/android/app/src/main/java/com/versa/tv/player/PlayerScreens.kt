package com.versa.tv.player

import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.versa.tv.core.Comment
import com.versa.tv.core.InteractAction
import com.versa.tv.core.MediaCard
import com.versa.tv.core.Mode
import com.versa.tv.core.PlaySession
import com.versa.tv.core.TvSettings
import com.versa.tv.remote.KeyInput
import com.versa.tv.remote.KeyPhase
import com.versa.tv.remote.LongPhase
import com.versa.tv.remote.RemoteKey
import com.versa.tv.remote.RemoteState
import com.versa.tv.remote.ShortPhase
import com.versa.tv.remote.UiIntent
import com.versa.tv.ui.AppViewModel
import com.versa.tv.ui.BottomScrim
import com.versa.tv.ui.CinemaClock
import com.versa.tv.ui.Cover
import com.versa.tv.ui.KeyHint
import com.versa.tv.ui.Load
import com.versa.tv.ui.LocalCoverUrl
import com.versa.tv.ui.LocalImageLoader
import com.versa.tv.ui.LocalIsTv
import com.versa.tv.ui.PillButton
import com.versa.tv.ui.ShortDrawerTab
import com.versa.tv.ui.SleepTimerMode
import com.versa.tv.ui.StatusMessage
import com.versa.tv.ui.TvSurface
import com.versa.tv.ui.VideoAspectMode
import com.versa.tv.ui.desktopModeName
import com.versa.tv.ui.formatTime
import com.versa.tv.ui.tvPointerClick
import com.versa.tv.ui.valueOrNull
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors
import com.versa.tv.ui.theme.TvDims
import com.versa.tv.ui.theme.horizontalFadingEdge
import com.versa.tv.ui.theme.liquidGlass
import kotlinx.coroutines.delay

private val SIDE_PANEL = 320.dp
private val DOCK_PREFERRED_MAX = 280.dp
private val DOCK_MIN_WIDTH = 160.dp
private val RIGHT_PANEL_MIN_CONTENT = 240.dp
private val SIDE_GAP = 24.dp
private val OVERLAY_SCRIM_FADE = 48.dp

internal fun fittedVideoSize(maxWidth: Dp, maxHeight: Dp, videoAspect: Float): DpSize {
    val aspect = videoAspect.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
    val width = minOf(maxWidth, maxHeight * aspect)
    return DpSize(width, minOf(maxHeight, width / aspect))
}

internal fun videoStageSize(maxWidth: Dp, maxHeight: Dp, videoAspect: Float, mode: VideoAspectMode): DpSize = when (mode) {
    VideoAspectMode.AUTO -> fittedVideoSize(maxWidth, maxHeight, videoAspect)
    VideoAspectMode.FILL -> DpSize(maxWidth, maxHeight)
    VideoAspectMode.RATIO_16_9 -> fittedVideoSize(maxWidth, maxHeight, 16f / 9f)
    VideoAspectMode.RATIO_4_3 -> fittedVideoSize(maxWidth, maxHeight, 4f / 3f)
    VideoAspectMode.CINEMA_21_9 -> fittedVideoSize(maxWidth, maxHeight, 21f / 9f)
}

internal fun shortOverscanH(maxWidth: Dp): Dp = minOf(TvDims.overscanH, maxWidth * 0.05f)
internal fun shortOverscanV(maxHeight: Dp): Dp = minOf(TvDims.overscanV, maxHeight * 0.05f)

internal data class ShortStageLayout(
    val stageSize: DpSize,
    val edgeH: Dp,
    val edgeV: Dp,
    val dockMaxWidth: Dp,
    val rightPanelWidth: Dp,
    val rightPanelStartPadding: Dp,
    val rightPanelOverlapsStage: Boolean,
)

/**
 * Unified stage & side-panel geometry for [ShortFeedScreen] across all TV/projector resolutions
 * (including 640x360dp, 853x480dp, 960x540dp) and video aspects (9:16, 3:4, 1:1, 16:9) (#267, #265).
 * The video always fits naturally in one centered slot, while the left dock and right panel sit in the
 * margins on wide portrait screens and float with a dark scrim when margins are narrow.
 */
internal fun shortStageLayout(maxWidth: Dp, maxHeight: Dp, videoAspect: Float): ShortStageLayout {
    val safeW = maxWidth.coerceAtLeast(1.dp)
    val safeH = maxHeight.coerceAtLeast(1.dp)
    val aspect = videoAspect.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.4f, 2.4f) ?: (16f / 9f)
    val stageSize = fittedVideoSize(safeW, safeH, aspect)
    val edgeH = shortOverscanH(safeW)
    val edgeV = shortOverscanV(safeH)
    val sideWidth = ((safeW - stageSize.width) / 2f).coerceAtLeast(0.dp)

    val dockMaxWidth = minOf(DOCK_PREFERRED_MAX, (safeW - edgeH * 2).coerceAtLeast(DOCK_MIN_WIDTH))

    val nonOverlapContent = sideWidth - edgeH - SIDE_GAP
    val rightPanelOverlapsStage = nonOverlapContent < RIGHT_PANEL_MIN_CONTENT
    val rightPanelStartPadding = if (rightPanelOverlapsStage) OVERLAY_SCRIM_FADE else SIDE_GAP
    val rightPanelWidth = if (rightPanelOverlapsStage) {
        val contentW = minOf(SIDE_PANEL, (safeW * 0.45f).coerceAtLeast(RIGHT_PANEL_MIN_CONTENT))
        minOf(safeW, contentW + edgeH + rightPanelStartPadding)
    } else {
        sideWidth
    }

    return ShortStageLayout(
        stageSize = stageSize,
        edgeH = edgeH,
        edgeV = edgeV,
        dockMaxWidth = dockMaxWidth,
        rightPanelWidth = rightPanelWidth,
        rightPanelStartPadding = rightPanelStartPadding,
        rightPanelOverlapsStage = rightPanelOverlapsStage,
    )
}

internal enum class ShortStageOverlay {
    /** Active video has rendered its first frame: expose the live surface. */
    NONE,
    /** Switching, resolving, or buffering before first frame: show opaque cover + loading hint. */
    LOADING,
    /** Switch/playback failed before first frame: show opaque cover + error message. */
    ERROR,
}

internal fun shortStageOverlay(
    session: PlaySession?,
    currentCardId: String?,
    switching: Boolean,
    renderedFirstFrame: Boolean,
    hasError: Boolean,
): ShortStageOverlay {
    val cardMismatch = session != null && currentCardId != null &&
        session.id != currentCardId && session.episodes.size <= 1
    val waitingForVideo = switching || session == null || cardMismatch || !renderedFirstFrame
    return when {
        hasError && waitingForVideo -> ShortStageOverlay.ERROR
        waitingForVideo -> ShortStageOverlay.LOADING
        else -> ShortStageOverlay.NONE
    }
}

/** Hardware-decoded video on a SurfaceView; Compose overlays draw above its hole. */
@Composable
fun PlayerSurface(pb: PlaybackController, modifier: Modifier = Modifier) {
    val player = pb.player
    val frameReady = pb.renderedFirstFrame
    val sessionId = pb.session?.sessionId
    AndroidView(
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        parent?.requestTransparentRegion(this@apply)
                        invalidate()
                    }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        parent?.requestTransparentRegion(this@apply)
                        invalidate()
                    }
                    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
                })
            }
        },
        modifier = modifier,
        // Clear only this view's surface so an older view releasing never strips a newer one (#265).
        onRelease = { view ->
            runCatching { pb.player?.clearVideoSurfaceView(view) }
            view.tag = null
        },
        update = { view ->
            if (view.tag !== player) {
                player?.setVideoSurfaceView(view)
                view.tag = player
            }
            // Refresh the punch-through hole once the new session's first frame arrives, even in clean-screen (#265).
            if (frameReady && sessionId != null) {
                view.parent?.requestTransparentRegion(view)
                view.invalidate()
            }
        },
    )
}

/** Canvas danmaku in the top [TvSettings.danmakuArea] of the video; only draw invalidates per frame. */
private val DanmakuShadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(1.5f, 1.5f), 3f)

@Composable
private fun DarkPlayerDisplay(content: @Composable () -> Unit) {
    val display = LocalTvDisplay.current
    val darkDisplay = remember(display) {
        if (!display.isLight) display
        else display.copy(
            autoDayNight = false,
            profile = com.versa.tv.ui.theme.CinemaDisplayProfile.OLED_PROJECTOR_BLACK,
        )
    }
    CompositionLocalProvider(LocalTvDisplay provides darkDisplay, content = content)
}

@Composable
fun DanmakuLayer(pb: PlaybackController, settings: TvSettings, live: Boolean, modifier: Modifier = Modifier) {
    if (!settings.danmakuEnabled) return
    val session = pb.session ?: return
    if (!session.danmaku.supported) return
    var bullets by remember { mutableStateOf(emptyList<Bullet>()) }
    var now by remember { mutableLongStateOf(0L) }
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val baseSp = 22f * settings.danmakuFontScale
    val density = androidx.compose.ui.platform.LocalDensity.current
    val lineHPx = with(density) { baseSp.sp.toPx() * 1.45f }.coerceAtLeast(1f)
    LaunchedEffect(session.sessionId, live, pb.isPlaying) {
        if (!live && !pb.isPlaying) {
            val pos = pb.positionMs()
            now = pos
            bullets = pb.danmaku.tick(pos)
            return@LaunchedEffect
        }
        while (true) {
            withFrameMillis { }
            val pos = if (live) SystemClock.uptimeMillis() else pb.positionMs()
            val next = pb.danmaku.tick(pos)
            if (next.isNotEmpty() || bullets.isNotEmpty()) {
                now = pos
                bullets = next
            }
        }
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .fillMaxHeight(settings.danmakuArea)
            .clipToBounds()
            .onSizeChanged { sz ->
                pb.danmaku.laneCount = (sz.height / lineHPx).toInt().coerceAtLeast(1)
            },
    ) {
        if (bullets.isEmpty()) return@Canvas
        bullets.forEach { b ->
            val layout: TextLayoutResult = measurer.measure(
                b.text,
                TextStyle(
                    color = Color(b.color).copy(alpha = settings.danmakuOpacity),
                    fontSize = (baseSp * (b.size / 25f).coerceIn(0.7f, 1.6f)).sp,
                    fontWeight = FontWeight.Medium,
                    shadow = DanmakuShadow,
                ),
            )
            val w = layout.size.width.toFloat()
            val x = when (b.kind) {
                BulletKind.SCROLL -> size.width - (now - b.startMs).toFloat() / pb.danmaku.scrollMs * (size.width + w)
                else -> (size.width - w) / 2f
            }
            drawText(layout, topLeft = Offset(x, b.lane * lineHPx))
        }
    }
}

/** Current subtitle lines, bilingual when the setting allows. */
@Composable
fun SubtitleLayer(pb: PlaybackController, settings: TvSettings, modifier: Modifier = Modifier) {
    val cues = pb.cues ?: return
    if (!settings.subtitlesEnabled) return
    var lines by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(cues, settings.subtitlesBilingual, pb.isPlaying) {
        if (!pb.isPlaying) {
            lines = cues.linesAt(pb.positionMs(), settings.subtitlesBilingual)
            return@LaunchedEffect
        }
        while (true) {
            val next = cues.linesAt(pb.positionMs(), settings.subtitlesBilingual)
            if (next != lines) lines = next
            delay(100)
        }
    }
    if (lines.isEmpty()) return
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        lines.forEachIndexed { i, line ->
            Text(
                line,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontSize = (if (i == 0) 24f else 18f).times(settings.subtitleFontScale).sp,
                    color = if (i == 0) Color.White else Color(0xFFE5E5EA),
                    fontWeight = FontWeight.Medium,
                    shadow = Shadow(Color.Black, Offset(2f, 2f), 4f),
                ),
            )
        }
    }
}

/** Chrome is shown on key or pointer input and hides 4 s later while playing. */
@Composable
private fun rememberChromeVisible(vm: AppViewModel, pinned: Boolean): Boolean {
    var visible by remember { mutableStateOf(true) }
    val playingOrBuffering = vm.playback.isPlaying || vm.playback.buffering
    LaunchedEffect(vm.playerInputTick, pinned, playingOrBuffering) {
        visible = true
        if (!pinned && playingOrBuffering) {
            delay(4_000)
            visible = false
        }
    }
    return visible
}

@Composable
private fun Modifier.playerPointerInput(vm: AppViewModel): Modifier = pointerInput(vm) {
    var lastMoveMs = 0L
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if ((event.type == PointerEventType.Enter || event.type == PointerEventType.Move) &&
                event.changes.any { it.type == PointerType.Mouse }
            ) {
                val now = SystemClock.uptimeMillis()
                if (now - lastMoveMs >= 450L) {
                    lastMoveMs = now
                    vm.showPlayerChrome()
                }
            }
        }
    }
}.tvPointerClick(
    onClick = {
        vm.showPlayerChrome()
        vm.intent(UiIntent.PlayerSurfaceClick)
    },
    onLongClick = { vm.onKey(KeyInput(RemoteKey.MENU)) },
)

// ------------------------------------------------------------------ long video

@Composable
fun LongPlayerScreen(vm: AppViewModel, state: RemoteState.LongPlayer) {
    DarkPlayerDisplay {
        if (!LocalIsTv.current) {
            TouchLongPlayer(vm, state)
            return@DarkPlayerDisplay
        }
        LongPlayerTvContent(vm, state)
    }
}

@Composable
private fun LongPlayerTvContent(vm: AppViewModel, state: RemoteState.LongPlayer) {
    val pb = vm.playback
    val session = pb.session
    val display = LocalTvDisplay.current
    val overscan = display.overscan
    val audio = audioStageInfo(session, vm.playOrigin, vm.sessionCoverUrl(session), pb.isPlaying, pb.buffering)
    val root = remember { FocusRequester() }
    val switchFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val phase = state.phase
    val isVod = session?.isLive != true && audio == null
    val canSwitchSource = isVod && vm.hasSwitchableSources()
    var dismissedStall by remember(session?.sessionId) { mutableStateOf(false) }

    LaunchedEffect(session?.sessionId, pb.buffering, pb.renderedFirstFrame, pb.error, canSwitchSource, dismissedStall, phase) {
        if (!canSwitchSource || phase != LongPhase.Playing) {
            vm.stallSwitchPromptActive = false
            return@LaunchedEffect
        }
        if (pb.error != null) {
            dismissedStall = false
            vm.stallSwitchPromptActive = true
            return@LaunchedEffect
        }
        if ((pb.buffering || !pb.renderedFirstFrame) && !dismissedStall) {
            delay(4_500L)
            if (phase == LongPhase.Playing && canSwitchSource && !dismissedStall) {
                vm.stallSwitchPromptActive = true
            }
        } else {
            vm.stallSwitchPromptActive = false
        }
    }

    // Where a pointer holds the seek bar, which keeps the chrome up until it lets go (#365).
    var pointerSeekMs by remember { mutableStateOf<Long?>(null) }
    val chrome = rememberChromeVisible(vm, pinned = phase != LongPhase.Playing || pb.isPaused || pointerSeekMs != null)
    val showPlaybackAlert = phase == LongPhase.Playing && (pb.error != null || (vm.stallSwitchPromptActive && canSwitchSource))
    LaunchedEffect(showPlaybackAlert) {
        vm.playbackAlertVisible = showPlaybackAlert
        if (showPlaybackAlert) {
            withFrameNanos { }
            runCatching { (if (canSwitchSource) switchFocus else retryFocus).requestFocus() }
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { vm.playbackAlertVisible = false }
    }
    // Auto-dismiss SourceBar back to Playing after 6s of idle so a quick single-tap ↑/↓ to check
    // the progress bar fades away cleanly without requiring Back.
    LaunchedEffect(vm.playerInputTick, phase) {
        if (phase == LongPhase.SourceBar) {
            delay(6_000L)
            vm.intent(UiIntent.CloseSourceBar)
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(root)
            .focusProperties { canFocus = !showPlaybackAlert && (phase == LongPhase.Playing || phase is LongPhase.SeekPreview) }
            .focusable()
            .playerPointerInput(vm),
    ) {
        if (audio == null) {
            PlayerSurface(pb, Modifier.align(Alignment.Center).size(videoStageSize(maxWidth, maxHeight, pb.videoAspect, vm.videoAspectMode)))
        } else {
            AudioPlayerStage(audio, vm.settings.oledPureBlack || display.pureBlack || display.lowMemoryMode, Modifier.fillMaxSize())
        }
        DanmakuLayer(pb, vm.settings, state.live, Modifier.align(Alignment.TopCenter).padding(top = overscan.v))
        SubtitleLayer(pb, vm.settings, Modifier.align(Alignment.BottomCenter).padding(bottom = if (phase == LongPhase.BottomDrawer) 230.dp else 64.dp, start = 96.dp, end = 96.dp))
        if (session == null) {
            if (pb.error == null && audio == null) {
                StatusMessage("正在解析播放地址…", Modifier.align(Alignment.Center))
            }
        } else {
            if (pb.buffering && pb.error == null && audio == null) {
                Text(
                    "缓冲中…",
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0xB3080A12), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            AnimatedVisibility(chrome && phase !is LongPhase.ChannelList && phase != LongPhase.BottomDrawer, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                PlayerChrome(vm, session, state, pointerSeekMs) { pointerSeekMs = it }
            }
            when (phase) {
                LongPhase.BottomDrawer -> BottomDrawer(vm, session, Modifier.align(Alignment.BottomCenter))
                LongPhase.ChannelList -> ChannelList(vm, Modifier.align(Alignment.CenterStart))
                else -> Unit
            }
        }
        AnimatedVisibility(
            visible = showPlaybackAlert,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            val resumeSec = vm.currentResumeSec()
            val isError = pb.error != null
            val title = if (isError) "播放失败" else "当前片源缓冲卡顿"
            val reason = friendlyPlaybackError(pb.error)
            val hint = buildString {
                if (isError && reason.isNotEmpty()) append(reason)
                if (resumeSec > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("已记住进度 ${formatTime(resumeSec.toLong())}")
                }
                if (isEmpty()) append("可切换其他片源继续观看，或重试当前线路")
            }
            Column(
                modifier = Modifier
                    .liquidGlass(shape = RoundedCornerShape(20.dp), isLight = false)
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFD6DCEB))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (canSwitchSource) {
                        PillButton(
                            text = if (vm.readyRouteIds.isNotEmpty()) "切换片源（秒切）" else "切换片源",
                            onClick = {
                                vm.playbackAlertVisible = false
                                vm.stallSwitchPromptActive = false
                                vm.switchToNextAvailableRoute()
                            },
                            modifier = Modifier
                                .focusRequester(switchFocus)
                                .focusProperties {
                                    up = FocusRequester.Cancel
                                    down = FocusRequester.Cancel
                                    left = FocusRequester.Cancel
                                    right = retryFocus
                                },
                            selected = true,
                            leading = "⚡",
                        )
                    }
                    PillButton(
                        text = if (isError) "重试" else "继续等待",
                        onClick = {
                            vm.playbackAlertVisible = false
                            vm.stallSwitchPromptActive = false
                            if (isError) {
                                vm.retryCurrentPlayback()
                            } else {
                                dismissedStall = true
                            }
                        },
                        modifier = Modifier
                            .focusRequester(retryFocus)
                            .focusProperties {
                                up = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                                left = if (canSwitchSource) switchFocus else FocusRequester.Cancel
                                right = FocusRequester.Cancel
                            },
                        selected = !canSwitchSource,
                    )
                }
            }
        }
    }
    LaunchedEffect(phase == LongPhase.Playing && !showPlaybackAlert) {
        if (phase == LongPhase.Playing && !showPlaybackAlert) {
            withFrameNanos { }
            runCatching { root.requestFocus() }
        }
    }
}

private fun friendlyPlaybackError(raw: String?): String {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return ""
    return when {
        s.contains("PARSING_CONTAINER", ignoreCase = true) || s.contains("MALFORMED", ignoreCase = true) ->
            "当前线路视频流格式异常或已失效"
        s.contains("IO_BAD_HTTP_STATUS", ignoreCase = true) || s.contains("403") || s.contains("404") ->
            "片源地址拒绝访问或已过期"
        s.contains("TIMEOUT", ignoreCase = true) || s.contains("NETWORK", ignoreCase = true) ->
            "片源连接超时，网络不稳定"
        s.contains("DECODER", ignoreCase = true) ->
            "当前线路编码不兼容，建议换源"
        else -> s.removePrefix("播放失败:").removePrefix("播放失败：").trim()
    }
}

@Composable
private fun rememberPlaybackPosition(pb: PlaybackController, sessionId: String, live: Boolean = false): Long {
    var pos by remember(sessionId) { mutableLongStateOf(pb.positionMs()) }
    LaunchedEffect(sessionId, live, pb.isPlaying) {
        if (live) return@LaunchedEffect
        pos = pb.positionMs()
        if (!pb.isPlaying) return@LaunchedEffect
        while (true) {
            delay(250)
            pos = pb.positionMs()
        }
    }
    return pos
}

@Composable
private fun TouchLongPlayer(vm: AppViewModel, state: RemoteState.LongPlayer) {
    val pb = vm.playback
    val session = pb.session
    val audio = audioStageInfo(session, vm.playOrigin, vm.sessionCoverUrl(session), pb.isPlaying, pb.buffering)
    val phase = state.phase
    val showPanel = phase == LongPhase.BottomDrawer || phase == LongPhase.ChannelList
    var chrome by rememberSaveable { mutableStateOf(true) }
    var activeTab by rememberSaveable { mutableStateOf<DrawerTab?>(null) }
    var lock by rememberSaveable { mutableStateOf(TouchLock.OPEN) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (audio == null) {
            TouchPlayerSurface(pb, Modifier.matchParentSize())
        } else {
            AudioPlayerStage(audio, vm.settings.oledPureBlack, Modifier.matchParentSize())
        }
        DanmakuLayer(
            pb, vm.settings, state.live,
            Modifier.align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        )
        SubtitleLayer(
            pb, vm.settings,
            Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(bottom = if (showPanel) 180.dp else if (chrome) 132.dp else 16.dp, start = 16.dp, end = 16.dp),
        )
        if (!showPanel && vm.remote is RemoteState.LongPlayer && !lock.locked) {
            // On live, a swipe up or down changes channel as ↑↓ do (#352).
            val swipe = if (state.live) Modifier.verticalSwipeSteps(session?.sessionId) { step ->
                vm.onKey(KeyInput(if (step > 0) RemoteKey.DOWN else RemoteKey.UP))
            } else Modifier
            Box(Modifier.matchParentSize().then(swipe).pointerInput(pb) {
                detectTapGestures(onTap = { chrome = !chrome }, onDoubleTap = { pb.togglePlayPause() })
            })
        }
        if (session == null) {
            if (pb.error != null) {
                Text(
                    pb.error!!,
                    color = TvColors.danger,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0xD91A1210), RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            } else if (audio == null) {
                StatusMessage("正在解析播放地址…", Modifier.align(Alignment.Center))
            }
        } else {
            if (pb.buffering && audio == null) Text("缓冲中…", color = TvColors.textDim, modifier = Modifier.align(Alignment.Center))
            pb.error?.let {
                val errMod = if (audio != null) {
                    Modifier.align(Alignment.BottomCenter)
                        .safeDrawingPadding()
                        .padding(bottom = if (showPanel || chrome) 148.dp else 28.dp)
                        .background(Color(0xD91A1210), RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                } else {
                    Modifier.align(Alignment.Center).padding(top = 60.dp)
                }
                Text(it, color = TvColors.danger, modifier = errMod)
            }
            when (phase) {
                LongPhase.BottomDrawer -> BottomDrawer(vm, session, Modifier.align(Alignment.BottomCenter), activeTab)
                LongPhase.ChannelList -> ChannelList(vm, Modifier.align(Alignment.CenterStart))
                else -> if (chrome && !lock.locked) TouchLongControls(vm, session, Modifier.align(Alignment.BottomCenter)) { tab ->
                    activeTab = tab
                    vm.onKey(KeyInput(RemoteKey.MENU))
                }
            }
        }
        TouchPlayerHeader((session?.title ?: audio?.albumTitle).orEmpty(), (chrome || showPanel || session == null) && !lock.locked,
            Modifier.align(Alignment.TopCenter)) { vm.onKey(KeyInput(RemoteKey.BACK)) }
        TouchLockLayer(lock, controlsShown = chrome && !showPanel && session != null) { next ->
            if (next.locked != lock.locked) chrome = !next.locked
            lock = next
        }
    }
}

internal data class AudioStageInfo(
    val albumTitle: String,
    val episodeTitle: String,
    val authorLine: String,
    val statusText: String,
    val episodeProgress: String,
    val coverUrl: String,
    val active: Boolean,
)

internal fun audioStageInfo(
    session: PlaySession?,
    origin: MediaCard?,
    coverUrl: String,
    isPlaying: Boolean,
    buffering: Boolean,
): AudioStageInfo? {
    val source = session?.source ?: origin?.source
    if (source != Mode.XIMALAYA) return null
    val album = session?.title?.takeIf { it.isNotBlank() }
        ?: origin?.title?.takeIf { it.isNotBlank() }
        ?: "喜马拉雅"
    val epFromList = session?.episodes?.firstOrNull { it.index == session.currentEpisodeIndex }?.title.orEmpty()
    val rawEp = session?.subtitle?.takeIf { it.isNotBlank() }
        ?: epFromList.takeIf { it.isNotBlank() }
        ?: origin?.subtitle?.takeIf { it.isNotBlank() }
            .orEmpty()
    val episode = if (rawEp == album) "" else rawEp
    val author = (session?.author?.takeIf { it.isNotBlank() } ?: origin?.author.orEmpty())
        .let { if (it.isNotBlank()) "主播 · $it" else "" }
    val status = when {
        session == null -> "正在解析音频…"
        buffering -> "缓冲中…"
        isPlaying -> "正在收听"
        else -> "已暂停"
    }
    val epProgress = if (session != null && session.episodes.size > 1) {
        val pos = session.episodes.indexOfFirst { it.index == session.currentEpisodeIndex }.takeIf { it >= 0 } ?: session.currentEpisodeIndex
        "第 ${pos + 1} / ${session.episodes.size} 集"
    } else {
        ""
    }
    return AudioStageInfo(
        albumTitle = album,
        episodeTitle = episode,
        authorLine = author,
        statusText = status,
        episodeProgress = epProgress,
        coverUrl = coverUrl,
        active = session != null && isPlaying && !buffering,
    )
}

@Composable
private fun AudioPlayerStage(info: AudioStageInfo, oledPureBlack: Boolean, modifier: Modifier = Modifier) {
    val coral = Color(0xFFF86442)
    BoxWithConstraints(modifier.background(Color(0xFF0A0706))) {
        if (!oledPureBlack && info.coverUrl.isNotEmpty()) {
            Cover(info.coverUrl, Modifier.fillMaxSize(), alpha = 0.16f, maxSizePx = 160)
        }
        val glowPeak = if (oledPureBlack) Color(0x2BF86442) else Color(0x47F86442)
        val glowMid = if (oledPureBlack) Color(0x12F86442) else Color(0x1FF86442)
        Canvas(Modifier.fillMaxSize()) {
            val radius = maxOf(size.width, size.height) * 0.62f
            drawRect(
                Brush.radialGradient(
                    colors = listOf(glowPeak, glowMid, Color.Transparent),
                    center = Offset(size.width * 0.36f, size.height * 0.48f),
                    radius = radius.coerceAtLeast(1f),
                ),
            )
            drawRect(
                Brush.verticalGradient(
                    0f to Color(0xB8050404),
                    0.45f to Color(0x30050404),
                    1f to Color(0xD9050404),
                ),
            )
        }
        val wide = maxWidth >= 540.dp && maxHeight >= 300.dp
        if (wide) {
            val artSize = minOf(188.dp, maxHeight * 0.36f).coerceAtLeast(112.dp)
            Row(
                Modifier.align(Alignment.Center)
                    .then(if (LocalIsTv.current) Modifier else Modifier.safeDrawingPadding())
                    .padding(horizontal = if (LocalIsTv.current) TvDims.overscanH + 24.dp else 32.dp)
                    .widthIn(max = 760.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AudioArtworkCard(info.coverUrl, artSize, showVinyl = true)
                Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AudioStatusRow(info, coral)
                    Text(
                        info.albumTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (info.episodeTitle.isNotEmpty()) {
                        Text(
                            info.episodeTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color(0xFFFFD8C9),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (info.authorLine.isNotEmpty()) {
                        Text(
                            info.authorLine,
                            style = MaterialTheme.typography.bodyLarge,
                            color = TvColors.textDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            val artSize = minOf(212.dp, maxWidth * 0.54f, maxHeight * 0.34f).coerceAtLeast(108.dp)
            Column(
                Modifier.align(Alignment.Center).safeDrawingPadding().padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AudioArtworkCard(info.coverUrl, artSize, showVinyl = false)
                AudioStatusRow(info, coral)
                Text(
                    info.albumTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (info.episodeTitle.isNotEmpty()) {
                    Text(
                        info.episodeTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFFFD8C9),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (info.authorLine.isNotEmpty()) {
                    Text(
                        info.authorLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TvColors.textDim,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioStatusRow(info: AudioStageInfo, coral: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier
                .background(if (info.active) Color(0x2EF86442) else Color(0x22FFFFFF), RoundedCornerShape(50))
                .border(1.dp, if (info.active) Color(0x73F86442) else Color(0x2EFFFFFF), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                if (info.active) "▶" else "❚❚",
                style = MaterialTheme.typography.labelSmall,
                color = if (info.active) coral else TvColors.textDim,
            )
            Text(
                info.statusText,
                style = MaterialTheme.typography.labelMedium,
                color = if (info.active) Color.White else TvColors.textDim,
            )
        }
        if (info.episodeProgress.isNotEmpty()) {
            Text(info.episodeProgress, style = MaterialTheme.typography.labelLarge, color = TvColors.textDim)
        }
    }
}

@Composable
private fun AudioArtworkCard(coverUrl: String, artSize: Dp, showVinyl: Boolean) {
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.width(if (showVinyl) artSize * 1.2f else artSize).height(artSize)) {
        if (showVinyl) {
            Canvas(Modifier.size(artSize * 0.92f).align(Alignment.CenterEnd)) {
                val r = size.minDimension / 2f
                drawCircle(Color(0xFF151212), r)
                drawCircle(Color(0x24FFFFFF), r, style = Stroke(1.dp.toPx()))
                listOf(0.82f, 0.68f, 0.54f).forEach { ring ->
                    drawCircle(Color(0x16FFFFFF), r * ring, style = Stroke(1.dp.toPx()))
                }
                drawCircle(Color(0xFFF86442), r * 0.30f)
                drawCircle(Color(0xFF0C0908), r * 0.09f)
            }
        }
        Box(
            Modifier.size(artSize)
                .align(Alignment.CenterStart)
                .clip(shape)
                .background(Brush.linearGradient(listOf(Color(0xFF38160E), Color(0xFF170B09))))
                .border(1.dp, Color(0x33FFFFFF), shape),
        ) {
            XimalayaArtworkFallback(Modifier.fillMaxSize())
            if (coverUrl.isNotBlank() && LocalImageLoader.current != null) {
                Cover(coverUrl, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun XimalayaArtworkFallback(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawCircle(Color(0x2EF86442), radius = unit * 0.36f, center = Offset(cx, cy))
        val archR = unit * 0.22f
        val archTopY = cy - archR * 0.92f
        drawArc(
            color = Color(0xFFF86442),
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - archR, archTopY),
            size = Size(archR * 2f, archR * 2f),
            style = Stroke(width = unit * 0.055f, cap = StrokeCap.Round),
        )
        val cupW = unit * 0.095f
        val cupH = unit * 0.21f
        val cupY = cy - unit * 0.01f
        val cupCorner = CornerRadius(cupW / 2f)
        drawRoundRect(Color(0xFFF86442), Offset(cx - archR - cupW / 2f, cupY), Size(cupW, cupH), cupCorner)
        drawRoundRect(Color(0xFFF86442), Offset(cx + archR - cupW / 2f, cupY), Size(cupW, cupH), cupCorner)
        val barStroke = unit * 0.048f
        val barGap = unit * 0.085f
        drawLine(Color(0xEBFFFFFF), Offset(cx - barGap, cy + unit * 0.03f), Offset(cx - barGap, cy + unit * 0.14f), barStroke, StrokeCap.Round)
        drawLine(Color.White, Offset(cx, cy - unit * 0.03f), Offset(cx, cy + unit * 0.20f), barStroke, StrokeCap.Round)
        drawLine(Color(0xEBFFFFFF), Offset(cx + barGap, cy + unit * 0.03f), Offset(cx + barGap, cy + unit * 0.14f), barStroke, StrokeCap.Round)
    }
}

@Composable
private fun TouchLongControls(vm: AppViewModel, s: PlaySession, modifier: Modifier, openTab: (DrawerTab) -> Unit) {
    val pb = vm.playback
    Column(
        modifier.fillMaxWidth().background(BottomScrim)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!s.isLive) {
            TouchSeekBar(rememberPlaybackPosition(pb, s.sessionId), pb.durationMs(), pb::seekTo)
        } else {
            Text("● 直播中", color = TvColors.danger, style = MaterialTheme.typography.titleSmall)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { PillButton(if (pb.isPlaying) "暂停" else "播放", pb::togglePlayPause, Modifier.heightIn(min = 48.dp)) }
            if (s.isLive && vm.liveList != null) {
                item { PillButton("频道列表", { vm.onKey(KeyInput(RemoteKey.LEFT)) }, Modifier.heightIn(min = 48.dp)) }
            }
            items(drawerTabs(s)) { tab ->
                val tabLabel = tab.labelFor(s.source)
                val text = when (tab) {
                    DrawerTab.ROUTES -> s.routes.firstOrNull { it.active }?.let { "$tabLabel ${it.name}" } ?: tabLabel
                    DrawerTab.QUALITY -> s.qualities.firstOrNull { it.active }?.let { "$tabLabel ${it.label}" } ?: tabLabel
                    DrawerTab.SPEED -> "倍速 ${speedText(pb.speed)}"
                    else -> tabLabel
                }
                PillButton(text, { openTab(tab) }, Modifier.heightIn(min = 48.dp))
            }
        }
    }
}

@Composable
private fun PlayerChrome(vm: AppViewModel, s: PlaySession, state: RemoteState.LongPlayer, pointerSeekMs: Long?, onPointerSeek: (Long?) -> Unit) {
    val pb = vm.playback
    val display = LocalTvDisplay.current
    val overscan = display.overscan
    val pos = rememberPlaybackPosition(pb, s.sessionId, live = s.isLive)
    val dur = pb.durationMs()
    val preview = (state.phase as? LongPhase.SeekPreview)?.offsetSec
    val activeRoute = s.routes.firstOrNull { it.active }
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .padding(horizontal = overscan.h, vertical = overscan.v),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOf(
                    s.subtitle,
                    s.author,
                    activeRoute?.takeIf { s.source == Mode.TVBOX && s.routes.size > 1 }?.let { "线路：${it.name}" },
                    vm.readyRouteIds.takeIf { it.isNotEmpty() && s.source == Mode.TVBOX }?.let { "⚡ ${it.size} 备源就绪" },
                ).filter { !it.isNullOrEmpty() }.joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = Color(0xD6FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (vm.sleepTimerMode != SleepTimerMode.OFF) {
                Spacer(Modifier.width(12.dp))
                val sleepBadge = when (vm.sleepTimerMode) {
                    SleepTimerMode.END_OF_EPISODE -> "🌙 播完本集"
                    else -> "🌙 ${vm.sleepRemainingMin}m"
                }
                Text(
                    sleepBadge,
                    style = MaterialTheme.typography.labelLarge,
                    color = TvColors.gold,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (display.showClock) {
                Spacer(Modifier.width(16.dp))
                CinemaClock(color = Color.White.copy(alpha = 0.85f))
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(BottomScrim)
                .padding(start = overscan.h, end = overscan.h, bottom = overscan.v, top = 40.dp),
        ) {
            if (s.isLive) {
                Text("● 直播中", color = TvColors.danger, style = MaterialTheme.typography.titleSmall)
            } else {
                val shown = pointerSeekMs ?: if (preview != null) (pos + preview * 1000L).coerceIn(0, dur.coerceAtLeast(0)) else pos
                if (preview != null) {
                    Text(
                        "${if (preview >= 0) "+" else ""}${preview}s → ${formatTime(shown / 1000)}",
                        style = MaterialTheme.typography.headlineSmall,
                        color = LocalAccent.current,
                    )
                }
                // An air mouse can press or drag anywhere on the bar, its 32 dp a wide target for a
                // shaky pointer; it thickens and shows its thumb while the pointer is on it (#365).
                val hover = remember { MutableInteractionSource() }
                val lit = hover.collectIsHoveredAsState().value || pointerSeekMs != null || state.phase == LongPhase.SourceBar
                val accent = LocalAccent.current
                val fraction = (shown.toFloat() / dur.coerceAtLeast(1)).coerceIn(0f, 1f)
                // Bilibili-inspired sleek progress bar with glowing white-ringed thumb + inline time
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        formatTime(shown / 1000),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                    )
                    Canvas(Modifier.weight(1f).height(28.dp).hoverable(hover).seekBarInput(dur, 0.dp, onPointerSeek, pb::seekTo)) {
                        val thick = (if (lit) 5.5.dp else 4.dp).toPx()
                        val top = center.y - thick / 2
                        val corner = CornerRadius(thick / 2)
                        val fillW = size.width * fraction
                        drawRoundRect(Color(0x40FFFFFF), Offset(0f, top), Size(size.width, thick), corner)
                        if (fillW > 0f) {
                            drawRoundRect(accent, Offset(0f, top), Size(fillW, thick), corner)
                        }
                        val thumbR = (if (lit) 7.dp else 5.dp).toPx()
                        drawCircle(Color.White, thumbR, Offset(fillW, center.y))
                        drawCircle(accent, thumbR * 0.62f, Offset(fillW, center.y))
                    }
                    Text(
                        formatTime(dur / 1000),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xCCFFFFFF),
                    )
                    if (pb.isPaused) {
                        Text("❚❚ 已暂停", style = MaterialTheme.typography.labelMedium, color = Color(0xB8FFFFFF))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (s.isLive) {
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        if ((vm.liveList?.flat?.size ?: 0) > 1) KeyHint("↑ ↓", "换台")
                        if (vm.liveList != null) KeyHint("OK / ← →", "频道列表") { vm.onKey(KeyInput(RemoteKey.LEFT)) }
                        KeyHint("长按 OK / 菜单", if (s.source == Mode.TVBOX && s.routes.size > 1) "换源 / 选集 / 设置" else "播放设置") { vm.onKey(KeyInput(RemoteKey.MENU)) }
                    }
                } else {
                    // Bottom-left: Bilibili-style playback controls (上一集 / 播放暂停 / 下一集 / 倍速) + switchable sources
                    PlayerSourceStrip(
                        vm = vm,
                        session = s,
                        interactive = state.phase == LongPhase.SourceBar,
                        modifier = Modifier.weight(1f),
                    )
                    // Bottom-right: concise remote control hints
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        KeyHint("← →", "快进退")
                        if (s.episodes.size > 1) KeyHint("双击 ↑↓", "上下集")
                        else if ((vm.playbackQueue?.cards?.size ?: 0) > 1) KeyHint("双击 ↑↓", "切视频")
                        KeyHint("长按 OK / 菜单", "设置") { vm.onKey(KeyInput(RemoteKey.MENU)) }
                    }
                }
            }
        }
    }
}

private data class HudSourceChip(
    val id: String,
    val label: String,
    val active: Boolean,
    val isAction: Boolean = false,
    val onSelect: () -> Unit,
)

@Composable
private fun PlayerSourceStrip(
    vm: AppViewModel,
    session: PlaySession,
    interactive: Boolean,
    modifier: Modifier = Modifier,
) {
    val pb = vm.playback
    val accent = LocalAccent.current
    val firstFocus = remember { FocusRequester() }
    val rowState = rememberLazyListState()
    val hasSteps = session.episodes.size > 1 || (vm.playbackQueue?.cards?.size ?: 0) > 1
    val chips = remember(session.sessionId, session.id, session.routes, session.author, vm.activeAltSources, pb.isPaused, pb.speed, hasSteps) {
        buildList {
            // Bilibili-style transport controls: 上一集 · 播放/暂停 · 下一集 · 倍速
            if (hasSteps) {
                add(
                    HudSourceChip(
                        id = "act:prev",
                        label = "⏮ 上一集",
                        active = false,
                        isAction = true,
                        onSelect = { vm.stepEpisode(-1) },
                    ),
                )
            }
            add(
                HudSourceChip(
                    id = "act:playpause",
                    label = if (pb.isPaused) "▶ 播放" else "❚❚ 暂停",
                    active = false,
                    isAction = true,
                    onSelect = { pb.togglePlayPause(); vm.showPlayerChrome() },
                ),
            )
            if (hasSteps) {
                add(
                    HudSourceChip(
                        id = "act:next",
                        label = "⏭ 下一集",
                        active = false,
                        isAction = true,
                        onSelect = { vm.stepEpisode(+1) },
                    ),
                )
            }
            add(
                HudSourceChip(
                    id = "act:speed",
                    label = "倍速 ${speedText(pb.speed)}",
                    active = pb.speed != 1f,
                    isAction = true,
                    onSelect = { vm.cyclePlaybackSpeed() },
                ),
            )
            // Current playing source + switchable sources
            if (session.routes.size > 1) {
                session.routes.forEach { r ->
                    add(
                        HudSourceChip(
                            id = "route:${r.id}",
                            label = r.name.ifBlank { "默认线路" },
                            active = r.active,
                            onSelect = {
                                if (!r.active) vm.switchRoute(r.id)
                                vm.intent(UiIntent.PickedFromList)
                            },
                        ),
                    )
                }
            } else {
                val curLabel = listOf(session.author, session.routes.firstOrNull()?.name)
                    .firstOrNull { !it.isNullOrBlank() }
                    ?: desktopModeName(session.source, vm.modeInfo(session.source).label)
                add(
                    HudSourceChip(
                        id = "cur:${session.id}",
                        label = curLabel,
                        active = true,
                        onSelect = { vm.intent(UiIntent.PickedFromList) },
                    ),
                )
            }
            vm.activeAltSources
                .filter { it.card.id != session.id }
                .take(8)
                .forEach { alt ->
                    add(
                        HudSourceChip(
                            id = "alt:${alt.card.id}",
                            label = alt.siteName.ifBlank { alt.card.author.ifBlank { "备用片源" } },
                            active = false,
                            onSelect = {
                                vm.switchToAltSourceDuringPlayback(alt)
                                vm.intent(UiIntent.PickedFromList)
                            },
                        ),
                    )
                }
        }
    }
    LaunchedEffect(interactive, chips.size) {
        if (interactive && chips.isNotEmpty()) {
            withFrameNanos { }
            runCatching { firstFocus.requestFocus() }
        }
    }
    LazyRow(
        state = rowState,
        modifier = modifier.horizontalFadingEdge(rowState, 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(chips, key = { _, c -> c.id }) { idx, chip ->
            val isFirst = idx == 0
            val isLast = idx == chips.lastIndex
            val isDefaultFocus = chip.id == "act:playpause"
            val mod = Modifier
                .height(30.dp)
                .then(if (interactive && isDefaultFocus) Modifier.focusRequester(firstFocus) else Modifier)
                .focusProperties {
                    canFocus = interactive
                    if (isFirst) left = FocusRequester.Cancel
                    if (isLast) right = FocusRequester.Cancel
                }
            TvSurface(
                onClick = chip.onSelect,
                modifier = mod,
                shape = RoundedCornerShape(50),
                container = when {
                    chip.active -> accent.copy(alpha = 0.36f)
                    chip.isAction -> Color(0x52FFFFFF)
                    else -> Color(0x34FFFFFF)
                },
                focusedContainer = accent.copy(alpha = 0.68f),
                onFocus = { if (it) vm.showPlayerChrome() },
            ) {
                Box(
                    modifier = Modifier.fillMaxHeight().padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (!chip.isAction && chip.active) "● ${chip.label}" else chip.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private enum class DrawerTab(val label: String) {
    EPISODES("选集"), ROUTES("线路"), QUALITY("画质"), SPEED("倍速"), ASPECT("画面"), SLEEP("定时"), SUBTITLES("字幕"), DANMAKU("弹幕"), SKIP("片头片尾"), INTERACT("互动");

    fun labelFor(source: Mode): String = when {
        source == Mode.TVBOX && this == ROUTES -> "换源"
        source == Mode.XIMALAYA && this == ROUTES -> "选集区间"
        source == Mode.XIMALAYA && this == QUALITY -> "音质"
        else -> label
    }
}

private fun drawerTabs(s: PlaySession) = buildList {
    if (s.episodes.size > 1) add(DrawerTab.EPISODES)
    if (s.routes.size > 1) add(DrawerTab.ROUTES)
    if (s.qualities.isNotEmpty()) add(DrawerTab.QUALITY)
    if (!s.isLive) add(DrawerTab.SPEED)
    if (s.source != Mode.XIMALAYA) add(DrawerTab.ASPECT)
    add(DrawerTab.SLEEP)
    if (s.subtitles.isNotEmpty()) add(DrawerTab.SUBTITLES)
    if (s.danmaku.supported) add(DrawerTab.DANMAKU)
    if (s.skipIntroSec > 0 || s.skipOutroSec > 0) add(DrawerTab.SKIP)
    if (s.actions.canLike || s.actions.canCollect || s.actions.canFollow) add(DrawerTab.INTERACT)
}

@Composable
private fun BottomDrawer(vm: AppViewModel, s: PlaySession, modifier: Modifier, initialTab: DrawerTab? = null) {
    val isTv = LocalIsTv.current
    val pb = vm.playback
    val tabs = drawerTabs(s)
    var rawTab by rememberSaveable { mutableStateOf(initialTab ?: tabs.firstOrNull() ?: DrawerTab.SPEED) }
    val tab = rawTab.takeIf { it in tabs } ?: tabs.firstOrNull() ?: DrawerTab.SPEED
    val first = remember { FocusRequester() }
    fun picked() = vm.intent(UiIntent.PickedFromList)
    val padding = if (isTv) {
        val overscan = LocalTvDisplay.current.overscan
        Modifier.padding(start = overscan.h, end = overscan.h, bottom = overscan.v, top = 36.dp)
    } else {
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 36.dp)
    }
    Column(
        modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2000000), Color.Black))).then(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(4.dp), modifier = if (isTv) Modifier.focusRestorer(first) else Modifier) {
            items(tabs) { t ->
                PillButton(t.labelFor(s.source), { rawTab = t }, if (isTv && t == tabs.first()) Modifier.focusRequester(first) else Modifier, selected = t == tab, onFocus = { if (it) rawTab = t })
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(4.dp), modifier = if (isTv) Modifier.focusRestorer() else Modifier) {
            when (tab) {
                DrawerTab.EPISODES -> items(s.episodes, key = { it.index }) { ep ->
                    PillButton(ep.title.ifEmpty { "第${ep.index + 1}集" }, { vm.playEpisode(ep.index); picked() }, selected = ep.index == s.currentEpisodeIndex)
                }
                DrawerTab.ROUTES -> {
                    if (s.source == Mode.TVBOX && s.routes.size > 1) {
                        item("quick-next-route") {
                            PillButton(
                                text = if (vm.readyRouteIds.isNotEmpty()) "智能切换下一源（秒切）" else "智能切换下一源",
                                onClick = { vm.switchToNextAvailableRoute(); picked() },
                                selected = true,
                                leading = "⚡",
                            )
                        }
                    }
                    items(s.routes, key = { it.id }) { r ->
                        val ready = r.id in vm.readyRouteIds && !r.active
                        PillButton(
                            text = if (ready) "⚡ ${r.name}" else r.name,
                            onClick = { vm.switchRoute(r.id); picked() },
                            selected = r.active,
                        )
                    }
                }
                DrawerTab.QUALITY -> items(s.qualities, key = { it.id }) { q -> PillButton(q.label, { vm.switchQuality(q.id); picked() }, selected = q.active) }
                DrawerTab.SPEED -> items(PlaybackController.SPEEDS) { sp ->
                    PillButton(speedText(sp), { pb.setPlaybackSpeed(sp); picked() }, selected = pb.speed == sp)
                }
                DrawerTab.ASPECT -> items(VideoAspectMode.entries) { m ->
                    PillButton(m.label, { vm.setVideoAspect(m); picked() }, selected = vm.videoAspectMode == m)
                }
                DrawerTab.SLEEP -> items(SleepTimerMode.entries) { m ->
                    val label = if (m == vm.sleepTimerMode && vm.sleepRemainingMin > 0) "${m.label}（剩 ${vm.sleepRemainingMin}m）" else m.label
                    PillButton(label, { vm.setSleepTimer(m); picked() }, selected = vm.sleepTimerMode == m)
                }
                DrawerTab.SUBTITLES -> {
                    item { PillButton("关闭", { vm.updateSettings { it.copy(subtitlesEnabled = false) }; pb.selectSubtitle(null) }, selected = pb.subtitleId == null) }
                    items(s.subtitles, key = { it.id }) { t ->
                        PillButton(t.label, { vm.updateSettings { it.copy(subtitlesEnabled = true) }; pb.selectSubtitle(t) }, selected = pb.subtitleId == t.id)
                    }
                    item { PillButton(if (vm.settings.subtitlesBilingual) "双语：开" else "双语：关", { vm.updateSettings { it.copy(subtitlesBilingual = !it.subtitlesBilingual) } }) }
                }
                DrawerTab.DANMAKU -> {
                    item {
                        PillButton(
                            if (vm.settings.danmakuEnabled) "弹幕：开" else "弹幕：关",
                            {
                                val next = !vm.settings.danmakuEnabled
                                vm.updateSettings { it.copy(danmakuEnabled = next) }
                                pb.setDanmakuEnabled(next)
                            },
                            selected = vm.settings.danmakuEnabled,
                        )
                    }
                    items(listOf(0.3f to "稀疏", 0.6f to "适中", 1f to "密集")) { (d, label) ->
                        PillButton(label, { vm.updateSettings { it.copy(danmakuDensity = d) }; pb.danmaku.density = d }, selected = vm.settings.danmakuDensity == d)
                    }
                    items(listOf(0.25f, 0.35f, 0.5f, 1f)) { a ->
                        PillButton("区域 ${(a * 100).toInt()}%", { vm.updateSettings { it.copy(danmakuArea = a) } }, selected = vm.settings.danmakuArea == a)
                    }
                }
                DrawerTab.SKIP -> item {
                    PillButton(
                        "跳过片头 ${s.skipIntroSec}s / 片尾 ${s.skipOutroSec}s：" + if (vm.settings.skipIntroOutro) "开" else "关",
                        { vm.updateSettings { it.copy(skipIntroOutro = !it.skipIntroOutro) } },
                        selected = vm.settings.skipIntroOutro,
                    )
                }
                DrawerTab.INTERACT -> {
                    if (s.actions.canLike) {
                        val likeText = if (s.actions.liked) "已赞 ${s.actions.likeCount}" else "点赞 ${s.actions.likeCount}"
                        item { PillButton(likeText.trim(), { vm.interact(InteractAction.LIKE) }, selected = s.actions.liked, leading = "♥") }
                    }
                    if (s.source == Mode.BILI) {
                        item { PillButton("投币", { vm.interact(InteractAction.COIN) }) }
                        item { PillButton("一键三连", { vm.interact(InteractAction.TRIPLE) }) }
                    }
                    if (s.actions.canCollect) {
                        val collectLabel = if (s.source == Mode.XIMALAYA) {
                            if (s.actions.collected) "已订阅" else "订阅"
                        } else {
                            if (s.actions.collected) "已收藏" else "收藏"
                        }
                        item { PillButton(collectLabel, { vm.interact(InteractAction.COLLECT) }, selected = s.actions.collected, leading = "★") }
                    }
                    if (s.actions.canFollow) {
                        val followLabel = listOf(if (s.actions.followed) "已关注" else "关注", s.author).filter { it.isNotEmpty() }.joinToString(" ")
                        item { PillButton(followLabel, { vm.interact(InteractAction.FOLLOW) }, selected = s.actions.followed) }
                    }
                }
            }
        }
    }
    if (isTv) LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

@Composable
private fun ChannelList(vm: AppViewModel, modifier: Modifier) {
    val live = vm.liveList ?: return
    val isTv = LocalIsTv.current
    val first = remember { FocusRequester() }
    var group by rememberSaveable { mutableStateOf(live.groups.indexOfFirst { g -> g.second.any { it == live.flat.getOrNull(live.index) } }.coerceAtLeast(0)) }
    val padding = if (isTv) {
        val overscan = LocalTvDisplay.current.overscan
        Modifier.padding(start = overscan.h, top = overscan.v, bottom = overscan.v, end = 64.dp)
    } else {
        Modifier.safeDrawingPadding().padding(start = 16.dp, top = 60.dp, bottom = 16.dp, end = 16.dp)
    }
    Row(
        modifier.fillMaxHeight().background(Brush.horizontalGradient(listOf(Color(0xF5000000), Color(0xE0000000), Color.Transparent))).then(padding),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (live.groups.size > 1) {
            LazyColumn(Modifier.width(if (isTv) 140.dp else 108.dp).then(if (isTv) Modifier.focusRestorer() else Modifier), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(live.groups) { i, g ->
                    PillButton(g.first.ifEmpty { "全部" }, { group = i }, Modifier.fillMaxWidth(), selected = i == group, onFocus = { if (it) group = i })
                }
            }
        }
        val offset = live.groups.take(group).sumOf { it.second.size }
        val channels = live.groups.getOrNull(group)?.second.orEmpty()
        // Opens at the channel playing, which takes focus: one scrolled out of view could not (#222).
        val list = remember(group) { androidx.compose.foundation.lazy.LazyListState(firstVisibleItemIndex = (live.index - offset).coerceIn(0, (channels.size - 1).coerceAtLeast(0))) }
        LazyColumn(Modifier.width(240.dp).then(if (isTv) Modifier.focusRestorer() else Modifier), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(channels) { i, ch ->
                val flat = offset + i
                val label = if (ch.source == Mode.LIVE && ch.author.isNotEmpty() && ch.author != ch.title) "${ch.author} · ${ch.title}" else ch.title
                PillButton(
                    "${flat + 1}  $label",
                    { vm.playLiveChannel(flat); vm.intent(UiIntent.PickedFromList) },
                    Modifier.fillMaxWidth().let { if (isTv && flat == live.index) it.focusRequester(first) else it },
                    selected = flat == live.index,
                )
            }
        }
    }
    if (isTv) LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

// ------------------------------------------------------------------ vertical stage

/**
 * Desktop-inspired vertical theater stage for Douyin / TikTok & Hongguo short dramas on TV:
 * - Douyin / TikTok: full-height centered vertical video + right floating circular icon rail
 *   (Avatar/Follow, Like, Comment, Collect, Quality/Speed, Clean Screen) + bottom-left caption & thin progress bar.
 * - Hongguo Short Drama: Desktop-style top drama header (Title, Episode pill, 追剧 heart, clock) +
 *   centered full-height drama stage + bottom coral progress & theater control bar + right-side Episode/Related/Comment drawer.
 */
@Composable
fun ShortFeedScreen(vm: AppViewModel, state: RemoteState.ShortFeed) {
    DarkPlayerDisplay {
        if (!LocalIsTv.current) {
            TouchShortFeed(vm, state)
            return@DarkPlayerDisplay
        }
        ShortFeedTvContent(vm, state)
    }
}

@Composable
private fun ShortFeedTvContent(vm: AppViewModel, state: RemoteState.ShortFeed) {
    val pb = vm.playback
    val session = pb.session
    val card = vm.playbackQueue?.current
    val activeSource = session?.source ?: card?.source ?: vm.mode
    val isHongguo = activeSource == Mode.HONGGUO
    val root = remember { FocusRequester() }
    var cleanScreen by remember { mutableStateOf(false) }
    val coverUrl = card?.let { LocalCoverUrl.current(it) } ?: session?.cover.orEmpty()
    val docked = state.phase == ShortPhase.ACTION_DOCK
    val drawer = state.phase == ShortPhase.SIDE_DRAWER && session != null
    val options = state.phase == ShortPhase.OPTIONS && session != null
    var pointerSeekMs by remember { mutableStateOf<Long?>(null) }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(root)
            .focusProperties { canFocus = !docked && !drawer && !options }
            .focusable()
            .playerPointerInput(vm),
    ) {
        val display = LocalTvDisplay.current
        // Lightweight atmospheric tint behind vertical video (avoids heavy 1080p 48dp real-time blur during decoding).
        if (!vm.settings.oledPureBlack && !display.pureBlack && !display.lowMemoryMode) {
            val accent = LocalAccent.current
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.14f), Color(0xFF06070B), Color.Black),
                        ),
                    ),
            )
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Keep ShortVideoStage in one fixed Box slot for the whole feed session so portrait/landscape
            // switches never tear down and recreate SurfaceView (#265).
            val layout = shortStageLayout(maxWidth, maxHeight, pb.videoAspect)
            val relatedCount = vm.relatedWorks?.valueOrNull?.size ?: 0
            val chrome = rememberChromeVisible(
                vm,
                pinned = docked || drawer || options || pb.isPaused || pointerSeekMs != null,
            )
            val hudShown = !drawer && !options && !cleanScreen && (chrome || docked)

            ShortVideoStage(vm, coverUrl, Modifier.align(Alignment.Center).size(layout.stageSize))

            // Centered translucent play glyph ONLY when explicitly paused (never during rebuffering)
            if (pb.isPaused && session != null && pb.renderedFirstFrame && pb.error == null && !drawer && !options) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(68.dp)
                        .background(Color(0x88000000), CircleShape)
                        .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        Icons.Outlined.PlayArrow,
                        contentDescription = "已暂停",
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(38.dp),
                    )
                }
            } else if (pb.buffering && session != null && pb.renderedFirstFrame && pb.error == null && !drawer && !options) {
                Text(
                    "缓冲中…",
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0xB3080A12), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            if (isHongguo) {
                // --- Hongguo Short Drama Desktop-Style Stage ---
                FadingPanel(hudShown, Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    HongguoDesktopTopBar(
                        vm = vm,
                        session = session,
                        fallbackTitle = card?.title.orEmpty(),
                        edgeH = layout.edgeH,
                        edgeV = layout.edgeV,
                    )
                }
                FadingPanel(docked, Modifier.align(Alignment.CenterStart)) {
                    HongguoDesktopLeftControls(
                        vm = vm,
                        session = session,
                        dockFocused = docked,
                        cleanScreen = cleanScreen,
                        relatedCount = relatedCount,
                        edgeH = layout.edgeH,
                        onToggleClean = {
                            cleanScreen = !cleanScreen
                            if (docked) vm.intent(UiIntent.PickedFromList)
                        },
                    )
                }
                FadingPanel(hudShown, Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    HongguoDesktopBottomBar(
                        vm = vm,
                        session = session,
                        edgeH = layout.edgeH,
                        edgeV = layout.edgeV,
                        pointerSeekMs = pointerSeekMs,
                        onPointerSeek = { pointerSeekMs = it },
                    )
                }
            } else {
                // --- Douyin / TikTok Desktop-Style Stage ---
                FadingPanel(hudShown, Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    DouyinDesktopTopBar(
                        source = activeSource,
                        session = session,
                        speed = pb.speed,
                        edgeH = layout.edgeH,
                        edgeV = layout.edgeV,
                    )
                }
                FadingPanel(hudShown, Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                    DouyinDesktopBottomBar(
                        vm = vm,
                        session = session,
                        fallbackAuthor = card?.author.orEmpty(),
                        fallbackTitle = card?.title.orEmpty(),
                        edgeH = layout.edgeH,
                        edgeV = layout.edgeV,
                        pointerSeekMs = pointerSeekMs,
                        onPointerSeek = { pointerSeekMs = it },
                    )
                }
                FadingPanel(hudShown || docked, Modifier.align(Alignment.CenterEnd)) {
                    DouyinDesktopActionRail(
                        vm = vm,
                        session = session,
                        fallbackAuthor = card?.author.orEmpty(),
                        dockFocused = docked,
                        cleanScreen = cleanScreen,
                        edgeH = layout.edgeH,
                        onToggleClean = {
                            cleanScreen = !cleanScreen
                            if (docked) vm.intent(UiIntent.PickedFromList)
                        },
                    )
                }
            }

            // Floating discrete "恢复显示" badge only for non-Hongguo (Hongguo left dock already has "显示信息")
            if (cleanScreen && docked && !isHongguo) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = layout.edgeV + 18.dp),
                ) {
                    val restoreFocus = remember { FocusRequester() }
                    PillButton(
                        text = "退出清屏 · 显示控制栏",
                        onClick = {
                            cleanScreen = false
                            vm.intent(UiIntent.PickedFromList)
                        },
                        modifier = Modifier.focusRequester(restoreFocus),
                        selected = true,
                    )
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        runCatching { restoreFocus.requestFocus() }
                    }
                }
            }

            when {
                drawer -> ShortRightPanelBox(layout, scrim = true, modifier = Modifier.align(Alignment.CenterEnd)) {
                    SideDrawer(vm, session)
                }
                options -> ShortRightPanelBox(layout, scrim = true, modifier = Modifier.align(Alignment.CenterEnd)) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        PlaybackOptionsPanel(vm, session, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
    LaunchedEffect(state.phase == ShortPhase.FEED_PLAYING || state.phase == ShortPhase.SPEED_2X) {
        if (state.phase == ShortPhase.FEED_PLAYING || state.phase == ShortPhase.SPEED_2X) {
            withFrameNanos { }
            runCatching { root.requestFocus() }
        }
    }
}

private fun formatCompactCount(n: Long): String = when {
    n >= 100_000_000L -> "%.1f亿".format(n / 100_000_000.0)
    n >= 10_000L -> "%.1f万".format(n / 10_000.0)
    n > 0L -> n.toString()
    else -> ""
}

private val DOUYIN_CRIMSON = Color(0xFFFE2C55)
private val HONGGUO_CORAL = Color(0xFFFF4D3D)
private val COLLECT_GOLD = Color(0xFFFFC53D)

/** Versa Desktop-style top bar for Douyin / TikTok player: subtle platform pill, active quality/speed & wall clock. */
@Composable
private fun DouyinDesktopTopBar(
    source: Mode,
    session: PlaySession?,
    speed: Float,
    edgeH: Dp,
    edgeV: Dp,
) {
    val display = LocalTvDisplay.current
    val brandColor = if (source == Mode.TIKTOK) Color(0xFF25F4EE) else DOUYIN_CRIMSON
    val brandLabel = if (source == Mode.TIKTOK) "TikTok" else "抖音"
    val activeQuality = session?.qualities?.firstOrNull { it.active }?.label.orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0x9E000000), Color.Transparent)))
            .padding(horizontal = edgeH, vertical = edgeV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .background(Color(0x66161823), RoundedCornerShape(50))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).background(brandColor, CircleShape))
            Text(brandLabel, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
        }
        if (session?.isLive == true) {
            Text(
                "● 直播中",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier
                    .background(DOUYIN_CRIMSON.copy(alpha = 0.85f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        if (activeQuality.isNotEmpty()) {
            Text(
                activeQuality,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .background(Color(0x55FFFFFF), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (speed != 1f) {
            Text(
                speedText(speed),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = brandColor,
                modifier = Modifier
                    .background(brandColor.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        if (display.showClock) {
            CinemaClock(color = Color.White.copy(alpha = 0.85f))
        }
    }
}

/**
 * Versa Desktop-style floating vertical right action rail for Douyin / TikTok (`internal/app/ui.go` `rail()`):
 * Author avatar + Follow badge, Like, Comments, Collect, Quality/Speed, and Clean Screen.
 */
@Composable
private fun DouyinDesktopActionRail(
    vm: AppViewModel,
    session: PlaySession?,
    fallbackAuthor: String,
    dockFocused: Boolean,
    cleanScreen: Boolean,
    edgeH: Dp,
    onToggleClean: () -> Unit,
) {
    val pb = vm.playback
    val firstFocus = remember { FocusRequester() }
    val actions = session?.actions
    val authorName = session?.author?.ifBlank { fallbackAuthor } ?: fallbackAuthor
    val authorInitial = authorName.trim().firstOrNull()?.uppercase() ?: "抖"
    val likeText = formatCompactCount(actions?.likeCount ?: 0L).ifEmpty { "点赞" }
    val commentText = formatCompactCount(actions?.commentCount ?: 0L).ifEmpty {
        if (session?.source == Mode.TIKTOK && pb.cues != null) "文案" else "评论"
    }
    val collectText = if (actions?.collected == true) "已收藏" else "收藏"
    val showAvatar = actions?.canFollow == true || authorName.isNotEmpty()
    val showLike = actions?.canLike == true
    val showComment = session != null
    val showCollect = actions?.canCollect == true
    val showSettings = session == null || !session.isLive || session.qualities.isNotEmpty()
    val firstSlot = when {
        showAvatar -> 0
        showLike -> 1
        showComment -> 2
        showCollect -> 3
        else -> 4
    }

    Column(
        modifier = Modifier
            .padding(end = edgeH, bottom = 52.dp)
            .background(
                Brush.horizontalGradient(listOf(Color.Transparent, Color(0x66000000))),
                RoundedCornerShape(28.dp),
            )
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .focusProperties { canFocus = dockFocused }
            .focusRestorer(firstFocus),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1) 作者头像 / 关注（有关注能力时优先触发关注，否则关闭播放器搜作者作品）
        if (showAvatar) {
            val followed = actions?.followed == true
            com.versa.tv.ui.TvSurface(
                onClick = {
                    if (actions?.canFollow == true) {
                        vm.interact(InteractAction.FOLLOW)
                    } else if (authorName.isNotEmpty()) {
                        vm.searchSameTitleAcrossSources(authorName)
                    }
                },
                shape = CircleShape,
                container = Color.Transparent,
                focusedContainer = Color.White.copy(alpha = 0.16f),
                modifier = Modifier
                    .size(width = 56.dp, height = 62.dp)
                    .then(if (dockFocused && firstSlot == 0) Modifier.focusRequester(firstFocus) else Modifier),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .background(
                                Brush.linearGradient(listOf(Color(0xFF2B2D3E), Color(0xFF181A24))),
                                CircleShape,
                            )
                            .border(2.dp, Color.White.copy(alpha = 0.92f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            authorInitial,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                    }
                    if (actions?.canFollow == true) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 4.dp)
                                .size(22.dp)
                                .background(if (followed) Color(0xFF222634) else DOUYIN_CRIMSON, CircleShape)
                                .border(1.5.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                imageVector = if (followed) Icons.Outlined.Check else Icons.Outlined.Add,
                                contentDescription = if (followed) "已关注" else "关注",
                                colorFilter = ColorFilter.tint(Color.White),
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }
        }

        // 2) 点赞 (native Douyin crimson heart with spring bounce)
        if (showLike) {
            val liked = actions.liked
            DouyinRailCircleButton(
                icon = if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                label = likeText,
                tint = if (liked) DOUYIN_CRIMSON else Color.White,
                activeBg = liked,
                popTrigger = liked,
                modifier = if (dockFocused && firstSlot == 1) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = { vm.interact(InteractAction.LIKE) },
            )
        }

        // 3) 查看评论 / 选集
        if (showComment) {
            DouyinRailCircleButton(
                icon = Icons.Outlined.ChatBubbleOutline,
                label = if (session.episodes.size > 1) "选集" else commentText,
                tint = Color.White,
                modifier = if (dockFocused && firstSlot == 2) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = {
                    vm.openShortDrawer(if (session.episodes.size > 1) ShortDrawerTab.EPISODES else ShortDrawerTab.COMMENTS)
                },
            )
        }

        // 4) 收藏 (native Douyin gold star with spring bounce)
        if (showCollect) {
            val collected = actions.collected
            DouyinRailCircleButton(
                icon = if (collected) Icons.Filled.Star else Icons.Outlined.StarBorder,
                label = collectText,
                tint = if (collected) COLLECT_GOLD else Color.White,
                activeBg = collected,
                popTrigger = collected,
                modifier = if (dockFocused && firstSlot == 3) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = { vm.interact(InteractAction.COLLECT) },
            )
        }

        // 5) 设置 (quality, speed, danmaku & playback settings)
        if (showSettings) {
            DouyinRailCircleButton(
                icon = Icons.Outlined.Settings,
                label = "设置",
                tint = if (pb.speed != 1f) DOUYIN_CRIMSON else Color.White,
                modifier = if (dockFocused && firstSlot == 4) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = { vm.intent(UiIntent.OpenPlaybackOptions) },
            )
        }
    }

    LaunchedEffect(dockFocused) {
        if (dockFocused) {
            repeat(3) {
                withFrameNanos { }
                if (runCatching { firstFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
    }
}

@Composable
private fun DouyinRailCircleButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    activeBg: Boolean = false,
    popTrigger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val iconScale by animateFloatAsState(
        targetValue = if (popTrigger) 1.18f else 1.0f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 420f),
        label = "douyinIconPop",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        com.versa.tv.ui.TvSurface(
            onClick = onClick,
            shape = CircleShape,
            container = if (activeBg) tint.copy(alpha = 0.22f) else Color(0x52181A24),
            focusedContainer = Color.White.copy(alpha = 0.28f),
            modifier = modifier.size(44.dp),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .border(1.dp, if (activeBg) tint.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    imageVector = icon,
                    contentDescription = label,
                    colorFilter = ColorFilter.tint(tint),
                    modifier = Modifier.size(22.dp).graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    },
                )
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                shadow = Shadow(Color.Black.copy(alpha = 0.65f), Offset(0f, 1f), 3f),
            ),
            color = Color.White.copy(alpha = 0.92f),
            maxLines = 1,
        )
    }
}

/** Versa Desktop-style bottom author caption + sleek crimson progress bar for Douyin / TikTok. */
@Composable
private fun DouyinDesktopBottomBar(
    vm: AppViewModel,
    session: PlaySession?,
    fallbackAuthor: String,
    fallbackTitle: String,
    edgeH: Dp,
    edgeV: Dp,
    pointerSeekMs: Long?,
    onPointerSeek: (Long?) -> Unit,
) {
    val pb = vm.playback
    val accent = if (session?.source == Mode.TIKTOK) Color(0xFF25F4EE) else DOUYIN_CRIMSON
    val author = session?.author?.ifEmpty { null } ?: fallbackAuthor
    val title = session?.title?.ifEmpty { null } ?: fallbackTitle
    val pos = if (session != null) rememberPlaybackPosition(pb, session.sessionId) else 0L
    val dur = pb.durationMs()
    val shown = pointerSeekMs ?: pos

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xA6000000), Color(0xE0000000))))
            .padding(start = edgeH, end = edgeH + 84.dp, top = 36.dp, bottom = edgeV),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (author.isNotEmpty()) {
            Text(
                "@$author",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 1f), 4f),
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (title.isNotEmpty()) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 1f), 3f),
                ),
                color = Color.White.copy(alpha = 0.90f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 560.dp),
            )
        }
        if (session != null && !session.isLive && dur > 0) {
            ShortDesktopProgressBar(
                positionMs = shown,
                durationMs = dur,
                accentColor = accent,
                pointerSeekMs = pointerSeekMs,
                onPointerSeek = onPointerSeek,
                onSeekTo = pb::seekTo,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (session != null && !session.isLive && dur > 0) {
                Text(
                    "${formatTime(shown / 1000)} / ${formatTime(dur / 1000)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.88f),
                )
            }
            if (!pb.isPlaying) {
                Text("❚❚ 已暂停", style = MaterialTheme.typography.labelMedium, color = accent)
            }
            Spacer(Modifier.weight(1f))
            KeyHint("↑ ↓", "切视频")
            KeyHint("← / 菜单", "互动栏") { vm.onKey(KeyInput(RemoteKey.MENU)) }
            KeyHint("→", if (session?.source == Mode.TIKTOK && pb.cues != null) "双语文案" else "评论") {
                vm.onKey(KeyInput(RemoteKey.RIGHT, KeyPhase.UP))
            }
            KeyHint("按住 →", "2×倍速")
        }
    }
}

/**
 * Versa Desktop-style top drama header for Hongguo Short Drama (`internal/app/hg_player.go` `hgStageTopOverlay`):
 * Drama title, frosted episode capsule (`第 X / N 集`), coral-red `追剧 / 已追剧` pill, quality/speed & wall clock.
 */
@Composable
private fun HongguoDesktopTopBar(
    vm: AppViewModel,
    session: PlaySession?,
    fallbackTitle: String,
    edgeH: Dp,
    edgeV: Dp,
) {
    val pb = vm.playback
    val display = LocalTvDisplay.current
    val title = session?.title?.ifBlank { fallbackTitle } ?: fallbackTitle.ifBlank { "红果短剧" }
    val totalEp = session?.episodes?.size ?: 0
    val curEp = (session?.currentEpisodeIndex ?: 0) + 1
    val collected = session?.actions?.collected == true
    val activeQuality = session?.qualities?.firstOrNull { it.active }?.label.orEmpty()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xB8000000), Color.Transparent)))
            .padding(horizontal = edgeH, vertical = edgeV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (totalEp > 0) {
            Text(
                if (totalEp > 1) "第 $curEp / $totalEp 集" else "第 $curEp 集",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                modifier = Modifier
                    .background(Color(0x38FFFFFF), RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        if (session?.actions?.canCollect == true) {
            Row(
                modifier = Modifier
                    .background(
                        if (collected) HONGGUO_CORAL.copy(alpha = 0.30f) else Color(0x28FFFFFF),
                        RoundedCornerShape(50),
                    )
                    .border(
                        1.dp,
                        if (collected) HONGGUO_CORAL.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.22f),
                        RoundedCornerShape(50),
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    imageVector = if (collected) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(if (collected) HONGGUO_CORAL else Color.White),
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    if (collected) "已追剧" else "追剧",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (activeQuality.isNotEmpty()) {
            Text(
                activeQuality,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.90f),
                modifier = Modifier
                    .background(Color(0x33FFFFFF), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (pb.speed != 1f) {
            Text(
                speedText(pb.speed),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = HONGGUO_CORAL,
                modifier = Modifier
                    .background(HONGGUO_CORAL.copy(alpha = 0.24f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (display.showClock) {
            CinemaClock(color = Color.White.copy(alpha = 0.85f))
        }
    }
}

/**
 * Versa Desktop-inspired vertical theater control dock on the left margin for Hongguo Short Drama:
 * navigated vertically via ↑ / ↓ (so → cleanly closes ACTION_DOCK per RemoteMachine), and directly clickable by pointer.
 */
@Composable
private fun HongguoDesktopLeftControls(
    vm: AppViewModel,
    session: PlaySession?,
    dockFocused: Boolean,
    cleanScreen: Boolean,
    relatedCount: Int,
    edgeH: Dp,
    onToggleClean: () -> Unit,
) {
    val pb = vm.playback
    val firstFocus = remember { FocusRequester() }
    val eps = session?.episodes.orEmpty()
    val hasMultipleEps = eps.size > 1
    val curEpPos = eps.indexOfFirst { it.index == session?.currentEpisodeIndex }.let { if (it >= 0) it else 0 }
    val totalEps = eps.size
    val collected = session?.actions?.collected == true
    val optsLabel = session?.let { playbackOptionsText(it, pb.speed) } ?: "倍速 ${speedText(pb.speed)}"

    Column(
        modifier = Modifier
            .padding(start = edgeH)
            .width(IntrinsicSize.Max)
            .widthIn(min = 148.dp, max = 210.dp)
            .background(Color(0x9412141D), RoundedCornerShape(18.dp))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .focusRestorer(firstFocus),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        HongguoControlChip(
            icon = if (pb.isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
            label = if (pb.isPaused) "继续播放" else "暂停播放",
            modifier = Modifier.fillMaxWidth().then(if (dockFocused) Modifier.focusRequester(firstFocus) else Modifier),
            onClick = { pb.togglePlayPause() },
        )
        if (hasMultipleEps) {
            HongguoControlChip(
                icon = Icons.Outlined.SkipPrevious,
                label = "上一集",
                enabled = curEpPos > 0,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (curEpPos > 0) {
                        vm.playEpisode(eps[curEpPos - 1].index)
                        if (dockFocused) vm.intent(UiIntent.PickedFromList)
                    }
                },
            )
            HongguoControlChip(
                icon = Icons.Outlined.SkipNext,
                label = "下一集",
                enabled = curEpPos + 1 < totalEps,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (curEpPos + 1 < totalEps) {
                        vm.playEpisode(eps[curEpPos + 1].index)
                        if (dockFocused) vm.intent(UiIntent.PickedFromList)
                    }
                },
            )
        }
        if (session?.actions?.canCollect == true) {
            HongguoControlChip(
                icon = if (collected) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                label = if (collected) "已追剧" else "追剧",
                selected = collected,
                accentColor = HONGGUO_CORAL,
                modifier = Modifier.fillMaxWidth(),
                onClick = { vm.interact(InteractAction.COLLECT) },
            )
        }
        if (hasMultipleEps) {
            HongguoControlChip(
                icon = Icons.Outlined.GridView,
                label = "选集 · 共${totalEps}集",
                accentColor = HONGGUO_CORAL,
                modifier = Modifier.fillMaxWidth(),
                onClick = { vm.openShortDrawer(ShortDrawerTab.EPISODES) },
            )
        }
        HongguoControlChip(
            icon = Icons.Outlined.VideoLibrary,
            label = if (relatedCount > 0) "相关作品 ($relatedCount)" else "相关作品",
            modifier = Modifier.fillMaxWidth(),
            onClick = { vm.openRelatedWorksDrawer() },
        )
        if (session != null) {
            HongguoControlChip(
                icon = Icons.Outlined.ChatBubbleOutline,
                label = formatCompactCount(session.actions.commentCount).let { if (it.isNotEmpty()) "评论 · $it" else "评论" },
                modifier = Modifier.fillMaxWidth(),
                onClick = { vm.openShortDrawer(ShortDrawerTab.COMMENTS) },
            )
            HongguoControlChip(
                icon = Icons.Outlined.Tune,
                label = optsLabel,
                selected = pb.speed != 1f,
                accentColor = HONGGUO_CORAL,
                modifier = Modifier.fillMaxWidth(),
                onClick = { vm.intent(UiIntent.OpenPlaybackOptions) },
            )
        }
        HongguoControlChip(
            icon = if (cleanScreen) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
            label = if (cleanScreen) "显示信息" else "清屏模式",
            modifier = Modifier.fillMaxWidth(),
            onClick = onToggleClean,
        )
    }

    LaunchedEffect(dockFocused) {
        if (dockFocused) {
            repeat(3) {
                withFrameNanos { }
                if (runCatching { firstFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
    }
}

/**
 * Versa Desktop-style bottom coral progress bar & status strip for Hongguo Short Drama (`internal/app/hg_player.go` `hgProgress`).
 */
@Composable
private fun HongguoDesktopBottomBar(
    vm: AppViewModel,
    session: PlaySession?,
    edgeH: Dp,
    edgeV: Dp,
    pointerSeekMs: Long?,
    onPointerSeek: (Long?) -> Unit,
) {
    val pb = vm.playback
    val pos = if (session != null) rememberPlaybackPosition(pb, session.sessionId) else 0L
    val dur = pb.durationMs()
    val shown = pointerSeekMs ?: pos
    val hasMultipleEps = (session?.episodes?.size ?: 0) > 1

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB8000000), Color(0xEB000000))))
            .padding(start = edgeH, end = edgeH, top = 32.dp, bottom = edgeV),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (session != null && !session.isLive && dur > 0) {
            ShortDesktopProgressBar(
                positionMs = shown,
                durationMs = dur,
                accentColor = HONGGUO_CORAL,
                pointerSeekMs = pointerSeekMs,
                onPointerSeek = onPointerSeek,
                onSeekTo = pb::seekTo,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (session != null && dur > 0) {
                Text(
                    "${formatTime(shown / 1000)} / ${formatTime(dur / 1000)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.90f),
                )
            }
            if (!pb.isPlaying) {
                Text("❚❚ 已暂停", style = MaterialTheme.typography.labelMedium, color = HONGGUO_CORAL)
            }
            Spacer(Modifier.weight(1f))
            KeyHint("↑ ↓", if (hasMultipleEps) "上下集" else "上下条")
            KeyHint("← / 菜单", "剧集控制") { vm.onKey(KeyInput(RemoteKey.MENU)) }
            KeyHint("→", if (hasMultipleEps) "选集 / 相关 / 评论" else "相关 / 评论") {
                vm.onKey(KeyInput(RemoteKey.RIGHT, KeyPhase.UP))
            }
            KeyHint("按住 →", "2×倍速")
        }
    }
}

@Composable
private fun HongguoControlChip(
    icon: ImageVector,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    accentColor: Color = HONGGUO_CORAL,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    com.versa.tv.ui.TvSurface(
        onClick = { if (enabled) onClick() },
        shape = RoundedCornerShape(50),
        container = when {
            !enabled -> Color(0x18FFFFFF)
            selected -> accentColor.copy(alpha = 0.28f)
            else -> Color(0x28FFFFFF)
        },
        focusedContainer = accentColor.copy(alpha = 0.44f),
        modifier = modifier.height(34.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = 1.dp,
                    color = if (selected) accentColor.copy(alpha = 0.78f) else Color.White.copy(alpha = if (enabled) 0.18f else 0.08f),
                    shape = RoundedCornerShape(50),
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Image(
                imageVector = icon,
                contentDescription = null,
                colorFilter = ColorFilter.tint(
                    when {
                        !enabled -> Color.White.copy(alpha = 0.35f)
                        selected -> accentColor
                        else -> Color.White
                    },
                ),
                modifier = Modifier.size(16.dp),
            )
            Text(
                label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ShortDesktopProgressBar(
    positionMs: Long,
    durationMs: Long,
    accentColor: Color,
    pointerSeekMs: Long?,
    onPointerSeek: (Long?) -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val lit = hover.collectIsHoveredAsState().value || pointerSeekMs != null
    val fraction = (positionMs.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(22.dp)
            .hoverable(hover)
            .seekBarInput(durationMs, 0.dp, onPointerSeek, onSeekTo),
    ) {
        val thick = (if (lit) 5.dp else 3.dp).toPx()
        val top = center.y - thick / 2f
        val corner = CornerRadius(thick / 2f)
        drawRoundRect(Color(0x4DFFFFFF), Offset(0f, top), Size(size.width, thick), corner)
        drawRoundRect(accentColor, Offset(0f, top), Size(size.width * fraction, thick), corner)
        if (lit) {
            drawCircle(Color.White, 6.5.dp.toPx(), Offset(size.width * fraction, center.y))
        }
    }
}

@Composable
private fun TouchShortFeed(vm: AppViewModel, state: RemoteState.ShortFeed) {
    val pb = vm.playback
    val session = pb.session
    val card = vm.playbackQueue?.current
    val coverUrl = card?.let { LocalCoverUrl.current(it) } ?: session?.cover.orEmpty()
    val drawer = state.phase == ShortPhase.SIDE_DRAWER && session != null
    val options = state.phase == ShortPhase.OPTIONS && session != null
    var chrome by rememberSaveable { mutableStateOf(true) }
    var clean by rememberSaveable { mutableStateOf(false) }
    var lock by rememberSaveable { mutableStateOf(TouchLock.OPEN) }
    val showControls = !lock.locked && !drawer && !options && (chrome || state.phase == ShortPhase.ACTION_DOCK)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val portrait = maxHeight >= maxWidth
        if (!portrait && !vm.settings.oledPureBlack && !LocalTvDisplay.current.lowMemoryMode && coverUrl.isNotEmpty()) {
            Cover(coverUrl, Modifier.matchParentSize(), alpha = 0.16f, maxSizePx = 160)
            Box(Modifier.matchParentSize().background(Color(0x99000000)))
        }
        val stage = if (portrait) Modifier.matchParentSize()
        else Modifier.align(Alignment.Center).size(fittedVideoSize(maxWidth, maxHeight, pb.videoAspect))
        val touchScale = if (portrait) touchShortVideoScale(maxWidth, maxHeight, pb.videoAspect) else TouchVideoScale.FIT
        ShortVideoStage(vm, coverUrl, stage, raisedSubtitles = showControls, touchScale = touchScale)
        if (state.phase == ShortPhase.FEED_PLAYING && vm.remote is RemoteState.ShortFeed && !lock.locked) {
            Box(Modifier.matchParentSize().shortFeedTouchGestures(
                pb, session?.sessionId,
                onTap = { chrome = !chrome },
                onStep = { step -> vm.onKey(KeyInput(if (step > 0) RemoteKey.DOWN else RemoteKey.UP)) },
            ))
        }
        if (drawer) {
            Box(Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(start = 12.dp, end = 12.dp, top = 64.dp, bottom = 12.dp).widthIn(max = 360.dp)) {
                SideDrawer(vm, session)
            }
        } else if (options) {
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { vm.intent(UiIntent.PickedFromList) } })
            PlaybackOptionsPanel(
                vm, session,
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(12.dp),
            )
        } else if (showControls) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(BottomScrim)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!clean) ShortInfo(session, card?.author.orEmpty(), card?.title.orEmpty())
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { PillButton(if (pb.isPlaying) "暂停" else "播放", pb::togglePlayPause, Modifier.heightIn(min = 48.dp)) }
                    if (session != null) {
                        item {
                            val label = when {
                                session.episodes.size > 1 -> "选集"
                                session.source == Mode.TIKTOK && pb.cues != null -> "双语文案"
                                else -> "评论"
                            }
                            PillButton(label, {
                                vm.openShortDrawer(if (session.episodes.size > 1) ShortDrawerTab.EPISODES else ShortDrawerTab.COMMENTS)
                            }, Modifier.heightIn(min = 48.dp))
                        }
                    }
                    val relatedCount = vm.relatedWorks?.valueOrNull?.size ?: 0
                    items(shortFeedButtons(session, clean, pb.speed, relatedCount)) { button ->
                        PillButton(
                            button.text,
                            {
                                vm.pressDock(button.action) {
                                    clean = !clean
                                    chrome = !clean
                                    if (state.phase == ShortPhase.ACTION_DOCK) vm.intent(UiIntent.PickedFromList)
                                }
                            },
                            Modifier.heightIn(min = 48.dp),
                            leading = button.icon,
                            selected = button.selected,
                        )
                    }
                }
            }
        }
        TouchPlayerHeader("", (showControls || drawer || options || session == null) && !lock.locked,
            Modifier.align(Alignment.TopCenter)) { vm.onKey(KeyInput(RemoteKey.BACK)) }
        TouchLockLayer(lock, controlsShown = showControls && session != null) { next ->
            if (next.locked != lock.locked) chrome = !next.locked
            lock = next
        }
    }
}

@Composable
private fun ShortRightPanelBox(
    layout: ShortStageLayout,
    scrim: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val bg = if (scrim) {
        Modifier.background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xCC000000), Color(0xE6000000))))
    } else {
        Modifier
    }
    Box(
        modifier.fillMaxHeight().width(layout.rightPanelWidth).then(bg)
            .padding(start = layout.rightPanelStartPadding, end = layout.edgeH, top = layout.edgeV, bottom = layout.edgeV),
    ) {
        content()
    }
}

@Composable
private fun ShortVideoStage(
    vm: AppViewModel,
    coverUrl: String,
    modifier: Modifier,
    raisedSubtitles: Boolean = false,
    touchScale: TouchVideoScale = TouchVideoScale.FIT,
) {
    val isTv = LocalIsTv.current
    val pb = vm.playback
    val session = pb.session
    val card = vm.playbackQueue?.current
    val overlay = shortStageOverlay(session, card?.id, pb.switching, pb.renderedFirstFrame, pb.error != null)
    Box(modifier) {
        if (isTv) PlayerSurface(pb, Modifier.fillMaxSize()) else TouchPlayerSurface(pb, Modifier.matchParentSize(), touchScale)
        val danmakuModifier = if (isTv) {
            Modifier.align(Alignment.TopCenter).padding(top = TvDims.overscanV + 34.dp)
        } else {
            Modifier.align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        }
        DanmakuLayer(pb, vm.settings, session?.isLive == true, danmakuModifier)
        val subtitleInset = if (isTv) 56.dp else if (raisedSubtitles) 144.dp else 24.dp
        SubtitleLayer(
            pb, vm.settings,
            Modifier.align(Alignment.BottomCenter)
                .then(
                    if (isTv) Modifier
                    else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                )
                .padding(bottom = subtitleInset, start = 12.dp, end = 12.dp),
        )
        if (overlay != ShortStageOverlay.NONE) {
            // Solid black + full-opacity cover blocks stale frames from the previous video until the new
            // video renders its first frame; removing it forces a redraw even in clean-screen mode (#265).
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val coverScale = if (!isTv && touchScale == TouchVideoScale.FIT) ContentScale.Fit else ContentScale.Crop
                if (coverUrl.isNotEmpty()) Cover(coverUrl, Modifier.fillMaxSize(), contentScale = coverScale, alpha = 1f)
                if (overlay == ShortStageOverlay.ERROR) {
                    Box(Modifier.fillMaxSize().background(Color(0x88000000)))
                } else {
                    Text(
                        "加载中…",
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center)
                            .background(Color(0x88000000), RoundedCornerShape(16.dp))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        }
        if (pb.boosted) {
            Text(
                "▶▶ 2× 倍速中",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter)
                    .then(
                        if (isTv) Modifier
                        else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                    )
                    .padding(top = if (isTv) 40.dp else 64.dp).background(Color(0x99000000), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        pb.error?.let {
            Text(
                it,
                color = TvColors.danger,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xD91A1210), RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/** Outside any Row or Column, so it takes the plain AnimatedVisibility, not a scoped one. */
@Composable
private fun FadingPanel(shown: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(shown, modifier, enter = fadeIn(), exit = fadeOut()) { content() }
}

@Composable
private fun ShortInfo(s: PlaySession?, fallbackAuthor: String, fallbackTitle: String) {
    val author = s?.author?.ifEmpty { null } ?: fallbackAuthor
    if (author.isNotEmpty()) Text("@$author", style = MaterialTheme.typography.titleMedium, color = Color.White)
    Text(s?.title ?: fallbackTitle, style = MaterialTheme.typography.bodyLarge, color = TvColors.text,
        maxLines = if (LocalIsTv.current) 5 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
    if (s != null && s.episodes.size > 1) {
        Text("第 ${s.currentEpisodeIndex + 1} / ${s.episodes.size} 集", style = MaterialTheme.typography.titleSmall, color = LocalAccent.current, modifier = Modifier.padding(top = 8.dp))
    }
    if (s != null && (s.actions.likeCount > 0 || s.actions.commentCount > 0)) {
        Text("♥ ${s.actions.likeCount}   💬 ${s.actions.commentCount}", style = MaterialTheme.typography.bodySmall, color = TvColors.textDim, modifier = Modifier.padding(top = 8.dp))
    }
}

internal fun shortDrawerTabs(session: PlaySession, hasCues: Boolean, hasRelated: Boolean): List<ShortDrawerTab> = when {
    session.source == Mode.HONGGUO -> buildList {
        if (session.episodes.size > 1) add(ShortDrawerTab.EPISODES)
        add(ShortDrawerTab.RELATED)
        add(ShortDrawerTab.COMMENTS)
    }
    hasRelated && !(session.source == Mode.TIKTOK && hasCues) -> buildList {
        if (session.episodes.size > 1) add(ShortDrawerTab.EPISODES) else add(ShortDrawerTab.COMMENTS)
        add(ShortDrawerTab.RELATED)
    }
    else -> emptyList()
}

@Composable
private fun SideDrawer(vm: AppViewModel, s: PlaySession) {
    val isTv = LocalIsTv.current
    val first = remember { FocusRequester() }
    val panel = remember { FocusRequester() }
    val listModifier = if (isTv) Modifier.focusRestorer(first) else Modifier
    val focusManager = LocalFocusManager.current
    var drawerHasFocus by remember { mutableStateOf(false) }
    var panelFocused by remember { mutableStateOf(false) }
    val relatedCount = vm.relatedWorks?.valueOrNull?.size ?: 0
    val tabs = remember(s.source, s.episodes.size, vm.playback.cues != null, relatedCount > 0) {
        shortDrawerTabs(s, vm.playback.cues != null, s.source == Mode.HONGGUO || relatedCount > 0)
    }
    val activeTab = if (tabs.isNotEmpty()) {
        vm.shortDrawerTab.takeIf { it in tabs } ?: tabs.first()
    } else {
        null
    }
    // ← walks left through the episode grid or tab row; only with nothing left of the focus does it close the drawer (#222).
    // A held ← stops at the edge instead of closing.
    // While comments or related works load, fail or are empty there is nothing to focus: the panel takes focus itself, else every
    // key but Back went nowhere (#267).
    val leftEdgeCloses = if (isTv) {
        Modifier.onKeyEvent { e ->
            if (e.key != Key.DirectionLeft || e.type != KeyEventType.KeyDown) return@onKeyEvent false
            if (!focusManager.moveFocus(FocusDirection.Left) && e.nativeKeyEvent.repeatCount == 0) vm.intent(UiIntent.LeftDrawerEdge)
            true
        }.onFocusChanged {
            drawerHasFocus = it.hasFocus
            panelFocused = it.isFocused
        }.focusRequester(panel).focusable()
    } else {
        Modifier
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xEB14161F), RoundedCornerShape(18.dp))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
            .padding(16.dp)
            .then(leftEdgeCloses),
    ) {
        if (tabs.size > 1) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = if (isTv) Modifier.focusRestorer() else Modifier,
            ) {
                items(tabs) { tab ->
                    val label = when {
                        tab == ShortDrawerTab.RELATED && relatedCount > 0 -> "${tab.label} ($relatedCount)"
                        else -> tab.label
                    }
                    PillButton(
                        label,
                        { vm.selectShortDrawerTab(tab) },
                        selected = tab == activeTab,
                        onFocus = { if (it && tab != activeTab) vm.selectShortDrawerTab(tab) },
                    )
                }
            }
        }
        when {
            activeTab == ShortDrawerTab.RELATED -> {
                LaunchedEffect(s.id) { vm.loadRelatedWorks() }
                if (tabs.size <= 1) {
                    Text("相关作品", style = MaterialTheme.typography.titleMedium, color = TvColors.text, modifier = Modifier.padding(bottom = 10.dp))
                }
                when (val rel = vm.relatedWorks) {
                    null, Load.Loading -> Text("加载相关作品…", color = TvColors.textDim)
                    is Load.Failed -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(rel.error.message, color = TvColors.textDim)
                        PillButton("重试", { vm.loadRelatedWorks(force = true) }, if (isTv) Modifier.focusRequester(first) else Modifier)
                    }
                    is Load.Ready -> if (rel.value.isEmpty()) {
                        Text("暂无相关作品", color = TvColors.textDim)
                    } else {
                        LazyColumn(listModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(rel.value, key = { _, it -> "${it.source.id}:${it.id}" }) { i, card ->
                                RelatedWorkRow(
                                    card,
                                    if (isTv && i == 0) Modifier.focusRequester(first) else Modifier,
                                ) { vm.playRelatedCard(card) }
                            }
                        }
                    }
                }
            }
            activeTab == ShortDrawerTab.EPISODES || (activeTab == null && s.episodes.size > 1) -> {
                Text("选集 · 共 ${s.episodes.size} 集", style = MaterialTheme.typography.titleMedium, color = TvColors.text, modifier = Modifier.padding(bottom = 10.dp))
                // The grid opens at the episode playing and focuses it: a cell scrolled out of view has no
                // node to focus, which left the remote nowhere to go (#222).
                val focused = s.episodes.firstOrNull { it.index == s.currentEpisodeIndex } ?: s.episodes.first()
                val grid = rememberLazyGridState(initialFirstVisibleItemIndex = s.episodes.indexOf(focused))
                // The panel is 250–330dp wide depending on the video's shape: let the cell count follow.
                LazyVerticalGrid(GridCells.Adaptive(52.dp), state = grid, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp), modifier = listModifier) {
                    items(s.episodes, key = { it.index }) { ep ->
                        EpisodeCell(
                            ep.index + 1,
                            ep.index == s.currentEpisodeIndex,
                            if (isTv && ep == focused) Modifier.focusRequester(first) else Modifier,
                        ) { vm.playEpisode(ep.index); vm.intent(UiIntent.PickedFromList) }
                    }
                }
            }
            activeTab == null && s.source == Mode.TIKTOK && vm.playback.cues != null -> {
                Text("双语文案", style = MaterialTheme.typography.titleMedium, color = TvColors.text, modifier = Modifier.padding(bottom = 10.dp))
                val cues = vm.playback.cues?.all.orEmpty()
                LazyColumn(listModifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(cues) { i, cue ->
                        PillButton(cue.lines.joinToString("\n"), { vm.playback.seekTo(cue.startMs) }, if (isTv && i == 0) Modifier.focusRequester(first) else Modifier)
                    }
                }
            }
            else -> {
                LaunchedEffect(s.sessionId) { vm.loadComments() }
                Text("评论 ${s.actions.commentCount.takeIf { it > 0 } ?: ""}", style = MaterialTheme.typography.titleMedium, color = TvColors.text, modifier = Modifier.padding(bottom = 10.dp))
                when (val c = vm.comments) {
                    null, Load.Loading -> Text("加载评论…", color = TvColors.textDim)
                    is Load.Failed -> Text(c.error.message, color = TvColors.textDim)
                    is Load.Ready -> if (c.value.isEmpty()) {
                        Text("还没有评论", color = TvColors.textDim)
                    } else {
                        LazyColumn(listModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(c.value, key = { _, it -> it.id }) { i, comment -> CommentRow(comment, if (isTv && i == 0) Modifier.focusRequester(first) else Modifier) }
                        }
                    }
                }
            }
        }
    }
    if (isTv) LaunchedEffect(s.sessionId, activeTab, vm.comments, vm.relatedWorks) {
        if (!drawerHasFocus || panelFocused) {
            withFrameNanos { }
            if (!runCatching { first.requestFocus(FocusDirection.Enter) }.getOrDefault(false)) {
                runCatching { panel.requestFocus() }
            }
        }
    }
}

@Composable
private fun RelatedWorkRow(card: MediaCard, modifier: Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    com.versa.tv.ui.TvSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        container = Color(0xCC181B24),
        focusedContainer = Color(0xEE232838),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(
                LocalCoverUrl.current(card),
                Modifier.size(width = 48.dp, height = 64.dp).clip(RoundedCornerShape(6.dp)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (card.badge.isNotEmpty() || card.score.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (card.badge.isNotEmpty()) {
                            Text(
                                card.badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .background(accent.copy(alpha = 0.28f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        if (card.score.isNotEmpty()) {
                            Text(
                                card.score,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFFC53D),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(card.title, style = MaterialTheme.typography.labelLarge, color = TvColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = card.subtitle.ifEmpty { card.author }
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = TvColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun EpisodeCell(number: Int, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    com.versa.tv.ui.TvSurface(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(10.dp),
        container = if (current) accent.copy(alpha = 0.34f) else Color(0xFF21232E),
        focusedContainer = accent.copy(alpha = 0.55f),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .border(
                    width = if (current) 1.5.dp else 1.dp,
                    color = if (current) accent else Color.White.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(10.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$number",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                ),
                color = Color.White,
            )
        }
    }
}

@Composable
private fun CommentRow(c: Comment, modifier: Modifier) {
    com.versa.tv.ui.TvSurface(
        onClick = {},
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        container = Color(0xCC181B24),
        focusedContainer = Color(0xEE232838),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("${c.author}  ·  ${c.timeText}", style = MaterialTheme.typography.labelMedium, color = TvColors.textDim)
            Text(c.text, style = MaterialTheme.typography.bodyMedium, color = TvColors.text, modifier = Modifier.padding(top = 4.dp))
            if (c.likeCount > 0 || c.replyCount > 0) Text("♥ ${c.likeCount}   回复 ${c.replyCount}", style = MaterialTheme.typography.labelSmall, color = TvColors.textFaint, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

internal sealed interface DockAction {
    data class Interact(val action: InteractAction) : DockAction
    data object RelatedWorks : DockAction
    data object PlaybackOptions : DockAction
    data object ToggleClean : DockAction
}

internal data class DockButton(
    val label: String,
    val action: DockAction,
    val icon: String? = null,
    val selected: Boolean = false,
    val text: String = label,
)

private fun speedText(speed: Float) = "${speed}×"

/** The picker button's text: the active quality and the picked speed, or null when there is nothing to pick. */
internal fun playbackOptionsText(s: PlaySession, speed: Float): String? = listOfNotNull(
    if (s.qualities.isEmpty()) null else s.qualities.firstOrNull { it.active }?.let { "画质 ${it.label}" } ?: "画质",
    if (s.isLive) null else "倍速 ${speedText(speed)}",
).joinToString(" · ").ifEmpty { null }

internal fun shortFeedButtons(session: PlaySession?, clean: Boolean, speed: Float = 1f, relatedCount: Int = 0) = buildList {
    val actions = session?.actions
    if (actions?.canLike == true) {
        val text = if (actions.likeCount > 0) "点赞 ${actions.likeCount}" else "点赞"
        add(DockButton("点赞", DockAction.Interact(InteractAction.LIKE), "♥", actions.liked, text))
    }
    if (actions?.canCollect == true) add(DockButton("收藏", DockAction.Interact(InteractAction.COLLECT), "★", actions.collected))
    if (actions?.canFollow == true) add(DockButton("关注", DockAction.Interact(InteractAction.FOLLOW), "+", actions.followed))
    if (session?.source == Mode.HONGGUO || relatedCount > 0) {
        val text = if (relatedCount > 0) "相关作品 ($relatedCount)" else "相关作品"
        add(DockButton("相关作品", DockAction.RelatedWorks, text = text))
    }
    session?.let { playbackOptionsText(it, speed) }?.let { add(DockButton("画质倍速", DockAction.PlaybackOptions, text = it)) }
    add(DockButton(if (clean) "显示信息" else "清屏", DockAction.ToggleClean))
}

private fun AppViewModel.pressDock(action: DockAction, toggleClean: () -> Unit) = when (action) {
    is DockAction.Interact -> interact(action.action)
    DockAction.RelatedWorks -> openRelatedWorksDrawer()
    DockAction.PlaybackOptions -> intent(UiIntent.OpenPlaybackOptions)
    DockAction.ToggleClean -> toggleClean()
}

/** The vertical feed's quality and speed picker: a pick applies at once and closes it. */
@Composable
private fun PlaybackOptionsPanel(vm: AppViewModel, s: PlaySession, modifier: Modifier) {
    val isTv = LocalIsTv.current
    val pb = vm.playback
    val first = remember { FocusRequester() }
    val panel = remember { FocusRequester() }
    fun picked() = vm.intent(UiIntent.PickedFromList)
    val hasOptions = s.qualities.isNotEmpty() || !s.isLive
    val qualityFocused = s.qualities.indexOfFirst { it.active }.coerceAtLeast(0)
    val speedFocused = PlaybackController.SPEEDS.indexOfFirst { it == pb.speed }.coerceAtLeast(0)
    fun focusFirst(on: Boolean) = if (isTv && on) Modifier.focusRequester(first) else Modifier
    Column(
        modifier
            .background(Color(0xE6101014), RoundedCornerShape(16.dp))
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
            .then(if (isTv && !hasOptions) Modifier.focusRequester(panel).focusable() else Modifier),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (s.qualities.isNotEmpty()) {
            Text("画质", style = MaterialTheme.typography.titleMedium, color = TvColors.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                s.qualities.forEachIndexed { i, q ->
                    PillButton(q.label, { if (!q.active) vm.switchQuality(q.id); picked() }, focusFirst(i == qualityFocused), selected = q.active)
                }
            }
        }
        if (!s.isLive) {
            Text("倍速", style = MaterialTheme.typography.titleMedium, color = TvColors.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaybackController.SPEEDS.forEachIndexed { i, sp ->
                    PillButton(speedText(sp), { pb.setPlaybackSpeed(sp); picked() }, focusFirst(s.qualities.isEmpty() && i == speedFocused), selected = sp == pb.speed)
                }
            }
        }
    }
    if (isTv) LaunchedEffect(s.sessionId, hasOptions) {
        repeat(3) {
            withFrameNanos { }
            if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
        if (!hasOptions) runCatching { panel.requestFocus() }
    }
}
