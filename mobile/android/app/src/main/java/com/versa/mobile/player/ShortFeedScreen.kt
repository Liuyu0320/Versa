package com.versa.mobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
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
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Aspect
import com.versa.mobile.core.InteractAction
import com.versa.mobile.core.Mode
import com.versa.mobile.core.PlaySession
import com.versa.mobile.ui.BottomScrim
import com.versa.mobile.ui.CoverImage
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
import com.versa.mobile.ui.valueOrNull

private enum class ShortSheet { EPISODES, COMMENTS, RELATED, OPTIONS }

/**
 * Full-screen vertical short-video player (Douyin / TikTok / Hongguo) built for portrait phones:
 * edge-to-edge video, vertical swipe step, long-press 2× boost, right-side action rail, and bottom sheets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortFeedScreen(vm: MobileViewModel) {
    val pb = vm.playback
    val session = pb.session
    val card = vm.playbackQueue?.current
    val coverUrl = card?.let { LocalCoverUrl.current(it) } ?: session?.cover.orEmpty()

    var clean by rememberSaveable { mutableStateOf(false) }
    var captionExpanded by remember(session?.sessionId) { mutableStateOf(false) }
    var lock by rememberSaveable { mutableStateOf(TouchLock.OPEN) }
    var sheet by remember { mutableStateOf<ShortSheet?>(null) }

    val showHud = !vm.inPictureInPicture && !lock.locked && !clean

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val portrait = maxHeight >= maxWidth
        if (!portrait && !vm.settings.oledPureBlack && coverUrl.isNotEmpty()) {
            CoverImage(coverUrl, Modifier.matchParentSize().blur(48.dp), alpha = 0.3f)
        }
        val touchScale = if (portrait) touchShortVideoScale(maxWidth, maxHeight, pb.videoAspect) else VideoScale.FIT

        MobilePlayerSurface(pb, Modifier.matchParentSize(), scale = touchScale)

        // Cover before first frame renders (prevents black flash while switching)
        val waitingFirstFrame = pb.switching || session == null || !pb.renderedFirstFrame
        if (waitingFirstFrame && coverUrl.isNotEmpty()) {
            CoverImage(
                coverUrl,
                Modifier.matchParentSize(),
                contentScale = if (touchScale == VideoScale.ZOOM) ContentScale.Crop else ContentScale.Fit,
            )
        }

        DanmakuOverlay(
            pb = pb,
            settings = vm.settings,
            live = false,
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
                .padding(bottom = if (showHud) 128.dp else 28.dp),
        )

        // Touch gesture layer: vertical swipe step, tap pause/play, double-tap like, long-press 2×
        if (!vm.inPictureInPicture && !lock.locked) {
            Box(
                Modifier
                    .matchParentSize()
                    .verticalSwipeSteps(session?.sessionId) { step -> vm.shortStep(step) }
                    .pointerInput(pb, session?.sessionId) {
                        var boosted = false
                        detectTapGestures(
                            onTap = { pb.togglePlayPause() },
                            onDoubleTap = {
                                if (session?.actions?.canLike == true && !session.actions.liked) {
                                    vm.interact(InteractAction.LIKE)
                                } else {
                                    pb.togglePlayPause()
                                }
                            },
                            onLongPress = if (session != null) {
                                {
                                    boosted = true
                                    pb.boost(true)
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

        // Center pause/buffering/boost indicators
        if (pb.boosted) {
            GestureHudPill("2.0× 倍速播放中", Modifier.align(Alignment.TopCenter).padding(top = 78.dp))
        }
        if (waitingFirstFrame || pb.buffering) {
            CircularProgressIndicator(
                color = LocalAccent.current,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(36.dp),
            )
        } else if (!pb.isPlaying && session != null && !lock.locked) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color(0x77000000))
                    .clickable { pb.togglePlayPause() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = "继续播放", tint = Color.White, modifier = Modifier.size(38.dp))
            }
        }

        pb.error?.let { err ->
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xD9200C0C), modifier = Modifier.align(Alignment.Center).padding(24.dp)) {
                Text(err, style = MaterialTheme.typography.bodyMedium, color = VersaColors.danger, modifier = Modifier.padding(14.dp))
            }
        }

        // Top bar (minimal translucent overlay)
        if (!vm.inPictureInPicture && !lock.locked) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(TopScrim)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = vm::popOverlay) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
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
                        Icon(Icons.Outlined.Tune, contentDescription = "画质与倍速", tint = Color.White)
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

        // Right-side native Douyin / TikTok / Hongguo vertical interaction column
        if (showHud && session != null) {
            val actions = session.actions
            val authorName = session.author.ifBlank { card?.author.orEmpty() }
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.End))
                    .padding(end = 10.dp, bottom = 74.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Iconic Douyin/TikTok circular author avatar + red '+' follow badge
                if (authorName.isNotEmpty() && session.source != Mode.HONGGUO) {
                    Box(Modifier.size(width = 48.dp, height = 56.dp), contentAlignment = Alignment.TopCenter) {
                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(Color(0xCC222530))
                                .border(1.5.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                authorName.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (actions.canFollow && !actions.followed) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFE2C55))
                                    .clickable { vm.interact(InteractAction.FOLLOW) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "关注", tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
                if (actions.canLike) {
                    ShortActionIcon(
                        icon = if (actions.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        label = if (actions.likeCount > 0) formatCount(actions.likeCount) else "点赞",
                        tint = if (actions.liked) Color(0xFFFE2C55) else Color.White,
                    ) { vm.interact(InteractAction.LIKE) }
                }
                ShortActionIcon(
                    icon = Icons.AutoMirrored.Outlined.Comment,
                    label = if (actions.commentCount > 0) formatCount(actions.commentCount) else "评论",
                ) {
                    vm.loadComments()
                    sheet = ShortSheet.COMMENTS
                }
                if (actions.canCollect) {
                    ShortActionIcon(
                        icon = if (actions.collected) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        label = if (actions.collected) "已收藏" else "收藏",
                        tint = if (actions.collected) Color(0xFFFFD166) else Color.White,
                    ) { vm.interact(InteractAction.COLLECT) }
                }
                if (session.episodes.size > 1) {
                    ShortActionIcon(
                        icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
                        label = "选集",
                    ) { sheet = ShortSheet.EPISODES }
                }
                if (session.source == Mode.HONGGUO) {
                    ShortActionIcon(
                        icon = Icons.Outlined.MovieFilter,
                        label = "相关",
                    ) {
                        vm.loadRelatedWorks()
                        sheet = ShortSheet.RELATED
                    }
                }
                ShortActionIcon(
                    icon = if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                    label = if (vm.cast.active) "投屏中" else "投屏",
                    tint = if (vm.cast.active) LocalAccent.current else Color.White,
                ) {
                    if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = false)
                }
                // Classic Douyin / TikTok music vinyl disc badge at bottom of rail
                if (session.source == Mode.DOUYIN || session.source == Mode.TIKTOK) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0xCC18181C))
                            .border(5.dp, Color(0xFF2D2D34), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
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

        // Bottom caption + interactive scrub bar
        if (showHud) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(BottomScrim)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp, end = 72.dp, top = 24.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val author = session?.author.orEmpty().ifBlank { card?.author.orEmpty() }
                val title = session?.title.orEmpty().ifBlank { card?.title.orEmpty() }
                if (author.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("@$author", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                        if (session?.actions?.canFollow == true) {
                            Surface(
                                onClick = { vm.interact(InteractAction.FOLLOW) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (session.actions.followed) Color(0x55FFFFFF) else LocalAccent.current,
                            ) {
                                Text(
                                    if (session.actions.followed) "已关注" else "+ 关注",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                if (title.isNotEmpty()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xF0FFFFFF),
                        maxLines = if (captionExpanded) 8 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { captionExpanded = !captionExpanded },
                    )
                }
                if (session != null && session.episodes.size > 1) {
                    val curEp = session.episodes.firstOrNull { it.index == session.currentEpisodeIndex }
                    Surface(
                        onClick = { sheet = ShortSheet.EPISODES },
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0x66000000),
                    ) {
                        Text(
                            "${curEp?.title?.ifBlank { "第 ${session.currentEpisodeIndex + 1} 集" } ?: "选集"} / 共 ${session.episodes.size} 集 ›",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                if (session != null && pb.totalDurationMs > 0) {
                    TouchSeekBar(
                        positionMs = pb.currentPositionMs,
                        durationMs = pb.totalDurationMs,
                        onSeek = pb::seekTo,
                        showTimes = false,
                    )
                }
            }
        }

        if (!vm.inPictureInPicture) {
            TouchLockOverlay(lock, controlsShown = false) { lock = it }
        }
    }

    val activeSheet = sheet
    if (activeSheet != null && session != null) {
        ModalBottomSheet(onDismissRequest = { sheet = null }, containerColor = VersaColors.surface) {
            ShortSheetContent(vm, session, activeSheet, onDismiss = { sheet = null })
        }
    }
}

@Composable
private fun ShortActionIcon(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(4.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(30.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

@Composable
private fun ShortSheetContent(
    vm: MobileViewModel,
    s: PlaySession,
    kind: ShortSheet,
    onDismiss: () -> Unit,
) {
    val pb = vm.playback
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                    color = if (active) LocalAccent.current else VersaColors.surfaceCard,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(Modifier.padding(vertical = 11.dp, horizontal = 4.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            ep.title.ifBlank { "${ep.index + 1}" },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White,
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
            ShortSheet.COMMENTS -> {
                Text("评论区", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                Box(Modifier.fillMaxWidth().height(360.dp)) {
                    when (val c = vm.comments) {
                        null, Load.Loading -> LoadingView("正在加载评论…")
                        is Load.Failed -> StatusView(c.error.message, actionLabel = "重试", onAction = vm::loadComments)
                        is Load.Ready -> if (c.value.isEmpty()) {
                            StatusView("暂时还没有评论")
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(c.value, key = { it.id }) { cm ->
                                    Column(
                                        Modifier.fillMaxWidth().background(VersaColors.surfaceCard, RoundedCornerShape(12.dp)).padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(cm.author, style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                                            if (cm.timeText.isNotEmpty()) Text(cm.timeText, style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint)
                                        }
                                        Text(cm.text, style = MaterialTheme.typography.bodyMedium, color = VersaColors.text)
                                        if (cm.likeCount > 0) {
                                            Text("♥ ${formatCount(cm.likeCount)}", style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint)
                                        }
                                    }
                                }
                            }
                        }
                    }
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
            ShortSheet.OPTIONS -> {
                Text("播放选项", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                if (s.qualities.isNotEmpty()) {
                    Text("画质", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(s.qualities, key = { it.id }) { q ->
                            FilterChip(selected = q.active, onClick = { vm.switchQuality(q.id); onDismiss() }, label = { Text(q.label) })
                        }
                    }
                }
                Text("倍速", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlaybackController.SPEEDS) { sp ->
                        FilterChip(selected = pb.speed == sp, onClick = { pb.setPlaybackSpeed(sp); onDismiss() }, label = { Text("${sp}×") })
                    }
                }
            }
        }
    }
}
