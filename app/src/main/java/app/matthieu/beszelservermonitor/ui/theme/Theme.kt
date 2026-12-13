package app.matthieu.beszelservermonitor.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.matthieu.beszelservermonitor.data.local.Accent
import app.matthieu.beszelservermonitor.data.local.ThemeMode

/** Colour tokens of design C "Bento", light and dark, taken from the canvas. */
@Immutable
data class BentoColors(
    val isDark: Boolean,
    val bg: Color,
    val surf: Color,
    val ink: Color,
    val mute: Color,
    val track: Color,
    /** Highlighted cards (fleet summary, hub, login intro): white in light, raised in dark. */
    val hero: Color,
    /** Text on [hero]. */
    val heroInk: Color,
    val heroLine: Color,
    val heroMute: Color,
    /** Selected chips and primary buttons: the accent in light, near-white in dark. */
    val inv: Color,
    val invInk: Color,
    val nav: Color,
    val navLine: Color,
    val navMute: Color,
    val calm: Color,
    val calmFg: Color,
    val warm: Color,
    val warmFg: Color,
    val warmStroke: Color,
    val hot: Color,
    val hotFg: Color,
    val hotLine: Color,
    val accent: Color,
    /** Focused fields and the selected accent swatch: the deepened accent in light, ink in dark. */
    val focus: Color,
    /** Text on an accent background. */
    val onAccent: Color = Color(0xFF101418),
    /** Status colours of the health bar. */
    val ok: Color = Color(0xFF5BC88A),
    val warn: Color = Color(0xFFF2B04C),
    val down: Color = Color(0xFFF26B5B),
    val idle: Color = Color(0xFF8B93A1),
    /** Chart panels: white in the light theme, the hero surface in the dark one. */
    val chart: ChartColors,
)

/** Colours of chart panels, which follow the theme. */
@Immutable
data class ChartColors(
    val bg: Color,
    val line: Color,
    val grid: Color,
    val ink: Color,
    val mute: Color,
    /** Selected range and outlined buttons. */
    val chip: Color,
    /** The accent, darkened on light panels so even the lime and sky accents stay visible. */
    val accent: Color,
    /** Second and third lines of fixed (non-pickable) charts. */
    val second: Color,
    val third: Color,
    /** The vertical line marking the point read by sliding on a chart. */
    val mark: Color,
)

/**
 * A deeper step of [accent] that keeps at least 3:1 on white: the accents are pale, made
 * for dark surfaces (lime or sky lines would vanish on a white chart).
 */
private fun onLightAccent(accent: Color): Color = when (accent) {
    Color(Accent.ORANGE.argb) -> Color(0xFFE2551A)
    Color(Accent.SKY.argb) -> Color(0xFF0284C7)
    Color(Accent.LIME.argb) -> Color(0xFF4D7C0F)
    Color(Accent.PINK.argb) -> Color(0xFFDB2777)
    else -> lerp(accent, Color.Black, 0.35f)
}

fun lightBento(accent: Color) = BentoColors(
    isDark = false,
    bg = Color(0xFFECEDEF), surf = Color(0xFFFFFFFF), ink = Color(0xFF101418), mute = Color(0xFF4B5260),
    track = Color(0xFFECEDEF), hero = Color(0xFFFFFFFF), heroInk = Color(0xFF101418), heroLine = Color(0xFFDADDE2),
    heroMute = Color(0xFF4B5260), inv = accent, invInk = Color(0xFF101418), nav = Color(0xFFFFFFFF),
    navLine = Color(0xFFDADDE2), navMute = Color(0xFF4B5260), calm = Color(0xFFCDEBD8), calmFg = Color(0xFF14532D), warm = Color(0xFFFFE2B8),
    warmFg = Color(0xFF5A3200), warmStroke = Color(0xFFB45309), hot = Color(0xFFFFE4DF), hotFg = Color(0xFF9A2A1C),
    hotLine = Color(0xFFE5806F), accent = accent, focus = onLightAccent(accent),
    chart = ChartColors(
        bg = Color(0xFFFFFFFF), line = Color(0xFFDADDE2), grid = Color(0xFFECEDEF),
        ink = Color(0xFF101418), mute = Color(0xFF4B5260), chip = Color(0xFFECEDEF),
        accent = onLightAccent(accent), second = Color(0xFF0369A1), third = Color(0xFF6B7280),
        mark = Color(0xFF101418).copy(alpha = 0.45f),
    ),
)

fun darkBento(accent: Color) = BentoColors(
    isDark = true,
    bg = Color(0xFF0C0E12), surf = Color(0xFF171A20), ink = Color(0xFFF1F2F4), mute = Color(0xFFA3AAB6),
    track = Color(0xFF262B33), hero = Color(0xFF1A1E25), heroInk = Color(0xFFFFFFFF), heroLine = Color(0xFF2B313B), heroMute = Color(0xFFAEB5C1),
    inv = Color(0xFFF1F2F4), invInk = Color(0xFF0C0E12), nav = Color(0xFF1A1E25), navLine = Color(0xFF2B313B),
    navMute = Color(0xFFAEB5C1), calm = Color(0xFF14301F), calmFg = Color(0xFF86EFAC), warm = Color(0xFF3A2A0E),
    warmFg = Color(0xFFFCD34D), warmStroke = Color(0xFFFBBF24), hot = Color(0xFF3B1A16), hotFg = Color(0xFFFCA5A5),
    hotLine = Color(0xFF9A3B30), accent = accent, focus = Color(0xFFF1F2F4),
    chart = ChartColors(
        bg = Color(0xFF1A1E25), line = Color(0xFF2B313B), grid = Color(0xFF2B313B),
        ink = Color(0xFFFFFFFF), mute = Color(0xFFAEB5C1), chip = Color(0xFF2B313B),
        accent = accent, second = Color(0xFF7DD3FC), third = Color(0xFFC4CAD4),
        mark = Color.White.copy(alpha = 0.55f),
    ),
)

val LocalBento = staticCompositionLocalOf { lightBento(Color(Accent.ORANGE.argb)) }

/**
 * Typography. The canvas uses Space Grotesk for figures and titles and Inter for text;
 * the MVP uses the system sans-serif with the same weights and tight tracking.
 */
object BentoType {
    private val display = FontFamily.SansSerif

    fun display(size: TextUnit, weight: FontWeight = FontWeight.Bold) = TextStyle(
        fontFamily = display,
        fontWeight = weight,
        fontSize = size,
        lineHeight = size * 1.1f,
        letterSpacing = (-0.03).em,
    )

    fun title(size: TextUnit = 15.sp) = TextStyle(
        fontFamily = display,
        fontWeight = FontWeight.SemiBold,
        fontSize = size,
        letterSpacing = (-0.01).em,
    )

    val body = TextStyle(fontSize = 14.sp)
    val small = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    val smallStrong = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    val label = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
fun BentoTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    accent: Accent = Accent.ORANGE,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val accentColor = Color(accent.argb)
    val bento = if (dark) darkBento(accentColor) else lightBento(accentColor)
    val scheme = if (dark) {
        darkColorScheme(
            primary = accentColor, onPrimary = bento.onAccent, background = bento.bg, onBackground = bento.ink,
            surface = bento.surf, onSurface = bento.ink, surfaceVariant = bento.hero, onSurfaceVariant = bento.mute,
            surfaceContainerLow = bento.surf, surfaceContainer = bento.surf, surfaceContainerHigh = bento.hero,
            outline = bento.heroLine, error = bento.hotFg, errorContainer = bento.hot,
        )
    } else {
        lightColorScheme(
            primary = bento.focus, onPrimary = Color.White, background = bento.bg, onBackground = bento.ink,
            surface = bento.surf, onSurface = bento.ink, surfaceVariant = bento.bg, onSurfaceVariant = bento.mute,
            surfaceContainerLow = bento.surf, surfaceContainer = bento.surf, surfaceContainerHigh = bento.surf,
            outline = Color(0xFFD3D6DB), error = bento.hotFg, errorContainer = bento.hot,
        )
    }
    CompositionLocalProvider(LocalBento provides bento) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
