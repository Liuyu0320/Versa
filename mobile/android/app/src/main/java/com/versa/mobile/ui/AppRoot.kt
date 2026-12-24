package com.versa.mobile.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.versa.mobile.core.Mode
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
    val activity = LocalActivity.current
    val inImmersiveShortHome = vm.tab == HomeTab.BROWSE &&
        (vm.mode == Mode.DOUYIN || vm.mode == Mode.TIKTOK) &&
        vm.topOverlay == null
    val keepAwake = vm.playback.isPlaying && !vm.playback.isAudioSession &&
        (vm.topOverlay is OverlayRoute.LongPlayer || vm.topOverlay == OverlayRoute.ShortFeed || inImmersiveShortHome)
    DisposableEffect(view, keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }
    VersaMobileTheme(
        accent = accent,
        themeStyle = vm.themeStyle,
        oledBlack = vm.settings.oledPureBlack && !vm.themeStyle.palette.isLight,
    ) {
        val isLight = VersaColors.isLight
        val inImmersiveShortHome = vm.tab == HomeTab.BROWSE &&
            (vm.mode == Mode.DOUYIN || vm.mode == Mode.TIKTOK) &&
            vm.topOverlay == null
        val inDarkPlayer = vm.topOverlay is OverlayRoute.LongPlayer ||
            vm.topOverlay == OverlayRoute.ShortFeed ||
            inImmersiveShortHome
        SideEffect {
            val window = activity?.window ?: return@SideEffect
            val ctrl = WindowCompat.getInsetsController(window, window.decorView)
            ctrl.isAppearanceLightStatusBars = isLight && !inDarkPlayer
            ctrl.isAppearanceLightNavigationBars = isLight && !inDarkPlayer
        }
        CompositionLocalProvider(
            LocalImageLoader provides vm.imageLoader,
            LocalCoverUrl provides vm::coverUrl,
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                when (val c = vm.core) {
                    CoreUi.Starting -> LoadingView("正在启动 Versa…")
                    is CoreUi.Missing -> CoreProblemScreen(
                        title = "安装包缺少核心引擎（libversa_core.so）",
                        detail = "请使用完整构建流程（scripts/build-android-mobile.sh 或 GitHub Actions）重新打包。\n\n${c.reason}",
                        onRetry = vm::startCore,
                    )
                    is CoreUi.Failed -> CoreProblemScreen("内核启动失败", c.message, vm::startCore)
                    is CoreUi.Crashed -> CoreProblemScreen("内核上次启动时意外中止", c.report, vm::startCore, monospace = true)
                    CoreUi.Ready -> MobileMainContent(vm)
                }

                ToastBanner(
                    toast = vm.toast,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .safeDrawingPadding()
                        .padding(bottom = if (vm.topOverlay == null) 80.dp else 24.dp),
                )
            }
        }
    }
}

@Composable
private fun MobileMainContent(vm: MobileViewModel) {
    val loginFree = isLoginFreeMode(vm.mode)
    val immersiveShortHome = vm.tab == HomeTab.BROWSE &&
        (vm.mode == Mode.DOUYIN || vm.mode == Mode.TIKTOK)
    Scaffold(
        containerColor = if (immersiveShortHome) Color.Black else MaterialTheme.colorScheme.background,
        contentWindowInsets = if (immersiveShortHome) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        bottomBar = {
            Column(Modifier.fillMaxWidth()) {
                if (vm.cast.active) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        MiniCastBar(vm)
                    }
                }
                if (vm.hasMiniAudioBar) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        MiniAudioBar(vm)
                    }
                }
                VideoAppBottomBar(
                    selectedTab = vm.tab,
                    loginFreeMode = loginFree,
                    isDouyin = vm.mode == Mode.DOUYIN,
                    hasUpdateBadge = vm.hasAvailableUpdate,
                    darkImmersive = immersiveShortHome,
                    onSelect = vm::selectTab,
                )
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            AnimatedContent(
                targetState = vm.tab,
                transitionSpec = {
                    (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                        slideInVertically(tween(200, easing = FastOutSlowInEasing)) { it / 48 })
                        .togetherWith(fadeOut(tween(140, easing = FastOutSlowInEasing)))
                },
                label = "mainTab",
            ) { currentTab ->
                when (currentTab) {
                    HomeTab.BROWSE -> BrowseScreen(vm)
                    HomeTab.FOLLOW -> FollowFavoritesScreen(vm)
                    HomeTab.HISTORY -> HistoryScreen(vm)
                    HomeTab.SETTINGS -> SettingsScreen(vm)
                }
            }
        }
    }

    AnimatedContent(
        targetState = vm.topOverlay,
        transitionSpec = {
            val entering = targetState != null && initialState == null
            val exiting = targetState == null && initialState != null
            val horizontal = targetState is OverlayRoute.Detail || targetState == OverlayRoute.Search ||
                targetState is OverlayRoute.DouyinProfile || targetState is OverlayRoute.DouyinChatDetail ||
                (exiting && (initialState is OverlayRoute.Detail || initialState == OverlayRoute.Search || initialState is OverlayRoute.DouyinProfile || initialState is OverlayRoute.DouyinChatDetail))
            when {
                entering && horizontal ->
                    (slideInHorizontally(AppleOffsetSpring) { it } + fadeIn(tween(150)))
                        .togetherWith(slideOutHorizontally(AppleOffsetSpring) { -it / 5 } + fadeOut(tween(180)))
                exiting && horizontal ->
                    (slideInHorizontally(AppleOffsetSpring) { -it / 5 } + fadeIn(tween(160)))
                        .togetherWith(slideOutHorizontally(AppleOffsetSpring) { it } + fadeOut(tween(160)))
                entering ->
                    (slideInVertically(AppleOffsetSpring) { it / 8 } + fadeIn(tween(180)))
                        .togetherWith(fadeOut(tween(140)))
                exiting ->
                    fadeIn(tween(140))
                        .togetherWith(slideOutVertically(AppleOffsetSpring) { it / 8 } + fadeOut(tween(160)))
                else ->
                    fadeIn(tween(180)).togetherWith(fadeOut(tween(140)))
            }
        },
        label = "overlayRoute",
    ) { top ->
        when (top) {
            OverlayRoute.Search -> Box(Modifier.fillMaxSize().background(VersaColors.ground).safeDrawingPadding()) {
                SearchScreen(vm)
            }
            is OverlayRoute.Detail -> DetailScreen(vm)
            is OverlayRoute.LongPlayer -> LongPlayerScreen(vm, live = top.live)
            OverlayRoute.ShortFeed -> ShortFeedScreen(vm)
            OverlayRoute.Reader -> ReaderScreen(vm)
            is OverlayRoute.DouyinProfile -> DouyinProfileScreen(vm, top)
            is OverlayRoute.DouyinChatDetail -> DouyinChatScreen(vm, top.chat)
            null -> Unit
        }
    }

    PlatformPickerSheet(vm)
    CastDevicePickerSheet(vm)
    CastRemoteSheet(vm)
    LoginHubSheet(vm)
    WebLoginDialog(vm)
    QrLoginSheet(vm)
    CookieImportSheet(vm)
    ProxyConfigSheet(vm)
    CompanionSheet(vm)
}

/**
 * Bottom navigation bar in exact order: 首页 / 关注(免登录平台显示为收藏) / 历史 / 我的.
 */
@Composable
private fun VideoAppBottomBar(
    selectedTab: HomeTab,
    loginFreeMode: Boolean,
    isDouyin: Boolean = false,
    hasUpdateBadge: Boolean,
    darkImmersive: Boolean = false,
    onSelect: (HomeTab) -> Unit,
) {
    val accent = LocalAccent.current
    Column(
        Modifier
            .fillMaxWidth()
            .appleFrostedGlass(RectangleShape, darkOverride = darkImmersive)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HomeTab.entries.forEach { t ->
                val selected = selectedTab == t
                val targetTint = when {
                    darkImmersive && selected -> Color.White
                    darkImmersive -> Color(0x99FFFFFF)
                    selected -> accent
                    else -> VersaColors.textDim
                }
                val tint by animateColorAsState(targetTint, tween(180), label = "navTint")
                val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.08f else 1f,
                    animationSpec = AppleFloatSpring,
                    label = "navScale",
                )
                val pillBg by animateColorAsState(
                    targetValue = when {
                        !selected -> Color.Transparent
                        darkImmersive -> Color.Transparent
                        else -> accent.copy(alpha = 0.14f)
                    },
                    animationSpec = tween(200),
                    label = "navPill",
                )
                val label = when {
                    t == HomeTab.FOLLOW && loginFreeMode -> "收藏"
                    t == HomeTab.FOLLOW && isDouyin -> "消息"
                    else -> t.label
                }
                val icon = when (t) {
                    HomeTab.BROWSE -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                    HomeTab.FOLLOW -> when {
                        loginFreeMode -> if (selected) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
                        isDouyin -> if (selected) Icons.Filled.ChatBubble else Icons.Outlined.ChatBubbleOutline
                        else -> if (selected) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                    }
                    HomeTab.HISTORY -> if (selected) Icons.Filled.History else Icons.Outlined.History
                    HomeTab.SETTINGS -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
                }
                val interaction = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(interactionSource = interaction, indication = null) { onSelect(t) }
                        .padding(vertical = 3.dp, horizontal = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(pillBg)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
                        if (t == HomeTab.SETTINGS && hasUpdateBadge) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(VersaColors.danger),
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = tint,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniAudioBar(vm: MobileViewModel) {
    val pb = vm.playback
    val s = pb.session ?: return
    val coverUrl = vm.sessionCoverUrl(s)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .appleFrostedGlass(RoundedCornerShape(16.dp))
            .clickable { vm.reopenAudioPlayer() },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CoverImage(coverUrl, Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f)) {
                Text(s.title.ifBlank { "喜马拉雅" }, style = MaterialTheme.typography.titleSmall, color = VersaColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val ep = s.episodes.firstOrNull { it.index == s.currentEpisodeIndex }?.title.orEmpty()
                Text(ep.ifBlank { "轻点返回播放" }, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = pb::togglePlayPause) {
                Icon(if (pb.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = "播放/暂停", tint = VersaColors.text)
            }
            IconButton(onClick = vm::closeAudioAndPlayer) {
                Icon(Icons.Outlined.Close, contentDescription = "停止播放", tint = VersaColors.textDim, modifier = Modifier.size(20.dp))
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
            colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
            shape = RoundedCornerShape(22.dp),
        ) { Text("重试启动", fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun ToastBanner(toast: ToastUi?, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = toast != null,
        enter = fadeIn(tween(180)) + slideInVertically(AppleOffsetSpring) { it / 2 } + scaleIn(AppleFloatSpring, initialScale = 0.92f),
        exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 3 } + scaleOut(tween(150), targetScale = 0.94f),
        modifier = modifier,
    ) {
        val t = toast ?: return@AnimatedVisibility
        val fg = when (t.level) {
            ToastLevel.ERROR -> VersaColors.danger
            ToastLevel.WARN -> VersaColors.warn
            ToastLevel.INFO -> Color.White
        }
        Box(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .appleFrostedGlass(RoundedCornerShape(24.dp), darkOverride = true),
        ) {
            Text(
                text = t.message,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = fg,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}
