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

object VersaColors {
    val ground = Color(0xFF090B10)
    val groundOled = Color(0xFF000000)
    val surface = Color(0xFF12151E)
    val surfaceCard = Color(0xFF181C27)
    val surfaceHigh = Color(0xFF232837)
    val outline = Color(0x28FFFFFF)
    val text = Color(0xFFF4F6FA)
    val textDim = Color(0xFF9BA3B4)
    val textFaint = Color(0xFF646D80)
    val danger = Color(0xFFFF4D4F)
    val warn = Color(0xFFFFB020)
    val ok = Color(0xFF30D158)
}

val LocalAccent = staticCompositionLocalOf { Color(Mode.TVBOX.fallbackAccent) }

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

private val VersaTypography = Typography(
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp),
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
        secondary = accent,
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
        outline = VersaColors.outline,
        outlineVariant = Color(0x18FFFFFF),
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
