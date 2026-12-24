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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.versa.mobile.core.DouyinChat
import com.versa.mobile.core.DouyinChatMsg
import com.versa.mobile.ui.theme.VersaColors

/**
 * Full-screen native Douyin Chat conversation page:
 * - Native top header (← + peer avatar + peer/group name + 群聊 badge)
 * - Auto-scrolled message thread with left/right bubbles, sticker images,
 *   and rich 3:4 shared video cards (cover + play circle + title) that open video directly!
 */
@Composable
fun DouyinChatScreen(vm: MobileViewModel, chat: DouyinChat) {
    val listState = rememberLazyListState()
    var inputText by remember(chat.id) { mutableStateOf("") }
    var showEmojiPicker by remember(chat.id) { mutableStateOf(false) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }
    previewImageUrl?.let { url ->
        FullScreenImagePreviewDialog(url) { previewImageUrl = null }
    }
    LaunchedEffect(chat.id) {
        vm.loadDouyinChats(force = true, silent = true)
        while (true) {
            kotlinx.coroutines.delay(10_000L)
            vm.loadDouyinChats(force = true, silent = true)
        }
    }
    LaunchedEffect(chat.id, chat.messages.size) {
        if (chat.messages.isNotEmpty()) {
            listState.animateScrollToItem(chat.messages.lastIndex)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(VersaColors.ground)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .imePadding(),
    ) {
        // Native Douyin Chat top bar
        Row(
            Modifier
                .fillMaxWidth()
                .background(VersaColors.surface)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = vm::popOverlay) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = VersaColors.text)
            }
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(VersaColors.surfaceHigh)
                    .clickable {
                        if (!chat.group && chat.peerId.isNotEmpty()) {
                            vm.openDouyinProfile(chat.peerId, chat.peerName, chat.peerAvatar)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (chat.peerAvatar.isNotEmpty()) {
                    CoverImage(chat.peerAvatar, Modifier.fillMaxSize())
                } else {
                    Text(chat.peerName.take(1).uppercase(), style = MaterialTheme.typography.labelLarge, color = VersaColors.text, fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        chat.peerName.ifBlank { "抖音好友" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = VersaColors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (chat.group) {
                        Surface(shape = RoundedCornerShape(4.dp), color = VersaColors.systemBlue.copy(alpha = 0.16f)) {
                            Text("群聊", style = MaterialTheme.typography.labelSmall, color = VersaColors.systemBlue, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                }
            }
        }
        CupertinoHairline()

        if (chat.messages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("暂无最近聊天消息", style = MaterialTheme.typography.bodyMedium, color = VersaColors.textDim)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(chat.messages, key = { i, _ -> i }) { _, msg ->
                    DouyinChatMessageRow(vm, chat, msg, onImageClick = { previewImageUrl = it })
                }
            }
        }

        // Native Douyin bottom chat input bar with real IM text sending + collapsible emoji picker
        CupertinoHairline()
        Column(
            Modifier
                .fillMaxWidth()
                .background(VersaColors.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it.take(300) },
                    placeholder = { Text("发送消息…", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { showEmojiPicker = !showEmojiPicker }) {
                    Icon(
                        Icons.Outlined.SentimentSatisfied,
                        contentDescription = "表情",
                        tint = if (showEmojiPicker) Color(0xFFFE2C55) else VersaColors.textDim,
                    )
                }
                Button(
                    onClick = {
                        vm.sendDouyinChatMessage(chat, inputText) {
                            inputText = ""
                            showEmojiPicker = false
                        }
                    },
                    enabled = inputText.isNotBlank() && !vm.douyinChatSending,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFE2C55), contentColor = Color.White),
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(if (vm.douyinChatSending) "发送中" else "发送", fontWeight = FontWeight.Bold)
                }
            }
            if (showEmojiPicker) {
                DouyinEmojiPickerGrid(
                    emojis = vm.douyinEmojis,
                    onPick = { token -> if (inputText.length + token.length <= 300) inputText += token },
                )
            }
        }
    }
}

@Composable
private fun DouyinChatMessageRow(
    vm: MobileViewModel,
    chat: DouyinChat,
    msg: DouyinChatMsg,
    onImageClick: (String) -> Unit = {},
) {
    if (msg.tip) {
        Text(
            text = msg.text,
            style = MaterialTheme.typography.labelSmall,
            color = VersaColors.textFaint,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        return
    }

    val peerAvatar = msg.senderAvatar.ifBlank { chat.peerAvatar }
    val senderName = msg.senderName.ifBlank { chat.peerName }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (msg.timeText.isNotEmpty()) {
            Text(
                text = msg.timeText,
                fontSize = 10.sp,
                color = VersaColors.textFaint,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (msg.mine) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Top,
        ) {
            if (!msg.mine) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(VersaColors.surfaceHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (peerAvatar.isNotEmpty()) {
                        CoverImage(peerAvatar, Modifier.fillMaxSize())
                    } else {
                        Text(senderName.take(1).uppercase(), style = MaterialTheme.typography.labelLarge, color = VersaColors.text, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.width(9.dp))
            }

            Column(
                horizontalAlignment = if (msg.mine) Alignment.End else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!msg.mine && chat.group && msg.senderName.isNotEmpty()) {
                    Text(msg.senderName, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim)
                }

                when {
                    // Rich native Douyin Shared Video Card
                    msg.shareVideoId.isNotEmpty() -> {
                        DouyinSharedVideoCard(
                            title = msg.shareTitle,
                            cover = msg.shareCover,
                            onClick = { vm.openDouyinVideoById(msg.shareVideoId, msg.shareTitle, msg.shareCover) },
                        )
                    }
                    // Standalone Sticker / Emoji Image (tap for full-screen preview)
                    msg.stickerUrl.isNotEmpty() -> {
                        Box(
                            Modifier
                                .size(112.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(VersaColors.surfaceCard)
                                .clickable { onImageClick(msg.stickerUrl) },
                        ) {
                            CoverImage(msg.stickerUrl, Modifier.fillMaxSize())
                        }
                    }
                    // Standard Text Message Bubble
                    else -> {
                        Box(
                            Modifier
                                .widthIn(max = 260.dp)
                                .clip(
                                    RoundedCornerShape(
                                        topStart = if (msg.mine) 16.dp else 4.dp,
                                        topEnd = if (msg.mine) 4.dp else 16.dp,
                                        bottomStart = 16.dp,
                                        bottomEnd = 16.dp,
                                    ),
                                )
                                .background(if (msg.mine) Color(0xFF2F88FF) else VersaColors.surfaceCard)
                                .then(
                                    if (!msg.mine) Modifier.border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
                                    else Modifier,
                                )
                                .padding(horizontal = 13.dp, vertical = 9.dp),
                        ) {
                            DouyinRichText(
                                text = msg.text.ifBlank { "[消息]" },
                                emojis = vm.douyinEmojis,
                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                                color = if (msg.mine) Color.White else VersaColors.text,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Native Douyin-style 3:4 shared video card inside chat conversations. */
@Composable
private fun DouyinSharedVideoCard(title: String, cover: String, onClick: () -> Unit) {
    Column(
        Modifier
            .width(164.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(VersaColors.surfaceCard)
            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .background(Color(0xFF14151B)),
        ) {
            if (cover.isNotEmpty()) {
                CoverImage(cover, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxSize().background(CardBottomScrim))
            // Centered translucent play circle
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0x80000000))
                    .border(1.dp, Color(0x88FFFFFF), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = "播放", tint = Color.White, modifier = Modifier.size(26.dp))
            }
            if (title.isNotEmpty()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 7.dp),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("抖音视频", fontSize = 10.sp, color = VersaColors.textDim, fontWeight = FontWeight.Medium)
            Text("点击观看 ›", fontSize = 10.sp, color = Color(0xFFFE2C55), fontWeight = FontWeight.SemiBold)
        }
    }
}
