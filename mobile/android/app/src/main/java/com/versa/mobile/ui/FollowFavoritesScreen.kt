package com.versa.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Upload
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Aspect
import com.versa.mobile.core.DouyinChat
import com.versa.mobile.core.FeedPage
import com.versa.mobile.core.Mode
import com.versa.mobile.core.Shelf
import com.versa.mobile.core.ToastLevel
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bottom Tab #2:
 * - On login-free platforms (TVbox): shows "收藏" stored strictly locally on device,
 *   never uploaded, with user-controlled JSON export & import via Android SAF.
 * - On login-based platforms (B站/抖音/TikTok/YouTube/直播/红果/人人/喜马拉雅/番茄):
 *   shows "关注": loads real cloud follow / bangumi / subscription feed when signed in,
 *   or prompts to sign in when logged out.
 */
@Composable
fun FollowFavoritesScreen(vm: MobileViewModel) {
    val loginFree = isLoginFreeMode(vm.mode)
    when {
        loginFree -> LocalFavoritesPane(vm)
        vm.mode == Mode.DOUYIN -> DouyinMessagesPane(vm)
        else -> CloudFollowPane(vm)
    }
}

/**
 * Native Douyin-style "消息" screen for Tab #2 on Mode.DOUYIN:
 * - Top bar with platform switcher + "消息" title + refresh button
 * - 4 iconic shortcut tiles (新增粉丝 / 赞 / @我的 / 评论) that filter real notifications
 * - Real Douyin notice rows loaded from `channel = "notices"` (avatar, author, action, preview, time)
 */
private data class DouyinMsgTile(
    val key: String,
    val label: String,
    val bg: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DouyinMessagesPane(vm: MobileViewModel) {
    val signedIn = vm.isSignedIn(Mode.DOUYIN)
    val accent = LocalAccent.current
    var msgTab by remember { mutableStateOf(0) } // 0 = 聊天, 1 = 互动, 2 = 我的
    var filterTag by remember { mutableStateOf("全部") }

    LaunchedEffect(signedIn, msgTab) {
        if (signedIn) {
            when (msgTab) {
                0 -> {
                    vm.loadDouyinChats(force = true, silent = vm.douyinChats is Load.Ready)
                    while (true) {
                        kotlinx.coroutines.delay(15_000L)
                        vm.loadDouyinChats(force = true, silent = true)
                    }
                }
                1 -> {
                    vm.selectFollowChannel("notices")
                    vm.refreshFollowFeed()
                }
                2 -> vm.loadDouyinMe()
            }
        }
    }

    Column(Modifier.fillMaxSize().background(VersaColors.ground)) {
        // Native Douyin top bar with centered [聊天 | 互动 | 我的] switcher
        Row(
            Modifier
                .fillMaxWidth()
                .background(VersaColors.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PlatformSwitchCornerChip(vm, showLabel = false)
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("聊天", "互动", "我的").forEachIndexed { idx, title ->
                    val selected = msgTab == idx
                    val barWidth by animateDpAsState(
                        targetValue = if (selected) 22.dp else 0.dp,
                        animationSpec = spring(dampingRatio = 1.0f, stiffness = 480f),
                        label = "msgTabBar",
                    )
                    Column(
                        modifier = Modifier.clickable { msgTab = idx }.padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) VersaColors.text else VersaColors.textDim,
                        )
                        Spacer(Modifier.height(3.dp))
                        Box(
                            Modifier
                                .width(barWidth.coerceAtLeast(0.dp))
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (selected) Color(0xFFFE2C55) else Color.Transparent),
                        )
                    }
                }
            }
            if (signedIn) {
                IconButton(onClick = {
                    when (msgTab) {
                        0 -> vm.loadDouyinChats(force = true)
                        1 -> vm.refreshFollowFeed()
                        2 -> vm.loadDouyinMe(force = true)
                    }
                }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = VersaColors.textDim)
                }
            } else {
                Spacer(Modifier.width(36.dp))
            }
        }
        CupertinoHairline()

        if (!signedIn) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = accent, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text("登录抖音查看聊天与互动消息", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = VersaColors.text)
                Spacer(Modifier.height(6.dp))
                Text(
                    "登录后可同步查看好友/群组私信、新增粉丝、点赞、@我的与评论回复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = VersaColors.textDim,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = { vm.startLogin(Mode.DOUYIN) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFE2C55), contentColor = Color.White),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Text("立即登录抖音", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp))
                }
            }
            return
        }

        AnimatedContent(
            targetState = msgTab,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { dir * it / 5 } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -dir * it / 6 } + fadeOut(tween(140)))
            },
            label = "douyinMsgSubTab",
        ) { activeMsgTab ->
        if (activeMsgTab == 2) {
            // --- Tab 2: 我的 (Native Douyin personal profile: 作品 / 喜欢 / 收藏 / 稍后再看) ---
            val meLoad = vm.douyinMe
            PullToRefreshBox(
                isRefreshing = meLoad is Load.Loading,
                onRefresh = { vm.loadDouyinMe(force = true) },
                modifier = Modifier.fillMaxSize(),
            ) {
                when (meLoad) {
                    null, Load.Loading -> LoadingView("正在加载我的抖音主页…")
                    is Load.Failed -> ErrorView(vm, meLoad.error) { vm.loadDouyinMe(force = true) }
                    is Load.Ready -> DouyinProfileBody(
                        vm = vm,
                        p = meLoad.value,
                        isMe = true,
                    )
                }
            }
        } else if (activeMsgTab == 0) {
            // --- Tab 0: 聊天 (Top recent-friends avatar strip + Friends & Group Chats) ---
            val chatLoad = vm.douyinChats
            PullToRefreshBox(
                isRefreshing = chatLoad is Load.Loading,
                onRefresh = { vm.loadDouyinChats(force = true) },
                modifier = Modifier.fillMaxSize(),
            ) {
                when (chatLoad) {
                    null, Load.Loading -> LoadingView("正在加载私信与群聊…")
                    is Load.Failed -> ErrorView(vm, chatLoad.error) { vm.loadDouyinChats(force = true) }
                    is Load.Ready -> {
                        val chats = chatLoad.value
                        if (chats.isEmpty()) {
                            StatusView("暂时还没有好友或群组聊天记录")
                        } else {
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
                                // Native Douyin top horizontal "最近联系 / 好友" avatar strip
                                item(key = "recent_strip") {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        items(chats.take(12), key = { "strip:${it.id}" }) { ch ->
                                            Column(
                                                modifier = Modifier
                                                    .width(60.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { vm.openDouyinChat(ch) }
                                                    .padding(vertical = 2.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                Box(Modifier.size(52.dp)) {
                                                    Box(
                                                        Modifier
                                                            .size(52.dp)
                                                            .clip(CircleShape)
                                                            .background(VersaColors.surfaceHigh)
                                                            .border(1.5.dp, Color(0x33FE2C55), CircleShape),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (ch.peerAvatar.isNotEmpty()) {
                                                            CoverImage(ch.peerAvatar, Modifier.fillMaxSize())
                                                        } else {
                                                            Text(ch.peerName.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = VersaColors.text, fontWeight = FontWeight.Bold)
                                                        }
                                                    }
                                                    Box(
                                                        Modifier
                                                            .align(Alignment.BottomEnd)
                                                            .size(13.dp)
                                                            .clip(CircleShape)
                                                            .background(VersaColors.ground)
                                                            .padding(2.dp)
                                                            .clip(CircleShape)
                                                            .background(if (ch.group) VersaColors.systemBlue else Color(0xFF22C55E)),
                                                    )
                                                }
                                                Text(
                                                    ch.peerName.ifBlank { "好友" },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = VersaColors.textDim,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    CupertinoHairline()
                                }
                                items(chats.indices.toList(), key = { i -> "${chats[i].id}:$i" }) { i ->
                                    val ch = chats[i]
                                    val lastMsg = ch.messages.lastOrNull()
                                    val hasUnreadHint = lastMsg != null && !lastMsg.mine && !lastMsg.tip
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { vm.openDouyinChat(ch) }
                                            .padding(horizontal = 16.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(Modifier.size(50.dp)) {
                                            Box(
                                                Modifier
                                                    .size(50.dp)
                                                    .clip(CircleShape)
                                                    .background(VersaColors.surfaceHigh),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (ch.peerAvatar.isNotEmpty()) {
                                                    CoverImage(ch.peerAvatar, Modifier.fillMaxSize())
                                                } else {
                                                    Text(ch.peerName.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = VersaColors.text, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (hasUnreadHint) {
                                                Box(
                                                    Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(11.dp)
                                                        .clip(CircleShape)
                                                        .background(VersaColors.ground)
                                                        .padding(1.5.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0xFFFE2C55)),
                                                )
                                            }
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Row(
                                                    Modifier.weight(1f),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        ch.peerName.ifBlank { "抖音好友" },
                                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = VersaColors.text,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                    if (ch.group) {
                                                        Surface(shape = RoundedCornerShape(4.dp), color = VersaColors.systemBlue.copy(alpha = 0.16f)) {
                                                            Text("群聊", style = MaterialTheme.typography.labelSmall, color = VersaColors.systemBlue, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                                        }
                                                    }
                                                }
                                                if (ch.lastTime.isNotEmpty()) {
                                                    Text(
                                                        ch.lastTime,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = VersaColors.textFaint,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        textAlign = TextAlign.End,
                                                    )
                                                }
                                            }
                                            Text(
                                                ch.lastText.ifBlank { "点击查看最近消息" },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (hasUnreadHint) VersaColors.text else VersaColors.textDim,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    CupertinoHairline(insetStart = 78.dp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // --- Tab 1: 互动 (Notices with fixed click navigation) ---
            Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(VersaColors.surface)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                val tiles = listOf(
                    DouyinMsgTile("关注", "新增粉丝", Color(0xFF4F8CFF), Icons.Outlined.PersonAdd),
                    DouyinMsgTile("赞", "赞", Color(0xFFFF4D6A), Icons.Outlined.FavoriteBorder),
                    DouyinMsgTile("回复", "@我的", Color(0xFFFF9F1C), Icons.Outlined.AlternateEmail),
                    DouyinMsgTile("评论", "评论", Color(0xFF2EC4B6), Icons.Outlined.ChatBubbleOutline),
                )
                tiles.forEach { t ->
                    val active = filterTag == t.key
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { filterTag = if (active) "全部" else t.key }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (active) t.bg else t.bg.copy(alpha = 0.88f))
                                .then(if (active) Modifier.border(2.dp, VersaColors.text, RoundedCornerShape(16.dp)) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(t.icon, contentDescription = t.label, tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Text(
                            t.label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                            color = if (active) accent else VersaColors.text,
                        )
                    }
                }
            }
            CupertinoHairline()

            val feedKey = vm.feedKey(Mode.DOUYIN, "notices")
            val state = vm.feeds[feedKey]
            val isRefreshing = state?.load is Load.Loading

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = vm::refreshFollowFeed,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                when (val load = state?.load) {
                    null, Load.Loading -> LoadingView("正在加载互动消息…")
                    is Load.Failed -> ErrorView(vm, load.error, retry = vm::refreshFollowFeed)
                    is Load.Ready -> {
                        val all = load.value.items
                        val shown = if (filterTag == "全部") all else all.filter {
                            it.badge.contains(filterTag) || it.subtitle.contains(filterTag)
                        }
                        if (shown.isEmpty()) {
                            StatusView(if (filterTag == "全部") "暂时还没有新互动" else "暂无「$filterTag」类消息")
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 8.dp),
                            ) {
                                itemsIndexed(shown, key = { i, c -> "${c.id}:$i" }) { _, item ->
                                    val noticeTime = item.extra["noticeTime"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                    val videoId = item.extra["videoId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                    val authorSecUid = item.extra["authorSecUid"]?.jsonPrimitive?.contentOrNull
                                        .orEmpty().ifBlank { item.authorId }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                when {
                                                    videoId.isNotEmpty() -> vm.openDouyinVideoById(videoId, item.subtitle, item.cover)
                                                    authorSecUid.isNotEmpty() -> vm.openDouyinProfile(authorSecUid, item.title, item.cover)
                                                    else -> vm.showToast("该条消息暂无可跳转内容")
                                                }
                                            }
                                            .padding(horizontal = 16.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .background(VersaColors.surfaceHigh)
                                                .clickable {
                                                    if (authorSecUid.isNotEmpty()) vm.openDouyinProfile(authorSecUid, item.title, item.cover)
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (item.cover.isNotEmpty()) {
                                                CoverImage(item.cover, Modifier.fillMaxSize())
                                            } else {
                                                Text(item.title.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = VersaColors.text, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    item.title.ifBlank { "抖音用户" },
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = VersaColors.text,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (noticeTime.isNotEmpty()) {
                                                    Text(noticeTime, style = MaterialTheme.typography.labelSmall, color = VersaColors.textFaint)
                                                }
                                            }
                                            val msgLine = listOf(item.badge, item.subtitle).filter { it.isNotBlank() }.joinToString("：")
                                            Text(
                                                msgLine.ifBlank { "与你进行了互动" },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = VersaColors.textDim,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    CupertinoHairline(insetStart = 76.dp)
                                }
                            }
                        }
                    }
                }
            }
            }
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CloudFollowPane(vm: MobileViewModel) {
    val mode = vm.mode
    val info = vm.modeInfo(mode)
    val accent = LocalAccent.current
    val signedIn = vm.isSignedIn(mode)
    val followTabs = remember(mode) { cloudFollowChannelsFor(mode) }
    val activeCh = vm.followChannelId?.takeIf { id -> followTabs.any { it.first == id } }
        ?: followTabs.firstOrNull()?.first

    LaunchedEffect(mode, signedIn, activeCh) {
        if (signedIn && activeCh != null) {
            vm.selectFollowChannel(activeCh)
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Header with top-left platform switcher icon
        Row(
            Modifier
                .fillMaxWidth()
                .background(VersaColors.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PlatformSwitchCornerChip(vm)
            Text(
                text = "关注",
                style = MaterialTheme.typography.titleLarge,
                color = VersaColors.text,
                modifier = Modifier.weight(1f),
            )
            if (signedIn) {
                CupertinoCircleButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = "刷新关注",
                    onClick = vm::refreshFollowFeed,
                    tint = VersaColors.textDim,
                    size = 34.dp,
                )
            }
        }
        CupertinoHairline()

        if (!signedIn) {
            // Login prompt when not authenticated on this platform
            Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Image(
                        painterResource(mode.icon),
                        contentDescription = info.label,
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)),
                    )
                    Text(
                        text = "登录 ${info.label} 查看关注与追番",
                        style = MaterialTheme.typography.titleLarge,
                        color = VersaColors.text,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "登录验证通过后，将自动同步你在 ${info.label} 的真实关注动态、追番/追剧或订阅内容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = VersaColors.textDim,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { vm.startLogin(mode, preferWeb = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth(0.72f).height(44.dp),
                    ) {
                        Text("立即登录 ${info.label}", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { vm.companionSheetOpen = true },
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth(0.72f).height(42.dp),
                    ) {
                        Text("通过桌面伴侣一键同步登录", color = VersaColors.text)
                    }
                }
            }
            return
        }

        // Sub-channel switcher when platform has multiple follow/tracking feeds (e.g. B站 关注动态 / 追番与收藏)
        if (followTabs.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(followTabs, key = { it.first }) { (id, title) ->
                    val selected = id == activeCh
                    Surface(
                        onClick = { vm.selectFollowChannel(id) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) accent.copy(alpha = 0.2f) else VersaColors.surfaceCard,
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) accent else VersaColors.textDim,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        val chId = activeCh ?: return
        val key = vm.feedKey(mode, chId)
        val state = vm.feeds[key]
        val isRefreshing = state?.load is Load.Loading

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = vm::refreshFollowFeed,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when (val load = state?.load ?: Load.Loading) {
                Load.Loading -> LoadingView("正在读取 ${info.label} 关注内容…")
                is Load.Failed -> ErrorView(vm, load.error, retry = vm::refreshFollowFeed)
                is Load.Ready -> CloudFollowFeedContent(vm, key, load.value)
            }
        }
    }
}

@Composable
private fun CloudFollowFeedContent(vm: MobileViewModel, key: String, page: FeedPage) {
    val shelves = page.shelves.filter { it.items.isNotEmpty() }
    val items = page.items
    if (shelves.isNotEmpty()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(shelves, key = { it.id }) { shelf: Shelf ->
                val aspect = if (vm.mode.vertical && shelf.aspect == Aspect.LANDSCAPE) Aspect.VERTICAL else shelf.aspect
                val cardW = if (aspect == Aspect.LANDSCAPE) 196.dp else 112.dp
                Column {
                    SectionHeader(shelf.title)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(shelf.items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { _, card ->
                            MediaPosterCard(
                                card = card,
                                aspect = aspect,
                                width = cardW,
                                onClick = { vm.openCard(card, shelf.items, key) },
                            )
                        }
                    }
                }
            }
        }
        return
    }
    if (items.isEmpty()) {
        StatusView("当前还没有关注或追番内容")
        return
    }
    val aspect = if (vm.mode.vertical) Aspect.VERTICAL else items.first().aspect
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cols = if (vm.mode == Mode.YOUTUBE && aspect == Aspect.LANDSCAPE) 1 else phoneGridColumns(maxWidth, aspect)
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(items, key = { i, c -> "${c.source.id}:${c.id}:$i" }) { _, card ->
                MediaPosterCard(
                    card = card,
                    aspect = aspect,
                    onClick = { vm.openCard(card, items, key) },
                )
            }
        }
    }
}

@Composable
private fun LocalFavoritesPane(vm: MobileViewModel) {
    val context = LocalContext.current
    val accent = LocalAccent.current
    var showAllPlatforms by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val json = vm.exportLocalFavoritesJson()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            } ?: error("无法写入目标文件")
        }.onSuccess {
            vm.showToast("已导出 ${vm.localFavorites.size} 条本地收藏")
        }.onFailure {
            vm.showToast("导出失败：${it.message ?: "写入出错"}", ToastLevel.ERROR)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: error("无法读取文件")
        }.onSuccess { raw ->
            vm.importLocalFavoritesJson(raw)
        }.onFailure {
            vm.showToast("读取导入文件失败：${it.message ?: "IO 错误"}", ToastLevel.ERROR)
        }
    }

    val filtered = remember(vm.localFavorites, vm.mode, showAllPlatforms) {
        if (showAllPlatforms) vm.localFavorites else vm.localFavorites.filter { it.card.source == vm.mode }
    }

    Column(Modifier.fillMaxSize()) {
        // Header with top-left platform switcher + Export/Import buttons
        Row(
            Modifier
                .fillMaxWidth()
                .background(VersaColors.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlatformSwitchCornerChip(vm)
            Text(
                text = "收藏",
                style = MaterialTheme.typography.titleLarge,
                color = VersaColors.text,
                modifier = Modifier.weight(1f),
            )
            Surface(
                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                shape = RoundedCornerShape(16.dp),
                color = VersaColors.surfaceHigh,
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, tint = VersaColors.text, modifier = Modifier.size(15.dp))
                    Text("导入", style = MaterialTheme.typography.labelMedium, color = VersaColors.text)
                }
            }
            Surface(
                onClick = {
                    if (vm.localFavorites.isEmpty()) {
                        vm.showToast("暂无可导出的本地收藏")
                    } else {
                        val stamp = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
                        exportLauncher.launch("versa-favorites-$stamp.json")
                    }
                },
                shape = RoundedCornerShape(16.dp),
                color = accent.copy(alpha = 0.18f),
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.Upload, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                    Text("导出", style = MaterialTheme.typography.labelMedium, color = accent)
                }
            }
        }
        CupertinoHairline()

        // Privacy badge & scope filter
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = VersaColors.ok, modifier = Modifier.size(14.dp))
            Text(
                "仅保存在本机，绝不上传云端",
                style = MaterialTheme.typography.labelSmall,
                color = VersaColors.textDim,
                modifier = Modifier.weight(1f),
            )
            if (vm.localFavorites.size != filtered.size || showAllPlatforms) {
                Text(
                    if (showAllPlatforms) "仅看 ${vm.modeInfo().label}" else "查看全部 (${vm.localFavorites.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    modifier = Modifier.clickable { showAllPlatforms = !showAllPlatforms },
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(VersaColors.surfaceCard),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.BookmarkBorder, contentDescription = null, tint = VersaColors.textDim, modifier = Modifier.size(28.dp))
                    }
                    Text("还没有本地收藏", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                    Text(
                        "在影片详情页或播放页点击「收藏」即可保存到本机，支持随时导出 JSON 备份或导入迁移。",
                        style = MaterialTheme.typography.bodySmall,
                        color = VersaColors.textDim,
                        textAlign = TextAlign.Center,
                    )
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Text("从本地备份文件导入", color = VersaColors.text)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filtered, key = { it.key }) { entry ->
                    val card = entry.card
                    Surface(
                        onClick = { vm.openCard(card, filtered.map { it.card }) },
                        shape = RoundedCornerShape(12.dp),
                        color = VersaColors.surfaceCard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(12.dp)),
                    ) {
                        Row(
                            Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CoverImage(
                                LocalCoverUrl.current(card),
                                Modifier.size(width = 76.dp, height = 98.dp).clip(RoundedCornerShape(8.dp)),
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    card.title.ifBlank { "未命名" },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = VersaColors.text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOf(
                                    vm.modeInfo(card.source).label,
                                    card.score.takeIf { it.isNotEmpty() }?.let { "★ $it" },
                                    card.badge.takeIf { it.isNotEmpty() },
                                ).filterNotNull().joinToString(" · ")
                                if (meta.isNotEmpty()) {
                                    Text(meta, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, maxLines = 1)
                                }
                                if (card.subtitle.isNotEmpty()) {
                                    Text(card.subtitle, style = MaterialTheme.typography.bodySmall, color = VersaColors.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton(onClick = { vm.removeLocalFavorite(entry) }) {
                                Icon(Icons.Outlined.Close, contentDescription = "移出收藏", tint = VersaColors.textFaint, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Shared top-left platform logo chip that opens the PlatformPickerSheet on tap. */
@Composable
fun PlatformSwitchCornerChip(vm: MobileViewModel, showLabel: Boolean = false) {
    val info = vm.modeInfo()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { vm.modePickerOpen = true }
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Image(
            painterResource(vm.mode.icon),
            contentDescription = "切换平台（当前 ${info.label}）",
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(8.dp)),
        )
        if (showLabel) {
            Text(
                text = info.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = VersaColors.text,
                maxLines = 1,
            )
            Icon(
                Icons.Outlined.KeyboardArrowDown,
                contentDescription = "切换平台",
                tint = VersaColors.textDim,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
