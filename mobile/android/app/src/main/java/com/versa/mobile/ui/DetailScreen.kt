package com.versa.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Aspect
import com.versa.mobile.core.Detail
import com.versa.mobile.core.InteractAction
import com.versa.mobile.core.Mode
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors

const val EPISODES_PER_GROUP = 30

@Composable
fun DetailScreen(vm: MobileViewModel) {
    val ui = vm.detail ?: return
    val det = ui.load.valueOrNull
    val card = det?.card ?: ui.card
    var descExpanded by remember(card.id) { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(VersaColors.ground)) {
        // Soft blurred backdrop at top
        CoverImage(
            LocalCoverUrl.current(card),
            Modifier.fillMaxWidth().height(300.dp).blur(32.dp),
            alpha = 0.35f,
        )
        Box(
            Modifier.fillMaxWidth().height(340.dp).background(
                Brush.verticalGradient(listOf(Color(0x44000000), Color(0xCC000000), VersaColors.ground)),
            ),
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            contentPadding = PaddingValues(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item("topbar") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CupertinoCircleButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        onClick = vm::popOverlay,
                        containerColor = Color(0x881C1C1E),
                    )
                    Text(
                        vm.modeInfo(card.source).label,
                        style = MaterialTheme.typography.titleSmall,
                        color = VersaColors.textDim,
                    )
                }
            }

            item("header") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val coverAspect = if (card.aspect == Aspect.LANDSCAPE) 4f / 3f else 3f / 4f
                    CoverImage(
                        LocalCoverUrl.current(card),
                        Modifier.width(114.dp).aspectRatio(coverAspect).clip(RoundedCornerShape(12.dp)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            card.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = VersaColors.text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = listOfNotNull(
                            card.author.takeIf { it.isNotEmpty() },
                            card.score.takeIf { it.isNotEmpty() }?.let { "★ $it" },
                            det?.year?.takeIf { it.isNotEmpty() },
                            det?.area?.takeIf { it.isNotEmpty() },
                            card.badge.takeIf { it.isNotEmpty() },
                        )
                        if (meta.isNotEmpty()) {
                            Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                        }
                        if (!det?.tags.isNullOrEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(det!!.tags.take(5)) { tag ->
                                    Surface(shape = RoundedCornerShape(8.dp), color = VersaColors.surfaceHigh) {
                                        Text(tag, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                    }
                                }
                            }
                        }
                        if (!det?.actors.isNullOrEmpty()) {
                            val roleLabel = if (card.source == Mode.XIMALAYA) "主播：" else "主演："
                            Text(
                                roleLabel + det!!.actors.take(5).joinToString(" / "),
                                style = MaterialTheme.typography.bodySmall,
                                color = VersaColors.textFaint,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (det != null && det.description.isNotEmpty()) {
                item("desc") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(VersaColors.surfaceCard)
                            .clickable { descExpanded = !descExpanded }
                            .padding(12.dp),
                    ) {
                        Text(
                            det.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = VersaColors.textDim,
                            maxLines = if (descExpanded) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (descExpanded) "收起简介" else "展开简介",
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalAccent.current,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            when (val load = ui.load) {
                Load.Loading -> item("loading") { Box(Modifier.fillMaxWidth().height(160.dp)) { LoadingView("加载详情…") } }
                is Load.Failed -> item("error") { Box(Modifier.fillMaxWidth().height(180.dp)) { ErrorView(vm, load.error) { vm.openDetail(ui.card) } } }
                is Load.Ready -> detailBody(vm, ui, load.value)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.detailBody(vm: MobileViewModel, ui: DetailUi, det: Detail) {
    val route = det.routes.firstOrNull { it.id == ui.routeId } ?: det.routes.firstOrNull()
    val episodes = route?.episodes.orEmpty()
    val resumeEp = episodes.firstOrNull { it.index == det.resumeEpisodeIndex }
    val source = (det.card ?: ui.card).source
    val book = source == Mode.FANQIE
    val audio = source == Mode.XIMALAYA
    val canResume = resumeEp != null && if (book) det.resumeRouteId.isNotEmpty() else det.resumePositionSec > 0

    item("actions") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { vm.playFromDetail(resumeEp?.index ?: episodes.firstOrNull()?.index ?: 0, resume = canResume) },
                colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        book && canResume -> "继续阅读 · ${resumeEp.title}"
                        book -> "开始阅读"
                        canResume -> "继续播放 · ${resumeEp.title.ifEmpty { "第${resumeEp.index + 1}集" }} (${formatTime(det.resumePositionSec.toLong())})"
                        audio && resumeEp != null && det.resumeEpisodeIndex > 0 -> "播放 · ${resumeEp.title.ifEmpty { "第${resumeEp.index + 1}集" }}"
                        else -> "立即播放"
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canResume) {
                    OutlinedButton(
                        onClick = { vm.playFromDetail(episodes.firstOrNull()?.index ?: 0, resume = false) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text(if (book) "从头读" else "从头播", maxLines = 1) }
                }
                if (!book) {
                    OutlinedButton(
                        onClick = {
                            vm.playFromDetail(resumeEp?.index ?: episodes.firstOrNull()?.index ?: 0, resume = canResume)
                            vm.openCastPicker(fromReader = false)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Cast, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("投屏", maxLines = 1)
                    }
                }
                val localFavMode = isLoginFreeMode(source)
                val detailCard = det.card ?: ui.card
                val localFavorited = localFavMode && vm.isLocalFavorite(source, detailCard.id)
                if (det.canCollect || localFavMode) {
                    val collected = if (localFavMode) localFavorited else det.collected
                    val label = when {
                        localFavMode -> if (collected) "已收藏" else "本地收藏"
                        book -> if (collected) "已在书架" else "加入书架"
                        audio -> if (collected) "已订阅" else "订阅"
                        else -> if (collected) "已收藏" else "收藏"
                    }
                    OutlinedButton(
                        onClick = {
                            if (localFavMode) vm.toggleLocalFavorite(detailCard)
                            else vm.toggleDetailAction(InteractAction.COLLECT)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            if (collected) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = null,
                            tint = if (collected) LocalAccent.current else VersaColors.text,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(label, maxLines = 1)
                    }
                }
                if (det.canFollow) {
                    val followText = if (source == Mode.LIVE) {
                        if (det.followed) "已关注" else "关注主播"
                    } else {
                        if (det.followed) "已追剧" else "追剧"
                    }
                    OutlinedButton(
                        onClick = { vm.toggleDetailAction(InteractAction.FOLLOW) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text(followText) }
                }
            }
        }
    }

    if (det.routes.size > 1) {
        item("routes") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader(if (audio) "选集区间" else "播放线路")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(det.routes, key = { it.id }) { r ->
                        FilterChip(
                            selected = r.id == route?.id,
                            onClick = { vm.selectRoute(r.id) },
                            label = { Text("${r.name.ifEmpty { r.id }} (${r.episodes.size})") },
                        )
                    }
                }
            }
        }
    }

    if (episodes.size > 1) {
        val groups = (episodes.size + EPISODES_PER_GROUP - 1) / EPISODES_PER_GROUP
        item("episodes") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(if (book) "目录 · 共 ${episodes.size} 章" else "选集 · 共 ${episodes.size} 集")
                if (groups > 1) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items((0 until groups).toList()) { g ->
                            val from = g * EPISODES_PER_GROUP + 1
                            val to = minOf(episodes.size, (g + 1) * EPISODES_PER_GROUP)
                            FilterChip(
                                selected = g == ui.group,
                                onClick = { vm.selectEpisodeGroup(g) },
                                label = { Text("$from-$to") },
                            )
                        }
                    }
                }
                val shown = episodes.drop(ui.group * EPISODES_PER_GROUP).take(EPISODES_PER_GROUP)
                val cols = if (book) 1 else 3
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    shown.chunked(cols).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { ep ->
                                val here = canResume && ep.index == det.resumeEpisodeIndex
                                Surface(
                                    onClick = { vm.playFromDetail(ep.index, resume = here) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (here) LocalAccent.current.copy(alpha = 0.25f) else VersaColors.surfaceCard,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = ep.title.ifEmpty { "第${ep.index + 1}集" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (here) LocalAccent.current else VersaColors.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    )
                                }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

    if (det.related.isNotEmpty()) {
        item("related") {
            Column {
                SectionHeader(if (source == Mode.HONGGUO) "相关作品" else "相关推荐")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(det.related, key = { "${it.source.id}:${it.id}" }) { c ->
                        val asp = if (c.aspect == Aspect.LANDSCAPE) Aspect.LANDSCAPE else Aspect.POSTER
                        MediaPosterCard(
                            card = c,
                            aspect = asp,
                            width = if (asp == Aspect.LANDSCAPE) 180.dp else 112.dp,
                            onClick = { vm.openDetail(c) },
                        )
                    }
                }
            }
        }
    }
}
