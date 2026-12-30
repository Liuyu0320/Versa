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
import androidx.tv.material3.lightColorScheme
import com.versa.tv.core.Mode
import com.versa.tv.core.ModeInfo

import java.util.Calendar

/** Returns true during the daytime sunrise-to-sunset window (06:00–18:30 local time). */
fun isDaytimeHour(
    hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    minute: Int = Calendar.getInstance().get(Calendar.MINUTE),
): Boolean {
    val totalMin = hour * 60 + minute
    return totalMin in (6 * 60) until (18 * 60 + 30)
}

/** 10-foot layout constants: a 960x540dp canvas (1920x1080) with adjustable overscan safe area. */
object TvDims {
    val overscanH = 38.dp
    val overscanV = 22.dp
    val railCollapsed = 62.dp
    val railExpanded = 62.dp
    val focusBorder = 2.dp
    val cardRadius = 14.dp
    val modalRadius = 22.dp
    const val FOCUS_SCALE = 1.022f
    const val FOCUS_ANIM_MS = 160
    const val MARQUEE_DELAY_MS = 600
    const val HERO_DEBOUNCE_MS = 150L
    val gap = 18.dp
}

@Immutable
data class TvThemePalette(
    val isLight: Boolean = false,
    val ground: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val text: Color,
    val textDim: Color,
    val textFaint: Color,
    val focusRing: Color,
    val focusFill: Color,
    val previewAccent: Color,
    val accentOverride: Color? = null,
    val ambientTint: Color? = null,
)

/** Curated custom accent swatches for user DIY theme customization. */
data class AccentSwatch(val id: String, val label: String, val hex: String, val color: Color?)

val CUSTOM_ACCENT_SWATCHES = listOf(
    AccentSwatch("auto", "主题", "", null),
    AccentSwatch("aurora", "极光紫", "#8B5CF6", Color(0xFF8B5CF6)),
    AccentSwatch("sky", "冰川蓝", "#38BDF8", Color(0xFF38BDF8)),
    AccentSwatch("royal", "深海蓝", "#2563EB", Color(0xFF2563EB)),
    AccentSwatch("pink", "樱花粉", "#FB7299", Color(0xFFFB7299)),
    AccentSwatch("rose", "玫红", "#EC4899", Color(0xFFEC4899)),
    AccentSwatch("amber", "鎏金琥珀", "#E8A838", Color(0xFFE8A838)),
    AccentSwatch("emerald", "翡翠绿", "#10B981", Color(0xFF10B981)),
    AccentSwatch("coral", "珊瑚橙", "#F97316", Color(0xFFF97316)),
    AccentSwatch("crimson", "烈焰红", "#EF4444", Color(0xFFEF4444)),
    AccentSwatch("teal", "青碧青", "#14B8A6", Color(0xFF14B8A6)),
)

/**
 * 10 curated 10-foot TV & projector themes: 4 bright daytime themes + 6 cinema dark themes.
 * Every theme preserves >= 7:1 focus-ring contrast and crisp surface separation.
 */
enum class CinemaDisplayProfile(
    val label: String,
    val subtitle: String,
    val palette: TvThemePalette,
) {
    // --- Daytime / Light Themes (4) ---
    PORCELAIN_LIGHT(
        label = "极净白",
        subtitle = "Apple TV 日间瓷白，清爽明亮",
        palette = TvThemePalette(
            isLight = true,
            ground = Color(0xFFF1F4F9),
            surface = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFE2E8F2),
            glassSurface = Color(0xE8FFFFFF),
            glassBorder = Color(0x280F172A),
            text = Color(0xFF111827),
            textDim = Color(0xFF475569),
            textFaint = Color(0xFF64748B),
            focusRing = Color(0xFF111827),
            focusFill = Color(0xFFB3C2D6),
            previewAccent = Color(0xFF2563EB),
            ambientTint = Color(0xFF60A5FA),
        ),
    ),
    SKY_DAYLIGHT(
        label = "晴空蓝",
        subtitle = "通透海盐浅蓝底，清新耐看",
        palette = TvThemePalette(
            isLight = true,
            ground = Color(0xFFEAF3FF),
            surface = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFD8E8FF),
            glassSurface = Color(0xE8F7FBFF),
            glassBorder = Color(0x2E2563EB),
            text = Color(0xFF0F1C33),
            textDim = Color(0xFF3E547A),
            textFaint = Color(0xFF667CA3),
            focusRing = Color(0xFF0F1C33),
            focusFill = Color(0xFFA9C7F5),
            previewAccent = Color(0xFF2563EB),
            accentOverride = Color(0xFF2563EB),
            ambientTint = Color(0xFF3B82F6),
        ),
    ),
    WARM_CREAM(
        label = "暖阳米",
        subtitle = "柔和纸质感米白，追剧护眼",
        palette = TvThemePalette(
            isLight = true,
            ground = Color(0xFFF7F2EA),
            surface = Color(0xFFFFFDF9),
            surfaceHigh = Color(0xFFEBE2D5),
            glassSurface = Color(0xEBFFFDF9),
            glassBorder = Color(0x2B9A6B3E),
            text = Color(0xFF231A12),
            textDim = Color(0xFF5E4E3F),
            textFaint = Color(0xFF837261),
            focusRing = Color(0xFF231A12),
            focusFill = Color(0xFFCBBBA5),
            previewAccent = Color(0xFFEA580C),
            accentOverride = Color(0xFFEA580C),
            ambientTint = Color(0xFFF59E0B),
        ),
    ),
    MINT_BREEZE(
        label = "青柠绿",
        subtitle = "清透护眼薄荷白，久看不刺眼",
        palette = TvThemePalette(
            isLight = true,
            ground = Color(0xFFECF9F4),
            surface = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFD6EFE5),
            glassSurface = Color(0xE8F7FFFC),
            glassBorder = Color(0x2B059669),
            text = Color(0xFF0E241E),
            textDim = Color(0xFF3B6358),
            textFaint = Color(0xFF63887D),
            focusRing = Color(0xFF0E241E),
            focusFill = Color(0xFFA3D9C5),
            previewAccent = Color(0xFF059669),
            accentOverride = Color(0xFF059669),
            ambientTint = Color(0xFF10B981),
        ),
    ),
    SAKURA_MIST(
        label = "樱雾粉",
        subtitle = "淡雅樱花象牙白，温柔通透",
        palette = TvThemePalette(
            isLight = true,
            ground = Color(0xFFFAF2F5),
            surface = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFF2E0E7),
            glassSurface = Color(0xEBFFF8FA),
            glassBorder = Color(0x2BE11D48),
            text = Color(0xFF28121B),
            textDim = Color(0xFF6B4253),
            textFaint = Color(0xFF946C7C),
            focusRing = Color(0xFF28121B),
            focusFill = Color(0xFFD8B4C3),
            previewAccent = Color(0xFFE11D48),
            accentOverride = Color(0xFFE11D48),
            ambientTint = Color(0xFFF472B6),
        ),
    ),

    // --- Cinema / Projector Dark Themes (6) ---
    CINEMA_GLOW(
        label = "极光夜",
        subtitle = "深邃极光靛蓝 + 紫蓝氛围光幕",
        palette = TvThemePalette(
            ground = Color(0xFF0E1326),
            surface = Color(0xFF18213D),
            surfaceHigh = Color(0xFF233056),
            glassSurface = Color(0xD4161F38),
            glassBorder = Color(0x3B8B5CF6),
            text = Color(0xFFF6F7FB),
            textDim = Color(0xFFB3BED8),
            textFaint = Color(0xFF7F8DAF),
            focusRing = Color.White,
            focusFill = Color(0xFF435382),
            previewAccent = Color(0xFF8B5CF6),
            accentOverride = Color(0xFF8B5CF6),
            ambientTint = Color(0xFF7C3AED),
        ),
    ),
    OLED_PROJECTOR_BLACK(
        label = "纯黑影",
        subtitle = "极致纯黑底色，暗室看投影零泛白",
        palette = TvThemePalette(
            ground = Color.Black,
            surface = Color(0xFF0E1017),
            surfaceHigh = Color(0xFF171A24),
            glassSurface = Color(0xD90B0C11),
            glassBorder = Color(0x28FFFFFF),
            text = Color(0xFFFFFFFF),
            textDim = Color(0xFFA4AAB8),
            textFaint = Color(0xFF6B7280),
            focusRing = Color.White,
            focusFill = Color(0xFF3A3E4D),
            previewAccent = Color(0xFF38BDF8),
        ),
    ),
    AMBER_GOLD(
        label = "鎏金夜",
        subtitle = "黑金胶片影院风 + 暖琥珀金高亮",
        palette = TvThemePalette(
            ground = Color(0xFF120D08),
            surface = Color(0xFF211810),
            surfaceHigh = Color(0xFF302418),
            glassSurface = Color(0xD4211810),
            glassBorder = Color(0x40F5C451),
            text = Color(0xFFFCF7EE),
            textDim = Color(0xFFD0C0A8),
            textFaint = Color(0xFF94826B),
            focusRing = Color(0xFFFFF5DC),
            focusFill = Color(0xFF574430),
            previewAccent = Color(0xFFE8A838),
            accentOverride = Color(0xFFE8A838),
            ambientTint = Color(0xFFD97706),
        ),
    ),
    AURORA_BLUE(
        label = "深海蓝",
        subtitle = "午夜深蓝底 + 冰川极光蓝（Jellyfin 风）",
        palette = TvThemePalette(
            ground = Color(0xFF081426),
            surface = Color(0xFF11233E),
            surfaceHigh = Color(0xFF1A3359),
            glassSurface = Color(0xCC0F203A),
            glassBorder = Color(0x3B38BDF8),
            text = Color(0xFFF1F7FF),
            textDim = Color(0xFFA5BEDE),
            textFaint = Color(0xFF708CB2),
            focusRing = Color.White,
            focusFill = Color(0xFF365685),
            previewAccent = Color(0xFF38BDF8),
            accentOverride = Color(0xFF38BDF8),
            ambientTint = Color(0xFF0284C7),
        ),
    ),
    NEON_PINK(
        label = "霓虹粉",
        subtitle = "深夜紫黑底 + 活力樱花粉（追番风）",
        palette = TvThemePalette(
            ground = Color(0xFF140B1D),
            surface = Color(0xFF231533),
            surfaceHigh = Color(0xFF331F4A),
            glassSurface = Color(0xCC221431),
            glassBorder = Color(0x40FB7299),
            text = Color(0xFFFDF5F9),
            textDim = Color(0xFFCDB4C8),
            textFaint = Color(0xFF937B8F),
            focusRing = Color.White,
            focusFill = Color(0xFF593D75),
            previewAccent = Color(0xFFFB7299),
            accentOverride = Color(0xFFFB7299),
            ambientTint = Color(0xFFEC4899),
        ),
    ),
    HIGH_CONTRAST(
        label = "高对比",
        subtitle = "强焦框与高对比文字，适配白墙投影",
        palette = TvThemePalette(
            ground = Color.Black,
            surface = Color(0xFF141824),
            surfaceHigh = Color(0xFF22283A),
            glassSurface = Color(0xE6141824),
            glassBorder = Color(0x4DFFFFFF),
            text = Color.White,
            textDim = Color(0xFFD2D8E6),
            textFaint = Color(0xFF9AA3B8),
            focusRing = Color.White,
            focusFill = Color(0xFF474E66),
            previewAccent = Color(0xFF60A5FA),
        ),
    );

    companion object {
        val lightThemes: List<CinemaDisplayProfile> get() = entries.filter { it.palette.isLight }
        val darkThemes: List<CinemaDisplayProfile> get() = entries.filterNot { it.palette.isLight }

        fun fromName(name: String?): CinemaDisplayProfile =
            entries.firstOrNull { it.name == name } ?: CINEMA_GLOW
    }
}

/** Screen overscan / safe-area presets for smart projectors (keystone) and older TVs. */
enum class OverscanPreset(val label: String, val h: Dp, val v: Dp) {
    COMPACT("投影紧凑 (2.5%)", 22.dp, 12.dp),
    STANDARD("标准电视 (4%)", 38.dp, 22.dp),
    GENEROUS("老电视大边距 (7%)", 64.dp, 36.dp),
    EDGE_TO_EDGE("贴边无边距", 12.dp, 8.dp);

    companion object {
        fun fromName(name: String?): OverscanPreset =
            entries.firstOrNull { it.name == name } ?: STANDARD
    }
}

@Immutable
data class TvDisplayPrefs(
    val profile: CinemaDisplayProfile = CinemaDisplayProfile.CINEMA_GLOW,
    /** Auto-switches between [dayProfile] (06:00-18:30) and [nightProfile] (18:30-06:00). */
    val autoDayNight: Boolean = true,
    val dayProfile: CinemaDisplayProfile = CinemaDisplayProfile.PORCELAIN_LIGHT,
    val nightProfile: CinemaDisplayProfile = CinemaDisplayProfile.CINEMA_GLOW,
    val isDaytimeNow: Boolean = isDaytimeHour(),
    val overscan: OverscanPreset = OverscanPreset.STANDARD,
    val showClock: Boolean = true,
    val lowMemoryMode: Boolean = false,
    /** Liquid Glass is always enabled across the TV UI. */
    val liquidGlass: Boolean = true,
    /** Optional user-picked hex accent color (e.g. "#38BDF8"); blank follows theme/platform. */
    val customAccentHex: String = "",
    /** Optional local image path rendered behind the entire TV UI under a frosted glass veil. */
    val bgImagePath: String = "",
    /** Frosted glass veil blur radius in dp (0f..36f). */
    val bgGlassBlurDp: Float = 16f,
    /** Frosted glass veil opacity (0.15f..0.90f) separating background photo from foreground UI. */
    val bgGlassOpacity: Float = 0.60f,
) {
    val effectiveProfile: CinemaDisplayProfile
        get() = if (autoDayNight) {
            if (isDaytimeNow) dayProfile else nightProfile
        } else {
            profile
        }
    val palette: TvThemePalette get() = effectiveProfile.palette
    val isLight: Boolean get() = palette.isLight
    val pureBlack: Boolean get() = effectiveProfile == CinemaDisplayProfile.OLED_PROJECTOR_BLACK
    val highContrast: Boolean get() = effectiveProfile == CinemaDisplayProfile.HIGH_CONTRAST
    val groundColor: Color get() = palette.ground
    val surfaceColor: Color get() = palette.surface
    val surfaceHighColor: Color get() = palette.surfaceHigh
    val glassSurfaceColor: Color get() = palette.glassSurface
    val glassBorderColor: Color get() = palette.glassBorder
    val textColor: Color get() = palette.text
    val dimTextColor: Color get() = palette.textDim
    val faintTextColor: Color get() = palette.textFaint
    val focusRingColor: Color get() = palette.focusRing
    val focusFillColor: Color get() = palette.focusFill
    val focusBorderWidth: Dp get() = if (highContrast) 3.5.dp else TvDims.focusBorder
    val customAccentColor: Color? get() = customAccentHex.takeIf { it.isNotBlank() }?.let(::parseHex)
}

object TvColors {
    val ground = Color(0xFF0B0B0D)
    val surface = Color(0xFF16161B)
    val surfaceHigh = Color(0xFF23232B)
    val glassSurface = Color(0xCC181A24)
    val glassBorder = Color(0x28FFFFFF)
    val text = Color(0xFFF5F5F7)
    val textDim = Color(0xFFA0A0AC)
    val textFaint = Color(0xFF686874)
    val gold = Color(0xFFF5C451)
    val danger = Color(0xFFFF453A)
    val ok = Color(0xFF30D158)

    /**
     * The focused item, told apart from across the room on a dark TV or projector screen (#311):
     * a crisp white ring (high contrast in every mode) and a lifted surface fill well above resting cards.
     */
    val focusRing = Color.White
    val focusFill = Color(0xFF474856)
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

/** Apple TV 10-foot cinema type scale: balanced optical proportions, crisp tracking and hierarchy. */
private val TvType = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.15).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.15.sp),
    labelSmall = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp, letterSpacing = 0.15.sp),
)

@Composable
fun VersaTvTheme(
    accent: Color,
    display: TvDisplayPrefs = TvDisplayPrefs(),
    content: @Composable () -> Unit,
) {
    val effectiveAccent = display.customAccentColor ?: display.palette.accentOverride ?: accent
    val scheme = if (display.isLight) {
        lightColorScheme(
            primary = effectiveAccent,
            onPrimary = Color.White,
            background = display.groundColor,
            onBackground = display.textColor,
            surface = display.surfaceColor,
            onSurface = display.textColor,
            surfaceVariant = display.surfaceHighColor,
            onSurfaceVariant = display.dimTextColor,
            border = display.glassBorderColor,
        )
    } else {
        darkColorScheme(
            primary = effectiveAccent,
            onPrimary = Color.White,
            background = display.groundColor,
            onBackground = display.textColor,
            surface = display.surfaceColor,
            onSurface = display.textColor,
            surfaceVariant = display.surfaceHighColor,
            onSurfaceVariant = display.dimTextColor,
            border = display.glassBorderColor,
        )
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = TvType,
    ) {
        CompositionLocalProvider(
            LocalAccent provides effectiveAccent,
            LocalTvDisplay provides display,
            content = content,
        )
    }
}
