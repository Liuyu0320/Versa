package com.versa.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.cast.FanqieCastMode
import com.versa.mobile.cast.transportStateLabel
import com.versa.mobile.core.CastDevice
import com.versa.mobile.core.Mode
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors

/**
 * Floating Cast control bar displayed above the bottom navigation bar whenever
 * a TV cast session is active, allowing the user to browse freely inside Versa
 * or return from other apps and control TV playback in one tap.
 */
@Composable
fun MiniCastBar(vm: MobileViewModel) {
    val cast = vm.cast
    if (!cast.active) return
    val st = cast.status
    val accent = LocalAccent.current
    val isImage = st.mediaKind == "image"

    Surface(
        color = VersaColors.surfaceCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(16.dp))
            .clickable { vm.openCastRemote() },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(accent.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.CastConnected, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "投屏中 · ${cast.deviceName}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    st.title.ifBlank { transportStateLabel(st.transportState, isImage) },
                    style = MaterialTheme.typography.labelSmall,
                    color = VersaColors.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!isImage) {
                IconButton(onClick = vm::castTogglePlayPause) {
                    Icon(
                        if (cast.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = "播放/暂停",
                        tint = accent,
                    )
                }
            }
            IconButton(onClick = vm::stopCast) {
                Icon(Icons.Outlined.Close, contentDescription = "断开投屏", tint = VersaColors.textDim)
            }
        }
    }
}

/**
 * Compact status pill shown inside video/short/audio players while actively
 * casting to a TV, reminding the user that background app switching is safe.
 */
@Composable
fun InPlayerCastBanner(vm: MobileViewModel, modifier: Modifier = Modifier) {
    val cast = vm.cast
    if (!cast.active) return
    Surface(
        onClick = vm::openCastRemote,
        shape = RoundedCornerShape(20.dp),
        color = Color(0xCC111520),
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.CastConnected, contentDescription = null, tint = LocalAccent.current, modifier = Modifier.size(18.dp))
            Text(
                "已投屏至「${cast.deviceName}」· 可切后台用其他软件 · 点此控制",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastDevicePickerSheet(vm: MobileViewModel) {
    val cast = vm.cast
    if (!cast.pickerOpen) return
    val accent = LocalAccent.current
    var manualOpen by remember { mutableStateOf(false) }
    var manualUrl by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = vm::closeCastSheets,
        containerColor = VersaColors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Tv, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("投屏到电视", style = MaterialTheme.typography.titleLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
                if (cast.scanning) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                TextButton(onClick = vm::scanCastDevices, enabled = !cast.scanning) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (cast.scanning) "搜索中…" else "重新扫描")
                }
            }

            // Reassurance badge about background survival
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "投屏后由后台保活引擎持续传输，可自由切换微信、浏览器等其他软件，电视播放不会中断。",
                    style = MaterialTheme.typography.bodySmall,
                    color = VersaColors.text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }

            // Fanqie Novel dual cast mode selector (only when casting from Reader)
            if (cast.fanqieCastingChapter) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("番茄小说投屏模式", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FanqieCastMode.entries.forEach { mode ->
                            FilterChip(
                                selected = cast.fanqieMode == mode,
                                onClick = { vm.setFanqieCastMode(mode) },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                    Text(cast.fanqieMode.subtitle, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim)
                }
            }

            if (cast.busy) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                    Text("正在准备流媒体并连接电视…", style = MaterialTheme.typography.bodyMedium, color = VersaColors.text)
                }
            }

            if (cast.devices.isNotEmpty()) {
                LazyColumn(
                    Modifier.fillMaxWidth().height((cast.devices.size.coerceAtMost(5) * 68).dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(cast.devices, key = { it.id.ifBlank { it.controlUrl } }) { dev ->
                        val isCurrent = cast.active && cast.status.device?.id == dev.id
                        CastDeviceRow(
                            device = dev,
                            active = isCurrent,
                            enabled = !cast.busy,
                            onClick = { vm.castCurrentTo(dev) },
                        )
                    }
                }
            } else if (!cast.scanning) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = VersaColors.surfaceCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            cast.scanError.ifBlank { "暂未发现局域网内的投屏电视" },
                            style = MaterialTheme.typography.titleSmall,
                            color = VersaColors.text,
                        )
                        Text(
                            "1. 确认手机和电视连接到同一 Wi-Fi\n" +
                                "2. 电视端打开系统投屏 / 乐播投屏 / 当贝投屏 / Kodi\n" +
                                "3. 若路由器开启了 AP 隔离，请关闭或使用下方手动地址连接",
                            style = MaterialTheme.typography.bodySmall,
                            color = VersaColors.textDim,
                        )
                    }
                }
            }

            // Manual UPnP device URL fallback for multicast-restricted routers
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { manualOpen = !manualOpen }) {
                    Text(if (manualOpen) "收起手动连接" else "找不到电视？手动输入地址")
                }
                if (cast.active) {
                    TextButton(onClick = { vm.openCastRemote() }) {
                        Text("打开遥控器", color = accent)
                    }
                }
            }

            if (manualOpen) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manualUrl,
                        onValueChange = { manualUrl = it },
                        label = { Text("电视 UPnP 描述地址") },
                        placeholder = { Text("例如 192.168.1.50:49152/description.xml") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { vm.probeManualCastDevice(manualUrl) },
                        enabled = manualUrl.isNotBlank() && !cast.busy,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("连接并投屏")
                    }
                }
            }
        }
    }
}

@Composable
private fun CastDeviceRow(
    device: CastDevice,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val accent = LocalAccent.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = if (active) accent.copy(alpha = 0.18f) else VersaColors.surfaceCard,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                if (active) Icons.Outlined.CastConnected else Icons.Outlined.Tv,
                contentDescription = null,
                tint = if (active) accent else VersaColors.text,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    device.name.ifBlank { device.host.ifBlank { "智能电视" } },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (active) accent else VersaColors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOf(device.manufacturer, device.modelName, device.host)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, maxLines = 1)
                }
            }
            if (active) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = "投屏中", tint = accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastRemoteSheet(vm: MobileViewModel) {
    val cast = vm.cast
    if (!cast.remoteOpen || !cast.active) return
    val st = cast.status
    val accent = LocalAccent.current
    val isImage = st.mediaKind == "image"
    val isFanqie = st.source == Mode.FANQIE
    val hasEpisodes = (vm.playback.session?.episodes?.size ?: 0) > 1 || (vm.playbackQueue?.cards?.size ?: 0) > 1

    var draggingSeek by remember { mutableStateOf(false) }
    var seekSliderVal by remember { mutableFloatStateOf(st.positionSec.toFloat()) }
    LaunchedEffect(st.positionSec, draggingSeek) {
        if (!draggingSeek) seekSliderVal = st.positionSec.toFloat()
    }

    var draggingVol by remember { mutableStateOf(false) }
    var volSliderVal by remember { mutableFloatStateOf(st.volume.toFloat()) }
    LaunchedEffect(st.volume, draggingVol) {
        if (!draggingVol) volSliderVal = st.volume.toFloat()
    }

    ModalBottomSheet(
        onDismissRequest = vm::closeCastSheets,
        containerColor = VersaColors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(accent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.CastConnected, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(cast.deviceName, style = MaterialTheme.typography.titleLarge, color = VersaColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        transportStateLabel(st.transportState, isImage) + " · 后台保活运行中",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                    )
                }
            }

            // Title card
            Surface(shape = RoundedCornerShape(14.dp), color = VersaColors.surfaceCard, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        st.title.ifBlank { "正在投屏" },
                        style = MaterialTheme.typography.titleMedium,
                        color = VersaColors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val platform = st.source?.fallbackLabel.orEmpty()
                    val sub = listOf(platform, st.subtitle).filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotEmpty()) {
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim, maxLines = 1)
                    }
                    if (st.error.isNotBlank()) {
                        Text(st.error, style = MaterialTheme.typography.labelSmall, color = VersaColors.warn)
                    }
                }
            }

            // Seek slider for VOD video / audio
            if (!isImage && !st.isLive && st.durationSec > 0) {
                Column {
                    Slider(
                        value = seekSliderVal.coerceIn(0f, st.durationSec.toFloat().coerceAtLeast(1f)),
                        onValueChange = {
                            draggingSeek = true
                            seekSliderVal = it
                        },
                        onValueChangeFinished = {
                            draggingSeek = false
                            vm.castSeekTo(seekSliderVal.toInt())
                        },
                        valueRange = 0f..st.durationSec.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(seekSliderVal.toLong()), style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim)
                        Text(formatTime(st.durationSec.toLong()), style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim)
                    }
                }
            }

            // Transport controls
            if (isImage && isFanqie) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { vm.turnChapter(-1, atEnd = false) }, modifier = Modifier.weight(1f)) {
                        Text("上一章")
                    }
                    Button(
                        onClick = { vm.turnChapter(+1) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("下一章")
                    }
                }
            } else if (!isImage) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasEpisodes || isFanqie) {
                        IconButton(onClick = { if (isFanqie) vm.turnChapter(-1, atEnd = false) else vm.castStepEpisode(-1) }) {
                            Icon(Icons.Outlined.SkipPrevious, contentDescription = "上一集", tint = VersaColors.text, modifier = Modifier.size(28.dp))
                        }
                    }
                    if (!st.isLive) {
                        IconButton(onClick = { vm.castSeekBy(-15) }) {
                            Icon(Icons.Outlined.Replay10, contentDescription = "快退 15 秒", tint = VersaColors.text, modifier = Modifier.size(28.dp))
                        }
                    }
                    Surface(
                        onClick = vm::castTogglePlayPause,
                        shape = CircleShape,
                        color = accent,
                        modifier = Modifier.size(60.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (cast.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = "播放/暂停",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }
                    if (!st.isLive) {
                        IconButton(onClick = { vm.castSeekBy(+15) }) {
                            Icon(Icons.Outlined.Forward10, contentDescription = "快进 15 秒", tint = VersaColors.text, modifier = Modifier.size(28.dp))
                        }
                    }
                    if (hasEpisodes || isFanqie) {
                        IconButton(onClick = { if (isFanqie) vm.turnChapter(+1) else vm.castStepEpisode(+1) }) {
                            Icon(Icons.Outlined.SkipNext, contentDescription = "下一集", tint = VersaColors.text, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }

            // TV volume slider when RenderingControl is supported
            if (st.canVolume && !isImage) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = vm::castToggleMute) {
                        Icon(
                            if (st.muted || volSliderVal <= 0f) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = "静音",
                            tint = VersaColors.text,
                        )
                    }
                    Slider(
                        value = volSliderVal.coerceIn(0f, 100f),
                        onValueChange = {
                            draggingVol = true
                            volSliderVal = it
                        },
                        onValueChangeFinished = {
                            draggingVol = false
                            vm.castSetVolume(volSliderVal.toInt())
                        },
                        valueRange = 0f..100f,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                    )
                    Text("${volSliderVal.toInt()}%", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                }
            }

            // Bottom action buttons
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { vm.openCastPicker(fromReader = isFanqie) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("切换电视")
                }
                Button(
                    onClick = vm::stopCast,
                    colors = ButtonDefaults.buttonColors(containerColor = VersaColors.danger),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("断开投屏")
                }
            }
        }
    }
}
