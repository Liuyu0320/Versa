package com.versa.tv.ui

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import java.io.File
import java.util.Date
import kotlinx.coroutines.delay

/**
 * Full-screen Apple TV Aerial-inspired Screensaver:
 * - Supports 4 mutually exclusive modes: Single Image, Single Video, Image Slideshow (default 15s), Video Playlist.
 * - Falls back gracefully to a serene living-room Aurora Clock when no local media has been downloaded/uploaded yet.
 * - Exits instantly on ANY remote key press (handled in MainActivity) or pointer tap.
 */
@Composable
fun ScreensaverOverlay(vm: AppViewModel) {
    val prefs = vm.screensaverPrefs
    val images = vm.screensaverImages
    val videos = vm.screensaverVideos

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { vm.exitScreensaver() } },
    ) {
        val hintOnTop = prefs.clockPosition == ScreensaverClockPosition.BOTTOM_LEFT
        when (prefs.mode) {
            ScreensaverMode.SINGLE_IMAGE -> {
                val target = images.firstOrNull { it.filePath == prefs.selectedImagePath } ?: images.firstOrNull()
                if (target != null) {
                    ScreensaverImageStage(listOf(target.filePath), intervalSec = 0)
                } else {
                    ScreensaverAmbientAurora(hasMediaHint = true, hintAtTop = hintOnTop)
                }
            }
            ScreensaverMode.IMAGE_SLIDESHOW -> {
                if (images.isNotEmpty()) {
                    ScreensaverImageStage(images.map { it.filePath }, intervalSec = prefs.slideshowIntervalSec)
                } else {
                    ScreensaverAmbientAurora(hasMediaHint = true, hintAtTop = hintOnTop)
                }
            }
            ScreensaverMode.SINGLE_VIDEO -> {
                val target = videos.firstOrNull { it.filePath == prefs.selectedVideoPath } ?: videos.firstOrNull()
                if (target != null) {
                    ScreensaverVideoStage(
                        paths = listOf(target.filePath),
                        scaleMode = prefs.videoScale,
                        soundEnabled = prefs.videoSoundEnabled,
                        hintAtTop = hintOnTop,
                    )
                } else {
                    ScreensaverAmbientAurora(hasMediaHint = true, hintAtTop = hintOnTop)
                }
            }
            ScreensaverMode.VIDEO_PLAYLIST -> {
                if (videos.isNotEmpty()) {
                    ScreensaverVideoStage(
                        paths = videos.map { it.filePath },
                        scaleMode = prefs.videoScale,
                        soundEnabled = prefs.videoSoundEnabled,
                        hintAtTop = hintOnTop,
                    )
                } else {
                    ScreensaverAmbientAurora(hasMediaHint = true, hintAtTop = hintOnTop)
                }
            }
        }

        val clockAlignment = when (prefs.clockPosition) {
            ScreensaverClockPosition.TOP -> Alignment.TopCenter
            ScreensaverClockPosition.BOTTOM -> Alignment.BottomCenter
            ScreensaverClockPosition.LEFT -> Alignment.CenterStart
            ScreensaverClockPosition.RIGHT -> Alignment.CenterEnd
            ScreensaverClockPosition.TOP_LEFT -> Alignment.TopStart
            ScreensaverClockPosition.TOP_RIGHT -> Alignment.TopEnd
            ScreensaverClockPosition.BOTTOM_LEFT -> Alignment.BottomStart
            ScreensaverClockPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
            ScreensaverClockPosition.CENTER -> Alignment.Center
        }
        val clockHorizontal = when (prefs.clockPosition) {
            ScreensaverClockPosition.TOP_LEFT, ScreensaverClockPosition.LEFT, ScreensaverClockPosition.BOTTOM_LEFT -> Alignment.Start
            ScreensaverClockPosition.TOP_RIGHT, ScreensaverClockPosition.RIGHT, ScreensaverClockPosition.BOTTOM_RIGHT -> Alignment.End
            else -> Alignment.CenterHorizontally
        }

        // Subtle scrim behind the clock area so typography always reads crisply.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x38000000),
                        0.28f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.0f to Color(0x88000000),
                    ),
                ),
        )

        var snap by remember { mutableStateOf(ChineseCalendar.snapshot()) }
        LaunchedEffect(Unit) {
            while (true) {
                snap = ChineseCalendar.snapshot()
                delay(15_000L)
            }
        }

        val hasAnyClockInfo = prefs.showTime || prefs.showDate || prefs.showLunar ||
            (prefs.showFestival && snap.festivalText.isNotEmpty())
        if (hasAnyClockInfo) {
            Box(
                modifier = Modifier
                    .align(clockAlignment)
                    .padding(horizontal = 54.dp, vertical = 42.dp),
            ) {
                ScreensaverClockDisplay(
                    layout = prefs.clockLayout,
                    snapshot = snap,
                    showTime = prefs.showTime,
                    showDate = prefs.showDate,
                    showLunar = prefs.showLunar,
                    showFestival = prefs.showFestival,
                    horizontalAlignment = clockHorizontal,
                    compact = false,
                )
            }
        }
    }
}

@Composable
private fun ScreensaverImageStage(paths: List<String>, intervalSec: Int) {
    val display = LocalTvDisplay.current
    val context = LocalContext.current
    var index by remember(paths) { mutableIntStateOf(0) }
    LaunchedEffect(paths, intervalSec) {
        if (paths.size <= 1 || intervalSec <= 0) return@LaunchedEffect
        while (true) {
            delay(intervalSec * 1_000L)
            index = (index + 1) % paths.size
        }
    }
    val kenBurnsState = if (display.lowMemoryMode) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "screensaverKenBurns")
        transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "kbScale",
        )
    }
    Crossfade(
        targetState = paths[index.coerceIn(0, paths.lastIndex)],
        animationSpec = tween(durationMillis = if (display.lowMemoryMode) 200 else 1_100),
        label = "screensaverImageFade",
    ) { filePath ->
        val req = remember(filePath) {
            coil3.request.ImageRequest.Builder(context)
                .data(File(filePath))
                .size(1920, 1080)
                .precision(coil3.size.Precision.INEXACT)
                .build()
        }
        AsyncImage(
            model = req,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = kenBurnsState?.value ?: 1f
                    scaleX = s
                    scaleY = s
                },
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ScreensaverVideoStage(
    paths: List<String>,
    scaleMode: ScreensaverVideoScale,
    soundEnabled: Boolean,
    hintAtTop: Boolean = false,
) {
    val context = LocalContext.current
    var allFailed by remember(paths) { mutableStateOf(false) }
    if (allFailed) {
        ScreensaverAmbientAurora(hasMediaHint = true, hintAtTop = hintAtTop)
        return
    }
    val player = remember(paths) {
        var consecutiveErrors = 0
        ExoPlayer.Builder(context).build().apply {
            setMediaItems(paths.map { MediaItem.fromUri(Uri.fromFile(File(it))) })
            repeatMode = Player.REPEAT_MODE_ALL
            volume = if (soundEnabled) 1f else 0f
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) consecutiveErrors = 0
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    consecutiveErrors++
                    if (paths.size > 1 && consecutiveErrors < paths.size && hasNextMediaItem()) {
                        seekToNextMediaItem()
                        prepare()
                        playWhenReady = true
                    } else {
                        allFailed = true
                    }
                }
            })
            playWhenReady = true
            prepare()
        }
    }
    LaunchedEffect(player, soundEnabled) {
        player.volume = if (soundEnabled) 1f else 0f
    }
    DisposableEffect(player) {
        onDispose {
            runCatching {
                player.stop()
                player.release()
            }
        }
    }
    val resizeMode = when (scaleMode) {
        ScreensaverVideoScale.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        ScreensaverVideoScale.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        ScreensaverVideoScale.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                this.player = player
                this.resizeMode = resizeMode
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
        },
        update = { view ->
            view.player = player
            view.resizeMode = resizeMode
        },
    )
}

@Composable
private fun ScreensaverAmbientAurora(hasMediaHint: Boolean, hintAtTop: Boolean = false) {
    val accent = LocalAccent.current
    val lowMem = LocalTvDisplay.current.lowMemoryMode
    val driftState = if (lowMem) null else {
        val transition = rememberInfiniteTransition(label = "auroraScreensaver")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(16_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "auroraDrift",
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A14)),
    ) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val d = driftState?.value ?: 0.35f
            val w = size.width
            val h = size.height
            val rad1 = maxOf(w, h) * 0.50f
            val rad2 = maxOf(w, h) * 0.48f
            drawRect(
                Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.42f), Color(0x221E3A8A), Color.Transparent),
                    center = Offset(w * (0.17f + d * 0.27f), h * (0.17f + d * 0.20f)),
                    radius = rad1,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x408B5CF6), Color(0x1814B8A6), Color.Transparent),
                    center = Offset(w * (0.78f - d * 0.23f), h * (0.76f - d * 0.22f)),
                    radius = rad2,
                ),
            )
        }
        if (hasMediaHint) {
            Text(
                "可在「设置 → 外观 → 屏保」添加图片或视频",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xB3FFFFFF),
                modifier = Modifier
                    .align(if (hintAtTop) Alignment.TopStart else Alignment.BottomStart)
                    .padding(start = 54.dp, top = if (hintAtTop) 42.dp else 0.dp, bottom = if (hintAtTop) 0.dp else 46.dp),
            )
        }
    }
}

/**
 * Shared 5-style screensaver clock/date renderer used both in full-screen [ScreensaverOverlay]
 * and in live interactive style cards inside Settings -> Appearance -> 屏保.
 */
@Composable
fun ScreensaverClockDisplay(
    layout: ScreensaverClockLayout,
    snapshot: ScreensaverDateSnapshot,
    showTime: Boolean,
    showDate: Boolean,
    showLunar: Boolean,
    showFestival: Boolean,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    compact: Boolean = false,
    accentColor: Color = LocalAccent.current,
    modifier: Modifier = Modifier,
) {
    val festival = if (showFestival) snapshot.festivalText else ""
    val dateLine = if (showDate) "${snapshot.dateText} ${snapshot.weekdayText}" else ""
    val lunarLine = if (showLunar) snapshot.lunarText else ""
    val metaParts = buildList {
        if (dateLine.isNotEmpty()) add(dateLine)
        if (lunarLine.isNotEmpty()) add(lunarLine)
        if (festival.isNotEmpty()) add(festival)
    }
    if (!showTime && metaParts.isEmpty()) {
        if (compact) {
            Text("已隐藏全部", style = MaterialTheme.typography.labelSmall, color = Color(0x99FFFFFF), modifier = modifier)
        }
        return
    }

    val shadow = Shadow(Color(0xB3000000), offset = Offset(0f, if (compact) 1f else 3f), blurRadius = if (compact) 4f else 12f)
    val timeSize = if (compact) 24.sp else 64.sp
    val timeLineH = if (compact) 28.sp else 70.sp
    val metaSize = if (compact) 10.sp else 17.sp
    val subSize = if (compact) 9.sp else 14.sp

    when (layout) {
        ScreensaverClockLayout.CLASSIC -> {
            Column(
                modifier = modifier,
                horizontalAlignment = horizontalAlignment,
                verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp),
            ) {
                if (showTime) {
                    Text(
                        snapshot.timeText,
                        fontSize = timeSize,
                        lineHeight = timeLineH,
                        fontWeight = FontWeight.Light,
                        color = Color.White,
                        style = MaterialTheme.typography.displaySmall.copy(shadow = shadow),
                        maxLines = 1,
                    )
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        metaParts.joinToString(" · "),
                        fontSize = metaSize,
                        color = Color(0xE6FFFFFF),
                        style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow),
                        maxLines = 1,
                    )
                }
            }
        }

        ScreensaverClockLayout.EDITORIAL -> {
            Row(
                modifier = modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 14.dp),
            ) {
                Box(
                    Modifier
                        .width(if (compact) 2.5.dp else 4.dp)
                        .height(if (compact) 36.dp else 82.dp)
                        .background(accentColor, RoundedCornerShape(50)),
                )
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 4.dp)) {
                    if (showTime) {
                        Text(
                            snapshot.timeText,
                            fontSize = if (compact) 22.sp else 58.sp,
                            lineHeight = if (compact) 24.sp else 62.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            style = MaterialTheme.typography.displaySmall.copy(shadow = shadow),
                            maxLines = 1,
                        )
                    }
                    if (dateLine.isNotEmpty()) {
                        Text(
                            dateLine,
                            fontSize = metaSize,
                            color = Color(0xEBFFFFFF),
                            style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow),
                            maxLines = 1,
                        )
                    }
                    val sub = listOf(lunarLine, festival).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (sub.isNotEmpty()) {
                        Text(
                            sub,
                            fontSize = subSize,
                            color = accentColor.copy(alpha = 0.95f),
                            style = MaterialTheme.typography.labelMedium.copy(shadow = shadow),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        ScreensaverClockLayout.GLASS_CARD -> {
            Column(
                modifier = modifier
                    .background(Color(0x88101420), RoundedCornerShape(if (compact) 10.dp else 20.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(if (compact) 10.dp else 20.dp))
                    .padding(horizontal = if (compact) 10.dp else 24.dp, vertical = if (compact) 6.dp else 16.dp),
                horizontalAlignment = horizontalAlignment,
                verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp),
            ) {
                if (showTime) {
                    Text(
                        snapshot.timeText,
                        fontSize = if (compact) 22.sp else 56.sp,
                        lineHeight = if (compact) 25.sp else 60.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
                if (showTime && metaParts.isNotEmpty()) {
                    Box(Modifier.width(if (compact) 48.dp else 120.dp).height(1.dp).background(Color.White.copy(alpha = 0.22f)))
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        metaParts.joinToString("  "),
                        fontSize = subSize,
                        color = Color(0xE6FFFFFF),
                        maxLines = 1,
                    )
                }
            }
        }

        ScreensaverClockLayout.SPLIT_HERO -> {
            Row(
                modifier = modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 18.dp),
            ) {
                if (showTime) {
                    Text(
                        snapshot.timeText,
                        fontSize = if (compact) 24.sp else 68.sp,
                        lineHeight = if (compact) 26.sp else 72.sp,
                        fontWeight = FontWeight.Thin,
                        color = Color.White,
                        style = MaterialTheme.typography.displaySmall.copy(shadow = shadow),
                        maxLines = 1,
                    )
                }
                if (showTime && metaParts.isNotEmpty()) {
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(if (compact) 26.dp else 56.dp)
                            .background(Color.White.copy(alpha = 0.40f)),
                    )
                }
                if (metaParts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 4.dp)) {
                        if (dateLine.isNotEmpty()) {
                            Text(
                                dateLine,
                                fontSize = metaSize,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow),
                                maxLines = 1,
                            )
                        }
                        if (lunarLine.isNotEmpty()) {
                            Text(
                                lunarLine,
                                fontSize = subSize,
                                color = Color(0xCCFFFFFF),
                                style = MaterialTheme.typography.labelMedium.copy(shadow = shadow),
                                maxLines = 1,
                            )
                        }
                        if (festival.isNotEmpty()) {
                            Text(
                                festival,
                                fontSize = subSize,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                                style = MaterialTheme.typography.labelMedium.copy(shadow = shadow),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        ScreensaverClockLayout.MINIMAL_PILL -> {
            Column(
                modifier = modifier,
                horizontalAlignment = horizontalAlignment,
                verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
            ) {
                if (showTime) {
                    Text(
                        snapshot.timeText,
                        fontSize = if (compact) 18.sp else 42.sp,
                        lineHeight = if (compact) 22.sp else 48.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier
                            .background(accentColor.copy(alpha = 0.34f), RoundedCornerShape(50))
                            .border(1.dp, accentColor.copy(alpha = 0.80f), RoundedCornerShape(50))
                            .padding(horizontal = if (compact) 10.dp else 22.dp, vertical = if (compact) 2.dp else 6.dp),
                    )
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        metaParts.joinToString(" · "),
                        fontSize = subSize,
                        color = Color.White,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier
                            .background(Color(0x7A0B0E17), RoundedCornerShape(50))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                            .padding(horizontal = if (compact) 8.dp else 16.dp, vertical = if (compact) 2.dp else 5.dp),
                    )
                }
            }
        }
    }
}
