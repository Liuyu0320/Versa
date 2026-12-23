package com.versa.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import com.versa.mobile.ui.theme.accentOf

/**
 * Redesigned History screen:
 * - Top: All-platform recent history horizontal carousel + "查看全部 ›" full list view.
 * - Bottom: Per-platform grouped history cards, collapsed by default (tap to expand).
 */
@Composable
fun HistoryScreen(vm: MobileViewModel) {
    var confirmClear by remember { mutableStateOf(false) }
    var showAllHistory by remember { mutableStateOf(false) }
    var expandedModes by remember { mutableStateOf(setOf<Mode>()) }

    val historyList = vm.history.valueOrNull.orEmpty()

    if (showAllHistory) {
        AllHistoryFullListView(
            vm = vm,
            items = historyList,
            onBack = { showAllHistory = false },
            onRequestClear = { confirmClear = true },
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            // Header
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(VersaColors.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PlatformSwitchCornerChip(vm)
                Text("观看历史", style = MaterialTheme.typography.titleLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
                if (historyList.isNotEmpty()) {
                    Text(
                        "清空",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VersaColors.textDim,
                        modifier = Modifier.clickable { confirmClear = true }.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            CupertinoHairline()

            when (val h = vm.history) {
                Load.Loading -> LoadingView()
                is Load.Failed -> ErrorView(vm, h.error, retry = vm::refreshHistory)
                is Load.Ready -> if (h.value.isEmpty()) {
                    StatusView("还没有观看、听书或阅读记录")
                } else {
                    val grouped = remember(h.value) {
                        h.value.groupBy { it.source }.entries.toList()
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Top Section: All-platform horizontal recent carousel + "查看更多"
                        item("all-recent-header") {
                            SectionHeader(
                                title = "全部平台 · 最近观看 (${h.value.size})",
                                trailing = {
                                    Text(
                                        "查看更多 ›",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = LocalAccent.current,
                                        modifier = Modifier
                                            .clickable { showAllHistory = true }
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                },
                            )
                        }
                        item("all-recent-carousel") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                itemsIndexed(h.value.take(16), key = { i, c -> "top:${c.source.id}:${c.id}:$i" }) { _, card ->
                                    HistoryCarouselCard(
                                        card = card,
                                        platformLabel = vm.modeInfo(card.source).label,
                                        accent = accentOf(card.source, vm.modeInfo(card.source)),
                                        onClick = { vm.openCard(card) },
                                    )
                                }
                            }
                        }

                        // Bottom Section: Per-platform collapsible groups (collapsed by default!)
                        item("by-platform-header") {
                            Spacer(Modifier.height(4.dp))
                            SectionHeader("按平台分类")
                        }

                        grouped.forEach { (platformMode, cards) ->
                            val info = vm.modeInfo(platformMode)
                            val pAccent = accentOf(platformMode, info)
                            val expanded = platformMode in expandedModes
                            item("group:${platformMode.id}") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = VersaColors.surfaceCard,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp)
                                        .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(14.dp)),
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    expandedModes = if (expanded) expandedModes - platformMode else expandedModes + platformMode
                                                }
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Image(
                                                painterResource(platformMode.icon),
                                                contentDescription = info.label,
                                                modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
                                            )
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(info.label, style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                                                    Surface(shape = RoundedCornerShape(8.dp), color = pAccent.copy(alpha = 0.16f)) {
                                                        Text(
                                                            "${cards.size} 条",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = pAccent,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                                                        )
                                                    }
                                                }
                                                Text(
                                                    "最近：${cards.first().title.ifBlank { "未命名" }}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = VersaColors.textDim,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Icon(
                                                if (expanded) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowRight,
                                                contentDescription = if (expanded) "收起" else "展开",
                                                tint = VersaColors.textFaint,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        AnimatedVisibility(visible = expanded) {
                                            Column(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                CupertinoHairline()
                                                cards.forEach { card ->
                                                    HistoryRowCard(
                                                        card = card,
                                                        platformLabel = info.label,
                                                        accent = pAccent,
                                                        showPlatformBadge = false,
                                                        onClick = { vm.openCard(card) },
                                                        onDelete = { vm.deleteHistory(card) },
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
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = VersaColors.surfaceCard,
            title = { Text("清空全部记录？", color = VersaColors.text) },
            text = { Text("将清除本机所有平台的观看、听书与阅读历史。", color = VersaColors.textDim) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; showAllHistory = false; vm.clearAllHistory() }) {
                    Text("清空", color = VersaColors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消", color = VersaColors.textDim) }
            },
        )
    }
}

@Composable
private fun AllHistoryFullListView(
    vm: MobileViewModel,
    items: List<MediaCard>,
    onBack: () -> Unit,
    onRequestClear: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(VersaColors.surface)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = VersaColors.text)
            }
            Text("全部历史记录 (${items.size})", style = MaterialTheme.typography.titleLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
            if (items.isNotEmpty()) {
                TextButton(onClick = onRequestClear) { Text("清空", color = VersaColors.danger) }
            }
        }
        CupertinoHairline()
        if (items.isEmpty()) {
            StatusView("暂无历史记录")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(items, key = { i, c -> "all:${c.source.id}:${c.id}:$i" }) { _, card ->
                    HistoryRowCard(
                        card = card,
                        platformLabel = vm.modeInfo(card.source).label,
                        accent = accentOf(card.source, vm.modeInfo(card.source)),
                        showPlatformBadge = true,
                        onClick = { vm.openCard(card) },
                        onDelete = { vm.deleteHistory(card) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryCarouselCard(
    card: MediaCard,
    platformLabel: String,
    accent: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        color = VersaColors.surfaceCard,
        modifier = Modifier
            .width(156.dp)
            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(11.dp)),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).background(VersaColors.surfaceHigh)) {
                CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(Color(0xC4000000), RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp),
                ) {
                    Text(platformLabel, style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.SemiBold)
                }
                if (card.progressSec > 0 && card.durationSec > 0) {
                    val frac = (card.progressSec.toFloat() / card.durationSec).coerceIn(0f, 1f)
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.5.dp).background(Color(0x66000000))) {
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(accent))
                    }
                }
            }
            Column(Modifier.padding(horizontal = 8.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    card.title.ifBlank { "未命名" },
                    style = MaterialTheme.typography.titleSmall,
                    color = VersaColors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    historyProgressLabel(card).ifEmpty { platformLabel },
                    style = MaterialTheme.typography.labelSmall,
                    color = VersaColors.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HistoryRowCard(
    card: MediaCard,
    platformLabel: String,
    accent: Color,
    showPlatformBadge: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = VersaColors.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .width(114.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp)),
            ) {
                CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
                if (showPlatformBadge) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                            .background(Color(0xC4000000), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(platformLabel, style = MaterialTheme.typography.labelSmall, color = accent)
                    }
                }
                if (card.progressSec > 0 && card.durationSec > 0) {
                    val frac = (card.progressSec.toFloat() / card.durationSec).coerceIn(0f, 1f)
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.5.dp).background(Color(0x66000000))) {
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(accent))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    card.title.ifBlank { "未命名" },
                    style = MaterialTheme.typography.titleSmall,
                    color = VersaColors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val progressText = historyProgressLabel(card)
                if (progressText.isNotEmpty()) {
                    Text(progressText, style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Close, contentDescription = "删除记录", tint = VersaColors.textFaint, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun historyProgressLabel(card: MediaCard): String = when {
    card.source == Mode.FANQIE -> card.subtitle.ifBlank { if (card.episode > 0) "读到第 ${card.episode} 章" else "继续阅读" }
    card.source == Mode.XIMALAYA && card.progressSec > 0 ->
        "听到 ${formatTime(card.progressSec.toLong())}" + if (card.episode > 0) " · 第 ${card.episode} 集" else ""
    card.progressSec > 0 ->
        "看到 ${formatTime(card.progressSec.toLong())}" + if (card.episode > 0) " · 第 ${card.episode} 集" else ""
    else -> card.author.ifBlank { card.subtitle }
}
