package com.versa.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.SourceEntry
import com.versa.mobile.core.TvSourceInput
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors

@Composable
fun TvboxSourcesPane(vm: MobileViewModel) {
    var addSheetOpen by remember { mutableStateOf(false) }

    when (val load = vm.sources) {
        Load.Loading -> LoadingView("正在读取片源配置…")
        is Load.Failed -> ErrorView(vm, load.error, retry = vm::refreshSources)
        is Load.Ready -> {
            val s = load.value
            val installedUrls = s.subscriptions.map { it.url.trim().lowercase() }.toSet()
            val remainingPresets = vm.presets.count { it.url.trim().lowercase() !in installedUrls }
            val batch = vm.batchImport

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // One-click import all hero card
                item("batch-import-card") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = VersaColors.surfaceCard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(0.5.dp, LocalAccent.current.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(LocalAccent.current.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = LocalAccent.current, modifier = Modifier.size(20.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("智能片源聚合", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                                    Text(
                                        if (remainingPresets > 0) "内置 ${vm.presets.size} 套精选片源（含全源聚合与高清直播），还剩 $remainingPresets 套未导入"
                                        else "全部 ${vm.presets.size} 套内置精选片源已就绪",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = VersaColors.textDim,
                                    )
                                }
                            }
                            if (batch.running) {
                                val frac = if (batch.total > 0) (batch.done.toFloat() / batch.total).coerceIn(0f, 1f) else 0f
                                LinearProgressIndicator(
                                    progress = { frac },
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                                    color = LocalAccent.current,
                                    trackColor = VersaColors.surfaceHigh,
                                )
                                Text(
                                    "正在导入 (${batch.done}/${batch.total}) · ${batch.currentName}（已成功 ${batch.succeeded}）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VersaColors.textDim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = vm::importAllPresets,
                                    enabled = !batch.running && !vm.addingSource,
                                    colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).height(42.dp),
                                ) {
                                    Text(
                                        when {
                                            batch.running -> "正在批量导入…"
                                            remainingPresets > 0 -> "一键导入全部 ($remainingPresets)"
                                            else -> "刷新并开启全源聚合"
                                        },
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                                OutlinedButton(
                                    onClick = { addSheetOpen = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(42.dp),
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("手动添加")
                                }
                            }
                        }
                    }
                }

                item("content-restrict-toggle") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = VersaColors.surfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("内容限制", style = MaterialTheme.typography.titleSmall, color = VersaColors.text)
                                Text(
                                    "开启后筛除不展示成人色情内容（仅色情内容）；关闭后正常展示全部片源",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VersaColors.textDim,
                                )
                            }
                            Switch(
                                checked = vm.settings.contentRestrict,
                                onCheckedChange = { enabled ->
                                    vm.updateSettings { it.copy(contentRestrict = enabled) }
                                    vm.refreshSources()
                                    vm.refreshLiveGroups()
                                    vm.showToast(if (enabled) "已开启内容限制：将筛除成人色情内容" else "已关闭内容限制：将正常展示全部片源")
                                },
                            )
                        }
                    }
                }

                item("community-share-toggle") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = VersaColors.surfaceCard,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("自动收集公开片源与直播源", style = MaterialTheme.typography.titleSmall, color = VersaColors.text)
                                Text(
                                    "默认开启：您新添加的公开 TVBox 订阅与 M3U/TXT 直播源经隐私过滤后自动汇总给全体用户，可手动关闭",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VersaColors.textDim,
                                )
                            }
                            Switch(
                                checked = vm.settings.shareTVSources,
                                onCheckedChange = { enabled ->
                                    vm.updateSettings { it.copy(shareTVSources = enabled) }
                                    vm.showToast(if (enabled) "已开启社区片源自动收集" else "已关闭社区片源自动收集")
                                },
                            )
                        }
                    }
                }

                if (vm.presets.isNotEmpty()) {
                    item("presets-title") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("单独选择内置源", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim)
                            Text(
                                "伴侣同步 ›",
                                style = MaterialTheme.typography.labelMedium,
                                color = LocalAccent.current,
                                modifier = Modifier.clickable { vm.companionSheetOpen = true },
                            )
                        }
                    }
                    item("presets-list") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(vm.presets, key = { it.url }) { preset ->
                                val added = preset.url.trim().lowercase() in installedUrls
                                Surface(
                                    onClick = {
                                        if (!added && !vm.addingSource && !batch.running) {
                                            vm.addSource(TvSourceInput(kind = "sub", name = preset.name, url = preset.url))
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (added) VersaColors.surfaceHigh else VersaColors.surfaceCard,
                                    modifier = Modifier.border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(10.dp)),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(preset.name, style = MaterialTheme.typography.labelLarge, color = VersaColors.text)
                                        Text(
                                            if (added) "已添加" else "+ 导入",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (added) VersaColors.ok else LocalAccent.current,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item("sub-header") {
                    Text("我的影视订阅 (${s.subscriptions.size})", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                }
                if (s.subscriptions.isEmpty()) {
                    item("sub-empty") {
                        Text("还没有添加 TVBox 订阅，可点击上方「一键导入」或手动粘贴订阅链接。", style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                    }
                } else {
                    items(s.subscriptions, key = { "sub:${it.id}" }) { entry ->
                        SourceRowCard(
                            entry = entry,
                            active = entry.id == s.activeSubId || entry.active,
                            onActivate = { vm.activateSource(entry.id) },
                            onDelete = { vm.deleteSource(entry.id, "sub") },
                        )
                    }
                }

                if (s.lives.isNotEmpty()) {
                    item("live-header") {
                        Text("直播源 (${s.lives.size})", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                    }
                    items(s.lives, key = { "live:${it.id}" }) { entry ->
                        SourceRowCard(
                            entry = entry,
                            active = false,
                            onActivate = null,
                            onDelete = { vm.deleteSource(entry.id, "live") },
                        )
                    }
                }

                if (s.disks.isNotEmpty()) {
                    item("disk-header") {
                        Text("挂载网盘 (${s.disks.size})", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                    }
                    items(s.disks, key = { "disk:${it.id}" }) { entry ->
                        SourceRowCard(
                            entry = entry,
                            active = false,
                            onActivate = { vm.openDisk(entry.id, entry.name) },
                            onDelete = { vm.deleteSource(entry.id, "disk") },
                        )
                    }
                }

                if (s.skippedType3.isNotEmpty()) {
                    item("t3-note") {
                        Surface(shape = RoundedCornerShape(12.dp), color = VersaColors.surfaceCard) {
                            Text(
                                "已跳过 ${s.skippedType3.size} 个需 JAR 引擎的站点（${s.skippedType3.take(4).joinToString("、")}等）。配对电脑端 Versa 伴侣后即可解析。",
                                style = MaterialTheme.typography.bodySmall,
                                color = VersaColors.textDim,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (addSheetOpen) {
        AddSourceSheet(vm = vm, onDismiss = { addSheetOpen = false })
    }
}

@Composable
private fun SourceRowCard(
    entry: SourceEntry,
    active: Boolean,
    onActivate: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (active) LocalAccent.current.copy(alpha = 0.16f) else VersaColors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onActivate != null) Modifier.clickable(onClick = onActivate) else Modifier),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (active) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = "当前启用", tint = LocalAccent.current, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(entry.name.ifBlank { entry.url }, style = MaterialTheme.typography.titleSmall, color = VersaColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (entry.url.isNotEmpty()) {
                    Text(entry.url, style = MaterialTheme.typography.bodySmall, color = VersaColors.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除", tint = VersaColors.textDim)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSourceSheet(vm: MobileViewModel, onDismiss: () -> Unit) {
    val kinds = listOf("sub" to "TVBox 订阅", "live" to "直播 M3U", "disk" to "网盘", "tmdb" to "TMDB Key")
    var selectedKind by remember { mutableStateOf("sub") }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var diskType by remember { mutableStateOf("openlist") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = VersaColors.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("添加片源", style = MaterialTheme.typography.headlineSmall, color = VersaColors.text)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(kinds, key = { it.first }) { (k, label) ->
                    FilterChip(
                        selected = selectedKind == k,
                        onClick = { selectedKind = k },
                        label = { Text(label) },
                    )
                }
            }
            if (selectedKind != "tmdb") {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = {
                    Text(
                        when (selectedKind) {
                            "sub" -> "订阅链接（http(s):// 或 builtin://cineflow）"
                            "live" -> "M3U / TXT 直播列表链接"
                            "disk" -> "OpenList / WebDAV 地址"
                            else -> "TMDB API Key"
                        },
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (selectedKind == "disk") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = diskType == "openlist", onClick = { diskType = "openlist" }, label = { Text("OpenList / AList") })
                    FilterChip(selected = diskType == "webdav", onClick = { diskType = "webdav" }, label = { Text("WebDAV") })
                }
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("用户名（选填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码（选填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (diskType == "openlist") {
                    OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("Token（选填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
            Button(
                onClick = {
                    vm.addSource(
                        TvSourceInput(
                            kind = selectedKind,
                            name = name.trim(),
                            url = url.trim(),
                            type = if (selectedKind == "disk") diskType else "",
                            username = username.trim(),
                            password = password,
                            token = token.trim(),
                        ),
                        onDone = onDismiss,
                    )
                },
                enabled = url.isNotBlank() && !vm.addingSource,
                colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Text(if (vm.addingSource) "正在校验并导入…" else "确认添加")
            }
        }
    }
}

@Composable
fun TvboxDiskPane(vm: MobileViewModel) {
    val active = vm.disk
    if (active == null) {
        when (val load = vm.sources) {
            Load.Loading -> LoadingView()
            is Load.Failed -> ErrorView(vm, load.error, retry = vm::refreshSources)
            is Load.Ready -> {
                val disks = load.value.disks
                if (disks.isEmpty()) {
                    StatusView("还没有挂载网盘，可在「片源」页添加 OpenList 或 WebDAV。", actionLabel = "去添加网盘", onAction = vm::openTvboxSources)
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(disks, key = { it.id }) { d ->
                            Surface(
                                onClick = { vm.openDisk(d.id, d.name) },
                                shape = RoundedCornerShape(14.dp),
                                color = VersaColors.surfaceCard,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Icon(Icons.Outlined.Storage, contentDescription = null, tint = LocalAccent.current)
                                    Column(Modifier.weight(1f)) {
                                        Text(d.name.ifBlank { d.url }, style = MaterialTheme.typography.titleSmall, color = VersaColors.text)
                                        Text(d.url, style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.diskUp() }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回上级", tint = VersaColors.text)
            }
            Text(
                "${active.sourceName} · ${active.path.last()}",
                style = MaterialTheme.typography.titleSmall,
                color = VersaColors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when (val load = active.entries) {
            Load.Loading -> LoadingView()
            is Load.Failed -> ErrorView(vm, load.error, retry = vm::reloadFeed)
            is Load.Ready -> if (load.value.isEmpty()) {
                StatusView("这个文件夹是空的")
            } else {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(load.value, key = { it.path + it.name }) { entry ->
                        Surface(
                            onClick = { vm.diskEnter(entry) },
                            shape = RoundedCornerShape(12.dp),
                            color = VersaColors.surfaceCard,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(
                                    if (entry.isDir) Icons.Outlined.Folder else Icons.Outlined.Movie,
                                    contentDescription = null,
                                    tint = if (entry.isDir) LocalAccent.current else VersaColors.textDim,
                                )
                                Text(entry.name, style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TvboxLiveGroupsPane(vm: MobileViewModel) {
    when (val load = vm.liveGroups) {
        Load.Loading -> LoadingView("正在加载直播频道…")
        is Load.Failed -> ErrorView(vm, load.error, retry = vm::refreshLiveGroups)
        is Load.Ready -> {
            val groups = load.value
            if (groups.isEmpty()) {
                StatusView("还没有直播频道，可在「片源」页导入带直播的订阅或 M3U 源。", actionLabel = "去片源管理", onAction = vm::openTvboxSources)
                return
            }
            var selectedGroup by rememberSaveable { mutableIntStateOf(0) }
            val safeGroup = selectedGroup.coerceIn(0, groups.lastIndex)
            Column(Modifier.fillMaxSize()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(groups) { idx, g ->
                        FilterChip(
                            selected = idx == safeGroup,
                            onClick = { selectedGroup = idx },
                            label = { Text("${g.name} (${g.channels.size})") },
                        )
                    }
                }
                val channels = groups[safeGroup].channels
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(channels, key = { i, ch -> "${ch.id}:$i" }) { chIdx, ch ->
                        Surface(
                            onClick = { vm.playTvboxLive(groups, safeGroup, chIdx) },
                            shape = RoundedCornerShape(12.dp),
                            color = VersaColors.surfaceCard,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Outlined.LiveTv, contentDescription = null, tint = LocalAccent.current)
                                Column(Modifier.weight(1f)) {
                                    Text(ch.name, style = MaterialTheme.typography.titleSmall, color = VersaColors.text)
                                    Text("${ch.urls.size.coerceAtLeast(1)} 条线路", style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
