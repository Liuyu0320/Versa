package com.versa.mobile.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.outlined.ThumbDownOffAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import com.versa.mobile.core.Aspect
import com.versa.mobile.core.DouyinComment
import com.versa.mobile.core.InteractAction
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import com.versa.mobile.core.PlaySession
import com.versa.mobile.ui.BottomScrim
import com.versa.mobile.ui.CoverImage
import com.versa.mobile.ui.CupertinoHairline
import com.versa.mobile.ui.DouyinCommentBubbleIcon
import com.versa.mobile.ui.DouyinEmojiPickerGrid
import com.versa.mobile.ui.DouyinRichText
import com.versa.mobile.ui.DouyinShareArrowIcon
import com.versa.mobile.ui.FullScreenImagePreviewDialog
import com.versa.mobile.ui.InPlayerCastBanner
import com.versa.mobile.ui.Load
import com.versa.mobile.ui.LoadingView
import com.versa.mobile.ui.LocalCoverUrl
import com.versa.mobile.ui.MediaPosterCard
import com.versa.mobile.ui.MobileViewModel
import com.versa.mobile.ui.StatusView
import com.versa.mobile.ui.TopScrim
import com.versa.mobile.ui.formatCount
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

private enum class ShortSheet { EPISODES, COMMENTS, RELATED, OPTIONS, SHARE, COLLECT_FOLDERS }

/**
 * Full-screen overlay vertical short-video player (Douyin / TikTok / Hongguo).
 */
@Composable
fun ShortFeedScreen(vm: MobileViewModel) {
    ShortFeedPlayerContent(vm = vm, embedded = false, topOverlay = null)
}

/**
 * Native-style vertical short-video player used BOTH:
 * - Embedded directly inside the Douyin / TikTok Browse homepage (`embedded = true`)
 * - Full-screen overlay when tapped from search/history/Hongguo (`embedded = false`)
 *
 * Includes real circular author avatars, finger-tracking vertical swipe physics,
 * native rounded filled right-rail icons, Share sheet (send/copy/download),
 * Collection Folders picker, in-player Settings (quality + speed + danmaku + subtitles),
 * native Douyin Comments sheet, and ultra-subtle bottom scrub bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortFeedPlayerContent(
    vm: MobileViewModel,
    embedded: Boolean,
    topOverlay: (@Composable () -> Unit)? = null,
) {
    val pb = vm.playback
    val session = pb.session
    val card = vm.playbackQueue?.current
    val activeMode = session?.source ?: card?.source ?: vm.mode
    val isHongguo = activeMode == Mode.HONGGUO
    val coverUrl = card?.let { LocalCoverUrl.current(it) } ?: session?.cover.orEmpty()
    val avatarUrl = card?.extra?.get("avatar")?.jsonPrimitive?.contentOrNull.orEmpty()

    var clean by rememberSaveable { mutableStateOf(false) }
    var captionExpanded by remember(session?.sessionId) { mutableStateOf(false) }
    var lock by rememberSaveable { mutableStateOf(TouchLock.OPEN) }
    var sheet by remember { mutableStateOf<ShortSheet?>(null) }

    val showHud = !vm.inPictureInPicture && !lock.locked && !clean
    val textShadow = remember { Shadow(Color(0xB3000000), Offset(0f, 1.5f), 4f) }

    // Preload Douyin official emoji map early so comments render real emojis instantly
    LaunchedEffect(activeMode) {
        if (activeMode == Mode.DOUYIN) vm.loadDouyinEmojis()
    }

    // Smooth finger-tracking head-to-tail vertical swipe physics (like native Douyin)
    val swipeOffsetY = remember { Animatable(0f) }
    var doubleTapBurst by remember { mutableStateOf<Pair<Long, Offset>?>(null) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val queue = vm.playbackQueue
    val prevCard = queue?.cards?.getOrNull(queue.index - 1)
    val nextCard = queue?.cards?.getOrNull(queue.index + 1)

    // Ensure offset resets cleanly if video changes externally
    LaunchedEffect(card?.id) {
        if (swipeOffsetY.value != 0f) {
            swipeOffsetY.snapTo(0f)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val portrait = maxHeight >= maxWidth
        val stageHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
        val swipeThresholdPx = stageHeightPx * 0.22f
        val commentsOpen = sheet == ShortSheet.COMMENTS && session != null
        // Synchronized native Douyin split-stage math:
        // - Top status bar inset stays respected so the shrunk video NEVER clips behind the notch/top tabs
        // - Video shrinks cleanly to the exact remaining height above the 62% Comments Drawer (0dp black gap!)
        // - Critically-damped spring (dampingRatio = 1.0f) + coerceAtLeast(0.dp) guarantees ZERO negative padding crash!
        val keyboard = LocalSoftwareKeyboardController.current
        val closeComments = {
            keyboard?.hide()
            sheet = null
        }
        BackHandler(enabled = commentsOpen) { closeComments() }
        val statusTopDp = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding().coerceAtLeast(0.dp)
        val maxDrawerHeight = (maxHeight - statusTopDp - 140.dp).coerceAtLeast(180.dp)
        val commentDrawerHeight = (maxHeight * 0.62f).coerceIn(minOf(280.dp, maxDrawerHeight), maxDrawerHeight)
        // Use identical monotonic FastOutSlowInEasing 220ms curve for video + comment drawer so they stay
        // 100% welded with ZERO black gap mid-animation and ZERO spring overshoot!
        val videoBoxHeight by animateDpAsState(
            targetValue = if (commentsOpen) (maxHeight - commentDrawerHeight).coerceAtLeast(statusTopDp + 120.dp) else maxHeight,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "commentsVideoHeight",
        )
        val videoTopInset by animateDpAsState(
            targetValue = if (commentsOpen) statusTopDp else 0.dp,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "commentsVideoTopInset",
        )
        val commentsOpenLatest by rememberUpdatedState(commentsOpen)
        val closeCommentsLatest by rememberUpdatedState(closeComments)
        // Keep a single consistent FIT scale across adjacent poster, waiting poster, and active video
        // so swiping between videos never zooms in or flashes back to normal on landing!
        val touchScale = VideoScale.FIT
        val dragAlpha = (1f - (kotlin.math.abs(swipeOffsetY.value) / stageHeightPx) * 1.35f).coerceIn(0.25f, 1f)

        // Head-to-tail 3-page continuous vertical stage:
        // - Previous video sits directly ABOVE at (-stageHeightPx + swipeOffsetY)
        // - Current video sits at (swipeOffsetY)
        // - Next video sits directly BELOW at (+stageHeightPx + swipeOffsetY)
        // ZERO black gap while dragging or settling!
        if (!commentsOpen && prevCard != null && swipeOffsetY.value > 1f) {
            AdjacentShortCardStage(
                card = prevCard,
                coverUrl = LocalCoverUrl.current(prevCard),
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { translationY = -stageHeightPx + swipeOffsetY.value },
            )
        }

        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(videoBoxHeight.coerceAtLeast(0.dp))
                .padding(top = videoTopInset.coerceAtLeast(0.dp))
                .graphicsLayer {
                    translationY = if (commentsOpen) 0f else swipeOffsetY.value
                },
        ) {
            if (!portrait && !vm.settings.oledPureBlack && coverUrl.isNotEmpty()) {
                CoverImage(coverUrl, Modifier.matchParentSize().blur(48.dp), alpha = 0.3f)
            }
            val albumPhotos = remember(card?.id, card?.extra) {
                runCatching {
                    card?.extra?.get("albumPhotos")?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        ?.filter { it.isNotBlank() }
                        .orEmpty()
                }.getOrDefault(emptyList())
            }
            if (albumPhotos.isNotEmpty()) {
                // Native Douyin Photo Carousel (图文轮播) with horizontal swipe + segmented progress bar + BGM
                val pagerState = rememberPagerState(pageCount = { albumPhotos.size })
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.matchParentSize(),
                ) { pageIdx ->
                    CoverImage(
                        albumPhotos[pageIdx],
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
                if (albumPhotos.size > 1 && showHud && !commentsOpen) {
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = if (embedded) 10.dp else 44.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        repeat(albumPhotos.size) { idx ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (idx == pagerState.currentPage) Color.White else Color(0x55FFFFFF)),
                            )
                        }
                    }
                }
            } else {
                MobilePlayerSurface(pb, Modifier.matchParentSize(), scale = touchScale)

                val waitingFirstFrame = pb.switching || session == null || !pb.renderedFirstFrame
                if (waitingFirstFrame && coverUrl.isNotEmpty()) {
                    CoverImage(
                        coverUrl,
                        Modifier.matchParentSize(),
                        contentScale = if (touchScale == VideoScale.ZOOM) ContentScale.Crop else ContentScale.Fit,
                    )
                }
            }
        }

        if (!commentsOpen && nextCard != null && swipeOffsetY.value < -1f) {
            AdjacentShortCardStage(
                card = nextCard,
                coverUrl = LocalCoverUrl.current(nextCard),
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { translationY = stageHeightPx + swipeOffsetY.value },
            )
        }

        // Restrict danmaku strictly between the bottom of the top tab bar (推荐/关注/直播/同城)
        // and the horizontal line of the right-rail Share button (v1.0.25).
        if (!commentsOpen) {
            Box(
                Modifier
                    .matchParentSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(
                        top = if (embedded) 56.dp else 52.dp,
                        bottom = if (embedded) 156.dp else 188.dp,
                    ),
            ) {
                DanmakuOverlay(
                    pb = pb,
                    settings = vm.settings,
                    live = false,
                    maxLines = vm.danmakuMaxLines,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxSize(),
                )
            }
        }

        SubtitleOverlay(
            pb = pb,
            settings = vm.settings,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(
                    if (embedded) Modifier
                    else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                )
                .padding(bottom = if (showHud) 120.dp else 28.dp),
        )

        // Keep gesture stage ALWAYS mounted (never conditionally removed on commentsOpen!)
        // so tapping the shrunk upper video while comments are open cleanly closes comments
        // with ZERO modifier-node detachment crash!
        if (!vm.inPictureInPicture && !lock.locked) {
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(session?.sessionId, card?.id, stageHeightPx, prevCard?.id, nextCard?.id) {
                        val velocityTracker = VelocityTracker()
                        detectVerticalDragGestures(
                            onDragStart = { if (!commentsOpenLatest) velocityTracker.resetTracking() },
                            onDragEnd = {
                                if (commentsOpenLatest) return@detectVerticalDragGestures
                                val current = swipeOffsetY.value
                                val velocityY = velocityTracker.calculateVelocity().y
                                val canNext = nextCard != null || (session != null && session.episodes.size > 1)
                                val canPrev = prevCard != null || (session != null && session.episodes.size > 1)
                                val step = when {
                                    canNext && (current <= -swipeThresholdPx || (velocityY < -650f && current < -18f)) -> +1
                                    canPrev && (current >= swipeThresholdPx || (velocityY > 650f && current > 18f)) -> -1
                                    else -> 0
                                }
                                scope.launch {
                                    if (step != 0) {
                                        // Slide seamlessly all the way to full screen so the adjacent card fills 100% BEFORE switching!
                                        val fullTarget = if (step > 0) -stageHeightPx else stageHeightPx
                                        swipeOffsetY.animateTo(fullTarget, tween(210, easing = FastOutSlowInEasing))
                                        vm.shortStep(step)
                                        swipeOffsetY.snapTo(0f)
                                    } else {
                                        swipeOffsetY.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 440f))
                                    }
                                }
                            },
                            onDragCancel = {
                                if (commentsOpenLatest) return@detectVerticalDragGestures
                                scope.launch {
                                    swipeOffsetY.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 440f))
                                }
                            },
                        ) { change, dragAmount ->
                            if (commentsOpenLatest) return@detectVerticalDragGestures
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            scope.launch {
                                val raw = swipeOffsetY.value + dragAmount
                                // Smooth rubber-band resistance at top/bottom boundary when no adjacent card exists
                                val clamped = when {
                                    raw > 0f && prevCard == null -> (swipeOffsetY.value + dragAmount * 0.28f).coerceIn(0f, stageHeightPx * 0.25f)
                                    raw < 0f && nextCard == null -> (swipeOffsetY.value + dragAmount * 0.28f).coerceIn(-stageHeightPx * 0.25f, 0f)
                                    else -> raw.coerceIn(-stageHeightPx, stageHeightPx)
                                }
                                swipeOffsetY.snapTo(clamped)
                            }
                        }
                    }
                    .pointerInput(pb, session?.sessionId) {
                        var boosted = false
                        detectTapGestures(
                            onTap = {
                                if (commentsOpenLatest) closeCommentsLatest()
                                else pb.togglePlayPause()
                            },
                            onDoubleTap = { tapOffset ->
                                if (commentsOpenLatest) {
                                    closeCommentsLatest()
                                    return@detectTapGestures
                                }
                                doubleTapBurst = System.currentTimeMillis() to tapOffset
                                if (session?.actions?.canLike == true && !session.actions.liked) {
                                    vm.interact(InteractAction.LIKE)
                                }
                            },
                            onLongPress = if (session != null) {
                                {
                                    if (!commentsOpenLatest) {
                                        boosted = true
                                        pb.boost(true)
                                    }
                                }
                            } else null,
                            onPress = {
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    if (boosted) {
                                        boosted = false
                                        pb.boost(false)
                                    }
                                }
                            },
                        )
                    },
            )
        }

        // Native Douyin double-tap floating red heart burst animation
        doubleTapBurst?.let { (burstId, pos) ->
            DouyinHeartBurstOverlay(
                burstId = burstId,
                center = pos,
                onFinished = { if (doubleTapBurst?.first == burstId) doubleTapBurst = null },
            )
        }

        // Center pause / buffering / 2× boost indicators
        if (pb.boosted) {
            GestureHudPill("2.0× 倍速播放中", Modifier.align(Alignment.TopCenter).padding(top = 84.dp))
        }
        val waitingFirstFrame = pb.switching || session == null || !pb.renderedFirstFrame
        if (waitingFirstFrame || pb.buffering) {
            CircularProgressIndicator(
                color = if (isHongguo) Color(0xFFFF3B30) else Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier.align(Alignment.Center).size(34.dp),
            )
        }
        AnimatedVisibility(
            visible = !waitingFirstFrame && !pb.buffering && !pb.isPlaying && session != null && !lock.locked && !commentsOpen,
            enter = fadeIn(tween(140)) + scaleIn(spring(dampingRatio = 0.72f, stiffness = 460f), initialScale = 0.82f),
            exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.88f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                Modifier
                    .size(66.dp)
                    .clip(CircleShape)
                    .background(Color(0x45000000))
                    .clickable { pb.togglePlayPause() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = "继续播放", tint = Color(0xE6FFFFFF), modifier = Modifier.size(46.dp))
            }
        }

        pb.error?.let { err ->
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xD9200C0C), modifier = Modifier.align(Alignment.Center).padding(24.dp)) {
                Text(err, style = MaterialTheme.typography.bodyMedium, color = VersaColors.danger, modifier = Modifier.padding(14.dp))
            }
        }

        // Top bar (smoothly fades out while Comments Drawer is open so top tabs NEVER overlap the shrunk video!)
        AnimatedVisibility(
            visible = !vm.inPictureInPicture && !lock.locked && !commentsOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
        ) {
            if (embedded && topOverlay != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(TopScrim),
                ) {
                    topOverlay()
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(TopScrim)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = vm::popOverlay) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = Color.White)
                    }
                    if (isHongguo && session != null && showHud) {
                        val curEp = session.episodes.firstOrNull { it.index == session.currentEpisodeIndex }
                        val epLabel = curEp?.title?.ifBlank { "第${session.currentEpisodeIndex + 1}集" }
                            ?: if (session.episodes.size > 1) "第${session.currentEpisodeIndex + 1}集" else ""
                        Column(Modifier.weight(1f)) {
                            Text(
                                session.title.ifBlank { card?.title.orEmpty() },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, shadow = textShadow),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (epLabel.isNotEmpty()) {
                                Text(
                                    "$epLabel / 共${session.episodes.size}集",
                                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                                    color = Color(0xCCFFFFFF),
                                    maxLines = 1,
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                val nextSpeed = when {
                                    pb.speed < 1.2f -> 1.25f
                                    pb.speed < 1.45f -> 1.5f
                                    pb.speed < 1.9f -> 2.0f
                                    else -> 1.0f
                                }
                                pb.setPlaybackSpeed(nextSpeed)
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0x55000000),
                            modifier = Modifier.border(0.5.dp, Color(0x44FFFFFF), RoundedCornerShape(14.dp)),
                        ) {
                            Text(
                                "${if (pb.speed == pb.speed.toInt().toFloat()) "${pb.speed.toInt()}.0" else pb.speed}×",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (session != null && showHud) {
                        IconButton(onClick = {
                            if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = false)
                        }) {
                            Icon(
                                if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                                contentDescription = if (vm.cast.active) "投屏控制" else "投屏到电视",
                                tint = if (vm.cast.active) LocalAccent.current else Color.White,
                            )
                        }
                        IconButton(onClick = { sheet = ShortSheet.OPTIONS }) {
                            Icon(Icons.Outlined.Tune, contentDescription = "设置", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { clean = !clean }) {
                        Icon(
                            if (clean) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            contentDescription = if (clean) "显示界面" else "清屏",
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        // Right-side native Douyin / TikTok / Hongguo vertical interaction column
        // (Rounded filled native icons, real circular author avatar, Share above Cast, Settings at bottom, NO vinyl disc!)
        if (showHud && session != null && !commentsOpen) {
            val actions = session.actions
            val authorName = session.author.ifBlank { card?.author.orEmpty() }
            val railBottomPad = when {
                isHongguo && session.episodes.size > 1 -> 92.dp
                embedded -> 28.dp
                else -> 64.dp
            }
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .then(
                        if (embedded) Modifier
                        else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)),
                    )
                    .padding(end = 10.dp, bottom = railBottomPad)
                    .graphicsLayer { alpha = dragAlpha },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(15.dp),
            ) {
                // Real circular author avatar (tapping opens native Douyin Creator Profile!) + red '+' follow badge
                if (!isHongguo && (authorName.isNotEmpty() || avatarUrl.isNotEmpty())) {
                    val authorSecUid = card?.authorId.orEmpty()
                    Box(Modifier.size(width = 50.dp, height = 58.dp), contentAlignment = Alignment.TopCenter) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF262833))
                                .border(2.dp, Color.White, CircleShape)
                                .clickable {
                                    if (activeMode == Mode.DOUYIN && authorSecUid.isNotEmpty()) {
                                        vm.openDouyinProfile(authorSecUid, authorName, avatarUrl)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (avatarUrl.isNotEmpty()) {
                                CoverImage(avatarUrl, Modifier.fillMaxSize())
                            } else {
                                Text(
                                    authorName.take(1).uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        // Native Douyin rule: ONLY show the red '+' button when NOT yet followed; hide cleanly once followed!
                        if (actions.canFollow && !actions.followed) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .size(21.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFE2C55))
                                    .clickable { vm.interact(InteractAction.FOLLOW) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.Add,
                                    contentDescription = "关注",
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }

                // Hongguo places 追剧/收藏 at the top of the rail
                if (isHongguo) {
                    ShortActionIcon(
                        icon = Icons.Rounded.Star,
                        label = if (actions.collected) "已追剧" else "追剧",
                        tint = if (actions.collected) Color(0xFFFFD166) else Color(0xF2FFFFFF),
                        iconSize = 33.dp,
                    ) { sheet = ShortSheet.COLLECT_FOLDERS }
                }

                // Native rounded filled Heart with tactile spring bounce on like
                val heartScale by animateFloatAsState(
                    targetValue = if (actions.liked) 1.0f else 0.99f,
                    animationSpec = spring(dampingRatio = 0.45f, stiffness = 420f),
                    label = "heartBounce",
                )
                ShortActionIcon(
                    icon = Icons.Rounded.Favorite,
                    label = if (actions.likeCount > 0) formatCount(actions.likeCount) else "赞",
                    tint = if (actions.liked) Color(0xFFFE2C55) else Color(0xF5FFFFFF),
                    iconSize = 36.dp,
                    scale = heartScale,
                ) {
                    if (actions.canLike) vm.interact(InteractAction.LIKE)
                    else vm.showToast("登录后可点赞")
                }

                // Native Douyin rounded 3-dot Comment bubble
                ShortCustomAction(
                    label = if (actions.commentCount > 0) formatCount(actions.commentCount) else "评论",
                    onClick = {
                        if (activeMode == Mode.DOUYIN) vm.loadDouyinComments(session.id)
                        else vm.loadComments()
                        sheet = ShortSheet.COMMENTS
                    },
                ) {
                    DouyinCommentBubbleIcon(tint = Color(0xF5FFFFFF), size = 33.dp)
                }

                // Native rounded filled Star -> loads real Douyin cloud folders & opens Collection Folders picker!
                if (!isHongguo) {
                    val inAnyFolder = card != null && vm.collectionFolders.any { f -> f.items.any { it.id == card.id && it.source == card.source } }
                    val collectedVisual = actions.collected || inAnyFolder
                    ShortActionIcon(
                        icon = Icons.Rounded.Star,
                        label = if (collectedVisual) "已收藏" else "收藏",
                        tint = if (collectedVisual) Color(0xFFFACE15) else Color(0xF5FFFFFF),
                        iconSize = 36.dp,
                    ) {
                        if (activeMode == Mode.DOUYIN) vm.loadDouyinFolders(force = true)
                        sheet = ShortSheet.COLLECT_FOLDERS
                    }
                }

                // Native Douyin curved forward-share arrow icon!
                ShortCustomAction(
                    label = "分享",
                    onClick = {
                        if (activeMode == Mode.DOUYIN) vm.loadDouyinShareFriends()
                        sheet = ShortSheet.SHARE
                    },
                ) {
                    DouyinShareArrowIcon(tint = Color(0xF5FFFFFF), size = 33.dp)
                }

                if (session.episodes.size > 1) {
                    ShortActionIcon(
                        icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
                        label = "选集",
                        tint = Color(0xF5FFFFFF),
                        iconSize = 30.dp,
                    ) { sheet = ShortSheet.EPISODES }
                }
                if (isHongguo) {
                    ShortActionIcon(
                        icon = Icons.Outlined.MovieFilter,
                        label = "相关",
                        tint = Color(0xF5FFFFFF),
                        iconSize = 28.dp,
                    ) {
                        vm.loadRelatedWorks()
                        sheet = ShortSheet.RELATED
                    }
                }

                // Settings at bottom of right rail (external Cast removed — Cast lives cleanly inside Share!)
                if (embedded) {
                    ShortActionIcon(
                        icon = Icons.Rounded.Settings,
                        label = "设置",
                        tint = Color(0xF5FFFFFF),
                        iconSize = 28.dp,
                    ) { sheet = ShortSheet.OPTIONS }
                }
            }
        }

        if (vm.cast.active && !vm.inPictureInPicture) {
            InPlayerCastBanner(
                vm = vm,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(top = 56.dp, start = 16.dp, end = 16.dp),
            )
        }

        // Bottom caption stack + ultra-subtle Douyin scrub bar + Hongguo episode bar
        if (showHud && !commentsOpen) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(BottomScrim)
                    .then(
                        if (embedded) Modifier
                        else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                    )
                    .padding(top = 24.dp),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 78.dp, bottom = if (isHongguo && (session?.episodes?.size ?: 0) > 1) 8.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val author = session?.author.orEmpty().ifBlank { card?.author.orEmpty() }
                    val title = session?.title.orEmpty().ifBlank { card?.title.orEmpty() }
                    if (author.isNotEmpty() && !isHongguo) {
                        val authorSecUid = card?.authorId.orEmpty()
                        Text(
                            text = "@$author",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                shadow = textShadow,
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                if (activeMode == Mode.DOUYIN && authorSecUid.isNotEmpty()) {
                                    vm.openDouyinProfile(authorSecUid, author, avatarUrl)
                                }
                            },
                        )
                    }
                    if (title.isNotEmpty()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                shadow = textShadow,
                            ),
                            color = Color(0xF5FFFFFF),
                            maxLines = if (captionExpanded) 8 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { captionExpanded = !captionExpanded },
                        )
                    }
                }

                if (session != null && pb.totalDurationMs > 0) {
                    DouyinSlimSeekBar(
                        positionMs = pb.currentPositionMs,
                        durationMs = pb.totalDurationMs,
                        onSeek = pb::seekTo,
                    )
                }

                // Signature Hongguo Short Drama full-width bottom frosted episode bar
                if (isHongguo && session != null && session.episodes.size > 1) {
                    val curIdx = session.currentEpisodeIndex
                    val curEp = session.episodes.firstOrNull { it.index == curIdx }
                    val hasNext = curIdx + 1 < session.episodes.size
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x991A1A20))
                            .border(0.5.dp, Color(0x33FFFFFF), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            Modifier.weight(1f).clickable { sheet = ShortSheet.EPISODES },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = null, tint = Color(0xFFFF6B57), modifier = Modifier.size(18.dp))
                            Text(
                                text = "选集 · ${curEp?.title?.ifBlank { "第${curIdx + 1}集" } ?: "第${curIdx + 1}集"} / 全${session.episodes.size}集",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (hasNext) {
                            Surface(
                                onClick = { vm.playEpisode(curIdx + 1) },
                                shape = RoundedCornerShape(16.dp),
                                color = Color(0xFFFF3B30),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("下一集", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
                                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!vm.inPictureInPicture && !embedded && !commentsOpen) {
            TouchLockOverlay(lock, controlsShown = false) { lock = it }
        }

        // Native Douyin Synchronized Comments Drawer:
        // Slides up directly to `commentDrawerHeight` (exact bottom 62%) meeting the shrunk video's
        // bottom edge with ZERO black gap and ZERO top-tab overlap!
        AnimatedVisibility(
            visible = commentsOpen,
            enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(150)),
            exit = slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(commentDrawerHeight),
        ) {
            if (session != null) {
                var drawerDragY by remember { mutableStateOf(0f) }
                Surface(
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                    color = VersaColors.surface,
                    shadowElevation = 16.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationY = drawerDragY.coerceAtLeast(0f) }
                        .imePadding(),
                ) {
                    Column(Modifier.fillMaxSize()) {
                        // Draggable top pill handle — swipe down to dismiss cleanly
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragEnd = {
                                            if (drawerDragY > 110f) closeComments()
                                            drawerDragY = 0f
                                        },
                                        onDragCancel = { drawerDragY = 0f },
                                    ) { _, dy ->
                                        drawerDragY = (drawerDragY + dy).coerceAtLeast(0f)
                                    }
                                }
                                .padding(top = 8.dp, bottom = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.width(36.dp).height(3.5.dp).clip(RoundedCornerShape(2.dp)).background(VersaColors.outline))
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            ShortSheetContent(vm, session, card, ShortSheet.COMMENTS, onDismiss = closeComments)
                        }
                    }
                }
            }
        }
    }

    val activeSheet = sheet
    if (activeSheet != null && activeSheet != ShortSheet.COMMENTS && session != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            sheetState = sheetState,
            dragHandle = null,
            containerColor = VersaColors.surface,
            scrimColor = Color(0x66000000),
        ) {
            Column(Modifier.fillMaxWidth().imePadding()) {
                // Compact native drag pill (zero huge wasted top padding)
                Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(34.dp).height(3.5.dp).clip(RoundedCornerShape(2.dp)).background(VersaColors.outline))
                }
                ShortSheetContent(vm, session, card, activeSheet, onDismiss = { sheet = null })
            }
        }
    }
}

@Composable
private fun AdjacentShortCardStage(
    card: MediaCard,
    coverUrl: String,
    modifier: Modifier = Modifier,
) {
    val textShadow = remember { Shadow(Color(0xB3000000), Offset(0f, 1.5f), 4f) }
    Box(modifier.background(Color.Black)) {
        if (coverUrl.isNotEmpty()) {
            // Use ContentScale.Fit (matching VideoScale.FIT) so the incoming card NEVER appears zoomed-in or flashes!
            CoverImage(coverUrl, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(BottomScrim)
                .padding(start = 14.dp, end = 78.dp, top = 28.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (card.author.isNotEmpty()) {
                Text(
                    text = "@${card.author}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp, shadow = textShadow),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (card.title.isNotEmpty()) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, shadow = textShadow),
                    color = Color(0xF5FFFFFF),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ShortCustomAction(
    label: String,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit,
) {
    val shadow = remember { Shadow(Color(0xC0000000), Offset(0f, 1.5f), 4f) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.84f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 550f),
        label = "shortCustomPress",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 1.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
    ) {
        iconContent()
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                shadow = shadow,
            ),
            color = Color.White,
        )
    }
}

@Composable
private fun ShortActionIcon(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    iconSize: Dp = 30.dp,
    scale: Float = 1f,
    onClick: () -> Unit,
) {
    val shadow = remember { Shadow(Color(0xC0000000), Offset(0f, 1.5f), 4f) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.84f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 550f),
        label = "shortActionPress",
    )
    val totalScale = scale * pressScale
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.graphicsLayer { scaleX = totalScale; scaleY = totalScale },
        ) {
            // Subtle dark silhouette offset behind filled icon for native Douyin depth over bright video
            Icon(
                icon,
                contentDescription = null,
                tint = Color(0x4D000000),
                modifier = Modifier.size(iconSize).graphicsLayer { translationY = 2.5f },
            )
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                shadow = shadow,
            ),
            color = Color.White,
        )
    }
}

@Composable
private fun ShortSheetContent(
    vm: MobileViewModel,
    s: PlaySession,
    card: MediaCard?,
    kind: ShortSheet,
    onDismiss: () -> Unit,
) {
    val pb = vm.playback
    val context = LocalContext.current
    val accent = LocalAccent.current

    Column(
        Modifier
            .fillMaxWidth()
            .then(if (kind == ShortSheet.COMMENTS) Modifier.fillMaxHeight() else Modifier)
            .padding(horizontal = 16.dp)
            .padding(bottom = if (kind == ShortSheet.COMMENTS) 12.dp else 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (kind) {
            ShortSheet.EPISODES -> {
                Text("选集（共 ${s.episodes.size} 集）", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                LazyColumn(Modifier.height(340.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(s.episodes.chunked(4)) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { ep ->
                                val active = ep.index == s.currentEpisodeIndex
                                Surface(
                                    onClick = { vm.playEpisode(ep.index); onDismiss() },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) accent else VersaColors.surfaceCard,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(Modifier.padding(vertical = 11.dp, horizontal = 4.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            ep.title.ifBlank { "${ep.index + 1}" },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (active) Color.White else VersaColors.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }

            // Native Douyin-style Comments Bottom Sheet (compact top + real working comment composer!)
            ShortSheet.COMMENTS -> {
                val totalCount = s.actions.commentCount
                var commentInput by remember(s.id) { mutableStateOf("") }
                var replyTarget by remember(s.id) { mutableStateOf<Pair<String, String>?>(null) }

                Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(
                        text = if (totalCount > 0) "${formatCount(totalCount)} 条评论" else "评论区",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = VersaColors.text,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd).size(28.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = VersaColors.textDim, modifier = Modifier.size(18.dp))
                    }
                }
                CupertinoHairline()
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (s.source == Mode.DOUYIN) {
                        var previewImageUrl by remember { mutableStateOf<String?>(null) }
                        previewImageUrl?.let { url ->
                            FullScreenImagePreviewDialog(url) { previewImageUrl = null }
                        }
                        when (val c = vm.douyinComments) {
                            null, Load.Loading -> LoadingView("正在加载评论…")
                            is Load.Failed -> StatusView(c.error.message, actionLabel = "重试", onAction = { vm.loadDouyinComments(s.id) })
                            is Load.Ready -> if (c.value.isEmpty()) {
                                StatusView("暂时还没有评论，快来抢沙发")
                            } else {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                                    items(c.value.indices.toList(), key = { i -> "${c.value[i].id}:$i" }) { i ->
                                        val cm = c.value[i]
                                        val repliesLoad = vm.douyinCommentReplies[cm.id]
                                        DouyinCommentItemRow(
                                            cm = cm,
                                            emojis = vm.douyinEmojis,
                                            videoAuthorSecUid = card?.authorId.orEmpty(),
                                            repliesLoad = repliesLoad,
                                            onAvatarClick = {
                                                if (cm.authorId.isNotEmpty()) {
                                                    onDismiss()
                                                    vm.openDouyinProfile(cm.authorId, cm.author, cm.avatar)
                                                }
                                            },
                                            onReply = { replyTarget = cm.id to cm.author },
                                            onLike = { vm.toggleDouyinCommentLike(s.id, cm, isReply = false) },
                                            onExpandReplies = { vm.loadDouyinCommentReplies(s.id, cm.id) },
                                            onReplyItemLike = { sub -> vm.toggleDouyinCommentLike(s.id, sub, isReply = true, parentId = cm.id) },
                                            onReplyItemClick = { sub -> replyTarget = sub.id to sub.author },
                                            onImageClick = { previewImageUrl = it },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        when (val c = vm.comments) {
                            null, Load.Loading -> LoadingView("正在加载评论…")
                            is Load.Failed -> StatusView(c.error.message, actionLabel = "重试", onAction = vm::loadComments)
                            is Load.Ready -> if (c.value.isEmpty()) {
                                StatusView("暂时还没有评论，快来抢沙发")
                            } else {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                                    items(c.value.indices.toList(), key = { i -> "${c.value[i].id}:$i" }) { i ->
                                        val cm = c.value[i]
                                        DouyinCommentItemRow(
                                            cm = DouyinComment(
                                                id = cm.id,
                                                author = cm.author,
                                                avatar = cm.avatar,
                                                text = cm.text,
                                                timeText = cm.timeText,
                                                likeCount = cm.likeCount,
                                                replyCount = cm.replyCount,
                                            ),
                                            emojis = emptyMap(),
                                            onAvatarClick = {},
                                            onReply = { replyTarget = cm.id to cm.author },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                CupertinoHairline()
                var showEmojiPicker by remember { mutableStateOf(false) }
                replyTarget?.let { (_, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("回复 @$name", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFE2C55))
                        Text("取消", style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint, modifier = Modifier.clickable { replyTarget = null })
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = commentInput,
                        onValueChange = { commentInput = it.take(200) },
                        placeholder = {
                            Text(
                                replyTarget?.let { "回复 @${it.second}…" } ?: "善语结善缘，恶言伤人心",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.weight(1f),
                    )
                    if (s.source == Mode.DOUYIN) {
                        IconButton(onClick = { showEmojiPicker = !showEmojiPicker }) {
                            Icon(
                                Icons.Outlined.SentimentSatisfied,
                                contentDescription = "表情",
                                tint = if (showEmojiPicker) Color(0xFFFE2C55) else VersaColors.textDim,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (s.source == Mode.DOUYIN) {
                                vm.postDouyinComment(s.id, commentInput, replyTarget?.first.orEmpty()) {
                                    commentInput = ""
                                    replyTarget = null
                                    showEmojiPicker = false
                                }
                            } else {
                                vm.showToast("当前平台暂不支持发评论")
                            }
                        },
                        enabled = commentInput.isNotBlank() && !vm.commentPosting,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFE2C55), contentColor = Color.White),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(if (vm.commentPosting) "发送中" else "发送", fontWeight = FontWeight.Bold)
                    }
                }
                if (showEmojiPicker && s.source == Mode.DOUYIN) {
                    DouyinEmojiPickerGrid(
                        emojis = vm.douyinEmojis,
                        onPick = { token -> if (commentInput.length + token.length <= 200) commentInput += token },
                    )
                }
            }

            ShortSheet.RELATED -> {
                Text("相关作品", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    when (val r = vm.relatedWorks) {
                        null, Load.Loading -> LoadingView("正在查找相关剧集…")
                        is Load.Failed -> StatusView(r.error.message, actionLabel = "重试", onAction = { vm.loadRelatedWorks(force = true) })
                        is Load.Ready -> if (r.value.isEmpty()) {
                            StatusView("暂无相关作品")
                        } else {
                            LazyRow(contentPadding = PaddingValues(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(r.value, key = { "${it.source.id}:${it.id}" }) { rel ->
                                    MediaPosterCard(rel, Aspect.PORTRAIT, width = 114.dp, onClick = { vm.playRelatedCard(rel); onDismiss() })
                                }
                            }
                        }
                    }
                }
            }

            // In-player Settings sheet: Quality + Speed + Danmaku & Subtitle settings
            ShortSheet.OPTIONS -> {
                val st = vm.settings
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("播放设置", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = VersaColors.text)
                    if (s.qualities.isNotEmpty()) {
                        Text("画质清晰度", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(s.qualities, key = { it.id }) { q ->
                                FilterChip(selected = q.active, onClick = { vm.switchQuality(q.id); onDismiss() }, label = { Text(q.label) })
                            }
                        }
                    }
                    Text("播放倍速", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PlaybackController.SPEEDS) { sp ->
                            FilterChip(selected = pb.speed == sp, onClick = { pb.setPlaybackSpeed(sp) }, label = { Text("${sp}×") })
                        }
                    }
                    CupertinoHairline()
                    Text("弹幕与字幕", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("开启弹幕", style = MaterialTheme.typography.bodyMedium, color = VersaColors.text)
                        Switch(
                            checked = st.danmakuEnabled,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(danmakuEnabled = enabled) } },
                        )
                    }
                    if (st.danmakuEnabled) {
                        SnapOpacitySlider(
                            label = "弹幕透明度",
                            value = st.danmakuOpacity,
                            onValueChange = { v -> vm.updateSettings { it.copy(danmakuOpacity = v) } },
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("弹幕字号", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                            listOf(0.85f to "小", 1.0f to "标准", 1.25f to "大").forEach { (v, lbl) ->
                                FilterChip(
                                    selected = kotlin.math.abs(st.danmakuFontScale - v) < 0.08f,
                                    onClick = { vm.updateSettings { it.copy(danmakuFontScale = v) } },
                                    label = { Text(lbl) },
                                )
                            }
                        }
                        Text("弹幕显示区域", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(0.25f to "1/4 屏", 0.50f to "半屏", 0.75f to "3/4 屏", 1.0f to "全屏")) { (area, lbl) ->
                                FilterChip(
                                    selected = kotlin.math.abs(st.danmakuArea - area) < 0.06f,
                                    onClick = { vm.updateSettings { it.copy(danmakuArea = area) } },
                                    label = { Text(lbl) },
                                )
                            }
                        }
                        Text("弹幕显示行数", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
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
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("开启字幕", style = MaterialTheme.typography.bodyMedium, color = VersaColors.text)
                        Switch(
                            checked = st.subtitlesEnabled,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(subtitlesEnabled = enabled) } },
                        )
                    }
                    if (st.subtitlesEnabled) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("字幕字号", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                            listOf(0.85f to "小", 1.0f to "标准", 1.25f to "大").forEach { (v, lbl) ->
                                FilterChip(
                                    selected = kotlin.math.abs(st.subtitleFontScale - v) < 0.08f,
                                    onClick = { vm.updateSettings { it.copy(subtitleFontScale = v) } },
                                    label = { Text(lbl) },
                                )
                            }
                        }
                    }
                }
            }

            // Native Douyin Share Sheet: Row 1 = In-Douyin Friends & Groups, Row 2 = Native Action Circles
            ShortSheet.SHARE -> {
                val shareUrl = card?.extra?.get("shareUrl")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: when (s.source) {
                        Mode.DOUYIN -> "https://www.douyin.com/video/${s.id}"
                        Mode.TIKTOK -> "https://www.tiktok.com/video/${s.id}"
                        else -> s.streamUrl
                    }
                val shareText = buildString {
                    if (s.title.isNotBlank()) append(s.title).append("\n")
                    append(shareUrl)
                }
                Text("分享给朋友", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = VersaColors.text)

                // Row 1: Real Douyin Friends & Group Chats
                if (s.source == Mode.DOUYIN) {
                    when (val fl = vm.douyinShareFriends) {
                        Load.Loading -> Text("正在加载抖音好友与群组…", style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                        is Load.Ready -> if (fl.value.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(vertical = 4.dp),
                            ) {
                                items(fl.value, key = { "${it.group}:${it.id}" }) { friend ->
                                    Column(
                                        modifier = Modifier
                                            .width(62.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                vm.sendDouyinShare(s.id, friend)
                                                onDismiss()
                                            }
                                            .padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(Modifier.size(52.dp)) {
                                            Box(
                                                Modifier
                                                    .size(52.dp)
                                                    .clip(CircleShape)
                                                    .background(VersaColors.surfaceHigh),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (friend.avatar.isNotEmpty()) {
                                                    CoverImage(friend.avatar, Modifier.fillMaxSize())
                                                } else {
                                                    Text(friend.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = VersaColors.text, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (friend.group) {
                                                Box(
                                                    Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .background(Color(0xFFFE2C55), RoundedCornerShape(6.dp))
                                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                                ) {
                                                    Text("群", fontSize = 8.sp, lineHeight = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                        Text(
                                            friend.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = VersaColors.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            CupertinoHairline()
                        }
                        else -> if (!vm.isSignedIn(Mode.DOUYIN)) {
                            Text("登录抖音后可直接转发给抖音好友与群组", style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint)
                        }
                    }
                }

                // Row 2: Native Douyin rounded action circles (scrollable so all actions fit cleanly!)
                LazyRow(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item {
                        ShareActionTile(
                            icon = Icons.Outlined.Send,
                            label = "微信/QQ等",
                            tint = Color(0xFF07C160),
                        ) {
                            runCatching {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, s.title)
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "分享视频到…"))
                            }
                            onDismiss()
                        }
                    }
                    item {
                        ShareActionTile(
                            icon = Icons.Outlined.ContentCopy,
                            label = "复制链接",
                            tint = Color(0xFF2563EB),
                        ) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Video Link", shareUrl))
                            vm.showToast("已复制视频链接")
                            onDismiss()
                        }
                    }
                    item {
                        ShareActionTile(
                            icon = Icons.Outlined.Download,
                            label = if (vm.videoDownloading) "下载中…" else "保存本地",
                            tint = Color(0xFFFE2C55),
                        ) {
                            vm.downloadCurrentVideo()
                            onDismiss()
                        }
                    }
                    item {
                        ShareActionTile(
                            icon = Icons.Rounded.Cast,
                            label = "投屏电视",
                            tint = Color(0xFFFF9500),
                        ) {
                            onDismiss()
                            if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = false)
                        }
                    }
                    if (s.source == Mode.DOUYIN) {
                        item {
                            ShareActionTile(
                                icon = Icons.Outlined.WatchLater,
                                label = "稍后再看",
                                tint = Color(0xFF5856D6),
                            ) {
                                vm.markDouyinWatchLater(s.id, true)
                                onDismiss()
                            }
                        }
                        item {
                            ShareActionTile(
                                icon = Icons.Outlined.ThumbDownOffAlt,
                                label = "不感兴趣",
                                tint = VersaColors.textDim,
                            ) {
                                onDismiss()
                                vm.markDouyinNotInterested(s.id)
                            }
                        }
                    }
                }
            }

            // Collection Folders Picker Sheet:
            // - On Douyin: displays the user's REAL Douyin cloud collection folders (with real covers & cloud creation/save)!
            // - On other platforms: uses local collection folders.
            ShortSheet.COLLECT_FOLDERS -> {
                var newFolderName by remember { mutableStateOf("") }
                if (s.source == Mode.DOUYIN) {
                    Text("收藏到抖音收藏夹", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = VersaColors.text)
                    if (!vm.isSignedIn(Mode.DOUYIN)) {
                        StatusView(
                            message = "登录抖音账号后可同步真实云端收藏夹",
                            actionLabel = "立即登录",
                            onAction = { onDismiss(); vm.startLogin(Mode.DOUYIN) },
                        )
                    } else {
                        Box(Modifier.fillMaxWidth().height(240.dp)) {
                            when (val fl = vm.douyinFolders) {
                                null, Load.Loading -> LoadingView("正在同步抖音收藏夹…")
                                is Load.Failed -> StatusView(fl.error.message, actionLabel = "重试", onAction = { vm.loadDouyinFolders(force = true) })
                                is Load.Ready -> if (fl.value.isEmpty()) {
                                    StatusView("暂无自定义收藏夹，可在下方新建或直接默认收藏")
                                } else {
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(fl.value, key = { it.id }) { folder ->
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(VersaColors.surfaceCard)
                                                    .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(12.dp))
                                                    .clickable {
                                                        vm.putVideoInDouyinFolder(s.id, folder) { onDismiss() }
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                Box(
                                                    Modifier
                                                        .size(44.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(VersaColors.surfaceHigh),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    if (folder.cover.isNotEmpty()) {
                                                        CoverImage(folder.cover, Modifier.fillMaxSize())
                                                    } else {
                                                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = VersaColors.textDim)
                                                    }
                                                }
                                                Text(
                                                    folder.name,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = VersaColors.text,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text("加入 ›", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFE2C55))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = newFolderName,
                                onValueChange = { newFolderName = it.take(20) },
                                placeholder = { Text("新建抖音收藏夹…") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    if (newFolderName.isNotBlank()) {
                                        vm.createDouyinFolder(newFolderName) { newFolderName = "" }
                                    }
                                },
                                enabled = newFolderName.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFE2C55), contentColor = Color.White),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(52.dp),
                            ) {
                                Text("新建")
                            }
                        }
                    }
                } else {
                    val targetCard = card ?: MediaCard(
                        source = s.source,
                        id = s.id,
                        title = s.title,
                        author = s.author,
                        cover = s.cover,
                        durationSec = s.durationSec,
                        isVertical = s.isVertical,
                    )
                    Text("选择收藏夹", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = VersaColors.text)
                    LazyColumn(Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(vm.collectionFolders, key = { it.id }) { folder ->
                            val saved = vm.isCardInFolder(folder.id, targetCard)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(VersaColors.surfaceCard)
                                    .border(0.5.dp, if (saved) accent else VersaColors.glassBorder, RoundedCornerShape(12.dp))
                                    .clickable { vm.toggleCardInFolder(folder.id, targetCard) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Outlined.Folder, contentDescription = null, tint = if (saved) accent else VersaColors.textDim)
                                Column(Modifier.weight(1f)) {
                                    Text(folder.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = VersaColors.text)
                                    Text("${folder.items.size} 个作品", style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim)
                                }
                                if (saved) {
                                    Icon(Icons.Filled.Check, contentDescription = "已收藏", tint = accent)
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = newFolderName,
                            onValueChange = { newFolderName = it.take(20) },
                            placeholder = { Text("新建收藏夹名称…") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                if (newFolderName.isNotBlank()) {
                                    vm.createCollectionFolder(newFolderName)
                                    newFolderName = ""
                                }
                            },
                            enabled = newFolderName.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(52.dp),
                        ) {
                            Text("新建")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(26.dp))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = VersaColors.text)
    }
}

/**
 * Renders one Douyin comment with real inline official `[表情]` images, author badge,
 * working like toggle, attached sticker/photo full-screen preview, and expandable 2nd-level replies.
 */
@Composable
private fun DouyinCommentItemRow(
    cm: DouyinComment,
    emojis: Map<String, String>,
    videoAuthorSecUid: String = "",
    repliesLoad: Load<List<DouyinComment>>? = null,
    onAvatarClick: () -> Unit,
    onReply: () -> Unit,
    onLike: () -> Unit = {},
    onExpandReplies: () -> Unit = {},
    onReplyItemLike: (DouyinComment) -> Unit = {},
    onReplyItemClick: (DouyinComment) -> Unit = {},
    onImageClick: (String) -> Unit = {},
) {
    val isCreator = videoAuthorSecUid.isNotEmpty() && cm.authorId == videoAuthorSecUid
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onReply),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(VersaColors.surfaceHigh)
                    .clickable(onClick = onAvatarClick),
                contentAlignment = Alignment.Center,
            ) {
                if (cm.avatar.isNotEmpty()) {
                    CoverImage(cm.avatar, Modifier.fillMaxSize())
                } else {
                    Text(cm.author.take(1).uppercase(), style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim, fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        cm.author.ifBlank { "抖音用户" },
                        style = MaterialTheme.typography.labelMedium,
                        color = VersaColors.textDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isCreator) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFFFE2C55))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text("作者", fontSize = 9.sp, lineHeight = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (cm.text.isNotEmpty()) {
                    DouyinRichText(
                        text = cm.text,
                        emojis = emojis,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                        color = VersaColors.text,
                    )
                }
                // Comment stickers / image attachments (tap to open full-screen preview!)
                if (cm.pics.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(cm.pics) { picUrl ->
                            Box(
                                Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(VersaColors.surfaceHigh)
                                    .clickable { onImageClick(picUrl) },
                            ) {
                                CoverImage(picUrl, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (cm.timeText.isNotEmpty()) {
                        Text(cm.timeText, style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint)
                    }
                    Text("回复", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium), color = VersaColors.textDim)
                }
                if (cm.replyCount > 0 && repliesLoad == null) {
                    Text(
                        "── 展开 ${formatCount(cm.replyCount)} 条回复 ›",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = VersaColors.textDim,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onExpandReplies)
                            .padding(vertical = 2.dp),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onLike)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    if (cm.liked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = "点赞评论",
                    tint = if (cm.liked) Color(0xFFFE2C55) else VersaColors.textFaint,
                    modifier = Modifier.size(18.dp),
                )
                if (cm.likeCount > 0) {
                    Text(
                        formatCount(cm.likeCount),
                        fontSize = 10.sp,
                        color = if (cm.liked) Color(0xFFFE2C55) else VersaColors.textFaint,
                    )
                }
            }
        }

        // Expanded 2nd-level nested replies
        when (repliesLoad) {
            Load.Loading -> Text(
                "正在展开回复…",
                style = MaterialTheme.typography.labelSmall,
                color = VersaColors.textFaint,
                modifier = Modifier.padding(start = 44.dp),
            )
            is Load.Failed -> Text(
                "展开失败：${repliesLoad.error.message.ifBlank { "请稍后重试" }}（点此重试）",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFFE2C55),
                modifier = Modifier.padding(start = 44.dp).clickable(onClick = onExpandReplies),
            )
            is Load.Ready -> Column(
                Modifier.padding(start = 44.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                repliesLoad.value.forEach { sub ->
                    val subIsCreator = videoAuthorSecUid.isNotEmpty() && sub.authorId == videoAuthorSecUid
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onReplyItemClick(sub) },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(VersaColors.surfaceHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (sub.avatar.isNotEmpty()) CoverImage(sub.avatar, Modifier.fillMaxSize())
                            else Text(sub.author.take(1).uppercase(), fontSize = 10.sp, color = VersaColors.textDim)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    if (sub.replyTo.isNotEmpty()) "${sub.author} ▸ ${sub.replyTo}" else sub.author.ifBlank { "抖音用户" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VersaColors.textDim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (subIsCreator) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFFFE2C55))
                                            .padding(horizontal = 4.dp, vertical = 0.5.dp),
                                    ) {
                                        Text("作者", fontSize = 8.sp, lineHeight = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            if (sub.text.isNotEmpty()) {
                                DouyinRichText(
                                    text = sub.text,
                                    emojis = emojis,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                    color = VersaColors.text,
                                )
                            }
                            if (sub.pics.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(sub.pics) { u ->
                                        Box(
                                            Modifier
                                                .size(72.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(VersaColors.surfaceHigh)
                                                .clickable { onImageClick(u) },
                                        ) {
                                            CoverImage(u, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        }
                                    }
                                }
                            }
                            if (sub.timeText.isNotEmpty()) {
                                Text(sub.timeText, fontSize = 10.sp, color = VersaColors.textFaint)
                            }
                        }
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onReplyItemLike(sub) }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                if (sub.liked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "点赞回复",
                                tint = if (sub.liked) Color(0xFFFE2C55) else VersaColors.textFaint,
                                modifier = Modifier.size(15.dp),
                            )
                            if (sub.likeCount > 0) {
                                Text(formatCount(sub.likeCount), fontSize = 9.sp, color = if (sub.liked) Color(0xFFFE2C55) else VersaColors.textFaint)
                            }
                        }
                    }
                }
            }
            null -> Unit
        }
    }
}

/**
 * Continuous 0–100% opacity slider with subtle magnetic snapping at 25% / 50% / 75%
 * and clickable node labels underneath for instant jumps.
 */
@Composable
private fun SnapOpacitySlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    val accent = LocalAccent.current
    val pct = (value.coerceIn(0f, 1f) * 100f).toInt()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
            Text("$pct%", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = accent)
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = { raw ->
                val snapped = when {
                    kotlin.math.abs(raw - 0.25f) <= 0.025f -> 0.25f
                    kotlin.math.abs(raw - 0.50f) <= 0.025f -> 0.50f
                    kotlin.math.abs(raw - 0.75f) <= 0.025f -> 0.75f
                    else -> raw
                }
                onValueChange(snapped)
            },
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = VersaColors.surfaceHigh,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(0f to "0%", 0.25f to "25%", 0.5f to "50%", 0.75f to "75%", 1f to "100%").forEach { (node, text) ->
                val near = kotlin.math.abs(value - node) <= 0.03f
                Text(
                    text = text,
                    fontSize = 11.sp,
                    fontWeight = if (near) FontWeight.Bold else FontWeight.Normal,
                    color = if (near) accent else VersaColors.textFaint,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onValueChange(node) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** Native Douyin double-tap floating crimson heart burst animation at tap coordinates. */
@Composable
private fun DouyinHeartBurstOverlay(
    burstId: Long,
    center: Offset,
    onFinished: () -> Unit,
) {
    val scale = remember(burstId) { Animatable(0.55f) }
    val alpha = remember(burstId) { Animatable(1f) }
    val rise = remember(burstId) { Animatable(0f) }
    val tilt = remember(burstId) { if (burstId % 2L == 0L) -14f else 14f }

    LaunchedEffect(burstId) {
        launch { scale.animateTo(1.25f, spring(dampingRatio = 0.55f, stiffness = 500f)) }
        launch {
            kotlinx.coroutines.delay(220)
            rise.animateTo(-72f, tween(340, easing = FastOutSlowInEasing))
        }
        launch {
            kotlinx.coroutines.delay(220)
            alpha.animateTo(0f, tween(340))
            onFinished()
        }
    }

    val halfPx = with(LocalDensity.current) { 46.dp.toPx() }
    Icon(
        imageVector = Icons.Rounded.Favorite,
        contentDescription = null,
        tint = Color(0xFFFE2C55),
        modifier = Modifier
            .size(92.dp)
            .graphicsLayer {
                translationX = center.x - halfPx
                translationY = center.y - halfPx + rise.value
                scaleX = scale.value
                scaleY = scale.value
                rotationZ = tilt
                this.alpha = alpha.value
            },
    )
}
