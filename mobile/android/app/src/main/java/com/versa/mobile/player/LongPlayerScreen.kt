package com.versa.mobile.player

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.InteractAction
import com.versa.mobile.core.PlaySession
import com.versa.mobile.ui.BottomScrim
import com.versa.mobile.ui.CoverImage
import com.versa.mobile.ui.InPlayerCastBanner
import com.versa.mobile.ui.LocalEnterPip
import com.versa.mobile.ui.MobileViewModel
import com.versa.mobile.ui.TopScrim
import com.versa.mobile.ui.formatTime
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import kotlinx.coroutines.delay
import kotlin.math.abs

private enum class LongSheetKind { EPISODES, QUALITY, ROUTE, SPEED, SUBTITLE, SLEEP, LIVE_CHANNELS }
private enum class DragMode { NONE, BRIGHTNESS, VOLUME, SEEK }

@Composable
fun LongPlayerScreen(vm: MobileViewModel, live: Boolean) {
    if (vm.playback.isAudioSession) {
        AudioPodcastPlayerScreen(vm)
    } else {
        VideoLivePlayerScreen(vm, live)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoLivePlayerScreen(vm: MobileViewModel, live: Boolean) {
    val pb = vm.playback
    val session = pb.session
    val activity = LocalActivity.current
    val context = LocalContext.current
    val enterPip = LocalEnterPip.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    var chrome by rememberSaveable { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var lock by rememberSaveable { mutableStateOf(TouchLock.OPEN) }
    var sheet by remember { mutableStateOf<LongSheetKind?>(null) }
    var hudText by remember { mutableStateOf<String?>(null) }
    var videoScale by rememberSaveable { mutableStateOf(VideoScale.FIT) }

    DisposableEffect(activity) {
        val prev = activity?.requestedOrientation
        onDispose {
            if (activity != null && prev != null && activity.requestedOrientation != prev) {
                activity.requestedOrientation = prev
            }
        }
    }

    // Auto-hide controls after 4 seconds while playing
    LaunchedEffect(chrome, pb.isPlaying, sheet, interactionTick) {
        if (chrome && pb.isPlaying && sheet == null && !lock.locked) {
            delay(4_000)
            chrome = false
        }
    }

    val showChrome = !vm.inPictureInPicture && !lock.locked && (chrome || session == null)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        MobilePlayerSurface(pb, Modifier.matchParentSize(), scale = videoScale)

        DanmakuOverlay(
            pb = pb,
            settings = vm.settings,
            live = live,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        )

        SubtitleOverlay(
            pb = pb,
            settings = vm.settings,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(bottom = if (showChrome) 118.dp else 18.dp),
        )

        // Full-screen touch gesture layer: tap, double-tap, long-press 2x, brightness/volume/seek drag
        if (!vm.inPictureInPicture && !lock.locked) {
            val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(pb, session?.sessionId, live) {
                        var boosted = false
                        detectTapGestures(
                            onTap = {
                                chrome = !chrome
                                interactionTick++
                            },
                            onDoubleTap = { offset ->
                                if (live) {
                                    pb.togglePlayPause()
                                } else when {
                                    offset.x < size.width * 0.30f -> {
                                        pb.seekBy(-10)
                                        hudText = "快退 10 秒"
                                    }
                                    offset.x > size.width * 0.70f -> {
                                        pb.seekBy(+10)
                                        hudText = "快进 10 秒"
                                    }
                                    else -> pb.togglePlayPause()
                                }
                                interactionTick++
                            },
                            onLongPress = if (!live && session != null) {
                                {
                                    boosted = true
                                    pb.boost(true)
                                    hudText = "2.0× 倍速播放中"
                                }
                            } else null,
                            onPress = {
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    if (boosted) {
                                        boosted = false
                                        pb.boost(false)
                                        hudText = null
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
                            onDragStart = { start ->
                                dragMode = DragMode.NONE
                                totalX = 0f
                                totalY = 0f
                                val wAttr = activity?.window?.attributes?.screenBrightness ?: -1f
                                startBrightness = if (wAttr in 0f..1f) wAttr else 0.5f
                                maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                                startVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 7
                                startPosMs = pb.positionMs()
                                targetPosMs = startPosMs
                                // Defer locking drag axis until threshold passed
                                if (start.x < size.width / 2f) {
                                    // left half candidate for brightness
                                }
                            },
                            onDragEnd = {
                                if (dragMode == DragMode.SEEK && !live) {
                                    pb.seekTo(targetPosMs)
                                } else if (live && dragMode != DragMode.NONE && abs(totalY) > 70.dp.toPx() && abs(totalY) > abs(totalX) * 1.5f) {
                                    val step = swipeStep(totalY, 70.dp.toPx())
                                    if (step != null && (vm.liveList?.flat?.size ?: 0) > 1) vm.liveStep(step)
                                }
                                dragMode = DragMode.NONE
                                hudText = null
                            },
                            onDragCancel = {
                                dragMode = DragMode.NONE
                                hudText = null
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
                                    hudText = "亮度 ${(next * 100).toInt()}%"
                                }
                                DragMode.VOLUME -> {
                                    val delta = -totalY / (size.height * 0.7f).coerceAtLeast(1f)
                                    val nextVol = (startVol + delta * maxVol).toInt().coerceIn(0, maxVol)
                                    audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                    hudText = "音量 ${(nextVol * 100 / maxVol)}%"
                                }
                                DragMode.SEEK -> {
                                    val dur = pb.durationMs()
                                    if (dur > 0) {
                                        val deltaSec = gestureHorizontalSeekDeltaSec(totalX, size.width.toFloat())
                                        targetPosMs = (startPosMs + deltaSec * 1000L).coerceIn(0L, dur)
                                        val sign = if (deltaSec >= 0) "+" else ""
                                        hudText = "${formatTime(targetPosMs / 1000)} / ${formatTime(dur / 1000)} ($sign${deltaSec}s)"
                                    }
                                }
                                DragMode.NONE -> Unit
                            }
                        }
                    },
            )
        }

        // Auto-clear transient double-tap HUD
        LaunchedEffect(hudText) {
            if (hudText == "快退 10 秒" || hudText == "快进 10 秒") {
                delay(900)
                hudText = null
            }
        }

        // Loading / buffering / error indicator
        if (session == null || pb.buffering) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(color = LocalAccent.current, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                Text(if (session == null) "正在解析播放流…" else "缓冲中…", style = MaterialTheme.typography.bodySmall, color = Color.White)
            }
        }
        pb.error?.let { err ->
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xD9200C0C), modifier = Modifier.align(Alignment.Center).padding(24.dp)) {
                Text(err, style = MaterialTheme.typography.bodyMedium, color = VersaColors.danger, modifier = Modifier.padding(14.dp))
            }
        }

        hudText?.let { text ->
            GestureHudPill(text, Modifier.align(Alignment.Center))
        }

        if (vm.cast.active && !vm.inPictureInPicture) {
            InPlayerCastBanner(
                vm = vm,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(top = if (showChrome) 58.dp else 14.dp, start = 16.dp, end = 16.dp),
            )
        }

        // Top header bar
        AnimatedVisibility(visible = showChrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(TopScrim)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = vm::popOverlay) {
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
                    val epName = session?.episodes?.firstOrNull { it.index == session.currentEpisodeIndex }?.title.orEmpty()
                    if (epName.isNotEmpty()) {
                        Text(epName, style = MaterialTheme.typography.labelSmall, color = Color(0xCCFFFFFF), maxLines = 1)
                    }
                }
                if (pb.sleepRemainingSec > 0) {
                    Surface(
                        onClick = { sheet = LongSheetKind.SLEEP },
                        shape = RoundedCornerShape(14.dp),
                        color = LocalAccent.current.copy(alpha = 0.8f),
                        modifier = Modifier.padding(end = 4.dp),
                    ) {
                        Text(
                            formatTime(pb.sleepRemainingSec.toLong()),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                if (!live) {
                    IconButton(onClick = { enterPip() }) {
                        Icon(Icons.Outlined.PictureInPictureAlt, contentDescription = "画中画", tint = Color.White)
                    }
                }
                IconButton(onClick = {
                    if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = false)
                }) {
                    Icon(
                        if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                        contentDescription = if (vm.cast.active) "投屏控制" else "投屏到电视",
                        tint = if (vm.cast.active) LocalAccent.current else Color.White,
                    )
                }
                if (activity != null) {
                    IconButton(onClick = {
                        activity.requestedOrientation = if (landscape) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                    }) {
                        Icon(Icons.Outlined.ScreenRotation, contentDescription = if (landscape) "竖屏" else "横屏", tint = Color.White)
                    }
                }
            }
        }

        // Bottom controls
        AnimatedVisibility(
            visible = showChrome && session != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val s = session ?: return@AnimatedVisibility
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(BottomScrim)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!live) {
                    TouchSeekBar(
                        positionMs = pb.currentPositionMs,
                        durationMs = pb.totalDurationMs,
                        onSeek = { pb.seekTo(it); interactionTick++ },
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                            Icon(Icons.Outlined.SkipNext, contentDescription = "下一集", tint = Color.White)
                        }
                    }
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (s.episodes.size > 1) {
                            item { PlayerChip("选集") { sheet = LongSheetKind.EPISODES } }
                        }
                        if (live && (vm.liveList?.flat?.size ?: 0) > 1) {
                            item { PlayerChip("频道") { sheet = LongSheetKind.LIVE_CHANNELS } }
                        }
                        if (s.qualities.isNotEmpty()) {
                            val activeQ = s.qualities.firstOrNull { it.active }?.label ?: "清晰度"
                            item { PlayerChip(activeQ) { sheet = LongSheetKind.QUALITY } }
                        }
                        if (s.routes.size > 1) {
                            item { PlayerChip("线路") { sheet = LongSheetKind.ROUTE } }
                        }
                        if (!live) {
                            item { PlayerChip("${pb.speed}×") { sheet = LongSheetKind.SPEED } }
                        }
                        if (s.danmaku.supported) {
                            item {
                                PlayerChip(if (vm.settings.danmakuEnabled) "弹幕 开" else "弹幕 关", selected = vm.settings.danmakuEnabled) {
                                    vm.updateSettings { it.copy(danmakuEnabled = !it.danmakuEnabled) }
                                }
                            }
                        }
                        if (s.subtitles.isNotEmpty()) {
                            item { PlayerChip("字幕") { sheet = LongSheetKind.SUBTITLE } }
                        }
                        item {
                            PlayerChip(if (videoScale == VideoScale.FIT) "铺满" else "适应") {
                                videoScale = if (videoScale == VideoScale.FIT) VideoScale.ZOOM else VideoScale.FIT
                            }
                        }
                        item { PlayerChip("定时") { sheet = LongSheetKind.SLEEP } }
                    }
                }
            }
        }

        if (!vm.inPictureInPicture) {
            TouchLockOverlay(lock, controlsShown = showChrome && session != null) { next ->
                if (next.locked != lock.locked) chrome = !next.locked
                lock = next
            }
        }
    }

    // Bottom sheets for episodes, qualities, routes, speed, subtitles, sleep timer, live channels
    val activeSheet = sheet
    if (activeSheet != null && session != null) {
        ModalBottomSheet(onDismissRequest = { sheet = null }, containerColor = VersaColors.surface) {
            PlayerOptionSheetContent(vm, session, activeSheet, onDismiss = { sheet = null })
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
    onDismiss: () -> Unit,
) {
    val pb = vm.playback
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (kind) {
            LongSheetKind.EPISODES -> {
                Text("选集（共 ${s.episodes.size} 集）", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                LazyColumn(Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(s.episodes, key = { it.index }) { ep ->
                        val active = ep.index == s.currentEpisodeIndex
                        Surface(
                            onClick = { vm.playEpisode(ep.index); onDismiss() },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) LocalAccent.current.copy(alpha = 0.24f) else VersaColors.surfaceCard,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                ep.title.ifBlank { "第 ${ep.index + 1} 集" },
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (active) LocalAccent.current else VersaColors.text,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
                        shape = RoundedCornerShape(12.dp),
                        color = if (q.active) LocalAccent.current.copy(alpha = 0.24f) else VersaColors.surfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(q.label, style = MaterialTheme.typography.bodyLarge, color = if (q.active) LocalAccent.current else VersaColors.text, modifier = Modifier.padding(14.dp))
                    }
                }
            }
            LongSheetKind.ROUTE -> {
                Text("切换线路", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                s.routes.forEach { r ->
                    Surface(
                        onClick = { vm.switchRoute(r.id); onDismiss() },
                        shape = RoundedCornerShape(12.dp),
                        color = if (r.active) LocalAccent.current.copy(alpha = 0.24f) else VersaColors.surfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(r.name, style = MaterialTheme.typography.bodyLarge, color = if (r.active) LocalAccent.current else VersaColors.text, modifier = Modifier.padding(14.dp))
                    }
                }
            }
            LongSheetKind.SPEED -> {
                Text("播放倍速", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaybackController.SPEEDS.forEach { sp ->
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
                    shape = RoundedCornerShape(12.dp),
                    color = if (pb.subtitleId == null) LocalAccent.current.copy(alpha = 0.24f) else VersaColors.surfaceCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("关闭字幕", style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, modifier = Modifier.padding(14.dp))
                }
                s.subtitles.forEach { tr ->
                    val active = pb.subtitleId == tr.id
                    Surface(
                        onClick = { pb.selectSubtitle(tr); onDismiss() },
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) LocalAccent.current.copy(alpha = 0.24f) else VersaColors.surfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(tr.label, style = MaterialTheme.typography.bodyLarge, color = if (active) LocalAccent.current else VersaColors.text, modifier = Modifier.padding(14.dp))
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
                    LazyColumn(Modifier.height(340.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        list.flat.forEachIndexed { idx, card ->
                            item(key = "${card.source.id}:${card.id}:$idx") {
                                val active = idx == list.index
                                Surface(
                                    onClick = { vm.playLiveChannel(idx); onDismiss() },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) LocalAccent.current.copy(alpha = 0.24f) else VersaColors.surfaceCard,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        listOf(card.author, card.title).filter { it.isNotBlank() }.joinToString(" · "),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (active) LocalAccent.current else VersaColors.text,
                                        modifier = Modifier.padding(14.dp),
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

            // Primary playback transport row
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

            // Secondary audio actions: Speed, Sleep timer, Subscribe, Episodes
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
            PlayerOptionSheetContent(vm, s, activeSheet, onDismiss = { sheet = null })
        }
    }
}
