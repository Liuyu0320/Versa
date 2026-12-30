package com.versa.tv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.VideoCall
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.versa.tv.core.Mode
import androidx.compose.foundation.shape.CircleShape
import com.versa.tv.ui.theme.LiquidGooeySwitch
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TideProgressCard
import com.versa.tv.ui.theme.horizontalFadingEdge
import com.versa.tv.ui.theme.liquidGlass
import java.io.File

/** Dedicated Screensaver Settings page inside Settings -> Appearance -> 屏保. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ScreensaverSettingsSubPane(vm: AppViewModel) {
    val d = vm.displayPrefs
    val sp = vm.screensaverPrefs
    val accent = LocalAccent.current
    val isTv = LocalIsTv.current
    val images = vm.screensaverImages
    val videos = vm.screensaverVideos
    val previewSnap = remember { ChineseCalendar.snapshot() }

    val effectiveSelectedImage = remember(images, sp.selectedImagePath) {
        images.firstOrNull { it.filePath == sp.selectedImagePath } ?: images.firstOrNull()
    }
    val effectiveSelectedVideo = remember(videos, sp.selectedVideoPath) {
        videos.firstOrNull { it.filePath == sp.selectedVideoPath } ?: videos.firstOrNull()
    }
    val previewItem: ScreensaverItem? = when (sp.mode) {
        ScreensaverMode.SINGLE_IMAGE -> effectiveSelectedImage
        ScreensaverMode.IMAGE_SLIDESHOW -> images.firstOrNull()
        ScreensaverMode.SINGLE_VIDEO -> effectiveSelectedVideo
        ScreensaverMode.VIDEO_PLAYLIST -> videos.firstOrNull()
    }
    val previewBadge: String = when (sp.mode) {
        ScreensaverMode.SINGLE_IMAGE -> "单图"
        ScreensaverMode.SINGLE_VIDEO -> "单视频"
        ScreensaverMode.IMAGE_SLIDESHOW -> if (images.isNotEmpty()) "轮播 · ${images.size}张" else "轮播"
        ScreensaverMode.VIDEO_PLAYLIST -> if (videos.isNotEmpty()) "轮播 · ${videos.size}条" else "轮播"
    }

    var galleryIsVideo by remember { mutableStateOf<Boolean?>(null) }
    androidx.compose.runtime.DisposableEffect(galleryIsVideo) {
        if (galleryIsVideo != null) {
            vm.backIntercept = {
                galleryIsVideo = null
                true
            }
        }
        onDispose {
            if (galleryIsVideo != null) vm.backIntercept = null
        }
    }

    if (galleryIsVideo != null) {
        val isVid = galleryIsVideo == true
        val list = if (isVid) videos else images
        val backFocus = remember { FocusRequester() }
        LaunchedEffect(isVid) {
            withFrameNanos { }
            runCatching { backFocus.requestFocus() }
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 6.dp, end = if (isTv) 24.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().focusRestorer(backFocus),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton("← 返回屏保", { galleryIsVideo = null }, Modifier.focusRequester(backFocus))
                SettingsHeader(if (isVid) "全部视频（${list.size}）" else "全部图片（${list.size}）")
                Spacer(Modifier.weight(1f))
                ScreensaverIconActionButton(
                    icon = if (isVid) Icons.Outlined.VideoCall else Icons.Outlined.AddPhotoAlternate,
                    label = if (isVid) "上传视频" else "上传图片",
                    onClick = {
                        vm.requestMediaPicker(if (isVid) MediaPickerRequest.SCREENSAVER_VIDEO else MediaPickerRequest.SCREENSAVER_IMAGE)
                    },
                )
            }
            if (list.isEmpty()) {
                StatusMessage(if (isVid) "暂无视频素材" else "暂无图片素材")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.weight(1f).fillMaxWidth().focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    itemsIndexed(list, key = { _, it -> it.id }) { idx, item ->
                        val isSingleSelected = if (isVid) {
                            sp.mode == ScreensaverMode.SINGLE_VIDEO && effectiveSelectedVideo?.filePath == item.filePath
                        } else {
                            sp.mode == ScreensaverMode.SINGLE_IMAGE && effectiveSelectedImage?.filePath == item.filePath
                        }
                        val isLead = if (isVid) {
                            sp.mode == ScreensaverMode.VIDEO_PLAYLIST && idx == 0
                        } else {
                            sp.mode == ScreensaverMode.IMAGE_SLIDESHOW && idx == 0
                        }
                        ScreensaverMediaCard(
                            item = item,
                            selected = isSingleSelected || isLead,
                            badgeText = when {
                                isSingleSelected -> "已选中"
                                isLead -> if (isVid) "轮播首条" else "轮播首图"
                                else -> null
                            },
                            onClick = {
                                if (isVid) {
                                    vm.updateScreensaverPrefs { it.copy(selectedVideoPath = item.filePath) }
                                    vm.showToast("已选中视频「${item.name}」")
                                } else {
                                    vm.updateScreensaverPrefs { it.copy(selectedImagePath = item.filePath) }
                                    vm.showToast("已选中图片「${item.name}」")
                                }
                            },
                            onLongClick = { vm.deleteScreensaverItem(item) },
                        )
                    }
                }
            }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().padding(top = 6.dp, end = if (isTv) 24.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.38f)) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().focusRestorer(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = if (isTv) 100.dp else 24.dp),
            ) {
                // Action buttons (no top header text; 预览 pinned at trailing edge)
                item("ss-assets-actions") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().focusRestorer(),
                    ) {
                        ScreensaverIconActionButton(
                            icon = Icons.Outlined.CloudDownload,
                            label = if (vm.screensaverDownloading) "下载中…" else "下载默认素材",
                            selected = images.isEmpty() && videos.isEmpty(),
                            onClick = { vm.screensaverPickerOpen = true },
                        )
                        ScreensaverIconActionButton(
                            icon = Icons.Outlined.AddPhotoAlternate,
                            label = "上传图片",
                            onClick = { vm.requestMediaPicker(MediaPickerRequest.SCREENSAVER_IMAGE) },
                        )
                        ScreensaverIconActionButton(
                            icon = Icons.Outlined.VideoCall,
                            label = "上传视频",
                            onClick = { vm.requestMediaPicker(MediaPickerRequest.SCREENSAVER_VIDEO) },
                        )
                        Spacer(Modifier.weight(1f))
                        ScreensaverIconActionButton(
                            icon = Icons.Outlined.PlayArrow,
                            label = "预览",
                            selected = true,
                            onClick = vm::enterScreensaver,
                        )
                    }
                }

                // Screensaver Mode Floating Popup Dropdown (zero layout shift!) + Live Selected Media Thumbnail Preview + Tide Download Progress
                item("ss-mode-card") {
                    var modeCardFocused by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlass(shape = RoundedCornerShape(18.dp), isLight = d.isLight, focused = false)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(
                            "屏保模式",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = d.textColor,
                        )
                        FloatingDropdownTrigger(
                            selected = sp.mode,
                            options = ScreensaverMode.entries,
                            labelOf = { it.label },
                            onSelect = { m -> vm.updateScreensaverPrefs { it.copy(mode = m) } },
                        )
                        ScreensaverModeThumbnailPreview(
                            item = previewItem,
                            badge = previewBadge,
                            isVideoMode = sp.mode == ScreensaverMode.SINGLE_VIDEO || sp.mode == ScreensaverMode.VIDEO_PLAYLIST,
                        )
                        Spacer(Modifier.weight(1f))
                        if (vm.screensaverDownloading) {
                            TideProgressCard(
                                progress = vm.screensaverDownloadPercent,
                                title = vm.screensaverDownloadTitle,
                                modifier = Modifier.width(176.dp).height(76.dp),
                            )
                        }
                    }
                }

                // Image assets row (default shows up to 5; click header to open full gallery)
                item("ss-img-header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SettingsHeader("图片（${images.size}）")
                        if (images.isNotEmpty()) {
                            PillButton(
                                text = if (images.size > 5) "全部 ${images.size} 张 ›" else "管理图片 ›",
                                onClick = { galleryIsVideo = false },
                            )
                        }
                    }
                }
                item("ss-img-row") {
                    if (images.isEmpty()) {
                        Text("暂无图片，可点击上方「下载默认素材」或「上传图片」。", style = MaterialTheme.typography.bodySmall, color = d.dimTextColor)
                    } else {
                        val previewImages = images.take(5)
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 8.dp),
                            modifier = Modifier.fillMaxWidth().focusRestorer().horizontalFadingEdge(22.dp),
                        ) {
                            items(previewImages.indices.toList(), key = { idx -> previewImages[idx].id }) { idx ->
                                val img = previewImages[idx]
                                val isSingleSelected = sp.mode == ScreensaverMode.SINGLE_IMAGE &&
                                    effectiveSelectedImage?.filePath == img.filePath
                                val isSlideshowLead = sp.mode == ScreensaverMode.IMAGE_SLIDESHOW && idx == 0
                                val isActive = isSingleSelected || isSlideshowLead
                                ScreensaverMediaCard(
                                    item = img,
                                    selected = isActive,
                                    badgeText = when {
                                        isSingleSelected -> "已选中"
                                        isSlideshowLead -> "轮播首图"
                                        else -> null
                                    },
                                    onClick = {
                                        vm.updateScreensaverPrefs { it.copy(selectedImagePath = img.filePath) }
                                        vm.showToast("已选中图片「${img.name}」")
                                    },
                                    onLongClick = { vm.deleteScreensaverItem(img) },
                                )
                            }
                        }
                    }
                }

                // Video assets row (default shows up to 5; click header to open full gallery)
                item("ss-vid-header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SettingsHeader("视频（${videos.size}）")
                        if (videos.isNotEmpty()) {
                            PillButton(
                                text = if (videos.size > 5) "全部 ${videos.size} 条 ›" else "管理视频 ›",
                                onClick = { galleryIsVideo = true },
                            )
                        }
                    }
                }
                item("ss-vid-row") {
                    if (videos.isEmpty()) {
                        Text("暂无视频，可点击上方「下载默认素材」或「上传视频」。", style = MaterialTheme.typography.bodySmall, color = d.dimTextColor)
                    } else {
                        val previewVideos = videos.take(5)
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 8.dp),
                            modifier = Modifier.fillMaxWidth().focusRestorer().horizontalFadingEdge(22.dp),
                        ) {
                            items(previewVideos.indices.toList(), key = { idx -> previewVideos[idx].id }) { idx ->
                                val vid = previewVideos[idx]
                                val isSingleSelected = sp.mode == ScreensaverMode.SINGLE_VIDEO &&
                                    effectiveSelectedVideo?.filePath == vid.filePath
                                val isPlaylistLead = sp.mode == ScreensaverMode.VIDEO_PLAYLIST && idx == 0
                                val isActive = isSingleSelected || isPlaylistLead
                                ScreensaverMediaCard(
                                    item = vid,
                                    selected = isActive,
                                    badgeText = when {
                                        isSingleSelected -> "已选中"
                                        isPlaylistLead -> "轮播首条"
                                        else -> null
                                    },
                                    onClick = {
                                        vm.updateScreensaverPrefs { it.copy(selectedVideoPath = vid.filePath) }
                                        vm.showToast("已选中视频「${vid.name}」")
                                    },
                                    onLongClick = { vm.deleteScreensaverItem(vid) },
                                )
                            }
                        }
                    }
                }

                // 屏保设置: 2-column grid with Popup dropdowns (zero layout shift!) + date/time toggles
                item("ss-play-header") { SettingsHeader("屏保设置") }
                item("ss-params-row-1") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScreensaverStepperCard(
                            label = "图片轮播时长",
                            valueText = "${sp.slideshowIntervalSec} 秒",
                            canDecrease = sp.slideshowIntervalSec > 1,
                            canIncrease = sp.slideshowIntervalSec < 300,
                            onDecrease = {
                                vm.updateScreensaverPrefs {
                                    it.copy(slideshowIntervalSec = (it.slideshowIntervalSec - 1).coerceAtLeast(1))
                                }
                            },
                            onIncrease = {
                                vm.updateScreensaverPrefs {
                                    it.copy(slideshowIntervalSec = (it.slideshowIntervalSec + 1).coerceAtMost(300))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        DropdownSettingCard(
                            label = "视频画面比例",
                            selected = sp.videoScale,
                            options = ScreensaverVideoScale.entries,
                            labelOf = { it.label },
                            onSelect = { scale -> vm.updateScreensaverPrefs { it.copy(videoScale = scale) } },
                            modifier = Modifier.weight(1f).height(64.dp),
                        )
                    }
                }
                item("ss-params-row-2") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScreensaverToggleCard(
                            label = "视频声音",
                            checked = sp.videoSoundEnabled,
                            statusText = if (sp.videoSoundEnabled) "已开启" else "静音",
                            onToggle = {
                                vm.updateScreensaverPrefs { it.copy(videoSoundEnabled = !it.videoSoundEnabled) }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        ScreensaverStepperCard(
                            label = "无操作进屏保",
                            valueText = if (sp.idleTimeoutMin == 0) "关闭" else "${sp.idleTimeoutMin} 分钟",
                            canDecrease = sp.idleTimeoutMin > 0,
                            canIncrease = sp.idleTimeoutMin < 180,
                            onDecrease = {
                                vm.updateScreensaverPrefs {
                                    it.copy(idleTimeoutMin = (it.idleTimeoutMin - 1).coerceAtLeast(0))
                                }
                            },
                            onIncrease = {
                                vm.updateScreensaverPrefs {
                                    it.copy(idleTimeoutMin = (it.idleTimeoutMin + 1).coerceAtMost(180))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item("ss-params-row-3") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScreensaverToggleCard(
                            label = "时间",
                            checked = sp.showTime,
                            statusText = if (sp.showTime) "是" else "否",
                            onToggle = { vm.updateScreensaverPrefs { it.copy(showTime = !it.showTime) } },
                            modifier = Modifier.weight(1f),
                        )
                        ScreensaverToggleCard(
                            label = "日期",
                            checked = sp.showDate,
                            statusText = if (sp.showDate) "是" else "否",
                            onToggle = { vm.updateScreensaverPrefs { it.copy(showDate = !it.showDate) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item("ss-params-row-4") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScreensaverToggleCard(
                            label = "农历",
                            checked = sp.showLunar,
                            statusText = if (sp.showLunar) "是" else "否",
                            onToggle = { vm.updateScreensaverPrefs { it.copy(showLunar = !it.showLunar) } },
                            modifier = Modifier.weight(1f),
                        )
                        ScreensaverToggleCard(
                            label = "节气/节日",
                            checked = sp.showFestival,
                            statusText = if (sp.showFestival) "是" else "否",
                            onToggle = { vm.updateScreensaverPrefs { it.copy(showFestival = !it.showFestival) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item("ss-params-row-5") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DropdownSettingCard(
                            label = "时间日期位置",
                            selected = sp.clockPosition,
                            options = ScreensaverClockPosition.entries,
                            labelOf = { it.label },
                            onSelect = { pos -> vm.updateScreensaverPrefs { it.copy(clockPosition = pos) } },
                            modifier = Modifier.weight(1f).height(64.dp),
                        )
                        Spacer(Modifier.weight(1f))
                    }
                }

                // 日期布局: 5 built-in clock/date layout styles side-by-side with live preview reacting to toggles
                item("ss-layout-header") { SettingsHeader("日期布局") }
                item("ss-layout-row") {
                    val layouts = ScreensaverClockLayout.entries
                    val layoutRequesters = remember(layouts.size) { List(layouts.size) { FocusRequester() } }
                    Row(
                        modifier = Modifier.fillMaxWidth().focusRestorer(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        layouts.forEachIndexed { idx, style ->
                            val selected = sp.clockLayout == style
                            TvSurface(
                                onClick = { vm.updateScreensaverPrefs { it.copy(clockLayout = style) } },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(112.dp)
                                    .focusRequester(layoutRequesters[idx])
                                    .onPreviewKeyEvent { e ->
                                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when {
                                            e.key == Key.DirectionLeft && idx == 0 -> {
                                                runCatching { layoutRequesters.last().requestFocus() }
                                                true
                                            }
                                            e.key == Key.DirectionRight && idx == layoutRequesters.lastIndex -> {
                                                runCatching { layoutRequesters.first().requestFocus() }
                                                true
                                            }
                                            else -> false
                                        }
                                    },
                                shape = RoundedCornerShape(14.dp),
                                specularSheen = true,
                                liquidGlassEligible = false,
                                container = Color(0xFF131826),
                                focusedContainer = Color(0xFF1D263B),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    Color(0xFF111827),
                                                    accent.copy(alpha = if (selected) 0.34f else 0.16f),
                                                ),
                                            ),
                                        )
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) accent else d.glassBorderColor,
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Box(
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        ScreensaverClockDisplay(
                                            layout = style,
                                            snapshot = previewSnap,
                                            showTime = sp.showTime,
                                            showDate = sp.showDate,
                                            showLunar = sp.showLunar,
                                            showFestival = sp.showFestival,
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            compact = true,
                                            accentColor = accent,
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (selected) {
                                            Image(
                                                imageVector = Icons.Outlined.CheckCircle,
                                                contentDescription = null,
                                                colorFilter = ColorFilter.tint(accent),
                                                modifier = Modifier.size(13.dp),
                                            )
                                        }
                                        Text(
                                            style.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (selected) accent else Color(0xCCFFFFFF),
                                            maxLines = 1,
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
    if (vm.screensaverPickerOpen) {
        ScreensaverAssetPickerDialog(
            vm = vm,
            onDismiss = { vm.screensaverPickerOpen = false },
        )
    }
}

/**
 * Interactive thumbnail picker modal for selecting default screensaver images (5) and videos (6)
 * with 1080p vs Original quality switching and exact file size labels.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScreensaverAssetPickerDialog(
    vm: AppViewModel,
    onDismiss: () -> Unit,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    val images = remember { BUILTIN_SCREENSAVER_ASSETS.filterNot { it.isVideo } }
    val videos = remember { BUILTIN_SCREENSAVER_ASSETS.filter { it.isVideo } }
    var videoQuality by remember { mutableStateOf(ScreensaverVideoQuality.HD_1080P) }
    // Key = "${asset.id}|${quality.name}"
    val selectedKeys = remember { mutableStateMapOf<String, Pair<BuiltinScreensaverAsset, ScreensaverVideoQuality>>() }
    val selectedList = selectedKeys.values.toList()
    val totalSelectedBytes = selectedList.sumOf { (asset, q) -> asset.sizeBytesFor(q) }
    // Force recomposition when local downloads update
    val localImgCount = vm.screensaverImages.size
    val localVidCount = vm.screensaverVideos.size

    fun keyOf(asset: BuiltinScreensaverAsset, q: ScreensaverVideoQuality): String =
        if (asset.isVideo) "${asset.id}|${q.name}" else asset.id

    fun toggleAsset(asset: BuiltinScreensaverAsset, q: ScreensaverVideoQuality) {
        val k = keyOf(asset, q)
        if (selectedKeys.containsKey(k)) {
            selectedKeys.remove(k)
        } else {
            selectedKeys[k] = asset to q
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xA6070B14))
                .padding(horizontal = 36.dp, vertical = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .fillMaxHeight(0.94f)
                    .liquidGlass(shape = RoundedCornerShape(22.dp), isLight = d.isLight)
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "选择默认素材",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = d.textColor,
                    )
                    Text(
                        if (selectedList.isEmpty()) {
                            "点击缩略图勾选需要下载的素材"
                        } else {
                            "已选 ${selectedList.size} 项 · ${formatScreensaverSize(totalSelectedBytes)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selectedList.isEmpty()) d.dimTextColor else accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(
                        text = "全选图片",
                        onClick = {
                            images.forEach { img ->
                                if (!vm.screensaverRepo.isAssetDownloaded(img, ScreensaverVideoQuality.ORIGINAL)) {
                                    selectedKeys[keyOf(img, ScreensaverVideoQuality.ORIGINAL)] = img to ScreensaverVideoQuality.ORIGINAL
                                }
                            }
                        },
                    )
                    PillButton(
                        text = "清空",
                        onClick = { selectedKeys.clear() },
                    )
                    PillButton(
                        text = if (vm.screensaverDownloading) "下载中…" else "下载选中 (${selectedList.size})",
                        selected = selectedList.isNotEmpty(),
                        onClick = {
                            if (selectedList.isNotEmpty() && !vm.screensaverDownloading) {
                                vm.downloadSelectedScreensavers(selectedList)
                                selectedKeys.clear()
                                onDismiss()
                            } else if (selectedList.isEmpty()) {
                                vm.showToast("请先勾选要下载的素材")
                            }
                        },
                    )
                    PillButton(text = "关闭", onClick = onDismiss)
                }

                if (vm.screensaverDownloadProgress.isNotEmpty()) {
                    Text(
                        vm.screensaverDownloadProgress,
                        style = MaterialTheme.typography.bodySmall,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Scrollable body: 5 Images + 6 Videos (with 1080p / 原画 switcher)
                CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.35f)) {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().focusRestorer(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 14.dp),
                    ) {
                        item("picker-img-header") {
                            SettingsHeader("图片（${images.size}）")
                        }
                        item("picker-img-row") {
                            Row(
                                modifier = Modifier.fillMaxWidth().focusRestorer(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                images.forEach { img ->
                                    val q = ScreensaverVideoQuality.ORIGINAL
                                    val downloaded = remember(localImgCount, img.id) {
                                        vm.screensaverRepo.isAssetDownloaded(img, q)
                                    }
                                    val chosen = selectedKeys.containsKey(keyOf(img, q))
                                    ScreensaverAssetPickCard(
                                        asset = img,
                                        quality = q,
                                        selected = chosen,
                                        downloaded = downloaded,
                                        onToggle = { toggleAsset(img, q) },
                                        modifier = Modifier.weight(1f).height(114.dp),
                                    )
                                }
                            }
                        }

                        item("picker-vid-header") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SettingsHeader("视频（${videos.size}）")
                                Spacer(Modifier.width(4.dp))
                                ScreensaverVideoQuality.entries.forEach { tier ->
                                    val active = videoQuality == tier
                                    val tierTotal = videos.sumOf { it.sizeBytesFor(tier) }
                                    PillButton(
                                        text = if (tier == ScreensaverVideoQuality.HD_1080P) {
                                            "1080p 高清 (${formatScreensaverSize(tierTotal)})"
                                        } else {
                                            "原画 (${formatScreensaverSize(tierTotal)})"
                                        },
                                        selected = active,
                                        onClick = { videoQuality = tier },
                                    )
                                }
                            }
                        }

                        val videoRows = videos.chunked(3)
                        videoRows.forEachIndexed { rowIdx, rowItems ->
                            item("picker-vid-row-$rowIdx") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    rowItems.forEach { vid ->
                                        val downloaded = remember(localVidCount, vid.id, videoQuality) {
                                            vm.screensaverRepo.isAssetDownloaded(vid, videoQuality)
                                        }
                                        val chosen = selectedKeys.containsKey(keyOf(vid, videoQuality))
                                        ScreensaverAssetPickCard(
                                            asset = vid,
                                            quality = videoQuality,
                                            selected = chosen,
                                            downloaded = downloaded,
                                            onToggle = { toggleAsset(vid, videoQuality) },
                                            modifier = Modifier.weight(1f).height(132.dp),
                                        )
                                    }
                                    repeat(3 - rowItems.size) {
                                        Spacer(Modifier.weight(1f))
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

@Composable
private fun ScreensaverAssetPickCard(
    asset: BuiltinScreensaverAsset,
    quality: ScreensaverVideoQuality,
    selected: Boolean,
    downloaded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    var thumbIdx by remember(asset.id) { mutableIntStateOf(0) }
    val thumbUrl = asset.thumbUrls.getOrElse(thumbIdx) { asset.thumbUrls.last() }
    val sizeText = formatScreensaverSize(asset.sizeBytesFor(quality))

    TvSurface(
        onClick = onToggle,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        specularSheen = true,
        liquidGlassEligible = false,
        container = Color(0xFF131926),
        focusedContainer = Color(0xFF1E283D),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = when {
                        selected -> accent
                        downloaded -> Color(0xFF10B981)
                        else -> d.glassBorderColor
                    },
                    shape = RoundedCornerShape(14.dp),
                ),
        ) {
            AsyncImage(
                model = thumbUrl,
                contentDescription = asset.title,
                contentScale = ContentScale.Crop,
                onError = {
                    if (thumbIdx < asset.thumbUrls.lastIndex) {
                        thumbIdx++
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            // Subtle bottom legibility gradient
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0x22000000), Color.Transparent, Color(0xCC000000)),
                        ),
                    ),
            )
            // Top-left quality / file size pill
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .background(Color(0xB30B101B), RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (asset.isVideo) {
                    Text(
                        quality.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (quality == ScreensaverVideoQuality.ORIGINAL) Color(0xFFF5C451) else accent,
                        maxLines = 1,
                    )
                    Text("·", style = MaterialTheme.typography.labelSmall, color = Color(0x99FFFFFF))
                }
                Text(
                    sizeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                )
            }
            // Top-right selection / downloaded badge
            if (selected) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .background(accent, RoundedCornerShape(50))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Image(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(12.dp),
                    )
                    Text("已选", style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
                }
            } else if (downloaded) {
                Text(
                    "已下载",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .background(Color(0xD910B981), RoundedCornerShape(50))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            // Center play icon for videos
            if (asset.isVideo) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(30.dp)
                        .background(Color(0x88000000), CircleShape)
                        .border(1.dp, Color(0x99FFFFFF), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            // Bottom filename label (exact filename without extension)
            Text(
                asset.title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
internal fun ScreensaverIconActionButton(
    icon: ImageVector,
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    TvSurface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        container = if (selected) accent.copy(alpha = if (d.isLight) 0.20f else 0.28f) else d.surfaceColor,
        focusedContainer = if (selected) accent.copy(alpha = if (d.isLight) 0.30f else 0.42f) else d.focusFillColor,
        specularSheen = true,
    ) {
        Row(
            modifier = Modifier
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) accent.copy(alpha = 0.85f) else d.glassBorderColor,
                    shape = RoundedCornerShape(50),
                )
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Image(
                imageVector = icon,
                contentDescription = null,
                colorFilter = ColorFilter.tint(if (selected) accent else d.textColor),
                modifier = Modifier.size(18.dp),
            )
            Text(
                label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = d.textColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ScreensaverModeThumbnailPreview(
    item: ScreensaverItem?,
    badge: String,
    isVideoMode: Boolean,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    val thumbPath = item?.let { it.thumbnailPath.ifBlank { if (!it.isVideo) it.filePath else "" } }.orEmpty()
    val hasThumbFile = remember(thumbPath) { thumbPath.isNotBlank() && File(thumbPath).exists() }

    Box(
        modifier = Modifier
            .size(width = 136.dp, height = 74.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = if (d.isLight) 0.16f else 0.24f),
                        d.surfaceHighColor,
                    ),
                ),
            )
            .border(1.5.dp, if (item != null) accent.copy(alpha = 0.85f) else d.glassBorderColor, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (item == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Image(
                    imageVector = if (isVideoMode) Icons.Outlined.PlayCircle else Icons.Outlined.Image,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(d.dimTextColor),
                    modifier = Modifier.size(20.dp),
                )
                Text("暂无素材", style = MaterialTheme.typography.labelSmall, color = d.dimTextColor)
            }
        } else {
            if (hasThumbFile) {
                AsyncImage(
                    model = File(thumbPath),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (item.isVideo) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(Color(0x88000000), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .background(accent.copy(alpha = 0.90f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(
                    badge,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                )
            }
            Text(
                item.name,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))),
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun ScreensaverMediaCard(
    item: ScreensaverItem,
    selected: Boolean,
    badgeText: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    val thumbPath = item.thumbnailPath.ifBlank { if (!item.isVideo) item.filePath else "" }
    val hasThumbFile = remember(thumbPath) { thumbPath.isNotBlank() && File(thumbPath).exists() }

    TvSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.size(width = 172.dp, height = 98.dp),
        shape = RoundedCornerShape(14.dp),
        specularSheen = true,
        container = if (selected) accent.copy(alpha = 0.20f) else d.surfaceColor,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            d.surfaceHighColor,
                            accent.copy(alpha = if (d.isLight) 0.14f else 0.26f),
                        ),
                    ),
                )
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) accent else d.glassBorderColor,
                    shape = RoundedCornerShape(14.dp),
                ),
        ) {
            if (hasThumbFile) {
                AsyncImage(
                    model = File(thumbPath),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (selected) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(accent.copy(alpha = 0.14f)),
                )
            }
            if (item.isVideo) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                        .background(Color(0x88000000), CircleShape)
                        .border(1.2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (badgeText != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(accent, RoundedCornerShape(50))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Image(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
            Text(
                item.name,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                if (selected) accent.copy(alpha = 0.78f) else Color(0xBD000000),
                            ),
                        ),
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun ScreensaverStepperCard(
    label: String,
    valueText: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    var cardFocused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .height(64.dp)
            .liquidGlass(shape = RoundedCornerShape(14.dp), isLight = d.isLight, focused = false)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = d.textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TvSurface(
            onClick = { if (canDecrease) onDecrease() },
            shape = CircleShape,
            modifier = Modifier.size(34.dp),
            container = d.surfaceHighColor,
            focusedContainer = accent.copy(alpha = if (d.isLight) 0.25f else 0.35f),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .border(1.dp, d.glassBorderColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    imageVector = Icons.Outlined.Remove,
                    contentDescription = "减少",
                    colorFilter = ColorFilter.tint(if (canDecrease) d.textColor else d.faintTextColor),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(
            valueText,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.width(66.dp),
        )
        TvSurface(
            onClick = { if (canIncrease) onIncrease() },
            shape = CircleShape,
            modifier = Modifier.size(34.dp),
            container = d.surfaceHighColor,
            focusedContainer = accent.copy(alpha = if (d.isLight) 0.25f else 0.35f),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .border(1.dp, d.glassBorderColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "增加",
                    colorFilter = ColorFilter.tint(if (canIncrease) d.textColor else d.faintTextColor),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ScreensaverToggleCard(
    label: String,
    checked: Boolean,
    statusText: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val d = LocalTvDisplay.current
    TvSurface(
        onClick = onToggle,
        modifier = modifier.height(64.dp),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = d.textColor,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(statusText, style = MaterialTheme.typography.bodySmall, color = d.dimTextColor)
            LiquidGooeySwitch(checked = checked)
        }
    }
}
