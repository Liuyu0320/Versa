package com.versa.mobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Mode
import com.versa.mobile.core.TvSettings
import com.versa.mobile.core.TvUpdate
import com.versa.mobile.core.WebLoginSite
import com.versa.mobile.ui.theme.AppThemeStyle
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

/**
 * Compact, layered "我的 / 设置" hub modeled after Bilibili & Tencent Video:
 * - Main screen shows profile summary + 4 quick-action tiles + 2 concise grouped menus.
 * - Every detailed category opens a dedicated sub-page instead of dumping 35+ rows flat.
 */
@Composable
fun SettingsScreen(vm: MobileViewModel) {
    AnimatedContent(
        targetState = vm.settingsSubPage,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(AppleOffsetSpring) { it } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(AppleOffsetSpring) { -it / 4 } + fadeOut(tween(150)))
            } else {
                (slideInHorizontally(AppleOffsetSpring) { -it / 4 } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(AppleOffsetSpring) { it } + fadeOut(tween(150)))
            }
        },
        label = "settingsSubPage",
    ) { subPage ->
        if (subPage == null) {
            SettingsMainMenu(vm)
        } else {
            SettingsSubPageContainer(vm, subPage)
        }
    }
}

@Composable
private fun SettingsMainMenu(vm: MobileViewModel) {
    val s = vm.settings
    val hidden = vm.hiddenModes
    val accent = LocalAccent.current
    val signedInCount = Mode.entries.count { it != Mode.TVBOX && vm.isSignedIn(it) }
    val subCount = vm.sources.valueOrNull?.subscriptions?.size ?: 0
    val effectiveDefault = if (s.defaultMode in hidden) ModeGroup.visibleModes(hidden).firstOrNull() ?: s.defaultMode else s.defaultMode

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Profile / App Header Card
        item("header") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = VersaColors.surfaceCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(16.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { vm.openSettingsSubPage(SettingsSubPage.UPDATE) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Image(
                        painterResource(com.versa.mobile.R.drawable.ic_versa_logo),
                        contentDescription = "Versa",
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(13.dp)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Versa", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                            if (vm.hasAvailableUpdate) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(VersaColors.danger)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text("有新版本", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                            }
                        }
                        Text(
                            "${appVersionLine()} · $subCount 套片源 · $signedInCount 个账号已登录",
                            style = MaterialTheme.typography.bodySmall,
                            color = VersaColors.textDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = VersaColors.textFaint, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Bilibili / Tencent-style 4-tile Quick Action Bar
        item("quick-grid") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = VersaColors.surfaceCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(14.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    QuickActionTile(
                        icon = Icons.Outlined.Storage,
                        label = "片源管理",
                        sub = if (subCount > 0) "${subCount}套" else "一键导入",
                        tint = VersaColors.warn,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.openSettingsSubPage(SettingsSubPage.SOURCES) },
                    )
                    QuickActionTile(
                        icon = Icons.Outlined.AccountCircle,
                        label = "平台账号",
                        sub = "${signedInCount}已登录",
                        tint = VersaColors.systemPink,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.openSettingsSubPage(SettingsSubPage.ACCOUNTS) },
                    )
                    QuickActionTile(
                        icon = Icons.Outlined.Devices,
                        label = "桌面伴侣",
                        sub = if (vm.companion.online) "已在线" else if (vm.companion.paired) "离线" else "未配对",
                        tint = if (vm.companion.online) VersaColors.ok else VersaColors.systemBlue,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.companionSheetOpen = true },
                    )
                    QuickActionTile(
                        icon = if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                        label = "电视投屏",
                        sub = if (vm.cast.active) "投屏中" else "去连接",
                        tint = if (vm.cast.active) accent else VersaColors.systemTeal,
                        modifier = Modifier.weight(1f),
                        onClick = { if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker() },
                    )
                }
            }
        }

        // Collapsed Group 1: Preferences (each opens its own clean sub-page)
        item("group-pref") {
            SettingsCardGroup("外观与偏好") {
                SettingsMenuRow(
                    label = "外观与主题风格",
                    value = vm.themeStyle.title,
                    icon = Icons.Outlined.Palette,
                    iconBg = VersaColors.systemPurple,
                    onClick = { vm.openSettingsSubPage(SettingsSubPage.THEME) },
                )
                CupertinoHairline(insetStart = 54.dp)
                SettingsMenuRow(
                    label = "播放与画面",
                    value = "${vm.modeInfo(effectiveDefault).label} · ${s.preferredQuality.ifEmpty { "自动画质" }}",
                    icon = Icons.Outlined.PlayCircleOutline,
                    iconBg = VersaColors.systemPink,
                    onClick = { vm.openSettingsSubPage(SettingsSubPage.PLAYBACK) },
                )
                CupertinoHairline(insetStart = 54.dp)
                SettingsMenuRow(
                    label = "弹幕与字幕",
                    value = if (s.danmakuEnabled) "弹幕已开启" else "弹幕已关闭",
                    icon = Icons.Outlined.Subtitles,
                    iconBg = VersaColors.systemIndigo,
                    onClick = { vm.openSettingsSubPage(SettingsSubPage.DANMAKU) },
                )
                CupertinoHairline(insetStart = 54.dp)
                SettingsMenuRow(
                    label = "平台显隐管理",
                    value = "已启用 ${Mode.entries.size - hidden.size}/${Mode.entries.size}",
                    icon = Icons.Outlined.Tune,
                    iconBg = VersaColors.systemTeal,
                    onClick = { vm.openSettingsSubPage(SettingsSubPage.PLATFORMS) },
                )
            }
        }

        // Collapsed Group 2: Network & System
        item("group-sys") {
            SettingsCardGroup("网络与系统") {
                SettingsMenuRow(
                    label = "海外代理与伴侣",
                    value = s.proxyUrl.ifBlank { "代理跟随系统" },
                    icon = Icons.Outlined.Language,
                    iconBg = VersaColors.systemIndigo,
                    onClick = { vm.openSettingsSubPage(SettingsSubPage.NETWORK) },
                )
                CupertinoHairline(insetStart = 54.dp)
                SettingsMenuRow(
                    label = "软件更新与关于",
                    value = updateShortLabel(vm.update),
                    icon = Icons.Outlined.SystemUpdate,
                    iconBg = VersaColors.systemBlue,
                    badgeCount = if (vm.hasAvailableUpdate) 1 else 0,
                    valueColor = if (vm.hasAvailableUpdate) VersaColors.systemBlue else VersaColors.textDim,
                    onClick = { vm.openSettingsSubPage(SettingsSubPage.UPDATE) },
                )
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    sub: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = VersaColors.text, maxLines = 1)
        Text(sub, style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SettingsSubPageContainer(vm: MobileViewModel, page: SettingsSubPage) {
    Column(Modifier.fillMaxSize()) {
        // Sub-page top navigation bar
        Row(
            Modifier
                .fillMaxWidth()
                .background(VersaColors.surface)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.openSettingsSubPage(null) }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回设置", tint = VersaColors.text)
            }
            Text(page.title, style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
        }
        CupertinoHairline()

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                SettingsSubPage.THEME -> ThemeSubPage(vm)
                SettingsSubPage.SOURCES -> TvboxSourcesPane(vm)
                SettingsSubPage.ACCOUNTS -> AccountsSubPage(vm)
                SettingsSubPage.PLAYBACK -> PlaybackSubPage(vm)
                SettingsSubPage.DANMAKU -> DanmakuSubPage(vm)
                SettingsSubPage.PLATFORMS -> PlatformsSubPage(vm)
                SettingsSubPage.NETWORK -> NetworkSubPage(vm)
                SettingsSubPage.UPDATE -> UpdateSubPage(vm)
            }
        }
    }
}

@Composable
private fun ThemeSubPage(vm: MobileViewModel) {
    val current = vm.themeStyle
    val lightThemes = remember { AppThemeStyle.entries.filter { it.isLight } }
    val darkThemes = remember { AppThemeStyle.entries.filter { !it.isLight } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("hint") {
            Text(
                "提供 5 套亮色日间主题与 4 套深色暗夜主题，点击立即生效并自动记忆。",
                style = MaterialTheme.typography.bodySmall,
                color = VersaColors.textDim,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        item("light-header") {
            Text("亮色主题（日间清爽）", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        }
        lightThemes.forEach { style ->
            item(style.id) { ThemeOptionCard(style, selected = style == current) { vm.setAppTheme(style) } }
        }
        item("dark-header") {
            Text("深色主题（暗夜沉浸）", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        }
        darkThemes.forEach { style ->
            item(style.id) { ThemeOptionCard(style, selected = style == current) { vm.setAppTheme(style) } }
        }
    }
}

@Composable
private fun ThemeOptionCard(style: AppThemeStyle, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = VersaColors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (selected) 1.5.dp else 0.5.dp,
                color = if (selected) style.previewAccent else VersaColors.glassBorder,
                shape = RoundedCornerShape(14.dp),
            ),
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(style.palette.ground)
                    .border(0.8.dp, style.palette.outline, RoundedCornerShape(10.dp)),
            ) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(20.dp)
                        .background(style.palette.surfaceCard),
                )
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(style.previewAccent),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(style.title, style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                Text(style.subtitle, style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
            }
            if (selected) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = "当前主题", tint = style.previewAccent, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun PlaybackSubPage(vm: MobileViewModel) {
    val s = vm.settings
    val hidden = vm.hiddenModes
    val effectiveDefault = if (s.defaultMode in hidden) ModeGroup.visibleModes(hidden).firstOrNull() ?: s.defaultMode else s.defaultMode
    fun set(t: (TvSettings) -> TvSettings) = vm.updateSettings(t)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SettingsCardGroup("通用播放") {
                SettingsMenuRow("默认启动平台", vm.modeInfo(effectiveDefault).label) {
                    set { it.copy(defaultMode = nextDefaultMode(it.defaultMode, hidden)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                SettingsToggleRow("自动连播下一集", s.autoplayNext) { set { it.copy(autoplayNext = !it.autoplayNext) } }
                CupertinoHairline(insetStart = 16.dp)
                SettingsToggleRow("自动跳过片头片尾", s.skipIntroOutro) { set { it.copy(skipIntroOutro = !it.skipIntroOutro) } }
                CupertinoHairline(insetStart = 16.dp)
                SettingsToggleRow("OLED 纯黑背景", s.oledPureBlack) { set { it.copy(oledPureBlack = !it.oledPureBlack) } }
            }
        }
        item {
            SettingsCardGroup("短视频与海外") {
                SettingsMenuRow("短视频偏好清晰度", s.preferredQuality.ifEmpty { "自动" }) {
                    set { it.copy(preferredQuality = cycle(PREFERRED_QUALITIES, it.preferredQuality)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                SettingsToggleRow("刷短视频时跳过直播", s.skipLive) { set { it.copy(skipLive = !it.skipLive) } }
                CupertinoHairline(insetStart = 16.dp)
                SettingsMenuRow("TikTok 内容地区", s.tiktokRegion) {
                    set { it.copy(tiktokRegion = cycle(TIKTOK_REGIONS, it.tiktokRegion)) }
                }
            }
        }
    }
}

@Composable
private fun DanmakuSubPage(vm: MobileViewModel) {
    val s = vm.settings
    fun set(t: (TvSettings) -> TvSettings) = vm.updateSettings(t)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SettingsCardGroup("弹幕设置") {
                SettingsToggleRow("开启实时弹幕", s.danmakuEnabled) { set { it.copy(danmakuEnabled = !it.danmakuEnabled) } }
                CupertinoHairline(insetStart = 16.dp)
                SettingsMenuRow("弹幕密度", pct(s.danmakuDensity)) {
                    set { it.copy(danmakuDensity = cycle(listOf(0.3f, 0.6f, 1f), it.danmakuDensity)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                SettingsMenuRow("弹幕字号", pct(s.danmakuFontScale)) {
                    set { it.copy(danmakuFontScale = cycle(listOf(0.8f, 1f, 1.2f, 1.4f), it.danmakuFontScale)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                SettingsMenuRow("弹幕不透明度", pct(s.danmakuOpacity)) {
                    set { it.copy(danmakuOpacity = cycle(listOf(0.5f, 0.7f, 0.85f, 1f), it.danmakuOpacity)) }
                }
                CupertinoHairline(insetStart = 16.dp)
                SettingsMenuRow("弹幕显示区域", "顶部 ${pct(s.danmakuArea)}") {
                    set { it.copy(danmakuArea = cycle(listOf(0.25f, 0.35f, 0.5f, 1f), it.danmakuArea)) }
                }
            }
        }
        item {
            SettingsCardGroup("字幕设置") {
                SettingsToggleRow("开启字幕", s.subtitlesEnabled) { set { it.copy(subtitlesEnabled = !it.subtitlesEnabled) } }
                CupertinoHairline(insetStart = 16.dp)
                SettingsToggleRow("中英双语字幕", s.subtitlesBilingual) { set { it.copy(subtitlesBilingual = !it.subtitlesBilingual) } }
                CupertinoHairline(insetStart = 16.dp)
                SettingsMenuRow("字幕字号", pct(s.subtitleFontScale)) {
                    set { it.copy(subtitleFontScale = cycle(listOf(0.8f, 1f, 1.2f, 1.5f), it.subtitleFontScale)) }
                }
            }
        }
    }
}

@Composable
private fun AccountsSubPage(vm: MobileViewModel) {
    var logoutTarget by remember { mutableStateOf<Mode?>(null) }
    val accountModes = Mode.entries.filter { it != Mode.TVBOX }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SettingsCardGroup("全部平台账号（也可通过桌面伴侣一键同步）") {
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
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(painterResource(m.icon), contentDescription = null, modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)))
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
                TextButton(onClick = { logoutTarget = null }) { Text("取消", color = VersaColors.textDim) }
            },
        )
    }
}

@Composable
private fun PlatformsSubPage(vm: MobileViewModel) {
    val hidden = vm.hiddenModes
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SettingsCardGroup("控制首页顶部栏显示的平台") {
                Mode.entries.forEachIndexed { idx, m ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { vm.toggleModeVisibility(m) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(painterResource(m.icon), contentDescription = null, modifier = Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)))
                        Text(vm.modeInfo(m).label, style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
                        Switch(
                            checked = m !in hidden,
                            onCheckedChange = { vm.toggleModeVisibility(m) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = LocalAccent.current,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = VersaColors.surfaceHigh,
                                uncheckedBorderColor = Color.Transparent,
                            ),
                        )
                    }
                    if (idx < Mode.entries.lastIndex) {
                        CupertinoHairline(insetStart = 54.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkSubPage(vm: MobileViewModel) {
    val s = vm.settings
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SettingsCardGroup("网络连接与同步") {
                SettingsMenuRow(
                    label = "海外平台代理",
                    value = s.proxyUrl.ifBlank { "跟随系统" },
                    icon = Icons.Outlined.Language,
                    iconBg = VersaColors.systemIndigo,
                    onClick = { vm.proxyDialogOpen = true },
                )
                CupertinoHairline(insetStart = 54.dp)
                SettingsMenuRow(
                    label = "桌面 / NAS 伴侣同步",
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
            }
        }
    }
}

@Composable
private fun UpdateSubPage(vm: MobileViewModel) {
    val upd = vm.update
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = VersaColors.surfaceCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(16.dp)),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Image(
                        painterResource(com.versa.mobile.R.drawable.ic_versa_logo),
                        contentDescription = "Versa",
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)),
                    )
                    Text("Versa 安卓手机版", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                    Text(appVersionLine(), style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                    Text("远程更新源：github.com/Liuyu0320/Versa", style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint)
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { vm.checkUpdate(silent = false) },
                        enabled = upd !is UpdateUi.Checking && upd !is UpdateUi.Downloading,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Text(if (upd is UpdateUi.Checking) "正在检查 GitHub 更新…" else "立即检查更新", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        item {
            when {
                upd.release != null -> UpdateStatusCard(vm, upd, upd.release!!)
                upd is UpdateUi.Latest -> SettingsNoticeCard("当前已是最新版本 v${upd.version}（已同步 GitHub Releases）", VersaColors.ok)
                upd is UpdateUi.Failed -> SettingsNoticeCard(upd.message, VersaColors.danger)
                else -> Unit
            }
        }
    }
}

@Composable
private fun SettingsCardGroup(title: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = VersaColors.textDim,
                modifier = Modifier.padding(start = 6.dp),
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
private fun SettingsMenuRow(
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
            .padding(horizontal = 14.dp, vertical = 13.dp),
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
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(VersaColors.danger),
                contentAlignment = Alignment.Center,
            ) {
                Text(badgeCount.toString(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
            }
        }
        if (value.isNotBlank()) {
            Text(value, style = MaterialTheme.typography.bodySmall, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = VersaColors.textFaint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = VersaColors.text, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = LocalAccent.current,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = VersaColors.surfaceHigh,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun SettingsNoticeCard(message: String, tint: Color) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = tint.copy(alpha = 0.14f),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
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
    is UpdateUi.Found -> "发现 v${u.update.latest}"
    is UpdateUi.Downloading -> "下载中…"
    is UpdateUi.Ready -> "准备安装"
    is UpdateUi.Failed -> "重试"
}

@Composable
private fun UpdateStatusCard(vm: MobileViewModel, u: UpdateUi, release: TvUpdate) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = VersaColors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, VersaColors.systemBlue.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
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
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(42.dp),
            ) { Text(btnText, fontWeight = FontWeight.SemiBold) }
        }
    }
}
