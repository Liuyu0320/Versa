package com.versa.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.versa.tv.core.ChannelKind
import com.versa.tv.core.LiveGroup
import com.versa.tv.core.Mode
import com.versa.tv.core.SourceEntry
import com.versa.tv.core.TvboxSources
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors
import com.versa.tv.ui.theme.TvMotion
import com.versa.tv.ui.theme.liquidGlass

/**
 * Clean 2-level Apple TV Source Manager:
 * - Level 1 shows ONLY currently active subscription, disk, and live source + quick actions.
 * - Clicking any card drills into Level 2 to select, edit, benchmark, or delete items.
 */
@Composable
fun SourcesPane(
    vm: AppViewModel,
    embeddedInSettings: Boolean = false,
) {
    val display = LocalTvDisplay.current
    when (val s = vm.sources) {
        Load.Loading -> StatusMessage("加载中…")
        is Load.Failed -> ErrorPane(vm, s.error, retry = vm::refreshSources)
        is Load.Ready -> {
            AnimatedContent(
                targetState = vm.sourceSubPage,
                transitionSpec = {
                    if (display.lowMemoryMode) {
                        fadeIn(TvMotion.cinemaTween(80)) togetherWith fadeOut(TvMotion.cinemaTween(60))
                    } else {
                        val forward = targetState != SourceSubPage.NONE
                        (fadeIn(TvMotion.cinemaTween(200)) + slideInHorizontally(TvMotion.overlaySpring()) { if (forward) 36 else -36 }) togetherWith
                            fadeOut(TvMotion.cinemaTween(120))
                    }
                },
                label = "sourceSubPage",
            ) { sub ->
                when (sub) {
                    SourceSubPage.NONE -> SourcesOverviewPane(vm, s.value, embeddedInSettings)
                    SourceSubPage.SUBSCRIPTIONS -> SourceManageListPane(
                        vm = vm,
                        title = "影视订阅",
                        kind = "sub",
                        items = s.value.subscriptions,
                        activeId = s.value.activeSubId,
                        showHealth = true,
                        onActivate = { vm.activateSource(it.id) },
                    )
                    SourceSubPage.DISKS -> SourceManageListPane(
                        vm = vm,
                        title = "网盘",
                        kind = "disk",
                        items = s.value.disks,
                        activeId = "",
                        showHealth = false,
                        onActivate = {
                            vm.sourceSubPage = SourceSubPage.NONE
                            vm.openDisk(it.id, it.name)
                            vm.openTvboxChannel(ChannelKind.DISK)
                        },
                    )
                    SourceSubPage.LIVES -> SourceManageListPane(
                        vm = vm,
                        title = "直播源",
                        kind = "live",
                        items = s.value.lives,
                        activeId = "",
                        showHealth = false,
                        onActivate = {
                            vm.sourceSubPage = SourceSubPage.NONE
                            vm.openTvboxChannel(ChannelKind.LIVE)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcesOverviewPane(vm: AppViewModel, data: TvboxSources, embeddedInSettings: Boolean = false) {
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val batch = vm.batchImport

    val activeSub = data.subscriptions.firstOrNull { it.active || it.id == data.activeSubId } ?: data.subscriptions.firstOrNull()
    val activeSubHealth = activeSub?.let { vm.sourceHealthMap[it.id] }
    val activeDisk = data.disks.firstOrNull()
    val activeLive = data.lives.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = if (embeddedInSettings) 2.dp else 6.dp, end = if (isTv && !embeddedInSettings) 24.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Compact actions bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!embeddedInSettings) {
                Text("片源", style = MaterialTheme.typography.headlineSmall, color = display.textColor)
                Spacer(Modifier.weight(1f))
            }
            Row(
                modifier = if (isTv) Modifier.focusRestorer() else Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton(
                    text = if (batch.running) "同步中…" else "刷新片源",
                    onClick = vm::importAllPresets,
                    selected = true,
                    leading = "✦",
                )
                PillButton(
                    text = if (vm.sourceTesting) "测速中…" else "测速择优",
                    onClick = { vm.autoBenchmarkAndSelectBestSource(silent = false) },
                )
                PillButton("扫码添加", vm::openPhoneRemote)
                PillButton("伴侣同步", {
                    vm.openSettings(SettingsCategory.PLATFORMS_ACCOUNTS, SettingsSubPage.COMPANION)
                })
                if (!embeddedInSettings) {
                    PillButton(
                        text = if (vm.settings.contentRestrict) "内容限制：开" else "内容限制：关",
                        onClick = {
                            val next = !vm.settings.contentRestrict
                            vm.updateSettingsAndThen({ vm.onTvboxSourcesChanged() }) { it.copy(contentRestrict = next) }
                        },
                        selected = vm.settings.contentRestrict,
                    )
                }
            }
        }

        if (batch.running) {
            val frac = if (batch.total > 0) (batch.done.toFloat() / batch.total).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(5.dp).background(display.surfaceHighColor, RoundedCornerShape(3.dp))) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(accent, RoundedCornerShape(3.dp)))
            }
        }

        // 3 Clean Current-Active Summary Cards (click to enter 2nd-level management)
        Row(
            modifier = Modifier.fillMaxWidth().focusRestorer(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ActiveSourceSummaryCard(
                icon = Icons.Outlined.Subscriptions,
                category = "影视订阅",
                activeName = activeSub?.name?.ifBlank { activeSub.id } ?: "未配置",
                activeUrl = activeSub?.url.orEmpty(),
                statusBadge = when {
                    activeSubHealth != null && activeSubHealth.reachable -> "${activeSubHealth.score}分 · ${activeSubHealth.latencyMs}ms"
                    activeSub != null -> "在用"
                    else -> "未添加"
                },
                countText = "共 ${data.subscriptions.size} 个 · 管理 ›",
                highlighted = activeSub != null,
                modifier = Modifier.weight(1f),
            ) { vm.sourceSubPage = SourceSubPage.SUBSCRIPTIONS }

            ActiveSourceSummaryCard(
                icon = Icons.Outlined.CloudQueue,
                category = "网盘",
                activeName = activeDisk?.name?.ifBlank { activeDisk.id } ?: "未配置",
                activeUrl = activeDisk?.url.orEmpty(),
                statusBadge = if (activeDisk != null) "已连接" else "未添加",
                countText = "共 ${data.disks.size} 个 · 管理 ›",
                highlighted = activeDisk != null,
                modifier = Modifier.weight(1f),
            ) { vm.sourceSubPage = SourceSubPage.DISKS }

            ActiveSourceSummaryCard(
                icon = Icons.Outlined.LiveTv,
                category = "直播源",
                activeName = activeLive?.name?.ifBlank { activeLive.id } ?: "未配置",
                activeUrl = activeLive?.url.orEmpty(),
                statusBadge = if (activeLive != null) "在用" else "未添加",
                countText = "共 ${data.lives.size} 个 · 管理 ›",
                highlighted = activeLive != null,
                modifier = Modifier.weight(1f),
            ) { vm.sourceSubPage = SourceSubPage.LIVES }
        }

        if (embeddedInSettings) {
            val st = vm.settings
            Row(
                modifier = Modifier.fillMaxWidth().focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ToggleSettingCard(
                    label = "内容限制",
                    checked = st.contentRestrict,
                    statusText = if (st.contentRestrict) "过滤成人" else "全部展示",
                    onToggle = {
                        vm.updateSettingsAndThen({ vm.onTvboxSourcesChanged() }) { it.copy(contentRestrict = !it.contentRestrict) }
                    },
                    modifier = Modifier.weight(1f),
                )
                ToggleSettingCard(
                    label = "自动收集公开片源",
                    checked = st.shareTVSources,
                    statusText = if (st.shareTVSources) "已开启" else "已关闭",
                    onToggle = {
                        vm.updateSettings { it.copy(shareTVSources = !it.shareTVSources) }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ActiveSourceSummaryCard(
    icon: ImageVector,
    category: String,
    activeName: String,
    activeUrl: String,
    statusBadge: String,
    countText: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    TvSurface(
        onClick = onClick,
        modifier = modifier.height(178.dp),
        shape = RoundedCornerShape(18.dp),
        specularSheen = true,
        container = Color.Transparent,
        focusedContainer = Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlass(
                    shape = RoundedCornerShape(18.dp),
                    isLight = display.isLight,
                    tint = if (highlighted) accent else Color.Unspecified,
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Image(
                        icon,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(accent),
                        modifier = Modifier.size(22.dp),
                    )
                    Text(category, style = MaterialTheme.typography.titleMedium, color = display.textColor)
                }
                Text(
                    statusBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (highlighted) accent else display.dimTextColor,
                    modifier = Modifier
                        .background(
                            if (highlighted) accent.copy(alpha = 0.16f) else display.surfaceHighColor,
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    activeName,
                    style = MaterialTheme.typography.titleLarge,
                    color = display.textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (activeUrl.isNotEmpty()) {
                    Text(
                        activeUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = display.dimTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Text(
                countText,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SourceManageListPane(
    vm: AppViewModel,
    title: String,
    kind: String,
    items: List<SourceEntry>,
    activeId: String,
    showHealth: Boolean,
    onActivate: (SourceEntry) -> Unit,
) {
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 6.dp, end = if (isTv) 24.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TvSurface(
                onClick = { vm.sourceSubPage = SourceSubPage.NONE },
                shape = CircleShape,
                container = Color.Transparent,
                focusedContainer = Color.Transparent,
                specularSheen = true,
                modifier = Modifier.size(36.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .liquidGlass(shape = CircleShape, isLight = display.isLight),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        colorFilter = ColorFilter.tint(display.textColor),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text("$title（${items.size}）", style = MaterialTheme.typography.headlineSmall, color = display.textColor)
            Spacer(Modifier.weight(1f))
            if (showHealth) {
                PillButton(
                    if (vm.sourceTesting) "测速中…" else "重新测速",
                    { vm.autoBenchmarkAndSelectBestSource(silent = false) },
                )
            }
            PillButton("添加", vm::openPhoneRemote, selected = true, leading = "+")
        }

        if (items.isEmpty()) {
            StatusMessage("暂无$title", actionLabel = "扫码添加", onAction = vm::openPhoneRemote)
        } else {
            CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.38f)) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().focusRestorer(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = if (isTv) 100.dp else 20.dp),
                ) {
                    items(items, key = { it.id }) { src ->
                        val active = src.active || (activeId.isNotEmpty() && src.id == activeId)
                        val health = if (showHealth) vm.sourceHealthMap[src.id] else null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlass(
                                    shape = RoundedCornerShape(14.dp),
                                    isLight = display.isLight,
                                    tint = if (active) accent else Color.Unspecified,
                                )
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        src.name.ifEmpty { src.id },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (active) accent else display.textColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (active) {
                                        Text(
                                            "在用",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent,
                                            modifier = Modifier
                                                .background(accent.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                                                .padding(horizontal = 7.dp, vertical = 1.dp),
                                        )
                                    }
                                    if (health != null) {
                                        Text(
                                            if (health.reachable) "${health.score}分 · ${health.latencyMs}ms" else "超时",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (health.reachable) TvColors.ok else TvColors.danger,
                                        )
                                    }
                                }
                                Text(
                                    src.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = display.dimTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            PillButton(
                                text = if (active) "已启用" else "启用",
                                onClick = { onActivate(src) },
                                selected = active,
                            )
                            PillButton("编辑", vm::openPhoneRemote)
                            PillButton("删除", { vm.deleteSource(src.id, src.kind.ifEmpty { kind }) })
                        }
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
    val display = LocalTvDisplay.current
    if (d == null) {
        val disks = vm.sources.valueOrNull?.disks.orEmpty()
        Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
            Text("网盘", style = MaterialTheme.typography.headlineSmall, color = display.textColor)
            when {
                vm.sources is Load.Loading -> StatusMessage("加载中…")
                disks.isEmpty() -> StatusMessage("暂无网盘", actionLabel = "扫码添加", onAction = vm::openPhoneRemote)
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
        Text("${d.sourceName} ${d.path.last()}", style = MaterialTheme.typography.titleLarge, color = display.textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!LocalIsTv.current) {
            TvSurface(
                onClick = { vm.diskUp() },
                shape = CircleShape,
                container = Color.Transparent,
                focusedContainer = Color.Transparent,
                modifier = Modifier.padding(top = 6.dp).size(36.dp),
            ) {
                Box(
                    Modifier.fillMaxSize().liquidGlass(shape = CircleShape, isLight = display.isLight),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        colorFilter = ColorFilter.tint(display.textColor),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        when (val e = d.entries) {
            Load.Loading -> StatusMessage("加载中…")
            is Load.Failed -> ErrorPane(vm, e.error) { vm.retryDisk() }
            is Load.Ready -> if (e.value.isEmpty()) {
                StatusMessage("空文件夹")
            } else {
                val railFocus = LocalActiveRailFocus.current
                val topBarFocus = LocalTopBarFocus.current
                CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.4f)) {
                    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(top = 12.dp, bottom = 120.dp, end = 120.dp)) {
                        itemsIndexed(e.value, key = { i, entry -> "${entry.path}#$i" }) { i, entry ->
                            ListRow(
                                if (entry.isDir) "📁" else if (entry.isVideo) "🎬" else "📄",
                                entry.name,
                                if (entry.isDir) "" else formatSize(entry.size),
                                enabled = entry.isDir || entry.isVideo,
                                modifier = Modifier.focusProperties {
                                    if (railFocus != null) left = railFocus
                                    right = FocusRequester.Cancel
                                    if (i == 0 && topBarFocus != null) up = topBarFocus
                                    if (i == e.value.lastIndex) down = FocusRequester.Cancel
                                },
                            ) { vm.diskEnter(entry) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListRow(icon: String, title: String, meta: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val display = LocalTvDisplay.current
    TvSurface(onClick = { if (enabled) onClick() }, modifier = modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(icon, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) display.textColor else display.faintTextColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = display.dimTextColor, maxLines = 1)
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
                StatusMessage("暂无直播源", actionLabel = "扫码添加", onAction = vm::openPhoneRemote)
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
            val railFocus = LocalActiveRailFocus.current
            val topBarFocus = LocalTopBarFocus.current
            val groupColFocus = remember { FocusRequester() }
            val channelGridFocus = remember { FocusRequester() }
            Row(Modifier.fillMaxSize().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                LazyColumn(
                    Modifier
                        .width(170.dp)
                        .fillMaxHeight()
                        .focusRequester(groupColFocus)
                        .focusRestorer(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(4.dp),
                ) {
                    itemsIndexed(groups, key = { i, it -> "${it.name}#$i" }) { i, grp ->
                        PillButton(
                            text = "${grp.name} ${grp.channels.size}",
                            onClick = { selected = i },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusProperties {
                                    if (railFocus != null) left = railFocus
                                    right = channelGridFocus
                                    if (i == 0 && topBarFocus != null) up = topBarFocus
                                    if (i == groups.lastIndex) down = FocusRequester.Cancel
                                },
                            selected = i == groupIndex,
                            onFocus = { if (it) selected = i },
                        )
                    }
                }
                LiveChannelGrid(
                    vm = vm,
                    groups = groups,
                    group = groupIndex,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    gridFocus = channelGridFocus,
                    leftTarget = groupColFocus,
                    upTarget = topBarFocus,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveChannelGrid(
    vm: AppViewModel,
    groups: List<LiveGroup>,
    group: Int,
    modifier: Modifier,
    gridFocus: FocusRequester = remember { FocusRequester() },
    leftTarget: FocusRequester? = null,
    upTarget: FocusRequester? = null,
) {
    val isTv = LocalIsTv.current
    BoxWithConstraints(modifier) {
        val columns = if (isTv) 3 else tabletColumns(maxWidth - 8.dp, 164.dp, 12.dp)
        val channels = groups[group].channels
        CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.4f)) {
            LazyVerticalGrid(
                GridCells.Fixed(columns),
                Modifier.fillMaxSize().focusRequester(gridFocus).focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = if (isTv) 120.dp else 20.dp),
            ) {
                itemsIndexed(channels, key = { i, channel -> "${channel.id}#$i" }) { i, channel ->
                    val isTopRow = i < columns
                    val isLeftEdge = i % columns == 0
                    val isRightEdge = (i % columns == columns - 1) || (i == channels.lastIndex)
                    val isBottomRow = i >= channels.size - columns
                    TvSurface(
                        onClick = { vm.playTvboxLive(groups, group, i) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .focusProperties {
                                if (isTopRow && upTarget != null) up = upTarget
                                if (isLeftEdge && leftTarget != null) left = leftTarget
                                if (isRightEdge) right = FocusRequester.Cancel
                                if (isBottomRow) down = FocusRequester.Cancel
                            },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (channel.logo.isNotEmpty()) Cover(vm.client?.imageUrl(channel.logo, Mode.TVBOX) ?: channel.logo, Modifier.size(width = 56.dp, height = 36.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                            Spacer(Modifier.width(10.dp))
                            Text(channel.name, style = MaterialTheme.typography.titleSmall, color = LocalTvDisplay.current.textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
