package com.versa.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val DOUYIN_EMOJI_REGEX = Regex("\\[[^\\[\\]]{1,12}]")

private val DOUYIN_EMOJI_FALLBACK = mapOf(
    "[赞]" to "👍",
    "[赞同]" to "👍",
    "[强]" to "👍",
    "[捂脸]" to "🤦",
    "[玫瑰]" to "🌹",
    "[比心]" to "🫶",
    "[爱心]" to "❤️",
    "[666]" to "🤙",
    "[微笑]" to "🙂",
    "[偷笑]" to "🤭",
    "[泣不成声]" to "😭",
    "[大哭]" to "😭",
    "[流泪]" to "😢",
    "[笑哭]" to "😂",
    "[破涕为笑]" to "😂",
    "[狗头]" to "🐶",
    "[大笑]" to "😄",
    "[哈哈]" to "😆",
    "[呲牙]" to "😁",
    "[色]" to "😍",
    "[发怒]" to "😠",
    "[惊呆]" to "😲",
    "[震惊]" to "😱",
    "[加油]" to "💪",
    "[害羞]" to "😳",
    "[灵机一动]" to "💡",
    "[来看我]" to "👀",
    "[击掌]" to "🙌",
    "[抱抱]" to "🤗",
    "[酷拽]" to "😎",
    "[可爱]" to "🥰",
    "[委屈]" to "🥺",
    "[白眼]" to "🙄",
    "[奸笑]" to "😏",
    "[鼓掌]" to "👏",
    "[思考]" to "🤔",
    "[得意]" to "😌",
    "[送心]" to "💝",
    "[火]" to "🔥",
    "[赞美]" to "👏",
    "[握手]" to "🤝",
    "[抱拳]" to "🙏",
    "[合十]" to "🙏",
    "[祈祷]" to "🙏",
    "[吐血]" to "😵",
    "[石化]" to "🗿",
    "[吃瓜]" to "🍉",
    "[啤酒]" to "🍺",
    "[咖啡]" to "☕",
    "[蛋糕]" to "🎂",
    "[礼花]" to "🎉",
    "[烟花]" to "🎆",
)

/**
 * Shared Douyin rich-text renderer used in both Comments and Chat bubbles:
 * - Renders official Douyin `[表情]` tokens as inline images when available from `/api/v1/douyin/emojis`
 * - Falls back cleanly to matching Unicode emojis so users never see ugly raw `[xxx]` brackets
 */
@Composable
fun DouyinRichText(
    text: String,
    emojis: Map<String, String>,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val inlineMap = remember(text, emojis) {
        if (emojis.isEmpty()) emptyMap()
        else {
            val found = LinkedHashMap<String, InlineTextContent>()
            DOUYIN_EMOJI_REGEX.findAll(text).forEach { m ->
                val token = m.value
                val url = emojis[token]
                if (!url.isNullOrBlank() && !found.containsKey(token)) {
                    found[token] = InlineTextContent(
                        Placeholder(width = 19.sp, height = 19.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.Center),
                    ) {
                        CoverImage(url, Modifier.fillMaxSize())
                    }
                }
            }
            found
        }
    }
    val annotated = remember(text, inlineMap) {
        buildAnnotatedString {
            var cursor = 0
            DOUYIN_EMOJI_REGEX.findAll(text).forEach { m ->
                if (m.range.first > cursor) append(text.substring(cursor, m.range.first))
                val token = m.value
                when {
                    inlineMap.containsKey(token) -> appendInlineContent(token, token)
                    DOUYIN_EMOJI_FALLBACK.containsKey(token) -> append(DOUYIN_EMOJI_FALLBACK[token]!!)
                    else -> append(token)
                }
                cursor = m.range.last + 1
            }
            if (cursor < text.length) append(text.substring(cursor))
        }
    }
    Text(
        text = annotated,
        inlineContent = inlineMap,
        style = style,
        color = color,
        modifier = modifier,
    )
}

/**
 * Native Douyin curved forward-share arrow icon (instead of Material's 3-dot triangle).
 */
@Composable
fun DouyinShareArrowIcon(
    tint: Color = Color(0xF5FFFFFF),
    size: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            // Iconic Douyin sweeping curved forward arrow
            moveTo(w * 0.56f, h * 0.16f)
            lineTo(w * 0.92f, h * 0.45f)
            lineTo(w * 0.56f, h * 0.74f)
            lineTo(w * 0.56f, h * 0.57f)
            cubicTo(w * 0.30f, h * 0.57f, w * 0.15f, h * 0.67f, w * 0.08f, h * 0.84f)
            cubicTo(w * 0.12f, h * 0.52f, w * 0.28f, h * 0.35f, w * 0.56f, h * 0.34f)
            close()
        }
        // Subtle drop-shadow for contrast over bright video
        val shadow = Path().apply { addPath(path, Offset(0f, 2.5f)) }
        drawPath(shadow, Color(0x4D000000))
        drawPath(path, tint)
    }
}

/**
 * Native Douyin rounded speech bubble icon with 3 crisp dots inside.
 */
@Composable
fun DouyinCommentBubbleIcon(
    tint: Color = Color(0xF5FFFFFF),
    size: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val bubbleH = h * 0.74f
        val rx = w * 0.36f
        // Subtle shadow
        drawRoundRect(
            color = Color(0x4D000000),
            topLeft = Offset(w * 0.08f, h * 0.10f + 2.5f),
            size = Size(w * 0.84f, bubbleH),
            cornerRadius = CornerRadius(rx, rx),
        )
        // Filled speech bubble body
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.08f, h * 0.10f),
            size = Size(w * 0.84f, bubbleH),
            cornerRadius = CornerRadius(rx, rx),
        )
        // Small rounded tail at bottom-left
        val tail = Path().apply {
            moveTo(w * 0.24f, h * 0.76f)
            lineTo(w * 0.18f, h * 0.91f)
            lineTo(w * 0.42f, h * 0.80f)
            close()
        }
        drawPath(tail, tint)
        // 3 native crisp inner dots
        val dotY = h * 0.47f
        val dotR = w * 0.055f
        val dotColor = Color(0xCC18181E)
        drawCircle(dotColor, dotR, Offset(w * 0.32f, dotY))
        drawCircle(dotColor, dotR, Offset(w * 0.50f, dotY))
        drawCircle(dotColor, dotR, Offset(w * 0.68f, dotY))
    }
}

/**
 * Collapsible native Douyin emoji grid picker (toggled only when user taps the smiley icon).
 */
@Composable
fun DouyinEmojiPickerGrid(
    emojis: Map<String, String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = remember(emojis) {
        if (emojis.isNotEmpty()) emojis.entries.take(70).map { it.key to it.value }
        else DOUYIN_EMOJI_FALLBACK.entries.map { it.key to "" }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(7),
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFFFFF)),
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(entries, key = { it.first }) { (token, url) ->
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onPick(token) },
                contentAlignment = Alignment.Center,
            ) {
                if (url.isNotEmpty()) {
                    CoverImage(url, Modifier.size(28.dp))
                } else {
                    Text(DOUYIN_EMOJI_FALLBACK[token] ?: token, fontSize = 22.sp)
                }
            }
        }
    }
}

/**
 * Full-screen dark lightbox preview for comment photos, stickers, and chat images.
 */
@Composable
fun FullScreenImagePreviewDialog(
    imageUrl: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xEB000000))
                .clickable(onClick = onDismiss)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            CoverImage(
                url = imageUrl,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}
