package com.versa.mobile.player

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.BatteryManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.versa.mobile.core.InteractAction
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import com.versa.mobile.core.PlaySession
import com.versa.mobile.ui.BottomScrim
import com.versa.mobile.ui.CoverImage
import com.versa.mobile.ui.CupertinoHairline
import com.versa.mobile.ui.EPISODES_PER_GROUP
import com.versa.mobile.ui.InPlayerCastBanner
import com.versa.mobile.ui.LocalCoverUrl
import com.versa.mobile.ui.LocalEnterPip
import com.versa.mobile.ui.MobileViewModel
import com.versa.mobile.ui.TopScrim
import com.versa.mobile.ui.formatTime
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.abs

private enum class LongSheetKind { EPISODES, QUALITY, ROUTE, SPEED, SUBTITLE, SLEEP, LIVE_CHANNELS, MORE }
private enum class DragMode { NONE, BRIGHTNESS, VOLUME, SEEK }
private enum class PortraitTab { INTRO, EPISODES, ROUTES }

private data class GestureHudState(
    val title: String,
    val subtitle: String = "",
    val progress: Float? = null,
    val kind: DragMode = DragMode.NONE,
)

@Composable
fun LongPlayerScreen(vm: MobileViewModel, live: Boolean) {
    if (vm.playback.isAudioSession) {
        AudioPodcastPlayerScreen(vm)
    } else {
        BilibiliStyleVideoPlayerScreen(vm, live)
    }
}

/**
 * Bilibili-inspired Android video player:
 * - Portrait: 16:9 top sticky player stage + below-video interactive tabs (简介 / 选集 / 线路 + inline 弹幕 toggle + related videos)
 * - Landscape: true edge-to-edge fullscreen with live clock & battery, screen lock, 2-row control bar,
 *   right-side translucent slide-in drawers, long-press 2.0x top banner, and visual brightness/volume/seek HUDs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BilibiliStyleVideoPlayerScreen(vm: MobileViewModel, live: Boolean) {
    val pb = vm.playback
    val session = pb.session
    val activity = LocalActivity.current
    val context = LocalContext.current
    val enterPip = LocalEnterPip.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val accent = LocalAccent.current

    var chrome by rememberSaveable { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var lock by rememberSaveable { mutableStateOf(TouchLock.OPEN) }
    var activePanel by remember { mutableStateOf<LongSheetKind?>(null) }
    var gestureHud by remember { mutableStateOf<GestureHudState?>(null) }
    var boosting2x by remember { mutableStateOf(false) }
    var videoScale by rememberSaveable { mutableStateOf(VideoScale.FIT) }
    var portraitTab by rememberSaveable(session?.id) { mutableStateOf(PortraitTab.INTRO) }
    var showStallSwitchSource by remember(session?.sessionId) { mutableStateOf(false) }

    val isTvboxVod = !live && (session?.source == Mode.TVBOX || vm.playOrigin?.source == Mode.TVBOX)
    val hasAlternateRoutes = (session?.routes?.size ?: 0) > 1

    // Detect stall / slow loading on TVbox and automatically pop up the "更换源" quick-switch button.
    LaunchedEffect(session?.sessionId, pb.buffering, pb.renderedFirstFrame, pb.error, isTvboxVod, hasAlternateRoutes) {
        if (!isTvboxVod || !hasAlternateRoutes) {
            showStallSwitchSource = false
            return@LaunchedEffect
        }
        if (pb.error != null) {
            showStallSwitchSource = true
            return@LaunchedEffect
        }
        if (session == null || pb.buffering || !pb.renderedFirstFrame) {
            delay(4_500L)
            showStallSwitchSource = true
        } else {
            showStallSwitchSource = false
        }
    }

    // System clock + battery for Bilibili fullscreen top-right status
    var clockText by remember { mutableStateOf("") }
    var batteryPct by remember { mutableIntStateOf(-1) }
    LaunchedEffect(landscape) {
        if (!landscape) return@LaunchedEffect
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            val intent = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) batteryPct = (level * 100) / scale
            delay(30_000)
        }
    }

    // Immersive system bars in landscape fullscreen; restore clean bars in portrait / on exit
    DisposableEffect(activity, landscape) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (landscape) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(activity) {
        val prev = activity?.requestedOrientation
        onDispose {
            if (activity != null && prev != null && activity.requestedOrientation != prev) {
                activity.requestedOrientation = prev
            }
        }
    }

    // Pressing Back in landscape exits fullscreen to portrait first (Bilibili standard)
    BackHandler(enabled = landscape && activity != null) {
        if (activePanel != null) {
            activePanel = null
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }

    // Auto-hide controls after 4 seconds while playing
    LaunchedEffect(chrome, pb.isPlaying, activePanel, interactionTick) {
        if (chrome && pb.isPlaying && activePanel == null && !lock.locked) {
            delay(4_000)
            chrome = false
        }
    }

    // Auto-clear transient double-tap seek HUD
    LaunchedEffect(gestureHud) {
        val h = gestureHud ?: return@LaunchedEffect
        if (h.kind == DragMode.NONE && (h.title == "快退 10 秒" || h.title == "快进 10 秒")) {
            delay(850)
            gestureHud = null
        }
    }

    val toggleOrientation: () -> Unit = {
        activity?.let { act ->
            act.requestedOrientation = if (landscape) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }

    val showChrome = !vm.inPictureInPicture && !lock.locked && (chrome || session == null)
    val fullscreenStage = landscape || vm.inPictureInPicture

    // Reusable 16:9 / Fullscreen Video Stage composable
    val videoStage: @Composable (Modifier) -> Unit = { stageMod ->
        Box(stageMod.background(Color.Black)) {
            MobilePlayerSurface(pb, Modifier.matchParentSize(), scale = videoScale)

            DanmakuOverlay(
                pb = pb,
                settings = vm.settings,
                live = live,
                maxLines = vm.danmakuMaxLines,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .then(
                        if (fullscreenStage) {
                            Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        } else Modifier,
                    ),
            )

            SubtitleOverlay(
                pb = pb,
                settings = vm.settings,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showChrome) (if (fullscreenStage) 96.dp else 46.dp) else 10.dp),
            )

            // Gesture Layer: Tap, Double-Tap, Long-Press 2.0x Boost, Drag Brightness / Volume / Seek
            if (!vm.inPictureInPicture && !lock.locked) {
                val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
                Box(
                    Modifier
                        .matchParentSize()
                        .pointerInput(pb, session?.sessionId, live, activePanel) {
                            var boosted = false
                            detectTapGestures(
                                onTap = {
                                    if (activePanel != null) {
                                        activePanel = null
                                    } else {
                                        chrome = !chrome
                                    }
                                    interactionTick++
                                },
                                onDoubleTap = { offset ->
                                    if (live) {
                                        pb.togglePlayPause()
                                    } else when {
                                        offset.x < size.width * 0.28f -> {
                                            pb.seekBy(-10)
                                            gestureHud = GestureHudState("快退 10 秒")
                                        }
                                        offset.x > size.width * 0.72f -> {
                                            pb.seekBy(+10)
                                            gestureHud = GestureHudState("快进 10 秒")
                                        }
                                        else -> pb.togglePlayPause()
                                    }
                                    interactionTick++
                                },
                                onLongPress = if (!live && session != null) {
                                    {
                                        boosted = true
                                        boosting2x = true
                                        pb.boost(true)
                                    }
                                } else null,
                                onPress = {
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        if (boosted) {
                                            boosted = false
                                            boosting2x = false
                                            pb.boost(false)
                                        }
                                    }
                                },
                            )
                        }
                        .pointerInput(pb, session?.sessionId, live) {
                            var dragMode = DragMode.NONE
                            var totalX = 0f
                            var totalY = 0f
                            var startBrightness = 0.5f
                            var startVol = 0
                            var maxVol = 15
                            var startPosMs = 0L
                            var targetPosMs = 0L
                            detectDragGestures(
                                onDragStart = {
                                    dragMode = DragMode.NONE
                                    totalX = 0f
                                    totalY = 0f
                                    val wAttr = activity?.window?.attributes?.screenBrightness ?: -1f
                                    startBrightness = if (wAttr in 0f..1f) wAttr else 0.5f
                                    maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                                    startVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 7
                                    startPosMs = pb.positionMs()
                                    targetPosMs = startPosMs
                                },
                                onDragEnd = {
                                    if (dragMode == DragMode.SEEK && !live) {
                                        pb.seekTo(targetPosMs)
                                    } else if (live && dragMode != DragMode.NONE && abs(totalY) > 70.dp.toPx() && abs(totalY) > abs(totalX) * 1.5f) {
                                        val step = swipeStep(totalY, 70.dp.toPx())
                                        if (step != null && (vm.liveList?.flat?.size ?: 0) > 1) vm.liveStep(step)
                                    }
                                    dragMode = DragMode.NONE
                                    gestureHud = null
                                },
                                onDragCancel = {
                                    dragMode = DragMode.NONE
                                    gestureHud = null
                                },
                            ) { change, dragAmount ->
                                totalX += dragAmount.x
                                totalY += dragAmount.y
                                if (dragMode == DragMode.NONE) {
                                    val dist = abs(totalX) + abs(totalY)
                                    if (dist < 14.dp.toPx()) return@detectDragGestures
                                    dragMode = if (abs(totalX) > abs(totalY) && !live) {
                                        DragMode.SEEK
                                    } else if (change.position.x < size.width / 2f) {
                                        DragMode.BRIGHTNESS
                                    } else {
                                        DragMode.VOLUME
                                    }
                                }
                                when (dragMode) {
                                    DragMode.BRIGHTNESS -> {
                                        val delta = -totalY / (size.height * 0.7f).coerceAtLeast(1f)
                                        val next = clampedBrightness(startBrightness, delta)
                                        activity?.window?.let { win ->
                                            win.attributes = win.attributes.apply { screenBrightness = next }
                                        }
                                        gestureHud = GestureHudState("亮度 ${(next * 100).toInt()}%", progress = next, kind = DragMode.BRIGHTNESS)
                                    }
                                    DragMode.VOLUME -> {
                                        val delta = -totalY / (size.height * 0.7f).coerceAtLeast(1f)
                                        val nextVol = (startVol + delta * maxVol).toInt().coerceIn(0, maxVol)
                                        audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                        val frac = nextVol.toFloat() / maxVol.toFloat()
                                        gestureHud = GestureHudState("音量 ${(frac * 100).toInt()}%", progress = frac, kind = DragMode.VOLUME)
                                    }
                                    DragMode.SEEK -> {
                                        val dur = pb.durationMs()
                                        if (dur > 0) {
                                            val deltaSec = gestureHorizontalSeekDeltaSec(totalX, size.width.toFloat())
                                            targetPosMs = (startPosMs + deltaSec * 1000L).coerceIn(0L, dur)
                                            val sign = if (deltaSec >= 0) "+" else ""
                                            gestureHud = GestureHudState(
                                                title = "${formatTime(targetPosMs / 1000)} / ${formatTime(dur / 1000)}",
                                                subtitle = "${sign}${deltaSec}s",
                                                progress = (targetPosMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                                                kind = DragMode.SEEK,
                                            )
                                        }
                                    }
                                    DragMode.NONE -> Unit
                                }
                            }
                        },
                )
            }

            // Bilibili signature top-center long-press 2.0x pill
            AnimatedVisibility(
                visible = boosting2x,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = if (fullscreenStage) 22.dp else 12.dp),
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = Color(0xCC0D1018)) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Outlined.FastForward, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                        Text("倍速播放中 2.0×", style = MaterialTheme.typography.labelMedium, color = Color.White)
                    }
                }
            }

            // Visual Gesture HUD (Brightness / Volume / Seek progress card)
            gestureHud?.let { hud ->
                BilibiliGestureHudCard(hud, Modifier.align(Alignment.Center))
            }

            // Buffering / resolving indicator
            if (session == null || pb.buffering) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.8.dp, modifier = Modifier.size(30.dp))
                    Text(if (session == null) "正在解析视频流…" else "缓冲中…", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }

            pb.error?.let { err ->
                Surface(shape = RoundedCornerShape(10.dp), color = Color(0xD9200C0C), modifier = Modifier.align(Alignment.Center).padding(20.dp)) {
                    Text(err, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger, modifier = Modifier.padding(12.dp))
                }
            }

            // Stall / slow-loading auto-popup "更换源" pill for TVbox (seamlessly preserves episode & timestamp)
            AnimatedVisibility(
                visible = showStallSwitchSource && hasAlternateRoutes && !vm.inPictureInPicture,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showChrome) (if (fullscreenStage) 102.dp else 50.dp) else 16.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xE6141722),
                    modifier = Modifier.border(0.8.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(22.dp)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (pb.error != null) "当前源播放失败" else "加载缓慢或卡顿",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xEEFFFFFF),
                        )
                        Surface(
                            onClick = {
                                showStallSwitchSource = false
                                vm.switchToNextAvailableRoute()
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = accent,
                        ) {
                            Text(
                                text = if (vm.readyRouteIds.isNotEmpty()) "更换源（秒切）" else "更换源",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        Text(
                            text = "选源 ›",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xCCFFFFFF),
                            modifier = Modifier
                                .clickable { activePanel = LongSheetKind.ROUTE }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (vm.cast.active && !vm.inPictureInPicture) {
                InPlayerCastBanner(
                    vm = vm,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (showChrome) 46.dp else 10.dp, start = 12.dp, end = 12.dp),
                )
            }

            // Top Chrome Bar
            AnimatedVisibility(visible = showChrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(TopScrim)
                        .then(
                            if (fullscreenStage) {
                                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            } else Modifier,
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = {
                        if (landscape && activity != null) toggleOrientation() else vm.popOverlay()
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            session?.title.orEmpty().ifBlank { vm.playOrigin?.title.orEmpty() },
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (fullscreenStage) {
                            val epName = session?.episodes?.firstOrNull { it.index == session.currentEpisodeIndex }?.title.orEmpty()
                            if (epName.isNotEmpty()) {
                                Text(epName, style = MaterialTheme.typography.labelSmall, color = Color(0xCCFFFFFF), maxLines = 1)
                            }
                        }
                    }
                    if (fullscreenStage && clockText.isNotEmpty()) {
                        val status = if (batteryPct in 0..100) "$clockText · ${batteryPct}%" else clockText
                        Text(
                            status,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xCCFFFFFF),
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                    if (!live) {
                        IconButton(onClick = { enterPip() }) {
                            Icon(Icons.Outlined.PictureInPictureAlt, contentDescription = "画中画", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                    IconButton(onClick = {
                        if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = false)
                    }) {
                        Icon(
                            if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                            contentDescription = "投屏到电视",
                            tint = if (vm.cast.active) accent else Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = { activePanel = LongSheetKind.MORE; interactionTick++ }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "更多", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Bottom Chrome Bar (Bilibili compact 1-row in portrait; rich 2-row in landscape fullscreen)
            AnimatedVisibility(
                visible = showChrome && session != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                val s = session ?: return@AnimatedVisibility
                if (!fullscreenStage) {
                    // Portrait Bilibili single-row bottom bar
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(BottomScrim)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { pb.togglePlayPause(); interactionTick++ }, modifier = Modifier.size(38.dp)) {
                            Icon(
                                if (pb.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = "播放/暂停",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        if (!live) {
                            Text(
                                formatTime(pb.currentPositionMs / 1000),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                            TouchSeekBar(
                                positionMs = pb.currentPositionMs,
                                durationMs = pb.totalDurationMs,
                                onSeek = { pb.seekTo(it); interactionTick++ },
                                showTimes = false,
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                            )
                            Text(
                                formatTime(pb.totalDurationMs / 1000),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xCCFFFFFF),
                            )
                        } else {
                            Row(
                                Modifier.weight(1f).padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(VersaColors.danger))
                                Text("直播中", style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                        IconButton(onClick = toggleOrientation, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Outlined.Fullscreen, contentDescription = "全屏播放", tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                    }
                } else {
                    // Landscape Fullscreen Bilibili 2-row control deck
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(BottomScrim)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!live) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(formatTime(pb.currentPositionMs / 1000), style = MaterialTheme.typography.labelSmall, color = Color.White)
                                TouchSeekBar(
                                    positionMs = pb.currentPositionMs,
                                    durationMs = pb.totalDurationMs,
                                    onSeek = { pb.seekTo(it); interactionTick++ },
                                    showTimes = false,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(formatTime(pb.totalDurationMs / 1000), style = MaterialTheme.typography.labelSmall, color = Color(0xCCFFFFFF))
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(onClick = { pb.togglePlayPause(); interactionTick++ }) {
                                Icon(
                                    if (pb.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = "播放/暂停",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            if (!live && s.episodes.size > 1) {
                                IconButton(onClick = { vm.episodeStep(+1); interactionTick++ }) {
                                    Icon(Icons.Outlined.SkipNext, contentDescription = "下一集", tint = Color.White, modifier = Modifier.size(24.dp))
                                }
                            }
                            if (s.danmaku.supported) {
                                Surface(
                                    onClick = {
                                        vm.updateSettings { it.copy(danmakuEnabled = !it.danmakuEnabled) }
                                        interactionTick++
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (vm.settings.danmakuEnabled) accent.copy(alpha = 0.28f) else Color(0x55222530),
                                ) {
                                    Text(
                                        if (vm.settings.danmakuEnabled) "弹 开" else "弹 关",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (vm.settings.danmakuEnabled) Color.White else Color(0xAAFFFFFF),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            if (s.episodes.size > 1) {
                                FullscreenTextAction("选集") { activePanel = LongSheetKind.EPISODES }
                            }
                            if (live && (vm.liveList?.flat?.size ?: 0) > 1) {
                                FullscreenTextAction("频道") { activePanel = LongSheetKind.LIVE_CHANNELS }
                            }
                            if (s.qualities.isNotEmpty()) {
                                val activeQ = s.qualities.firstOrNull { it.active }?.label ?: "清晰度"
                                FullscreenTextAction(activeQ) { activePanel = LongSheetKind.QUALITY }
                            }
                            if (!live) {
                                FullscreenTextAction(if (pb.speed == 1f) "倍速" else "${pb.speed}×") { activePanel = LongSheetKind.SPEED }
                            }
                            if (s.routes.size > 1) {
                                FullscreenTextAction("换源") { activePanel = LongSheetKind.ROUTE }
                            }
                            if (s.subtitles.isNotEmpty()) {
                                FullscreenTextAction("字幕") { activePanel = LongSheetKind.SUBTITLE }
                            }
                            IconButton(onClick = toggleOrientation) {
                                Icon(Icons.Outlined.FullscreenExit, contentDescription = "退出全屏", tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }

            // Bilibili 2dp ultra-thin progress bar when chrome is hidden during playback
            if (!showChrome && !live && session != null && pb.totalDurationMs > 0 && !vm.inPictureInPicture) {
                val frac = (pb.currentPositionMs.toFloat() / pb.totalDurationMs.toFloat()).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(Color(0x33FFFFFF)),
                ) {
                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(accent))
                }
            }

            // Screen lock overlay in landscape fullscreen
            if (fullscreenStage && !vm.inPictureInPicture) {
                TouchLockOverlay(lock, controlsShown = showChrome && session != null) { next ->
                    if (next.locked != lock.locked) chrome = !next.locked
                    lock = next
                }
            }

            // Landscape right-side translucent Bilibili drawer!
            if (fullscreenStage && session != null) {
                AnimatedVisibility(
                    visible = activePanel != null,
                    enter = slideInHorizontally { it } + fadeIn(),
                    exit = slideOutHorizontally { it } + fadeOut(),
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    val panel = activePanel ?: return@AnimatedVisibility
                    Surface(
                        color = Color(0xE611131B),
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(310.dp)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)),
                    ) {
                        PlayerOptionSheetContent(
                            vm = vm,
                            s = session,
                            kind = panel,
                            videoScale = videoScale,
                            onToggleScale = { videoScale = if (videoScale == VideoScale.FIT) VideoScale.ZOOM else VideoScale.FIT },
                            onDismiss = { activePanel = null },
                        )
                    }
                }
            }
        }
    }

    if (fullscreenStage) {
        videoStage(Modifier.fillMaxSize())
    } else {
        // Portrait Bilibili Mode: Top sticky 16:9 stage + Bottom interactive 简介 / 选集 / 线路 pane
        Column(Modifier.fillMaxSize().background(VersaColors.ground)) {
            Box(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) {
                videoStage(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            }

            // Bilibili Tab Strip (简介 | 选集 | 线路) + right-side inline 弹幕 switch
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(VersaColors.surface)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PortraitPlayerTabItem("简介", selected = portraitTab == PortraitTab.INTRO) { portraitTab = PortraitTab.INTRO }
                if ((session?.episodes?.size ?: 0) > 1) {
                    Spacer(Modifier.width(20.dp))
                    PortraitPlayerTabItem("选集 (${session!!.episodes.size})", selected = portraitTab == PortraitTab.EPISODES) {
                        portraitTab = PortraitTab.EPISODES
                    }
                }
                if ((session?.routes?.size ?: 0) > 1 || (live && (vm.liveList?.flat?.size ?: 0) > 1)) {
                    Spacer(Modifier.width(20.dp))
                    PortraitPlayerTabItem(if (live) "频道" else "换源", selected = portraitTab == PortraitTab.ROUTES) {
                        portraitTab = PortraitTab.ROUTES
                    }
                }
                Spacer(Modifier.weight(1f))
                if (session?.danmaku?.supported == true) {
                    Surface(
                        onClick = { vm.updateSettings { it.copy(danmakuEnabled = !it.danmakuEnabled) } },
                        shape = RoundedCornerShape(14.dp),
                        color = if (vm.settings.danmakuEnabled) accent.copy(alpha = 0.18f) else VersaColors.surfaceHigh,
                    ) {
                        Text(
                            text = if (vm.settings.danmakuEnabled) "弹幕 ✓" else "弹幕 关",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (vm.settings.danmakuEnabled) accent else VersaColors.textDim,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            CupertinoHairline()

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (portraitTab) {
                    PortraitTab.INTRO -> BilibiliPortraitIntroPane(
                        vm = vm,
                        session = session,
                        live = live,
                        onOpenEpisodesTab = { portraitTab = PortraitTab.EPISODES },
                        onOpenPanel = { activePanel = it },
                    )
                    PortraitTab.EPISODES -> if (session != null) {
                        BilibiliPortraitEpisodesPane(vm, session)
                    }
                    PortraitTab.ROUTES -> if (session != null) {
                        BilibiliPortraitRoutesPane(vm, session, live)
                    }
                }
            }
        }

        // Portrait Bottom Sheet for Quality / Speed / Subtitle / Sleep / More
        val panel = activePanel
        if (panel != null && session != null) {
            ModalBottomSheet(
                onDismissRequest = { activePanel = null },
                containerColor = VersaColors.surface,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            ) {
                PlayerOptionSheetContent(
                    vm = vm,
                    s = session,
                    kind = panel,
                    videoScale = videoScale,
                    onToggleScale = { videoScale = if (videoScale == VideoScale.FIT) VideoScale.ZOOM else VideoScale.FIT },
                    onDismiss = { activePanel = null },
                )
            }
        }
    }
}

@Composable
private fun PortraitPlayerTabItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Column(
        modifier = Modifier.clickable(onClick = onClick).padding(top = 10.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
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

@Composable
private fun FullscreenTextAction(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = Color.White,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
    )
}

@Composable
private fun BilibiliGestureHudCard(hud: GestureHudState, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xD410131C),
        modifier = modifier.width(if (hud.progress != null) 188.dp else 132.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val icon = when (hud.kind) {
                    DragMode.BRIGHTNESS -> Icons.Outlined.Brightness6
                    DragMode.VOLUME -> Icons.AutoMirrored.Outlined.VolumeUp
                    DragMode.SEEK -> Icons.Outlined.FastForward
                    DragMode.NONE -> null
                }
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Text(hud.title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1)
            }
            if (hud.subtitle.isNotEmpty()) {
                Text(hud.subtitle, style = MaterialTheme.typography.labelMedium, color = accent)
            }
            hud.progress?.let { frac ->
                LinearProgressIndicator(
                    progress = { frac.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = accent,
                    trackColor = Color(0x44FFFFFF),
                )
            }
        }
    }
}

/** Bilibili-style below-player 简介 pane: UP row, title/desc, 5-button action bar, episode strip, related list. */
@Composable
private fun BilibiliPortraitIntroPane(
    vm: MobileViewModel,
    session: PlaySession?,
    live: Boolean,
    onOpenEpisodesTab: () -> Unit,
    onOpenPanel: (LongSheetKind) -> Unit,
) {
    val pb = vm.playback
    val accent = LocalAccent.current
    val det = vm.playerDetail
    val card = det?.card ?: vm.playOrigin
    var descExpanded by remember(session?.id) { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Author / Platform Header Row
        val authorName = card?.author.orEmpty().ifBlank { vm.modeInfo(session?.source ?: vm.mode).label }
        item("author-row") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        authorName.take(1),
                        style = MaterialTheme.typography.titleSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(authorName, style = MaterialTheme.typography.titleSmall, color = VersaColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(
                        card?.score?.takeIf { it.isNotEmpty() }?.let { "★ $it" },
                        det?.year?.takeIf { it.isNotEmpty() },
                        det?.area?.takeIf { it.isNotEmpty() },
                    ).joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(meta, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim)
                    }
                }
                if (session?.actions?.canFollow == true) {
                    val followed = session.actions.followed
                    Surface(
                        onClick = { vm.interact(InteractAction.FOLLOW) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (followed) VersaColors.surfaceHigh else accent,
                    ) {
                        Text(
                            if (followed) "已关注" else "+ 关注",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (followed) VersaColors.textDim else Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        // Expandable Title + Description
        item("title-desc") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { descExpanded = !descExpanded },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = session?.title.orEmpty().ifBlank { card?.title.orEmpty() },
                    style = MaterialTheme.typography.titleLarge,
                    color = VersaColors.text,
                    maxLines = if (descExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!det?.description.isNullOrBlank()) {
                    Text(
                        text = det!!.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = VersaColors.textDim,
                        maxLines = if (descExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!det?.tags.isNullOrEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(det!!.tags.take(6)) { tag ->
                            Surface(shape = RoundedCornerShape(6.dp), color = VersaColors.surfaceCard) {
                                Text(tag, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                            }
                        }
                    }
                }
            }
        }

        // Bilibili iconic 5-column action toolbar (赞 / 收藏 / 投屏 / 倍速 / 清晰度)
        if (session != null) {
            item("action-bar") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(VersaColors.surfaceCard)
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    if (session.actions.canLike) {
                        BilibiliActionBtn(
                            icon = if (session.actions.liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                            label = if (session.actions.liked) "已点赞" else "点赞",
                            active = session.actions.liked,
                            onClick = { vm.interact(InteractAction.LIKE) },
                        )
                    }
                    val localFavMode = com.versa.mobile.ui.isLoginFreeMode(session.source)
                    val localFav = localFavMode && vm.isLocalFavorite(session.source, session.id)
                    if (session.actions.canCollect || localFavMode) {
                        val isCol = if (localFavMode) localFav else session.actions.collected
                        BilibiliActionBtn(
                            icon = if (isCol) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            label = if (isCol) "已收藏" else "收藏",
                            active = isCol,
                            onClick = {
                                if (localFavMode) {
                                    val c = card ?: MediaCard(source = session.source, id = session.id, title = session.title, cover = session.cover)
                                    vm.toggleLocalFavorite(c)
                                } else {
                                    vm.interact(InteractAction.COLLECT)
                                }
                            },
                        )
                    }
                    BilibiliActionBtn(
                        icon = if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                        label = if (vm.cast.active) "投屏中" else "投屏",
                        active = vm.cast.active,
                        onClick = { if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = false) },
                    )
                    if (!live) {
                        BilibiliActionBtn(
                            icon = Icons.Outlined.Speed,
                            label = "${pb.speed}× 倍速",
                            active = pb.speed != 1f,
                            onClick = { onOpenPanel(LongSheetKind.SPEED) },
                        )
                    }
                    if (session.qualities.isNotEmpty()) {
                        val qLabel = session.qualities.firstOrNull { it.active }?.label ?: "清晰度"
                        BilibiliActionBtn(
                            icon = Icons.Outlined.HighQuality,
                            label = qLabel,
                            active = false,
                            onClick = { onOpenPanel(LongSheetKind.QUALITY) },
                        )
                    }
                }
            }
        }

        // Horizontal Quick Episode Strip
        if (session != null && session.episodes.size > 1) {
            item("ep-strip") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("选集", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                        Text(
                            "共 ${session.episodes.size} 集 · 全部 ›",
                            style = MaterialTheme.typography.labelMedium,
                            color = VersaColors.textDim,
                            modifier = Modifier.clickable(onClick = onOpenEpisodesTab),
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(session.episodes, key = { it.index }) { ep ->
                            val active = ep.index == session.currentEpisodeIndex
                            Surface(
                                onClick = { vm.playEpisode(ep.index) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) accent.copy(alpha = 0.2f) else VersaColors.surfaceCard,
                                modifier = Modifier.border(
                                    width = if (active) 1.dp else 0.5.dp,
                                    color = if (active) accent else VersaColors.glassBorder,
                                    shape = RoundedCornerShape(8.dp),
                                ),
                            ) {
                                Text(
                                    text = ep.title.ifBlank { "第 ${ep.index + 1} 集" },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (active) accent else VersaColors.text,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Route Switcher Strip (shows pre-warmed status for instant switching)
        if (session != null && session.routes.size > 1) {
            item("route-strip") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("切换片源 / 线路", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim)
                        if (vm.readyRouteIds.isNotEmpty()) {
                            Text("已静默预热 ${vm.readyRouteIds.size} 个备用源", style = MaterialTheme.typography.labelSmall, color = VersaColors.ok)
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(session.routes, key = { it.id }) { r ->
                            val prewarmed = !r.active && r.id in vm.readyRouteIds
                            Surface(
                                onClick = { vm.switchRoute(r.id) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (r.active) accent.copy(alpha = 0.2f) else VersaColors.surfaceCard,
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        r.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (r.active) accent else VersaColors.textDim,
                                    )
                                    if (prewarmed) {
                                        Text("秒切", style = MaterialTheme.typography.labelSmall, color = VersaColors.ok)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Related Recommendations (Bilibili horizontal thumbnail rows)
        val related = det?.related.orEmpty()
        if (related.isNotEmpty()) {
            item("related-header") {
                Text("相关推荐", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
            }
            items(related.take(12), key = { "${it.source.id}:${it.id}" }) { rel ->
                BilibiliRelatedRow(rel) { vm.playFromPlayerRecommendation(rel) }
            }
        }
    }
}

@Composable
private fun BilibiliActionBtn(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val accent = LocalAccent.current
    val tint = if (active) accent else VersaColors.textDim
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
private fun BilibiliRelatedRow(card: MediaCard, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(VersaColors.surfaceCard)
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(126.dp)
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(7.dp))
                .background(VersaColors.surfaceHigh),
        ) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            if (card.durationSec > 0) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(Color(0xB8000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text(formatTime(card.durationSec.toLong()), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                card.title.ifBlank { "未命名" },
                style = MaterialTheme.typography.titleSmall,
                color = VersaColors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOf(card.author, card.score.takeIf { it.isNotEmpty() }?.let { "★ $it" }, card.subtitle)
                .filter { !it.isNullOrBlank() }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun BilibiliPortraitEpisodesPane(vm: MobileViewModel, s: PlaySession) {
    val accent = LocalAccent.current
    val groups = (s.episodes.size + EPISODES_PER_GROUP - 1) / EPISODES_PER_GROUP
    var group by remember(s.id) { mutableIntStateOf((s.currentEpisodeIndex / EPISODES_PER_GROUP).coerceIn(0, (groups - 1).coerceAtLeast(0))) }
    val shown = s.episodes.drop(group * EPISODES_PER_GROUP).take(EPISODES_PER_GROUP)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (groups > 1) {
            item("ep-groups") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items((0 until groups).toList()) { g ->
                        val from = g * EPISODES_PER_GROUP + 1
                        val to = minOf(s.episodes.size, (g + 1) * EPISODES_PER_GROUP)
                        FilterChip(
                            selected = g == group,
                            onClick = { group = g },
                            label = { Text("$from-$to") },
                        )
                    }
                }
            }
        }
        items(shown.chunked(3)) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { ep ->
                    val active = ep.index == s.currentEpisodeIndex
                    Surface(
                        onClick = { vm.playEpisode(ep.index) },
                        shape = RoundedCornerShape(9.dp),
                        color = if (active) accent.copy(alpha = 0.2f) else VersaColors.surfaceCard,
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (active) 1.dp else 0.5.dp,
                                color = if (active) accent else VersaColors.glassBorder,
                                shape = RoundedCornerShape(9.dp),
                            ),
                    ) {
                        Text(
                            text = ep.title.ifBlank { "第 ${ep.index + 1} 集" },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) accent else VersaColors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 11.dp),
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun BilibiliPortraitRoutesPane(vm: MobileViewModel, s: PlaySession, live: Boolean) {
    val accent = LocalAccent.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (live && vm.liveList != null) {
            val list = vm.liveList!!
            items(list.flat.indices.toList()) { idx ->
                val card = list.flat[idx]
                val active = idx == list.index
                Surface(
                    onClick = { vm.playLiveChannel(idx) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) accent.copy(alpha = 0.2f) else VersaColors.surfaceCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        listOf(card.author, card.title).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (active) accent else VersaColors.text,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        } else {
            items(s.routes, key = { it.id }) { r ->
                Surface(
                    onClick = { vm.switchRoute(r.id) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (r.active) accent.copy(alpha = 0.2f) else VersaColors.surfaceCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        r.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (r.active) accent else VersaColors.text,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerChip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) LocalAccent.current.copy(alpha = 0.35f) else Color(0x66222633),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun PlayerOptionSheetContent(
    vm: MobileViewModel,
    s: PlaySession,
    kind: LongSheetKind,
    videoScale: VideoScale,
    onToggleScale: () -> Unit,
    onDismiss: () -> Unit,
) {
    val pb = vm.playback
    val accent = LocalAccent.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (kind) {
            LongSheetKind.EPISODES -> {
                Text("选集（共 ${s.episodes.size} 集）", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                LazyColumn(Modifier.weight(1f, fill = false).height(300.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(s.episodes, key = { it.index }) { ep ->
                        val active = ep.index == s.currentEpisodeIndex
                        Surface(
                            onClick = { vm.playEpisode(ep.index); onDismiss() },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) accent.copy(alpha = 0.22f) else VersaColors.surfaceCard,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                ep.title.ifBlank { "第 ${ep.index + 1} 集" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (active) accent else VersaColors.text,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            )
                        }
                    }
                }
            }
            LongSheetKind.QUALITY -> {
                Text("选择清晰度", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                s.qualities.forEach { q ->
                    Surface(
                        onClick = { vm.switchQuality(q.id); onDismiss() },
                        shape = RoundedCornerShape(10.dp),
                        color = if (q.active) accent.copy(alpha = 0.22f) else VersaColors.surfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(q.label, style = MaterialTheme.typography.bodyMedium, color = if (q.active) accent else VersaColors.text, modifier = Modifier.padding(13.dp))
                    }
                }
            }
            LongSheetKind.ROUTE -> {
                Text("切换线路 / 片源", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                s.routes.forEach { r ->
                    Surface(
                        onClick = { vm.switchRoute(r.id); onDismiss() },
                        shape = RoundedCornerShape(10.dp),
                        color = if (r.active) accent.copy(alpha = 0.22f) else VersaColors.surfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(r.name, style = MaterialTheme.typography.bodyMedium, color = if (r.active) accent else VersaColors.text, modifier = Modifier.padding(13.dp))
                    }
                }
            }
            LongSheetKind.SPEED -> {
                Text("播放倍速", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlaybackController.SPEEDS) { sp ->
                        FilterChip(
                            selected = pb.speed == sp,
                            onClick = { pb.setPlaybackSpeed(sp); onDismiss() },
                            label = { Text("${sp}×") },
                        )
                    }
                }
            }
            LongSheetKind.SUBTITLE -> {
                Text("字幕轨道", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                Surface(
                    onClick = { pb.selectSubtitle(null); onDismiss() },
                    shape = RoundedCornerShape(10.dp),
                    color = if (pb.subtitleId == null) accent.copy(alpha = 0.22f) else VersaColors.surfaceCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("关闭字幕", style = MaterialTheme.typography.bodyMedium, color = VersaColors.text, modifier = Modifier.padding(13.dp))
                }
                s.subtitles.forEach { tr ->
                    val active = pb.subtitleId == tr.id
                    Surface(
                        onClick = { pb.selectSubtitle(tr); onDismiss() },
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) accent.copy(alpha = 0.22f) else VersaColors.surfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(tr.label, style = MaterialTheme.typography.bodyMedium, color = if (active) accent else VersaColors.text, modifier = Modifier.padding(13.dp))
                    }
                }
            }
            LongSheetKind.SLEEP -> {
                Text("定时关闭", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlaybackController.SLEEP_PRESETS_MIN) { mins ->
                        FilterChip(
                            selected = (mins == 0 && pb.sleepRemainingSec == 0),
                            onClick = {
                                pb.setSleepTimer(mins)
                                vm.showToast(if (mins == 0) "已取消定时关闭" else "将在 $mins 分钟后自动暂停")
                                onDismiss()
                            },
                            label = { Text(if (mins == 0) "关闭" else "${mins}分钟") },
                        )
                    }
                }
            }
            LongSheetKind.LIVE_CHANNELS -> {
                val list = vm.liveList
                Text("切换直播频道", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                if (list != null) {
                    LazyColumn(Modifier.weight(1f, fill = false).height(300.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        list.flat.forEachIndexed { idx, card ->
                            item(key = "${card.source.id}:${card.id}:$idx") {
                                val active = idx == list.index
                                Surface(
                                    onClick = { vm.playLiveChannel(idx); onDismiss() },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) accent.copy(alpha = 0.22f) else VersaColors.surfaceCard,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        listOf(card.author, card.title).filter { it.isNotBlank() }.joinToString(" · "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (active) accent else VersaColors.text,
                                        modifier = Modifier.padding(13.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            LongSheetKind.MORE -> {
                Text("播放设置", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        onClick = { onToggleScale(); onDismiss() },
                        shape = RoundedCornerShape(12.dp),
                        color = VersaColors.surfaceCard,
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Outlined.AspectRatio, contentDescription = null, tint = accent)
                            Text(if (videoScale == VideoScale.FIT) "画面：适应" else "画面：铺满", style = MaterialTheme.typography.labelMedium, color = VersaColors.text)
                        }
                    }
                    Surface(
                        onClick = { vm.updateSettings { it.copy(danmakuEnabled = !it.danmakuEnabled) } },
                        shape = RoundedCornerShape(12.dp),
                        color = VersaColors.surfaceCard,
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Outlined.Subtitles, contentDescription = null, tint = if (vm.settings.danmakuEnabled) accent else VersaColors.textDim)
                            Text(if (vm.settings.danmakuEnabled) "弹幕：开" else "弹幕：关", style = MaterialTheme.typography.labelMedium, color = VersaColors.text)
                        }
                    }
                }
                if (vm.settings.danmakuEnabled) {
                    Text("弹幕显示区域", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(0.25f to "1/4 屏", 0.50f to "半屏", 0.75f to "3/4 屏", 1.0f to "全屏")) { (area, lbl) ->
                            FilterChip(
                                selected = kotlin.math.abs(vm.settings.danmakuArea - area) < 0.06f,
                                onClick = { vm.updateSettings { it.copy(danmakuArea = area) } },
                                label = { Text(lbl) },
                            )
                        }
                    }
                    Text("弹幕显示行数", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(2 to "2 行", 3 to "3 行", 5 to "5 行", 8 to "8 行", 0 to "不限")) { (lines, lbl) ->
                            FilterChip(
                                selected = vm.danmakuMaxLines == lines,
                                onClick = { vm.updateDanmakuMaxLines(lines) },
                                label = { Text(lbl) },
                            )
                        }
                    }
                }
                Text("定时关闭", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlaybackController.SLEEP_PRESETS_MIN) { mins ->
                        FilterChip(
                            selected = (mins == 0 && pb.sleepRemainingSec == 0),
                            onClick = {
                                pb.setSleepTimer(mins)
                                vm.showToast(if (mins == 0) "已取消定时关闭" else "将在 $mins 分钟后自动暂停")
                                onDismiss()
                            },
                            label = { Text(if (mins == 0) "关闭" else "${mins}分钟") },
                        )
                    }
                }
                if (s.subtitles.isNotEmpty()) {
                    Text("字幕轨道", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = pb.subtitleId == null,
                                onClick = { pb.selectSubtitle(null); onDismiss() },
                                label = { Text("关闭字幕") },
                            )
                        }
                        items(s.subtitles, key = { it.id }) { tr ->
                            FilterChip(
                                selected = pb.subtitleId == tr.id,
                                onClick = { pb.selectSubtitle(tr); onDismiss() },
                                label = { Text(tr.label) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Dedicated phone audio / podcast player for Ximalaya with background playback & sleep timer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioPodcastPlayerScreen(vm: MobileViewModel) {
    val pb = vm.playback
    val s = pb.session
    val coverUrl = vm.sessionCoverUrl(s)
    var sheet by remember { mutableStateOf<LongSheetKind?>(null) }

    Box(Modifier.fillMaxSize().background(VersaColors.ground)) {
        if (!vm.settings.oledPureBlack && coverUrl.isNotEmpty()) {
            CoverImage(coverUrl, Modifier.matchParentSize().blur(56.dp), alpha = 0.28f)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x88090B10), Color(0xEE090B10)))))
        }
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = vm::popOverlay) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "最小化后台继续播放", tint = VersaColors.text)
                }
                Text("喜马拉雅 · 后台常驻听书", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = false)
                    }) {
                        Icon(
                            if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                            contentDescription = "投屏到电视",
                            tint = if (vm.cast.active) LocalAccent.current else VersaColors.text,
                        )
                    }
                    IconButton(onClick = vm::closeAudioAndPlayer) {
                        Text("关闭", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                    }
                }
            }

            if (vm.cast.active) {
                InPlayerCastBanner(vm, Modifier.padding(top = 6.dp))
            }

            Spacer(Modifier.weight(1f))

            CoverImage(
                coverUrl,
                Modifier
                    .fillMaxWidth(0.72f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(24.dp)),
            )

            Spacer(Modifier.height(28.dp))

            val title = s?.title.orEmpty().ifBlank { vm.playOrigin?.title.orEmpty() }
            val epTitle = s?.episodes?.firstOrNull { it.index == s.currentEpisodeIndex }?.title.orEmpty()
            Text(
                title.ifBlank { "正在加载音频…" },
                style = MaterialTheme.typography.headlineSmall,
                color = VersaColors.text,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (epTitle.isNotEmpty()) {
                Text(
                    epTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = VersaColors.textDim,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (pb.buffering) {
                Text("缓冲中…", style = MaterialTheme.typography.labelMedium, color = LocalAccent.current, modifier = Modifier.padding(top = 8.dp))
            }
            pb.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger, modifier = Modifier.padding(top = 8.dp))
            }

            Spacer(Modifier.weight(1f))

            TouchSeekBar(
                positionMs = pb.currentPositionMs,
                durationMs = pb.totalDurationMs,
                onSeek = pb::seekTo,
            )

            Spacer(Modifier.height(14.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { vm.episodeStep(-1) }) {
                    Icon(Icons.Outlined.SkipPrevious, contentDescription = "上一集", tint = VersaColors.text, modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = { pb.seekBy(-15) }) {
                    Icon(Icons.Outlined.Replay10, contentDescription = "快退 15 秒", tint = VersaColors.text, modifier = Modifier.size(28.dp))
                }
                Surface(
                    onClick = pb::togglePlayPause,
                    shape = CircleShape,
                    color = LocalAccent.current,
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            if (pb.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = "播放/暂停",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                IconButton(onClick = { pb.seekBy(+15) }) {
                    Icon(Icons.Outlined.Forward10, contentDescription = "快进 15 秒", tint = VersaColors.text, modifier = Modifier.size(28.dp))
                }
                IconButton(onClick = { vm.episodeStep(+1) }) {
                    Icon(Icons.Outlined.SkipNext, contentDescription = "下一集", tint = VersaColors.text, modifier = Modifier.size(30.dp))
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerChip("${pb.speed}×") { sheet = LongSheetKind.SPEED }
                PlayerChip(
                    if (pb.sleepRemainingSec > 0) "定时 ${formatTime(pb.sleepRemainingSec.toLong())}" else "定时关闭",
                    selected = pb.sleepRemainingSec > 0,
                ) { sheet = LongSheetKind.SLEEP }
                if (s?.actions?.canCollect == true) {
                    PlayerChip(if (s.actions.collected) "已订阅" else "订阅", selected = s.actions.collected) {
                        vm.interact(InteractAction.COLLECT)
                    }
                }
                if ((s?.episodes?.size ?: 0) > 1) {
                    PlayerChip("选集 (${s!!.episodes.size})") { sheet = LongSheetKind.EPISODES }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    val activeSheet = sheet
    if (activeSheet != null && s != null) {
        ModalBottomSheet(onDismissRequest = { sheet = null }, containerColor = VersaColors.surface) {
            PlayerOptionSheetContent(
                vm = vm,
                s = s,
                kind = activeSheet,
                videoScale = VideoScale.FIT,
                onToggleScale = {},
                onDismiss = { sheet = null },
            )
        }
    }
}
