package com.versa.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.versa.tv.R
import com.versa.tv.core.ChannelKind
import com.versa.tv.core.ChannelTab
import com.versa.tv.remote.UiIntent
import com.versa.tv.ui.theme.LiquidMetaballVerticalDockIndicator
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvDims
import com.versa.tv.ui.theme.liquidGlass

private fun channelIcon(tab: ChannelTab): ImageVector {
    val t = tab.title
    return when {
        tab.kind == ChannelKind.SOURCES || t.contains("片源") -> Icons.Outlined.Tune
        tab.kind == ChannelKind.DISK || t.contains("网盘") -> Icons.Outlined.Folder
        tab.kind == ChannelKind.LIVE || t.contains("直播") -> Icons.Outlined.Sensors
        tab.kind == ChannelKind.MINE || t.contains("我的") -> Icons.Outlined.PersonOutline
        t.contains("发现") || t.contains("精选") || t.contains("推荐") || t.contains("首页") -> Icons.Outlined.Explore
        t.contains("片库") || t.contains("分类") || t.contains("频道") -> Icons.Outlined.GridView
        t.contains("热") || t.contains("榜") -> Icons.Outlined.Whatshot
        t.contains("关注") || t.contains("订阅") || t.contains("动态") -> Icons.Outlined.PeopleOutline
        t.contains("同城") -> Icons.Outlined.LocationOn
        t.contains("书") || t.contains("小说") || t.contains("读") -> Icons.AutoMirrored.Outlined.MenuBook
        t.contains("听") || t.contains("音") || t.contains("播客") -> Icons.Outlined.Headphones
        else -> Icons.Outlined.Movie
    }
}

private fun shortChannelLabel(title: String): String {
    val clean = title.trim()
    return if (clean.length <= 3) clean else clean.take(2)
}

/** FocusRequester attached to the currently active channel item in the left vertical [Rail]. */
internal val LocalActiveRailFocus = staticCompositionLocalOf<FocusRequester?> { null }

/** FocusRequester attached to the primary entry item of [CinemaTopBar] (Search bar or Back button). */
internal val LocalTopBarFocus = staticCompositionLocalOf<FocusRequester?> { null }

/**
 * Narrow floating Liquid Glass capsule dock inspired by Versa Desktop & Apple TV:
 * - Top-left App Logo opens the 4-quadrant Platform Switcher (ModePicker).
 * - Focusing any channel tab immediately activates it across all platforms (no extra OK needed);
 *   pressing OK on the already-active tab refreshes the current feed.
 */
@Composable
fun Rail(
    vm: AppViewModel,
    requester: FocusRequester,
    content: FocusRequester,
    modifier: Modifier = Modifier,
    logoRequester: FocusRequester = remember { FocusRequester() },
    topBarRequester: FocusRequester? = null,
    activeChannelRequester: FocusRequester? = null,
    onExpandedChange: (Boolean) -> Unit = {},
) {
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    val focusManager = LocalFocusManager.current
    val qrFocus = remember { FocusRequester() }
    val allChannels = vm.channels.valueOrNull.orEmpty()
    val channels = remember(allChannels) { allChannels.filter { it.kind != ChannelKind.SOURCES } }
    val channelRequesters = remember(channels.size) { List(channels.size) { FocusRequester() } }
    val selectedChIdx = if (vm.page == Page.FEED) {
        channels.indexOfFirst { it.id == vm.channelId }
    } else -1
    val activeIdx = if (selectedChIdx in channels.indices) selectedChIdx else 0
    val interaction = if (isTv) Modifier
        .focusRequester(requester)
        .focusRestorer()
        .onFocusChanged {
            onExpandedChange(false)
            if (it.hasFocus) vm.intent(UiIntent.FocusedRail)
        }
        .focusProperties { left = FocusRequester.Cancel }
        .focusGroup()
    else Modifier
    val overscan = display.overscan
    val overscanH = if (isTv) overscan.h else 8.dp
    val overscanV = if (isTv) overscan.v else 8.dp
    fun leaveRailAfterPointerClick() {
        focusManager.clearFocus()
        vm.intent(UiIntent.FocusedContent)
    }

    Box(
        modifier
            .fillMaxHeight()
            .width(overscanH + TvDims.railCollapsed)
            .padding(start = overscanH, top = overscanV, bottom = overscanV)
            .then(interaction),
    ) {
        Column(
            modifier = Modifier.width(TvDims.railCollapsed).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top-left App Logo: unified entry point for Platform Switcher
            var logoFocused by remember { mutableStateOf(false) }
            TvSurface(
                onClick = { vm.intent(UiIntent.OpenModePicker) },
                shape = RoundedCornerShape(12.dp),
                container = Color.Transparent,
                focusedContainer = Color.Transparent,
                showFlowlight = false,
                specularSheen = true,
                onFocus = { logoFocused = it },
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(logoRequester)
                    .focusProperties {
                        up = FocusRequester.Cancel
                        left = FocusRequester.Cancel
                        down = channelRequesters.firstOrNull() ?: qrFocus
                        right = topBarRequester ?: content
                    }
                    .then(if (isTv) Modifier else Modifier.semantics { contentDescription = "切换平台" }),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidGlass(
                            shape = RoundedCornerShape(12.dp),
                            isLight = display.isLight,
                            focused = logoFocused,
                            tint = if (logoFocused) LocalAccent.current else Color.Unspecified,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painterResource(R.drawable.ic_versa_logo),
                        contentDescription = "Versa TV · 切换平台",
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Floating vertical Liquid Glass capsule dock (focus selects channel with smooth 110ms settle debounce; 片源 lives in Settings)
            var pendingFocusTab by remember { mutableStateOf<ChannelTab?>(null) }
            if (isTv) {
                LaunchedEffect(pendingFocusTab) {
                    val tab = pendingFocusTab ?: return@LaunchedEffect
                    delay(110L)
                    if (vm.page != Page.FEED || vm.channelId != tab.id) {
                        vm.selectChannel(tab, showFeed = true, recordHistory = false, allowRefresh = false)
                    }
                }
            }
            if (channels.isNotEmpty()) {
                var focusedChIdx by remember(channels) { mutableStateOf(-1) }
                var dockFlowing by remember { mutableStateOf(false) }
                val indicatorIdx = if (focusedChIdx in channels.indices) focusedChIdx else selectedChIdx
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .liquidGlass(shape = RoundedCornerShape(28.dp), isLight = display.isLight)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                ) {
                    if (indicatorIdx >= 0) {
                        LiquidMetaballVerticalDockIndicator(
                            selectedIndex = indicatorIdx,
                            itemCount = channels.size,
                            itemHeight = 50.dp,
                            itemSpacing = 4.dp,
                            pillWidth = 48.dp,
                            cornerRadius = 18.dp,
                            onFlowingChange = { dockFlowing = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp * channels.size + 4.dp * (channels.size - 1).coerceAtLeast(0)),
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        channels.forEachIndexed { idx, tab ->
                            val isSelected = vm.page == Page.FEED && vm.channelId == tab.id
                            val isActiveTarget = idx == activeIdx
                            val itemMod = Modifier
                                .focusRequester(channelRequesters[idx])
                                .then(
                                    if (isActiveTarget && activeChannelRequester != null) {
                                        Modifier.focusRequester(activeChannelRequester)
                                    } else Modifier,
                                )
                                .focusProperties {
                                    left = FocusRequester.Cancel
                                    right = content
                                    up = if (idx == 0) logoRequester else channelRequesters[idx - 1]
                                    down = if (idx == channels.lastIndex) qrFocus else channelRequesters[idx + 1]
                                }
                            DockChannelItem(
                                icon = channelIcon(tab),
                                label = shortChannelLabel(tab.title),
                                fullLabel = tab.title,
                                selected = isSelected,
                                showFlowlight = false,
                                modifier = itemMod,
                                onFocusChange = { f ->
                                    if (f) {
                                        focusedChIdx = idx
                                        if (isTv) pendingFocusTab = tab
                                    } else {
                                        if (focusedChIdx == idx) focusedChIdx = -1
                                        if (pendingFocusTab == tab) pendingFocusTab = null
                                    }
                                },
                                afterPointerClick = ::leaveRailAfterPointerClick,
                            ) {
                                pendingFocusTab = null
                                vm.selectChannel(tab)
                                if (!isTv) vm.intent(UiIntent.FocusedContent)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // Compact bottom phone-remote QR helper icon
            var qrFocused by remember { mutableStateOf(false) }
            TvSurface(
                onClick = { vm.openPhoneRemote() },
                shape = CircleShape,
                container = Color.Transparent,
                focusedContainer = Color.Transparent,
                showFlowlight = false,
                specularSheen = true,
                onFocus = { qrFocused = it },
                modifier = Modifier
                    .size(40.dp)
                    .focusRequester(qrFocus)
                    .focusProperties {
                        left = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                        up = channelRequesters.lastOrNull() ?: logoRequester
                        right = content
                    }
                    .then(if (isTv) Modifier else Modifier.semantics { contentDescription = "手机扫码助手" }),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .liquidGlass(
                            shape = CircleShape,
                            isLight = display.isLight,
                            focused = qrFocused,
                            tint = if (qrFocused) LocalAccent.current else Color.Unspecified,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        Icons.Outlined.QrCode2,
                        contentDescription = "手机扫码助手",
                        colorFilter = ColorFilter.tint(if (qrFocused) LocalAccent.current else display.dimTextColor),
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DockChannelItem(
    icon: ImageVector,
    label: String,
    fullLabel: String,
    selected: Boolean,
    showFlowlight: Boolean = true,
    modifier: Modifier = Modifier,
    onFocusChange: ((Boolean) -> Unit)? = null,
    afterPointerClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val accent = LocalAccent.current
    val display = LocalTvDisplay.current
    val isTv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val active = selected || focused
    val touchLabel = if (isTv) Modifier else Modifier.semantics { contentDescription = fullLabel }
    TvSurface(
        onClick = onClick,
        onPointerClick = afterPointerClick?.let { afterClick ->
            {
                onClick()
                afterClick()
            }
        },
        onFocus = { f ->
            focused = f
            onFocusChange?.invoke(f)
        },
        modifier = modifier
            .width(48.dp)
            .height(50.dp)
            .then(touchLabel),
        shape = RoundedCornerShape(18.dp),
        focusScale = 1.0f,
        showFlowlight = showFlowlight,
        container = Color.Transparent,
        focusedContainer = Color.Transparent,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(vertical = 5.dp, horizontal = 2.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                icon,
                contentDescription = null,
                colorFilter = ColorFilter.tint(if (active) accent else display.dimTextColor),
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 10.5.sp,
                lineHeight = 13.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) accent else display.dimTextColor,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center,
            )
        }
    }
}
