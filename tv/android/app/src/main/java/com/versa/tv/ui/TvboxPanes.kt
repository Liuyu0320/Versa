package com.versa.tv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.versa.tv.core.ChannelKind
import com.versa.tv.core.LiveGroup
import com.versa.tv.core.Mode
import com.versa.tv.core.SourceEntry
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors

/** Subscriptions, disks and live sources. Adding happens on the phone; the TV switches and prunes. */
@Composable
fun SourcesPane(vm: AppViewModel) {
    val isTv = LocalIsTv.current
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("片源管理", style = MaterialTheme.typography.headlineSmall, color = TvColors.text)
            Spacer(Modifier.width(16.dp))
            if (isTv) {
                KeyHint("OK", "启用")
                Spacer(Modifier.width(12.dp))
                KeyHint("长按 OK", "删除")
            } else Text("长按删除", style = MaterialTheme.typography.labelSmall, color = TvColors.textDim)
        }
        when (val s = vm.sources) {
            Load.Loading -> StatusMessage("加载中…")
            is Load.Failed -> ErrorPane(vm, s.error, retry = vm::refreshSources)
            is Load.Ready -> {
                val installedUrls = s.value.subscriptions.map { it.url.trim().lowercase() }.toSet()
                val remainingPresets = vm.presets.count { it.url.trim().lowercase() !in installedUrls }
                val batch = vm.batchImport
                val accent = LocalAccent.current
                val display = LocalTvDisplay.current
                LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(top = 16.dp, bottom = 120.dp)) {
                    item("smart-aggregate") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .background(display.surfaceColor, RoundedCornerShape(16.dp))
                                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("Versa 智能全源聚合", style = MaterialTheme.typography.titleLarge, color = TvColors.text)
                            Text(
                                when {
                                    vm.presets.isEmpty() -> "自动聚合所有已导入的 TVBox 订阅源，播放卡顿可在播放页一键秒切其他可用线路。"
                                    remainingPresets > 0 -> "内置 ${vm.presets.size} 套精选片源（含全源聚合与直播），还有 $remainingPresets 套未导入；开机即可一站式搜索与换源。"
                                    else -> "全部 ${vm.presets.size} 套内置精选片源已就绪，支持全源聚合检索与播放页一键秒切线路。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = display.dimTextColor,
                            )
                            if (batch.running) {
                                val frac = if (batch.total > 0) (batch.done.toFloat() / batch.total).coerceIn(0f, 1f) else 0f
                                Box(Modifier.fillMaxWidth().height(6.dp).background(display.surfaceHighColor, RoundedCornerShape(3.dp))) {
                                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(accent, RoundedCornerShape(3.dp)))
                                }
                                Text(
                                    "正在导入 (${batch.done}/${batch.total}) · ${batch.currentName}（已成功 ${batch.succeeded}）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = display.dimTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = if (isTv) Modifier.focusRestorer() else Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PillButton(
                                    when {
                                        batch.running -> "正在导入精选源…"
                                        remainingPresets > 0 -> "一键导入全部 ($remainingPresets) 并开启全源聚合"
                                        else -> "刷新并开启全源聚合"
                                    },
                                    vm::importAllPresets,
                                    selected = true,
                                    leading = "✦",
                                )
                                PillButton("手机扫码添加自定义源", vm::openPhoneRemote, leading = "📱")
                                PillButton("从电脑伴侣同步", { vm.showPage(Page.COMPANION) })
                                PillButton(
                                    text = if (vm.settings.contentRestrict) "内容限制：已开启" else "内容限制：已关闭",
                                    onClick = {
                                        val next = !vm.settings.contentRestrict
                                        vm.updateSettings { it.copy(contentRestrict = next) }
                                        vm.refreshSources()
                                        vm.showToast(if (next) "已开启内容限制：将筛除成人色情内容" else "已关闭内容限制：将正常展示全部片源")
                                    },
                                    selected = vm.settings.contentRestrict,
                                )
                            }
                        }
                    }
                    if (vm.presets.isNotEmpty()) {
                        item("presets-row") {
                            Column {
                                SectionTitle("内置精选片源 · 按 OK 单独导入")
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(6.dp),
                                    modifier = Modifier.focusRestorer(),
                                ) {
                                    items(vm.presets, key = { it.url }) { preset ->
                                        val added = preset.url.trim().lowercase() in installedUrls
                                        PillButton(
                                            text = if (added) "${preset.name} · 已导入" else "+ ${preset.name}",
                                            onClick = { if (!added) vm.addPresetSource(preset) },
                                            selected = added,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item { SourceRow("订阅", "sub", s.value.subscriptions, s.value.activeSubId, vm) { vm.activateSource(it.id) } }
                    item { SourceRow("网盘", "disk", s.value.disks, "", vm) { vm.openDisk(it.id, it.name) } }
                    item { SourceRow("直播源", "live", s.value.lives, "", vm) { vm.channels.valueOrNull?.firstOrNull { it.kind == ChannelKind.LIVE }?.let(vm::selectChannel) } }
                    if (s.value.skippedType3.isNotEmpty()) item {
                        val names = s.value.skippedType3
                        Text(
                            "已跳过 ${names.size} 个安卓源（type-3）：${names.take(6).joinToString("、")}${if (names.size > 6) " 等" else ""}。" +
                                "电视单机不跑这类源，配对开着 Versa TVBox 引擎的桌面伴侣后可用。",
                            style = MaterialTheme.typography.bodySmall,
                            color = display.dimTextColor,
                        )
                    }
                    item {
                        Text(
                            if (s.value.tmdbKey.isEmpty()) "TMDB Key 未设置：海报与评分来自片源本身" else "TMDB 已启用",
                            style = MaterialTheme.typography.bodySmall,
                            color = display.dimTextColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(title: String, kind: String, list: List<SourceEntry>, activeId: String, vm: AppViewModel, onOpen: (SourceEntry) -> Unit) {
    Column {
        SectionTitle("$title · ${list.size}")
        if (list.isEmpty()) {
            Text("还没有$title", style = MaterialTheme.typography.bodySmall, color = TvColors.textFaint)
            return@Column
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(6.dp), modifier = Modifier.focusRestorer()) {
            items(list, key = { it.id }) { src ->
                val active = src.active || src.id == activeId
                TvSurface(
                    onClick = { onOpen(src) },
                    onLongClick = { vm.deleteSource(src.id, src.kind.ifEmpty { kind }) },
                    modifier = Modifier.size(width = 220.dp, height = 78.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text((if (active) "✓ " else "") + src.name.ifEmpty { src.id }, style = MaterialTheme.typography.titleSmall, color = TvColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(src.url, style = MaterialTheme.typography.labelSmall, color = TvColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** OpenList / WebDAV browser. Back goes up one folder (handled in [AppViewModel.onKey]). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DiskPane(vm: AppViewModel) {
    val d = vm.disk
    if (d == null) {
        val disks = vm.sources.valueOrNull?.disks.orEmpty()
        Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
            Text("网盘", style = MaterialTheme.typography.headlineSmall, color = TvColors.text)
            when {
                vm.sources is Load.Loading -> StatusMessage("加载中…")
                disks.isEmpty() -> StatusMessage("还没有网盘。用手机扫码助手添加 OpenList / WebDAV。", actionLabel = "打开手机扫码助手", onAction = vm::openPhoneRemote)
                else -> LazyColumn(Modifier.focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 16.dp)) {
                    items(disks, key = { it.id }) { disk ->
                        ListRow("🗄", disk.name.ifEmpty { disk.id }, disk.url) { vm.openDisk(disk.id, disk.name) }
                    }
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Text("${d.sourceName} ${d.path.last()}", style = MaterialTheme.typography.titleLarge, color = TvColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val upLabel = if (d.path.size > 1) "上一级" else "网盘列表"
        if (LocalIsTv.current) KeyHint("返回", upLabel) else PillButton(upLabel, { vm.diskUp() }, leading = "‹")
        when (val e = d.entries) {
            Load.Loading -> StatusMessage("加载中…")
            is Load.Failed -> ErrorPane(vm, e.error) { vm.openDisk(d.sourceId, d.sourceName) }
            is Load.Ready -> if (e.value.isEmpty()) {
                StatusMessage("空文件夹")
            } else {
                CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.4f)) {
                    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(top = 12.dp, bottom = 120.dp, end = 120.dp)) {
                        items(e.value, key = { it.path }) { entry ->
                            ListRow(
                                if (entry.isDir) "📁" else if (entry.isVideo) "🎬" else "📄",
                                entry.name,
                                if (entry.isDir) "" else formatSize(entry.size),
                                enabled = entry.isDir || entry.isVideo,
                            ) { vm.diskEnter(entry) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListRow(icon: String, title: String, meta: String, enabled: Boolean = true, onClick: () -> Unit) {
    TvSurface(onClick = { if (enabled) onClick() }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(icon, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) TvColors.text else TvColors.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = TvColors.textDim, maxLines = 1)
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "${bytes / 1024} KB"
}

/** MyTV live: groups on the left, channels on the right; OK tunes in. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LivePane(vm: AppViewModel) {
    when (val g = vm.liveGroups) {
        Load.Loading -> StatusMessage("加载直播频道…")
        is Load.Failed -> ErrorPane(vm, g.error, retry = vm::refreshLiveGroups)
        is Load.Ready -> {
            val groups = g.value
            if (groups.isEmpty()) {
                StatusMessage("还没有直播源。用手机扫码助手粘贴 M3U 地址。", actionLabel = "打开手机扫码助手", onAction = vm::openPhoneRemote)
                return
            }
            var selected by rememberSaveable { mutableIntStateOf(0) }
            val groupIndex = if (selected in groups.indices) selected else 0
            if (!LocalIsTv.current) {
                Column(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(groups, key = { i, it -> "${it.name}#$i" }) { i, group ->
                            PillButton("${group.name} ${group.channels.size}", { selected = i }, selected = i == groupIndex)
                        }
                    }
                    LiveChannelGrid(vm, groups, groupIndex, Modifier.fillMaxSize())
                }
                return
            }
            Row(Modifier.fillMaxSize().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                LazyColumn(Modifier.width(170.dp).fillMaxHeight().focusRestorer(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                    itemsIndexed(groups, key = { i, it -> "${it.name}#$i" }) { i, grp ->
                        PillButton("${grp.name} ${grp.channels.size}", { selected = i }, Modifier.fillMaxWidth(), selected = i == selected, onFocus = { if (it) selected = i })
                    }
                }
                LiveChannelGrid(vm, groups, groupIndex, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveChannelGrid(vm: AppViewModel, groups: List<LiveGroup>, group: Int, modifier: Modifier) {
    val isTv = LocalIsTv.current
    BoxWithConstraints(modifier) {
        val columns = if (isTv) 3 else tabletColumns(maxWidth - 8.dp, 164.dp, 12.dp)
        CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.4f)) {
            LazyVerticalGrid(
                GridCells.Fixed(columns),
                Modifier.fillMaxSize().focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = if (isTv) 120.dp else 20.dp),
            ) {
                itemsIndexed(groups[group].channels, key = { i, channel -> "${channel.id}#$i" }) { i, channel ->
                    TvSurface(
                        onClick = { vm.playTvboxLive(groups, group, i) },
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (channel.logo.isNotEmpty()) Cover(vm.client?.imageUrl(channel.logo, Mode.TVBOX) ?: channel.logo, Modifier.size(width = 56.dp, height = 36.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                            Spacer(Modifier.width(10.dp))
                            Text(channel.name, style = MaterialTheme.typography.titleSmall, color = TvColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
