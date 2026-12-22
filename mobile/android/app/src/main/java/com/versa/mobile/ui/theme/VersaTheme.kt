package com.versa.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.versa.mobile.core.Mode
import com.versa.mobile.core.ModeInfo

/**
 * Apple Human Interface Guidelines (iOS Dark Mode) color tokens:
 * pure #000000 canvas, #1C1C1E elevated grouped cards, #2C2C2E tertiary fills,
 * 0.5dp hairline separators, and authentic iOS semantic system tints.
 */
object VersaColors {
    val ground = Color(0xFF000000)         // iOS systemBackground (dark)
    val groundOled = Color(0xFF000000)     // Pure OLED black
    val surface = Color(0xFF141416)        // Elevated modal / sheet surface
    val surfaceCard = Color(0xFF1C1C1E)    // iOS secondarySystemGroupedBackground
    val surfaceHigh = Color(0xFF2C2C2E)    // iOS tertiarySystemFill
    val pillFill = Color(0xFF3A3A3C)       // iOS segmented thumb / active pill
    val glass = Color(0xE6161618)          // Frosted dark glass chrome
    val glassBorder = Color(0x1EFFFFFF)    // Crisp 0.5dp inner rim
    val separator = Color(0x52545458)      // iOS opaqueSeparator / hairline
    val outline = Color(0x38545458)
    val text = Color(0xFFFFFFFF)           // iOS label
    val textDim = Color(0xFF98989F)        // iOS secondaryLabel
    val textFaint = Color(0xFF636366)      // iOS tertiaryLabel
    val systemBlue = Color(0xFF0A84FF)     // iOS systemBlue
    val systemIndigo = Color(0xFF5E5CE6)   // iOS systemIndigo
    val systemPurple = Color(0xFFBF5AF2)   // iOS systemPurple
    val systemTeal = Color(0xFF64D2FF)     // iOS systemTeal
    val systemPink = Color(0xFFFF375F)     // iOS systemPink
    val danger = Color(0xFFFF453A)         // iOS systemRed
    val warn = Color(0xFFFF9F0A)           // iOS systemOrange
    val ok = Color(0xFF30D158)             // iOS systemGreen
}

val LocalAccent = staticCompositionLocalOf { VersaColors.systemBlue }

fun accentOf(mode: Mode, info: ModeInfo?): Color =
    info?.accentColor?.let(::parseHex) ?: Color(mode.fallbackAccent)

fun parseHex(hex: String): Color? {
    val h = hex.trim().removePrefix("#")
    val v = h.toLongOrNull(16) ?: return null
    return when (h.length) {
        6 -> Color(0xFF000000 or v)
        8 -> Color(v)
        else -> null
    }
}

/** Apple HIG SF Pro–inspired dark-mode typography scale. */
private val VersaTypography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.1).sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun VersaMobileTheme(
    accent: Color,
    oledBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val bg = if (oledBlack) VersaColors.groundOled else VersaColors.ground
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = accent.copy(alpha = 0.22f),
        onPrimaryContainer = Color.White,
        secondary = VersaColors.systemBlue,
        onSecondary = Color.White,
        secondaryContainer = VersaColors.surfaceHigh,
        onSecondaryContainer = VersaColors.text,
        background = bg,
        onBackground = VersaColors.text,
        surface = VersaColors.surface,
        onSurface = VersaColors.text,
        surfaceVariant = VersaColors.surfaceCard,
        onSurfaceVariant = VersaColors.textDim,
        surfaceContainerLowest = bg,
        surfaceContainerLow = VersaColors.surface,
        surfaceContainer = VersaColors.surfaceCard,
        surfaceContainerHigh = VersaColors.surfaceHigh,
        outline = VersaColors.separator,
        outlineVariant = VersaColors.glassBorder,
        error = VersaColors.danger,
        onError = Color.White,
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = VersaTypography,
    ) {
        CompositionLocalProvider(LocalAccent provides accent, content = content)
    }
}
