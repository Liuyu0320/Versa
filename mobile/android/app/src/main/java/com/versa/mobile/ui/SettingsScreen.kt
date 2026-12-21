package com.versa.mobile.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Mode
import com.versa.mobile.core.TvSettings
import com.versa.mobile.core.TvUpdate
import com.versa.mobile.core.WebLoginSite
import com.versa.mobile.ui.theme.LocalAccent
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Brand card
        item("brand") {
            Surface(shape = RoundedCornerShape(18.dp), color = VersaColors.surfaceCard, modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Image(
                        painterResource(com.versa.mobile.R.drawable.ic_versa_logo),
                        contentDescription = "Versa",
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)),
                    )
                    Column(Modifier.weight(1f)) {
                        Text("Versa", style = MaterialTheme.typography.headlineSmall, color = VersaColors.text)
                        Text(appVersionLine(), style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                    }
                    OutlinedButton(onClick = vm::checkUpdate, shape = RoundedCornerShape(20.dp)) {
                        Text(updateShortLabel(vm.update))
                    }
                }
            }
        }

        vm.update.release?.let { release ->
            item("update-card") { UpdateStatusCard(vm, vm.update, release) }
        }

        // Network & companion
        item("net-group") {
            SettingsGroupCard("网络与跨端互联") {
                SettingClickRow("海外代理", s.proxyUrl.ifBlank { "跟随系统" }) { vm.proxyDialogOpen = true }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow(
                    "桌面 / NAS 伴侣",
                    when {
                        vm.companion.online -> "已连接 · ${vm.companion.peerName}"
                        vm.companion.paired -> "已配对（离线）"
                        else -> "未配对"
                    },
                    valueColor = if (vm.companion.online) VersaColors.ok else VersaColors.textDim,
                ) { vm.companionSheetOpen = true }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow("TVBox 片源管理", "内置聚合源 · 订阅 · 网盘") { vm.openTvboxSources() }
            }
        }

        // Playback & Display
        item("playback-group") {
            val effectiveDefault = if (s.defaultMode in hidden) ModeGroup.visibleModes(hidden).firstOrNull() ?: s.defaultMode else s.defaultMode
            SettingsGroupCard("通用与播放") {
                SettingClickRow("默认启动平台", vm.modeInfo(effectiveDefault).label) {
                    set { it.copy(defaultMode = nextDefaultMode(it.defaultMode, hidden)) }
                }
                HorizontalDivider(color = VersaColors.outline)
                SettingToggleRow("自动连播下一集", s.autoplayNext) { set { it.copy(autoplayNext = !it.autoplayNext) } }
                HorizontalDivider(color = VersaColors.outline)
                SettingToggleRow("自动跳过片头片尾", s.skipIntroOutro) { set { it.copy(skipIntroOutro = !it.skipIntroOutro) } }
                HorizontalDivider(color = VersaColors.outline)
                SettingToggleRow("OLED 纯黑背景", s.oledPureBlack) { set { it.copy(oledPureBlack = !it.oledPureBlack) } }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow("短视频偏好清晰度", s.preferredQuality.ifEmpty { "自动" }) {
                    set { it.copy(preferredQuality = cycle(PREFERRED_QUALITIES, it.preferredQuality)) }
                }
                HorizontalDivider(color = VersaColors.outline)
                SettingToggleRow("刷短视频时跳过直播", s.skipLive) { set { it.copy(skipLive = !it.skipLive) } }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow("TikTok 内容地区", s.tiktokRegion) {
                    set { it.copy(tiktokRegion = cycle(TIKTOK_REGIONS, it.tiktokRegion)) }
                }
            }
        }

        // Danmaku & Subtitles
        item("danmaku-group") {
            SettingsGroupCard("弹幕与字幕") {
                SettingToggleRow("开启弹幕", s.danmakuEnabled) { set { it.copy(danmakuEnabled = !it.danmakuEnabled) } }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow("弹幕密度", pct(s.danmakuDensity)) {
                    set { it.copy(danmakuDensity = cycle(listOf(0.3f, 0.6f, 1f), it.danmakuDensity)) }
                }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow("弹幕字号", pct(s.danmakuFontScale)) {
                    set { it.copy(danmakuFontScale = cycle(listOf(0.8f, 1f, 1.2f, 1.4f), it.danmakuFontScale)) }
                }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow("弹幕不透明度", pct(s.danmakuOpacity)) {
                    set { it.copy(danmakuOpacity = cycle(listOf(0.5f, 0.7f, 0.85f, 1f), it.danmakuOpacity)) }
                }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow("弹幕显示区域", "顶部 ${pct(s.danmakuArea)}") {
                    set { it.copy(danmakuArea = cycle(listOf(0.25f, 0.35f, 0.5f, 1f), it.danmakuArea)) }
                }
                HorizontalDivider(color = VersaColors.outline)
                SettingToggleRow("开启字幕", s.subtitlesEnabled) { set { it.copy(subtitlesEnabled = !it.subtitlesEnabled) } }
                HorizontalDivider(color = VersaColors.outline)
                SettingToggleRow("中英双语字幕", s.subtitlesBilingual) { set { it.copy(subtitlesBilingual = !it.subtitlesBilingual) } }
                HorizontalDivider(color = VersaColors.outline)
                SettingClickRow("字幕字号", pct(s.subtitleFontScale)) {
                    set { it.copy(subtitleFontScale = cycle(listOf(0.8f, 1f, 1.2f, 1.5f), it.subtitleFontScale)) }
                }
            }
        }

        // Accounts
        val accountModes = Mode.entries.filter { it != Mode.TVBOX && it !in hidden }
        item("accounts-header") {
            Text("平台账号", style = MaterialTheme.typography.titleMedium, color = LocalAccent.current)
        }
        items(accountModes, key = { "acct-${it.id}" }) { m ->
            val info = vm.modeInfo(m)
            val signedIn = vm.isSignedIn(m)
            val account = vm.accountName(m)
            val subtitle = when {
                signedIn -> account.ifBlank { "已登录" }
                m == Mode.LIVE -> "未导入 · 点击粘贴虎牙/斗鱼 Cookie"
                WebLoginSite.forMode(m) != null -> "未登录 · 点击网页登录"
                else -> "未登录 · 点击扫码 / 授权登录"
            }
            Surface(
                onClick = { if (signedIn) logoutTarget = m else vm.startLogin(m, preferWeb = true) },
                shape = RoundedCornerShape(14.dp),
                color = VersaColors.surfaceCard,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Image(painterResource(m.icon), contentDescription = null, modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(info.label, style = MaterialTheme.typography.titleSmall, color = VersaColors.text)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = if (signedIn) VersaColors.ok else VersaColors.textDim)
                    }
                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = VersaColors.textFaint)
                }
            }
        }

        // Platform visibility
        item("platforms-manage") {
            SettingsGroupCard("平台显隐管理") {
                SettingClickRow(
                    "管理已启用平台",
                    "${Mode.entries.size - hidden.size} / ${Mode.entries.size} 个启用",
                ) { managePlatformsExpanded = !managePlatformsExpanded }
                if (managePlatformsExpanded) {
                    Mode.entries.forEach { m ->
                        HorizontalDivider(color = VersaColors.outline)
                        SettingToggleRow(vm.modeInfo(m).label, m !in hidden) { vm.toggleModeVisibility(m) }
                    }
                }
            }
        }

        item("spacer") { Spacer(Modifier.height(16.dp)) }
    }

    logoutTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { logoutTarget = null },
            containerColor = VersaColors.surface,
            title = { Text("退出 ${vm.modeInfo(m).label}？", color = VersaColors.text) },
            text = { Text("当前账号：${vm.accountName(m).ifBlank { "已登录" }}", color = VersaColors.textDim) },
            confirmButton = {
                TextButton(onClick = { logoutTarget = null; vm.logout(m) }) { Text("退出登录", color = VersaColors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { logoutTarget = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SettingsGroupCard(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = LocalAccent.current)
        Surface(shape = RoundedCornerShape(16.dp), color = VersaColors.surfaceCard, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun SettingClickRow(
    label: String,
    value: String,
    valueColor: Color = VersaColors.textDim,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor)
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = VersaColors.textFaint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}

private fun updateShortLabel(u: UpdateUi): String = when (u) {
    UpdateUi.Idle -> "检查更新"
    UpdateUi.Checking -> "检查中…"
    is UpdateUi.Latest -> "已是最新"
    is UpdateUi.Found -> "有新版本"
    is UpdateUi.Downloading -> "下载中"
    is UpdateUi.Ready -> "去安装"
    is UpdateUi.Failed -> "重试"
}

@Composable
private fun UpdateStatusCard(vm: MobileViewModel, u: UpdateUi, release: TvUpdate) {
    Surface(shape = RoundedCornerShape(16.dp), color = VersaColors.surfaceCard, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("发现新版本 v${release.latest}（当前 v${release.current}）", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
            if (release.notes.isNotBlank()) {
                Text(plainNotes(release.notes), style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
            }
            when (u) {
                is UpdateUi.Downloading -> {
                    val frac = if (u.total > 0) (u.done.toFloat() / u.total).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(), color = LocalAccent.current)
                    Text(
                        if (u.total > 0) "${(frac * 100).toInt()}%" else "正在下载…",
                        style = MaterialTheme.typography.bodySmall,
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
                else -> "下载并更新" to vm::downloadUpdate
            }
            Button(
                onClick = action,
                colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(btnText) }
        }
    }
}
