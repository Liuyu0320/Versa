package com.versa.tv.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import androidx.compose.ui.platform.LocalContext
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.versa.tv.core.Aspect
import com.versa.tv.core.MediaCard
import com.versa.tv.ui.theme.FlipHourglassLoader
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.TvColors
import com.versa.tv.ui.theme.TvDims
import com.versa.tv.ui.theme.liquidGlassFlowlight
import com.versa.tv.ui.theme.liquidGlassRim
import com.versa.tv.ui.theme.tvSpecularSheen
import kotlinx.coroutines.delay

val LocalIsTv = staticCompositionLocalOf { true }

/** Coil loader bound to the running core; null until the core is up. */
val LocalImageLoader = staticCompositionLocalOf<ImageLoader?> { null }

/** Turns a card's cover into the URL to load (through the core's image proxy). */
val LocalCoverUrl = staticCompositionLocalOf<(MediaCard) -> String> { { it.cover } }

/**
 * TV pivot scrolling: the focused child is anchored [fraction] into the viewport
 * instead of hugging the edge, so the next items stay visible.
 */
@OptIn(ExperimentalFoundationApi::class)
class PivotSpec(private val fraction: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val target = containerSize * fraction - size / 2f
        val wanted = offset - target.coerceAtLeast(0f)
        // Small items near the start stay put rather than jittering.
        return if (offset >= 0 && offset + size <= containerSize && kotlin.math.abs(wanted) < size / 4) 0f else wanted
    }
}

/**
 * Apple TV Focus Engine surface: spring-driven elevation lift, tactile press bounce,
 * high-contrast focus ring + soft ambient glow, and optional diagonal specular sheen.
 */
@Composable
fun TvSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: RoundedCornerShape = RoundedCornerShape(12.dp),
    container: Color = LocalTvDisplay.current.surfaceColor,
    focusedContainer: Color = LocalTvDisplay.current.focusFillColor,
    specularSheen: Boolean = false,
    liquidGlassEligible: Boolean = true,
    showFlowlight: Boolean = true,
    focusScale: Float = TvDims.FOCUS_SCALE,
    onFocus: ((Boolean) -> Unit)? = null,
    onPointerClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!LocalIsTv.current) {
        Box(
            modifier.clip(shape).background(container)
                .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick),
            content = content,
        )
        return
    }
    val accent = LocalAccent.current
    val display = LocalTvDisplay.current
    val pointer = remember { MutableInteractionSource() }
    val hovered by pointer.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    // Hold-to-confirm progressive fill state (allocated ONLY when onLongClick != null).
    val hasHoldDelete = onLongClick != null
    var keyHolding by remember { mutableStateOf(false) }
    var pointerHolding by remember { mutableStateOf(false) }
    val holding = hasHoldDelete && (keyHolding || pointerHolding)
    var longTriggered by remember { mutableStateOf(false) }
    val holdFill = if (hasHoldDelete) remember { Animatable(0f) } else null
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLongClick by rememberUpdatedState(onLongClick)
    val latestOnPointerClick by rememberUpdatedState(onPointerClick)

    if (hasHoldDelete && holdFill != null) {
        LaunchedEffect(holding) {
            if (holding) {
                longTriggered = false
                delay(220L)
                holdFill.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 680, easing = LinearEasing),
                )
                if (keyHolding || pointerHolding) {
                    longTriggered = true
                    keyHolding = false
                    pointerHolding = false
                    holdFill.snapTo(0f)
                    latestOnLongClick?.invoke()
                }
            } else if (!longTriggered && holdFill.value > 0f) {
                holdFill.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                )
            }
        }
    }

    val focusObserver = Modifier.onFocusChanged {
        focused = it.isFocused
        if (!it.isFocused) {
            keyHolding = false
            longTriggered = false
        }
        onFocus?.invoke(it.isFocused)
    }
    fun activate(action: () -> Unit) {
        focus.requestFocus()
        action()
    }
    val holdKeyModifier = if (hasHoldDelete) {
        Modifier.onPreviewKeyEvent { e ->
            val isOk = e.key == Key.DirectionCenter ||
                e.key == Key.Enter ||
                e.key == Key.NumPadEnter ||
                e.key == Key.Spacebar ||
                e.key == Key.ButtonA
            if (!isOk) return@onPreviewKeyEvent false
            when (e.type) {
                KeyEventType.KeyDown -> {
                    // Only start hold on a fresh press (repeatCount == 0), never from leftover repeats after deleting a previous card!
                    if (e.nativeKeyEvent.repeatCount == 0 && !keyHolding && !longTriggered) {
                        keyHolding = true
                    }
                    true
                }
                KeyEventType.KeyUp -> {
                    val wasQuickClick = keyHolding && !longTriggered && (holdFill?.value ?: 0f) < 0.25f
                    keyHolding = false
                    if (wasQuickClick) {
                        latestOnClick()
                    }
                    longTriggered = false
                    true
                }
                else -> false
            }
        }
    } else {
        Modifier
    }
    val pointerModifier = if (hasHoldDelete) {
        Modifier.pointerInput(Unit) {
            val slopSq = viewConfiguration.touchSlop * viewConfiguration.touchSlop * 4f
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                runCatching { focus.requestFocus() }
                pointerHolding = true
                var movedFar = false
                while (true) {
                    val event = awaitPointerEvent()
                    val activeChange = event.changes.firstOrNull { it.id == down.id }
                    if (activeChange == null || !activeChange.pressed) {
                        if (!movedFar) activeChange?.consume()
                        break
                    }
                    val dx = activeChange.position.x - down.position.x
                    val dy = activeChange.position.y - down.position.y
                    if (dx * dx + dy * dy > slopSq) {
                        movedFar = true
                        pointerHolding = false
                    }
                }
                val wasQuickClick = !movedFar && pointerHolding && !longTriggered && (holdFill?.value ?: 0f) < 0.25f
                pointerHolding = false
                if (wasQuickClick) {
                    (latestOnPointerClick ?: latestOnClick).invoke()
                }
                longTriggered = false
            }
        }
    } else {
        Modifier.tvPointerClick(
            onClick = onPointerClick ?: { activate(onClick) },
            onLongClick = null,
        )
    }

    val glassActive = display.liquidGlass && liquidGlassEligible && container != Color.Transparent
    val isNeutralSurface = container == display.surfaceColor || container == display.surfaceHighColor
    val resolvedContainer = if (glassActive) {
        when {
            isNeutralSurface && display.isLight -> Color(0x8CFFFFFF)
            isNeutralSurface && !display.isLight -> Color(0x3812192B)
            display.isLight -> container.copy(alpha = (container.alpha * 0.65f).coerceIn(0.22f, 0.68f))
            else -> container.copy(alpha = (container.alpha * 0.52f).coerceIn(0.18f, 0.54f))
        }
    } else container
    val resolvedFocusedContainer = if (glassActive) {
        when {
            // Translucent accent-tinted frosted glass matching the focused Clock pill (微透玻璃质感)
            isNeutralSurface && display.isLight -> accent.copy(alpha = 0.20f)
            isNeutralSurface && !display.isLight -> accent.copy(alpha = 0.28f)
            display.isLight -> focusedContainer.copy(alpha = (focusedContainer.alpha * 0.55f).coerceIn(0.24f, 0.62f))
            else -> focusedContainer.copy(alpha = (focusedContainer.alpha * 0.55f).coerceIn(0.24f, 0.60f))
        }
    } else focusedContainer
    // Note: never apply Android Modifier.shadow() behind translucent glass — it bleeds through as an inner rectangle!
    // Note: never shift the focusable Surface vertically with translationY — shifting its FocusRect
    // upward makes horizontal siblings sit "below" it in Compose's 2D focus search and traps D-pad Down.
    Surface(
        onClick = if (hasHoldDelete) ({}) else onClick,
        onLongClick = null,
        modifier = modifier
            .zIndex(if (focused || hovered) 2f else 0f)
            .focusRequester(focus)
            .then(focusObserver)
            .then(holdKeyModifier)
            .hoverable(pointer)
            .then(pointerModifier),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (hovered) resolvedFocusedContainer else resolvedContainer,
            focusedContainerColor = resolvedFocusedContainer,
            pressedContainerColor = resolvedFocusedContainer,
        ),
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = if (holding) 0.98f else focusScale,
            pressedScale = 0.97f,
        ),
        // Apple TV focus relies on elevation, soft luminous glow, specular sheen, and scale — no harsh black box.
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = if (display.highContrast) {
                Border(BorderStroke(2.5.dp, display.focusRingColor), inset = 2.dp, shape = shape)
            } else {
                Border.None
            },
        ),
        glow = ClickableSurfaceDefaults.glow(
            // Liquid Glass focus already renders a crisp rotating Flowlight halo; skipping Skia's
            // per-frame 16dp Gaussian Glow blur avoids saturating the TV GPU pipeline.
            focusedGlow = if (holding || (holdFill?.value ?: 0f) > 0.01f || (display.liquidGlass && !display.lowMemoryMode)) {
                Glow.None
            } else {
                Glow(
                    if (display.isLight) accent.copy(alpha = 0.36f)
                    else if (display.highContrast) display.focusRingColor.copy(alpha = 0.50f)
                    else accent.copy(alpha = 0.40f),
                    if (display.lowMemoryMode) 4.dp else 10.dp,
                )
            },
        ),
    ) {
        content()
        if ((holdFill?.value ?: 0f) <= 0.01f) {
            if (showFlowlight && display.liquidGlass && (focused || hovered) && !display.lowMemoryMode) {
                // Universal rotating Flowlight border on EVERY focused/hovered TvSurface (cards, swatches, pills, dock items)
                Box(
                    Modifier
                        .matchParentSize()
                        .liquidGlassFlowlight(
                            shape = shape,
                            accent = accent,
                            isLight = display.isLight,
                        ),
                )
            } else if (glassActive) {
                // Calm modern frosted glass rim when unfocused (no flowlight)
                Box(
                    Modifier
                        .matchParentSize()
                        .liquidGlassRim(
                            shape = shape,
                            isLight = display.isLight,
                            focused = false,
                            accent = accent,
                        ),
                )
            }
        }
        if (specularSheen && !display.lowMemoryMode && (focused || hovered) && (holdFill?.value ?: 0f) <= 0.01f) {
            Box(
                Modifier
                    .matchParentSize()
                    .tvSpecularSheen(focused = true, isLight = display.isLight),
            )
        }
        // Hold-to-confirm progressive theme-colored translucent cover sweep (no outer glow; content stays visible underneath)
        val fill = holdFill?.value ?: 0f
        if (hasHoldDelete && fill > 0.005f) {
            val coverColor = accent.copy(alpha = if (display.isLight) 0.42f else 0.48f)
            val coverFade = accent.copy(alpha = 0f)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(shape)
                    .drawBehind {
                        val coverW = size.width * fill.coerceIn(0f, 1f)
                        val feather = 24.dp.toPx().coerceAtMost(size.width * 0.22f)
                        val solidW = (coverW - feather).coerceAtLeast(0f)
                        if (solidW > 0f) {
                            drawRect(
                                color = coverColor,
                                topLeft = Offset.Zero,
                                size = Size(solidW, size.height),
                            )
                        }
                        if (coverW > solidW) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(coverColor, coverFade),
                                    startX = solidW,
                                    endX = coverW,
                                ),
                                topLeft = Offset(solidW, 0f),
                                size = Size(coverW - solidW, size.height),
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (fill > 0.14f) {
                    Text(
                        text = if (fill > 0.78f) "即将删除" else "继续按住删除",
                        style = MaterialTheme.typography.labelLarge.copy(
                            shadow = Shadow(Color(0x99000000), offset = Offset(0f, 1.5f), blurRadius = 6f),
                        ),
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// TV Material handles D-pad activation itself. This adds only pointer gestures.
@Composable
internal fun Modifier.tvPointerClick(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier {
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    return pointerInput(onLongClick != null) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            down.consume()
            val up = try {
                if (longClick == null) waitForUpOrCancellation()
                else withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
            } catch (_: PointerEventTimeoutCancellationException) {
                longClick?.invoke()
                do {
                    val event = awaitPointerEvent()
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                null
            }
            if (up != null) {
                up.consume()
                click()
            }
        }
    }
}

/** One-line title that starts a marquee after 600 ms of focus when it does not fit. */
@Composable
fun MarqueeText(text: String, focused: Boolean, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleSmall, color: Color = LocalTvDisplay.current.textColor) {
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = if (focused) modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = TvDims.MARQUEE_DELAY_MS) else modifier,
    )
}

@Composable
fun Cover(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    alpha: Float = 1f,
    maxSizePx: Int = 480,
) {
    val loader = LocalImageLoader.current
    val display = LocalTvDisplay.current
    if (url.isBlank() || loader == null) {
        Box(
            modifier.background(
                Brush.verticalGradient(
                    listOf(display.surfaceColor, display.surfaceHighColor.copy(alpha = 0.85f)),
                ),
            ),
        )
        return
    }
    val context = LocalContext.current
    val req = remember(url, maxSizePx, display.lowMemoryMode) {
        ImageRequest.Builder(context)
            .data(url)
            .size(maxSizePx)
            .precision(Precision.INEXACT)
            .crossfade(if (display.lowMemoryMode) 0 else 100)
            .build()
    }
    AsyncImage(
        model = req,
        imageLoader = loader,
        contentDescription = null,
        contentScale = contentScale,
        alignment = alignment,
        alpha = alpha,
        filterQuality = FilterQuality.Low,
        modifier = modifier,
    )
}

/** Balanced Apple TV card widths: 4 landscape or 6 portrait posters cleanly inside the safe area. */
fun cardWidth(aspect: Aspect): Dp = when (aspect) {
    Aspect.LANDSCAPE -> 186.dp
    Aspect.POSTER -> 124.dp
    else -> 118.dp
}

/** Returns a clean non-zero rating string, or null for empty / "0" / "0.0" placeholders. */
internal fun validRating(raw: String): String? {
    val t = raw.trim().removePrefix("★").trim()
    if (t.isEmpty() || t == "暂无" || t.equals("N/A", ignoreCase = true)) return null
    val num = t.toDoubleOrNull()
    if (num != null && num <= 0.0) return null
    return t
}

/**
 * A poster/thumbnail card. [restoreFocus] asks it to take focus once it is composed again,
 * which is how focus survives the browse layer leaving composition under a player.
 */
@Composable
fun MediaCardView(
    card: MediaCard,
    aspect: Aspect,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Null fills the parent (grid cells). */
    width: Dp? = cardWidth(aspect),
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val coverUrl = LocalCoverUrl.current(card)
    val isTv = LocalIsTv.current
    val display = LocalTvDisplay.current
    val titleAlpha = if (focused) 1f else 0.86f
    LaunchedEffect(isTv, restoreFocus) {
        if (isTv && restoreFocus) {
            runCatching { requester.requestFocus() }
            onRestored()
        }
    }
    Column(if (width != null) modifier.width(width) else modifier.fillMaxWidth()) {
        TvSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            shape = RoundedCornerShape(TvDims.cardRadius),
            specularSheen = true,
            modifier = Modifier.fillMaxWidth().aspectRatio(aspect.ratio).focusRequester(requester),
            onFocus = {
                focused = it
                if (it) onFocused?.invoke()
            },
        ) {
            val rating = validRating(card.score)
            Cover(
                coverUrl,
                Modifier.fillMaxSize(),
            )
            if ((rating != null || (card.progressSec > 0 && card.durationSec > 0)) && coverUrl.isNotBlank()) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(40.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB805060A)))),
                )
            }
            if (card.badge.isNotEmpty() || card.isLive) {
                Text(
                    if (card.isLive) "● 直播" else card.badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.TopEnd).padding(7.dp)
                        .background(if (card.isLive) TvColors.danger else Color(0xB8090C14), RoundedCornerShape(7.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            if (rating != null) {
                Text(
                    "★ $rating",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (coverUrl.isBlank() && display.isLight) Color(0xFFB45309) else TvColors.gold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 7.dp, vertical = 6.dp)
                        .background(
                            if (coverUrl.isBlank() && display.isLight) Color(0x26F59E0B) else Color(0x99080A10),
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            val progress = card.progressSec.toFloat() / card.durationSec.coerceAtLeast(1)
            if (card.progressSec > 0 && card.durationSec > 0) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.5.dp).background(Color(0x55FFFFFF))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.5.dp).background(LocalAccent.current))
                }
            }
        }
        MarqueeText(
            card.title,
            focused,
            Modifier
                .padding(top = 9.dp, start = 2.dp, end = 2.dp)
                .graphicsLayer { alpha = titleAlpha },
        )
        val meta = card.subtitle.ifEmpty { card.author }
        if (meta.isNotEmpty()) {
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = display.dimTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .graphicsLayer { alpha = if (focused) 0.96f else 0.78f },
            )
        }
    }
}

/** Pill-shaped text button; [selected] keeps the accent fill when not focused (tabs, toggles). */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    leading: String? = null,
    onFocus: ((Boolean) -> Unit)? = null,
) {
    val accent = LocalAccent.current
    val display = LocalTvDisplay.current
    TvSurface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        container = if (selected) accent.copy(alpha = if (display.isLight) 0.22f else 0.28f) else display.surfaceColor,
        focusedContainer = if (selected) accent.copy(alpha = if (display.isLight) 0.36f else 0.5f) else display.focusFillColor,
        onFocus = onFocus,
    ) {
        Text(
            listOfNotNull(leading, text).joinToString(" "),
            style = MaterialTheme.typography.labelLarge,
            color = display.textColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = LocalTvDisplay.current.textColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(bottom = 6.dp),
    )
}

/** Loading / empty / error placeholder; errors may offer one action. */
@Composable
fun StatusMessage(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    focusAction: Boolean = false,
    secondLabel: String? = null,
    onSecond: () -> Unit = {},
    applyOpticalOffset: Boolean = true,
) {
    val requester = remember { FocusRequester() }
    val display = LocalTvDisplay.current
    val optical = if (applyOpticalOffset) {
        com.versa.tv.ui.theme.LocalOpticalCenterOffset.current
    } else {
        androidx.compose.ui.unit.DpOffset(0.dp, (-18).dp)
    }
    val isLoadingState = actionLabel == null && (
        text.endsWith("…") || text.endsWith("...") || text.contains("加载中") || text.contains("正在")
    )
    Box(
        modifier = if (applyOpticalOffset || isLoadingState) modifier.fillMaxSize() else modifier.fillMaxWidth().padding(vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .offset(x = optical.x, y = optical.y)
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (isLoadingState) {
                FlipHourglassLoader(size = 38.dp)
            }
            Text(text, style = MaterialTheme.typography.bodyLarge, color = display.dimTextColor)
            if (actionLabel != null || secondLabel != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (actionLabel != null) PillButton(actionLabel, onAction, Modifier.focusRequester(requester))
                    if (secondLabel != null) PillButton(secondLabel, onSecond)
                }
            }
        }
    }
    if (actionLabel != null && focusAction) LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
}

@Composable
fun KeyHint(keys: String, label: String, onDark: Boolean = true, onClick: (() -> Unit)? = null) {
    if (!LocalIsTv.current) return
    if (onClick == null) {
        KeyHintLabel(keys, label, onDark)
    } else {
        TvSurface(
            onClick = onClick,
            modifier = Modifier.focusProperties { canFocus = false },
            shape = RoundedCornerShape(4.dp),
            container = Color.Transparent,
        ) { KeyHintLabel(keys, label, onDark) }
    }
}

@Composable
private fun KeyHintLabel(keys: String, label: String, onDark: Boolean) {
    val display = LocalTvDisplay.current
    val badgeBg = if (onDark) Color(0x42FFFFFF) else display.glassBorderColor
    val keyColor = if (onDark) Color.White else display.textColor
    val labelColor = if (onDark) Color(0xE0FFFFFF) else display.dimTextColor
    val textShadow = if (onDark) Shadow(Color(0xAA000000), offset = Offset(0f, 1.5f), blurRadius = 4f) else null
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            keys,
            style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
            color = keyColor,
            modifier = Modifier.background(badgeBg, RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        )
        Text(" $label", style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow), color = labelColor)
    }
}

/**
 * A QR code drawn with ZXing; dark modules on white so phones scan it from across the room.
 */
@Composable
fun QrCode(content: String, size: Dp, modifier: Modifier = Modifier) {
    val bitmap = remember(content) {
        if (content.startsWith("data:image/")) dataImage(content) else qrBitmap(content, 480)
    }
    Box(modifier.size(size).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp)) {
        if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
    }
}

internal fun decodeDataImageBase64(content: String): String? {
    if (!content.startsWith("data:image/")) return null
    val comma = content.indexOf(',')
    if (comma < 0) return null
    return content.substring(comma + 1).trim().replace('-', '+').replace('_', '/').takeIf { it.isNotEmpty() }
}

private fun dataImage(content: String): ImageBitmap? {
    val b64 = decodeDataImageBase64(content) ?: return null
    val bytes = runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }.getOrNull() ?: return null
    return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}

fun qrBitmap(content: String, sizePx: Int): ImageBitmap? {
    if (content.isBlank()) return null
    val matrix = runCatching {
        QRCodeWriter().encode(
            content, BarcodeFormat.QR_CODE, sizePx, sizePx,
            mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
    }.getOrNull() ?: return null
    val pixels = IntArray(matrix.width * matrix.height) { i ->
        if (matrix.get(i % matrix.width, i / matrix.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Bottom scrim used behind hero text and player chrome. */
val BottomScrim = Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))

fun formatTime(sec: Long): String {
    val s = sec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val ss = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%02d:%02d".format(m, ss)
}
