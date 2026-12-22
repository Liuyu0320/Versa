package com.versa.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import com.versa.mobile.ui.theme.VersaColors
import com.versa.mobile.ui.theme.accentOf

@Composable
fun HistoryScreen(vm: MobileViewModel) {
    var confirmClear by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        // Apple TV "Up Next" Large Title header
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text("继续观看", style = MaterialTheme.typography.displaySmall, color = VersaColors.text)
            if (!vm.history.valueOrNull.isNullOrEmpty()) {
                Text(
                    "清空",
                    style = MaterialTheme.typography.bodyMedium,
                    color = VersaColors.systemBlue,
                    modifier = Modifier.clickable { confirmClear = true }.padding(vertical = 6.dp, horizontal = 4.dp),
                )
            }
        }

        when (val h = vm.history) {
            Load.Loading -> LoadingView()
            is Load.Failed -> ErrorView(vm, h.error, retry = vm::refreshHistory)
            is Load.Ready -> if (h.value.isEmpty()) {
                StatusView("还没有观看、听书或阅读记录")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(h.value, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { _, card ->
                        HistoryRowCard(
                            card = card,
                            platformLabel = vm.modeInfo(card.source).label,
                            accent = accentOf(card.source, vm.modeInfo(card.source)),
                            onClick = { vm.openCard(card) },
                            onDelete = { vm.deleteHistory(card) },
                        )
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
                TextButton(onClick = { confirmClear = false; vm.clearAllHistory() }) {
                    Text("清空", color = VersaColors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消", color = VersaColors.systemBlue) }
            },
        )
    }
}

@Composable
private fun HistoryRowCard(
    card: MediaCard,
    platformLabel: String,
    accent: Color,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = VersaColors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .width(126.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(11.dp)),
            ) {
                CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(Color(0xC4000000), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                ) {
                    Text(platformLabel, style = MaterialTheme.typography.labelSmall, color = accent)
                }
                if (card.progressSec > 0 && card.durationSec > 0) {
                    val frac = (card.progressSec.toFloat() / card.durationSec).coerceIn(0f, 1f)
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66000000))) {
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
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
                val progressText = when {
                    card.source == Mode.FANQIE -> card.subtitle.ifBlank { if (card.episode > 0) "读到第 ${card.episode} 章" else "继续阅读" }
                    card.source == Mode.XIMALAYA && card.progressSec > 0 ->
                        "听到 ${formatTime(card.progressSec.toLong())}" + if (card.episode > 0) " · 第 ${card.episode} 集" else ""
                    card.progressSec > 0 ->
                        "看到 ${formatTime(card.progressSec.toLong())}" + if (card.episode > 0) " · 第 ${card.episode} 集" else ""
                    else -> card.author.ifBlank { card.subtitle }
                }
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
