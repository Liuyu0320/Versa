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
 * Video-app dark theme palette blending MyDouyin Android's crisp contrast with
 * mainstream mobile video apps (Bilibili dark mode / Tencent Video):
 * deep obsidian canvas (#0E0F14), distinct elevated cards (#1B1D26), warm gold scores (#FFB800),
 * and dynamic per-platform brand accents.
 */
object VersaColors {
    val ground = Color(0xFF0E0F14)         // Main obsidian video-app canvas
    val groundOled = Color(0xFF000000)     // Optional pure OLED black
    val surface = Color(0xFF15171F)        // Top bar / sheets / dialogs
    val surfaceCard = Color(0xFF1B1D26)    // Bilibili-style video card & grouped menu container
    val surfaceHigh = Color(0xFF252834)    // Search pill / inactive chips / controls
    val pillFill = Color(0xFF343849)       // Segmented thumb / selected neutral chip
    val glass = Color(0xF512131A)          // Bottom tab bar / floating bar
    val glassBorder = Color(0x18FFFFFF)    // Subtle 0.5dp border
    val separator = Color(0x2EFFFFFF)      // Subtle hairline divider
    val outline = Color(0x33FFFFFF)
    val text = Color(0xFFF4F5F9)           // Primary label
    val textDim = Color(0xFF9EA2B0)        // Secondary metadata
    val textFaint = Color(0xFF6B7080)      // Tertiary hints
    val gold = Color(0xFFFFB800)           // Rating / VIP-style warm score badge
    val biliPink = Color(0xFFFB7299)       // Classic Bilibili pink accent
    val systemBlue = Color(0xFF2E8BFF)     // Primary blue
    val systemIndigo = Color(0xFF6C63FF)
    val systemPurple = Color(0xFFA855F7)
    val systemTeal = Color(0xFF14B8A6)
    val systemPink = Color(0xFFFB7299)
    val danger = Color(0xFFFF4D4F)
    val warn = Color(0xFFFFA940)
    val ok = Color(0xFF22C55E)
}

val LocalAccent = staticCompositionLocalOf { VersaColors.biliPink }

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
    displaySmall = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 13.5.sp, lineHeight = 18.5.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium),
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
