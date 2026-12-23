package com.versa.mobile.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

val BottomScrim = Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000), Color(0xEC000000)))
val CardBottomScrim = Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))
val TopScrim = Brush.verticalGradient(listOf(Color(0xC0000000), Color(0x40000000), Color.Transparent))

/** Apple iOS-inspired critically damped spring for smooth, non-bouncy transitions. */
val AppleOffsetSpring = spring<IntOffset>(dampingRatio = 0.88f, stiffness = 420f)
val AppleFloatSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 420f)

/**
 * Zero-jank Apple-style frosted glass surface (毛玻璃质感):
 * layered translucent glass gradient + subtle top specular highlight + crisp 0.5dp glass border.
 * Avoids heavy per-frame RenderEffect passes on scrolling lists to stay locked at 60/120fps.
 */
@Composable
fun Modifier.appleFrostedGlass(
    shape: Shape,
    darkOverride: Boolean = false,
): Modifier {
    val isDark = darkOverride || !VersaColors.isLight
    val base = if (darkOverride) Color(0xFF0E0F14) else VersaColors.glass
    val topAlpha = if (isDark) 0.82f else 0.86f
    val bottomAlpha = if (isDark) 0.92f else 0.95f
    val sheen = if (isDark) Color(0x16FFFFFF) else Color(0x55FFFFFF)
    val borderColor = if (isDark) Color(0x24FFFFFF) else Color(0x22000000)
    return this
        .clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(
                    base.copy(alpha = topAlpha),
                    base.copy(alpha = bottomAlpha),
                ),
            ),
        )
        .background(
            Brush.verticalGradient(
                listOf(sheen, Color.Transparent),
            ),
        )
        .border(0.5.dp, borderColor, shape)
}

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
            .clip(RoundedCornerShape(8.dp))
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(size * 0.58f),
        )
    }
}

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
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) LocalAccent.current.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable { onSelect(idx) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected) LocalAccent.current else VersaColors.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun CupertinoCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = VersaColors.text,
    containerColor: Color = VersaColors.surfaceHigh,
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

/**
 * Dual-mode video card modeled after Bilibili (landscape 2-col elevated card with bottom metadata)
 * and Tencent Video / MyDouyin (portrait 3-col crisp poster with gold rating & episode corner badge).
 */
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

    if (aspect == Aspect.LANDSCAPE) {
        // Lightweight elevated 16:10 video card (zero per-card animation allocations for silky 120fps scrolling)
        Column(
            modifier = cardModifier
                .clip(RoundedCornerShape(10.dp))
                .background(VersaColors.surfaceCard)
                .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(10.dp))
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
        ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10f)
                        .background(VersaColors.surfaceHigh),
                ) {
                    CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
                    // Bottom gradient scrim for duration / badge readability
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(34.dp)
                            .background(CardBottomScrim),
                    )
                    if (card.isLive) {
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                                .background(VersaColors.danger.copy(alpha = 0.92f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        ) {
                            Text("● 直播", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    } else if (card.badge.isNotEmpty()) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .background(accent.copy(alpha = 0.88f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.5.dp),
                        ) {
                            Text(card.badge, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
                        }
                    }
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when {
                                card.score.isNotEmpty() -> "★ ${card.score}"
                                card.subtitle.isNotEmpty() && card.author.isNotEmpty() -> card.subtitle
                                else -> ""
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (card.score.isNotEmpty()) VersaColors.gold else Color(0xE6FFFFFF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (card.durationSec > 0 && !card.isLive) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = formatTime(card.durationSec.toLong()),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    }
                    if (card.progressSec > 0 && card.durationSec > 0) {
                        val frac = (card.progressSec.toFloat() / card.durationSec).coerceIn(0f, 1f)
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(Color(0x55000000)),
                        ) {
                            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(accent))
                        }
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = card.title.ifBlank { "未命名" },
                        style = MaterialTheme.typography.titleSmall,
                        color = VersaColors.text,
                        minLines = 2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = card.author.ifBlank { card.subtitle }
                    if (meta.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (card.author.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .border(0.7.dp, VersaColors.textFaint, RoundedCornerShape(3.dp))
                                        .padding(horizontal = 3.dp, vertical = 0.5.dp),
                                ) {
                                    Text("UP", fontSize = 8.sp, lineHeight = 10.sp, color = VersaColors.textDim, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = VersaColors.textDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
        }
        return
    }

    // Lightweight portrait poster card (3:4 or 9:16) with zero per-card animation allocations
    Column(
        modifier = cardModifier
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspect.ratio)
                .clip(RoundedCornerShape(10.dp))
                .background(VersaColors.surfaceCard),
        ) {
            CoverImage(LocalCoverUrl.current(card), Modifier.fillMaxSize())
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(42.dp)
                    .background(CardBottomScrim),
            )
            if (card.isLive) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(VersaColors.danger.copy(alpha = 0.92f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text("直播", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            } else if (card.badge.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .background(Color(0xB8000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp),
                ) {
                    Text(card.badge, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
                }
            }
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (card.score.isNotEmpty()) {
                    Text(
                        text = card.score,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = VersaColors.gold,
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                val corner = when {
                    card.totalEpisodes > 0 -> "全${card.totalEpisodes}集"
                    card.durationSec > 0 -> formatTime(card.durationSec.toLong())
                    else -> ""
                }
                if (corner.isNotEmpty()) {
                    Text(corner, style = MaterialTheme.typography.labelSmall, color = Color(0xEEFFFFFF), maxLines = 1)
                }
            }
            if (card.progressSec > 0 && card.durationSec > 0) {
                val frac = (card.progressSec.toFloat() / card.durationSec).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(2.5.dp)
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = listOf(card.subtitle, card.author).firstOrNull { it.isNotBlank() }.orEmpty()
        if (sub.isNotEmpty()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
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
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(15.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(LocalAccent.current),
            )
            Text(title, style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
        }
        if (trailing != null) trailing()
    }
}

@Composable
fun LoadingView(message: String = "加载中…", modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(color = LocalAccent.current, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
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
    Box(modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = VersaColors.textDim, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onAction,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                        shape = RoundedCornerShape(20.dp),
                    ) { Text(actionLabel, fontWeight = FontWeight.SemiBold) }
                    if (secondLabel != null && onSecond != null) {
                        OutlinedButton(onClick = onSecond, shape = RoundedCornerShape(20.dp)) { Text(secondLabel, color = VersaColors.text) }
                    }
                }
            }
        }
    }
}

@Composable
fun ErrorView(vm: MobileViewModel, error: ErrorDetail, modifier: Modifier = Modifier, retry: () -> Unit) {
    if (error.code == NEED_SOURCE) {
        val importing = vm.batchImport.running
        StatusView(
            message = if (importing) {
                "正在自动导入片源 (${vm.batchImport.done}/${vm.batchImport.total}) · ${vm.batchImport.currentName}…"
            } else {
                error.message.ifEmpty { "还没有添加影视片源，点击下方可一键导入全部内置精选片源" }
            },
            modifier = modifier,
            actionLabel = if (importing) "正在导入…" else "一键导入全部片源",
            onAction = vm::importAllPresets,
            secondLabel = "手动管理",
            onSecond = vm::openTvboxSources,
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
    val bmp = remember(content) { decodeOrGenerateQrBitmap(content, 480)?.asImageBitmap() }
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

/**
 * Decodes a `data:image/...;base64,...` QR image directly (used by Douyin & Hongguo),
 * or encodes a text/URL payload into a crisp QR bitmap via ZXing.
 */
internal fun decodeOrGenerateQrBitmap(content: String, size: Int = 600): Bitmap? = runCatching {
    val trimmed = content.trim()
    if (trimmed.startsWith("data:image/", ignoreCase = true)) {
        val comma = trimmed.indexOf(',')
        if (comma > 0) {
            val bytes = Base64.decode(trimmed.substring(comma + 1), Base64.DEFAULT)
            return@runCatching BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 2,
    )
    val matrix = QRCodeWriter().encode(trimmed, BarcodeFormat.QR_CODE, size, size, hints)
    val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    for (y in 0 until matrix.height) {
        for (x in 0 until matrix.width) {
            bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
    bmp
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
