package com.versa.mobile.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.versa.mobile.core.TvSettings
import com.versa.mobile.ui.formatTime
import com.versa.mobile.ui.theme.LocalAccent
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class VideoScale { FIT, ZOOM }

/**
 * Picks ZOOM vs FIT on portrait phones so 9:16 short dramas fill 9:18..9:21 edge-to-edge
 * behind the translucent status bar, while wider videos (16:9, 4:3, 1:1, 3:4) stay FIT.
 */
internal fun touchShortVideoScale(stageWidth: Dp, stageHeight: Dp, videoAspect: Float): VideoScale {
    if (stageWidth <= 0.dp || stageHeight <= 0.dp) return VideoScale.FIT
    if (!videoAspect.isFinite() || videoAspect <= 0f) return VideoScale.FIT
    val stageAspect = stageWidth.value / stageHeight.value
    if (stageAspect >= 1f || videoAspect >= 0.7f) return VideoScale.FIT
    val zoom = if (videoAspect >= stageAspect) {
        videoAspect / stageAspect <= 1.38f
    } else {
        stageAspect / videoAspect <= 1.15f
    }
    return if (zoom) VideoScale.ZOOM else VideoScale.FIT
}

internal fun touchSeekPosition(fraction: Float, durationMs: Long): Long =
    (fraction.coerceIn(0f, 1f).toDouble() * durationMs.coerceAtLeast(0)).roundToLong()

internal fun seekBarPosition(x: Float, width: Float, inset: Float, durationMs: Long): Long =
    touchSeekPosition((x - inset) / (width - 2 * inset).coerceAtLeast(1f), durationMs)

internal fun swipeStep(dragPx: Float, thresholdPx: Float): Int? = when {
    dragPx <= -thresholdPx -> 1
    dragPx >= thresholdPx -> -1
    else -> null
}

/** Maps a horizontal finger drag across [widthPx] to a seek delta in seconds (full width = 90s). */
internal fun gestureHorizontalSeekDeltaSec(dragPx: Float, widthPx: Float): Int {
    if (widthPx <= 0f) return 0
    return ((dragPx / widthPx) * 90f).roundToInt()
}

internal fun clampedBrightness(current: Float, deltaFraction: Float): Float =
    (current.coerceIn(0.02f, 1f) + deltaFraction).coerceIn(0.02f, 1f)

@OptIn(UnstableApi::class)
@Composable
fun MobilePlayerSurface(
    pb: PlaybackController,
    modifier: Modifier = Modifier,
    scale: VideoScale = VideoScale.FIT,
) {
    val targetResizeMode = when (scale) {
        VideoScale.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoScale.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                resizeMode = targetResizeMode
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                setEnableComposeSurfaceSyncWorkaround(true)
            }
        },
        modifier = modifier,
        onRelease = { it.player = null },
        update = { view ->
            if (view.resizeMode != targetResizeMode) view.resizeMode = targetResizeMode
            if (view.player !== pb.player) view.player = pb.player
        },
    )
}

@Composable
fun DanmakuOverlay(
    pb: PlaybackController,
    settings: TvSettings,
    live: Boolean,
    modifier: Modifier = Modifier,
    maxLines: Int = 0,
) {
    if (!settings.danmakuEnabled) return
    val session = pb.session ?: return
    if (!session.danmaku.supported) return
    var bullets by remember { mutableStateOf(emptyList<Bullet>()) }
    var now by remember { mutableLongStateOf(0L) }
    val measurer = rememberTextMeasurer(cacheSize = 192)
    LaunchedEffect(session.sessionId, live) {
        while (true) {
            withFrameMillis { }
            val pos = if (live) SystemClock.uptimeMillis() else pb.positionMs()
            now = pos
            bullets = pb.danmaku.tick(pos)
        }
    }
    val baseSp = 15f * settings.danmakuFontScale
    Canvas(modifier.fillMaxWidth().fillMaxHeight(settings.danmakuArea.coerceIn(0.15f, 1f)).clipToBounds()) {
        val lineH = baseSp.sp.toPx() * 1.4f
        val autoLanes = (size.height / lineH).toInt().coerceAtLeast(1)
        pb.danmaku.laneCount = if (maxLines > 0) minOf(autoLanes, maxLines) else autoLanes
        bullets.forEach { b ->
            val layout: TextLayoutResult = measurer.measure(
                b.text,
                TextStyle(
                    color = Color(b.color).copy(alpha = settings.danmakuOpacity),
                    fontSize = (baseSp * (b.size / 25f).coerceIn(0.75f, 1.5f)).sp,
                    fontWeight = FontWeight.Medium,
                    shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(1.5f, 1.5f), 3f),
                ),
            )
            val y = b.lane * lineH + (lineH - layout.size.height) / 2f
            val x = when (b.kind) {
                BulletKind.SCROLL -> {
                    val elapsed = (now - b.startMs).coerceAtLeast(0).toFloat() / pb.danmaku.scrollMs
                    size.width - elapsed * (size.width + layout.size.width)
                }
                BulletKind.TOP, BulletKind.BOTTOM -> (size.width - layout.size.width) / 2f
            }
            drawText(layout, topLeft = Offset(x, y))
        }
    }
}

@Composable
fun SubtitleOverlay(
    pb: PlaybackController,
    settings: TvSettings,
    modifier: Modifier = Modifier,
) {
    if (!settings.subtitlesEnabled) return
    val track = pb.cues ?: return
    val lines = track.linesAt(pb.currentPositionMs, settings.subtitlesBilingual)
    if (lines.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        lines.forEachIndexed { idx, line ->
            Text(
                text = line,
                style = TextStyle(
                    fontSize = ((if (idx == 0) 16f else 13f) * settings.subtitleFontScale).sp,
                    fontWeight = if (idx == 0) FontWeight.SemiBold else FontWeight.Normal,
                    color = Color.White,
                    shadow = Shadow(Color.Black, Offset(1f, 1f), 3f),
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(Color(0x99000000), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
fun TouchSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showTimes: Boolean = true,
) {
    var previewMs by remember { mutableStateOf<Long?>(null) }
    val displayMs = previewMs ?: positionMs
    val fraction = (displayMs.toFloat() / durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)
    val accent = LocalAccent.current
    val seekLatest by rememberUpdatedState(onSeek)

    Column(modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .semantics {
                    contentDescription = "播放进度"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    if (durationMs > 0) setProgress {
                        seekLatest(touchSeekPosition(it, durationMs))
                        true
                    }
                }
                .pointerInput(durationMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        if (durationMs <= 0) return@awaitEachGesture
                        val insetPx = 8.dp.toPx()
                        fun posAt(x: Float) = seekBarPosition(x, size.width.toFloat(), insetPx, durationMs)
                        var at = posAt(down.position.x)
                        previewMs = at
                        try {
                            if (horizontalDrag(down.id) { change ->
                                    at = posAt(change.position.x)
                                    previewMs = at
                                    change.consume()
                                }
                            ) seekLatest(at)
                        } finally {
                            previewMs = null
                        }
                    }
                },
        ) {
            val inset = 8.dp.toPx()
            val start = Offset(inset, center.y)
            val end = Offset(size.width - inset, center.y)
            val thumb = Offset(inset + (end.x - inset) * fraction, center.y)
            drawLine(Color(0x55FFFFFF), start, end, 3.5.dp.toPx(), StrokeCap.Round)
            drawLine(accent, start, thumb, 3.5.dp.toPx(), StrokeCap.Round)
            drawCircle(Color.White, 6.5.dp.toPx(), thumb)
        }
        if (showTimes) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(displayMs / 1000), style = MaterialTheme.typography.labelSmall, color = Color.White)
                Text(formatTime(durationMs / 1000), style = MaterialTheme.typography.labelSmall, color = Color(0xCCFFFFFF))
            }
        }
    }
}

/**
 * Native Douyin-style ultra-subtle bottom scrub bar:
 * - Idle: razor-thin 1.5dp translucent white track with zero chunky dot (unobtrusive).
 * - Dragging: expands smoothly to 4dp track + 6dp white thumb + centered time preview pill.
 */
@Composable
fun DouyinSlimSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var previewMs by remember { mutableStateOf<Long?>(null) }
    val dragging = previewMs != null
    val displayMs = previewMs ?: positionMs
    val fraction = (displayMs.toFloat() / durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)
    val seekLatest by rememberUpdatedState(onSeek)

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (dragging) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0x99000000),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                Text(
                    text = "${formatTime(displayMs / 1000)}  /  ${formatTime(durationMs / 1000)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                .pointerInput(durationMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        if (durationMs <= 0) return@awaitEachGesture
                        val insetPx = 4.dp.toPx()
                        fun posAt(x: Float) = seekBarPosition(x, size.width.toFloat(), insetPx, durationMs)
                        var at = posAt(down.position.x)
                        previewMs = at
                        try {
                            if (horizontalDrag(down.id) { change ->
                                    at = posAt(change.position.x)
                                    previewMs = at
                                    change.consume()
                                }
                            ) seekLatest(at)
                        } finally {
                            previewMs = null
                        }
                    }
                },
        ) {
            val inset = 4.dp.toPx()
            val y = size.height - 4.dp.toPx()
            val start = Offset(inset, y)
            val end = Offset(size.width - inset, y)
            val thumb = Offset(inset + (end.x - inset) * fraction, y)
            val stroke = if (dragging) 4.dp.toPx() else 1.5.dp.toPx()
            drawLine(if (dragging) Color(0x55FFFFFF) else Color(0x2EFFFFFF), start, end, stroke, StrokeCap.Round)
            drawLine(if (dragging) Color.White else Color(0xB8FFFFFF), start, thumb, stroke, StrokeCap.Round)
            if (dragging) {
                drawCircle(Color.White, 6.dp.toPx(), thumb)
            }
        }
    }
}

enum class TouchLock {
    OPEN, LOCKED, LOCKED_ICON;

    val locked get() = this != OPEN
    fun screenTapped() = if (locked) LOCKED_ICON else OPEN
    fun iconTapped() = if (locked) OPEN else LOCKED_ICON
    fun iconTimedOut() = if (this == LOCKED_ICON) LOCKED else this

    companion object {
        const val ICON_MS = 3_000L
    }
}

@Composable
fun BoxScope.TouchLockOverlay(lock: TouchLock, controlsShown: Boolean, onChange: (TouchLock) -> Unit) {
    val current by rememberUpdatedState(lock)
    val change by rememberUpdatedState(onChange)
    var taps by remember { mutableIntStateOf(0) }
    if (lock.locked) {
        Box(
            Modifier.matchParentSize().pointerInput(Unit) {
                detectTapGestures {
                    taps++
                    change(current.screenTapped())
                }
            },
        )
    }
    LaunchedEffect(lock, taps) {
        if (lock == TouchLock.LOCKED_ICON) {
            delay(TouchLock.ICON_MS)
            change(current.iconTimedOut())
        }
    }
    if (lock == TouchLock.LOCKED_ICON || (lock == TouchLock.OPEN && controlsShown)) {
        Row(
            Modifier
                .align(Alignment.CenterStart)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                .padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .clickable { change(current.iconTapped()) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (lock.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                    contentDescription = if (lock.locked) "解锁屏幕" else "锁定屏幕",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (lock.locked) {
                Surface(shape = RoundedCornerShape(16.dp), color = Color(0xAA000000)) {
                    Text(
                        "已锁屏，点锁头解锁",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun GestureHudPill(text: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xCC0D1018),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

@Composable
fun Modifier.verticalSwipeSteps(key: Any?, onStep: (Int) -> Unit): Modifier {
    val step by rememberUpdatedState(onStep)
    return pointerInput(key) {
        var distance = 0f
        val threshold = 44.dp.toPx()
        detectVerticalDragGestures(
            onDragStart = { distance = 0f },
            onDragEnd = { swipeStep(distance, threshold)?.let(step) },
        ) { _, delta -> distance += delta }
    }
}
