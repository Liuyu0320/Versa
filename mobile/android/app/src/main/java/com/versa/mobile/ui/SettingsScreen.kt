package com.versa.mobile.ui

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Mode
import com.versa.mobile.core.TvSettings
import com.versa.mobile.core.TvUpdate
import com.versa.mobile.core.WebLoginSite
import com.versa.mobile.ui.theme.VersaColors

private val PREFERRED_QUALITIES = listOf("", "4K", "2K", "1080P", "720P", "540P")
private val TIKTOK_REGIONS = listOf("US", "JP", "GB", "SG", "TW", "KR", "DE")

private fun <T> cycle(options: List<T>, current: T): T = options[(options.indexOf(current) + 1).mod(options.size)]
private fun pct(v: Float) = "${(v * 100).toInt()}%"

internal fun nextDefaultMode(current: Mode, hiddenModes: Set<Mode>): Mode {
    val visible = ModeGroup.visibleModes(hiddenModes)
    if (visible.isEmpty()) return current
    val idx = visible.indexOf(current)
    return if (idx < 0) visible.first() else visible[(idx + 1).mod(visible.size)]
}

@Composable
fun SettingsScreen(vm: MobileViewModel) {
    val s = vm.settings
    val hidden = vm.hiddenModes
    var logoutTarget by remember { mutableStateOf<Mode?>(null) }
    var managePlatformsExpanded by remember { mutableStateOf(false) }

    fun set(t: (TvSettings) -> TvSettings) = vm.updateSettings(t)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Apple iOS Settings Large Title
        item("large-title") {
            Text("设置", style = MaterialTheme.typography.displaySmall, color = VersaColors.text)
        }

        // Apple ID–style Top Brand Profile + Software Update Card
        item("brand-update") {
            CupertinoSettingsGroup {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Image(
                        painterResource(com.versa.mobile.R.drawable.ic_versa_logo),
                        contentDescription = "Versa",
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(13.dp)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Versa", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                        Text(appVersionLine(), style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                    }
                }
                CupertinoHairline(insetStart = 58.dp)
                CupertinoSettingRow(
                    label = "软件更新",
                    value = updateShortLabel(vm.update),
                    icon = Icons.Outlined.SystemUpdate,
                    iconBg = VersaColors.systemBlue,
                    badgeCount = if (vm.hasAvailableUpdate) 1 else 0,
                    valueColor = if (vm.hasAvailableUpdate) VersaColors.systemBlue else VersaColors.textDim,
                    onClick = { vm.checkUpdate(silent = false) },
                )
            }
        }

        // Inline Software Update detail card (shown when update found, downloading, ready, or failed)
        val upd = vm.update
        if (upd.release != null || upd is UpdateUi.Failed || upd is UpdateUi.Latest) {
            item("update-detail") {
                when {
                    upd.release != null -> UpdateStatusCard(vm, upd, upd.release!!)
                    upd is UpdateUi.Latest -> CupertinoNoticeCard("当前已是最新版本 v${upd.version}（已同步 GitHub Releases）", VersaColors.ok)
                    upd is UpdateUi.Failed -> CupertinoNoticeCard(upd.message, VersaColors.danger)
                }
            }
        }

        // Network & Companion & Sources
        item("net-group") {
            CupertinoSettingsGroup("网络与片源") {
                CupertinoSettingRow(
                    label = "海外代理",
                    value = s.proxyUrl.ifBlank { "跟随系统" },
                    icon = Icons.Outlined.Language,
                    iconBg = VersaColors.systemIndigo,
                    onClick = { vm.proxyDialogOpen = true },
                )
                CupertinoHairline(insetStart = 58.dp)
                CupertinoSettingRow(
                    label = "桌面 / NAS 伴侣",
                    value = when {
                        vm.companion.online -> "已连接 · ${vm.companion.peerName}"
                        vm.companion.paired -> "已配对（离线）"
                        else -> "未配对"
                    },
                    icon = Icons.Outlined.Devices,
                    iconBg = VersaColors.ok,
                    valueColor = if (vm.companion.online) VersaColors.ok else VersaColors.textDim,
                    onClick = { vm.companionSheetOpen = true },
                )
                CupertinoHairline(insetStart = 58.dp)
                CupertinoSettingRow(
                    label = "TVBox 片源管理",
                    value = "聚合源 · 订阅 · 网盘",
                    icon = Icons.Outlined.Storage,
                    iconBg = VersaColors.warn,
                    onClick = vm::openTvboxSources,
                )
            }
        }

        // Playback & Display
        item("playback-group") {
            val effectiveDefault = if (s.defaultMode in hidden) ModeGroup.visibleModes(hidden).firstOrNull() ?: s.defaultMode else s.defaultMode
            CupertinoSettingsGroup("通用与播放") {
                CupertinoSettingRow(
                    label = "默认启动平台",
                    value = vm.modeInfo(effectiveDefault).label,
                    icon = Icons.Outlined.PlayCircleOutline,
                    iconBg = VersaColors.systemPink,
                    onClick = { set { it.copy(defaultMode = nextDefaultMode(it.defaultMode, hidden)) } },
                )
                CupertinoHairline(insetStart = 16.dp)
                CupertinoToggleRow("自动连播下一集", s.autoplayNext) { set { it.copy(autoplayNext = !it.autoplayNext) } }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoToggleRow("自动跳过片头片尾", s.skipIntroOutro) { set { it.copy(skipIntroOutro = !it.skipIntroOutro) } }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoToggleRow("OLED 纯黑背景", s.oledPureBlack) { set { it.copy(oledPureBlack = !it.oledPureBlack) } }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoSettingRow("短视频偏好清晰度", s.preferredQuality.ifEmpty { "自动" }) {
                    set { it.copy(preferredQuality = cycle(PREFERRED_QUALITIES, it.preferredQuality)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoToggleRow("刷短视频时跳过直播", s.skipLive) { set { it.copy(skipLive = !it.skipLive) } }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoSettingRow("TikTok 内容地区", s.tiktokRegion) {
                    set { it.copy(tiktokRegion = cycle(TIKTOK_REGIONS, it.tiktokRegion)) }
                }
            }
        }

        // Danmaku & Subtitles
        item("danmaku-group") {
            CupertinoSettingsGroup("弹幕与字幕") {
                CupertinoToggleRow("开启弹幕", s.danmakuEnabled, icon = Icons.Outlined.Subtitles, iconBg = VersaColors.systemPurple) {
                    set { it.copy(danmakuEnabled = !it.danmakuEnabled) }
                }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoSettingRow("弹幕密度", pct(s.danmakuDensity)) {
                    set { it.copy(danmakuDensity = cycle(listOf(0.3f, 0.6f, 1f), it.danmakuDensity)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoSettingRow("弹幕字号", pct(s.danmakuFontScale)) {
                    set { it.copy(danmakuFontScale = cycle(listOf(0.8f, 1f, 1.2f, 1.4f), it.danmakuFontScale)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoSettingRow("弹幕不透明度", pct(s.danmakuOpacity)) {
                    set { it.copy(danmakuOpacity = cycle(listOf(0.5f, 0.7f, 0.85f, 1f), it.danmakuOpacity)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoSettingRow("弹幕显示区域", "顶部 ${pct(s.danmakuArea)}") {
                    set { it.copy(danmakuArea = cycle(listOf(0.25f, 0.35f, 0.5f, 1f), it.danmakuArea)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoToggleRow("开启字幕", s.subtitlesEnabled) { set { it.copy(subtitlesEnabled = !it.subtitlesEnabled) } }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoToggleRow("中英双语字幕", s.subtitlesBilingual) { set { it.copy(subtitlesBilingual = !it.subtitlesBilingual) } }
                CupertinoHairline(insetStart = 16.dp)
                CupertinoSettingRow("字幕字号", pct(s.subtitleFontScale)) {
                    set { it.copy(subtitleFontScale = cycle(listOf(0.8f, 1f, 1.2f, 1.5f), it.subtitleFontScale)) }
                }
            }
        }

        // Accounts in one clean iOS inset grouped section
        val accountModes = Mode.entries.filter { it != Mode.TVBOX && it !in hidden }
        item("accounts-group") {
            CupertinoSettingsGroup("平台账号") {
                accountModes.forEachIndexed { idx, m ->
                    val info = vm.modeInfo(m)
                    val signedIn = vm.isSignedIn(m)
                    val account = vm.accountName(m)
                    val subtitle = when {
                        signedIn -> account.ifBlank { "已登录" }
                        m == Mode.LIVE -> "粘贴虎牙/斗鱼 Cookie"
                        WebLoginSite.forMode(m) != null -> "网页登录"
                        else -> "扫码 / 授权登录"
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { if (signedIn) logoutTarget = m else vm.startLogin(m, preferWeb = true) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(painterResource(m.icon), contentDescription = null, modifier = Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)))
                        Text(info.label, style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = if (signedIn) VersaColors.ok else VersaColors.textDim)
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = VersaColors.textFaint, modifier = Modifier.size(18.dp))
                    }
                    if (idx < accountModes.lastIndex) {
                        CupertinoHairline(insetStart = 56.dp)
                    }
                }
            }
        }

        // Platform visibility
        item("platforms-manage") {
            CupertinoSettingsGroup("平台显隐管理") {
                CupertinoSettingRow(
                    label = "管理已启用平台",
                    value = "${Mode.entries.size - hidden.size} / ${Mode.entries.size}",
                    icon = Icons.Outlined.Tune,
                    iconBg = VersaColors.systemTeal,
                    onClick = { managePlatformsExpanded = !managePlatformsExpanded },
                )
                if (managePlatformsExpanded) {
                    Mode.entries.forEach { m ->
                        CupertinoHairline(insetStart = 16.dp)
                        CupertinoToggleRow(vm.modeInfo(m).label, m !in hidden) { vm.toggleModeVisibility(m) }
                    }
                }
            }
        }
    }

    logoutTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { logoutTarget = null },
            containerColor = VersaColors.surfaceCard,
            title = { Text("退出 ${vm.modeInfo(m).label}？", color = VersaColors.text) },
            text = { Text("当前账号：${vm.accountName(m).ifBlank { "已登录" }}", color = VersaColors.textDim) },
            confirmButton = {
                TextButton(onClick = { logoutTarget = null; vm.logout(m) }) { Text("退出登录", color = VersaColors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { logoutTarget = null }) { Text("取消", color = VersaColors.systemBlue) }
            },
        )
    }
}

@Composable
private fun CupertinoSettingsGroup(title: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = VersaColors.textDim,
                modifier = Modifier.padding(start = 14.dp),
            )
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = VersaColors.surfaceCard,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(14.dp)),
        ) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun CupertinoSettingRow(
    label: String,
    value: String,
    icon: ImageVector? = null,
    iconBg: Color = VersaColors.systemBlue,
    badgeCount: Int = 0,
    valueColor: Color = VersaColors.textDim,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            CupertinoIconBadge(icon = icon, backgroundColor = iconBg)
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
        if (badgeCount > 0) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(VersaColors.danger),
                contentAlignment = Alignment.Center,
            ) {
                Text(badgeCount.toString(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
            }
        }
        if (value.isNotBlank()) {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor)
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = VersaColors.textFaint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun CupertinoToggleRow(
    label: String,
    checked: Boolean,
    icon: ImageVector? = null,
    iconBg: Color = VersaColors.systemBlue,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            CupertinoIconBadge(icon = icon, backgroundColor = iconBg)
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = VersaColors.ok,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = VersaColors.surfaceHigh,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun CupertinoNoticeCard(message: String, tint: Color) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.14f),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tint,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
        )
    }
}

private fun updateShortLabel(u: UpdateUi): String = when (u) {
    UpdateUi.Idle -> "检查更新"
    UpdateUi.Checking -> "正在检查…"
    is UpdateUi.Latest -> "已是最新"
    is UpdateUi.Found -> "v${u.update.latest}"
    is UpdateUi.Downloading -> "下载中…"
    is UpdateUi.Ready -> "准备安装"
    is UpdateUi.Failed -> "重试"
}

@Composable
private fun UpdateStatusCard(vm: MobileViewModel, u: UpdateUi, release: TvUpdate) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = VersaColors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, VersaColors.systemBlue.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CupertinoIconBadge(Icons.Outlined.SystemUpdate, VersaColors.systemBlue, size = 32.dp)
                Column(Modifier.weight(1f)) {
                    Text("Versa v${release.latest} 可供更新", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                    Text("当前版本 v${release.current} · 来源 GitHub Releases", style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim)
                }
            }
            if (release.notes.isNotBlank()) {
                Text(plainNotes(release.notes), style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
            }
            when (u) {
                is UpdateUi.Downloading -> {
                    val frac = if (u.total > 0) (u.done.toFloat() / u.total).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                        color = VersaColors.systemBlue,
                        trackColor = VersaColors.surfaceHigh,
                    )
                    Text(
                        if (u.total > 0) "正在从 GitHub 下载… ${(frac * 100).toInt()}%" else "正在下载安装包…",
                        style = MaterialTheme.typography.labelSmall,
                        color = VersaColors.textDim,
                    )
                }
                is UpdateUi.Ready -> if (u.needsPermission) {
                    Text("请在系统设置中允许 Versa 安装未知应用，返回后将自动继续。", style = MaterialTheme.typography.bodySmall, color = VersaColors.warn)
                }
                is UpdateUi.Failed -> Text(u.message, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger)
                else -> Unit
            }
            val (btnText, action) = when (u) {
                is UpdateUi.Downloading -> "取消下载" to vm::cancelUpdate
                is UpdateUi.Ready -> when {
                    u.needsPermission -> "前往开启权限" to vm::allowInstalls
                    u.installing -> "准备安装中…" to {}
                    else -> "立即安装" to vm::installUpdate
                }
                is UpdateUi.Failed -> "重试下载" to vm::downloadUpdate
                else -> "下载并安装更新" to vm::downloadUpdate
            }
            Button(
                onClick = action,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (u is UpdateUi.Downloading) VersaColors.surfaceHigh else VersaColors.systemBlue,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(44.dp),
            ) { Text(btnText, fontWeight = FontWeight.SemiBold) }
        }
    }
}
