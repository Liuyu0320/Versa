package com.versa.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.ToastLevel
import com.versa.mobile.player.LongPlayerScreen
import com.versa.mobile.player.ShortFeedScreen
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import com.versa.mobile.ui.theme.VersaMobileTheme
import com.versa.mobile.ui.theme.accentOf

val LocalEnterPip = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
fun AppRoot(vm: MobileViewModel) {
    val accent = accentOf(vm.mode, vm.modeInfo())
    val view = LocalView.current
    val keepAwake = vm.playback.isPlaying && !vm.playback.isAudioSession &&
        (vm.topOverlay is OverlayRoute.LongPlayer || vm.topOverlay == OverlayRoute.ShortFeed)
    DisposableEffect(view, keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }
    VersaMobileTheme(accent = accent, oledBlack = vm.settings.oledPureBlack) {
        CompositionLocalProvider(
            LocalImageLoader provides vm.imageLoader,
            LocalCoverUrl provides vm::coverUrl,
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                when (val c = vm.core) {
                    CoreUi.Starting -> LoadingView("正在启动 Versa 核心引擎…")
                    is CoreUi.Missing -> CoreProblemScreen(
                        title = "安装包缺少核心引擎（libversa_core.so）",
                        detail = "请使用完整构建流程（scripts/build-android-mobile.sh 或 GitHub Actions）重新打包。\n\n${c.reason}",
                        onRetry = vm::startCore,
                    )
                    is CoreUi.Failed -> CoreProblemScreen("内核启动失败", c.message, vm::startCore)
                    is CoreUi.Crashed -> CoreProblemScreen("内核上次启动时意外中止", c.report, vm::startCore, monospace = true)
                    CoreUi.Ready -> MobileMainContent(vm)
                }

                // Floating toast notification
                ToastBanner(
                    toast = vm.toast,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .safeDrawingPadding()
                        .padding(bottom = if (vm.topOverlay == null) 92.dp else 24.dp),
                )
            }
        }
    }
}

@Composable
private fun MobileMainContent(vm: MobileViewModel) {
    val accent = LocalAccent.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column(Modifier.fillMaxWidth()) {
                if (vm.cast.active) {
                    MiniCastBar(vm)
                }
                if (vm.hasMiniAudioBar) {
                    MiniAudioBar(vm)
                }
                NavigationBar(containerColor = VersaColors.surface, tonalElevation = 0.dp) {
                    HomeTab.entries.forEach { t ->
                        val icon = when (t) {
                            HomeTab.BROWSE -> Icons.Outlined.Explore
                            HomeTab.SEARCH -> Icons.Outlined.Search
                            HomeTab.HISTORY -> Icons.Outlined.History
                            HomeTab.SETTINGS -> Icons.Outlined.Person
                        }
                        NavigationBarItem(
                            selected = vm.tab == t,
                            onClick = { vm.selectTab(t) },
                            icon = { Icon(icon, contentDescription = t.label) },
                            label = { Text(t.label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = accent,
                                selectedTextColor = accent,
                                indicatorColor = accent.copy(alpha = 0.16f),
                                unselectedIconColor = VersaColors.textDim,
                                unselectedTextColor = VersaColors.textDim,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            when (vm.tab) {
                HomeTab.BROWSE -> BrowseScreen(vm)
                HomeTab.SEARCH -> SearchScreen(vm)
                HomeTab.HISTORY -> HistoryScreen(vm)
                HomeTab.SETTINGS -> SettingsScreen(vm)
            }
        }
    }

    // Full-screen overlay stack (Detail / LongPlayer / ShortFeed / Reader)
    when (val top = vm.topOverlay) {
        is OverlayRoute.Detail -> DetailScreen(vm)
        is OverlayRoute.LongPlayer -> LongPlayerScreen(vm, live = top.live)
        OverlayRoute.ShortFeed -> ShortFeedScreen(vm)
        OverlayRoute.Reader -> ReaderScreen(vm)
        null -> Unit
    }

    // Modal sheets & dialogs
    PlatformPickerSheet(vm)
    CastDevicePickerSheet(vm)
    CastRemoteSheet(vm)
    WebLoginDialog(vm)
    QrLoginSheet(vm)
    CookieImportSheet(vm)
    ProxyConfigSheet(vm)
    CompanionSheet(vm)
}

@Composable
private fun MiniAudioBar(vm: MobileViewModel) {
    val pb = vm.playback
    val s = pb.session ?: return
    val coverUrl = vm.sessionCoverUrl(s)
    Surface(
        color = VersaColors.surfaceHigh,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        modifier = Modifier.fillMaxWidth().clickable { vm.reopenAudioPlayer() },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CoverImage(coverUrl, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f)) {
                Text(s.title.ifBlank { "喜马拉雅" }, style = MaterialTheme.typography.titleSmall, color = VersaColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val ep = s.episodes.firstOrNull { it.index == s.currentEpisodeIndex }?.title.orEmpty()
                Text(ep.ifBlank { "点击返回播放器" }, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = pb::togglePlayPause) {
                Icon(if (pb.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = "播放/暂停", tint = LocalAccent.current)
            }
            IconButton(onClick = vm::closeAudioAndPlayer) {
                Icon(Icons.Outlined.Close, contentDescription = "停止播放", tint = VersaColors.textDim)
            }
        }
    }
}

@Composable
private fun CoreProblemScreen(title: String, detail: String, onRetry: () -> Unit, monospace: Boolean = false) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = VersaColors.text, textAlign = TextAlign.Center)
        Text(
            text = detail,
            style = if (monospace) MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyMedium,
            color = VersaColors.textDim,
            textAlign = if (monospace) TextAlign.Start else TextAlign.Center,
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
        )
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
            shape = RoundedCornerShape(24.dp),
        ) { Text("重试启动") }
    }
}

@Composable
private fun ToastBanner(toast: ToastUi?, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = toast != null, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        val t = toast ?: return@AnimatedVisibility
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = when (t.level) {
                ToastLevel.ERROR -> Color(0xF0B3261E)
                ToastLevel.WARN -> Color(0xF08A5A00)
                ToastLevel.INFO -> Color(0xF0222634)
            },
        ) {
            Text(
                t.message,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}
