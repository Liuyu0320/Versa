package com.versa.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.versa.tv.core.Mode
import com.versa.tv.core.ModeInfo

/** 10-foot layout constants: a 960x540dp canvas (1920x1080) with adjustable overscan safe area. */
object TvDims {
    val overscanH = 48.dp
    val overscanV = 27.dp
    val railCollapsed = 64.dp
    val railExpanded = 224.dp
    val focusBorder = 3.dp
    const val FOCUS_SCALE = 1.06f
    const val FOCUS_ANIM_MS = 160
    const val MARQUEE_DELAY_MS = 600
    const val HERO_DEBOUNCE_MS = 380L
    val gap = 16.dp
}

/**
 * Cinema / Projector display profiles tuned for dark living rooms and wall projection:
 * - [CINEMA_GLOW]: deep obsidian ground with ambient poster glow (Apple TV / Jellyfin style).
 * - [OLED_PROJECTOR_BLACK]: pure black ground without blur halo to minimize projector light spill.
 * - [HIGH_CONTRAST]: brighter text, stronger focus fill & border for ambient-lit projection.
 */
enum class CinemaDisplayProfile(val label: String, val subtitle: String) {
    CINEMA_GLOW("影院流光", "深曜石暗场 + 海报氛围光"),
    OLED_PROJECTOR_BLACK("OLED / 投影纯黑", "纯黑底色，暗室观影无泛白"),
    HIGH_CONTRAST("暗场高对比", "强焦框与高对比文字，适配白墙投影");

    companion object {
        fun fromName(name: String?): CinemaDisplayProfile =
            entries.firstOrNull { it.name == name } ?: CINEMA_GLOW
    }
}

/** Screen overscan / safe-area presets for smart projectors (keystone) and older TVs. */
enum class OverscanPreset(val label: String, val h: Dp, val v: Dp) {
    COMPACT("投影紧凑 (2.5%)", 24.dp, 14.dp),
    STANDARD("标准电视 (5%)", 48.dp, 27.dp),
    GENEROUS("老电视大边距 (7.5%)", 72.dp, 40.dp),
    EDGE_TO_EDGE("贴边无边距", 12.dp, 8.dp);

    companion object {
        fun fromName(name: String?): OverscanPreset =
            entries.firstOrNull { it.name == name } ?: STANDARD
    }
}

@Immutable
data class TvDisplayPrefs(
    val profile: CinemaDisplayProfile = CinemaDisplayProfile.CINEMA_GLOW,
    val overscan: OverscanPreset = OverscanPreset.STANDARD,
    val showClock: Boolean = true,
    val lowMemoryMode: Boolean = false,
) {
    val pureBlack: Boolean get() = profile == CinemaDisplayProfile.OLED_PROJECTOR_BLACK
    val highContrast: Boolean get() = profile == CinemaDisplayProfile.HIGH_CONTRAST
    val groundColor: Color
        get() = when (profile) {
            CinemaDisplayProfile.CINEMA_GLOW -> TvColors.ground
            CinemaDisplayProfile.OLED_PROJECTOR_BLACK -> Color.Black
            CinemaDisplayProfile.HIGH_CONTRAST -> Color.Black
        }
    val surfaceColor: Color
        get() = when (profile) {
            CinemaDisplayProfile.CINEMA_GLOW -> TvColors.surface
            CinemaDisplayProfile.OLED_PROJECTOR_BLACK -> Color(0xFF0E1017)
            CinemaDisplayProfile.HIGH_CONTRAST -> Color(0xFF141824)
        }
    val surfaceHighColor: Color
        get() = when (profile) {
            CinemaDisplayProfile.CINEMA_GLOW -> TvColors.surfaceHigh
            CinemaDisplayProfile.OLED_PROJECTOR_BLACK -> Color(0xFF171A24)
            CinemaDisplayProfile.HIGH_CONTRAST -> Color(0xFF22283A)
        }
    val focusFillColor: Color
        get() = if (highContrast) Color(0xFF454B60) else TvColors.focusFill
    val focusBorderWidth: Dp
        get() = if (highContrast) 3.5.dp else TvDims.focusBorder
    val dimTextColor: Color
        get() = if (highContrast) Color(0xFFC8CFDF) else TvColors.textDim
}

object TvColors {
    val ground = Color(0xFF07080D)
    val surface = Color(0xFF131620)
    val surfaceHigh = Color(0xFF1D2232)
    val glassSurface = Color(0xCC131620)
    val glassBorder = Color(0x2BFFFFFF)
    val text = Color(0xFFF6F7FB)
    val textDim = Color(0xFFA5ADC0)
    val textFaint = Color(0xFF747C91)
    val gold = Color(0xFFF5C451)
    val danger = Color(0xFFFF453A)
    val ok = Color(0xFF30D158)

    /**
     * The focused item, told apart from across the room on a dark TV or projector screen (#311):
     * a crisp white ring (high contrast in every mode) and a lifted surface fill well above resting cards.
     */
    val focusRing = Color.White
    val focusFill = Color(0xFF3E4354)
}

val LocalAccent = staticCompositionLocalOf { Color(Mode.TVBOX.fallbackAccent) }
val LocalTvDisplay = staticCompositionLocalOf { TvDisplayPrefs() }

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

/** Large-screen cinema type scale: titles 24–34sp, sections 20sp, cards 15–16sp, meta never under 12sp. */
private val TvType = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    bodySmall = TextStyle(fontSize = 13.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp),
)

@Composable
fun VersaTvTheme(
    accent: Color,
    display: TvDisplayPrefs = TvDisplayPrefs(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            background = display.groundColor,
            onBackground = TvColors.text,
            surface = display.surfaceColor,
            onSurface = TvColors.text,
            surfaceVariant = display.surfaceHighColor,
            onSurfaceVariant = display.dimTextColor,
            border = TvColors.glassBorder,
        ),
        typography = TvType,
    ) {
        CompositionLocalProvider(
            LocalAccent provides accent,
            LocalTvDisplay provides display,
            content = content,
        )
    }
}
