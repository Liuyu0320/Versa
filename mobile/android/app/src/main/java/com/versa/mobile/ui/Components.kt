package com.versa.mobile.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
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

val BottomScrim = Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000), Color(0xF0000000)))
val TopScrim = Brush.verticalGradient(listOf(Color(0xB8000000), Color(0x40000000), Color.Transparent))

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
    val cardModifier = if (width != null) modifier.width(width) else modifier.fillMaxWidth()
    Column(
        modifier = cardModifier
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspect.ratio)
                .clip(RoundedCornerShape(12.dp))
                .background(VersaColors.surfaceCard),
        ) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            if (card.badge.isNotEmpty() || card.isLive) {
                val badgeText = card.badge.ifEmpty { "直播" }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(
                            if (card.isLive) Color(0xE6E11D48) else Color(0xB8000000),
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(badgeText, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
                }
            }
            if (card.score.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .background(Color(0xB8000000), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("★ ${card.score}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFD166))
                }
            }
            if (card.durationSec > 0 && !card.isLive) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color(0xB8000000), RoundedCornerShape(6.dp))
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
                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(accent))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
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
        Text(title, style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
        if (trailing != null) trailing()
    }
}

@Composable
fun LoadingView(message: String = "加载中…", modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(color = LocalAccent.current, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = VersaColors.textDim)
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
    Box(modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(message, style = MaterialTheme.typography.bodyLarge, color = VersaColors.textDim, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = onAction,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                        shape = RoundedCornerShape(24.dp),
                    ) { Text(actionLabel) }
                    if (secondLabel != null && onSecond != null) {
                        OutlinedButton(onClick = onSecond, shape = RoundedCornerShape(24.dp)) { Text(secondLabel) }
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
        Surface(shape = RoundedCornerShape(14.dp), color = Color.White, modifier = modifier.size(size)) {
            Image(
                bitmap = bmp,
                contentDescription = "二维码",
                filterQuality = FilterQuality.None,
                modifier = Modifier.fillMaxSize().padding(10.dp),
            )
        }
    }
}

private fun generateQrBitmap(content: String, sizePx: Int): ImageBitmap? = runCatching {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1)
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(sizePx * sizePx)
    for (y in 0 until sizePx) {
        val offset = y * sizePx
        for (x in 0 until sizePx) {
            pixels[offset + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()

fun formatTime(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

fun formatCount(n: Long): String = when {
    n >= 100_000_000 -> "%.1f亿".format(n / 100_000_000.0)
    n >= 10_000 -> "%.1f万".format(n / 10_000.0)
    else -> n.toString()
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).clip(CircleShape).background(color))
}
