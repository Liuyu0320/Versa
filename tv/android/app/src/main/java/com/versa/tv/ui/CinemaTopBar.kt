package com.versa.tv.ui

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.liquidGlass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Clean Apple TV Liquid Glass top bar:
 * - Left: Back pill on sub-pages (platform switcher lives in the top-left App Logo).
 * - Center: 2x-wide frosted glass Global Search pill with magnifying glass at trailing edge.
 * - Right: History -> Settings -> Focusable Clock pill (click/OK enters Screensaver!).
 */
@Composable
fun CinemaTopBar(
    vm: AppViewModel,
    railExpanded: Boolean = false,
    modifier: Modifier = Modifier,
    logoFocus: FocusRequester? = null,
    contentFocus: FocusRequester? = null,
    topBarEntryFocus: FocusRequester? = null,
) {
    val accent = LocalAccent.current
    val display = LocalTvDisplay.current
    val opticalX = com.versa.tv.ui.theme.LocalOpticalCenterOffset.current.x
    var searchFocused by remember(vm.page) { mutableStateOf(false) }
    val backFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val historyFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val clockFocus = remember { FocusRequester() }
    val hasBack = vm.page != Page.FEED && vm.page != Page.SETTINGS
    val inSettings = vm.page == Page.SETTINGS

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .height(40.dp)
            .focusProperties { up = FocusRequester.Cancel },
    ) {
        // Left: clean icon-only circular Back button on sub-pages (Settings, History, Search, Companion)
        if (hasBack) {
            var backFocused by remember { mutableStateOf(false) }
            TvSurface(
                onClick = {
                    if (SystemClock.uptimeMillis() - vm.lastLongDeleteMs > 550L) {
                        vm.navigateBack()
                    }
                },
                shape = CircleShape,
                container = Color.Transparent,
                focusedContainer = Color.Transparent,
                showFlowlight = false,
                specularSheen = true,
                onFocus = { backFocused = it },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(36.dp)
                    .focusRequester(backFocus)
                    .then(if (topBarEntryFocus != null) Modifier.focusRequester(topBarEntryFocus) else Modifier)
                    .focusProperties {
                        up = FocusRequester.Cancel
                        left = logoFocus ?: FocusRequester.Cancel
                        right = when {
                            !inSettings -> searchFocus
                            display.showClock -> clockFocus
                            else -> FocusRequester.Cancel
                        }
                        if (contentFocus != null) down = contentFocus
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidGlass(
                            shape = CircleShape,
                            isLight = display.isLight,
                            focused = backFocused,
                            tint = if (backFocused) accent else Color.Unspecified,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        colorFilter = ColorFilter.tint(if (backFocused) accent else display.textColor),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Center: Global Search pill on main pages; live editable Chinese/IME search box on Search page (hidden in Settings)
        if (!inSettings) {
            if (vm.page == Page.SEARCH) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(x = opticalX)
                        .width(380.dp)
                        .height(38.dp)
                        .liquidGlass(
                            shape = RoundedCornerShape(50),
                            isLight = display.isLight,
                            focused = searchFocused,
                            tint = if (searchFocused) accent else Color.Unspecified,
                        )
                        .padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BasicTextField(
                        value = vm.search.text,
                        onValueChange = vm::setSearchText,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(searchFocus)
                            .onFocusChanged { searchFocused = it.isFocused },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = display.textColor),
                        cursorBrush = SolidColor(accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { vm.submitSearch(vm.search.text) }),
                        decorationBox = { innerField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (vm.search.text.isEmpty()) {
                                    Text(
                                        text = "输入汉字、拼音首字母或数字搜索",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = display.faintTextColor,
                                        maxLines = 1,
                                    )
                                }
                                innerField()
                            }
                        },
                    )
                    TvSurface(
                        onClick = { vm.submitSearch(vm.search.text) },
                        shape = CircleShape,
                        container = Color.Transparent,
                        focusedContainer = accent.copy(alpha = 0.18f),
                        modifier = Modifier.size(30.dp),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Image(
                                Icons.Outlined.Search,
                                contentDescription = "执行搜索",
                                colorFilter = ColorFilter.tint(accent),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            } else {
                TvSurface(
                    onClick = { vm.openGlobalSearch() },
                    shape = RoundedCornerShape(50),
                    container = Color.Transparent,
                    focusedContainer = Color.Transparent,
                    showFlowlight = false,
                    specularSheen = true,
                    onFocus = { searchFocused = it },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(x = opticalX)
                        .width(280.dp)
                        .height(36.dp)
                        .focusRequester(searchFocus)
                        .then(if (!hasBack && topBarEntryFocus != null) Modifier.focusRequester(topBarEntryFocus) else Modifier)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            left = if (hasBack) backFocus else (logoFocus ?: FocusRequester.Cancel)
                            right = historyFocus
                            if (contentFocus != null) down = contentFocus
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidGlass(
                                shape = RoundedCornerShape(50),
                                isLight = display.isLight,
                                focused = searchFocused,
                                tint = if (searchFocused) accent else Color.Unspecified,
                            )
                            .padding(end = 16.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Image(
                            Icons.Outlined.Search,
                            contentDescription = "全局搜索",
                            colorFilter = ColorFilter.tint(
                                if (searchFocused) accent else display.dimTextColor,
                            ),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Right: History -> Settings (hidden in Settings) -> Focusable Clock (click/OK enters Screensaver!)
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!inSettings) {
                TopBarIconButton(
                    icon = Icons.Outlined.History,
                    contentDescription = "历史记录",
                    selected = vm.page == Page.HISTORY,
                    modifier = Modifier
                        .focusRequester(historyFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            left = searchFocus
                            right = settingsFocus
                            if (contentFocus != null) down = contentFocus
                        },
                    onClick = { vm.showPage(Page.HISTORY) },
                )

                TopBarIconButton(
                    icon = Icons.Outlined.Settings,
                    contentDescription = "设置",
                    selected = false,
                    modifier = Modifier
                        .focusRequester(settingsFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            left = historyFocus
                            right = if (display.showClock) clockFocus else FocusRequester.Cancel
                            if (contentFocus != null) down = contentFocus
                        },
                    onClick = {
                        vm.settingsSubPage = SettingsSubPage.MAIN
                        vm.showPage(Page.SETTINGS)
                    },
                )
            }

            if (display.showClock) {
                var clockFocused by remember { mutableStateOf(false) }
                TvSurface(
                    onClick = { vm.enterScreensaver() },
                    shape = RoundedCornerShape(50),
                    container = Color.Transparent,
                    focusedContainer = Color.Transparent,
                    showFlowlight = false,
                    specularSheen = true,
                    onFocus = { clockFocused = it },
                    modifier = Modifier
                        .height(36.dp)
                        .focusRequester(clockFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            left = if (!inSettings) settingsFocus else if (hasBack) backFocus else FocusRequester.Cancel
                            if (contentFocus != null) down = contentFocus
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .liquidGlass(
                                shape = RoundedCornerShape(50),
                                isLight = display.isLight,
                                focused = clockFocused,
                                tint = if (clockFocused) accent else Color.Unspecified,
                            )
                            .padding(horizontal = 12.dp)
                            .height(36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CinemaClock(color = if (clockFocused) accent else display.textColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val accent = LocalAccent.current
    val display = LocalTvDisplay.current
    var focused by remember { mutableStateOf(false) }
    val active = selected || focused
    TvSurface(
        onClick = onClick,
        shape = CircleShape,
        container = Color.Transparent,
        focusedContainer = Color.Transparent,
        showFlowlight = false,
        specularSheen = true,
        onFocus = { focused = it },
        modifier = modifier.size(36.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .liquidGlass(
                    shape = CircleShape,
                    isLight = display.isLight,
                    focused = focused,
                    tint = if (active) accent else Color.Unspecified,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                icon,
                contentDescription = contentDescription,
                colorFilter = ColorFilter.tint(
                    if (active) accent else display.textColor.copy(alpha = 0.84f),
                ),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Living-room / projector wall clock (HH:mm), compatible with Android 5.1 (API 22+). */
@Composable
fun CinemaClock(modifier: Modifier = Modifier, color: Color = LocalTvDisplay.current.dimTextColor) {
    val formatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var text by remember { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            text = formatter.format(Date())
            delay(15_000L)
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = color,
        maxLines = 1,
        modifier = modifier,
    )
}
