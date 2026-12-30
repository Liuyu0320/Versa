package com.versa.tv.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Apple tvOS Human Interface Guidelines + Stringers 60fps Motion Design Tokens.
 *
 * Centralizes spring physics, Liquid Glass specular materials, focus sheen sweeps,
 * and shimmer skeletons, with automatic reduced-motion fallback when [TvDisplayPrefs.lowMemoryMode] is active.
 */
object TvMotion {
    /** Snappy, organic Apple TV Focus Engine spring (cards, buttons, chips). */
    fun <T> focusSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.74f,
        stiffness = 420f,
    )

    /** Silky sidebar & drawer expansion spring without overshoot jitter. */
    fun <T> railSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.86f,
        stiffness = 380f,
    )

    /** Tactile capsule toggle & pill indicator spring. */
    fun <T> toggleSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.68f,
        stiffness = 520f,
    )

    /** Soft depth entrance spring for overlays, modals, and detail headers. */
    fun <T> overlaySpring(): SpringSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = 340f,
    )

    /** Smooth cinema crossfade & exit curve. */
    fun <T> cinemaTween(durationMs: Int = 260): TweenSpec<T> = tween(
        durationMillis = durationMs,
        easing = FastOutSlowInEasing,
    )

    const val HERO_CROSSFADE_MS = 240
    const val PAGE_CROSSFADE_MS = 180
    const val OVERLAY_FADE_MS = 160
    const val SHEEN_SWEEP_MS = 320
    const val SHIMMER_CYCLE_MS = 1350
}

/**
 * Apple TV / tvOS 26 Liquid Glass material:
 * cached single-pass GPU fill + directional glass rim stroke via [drawWithCache] so recompositions
 * allocate zero Brush objects and avoid redundant modifier layers.
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(50),
    isLight: Boolean,
    focused: Boolean = false,
    tint: Color = Color.Unspecified,
    borderWidth: Dp = 1.dp,
): Modifier {
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val glassOn = display.liquidGlass
    val lowMem = display.lowMemoryMode
    val surfaceFallback = display.surfaceColor
    val matteBorder = display.glassBorderColor

    val baseMod = this
        .clip(shape)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            if (!glassOn) {
                // Clean solid/matte Apple TV surface when Liquid Glass is OFF
                val solidFill = when {
                    tint != Color.Unspecified -> tint.copy(alpha = if (isLight) 0.16f else 0.26f)
                    focused -> if (isLight) Color(0xFFF6F9FC) else surfaceFallback.copy(alpha = 0.96f)
                    else -> surfaceFallback
                }
                val stroke = Stroke(width = borderWidth.toPx())
                onDrawBehind {
                    drawOutline(outline = outline, color = solidFill)
                    drawOutline(outline = outline, color = matteBorder, style = stroke)
                }
            } else {
                // Seamless modern frosted glass: continuous full-height gradient (zero inner rectangle/band!)
                // Unfocused = calm frosted glass with subtle specular edge (no flowlight);
                // Focused = brightened glass + animated rotating flowlight border overlaid via liquidGlassFlowlight().
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val fillBrush = when {
                    tint != Color.Unspecified -> Brush.verticalGradient(
                        if (isLight) listOf(tint.copy(alpha = 0.24f), tint.copy(alpha = 0.14f), tint.copy(alpha = 0.10f))
                        else listOf(tint.copy(alpha = 0.34f), tint.copy(alpha = 0.20f), tint.copy(alpha = 0.14f)),
                    )
                    isLight -> Brush.verticalGradient(
                        if (focused) listOf(Color(0xD8FFFFFF), Color(0xB4F7FBFF), Color(0xC6FFFFFF))
                        else listOf(Color(0xB8FFFFFF), Color(0x8CF5F9FF), Color(0x9EFFFFFF)),
                    )
                    else -> Brush.verticalGradient(
                        if (focused) listOf(Color(0x521B2640), Color(0x3D141D32), Color(0x481A243C))
                        else listOf(Color(0x4012192B), Color(0x2E0E1424), Color(0x36121A2D)),
                    )
                }
                val subtleRim = if (isLight) {
                    Brush.linearGradient(
                        colors = listOf(Color(0xEEFFFFFF), Color(0x66FFFFFF), Color(0x280F172A), Color(0xAAFFFFFF)),
                        start = Offset.Zero,
                        end = Offset(w, h),
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(Color(0x6EFFFFFF), Color(0x26FFFFFF), Color(0x14FFFFFF), Color(0x40FFFFFF)),
                        start = Offset.Zero,
                        end = Offset(w, h),
                    )
                }
                val stroke = Stroke(width = borderWidth.toPx())
                val focusFallbackStroke = Stroke(width = 1.8.dp.toPx())
                onDrawBehind {
                    drawOutline(outline = outline, brush = fillBrush)
                    if (!focused) {
                        drawOutline(outline = outline, brush = subtleRim, style = stroke)
                    } else if (lowMem) {
                        drawOutline(outline = outline, color = accent, style = focusFallbackStroke)
                    }
                }
            }
        }

    return if (glassOn && focused && !lowMem) {
        baseMod.liquidGlassFlowlight(shape = shape, accent = accent, isLight = isLight)
    } else {
        baseMod
    }
}

/**
 * Global lightweight coordinator for always-on Flowlight borders (Option 3):
 * - Throttles rotation to ~20.8fps (48ms tick) — visually identical for a 3.6s orbit while
 *   cutting SurfaceFlinger / compositor wakeups by ~67%.
 * - Yields automatically for [YIELD_MS] on every D-pad / pointer input so 100% of RenderThread
 *   headroom serves focus movement & scrolling, then resumes smoothly from the exact angle.
 * - Suspends completely while the screensaver is active.
 */
object FlowlightThrottle {
    @Volatile var lastInteractionMs: Long = 0L
    @Volatile var suspended: Boolean = false
    const val YIELD_MS: Long = 240L
    const val FRAME_INTERVAL_MS: Long = 48L
    const val STEP_DEG: Float = 4.8f // 360° in ~3.6s at ~20.8fps

    fun notifyInteraction() {
        lastInteractionMs = android.os.SystemClock.uptimeMillis()
    }
}

/**
 * Animated rotating Flowlight border for focused Liquid Glass controls (童哲网 3333 style):
 * rotates ONLY the SweepGradient shader matrix on an isolated hardware graphicsLayer at ~20fps
 * with automatic interaction yield, keeping the card/button outline 100% stationary and
 * preventing compositor saturation during rapid D-pad navigation.
 */
fun Modifier.liquidGlassFlowlight(
    shape: Shape,
    accent: Color,
    isLight: Boolean,
    borderWidth: Dp = 1.8.dp,
): Modifier = composed {
    val angleState = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(FlowlightThrottle.FRAME_INTERVAL_MS)
            val now = android.os.SystemClock.uptimeMillis()
            if (!FlowlightThrottle.suspended && (now - FlowlightThrottle.lastInteractionMs) >= FlowlightThrottle.YIELD_MS) {
                angleState.floatValue = (angleState.floatValue + FlowlightThrottle.STEP_DEG) % 360f
            }
        }
    }
    this
        .graphicsLayer {}
        .clip(shape)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val baseRimColor = if (isLight) accent.copy(alpha = 0.42f) else accent.copy(alpha = 0.36f)
            val baseStroke = Stroke(width = 1.15.dp.toPx())
            val flowStroke = Stroke(width = borderWidth.toPx())
            val cx = size.width / 2f
            val cy = size.height / 2f
            val colors = intArrayOf(
                Color.Transparent.toArgb(),
                Color.Transparent.toArgb(),
                accent.copy(alpha = 0.45f).toArgb(),
                Color.White.copy(alpha = if (isLight) 0.98f else 0.92f).toArgb(),
                accent.copy(alpha = 0.92f).toArgb(),
                Color.Transparent.toArgb(),
            )
            val stops = floatArrayOf(0f, 0.54f, 0.70f, 0.85f, 0.94f, 1f)
            val shader = android.graphics.SweepGradient(cx, cy, colors, stops)
            val matrix = android.graphics.Matrix()
            val shaderBrush = ShaderBrush(shader)
            onDrawWithContent {
                drawContent()
                drawOutline(outline = outline, color = baseRimColor, style = baseStroke)
                matrix.setRotate(angleState.floatValue, cx, cy)
                shader.setLocalMatrix(matrix)
                drawOutline(outline = outline, brush = shaderBrush, style = flowStroke)
            }
        }
}

/**
 * Seamless modern frosted glass rim overlay for [TvSurface] cards (unfocused = calm subtle rim,
 * zero inner rectangular box; focused = rotating Flowlight border).
 */
@Composable
fun Modifier.liquidGlassRim(
    shape: Shape,
    isLight: Boolean,
    focused: Boolean,
    accent: Color,
): Modifier {
    val lowMem = LocalTvDisplay.current.lowMemoryMode
    if (focused && !lowMem) {
        return this.liquidGlassFlowlight(shape = shape, accent = accent, isLight = isLight)
    }
    return this
        .clip(shape)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val rim = if (isLight) {
                Brush.linearGradient(
                    colors = listOf(Color(0xEEFFFFFF), Color(0x66FFFFFF), Color(0x240F172A), Color(0xA6FFFFFF)),
                    start = Offset.Zero,
                    end = Offset(w, h),
                )
            } else {
                Brush.linearGradient(
                    colors = listOf(Color(0x68FFFFFF), Color(0x22FFFFFF), Color(0x12FFFFFF), Color(0x3CFFFFFF)),
                    start = Offset.Zero,
                    end = Offset(w, h),
                )
            }
            val stroke = Stroke(width = 1.dp.toPx())
            onDrawWithContent {
                drawContent()
                drawOutline(outline = outline, brush = rim, style = stroke)
            }
        }
}

/**
 * Shared alpha-threshold ColorMatrix for real physical Gooey / Metaball rendering:
 * maps Gaussian-blurred alpha around 0.50 -> sharp antialiased liquid boundary (0.472..0.528 -> 0..1),
 * preserving exact 1:1 resting dimensions while producing authentic minimal-surface liquid bridges
 * and natural pinch-off with zero fake geometric notches.
 */
private fun createGooeyThresholdPaint(): android.graphics.Paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
    colorFilter = android.graphics.ColorMatrixColorFilter(
        android.graphics.ColorMatrix(
            floatArrayOf(
                1f, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f, 0f, 0f,
                0f, 0f, 0f, 18f, -8.5f * 255f,
            ),
        ),
    )
}

/**
 * Gooey / Liquid Metaball sliding switch (童哲网 2714 style):
 * uses real Gaussian BlurMaskFilter + Alpha-Threshold ColorMatrix on a tiny 52x28dp layer driven
 * by coupled dual springs (fast leading droplet + viscous trailing droplet) for authentic fluid
 * stretching, minimal-surface neck pinch, and elastic snap recoil.
 */
@Composable
fun LiquidGooeySwitch(
    checked: Boolean,
    modifier: Modifier = Modifier,
) {
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val target = if (checked) 1f else 0f
    val head by animateFloatAsState(
        targetValue = target,
        animationSpec = if (display.lowMemoryMode) {
            TvMotion.cinemaTween(90)
        } else {
            spring(dampingRatio = 0.60f, stiffness = 400f)
        },
        label = "gooeySwitchHead",
    )
    val tail by animateFloatAsState(
        targetValue = target,
        animationSpec = if (display.lowMemoryMode) {
            TvMotion.cinemaTween(90)
        } else {
            spring(dampingRatio = 0.70f, stiffness = 125f)
        },
        label = "gooeySwitchTail",
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) accent else display.surfaceHighColor,
        animationSpec = TvMotion.cinemaTween(220),
        label = "gooeySwitchTrack",
    )
    val borderColor = if (checked) accent.copy(alpha = 0.85f) else display.glassBorderColor
    val thresholdPaint = remember { createGooeyThresholdPaint() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val blurPx = with(density) { 4.6.dp.toPx() }
    val blobPaint = remember(blurPx) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            maskFilter = android.graphics.BlurMaskFilter(blurPx, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
    }
    val trackGloss = remember {
        Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = 0.10f), Color.Transparent, Color.White.copy(alpha = 0.12f)),
        )
    }

    Canvas(
        modifier = modifier
            .size(width = 52.dp, height = 28.dp),
    ) {
        val w = size.width
        val h = size.height
        val trackRadius = h / 2f
        val pad = 3.2.dp.toPx()
        val baseR = (h - pad * 2f) / 2f
        val startX = pad + baseR
        val endX = w - pad - baseR
        val span = (endX - startX).coerceAtLeast(1f)
        val cy = h / 2f

        // Capsule track with subtle liquid depth gradient
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(trackRadius, trackRadius),
        )
        drawRoundRect(
            brush = trackGloss,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(trackRadius, trackRadius),
        )
        drawRoundRect(
            color = borderColor,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(trackRadius, trackRadius),
            style = Stroke(width = 1.dp.toPx()),
        )

        val headX = (startX + span * head).coerceIn(pad + baseR * 0.86f, w - pad - baseR * 0.86f)
        val tailX = (startX + span * tail).coerceIn(pad + baseR * 0.86f, w - pad - baseR * 0.86f)
        val dist = abs(headX - tailX)

        if (display.lowMemoryMode || dist < 0.8f) {
            drawCircle(color = Color.White, radius = baseR, center = Offset(headX, cy))
        } else {
            val stretch = (dist / span).coerceIn(0f, 1f)
            val native = drawContext.canvas.nativeCanvas
            val saveCount = native.saveLayer(0f, 0f, w, h, thresholdPaint)
            try {
                // Leading droplet + shrinking viscous trailing droplet -> real metaball fusion
                val leadR = baseR * (1f - 0.04f * stretch)
                val trailR = baseR * (0.92f - 0.34f * stretch).coerceIn(0.56f, 0.92f)
                native.drawCircle(headX, cy, leadR, blobPaint)
                native.drawCircle(tailX, cy, trailR, blobPaint)
            } finally {
                native.restoreToCount(saveCount)
            }
        }
    }
}

/**
 * Vertical Liquid Metaball Ink-Drop Navigation Indicator (童哲网 3072 + 墨滴相连 style):
 * uses real Gaussian BlurMaskFilter + Alpha-Threshold ColorMatrix on the narrow dock layer so
 * two coupled springs (snappy leading drop + viscous trailing drop) fuse, stretch into an authentic
 * minimal-surface liquid neck, naturally pinch off on multi-tab jumps, and re-merge with zero
 * geometric notches or semi-transparent overlap seams.
 */
@Composable
fun LiquidMetaballVerticalDockIndicator(
    selectedIndex: Int,
    itemCount: Int,
    itemHeight: Dp,
    itemSpacing: Dp,
    pillWidth: Dp,
    cornerRadius: Dp = 18.dp,
    onFlowingChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (itemCount <= 0 || selectedIndex < 0) return
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val targetIdx = selectedIndex.coerceIn(0, itemCount - 1).toFloat()

    val headIdx by animateFloatAsState(
        targetValue = targetIdx,
        animationSpec = if (display.lowMemoryMode) {
            TvMotion.cinemaTween(90)
        } else {
            spring(dampingRatio = 0.66f, stiffness = 360f)
        },
        label = "metaballHead",
    )
    val tailIdx by animateFloatAsState(
        targetValue = targetIdx,
        animationSpec = if (display.lowMemoryMode) {
            TvMotion.cinemaTween(90)
        } else {
            spring(dampingRatio = 0.76f, stiffness = 105f)
        },
        label = "metaballTail",
    )

    val isFlowing = abs(headIdx - tailIdx) > 0.03f || abs(headIdx - targetIdx) > 0.03f
    LaunchedEffect(isFlowing) {
        onFlowingChange?.invoke(isFlowing)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onFlowingChange?.invoke(false) }
    }

    val liquidAlpha = if (display.isLight) 0.25f else 0.36f
    val thresholdPaint = remember { createGooeyThresholdPaint() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val blurPx = with(density) { 8.5.dp.toPx() }
    val solidAccentArgb = accent.copy(alpha = 1f).toArgb()
    val blobPaint = remember(blurPx, solidAccentArgb) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = solidAccentArgb
            maskFilter = android.graphics.BlurMaskFilter(blurPx, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
    }

    Canvas(
        modifier = modifier.graphicsLayer { alpha = liquidAlpha },
    ) {
        val hPx = itemHeight.toPx()
        val gapPx = itemSpacing.toPx()
        val stepPx = hPx + gapPx
        val wPx = pillWidth.toPx().coerceAtMost(size.width)
        val cx = size.width / 2f
        val baseHalfW = wPx / 2f
        val baseHalfH = hPx / 2f
        val baseCr = cornerRadius.toPx().coerceAtMost(minOf(baseHalfW, baseHalfH))

        val headCy = (headIdx * stepPx + baseHalfH).coerceIn(baseHalfH * 0.9f, size.height - baseHalfH * 0.9f)
        val tailCy = (tailIdx * stepPx + baseHalfH).coerceIn(baseHalfH * 0.9f, size.height - baseHalfH * 0.9f)
        val dist = abs(headCy - tailCy)

        if (display.lowMemoryMode || dist < 1.2f) {
            drawRoundRect(
                color = accent.copy(alpha = 1f),
                topLeft = Offset(cx - baseHalfW, headCy - baseHalfH),
                size = Size(wPx, hPx),
                cornerRadius = CornerRadius(baseCr, baseCr),
            )
        } else {
            val stretch = (dist / (stepPx * 1.6f)).coerceIn(0f, 1f)
            val native = drawContext.canvas.nativeCanvas
            val pad = blurPx * 2f
            val saveCount = native.saveLayer(-pad, -pad, size.width + pad, size.height + pad, thresholdPaint)
            try {
                // Leading liquid capsule (volume stays full)
                val leadHalfW = baseHalfW * (1f - 0.04f * stretch)
                val leadHalfH = baseHalfH * (1f - 0.02f * stretch)
                val leadCr = baseCr.coerceAtMost(minOf(leadHalfW, leadHalfH))
                native.drawRoundRect(
                    cx - leadHalfW, headCy - leadHalfH,
                    cx + leadHalfW, headCy + leadHalfH,
                    leadCr, leadCr,
                    blobPaint,
                )

                // Trailing viscous droplet (drains into leading capsule as distance grows)
                val trailScale = (0.94f - 0.42f * stretch).coerceIn(0.46f, 0.94f)
                val trailHalfW = baseHalfW * trailScale
                val trailHalfH = baseHalfH * trailScale
                val trailCr = (baseCr * trailScale).coerceAtMost(minOf(trailHalfW, trailHalfH))
                native.drawRoundRect(
                    cx - trailHalfW, tailCy - trailHalfH,
                    cx + trailHalfW, tailCy + trailHalfH,
                    trailCr, trailCr,
                    blobPaint,
                )
            } finally {
                native.restoreToCount(saveCount)
            }
        }
    }
}

/**
 * 60fps Flipping Hourglass loader (反转沙漏):
 * Phase 1 (0..0.72): sand drains from top bulb through waist into lower mound;
 * Phase 2 (0.72..1.0): crisp 180° flip into the next cycle.
 */
@Composable
fun FlipHourglassLoader(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    color: Color = LocalAccent.current,
) {
    val transition = rememberInfiniteTransition(label = "flipHourglass")
    val phaseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "flipHourglassPhase",
    )
    val topSand = remember { Path() }
    val botSand = remember { Path() }
    val glassPath = remember { Path() }
    Canvas(modifier = modifier.size(size)) {
        val phase = phaseState.value
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val padX = w * 0.18f
        val padY = h * 0.10f
        val left = padX
        val right = w - padX
        val top = padY
        val bottom = h - padY
        val halfH = cy - top
        val halfW = cx - left
        val strokeW = (w * 0.065f).coerceAtLeast(1.8f)

        val sandPhase = (phase / 0.72f).coerceIn(0f, 1f)
        val flipRaw = ((phase - 0.72f) / 0.28f).coerceIn(0f, 1f)
        val flipAngle = 180f * FastOutSlowInEasing.transform(flipRaw)

        rotate(degrees = flipAngle, pivot = Offset(cx, cy)) {
            // Top draining sand triangle
            val topRemain = (1f - sandPhase).coerceIn(0f, 1f)
            if (topRemain > 0.02f) {
                val sandH = halfH * 0.82f * topRemain
                val sandHalfW = halfW * 0.82f * topRemain
                topSand.reset()
                topSand.moveTo(cx, cy - strokeW * 0.5f)
                topSand.lineTo(cx - sandHalfW, cy - sandH)
                topSand.lineTo(cx + sandHalfW, cy - sandH)
                topSand.close()
                drawPath(path = topSand, color = color.copy(alpha = 0.85f))
            }

            // Falling sand stream through waist
            if (sandPhase in 0.02f..0.96f) {
                drawLine(
                    color = color.copy(alpha = 0.75f),
                    start = Offset(cx, cy),
                    end = Offset(cx, bottom - strokeW),
                    strokeWidth = (strokeW * 0.65f).coerceAtLeast(1.2f),
                    cap = StrokeCap.Round,
                )
            }

            // Bottom accumulating sand mound
            val botFill = sandPhase.coerceIn(0f, 1f)
            if (botFill > 0.02f) {
                val moundH = halfH * 0.78f * botFill
                botSand.reset()
                botSand.moveTo(left + strokeW * 0.9f, bottom - strokeW * 0.5f)
                botSand.lineTo(right - strokeW * 0.9f, bottom - strokeW * 0.5f)
                botSand.lineTo(cx, bottom - strokeW * 0.5f - moundH)
                botSand.close()
                drawPath(path = botSand, color = color)
            }

            // Hourglass geometric frame (upper + lower bulbs)
            glassPath.reset()
            glassPath.moveTo(left, top)
            glassPath.lineTo(right, top)
            glassPath.lineTo(cx + strokeW * 0.4f, cy)
            glassPath.lineTo(right, bottom)
            glassPath.lineTo(left, bottom)
            glassPath.lineTo(cx - strokeW * 0.4f, cy)
            glassPath.close()
            drawPath(
                path = glassPath,
                color = color.copy(alpha = 0.92f),
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            // Crisp top & bottom caps
            drawLine(
                color = color,
                start = Offset(left - strokeW * 0.8f, top),
                end = Offset(right + strokeW * 0.8f, top),
                strokeWidth = strokeW * 1.15f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = color,
                start = Offset(left - strokeW * 0.8f, bottom),
                end = Offset(right + strokeW * 0.8f, bottom),
                strokeWidth = strokeW * 1.15f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Tide-Wave Liquid Progress Card (参考 ui-moments/#tide-progress):
 * dual oscillating sine-wave liquid tides rising smoothly from 0% to 100% inside a rounded glass card.
 */
@Composable
fun TideProgressCard(
    progress: Float,
    title: String,
    modifier: Modifier = Modifier,
) {
    val d = LocalTvDisplay.current
    val accent = LocalAccent.current
    val smoothProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "tideLevel",
    )
    val transition = rememberInfiniteTransition(label = "tideWave")
    val wavePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "tideWavePhase",
    )
    val pct = (smoothProgress * 100f).roundToInt().coerceIn(0, 100)
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(if (d.isLight) Color(0x88FFFFFF) else Color(0x44101829))
            .border(1.dp, accent.copy(alpha = 0.45f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val levelY = h * (1f - (0.12f + smoothProgress * 0.88f))
            val amp1 = 4.2.dp.toPx()
            val amp2 = 3.0.dp.toPx()
            val steps = 28

            // Back secondary tide wave
            val wave2 = Path().apply {
                moveTo(0f, h)
                for (i in 0..steps) {
                    val x = w * (i.toFloat() / steps)
                    val y = levelY + sin((x / w) * 2.2 * PI - wavePhase * 1.15 + 1.1).toFloat() * amp2
                    lineTo(x, y)
                }
                lineTo(w, h)
                close()
            }
            drawPath(path = wave2, color = accent.copy(alpha = if (d.isLight) 0.22f else 0.30f))

            // Front primary tide wave
            val wave1 = Path().apply {
                moveTo(0f, h)
                for (i in 0..steps) {
                    val x = w * (i.toFloat() / steps)
                    val y = levelY + sin((x / w) * 2.0 * PI + wavePhase).toFloat() * amp1
                    lineTo(x, y)
                }
                lineTo(w, h)
                close()
            }
            drawPath(path = wave1, color = accent.copy(alpha = if (d.isLight) 0.36f else 0.46f))
        }
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = d.textColor,
                maxLines = 1,
            )
            Text(
                text = title.ifBlank { "正在下载…" },
                style = MaterialTheme.typography.labelSmall,
                color = d.dimTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Apple TV Focus Engine specular sheen:
 * zero-cost when unfocused; when focused, sweeps a crisp diagonal light reflection once
 * and keeps a lightweight cached top-edge glass rim.
 */
fun Modifier.tvSpecularSheen(
    focused: Boolean,
    isLight: Boolean = false,
    enabled: Boolean = true,
): Modifier {
    if (!enabled || !focused) return this
    return composed {
        var started by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { started = true }
        val sweep by animateFloatAsState(
            targetValue = if (started) 1f else 0f,
            animationSpec = tween(TvMotion.SHEEN_SWEEP_MS, easing = FastOutSlowInEasing),
            label = "tvSpecularSheen",
        )
        drawWithCache {
            val topRim = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (isLight) 0.30f else 0.22f),
                    Color.Transparent,
                ),
                startY = 0f,
                endY = size.height * 0.30f,
            )
            val sweepPeak = Color.White.copy(alpha = if (isLight) 0.36f else 0.24f)
            onDrawWithContent {
                drawContent()
                drawRect(brush = topRim)
                if (sweep > 0.01f && sweep < 0.99f) {
                    val diag = size.width + size.height
                    val center = -size.height * 0.35f + (diag + size.height * 0.7f) * sweep
                    val band = size.width * 0.42f
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Transparent, sweepPeak, Color.Transparent),
                            start = Offset(center - band, 0f),
                            end = Offset(center + band, size.height),
                        ),
                    )
                }
            }
        }
    }
}

/**
 * 60fps Apple TV / Stringers shimmer brush for skeleton placeholders.
 * Falls back to a static neutral tone in [TvDisplayPrefs.lowMemoryMode].
 */
@Composable
fun rememberTvShimmerBrush(): Brush {
    val display = LocalTvDisplay.current
    val base = if (display.isLight) display.surfaceHighColor.copy(alpha = 0.72f) else display.surfaceColor
    val highlight = if (display.isLight) Color(0xFFFFFFFF) else display.surfaceHighColor.copy(alpha = 0.96f)
    if (display.lowMemoryMode) {
        return Brush.linearGradient(listOf(base, base))
    }
    val transition = rememberInfiniteTransition(label = "tvShimmer")
    val phase by transition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(TvMotion.SHIMMER_CYCLE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "tvShimmerPhase",
    )
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(phase * 640f, 0f),
        end = Offset((phase + 0.55f) * 640f, 220f),
    )
}

/**
 * True transparent alpha-mask horizontal fade edge for scrollable rows (filter chips,
 * shelves, carousels). Uses [BlendMode.DstIn] on the narrow row layer so HeroBackdrop
 * and Aurora gradients show through seamlessly with ZERO opaque color seam/divider.
 */
fun Modifier.horizontalFadingEdge(
    edgeWidth: Dp = 26.dp,
    fadeStart: Boolean = true,
    fadeEnd: Boolean = true,
): Modifier = if (!fadeStart && !fadeEnd) {
    this
} else {
    this
        .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
        .drawWithCache {
            val edgePx = edgeWidth.toPx().coerceAtMost(size.width * 0.18f)
            val leftBrush = if (fadeStart && edgePx > 1f) {
                Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startX = 0f,
                    endX = edgePx,
                )
            } else null
            val rightBrush = if (fadeEnd && edgePx > 1f) {
                Brush.horizontalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startX = size.width - edgePx,
                    endX = size.width,
                )
            } else null
            onDrawWithContent {
                drawContent()
                if (leftBrush != null) {
                    drawRect(
                        brush = leftBrush,
                        topLeft = Offset.Zero,
                        size = Size(edgePx, size.height),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                }
                if (rightBrush != null) {
                    drawRect(
                        brush = rightBrush,
                        topLeft = Offset(size.width - edgePx, 0f),
                        size = Size(edgePx, size.height),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                }
            }
        }
}

/**
 * Scroll-aware horizontal fading edge: only fades the leading edge once scrolled right,
 * and only fades the trailing edge when more items extend off-screen.
 */
fun Modifier.horizontalFadingEdge(
    state: androidx.compose.foundation.lazy.LazyListState,
    edgeWidth: Dp = 26.dp,
): Modifier = composed {
    val fadeStart by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollBackward } }
    val fadeEnd by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollForward } }
    this.horizontalFadingEdge(edgeWidth = edgeWidth, fadeStart = fadeStart, fadeEnd = fadeEnd)
}

/**
 * Scroll-aware subtle vertical top fading edge so scrolled shelf titles never hard-clip.
 */
fun Modifier.verticalFadingEdge(
    state: androidx.compose.foundation.lazy.LazyListState,
    topEdgeWidth: Dp = 18.dp,
): Modifier = composed {
    val fadeTop by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollBackward } }
    if (!fadeTop) {
        this
    } else {
        this
            .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
            .drawWithCache {
                val edgePx = topEdgeWidth.toPx().coerceAtMost(size.height * 0.12f)
                val topBrush = if (edgePx > 1f) {
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black),
                        startY = 0f,
                        endY = edgePx,
                    )
                } else null
                onDrawWithContent {
                    drawContent()
                    if (topBrush != null) {
                        drawRect(
                            brush = topBrush,
                            topLeft = Offset.Zero,
                            size = Size(size.width, edgePx),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                        )
                    }
                }
            }
    }
}

/**
 * Optical/visual center offset compensating for asymmetric chrome (left Rail + top bar)
 * so top search bar, loading hourglass, and centered prompts align to the true visual center
 * of the full screen (horizontally centered on screen, slightly above geometric vertical center).
 */
val LocalOpticalCenterOffset = staticCompositionLocalOf { androidx.compose.ui.unit.DpOffset.Zero }

/** Flipping-hourglass loading state shown while a feed or shelf is refreshing/loading. */
@Composable
fun TvFeedSkeleton(vertical: Boolean = false, modifier: Modifier = Modifier) {
    val display = LocalTvDisplay.current
    val optical = LocalOpticalCenterOffset.current
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.offset(x = optical.x, y = optical.y),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FlipHourglassLoader(size = 44.dp)
            Text(
                text = "加载中…",
                style = MaterialTheme.typography.bodyMedium,
                color = display.dimTextColor,
            )
        }
    }
}

/** Flipping-hourglass loading state for DetailScreen body centered optically on screen. */
@Composable
fun TvDetailSkeleton(modifier: Modifier = Modifier) {
    val display = LocalTvDisplay.current
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.offset(y = (-24).dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlipHourglassLoader(size = 42.dp)
            Text(
                text = "正在加载详情…",
                style = MaterialTheme.typography.bodyMedium,
                color = display.dimTextColor,
            )
        }
    }
}
