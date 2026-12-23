package com.versa.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.versa.mobile.core.DouyinProfile
import com.versa.mobile.core.InteractAction
import com.versa.mobile.ui.theme.VersaColors
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Native Douyin Creator Profile screen:
 * - Dark gradient cover header with translucent back button
 * - 84dp circular white-bordered avatar + bold creator name + Douyin handle & IP location
 * - Authentic 3-stat bar (获赞 / 关注 / 粉丝) + signature bio + crimson "+ 关注 / 已关注" button
 * - "作品 X" tab with tight 3-column 3:4 video poster grid & bottom-left heart count badge
 */
@Composable
fun DouyinProfileScreen(vm: MobileViewModel, route: OverlayRoute.DouyinProfile) {
    val load = vm.douyinProfile
    val profile = (load as? Load.Ready)?.value

    Column(Modifier.fillMaxSize().background(VersaColors.ground)) {
        // Top gradient banner + back button
        Box(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF1F2333), Color(0xFF141620), VersaColors.ground),
                    ),
                )
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = vm::popOverlay) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Text(
                    text = profile?.name?.ifBlank { route.authorName } ?: route.authorName.ifBlank { "创作者主页" },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        when (load) {
            null, Load.Loading -> LoadingView("正在加载作者主页…")
            is Load.Failed -> ErrorView(vm, load.error) { vm.openDouyinProfile(route.secUid, route.authorName, route.avatarUrl, reload = true) }
            is Load.Ready -> DouyinProfileContent(vm, load.value, route)
        }
    }
}

@Composable
private fun DouyinProfileContent(
    vm: MobileViewModel,
    p: DouyinProfile,
    route: OverlayRoute.DouyinProfile,
) {
    val followed = p.followStatus > 0
    val avatar = p.avatar.ifBlank { route.avatarUrl }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
        verticalArrangement = Arrangement.spacedBy(1.5.dp),
    ) {
        item(span = { GridItemSpan(3) }, key = "header") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier
                            .size(82.dp)
                            .clip(CircleShape)
                            .background(VersaColors.surfaceHigh)
                            .border(2.dp, Color(0x55FFFFFF), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (avatar.isNotEmpty()) {
                            CoverImage(avatar, Modifier.fillMaxSize())
                        } else {
                            Text(p.name.take(1).uppercase(), style = MaterialTheme.typography.headlineMedium, color = VersaColors.text, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            p.name.ifBlank { "抖音创作者" },
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = VersaColors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = buildList {
                            if (p.handle.isNotEmpty()) add("抖音号：${p.handle}")
                            if (p.place.isNotEmpty()) add("IP属地：${p.place}")
                        }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(meta, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim)
                        }
                    }
                }

                // Authentic Douyin 3-stat row: 获赞 / 关注 / 粉丝
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileStat(formatCount(p.liked.toLong()), "获赞")
                    ProfileStat(formatCount(p.following.toLong()), "关注")
                    ProfileStat(formatCount(p.followers.toLong()), "粉丝")
                }

                if (p.signature.isNotBlank()) {
                    Text(
                        p.signature,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                        color = VersaColors.textDim,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Full-width native crimson "+ 关注" / "已关注" button
                Button(
                    onClick = { vm.toggleDouyinProfileFollow(p) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (followed) VersaColors.surfaceHigh else Color(0xFFFE2C55),
                        contentColor = if (followed) VersaColors.text else Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                ) {
                    Text(
                        if (followed) "已关注" else "+ 关注",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    )
                }

                // Works tab header
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "作品 ${if (p.works > 0) p.works else p.posts.size}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = VersaColors.text,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.width(42.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFFE2C55)))
                    CupertinoHairline()
                }
            }
        }

        if (p.posts.isEmpty()) {
            item(span = { GridItemSpan(3) }, key = "empty") {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Text("暂时没有公开作品", style = MaterialTheme.typography.bodyMedium, color = VersaColors.textDim)
                }
            }
        } else {
            itemsIndexed(p.posts, key = { i, c -> "${c.id}:$i" }) { _, card ->
                val likes = card.extra["likes"]?.jsonPrimitive?.intOrNull ?: 0
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                        .background(VersaColors.surfaceHigh)
                        .clickable { vm.openCard(card, p.posts) },
                ) {
                    CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(34.dp).background(CardBottomScrim))
                    Row(
                        Modifier.align(Alignment.BottomStart).padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                        Text(
                            if (likes > 0) formatCount(likes.toLong()) else "播放",
                            fontSize = 11.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileStat(value: String, label: String) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = VersaColors.text)
        Text(label, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, modifier = Modifier.padding(bottom = 2.dp))
    }
}
