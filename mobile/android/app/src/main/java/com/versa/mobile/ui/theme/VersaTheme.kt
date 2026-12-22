package com.versa.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.versa.mobile.core.Mode
import com.versa.mobile.core.ModeInfo

data class VersaPalette(
    val isLight: Boolean,
    val ground: Color,
    val surface: Color,
    val surfaceCard: Color,
    val surfaceHigh: Color,
    val pillFill: Color,
    val glass: Color,
    val glassBorder: Color,
    val separator: Color,
    val outline: Color,
    val text: Color,
    val textDim: Color,
    val textFaint: Color,
    val accentOverride: Color? = null,
)

enum class AppThemeStyle(
    val id: String,
    val title: String,
    val subtitle: String,
    val previewAccent: Color,
    val palette: VersaPalette,
) {
    BILI_DARK(
        id = "bili_dark",
        title = "哔哩深夜",
        subtitle = "经典视频深色，随各平台自动切换主题色",
        previewAccent = Color(0xFFFB7299),
        palette = VersaPalette(
            isLight = false,
            ground = Color(0xFF0E0F14),
            surface = Color(0xFF15171F),
            surfaceCard = Color(0xFF1B1D26),
            surfaceHigh = Color(0xFF252834),
            pillFill = Color(0xFF343849),
            glass = Color(0xF512131A),
            glassBorder = Color(0x18FFFFFF),
            separator = Color(0x28FFFFFF),
            outline = Color(0x33FFFFFF),
            text = Color(0xFFF4F5F9),
            textDim = Color(0xFF9EA2B0),
            textFaint = Color(0xFF6B7080),
        ),
    ),
    OLED_BLACK(
        id = "oled_black",
        title = "暗夜 OLED",
        subtitle = "纯黑省电幕布，极致对比度",
        previewAccent = Color(0xFF38BDF8),
        palette = VersaPalette(
            isLight = false,
            ground = Color(0xFF000000),
            surface = Color(0xFF0C0C0E),
            surfaceCard = Color(0xFF161618),
            surfaceHigh = Color(0xFF242428),
            pillFill = Color(0xFF34343A),
            glass = Color(0xF508080A),
            glassBorder = Color(0x1EFFFFFF),
            separator = Color(0x2EFFFFFF),
            outline = Color(0x38FFFFFF),
            text = Color(0xFFFFFFFF),
            textDim = Color(0xFF9A9AA2),
            textFaint = Color(0xFF636369),
        ),
    ),
    AURORA_BLUE(
        id = "aurora_blue",
        title = "极光靛蓝",
        subtitle = "深邃午夜蓝底，清爽通透",
        previewAccent = Color(0xFF3B82F6),
        palette = VersaPalette(
            isLight = false,
            ground = Color(0xFF0A1020),
            surface = Color(0xFF11192E),
            surfaceCard = Color(0xFF17213B),
            surfaceHigh = Color(0xFF212E4F),
            pillFill = Color(0xFF2E3F6B),
            glass = Color(0xF50D1426),
            glassBorder = Color(0x2260A5FA),
            separator = Color(0x2960A5FA),
            outline = Color(0x3860A5FA),
            text = Color(0xFFF1F5FF),
            textDim = Color(0xFF99AACB),
            textFaint = Color(0xFF64759B),
            accentOverride = Color(0xFF3B82F6),
        ),
    ),
    OBSIDIAN_GOLD(
        id = "obsidian_gold",
        title = "鎏金黑曜",
        subtitle = "影院黑金质感，尊享视觉氛围",
        previewAccent = Color(0xFFF5A623),
        palette = VersaPalette(
            isLight = false,
            ground = Color(0xFF100E0C),
            surface = Color(0xFF181512),
            surfaceCard = Color(0xFF211D18),
            surfaceHigh = Color(0xFF2E2821),
            pillFill = Color(0xFF42382C),
            glass = Color(0xF514110E),
            glassBorder = Color(0x26F5A623),
            separator = Color(0x28F5A623),
            outline = Color(0x38F5A623),
            text = Color(0xFFFAF6F0),
            textDim = Color(0xFFB5A999),
            textFaint = Color(0xFF7D7265),
            accentOverride = Color(0xFFF5A623),
        ),
    ),
    EMERALD_DARK(
        id = "emerald_dark",
        title = "翡翠森绿",
        subtitle = "沉静暗绿护眼，柔和耐看",
        previewAccent = Color(0xFF10B981),
        palette = VersaPalette(
            isLight = false,
            ground = Color(0xFF09120F),
            surface = Color(0xFF101D18),
            surfaceCard = Color(0xFF162721),
            surfaceHigh = Color(0xFF1F362E),
            pillFill = Color(0xFF2B4A3F),
            glass = Color(0xF50C1713),
            glassBorder = Color(0x2234D399),
            separator = Color(0x2634D399),
            outline = Color(0x3334D399),
            text = Color(0xFFF0FDF8),
            textDim = Color(0xFF94B8AA),
            textFaint = Color(0xFF5F8275),
            accentOverride = Color(0xFF10B981),
        ),
    ),
    PORCELAIN_LIGHT(
        id = "porcelain_light",
        title = "极净瓷白",
        subtitle = "清爽日间浅色模式，白天观影更舒适",
        previewAccent = Color(0xFFFB7299),
        palette = VersaPalette(
            isLight = true,
            ground = Color(0xFFF3F4F7),
            surface = Color(0xFFFFFFFF),
            surfaceCard = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFEBECEF),
            pillFill = Color(0xFFDDE0E7),
            glass = Color(0xF5FFFFFF),
            glassBorder = Color(0x16000000),
            separator = Color(0x1A000000),
            outline = Color(0x26000000),
            text = Color(0xFF18191C),
            textDim = Color(0xFF61666D),
            textFaint = Color(0xFF9499A0),
        ),
    );

    companion object {
        fun fromId(id: String?): AppThemeStyle =
            entries.firstOrNull { it.id == id } ?: BILI_DARK
    }
}

/**
 * Snapshot-backed theme palette so switching between any of the 6 themes
 * (including Porcelain Light) updates every screen reactively with zero restart.
 */
object VersaColors {
    internal var activePalette by mutableStateOf(AppThemeStyle.BILI_DARK.palette)

    val isLight: Boolean get() = activePalette.isLight
    val ground: Color get() = activePalette.ground
    val groundOled: Color = Color(0xFF000000)
    val surface: Color get() = activePalette.surface
    val surfaceCard: Color get() = activePalette.surfaceCard
    val surfaceHigh: Color get() = activePalette.surfaceHigh
    val pillFill: Color get() = activePalette.pillFill
    val glass: Color get() = activePalette.glass
    val glassBorder: Color get() = activePalette.glassBorder
    val separator: Color get() = activePalette.separator
    val outline: Color get() = activePalette.outline
    val text: Color get() = activePalette.text
    val textDim: Color get() = activePalette.textDim
    val textFaint: Color get() = activePalette.textFaint

    val gold = Color(0xFFFFB800)
    val biliPink = Color(0xFFFB7299)
    val systemBlue = Color(0xFF2E8BFF)
    val systemIndigo = Color(0xFF6C63FF)
    val systemPurple = Color(0xFFA855F7)
    val systemTeal = Color(0xFF14B8A6)
    val systemPink = Color(0xFFFB7299)
    val danger = Color(0xFFFF4D4F)
    val warn = Color(0xFFFFA940)
    val ok = Color(0xFF22C55E)
}

val LocalAccent = staticCompositionLocalOf { VersaColors.biliPink }
val LocalThemeStyle = staticCompositionLocalOf { AppThemeStyle.BILI_DARK }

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
    themeStyle: AppThemeStyle = AppThemeStyle.BILI_DARK,
    oledBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val effectiveStyle = if (oledBlack && !themeStyle.palette.isLight) AppThemeStyle.OLED_BLACK else themeStyle
    val palette = effectiveStyle.palette
    val resolvedAccent = palette.accentOverride ?: accent

    SideEffect {
        if (VersaColors.activePalette != palette) {
            VersaColors.activePalette = palette
        }
    }
    // Also update synchronously on composition so first frame uses the exact palette
    if (VersaColors.activePalette != palette) {
        VersaColors.activePalette = palette
    }

    val scheme = if (palette.isLight) {
        lightColorScheme(
            primary = resolvedAccent,
            onPrimary = Color.White,
            primaryContainer = resolvedAccent.copy(alpha = 0.14f),
            onPrimaryContainer = resolvedAccent,
            secondary = VersaColors.systemBlue,
            onSecondary = Color.White,
            secondaryContainer = palette.surfaceHigh,
            onSecondaryContainer = palette.text,
            background = palette.ground,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceCard,
            onSurfaceVariant = palette.textDim,
            outline = palette.separator,
            outlineVariant = palette.glassBorder,
            error = VersaColors.danger,
            onError = Color.White,
        )
    } else {
        darkColorScheme(
            primary = resolvedAccent,
            onPrimary = Color.White,
            primaryContainer = resolvedAccent.copy(alpha = 0.22f),
            onPrimaryContainer = Color.White,
            secondary = VersaColors.systemBlue,
            onSecondary = Color.White,
            secondaryContainer = palette.surfaceHigh,
            onSecondaryContainer = palette.text,
            background = palette.ground,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceCard,
            onSurfaceVariant = palette.textDim,
            surfaceContainerLowest = palette.ground,
            surfaceContainerLow = palette.surface,
            surfaceContainer = palette.surfaceCard,
            surfaceContainerHigh = palette.surfaceHigh,
            outline = palette.separator,
            outlineVariant = palette.glassBorder,
            error = VersaColors.danger,
            onError = Color.White,
        )
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = VersaTypography,
    ) {
        CompositionLocalProvider(
            LocalAccent provides resolvedAccent,
            LocalThemeStyle provides effectiveStyle,
            content = content,
        )
    }
}
