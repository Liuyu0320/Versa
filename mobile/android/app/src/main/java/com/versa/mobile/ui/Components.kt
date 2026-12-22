package com.versa.mobile.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.versa.mobile.core.Aspect
import com.versa.mobile.core.ErrorAction
import com.versa.mobile.core.ErrorDetail
import com.versa.mobile.core.MediaCard
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors

val LocalImageLoader = staticCompositionLocalOf<ImageLoader?> { null }
val LocalCoverUrl = staticCompositionLocalOf<(MediaCard) -> String> { { it.cover } }

val BottomScrim = Brush.verticalGradient(listOf(Color.Transparent, Color(0xB8000000), Color(0xF5000000)))
val TopScrim = Brush.verticalGradient(listOf(Color(0xB8000000), Color(0x38000000), Color.Transparent))

/** Subtle 0.5dp Apple HIG hairline divider. */
@Composable
fun CupertinoHairline(
    modifier: Modifier = Modifier,
    insetStart: Dp = 0.dp,
) {
    HorizontalDivider(
        modifier = modifier.padding(start = insetStart),
        thickness = 0.5.dp,
        color = VersaColors.separator,
    )
}

/** Classic iOS Settings colorful rounded-square icon badge (28dp). */
@Composable
fun CupertinoIconBadge(
    icon: ImageVector,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    iconTint: Color = Color.White,
    size: Dp = 28.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(7.dp))
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(size * 0.62f),
        )
    }
}

/** Authentic Apple iOS Segmented Control with elevated capsule thumb. */
@Composable
fun CupertinoSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(VersaColors.surfaceCard)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) VersaColors.pillFill else Color.Transparent)
                    .clickable { onSelect(idx) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected) Color.White else VersaColors.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Frosted circular Apple-style icon button (used in headers & player chrome). */
@Composable
fun CupertinoCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = VersaColors.text,
    containerColor: Color = VersaColors.surfaceCard,
    size: Dp = 36.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "circleBtnScale",
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(containerColor)
            .border(0.5.dp, VersaColors.glassBorder, CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(19.dp))
    }
}

@Composable
fun CoverImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alpha: Float = 1f,
) {
    val loader = LocalImageLoader.current
    if (url.isBlank() || loader == null) {
        Box(modifier.background(VersaColors.surfaceHigh))
        return
    }
    AsyncImage(
        model = url,
        imageLoader = loader,
        contentDescription = null,
        contentScale = contentScale,
        alpha = alpha,
        modifier = modifier.background(VersaColors.surfaceHigh),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaPosterCard(
    card: MediaCard,
    aspect: Aspect,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val accent = LocalAccent.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "cardScale",
    )
    val cardModifier = if (width != null) modifier.width(width) else modifier.fillMaxWidth()
    Column(
        modifier = cardModifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspect.ratio)
                .clip(RoundedCornerShape(14.dp))
                .background(VersaColors.surfaceCard)
                .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(14.dp)),
        ) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            if (card.badge.isNotEmpty() || card.isLive) {
                val badgeText = card.badge.ifEmpty { "直播" }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .background(
                            if (card.isLive) VersaColors.danger.copy(alpha = 0.92f) else Color(0xB8000000),
                            RoundedCornerShape(7.dp),
                        )
                        .padding(horizontal = 7.dp, vertical = 2.5.dp),
                ) {
                    Text(badgeText, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
                }
            }
            if (card.score.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(7.dp)
                        .background(Color(0xB8000000), RoundedCornerShape(7.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("★ ${card.score}", style = MaterialTheme.typography.labelSmall, color = VersaColors.warn)
                }
            }
            if (card.durationSec > 0 && !card.isLive) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .background(Color(0xB8000000), RoundedCornerShape(7.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(formatTime(card.durationSec.toLong()), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            if (card.progressSec > 0 && card.durationSec > 0) {
                val frac = (card.progressSec.toFloat() / card.durationSec).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color(0x66000000)),
                ) {
                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = card.title.ifBlank { "未命名" },
            style = MaterialTheme.typography.titleSmall,
            color = VersaColors.text,
            maxLines = if (aspect == Aspect.LANDSCAPE) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = listOf(card.author, card.subtitle).filter { it.isNotBlank() }.joinToString(" · ")
        if (sub.isNotEmpty()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall,
                color = VersaColors.textDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
        if (trailing != null) trailing()
    }
}

@Composable
fun LoadingView(message: String = "加载中…", modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(color = VersaColors.textDim, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
        }
    }
}

@Composable
fun StatusView(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondLabel: String? = null,
    onSecond: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = VersaColors.textDim, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onAction,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                        shape = RoundedCornerShape(22.dp),
                    ) { Text(actionLabel, fontWeight = FontWeight.SemiBold) }
                    if (secondLabel != null && onSecond != null) {
                        OutlinedButton(onClick = onSecond, shape = RoundedCornerShape(22.dp)) { Text(secondLabel, color = VersaColors.text) }
                    }
                }
            }
        }
    }
}

@Composable
fun ErrorView(vm: MobileViewModel, error: ErrorDetail, modifier: Modifier = Modifier, retry: () -> Unit) {
    if (error.code == NEED_SOURCE) {
        StatusView(
            message = error.message.ifEmpty { "还没有添加影视片源，可一键启用 Versa 内置聚合源或粘贴 TVBox 订阅" },
            modifier = modifier,
            actionLabel = "去片源管理",
            onAction = vm::openTvboxSources,
            secondLabel = "重试",
            onSecond = retry,
        )
        return
    }
    val (label, action) = when (error.action) {
        ErrorAction.LOGIN -> "去登录 ${vm.modeInfo(vm.mode).label}" to { vm.startLogin(vm.mode, preferWeb = true) }
        ErrorAction.PROXY -> "配置代理" to { vm.proxyDialogOpen = true }
        ErrorAction.COMPANION -> "连接桌面伴侣" to { vm.companionSheetOpen = true }
        else -> "重试" to retry
    }
    StatusView(error.message.ifEmpty { "加载失败，请稍后重试" }, modifier, label, action)
}

@Composable
fun QrCodeImage(content: String, size: Dp, modifier: Modifier = Modifier) {
    val bmp = remember(content) { generateQrBitmap(content, 480) }
    if (bmp != null) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White, modifier = modifier.size(size)) {
            Image(
                bitmap = bmp,
                contentDescription = "二维码",
                filterQuality = FilterQuality.None,
                modifier = Modifier.fillMaxSize().padding(12.dp),
            )
        }
    }
}

private fun generateQrBitmap(text: String, size: Int): ImageBitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1,
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    for (y in 0 until matrix.height) {
        for (x in 0 until matrix.width) {
            bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
    bmp.asImageBitmap()
}.getOrNull()

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(color),
    )
}

fun formatTime(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

fun formatCount(n: Long): String = when {
    n >= 100_000_000L -> "%.1f亿".format(n / 100_000_000.0)
    n >= 10_000L -> "%.1f万".format(n / 10_000.0)
    else -> n.toString()
}
