package com.versa.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.versa.tv.core.Mode
import com.versa.tv.remote.UiIntent
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Cinema-style top header inspired by Apple TV / Jellyfin TV / XGIMI Cinema:
 * shows active platform & source badge on the left, plus one-click global search,
 * platform switcher, and a subtle living-room clock on the right.
 */
@Composable
fun CinemaTopBar(vm: AppViewModel, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val display = LocalTvDisplay.current
    val info = vm.modeInfo()
    val channelTitle = if (vm.page == Page.FEED) vm.currentChannel()?.title.orEmpty() else ""
    val sourceBadge = if (vm.mode == Mode.TVBOX && vm.page == Page.FEED) vm.activeTvboxSubLabel() else ""

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Active platform identity & current channel breadcrumb
        Row(
            modifier = Modifier
                .background(TvColors.glassSurface, RoundedCornerShape(50))
                .border(1.dp, TvColors.glassBorder, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(
                painterResource(vm.mode.icon),
                contentDescription = null,
                modifier = Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)),
            )
            Text(
                info.label,
                style = MaterialTheme.typography.titleSmall,
                color = TvColors.text,
                maxLines = 1,
            )
            if (channelTitle.isNotEmpty()) {
                Text("·", style = MaterialTheme.typography.labelLarge, color = TvColors.textFaint)
                Text(
                    channelTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = display.dimTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (sourceBadge.isNotEmpty()) {
            Text(
                sourceBadge,
                style = MaterialTheme.typography.labelSmall,
                color = TvColors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .background(accent.copy(alpha = 0.24f), RoundedCornerShape(50))
                    .border(1.dp, accent.copy(alpha = 0.48f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }

        Spacer(Modifier.weight(1f))

        // Prominent Global Search capsule (mirrors Versa desktop top bar & Apple TV search)
        TvSurface(
            onClick = { vm.openGlobalSearch() },
            shape = RoundedCornerShape(50),
            container = TvColors.glassSurface,
            modifier = Modifier.height(36.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp).height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Image(
                    Icons.Outlined.Search,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(TvColors.text),
                    modifier = Modifier.size(17.dp),
                )
                Text("全局搜索", style = MaterialTheme.typography.labelLarge, color = TvColors.text, maxLines = 1)
            }
        }

        TvSurface(
            onClick = { vm.intent(UiIntent.OpenModePicker) },
            shape = RoundedCornerShape(50),
            container = TvColors.glassSurface,
            modifier = Modifier.height(36.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp).height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Image(
                    Icons.Outlined.Widgets,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(accent),
                    modifier = Modifier.size(16.dp),
                )
                Text("切换平台", style = MaterialTheme.typography.labelLarge, color = TvColors.text, maxLines = 1)
            }
        }

        if (display.showClock) {
            Spacer(Modifier.width(2.dp))
            CinemaClock()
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
