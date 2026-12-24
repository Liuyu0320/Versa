package com.versa.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.versa.mobile.ui.theme.VersaColors
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Full-screen native Douyin Creator Profile screen:
 * - Collapsing sticky top bar (fades in creator avatar + name on scroll)
 * - 82dp circular white-bordered avatar + bold name + Douyin handle & IP location
 * - Authentic 3-stat bar (获赞 / 关注 / 粉丝) + bio + crimson "+ 关注 / 已关注" button
 * - Switchable tabs (作品 / 喜欢) with infinite-scroll pagination
 */
@Composable
fun DouyinProfileScreen(vm: MobileViewModel, route: OverlayRoute.DouyinProfile) {
    val load = vm.douyinProfile
    val profile = (load as? Load.Ready)?.value
    val gridState = rememberLazyGridState()
    val scrolledHeader by remember {
        derivedStateOf { gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 220 }
    }

    Column(Modifier.fillMaxSize().background(VersaColors.ground)) {
        // Top gradient banner + back button + sticky title when scrolled
        Box(
            Modifier
                .fillMaxWidth()
                .background(
                    if (scrolledHeader) Brush.verticalGradient(listOf(VersaColors.surface, VersaColors.surface))
                    else Brush.verticalGradient(listOf(Color(0xFF1F2333), Color(0xFF141620), VersaColors.ground)),
                )
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = vm::popOverlay) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        tint = if (scrolledHeader) VersaColors.text else Color.White,
                    )
                }
                AnimatedVisibility(visible = scrolledHeader, enter = fadeIn(), exit = fadeOut()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val av = profile?.avatar?.ifBlank { route.avatarUrl } ?: route.avatarUrl
                        if (av.isNotEmpty()) {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(VersaColors.surfaceHigh)) {
                                CoverImage(av, Modifier.fillMaxSize())
                            }
                        }
                        Text(
                            text = profile?.name?.ifBlank { route.authorName } ?: route.authorName.ifBlank { "创作者主页" },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = VersaColors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!scrolledHeader) {
                    Text(
                        text = profile?.name?.ifBlank { route.authorName } ?: route.authorName.ifBlank { "创作者主页" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        when (load) {
            null, Load.Loading -> LoadingView("正在加载作者主页…")
            is Load.Failed -> ErrorView(vm, load.error) { vm.openDouyinProfile(route.secUid, route.authorName, route.avatarUrl, reload = true) }
            is Load.Ready -> DouyinProfileBody(
                vm = vm,
                p = load.value,
                fallbackAvatar = route.avatarUrl,
                isMe = false,
                gridState = gridState,
            )
        }
    }
}

/**
 * Reusable native Douyin Profile body shared by both Creator Profile (`isMe = false`)
 * and the user's own Douyin "我的" tab inside Messages (`isMe = true`).
 */
@Composable
fun DouyinProfileBody(
    vm: MobileViewModel,
    p: DouyinProfile,
    fallbackAvatar: String = "",
    isMe: Boolean,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState = rememberLazyGridState(),
) {
    val tabs = remember(isMe, p.works) {
        if (isMe) {
            listOf(
                "myposts" to "作品${if (p.works > 0) " ${p.works}" else ""}",
                "liked" to "喜欢",
                "collected" to "收藏",
                "watchlater" to "稍后再看",
            )
        } else {
            listOf(
                "posts" to "作品 ${if (p.works > 0) p.works else p.posts.size}",
                "liked" to "喜欢",
            )
        }
    }
    var selectedTab by rememberSaveable(p.secUid, isMe) { mutableStateOf(tabs.first().first) }
    var privacyFilter by rememberSaveable(p.secUid, isMe) { mutableStateOf(0) } // 0=全部, 1=公开, 2=隐藏/私密
    var selectedFolderId by rememberSaveable(p.secUid, isMe) { mutableStateOf("") } // "" = 全部收藏

    val activeFolder = remember(selectedFolderId, vm.douyinFolders) {
        if (selectedFolderId.isEmpty()) null
        else (vm.douyinFolders as? Load.Ready)?.value?.firstOrNull { it.id == selectedFolderId }
    }
    val cacheKey = when {
        isMe && selectedTab == "collected" && selectedFolderId.isNotEmpty() -> "folder:$selectedFolderId"
        isMe -> "me:$selectedTab"
        else -> "profile:${p.secUid}:$selectedTab"
    }
    val feed = vm.douyinProfileTabs[cacheKey]

    LaunchedEffect(cacheKey, selectedTab, isMe) {
        if (isMe && selectedTab == "collected") {
            vm.loadDouyinFolders()
            if (selectedFolderId.isNotEmpty()) {
                vm.loadDouyinFolderVideos(selectedFolderId)
                return@LaunchedEffect
            }
        }
        vm.loadDouyinProfileTab(cacheKey, p.secUid, selectedTab)
    }

    // Infinite scroll pagination trigger when near the bottom of the 3-column grid
    val shouldLoadMore by remember(cacheKey, feed?.items?.size, feed?.hasMore, feed?.loadingMore) {
        derivedStateOf {
            val f = vm.douyinProfileTabs[cacheKey] ?: return@derivedStateOf false
            if (!f.hasMore || f.loadingMore) return@derivedStateOf false
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 6
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            if (isMe && selectedTab == "collected" && selectedFolderId.isNotEmpty()) {
                vm.loadDouyinFolderVideos(selectedFolderId, more = true)
            } else {
                vm.loadDouyinProfileTab(cacheKey, p.secUid, selectedTab, more = true)
            }
        }
    }

    val followed = p.followStatus > 0
    val avatar = p.avatar.ifBlank { fallbackAvatar }
    val rawItems = feed?.items ?: if (selectedTab == "posts" || selectedTab == "myposts") p.posts else emptyList()
    val items = remember(rawItems, isMe, selectedTab, privacyFilter) {
        if (!isMe || selectedTab != "myposts" || privacyFilter == 0) rawItems
        else rawItems.filter { c ->
            val priv = c.extra["privateStatus"]?.jsonPrimitive?.intOrNull ?: 0
            if (privacyFilter == 1) priv == 0 else priv > 0
        }
    }

    LazyVerticalGrid(
        state = gridState,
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
                            p.name.ifBlank { if (isMe) "我的抖音" else "抖音创作者" },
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

                if (!isMe) {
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
                }

                // Native Douyin Profile Tab Strip (作品 / 喜欢 / 收藏 / 稍后再看)
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        tabs.forEach { (tabId, label) ->
                            val active = selectedTab == tabId
                            val tabBarW by animateDpAsState(
                                targetValue = if (active) 32.dp else 0.dp,
                                animationSpec = spring(dampingRatio = 1.0f, stiffness = 480f),
                                label = "profileTabBar",
                            )
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectedTab = tabId }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (active) VersaColors.text else VersaColors.textDim,
                                )
                                Box(
                                    Modifier
                                        .width(tabBarW.coerceAtLeast(0.dp))
                                        .height(2.5.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(if (active) Color(0xFFFE2C55) else Color.Transparent),
                                )
                            }
                        }
                    }
                    CupertinoHairline()
                }

                // My Works: distinguish public vs hidden/private works cleanly
                if (isMe && selectedTab == "myposts") {
                    val hiddenCount = rawItems.count { (it.extra["privateStatus"]?.jsonPrimitive?.intOrNull ?: 0) > 0 }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        listOf(
                            0 to "全部 (${rawItems.size})",
                            1 to "公开 (${rawItems.size - hiddenCount})",
                            2 to "已隐藏/私密 ($hiddenCount)",
                        ).forEach { (idx, lbl) ->
                            FilterChip(
                                selected = privacyFilter == idx,
                                onClick = { privacyFilter = idx },
                                label = { Text(lbl, fontSize = 12.sp) },
                            )
                        }
                    }
                }

                // My Collections: always organize visibly by real Douyin cloud collection folders!
                if (isMe && selectedTab == "collected") {
                    when (val fl = vm.douyinFolders) {
                        null, Load.Loading -> Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(color = Color(0xFFFE2C55), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Text("正在同步抖音收藏夹…", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                        }
                        is Load.Failed -> Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(VersaColors.surfaceCard)
                                .clickable { vm.loadDouyinFolders(force = true) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("收藏夹加载失败，点击重试", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                            Text("重试", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFE2C55), fontWeight = FontWeight.Bold)
                        }
                        is Load.Ready -> {
                            val folders = fl.value
                            if (activeFolder != null) {
                                // Inside a specific folder: crisp return pill + active folder badge
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFFFE2C55).copy(alpha = 0.12f))
                                        .border(0.5.dp, Color(0x55FE2C55), RoundedCornerShape(12.dp))
                                        .clickable { selectedFolderId = "" }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回全部收藏夹", tint = Color(0xFFFE2C55), modifier = Modifier.size(16.dp))
                                    Text("全部收藏夹", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFE2C55), fontWeight = FontWeight.SemiBold)
                                    Text("·", color = VersaColors.textFaint)
                                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = Color(0xFFFACE15), modifier = Modifier.size(16.dp))
                                    Text(
                                        activeFolder.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = VersaColors.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            } else if (folders.isNotEmpty()) {
                                // Native Douyin "收藏夹" section with visual folder cards
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("我的收藏夹 (${folders.size})", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = VersaColors.text)
                                        Text("点选按收藏夹查看", style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint)
                                    }
                                    LazyRow(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        items(folders, key = { it.id }) { folder ->
                                            Surface(
                                                onClick = { selectedFolderId = folder.id },
                                                shape = RoundedCornerShape(12.dp),
                                                color = VersaColors.surfaceCard,
                                                modifier = Modifier
                                                    .width(156.dp)
                                                    .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(12.dp)),
                                            ) {
                                                Row(
                                                    Modifier.padding(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                                ) {
                                                    Box(
                                                        Modifier
                                                            .size(44.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(VersaColors.surfaceHigh),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (folder.cover.isNotEmpty()) {
                                                            CoverImage(folder.cover, Modifier.fillMaxSize())
                                                        } else {
                                                            Icon(Icons.Outlined.Folder, contentDescription = null, tint = Color(0xFFFACE15), modifier = Modifier.size(20.dp))
                                                        }
                                                    }
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text(
                                                            folder.name,
                                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                            color = VersaColors.text,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        Text("进入查看 ›", fontSize = 10.sp, color = VersaColors.textDim)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Text(
                                        "全部收藏作品",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = VersaColors.textDim,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        when (val init = feed?.initial) {
            null, Load.Loading -> if (items.isEmpty()) {
                item(span = { GridItemSpan(3) }, key = "loading") {
                    Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFFFE2C55), strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                    }
                }
            }
            is Load.Failed -> if (items.isEmpty()) {
                item(span = { GridItemSpan(3) }, key = "failed") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        StatusView(
                            message = init.error.message.ifBlank { "暂无法加载列表（可能已设为私密）" },
                            actionLabel = "重试",
                            onAction = { vm.loadDouyinProfileTab(cacheKey, p.secUid, selectedTab, force = true) },
                        )
                    }
                }
            }
            is Load.Ready -> Unit
        }

        if (items.isEmpty() && feed?.initial is Load.Ready) {
            item(span = { GridItemSpan(3) }, key = "empty") {
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    Text(
                        when (selectedTab) {
                            "liked" -> "暂无公开喜欢的作品"
                            "collected" -> "暂无收藏作品"
                            "watchlater" -> "稍后再看列表为空"
                            else -> "暂时没有公开作品"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = VersaColors.textDim,
                    )
                }
            }
        } else if (items.isNotEmpty()) {
            itemsIndexed(items, key = { i, c -> "${selectedTab}:${selectedFolderId}:${c.id}:$i" }) { _, card ->
                val likes = card.extra["likes"]?.jsonPrimitive?.intOrNull ?: 0
                val privStatus = card.extra["privateStatus"]?.jsonPrimitive?.intOrNull ?: 0
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                        .background(VersaColors.surfaceHigh)
                        .clickable { vm.openCard(card, items) },
                ) {
                    CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
                    if (privStatus > 0) {
                        Row(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(5.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xB8000000))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp))
                            Text(
                                if (privStatus == 2) "好友可见" else "仅自己可见",
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (isMe && selectedTab == "collected" && activeFolder != null) {
                        Row(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(5.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xB8000000))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(Icons.Outlined.Folder, contentDescription = null, tint = Color(0xFFFACE15), modifier = Modifier.size(10.dp))
                            Text(
                                activeFolder.name,
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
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
            if (feed?.loadingMore == true) {
                item(span = { GridItemSpan(3) }, key = "loadingMore") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFFFE2C55), strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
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
