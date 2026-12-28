package app.matthieu.beszelservermonitor.storescreenshots

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.matthieu.beszelservermonitor.data.local.Accent
import app.matthieu.beszelservermonitor.data.local.ThemeMode
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.theme.BentoTheme
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import java.util.Locale

/** Colours of the launcher icon (navy background, orange-to-coral towers) and of the app's light theme. */
object StorePalette {
    val Navy = Color(0xFF1E2330)
    val NavyRule = Color(0xFF343B4D)
    val OnNavy = Color(0xFFF1F2F4)
    val OnNavyMuted = Color(0xFFAEB5C1)
    val Orange = Color(0xFFFF8A4C)
    val Coral = Color(0xFFF2545B)
    val Light = Color(0xFFECEDEF)
    val Ink = Color(0xFF101418)
    val Muted = Color(0xFF4B5260)
    val DeepOrange = Color(0xFFD9480F)
    val Bezel = Color(0xFF0C0E12)
}

data class StoreFonts(val sans: FontFamily, val mono: FontFamily)

enum class Backdrop(
    val background: Color,
    val text: Color,
    val muted: Color,
    val eyebrow: Color,
    val accent: Color,
    val pulse: Color,
) {
    NAVY(
        StorePalette.Navy, StorePalette.OnNavy, StorePalette.OnNavyMuted,
        StorePalette.Orange, StorePalette.Orange, StorePalette.Coral.copy(alpha = 0.16f),
    ),
    LIGHT(
        StorePalette.Light, StorePalette.Ink, StorePalette.Muted,
        StorePalette.DeepOrange, StorePalette.DeepOrange, StorePalette.DeepOrange.copy(alpha = 0.10f),
    ),
}

/**
 * A device the real screens are rendered in. [screenWidthDp] x [screenHeightDp] is the logical
 * size the app lays itself out at; the device is then drawn at whatever width the frame gives it.
 */
enum class DeviceKind(
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val bezelDp: Int,
    val outerRadiusDp: Int,
    val innerRadiusDp: Int,
    val punchHole: Boolean,
) {
    PHONE(360, 800, 12, 56, 46, punchHole = true),
    TABLET(600, 960, 18, 40, 24, punchHole = false),
}

/** How one device shows the app: theme and accent of the screen. */
data class ScreenLook(val dark: Boolean, val accent: Accent = Accent.ORANGE)

/** Frame size unit: 1/360 of the canvas width, so the layout scales with the canvas. */
@JvmInline
value class Unit360(val dpPerUnit: Float) {
    operator fun invoke(units: Number): Dp = (units.toFloat() * dpPerUnit).dp
    fun sp(units: Number): TextUnit = (units.toFloat() * dpPerUnit).sp
}

/** Vertical rhythm of a feature frame's text block, in [Unit360]. */
private enum class HeaderMetrics(val top: Float, val gap: Float, val headlineSize: Float, val subtitleSize: Float) {
    REGULAR(top = 50f, gap = 16f, headlineSize = 33f, subtitleSize = 15f),
    COMPACT(top = 34f, gap = 12f, headlineSize = 28f, subtitleSize = 13.5f),
}

/** One device of a frame: its horizontal position and width in [Unit360], its top in units. */
data class DeviceSlot(val x: Float, val top: Float, val width: Float)

@Composable
fun FeatureFrame(
    copy: FeatureCopy,
    backdrop: Backdrop,
    fonts: StoreFonts,
    device: DeviceKind,
    slots: List<DeviceSlot>,
    screens: List<@Composable () -> Unit>,
    looks: List<ScreenLook>,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(backdrop.background)
            .clipToBounds(),
    ) {
        val u = Unit360(maxWidth.value / 360f)
        // Tablet canvases are shorter (1.6:1 instead of 2:1) and the whole tablet must fit below
        // the text, so the header is tightened there.
        val header = if (device == DeviceKind.TABLET) HeaderMetrics.COMPACT else HeaderMetrics.REGULAR
        Column(modifier = Modifier.padding(start = u(30), end = u(26), top = u(header.top))) {
            Eyebrow(copy.eyebrow, backdrop.eyebrow, fonts, u)
            Spacer(Modifier.height(u(header.gap)))
            HeadlineText(
                headline = copy.headline,
                color = backdrop.text,
                accent = backdrop.accent,
                fonts = fonts,
                fontSize = u.sp(header.headlineSize),
                lineHeight = u.sp(header.headlineSize + 3),
            )
            Spacer(Modifier.height(u(header.gap)))
            Text(
                text = copy.subtitle,
                color = backdrop.muted,
                style = TextStyle(
                    fontFamily = fonts.sans,
                    fontSize = u.sp(header.subtitleSize),
                    lineHeight = u.sp(header.subtitleSize * 1.4f),
                ),
            )
        }
        // Later slots are drawn first so the first device overlaps the second.
        slots.indices.reversed().forEach { index ->
            val slot = slots[index]
            DeviceFrame(
                kind = device,
                look = looks[index],
                modifier = Modifier
                    .offset(x = u(slot.x), y = u(slot.top))
                    .width(u(slot.width))
                    .wrapContentHeight(align = Alignment.Top, unbounded = true),
                content = screens[index],
            )
        }
    }
}

@Composable
fun ClosingFrame(copy: ClosingCopy, fonts: StoreFonts, icon: ImageBitmap) {
    val backdrop = Backdrop.NAVY
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(backdrop.background)
            .clipToBounds(),
    ) {
        val u = Unit360(maxWidth.value / 360f)
        PulseLine(centerY = 0.94f, amplitude = 0.04f, color = backdrop.pulse)
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = u(36)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = Modifier
                    .size(u(104))
                    .shadow(u(18), RoundedCornerShape(u(26)))
                    .clip(RoundedCornerShape(u(26))),
            )
            Spacer(Modifier.height(u(30)))
            HeadlineText(
                headline = copy.headline,
                color = backdrop.text,
                accent = backdrop.accent,
                fonts = fonts,
                fontSize = u.sp(38),
                lineHeight = u.sp(42),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(u(36)))
            Column(modifier = Modifier.fillMaxWidth()) {
                copy.facts.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .topRule(color = StorePalette.NavyRule, width = u(1)),
                    ) {
                        row.forEach { fact ->
                            Column(modifier = Modifier.weight(1f).padding(vertical = u(18)).padding(end = u(8))) {
                                Text(
                                    text = fact.value,
                                    color = backdrop.text,
                                    style = TextStyle(fontFamily = fonts.sans, fontWeight = FontWeight.SemiBold, fontSize = u.sp(38), lineHeight = u.sp(42), letterSpacing = (-0.02).em),
                                )
                                Spacer(Modifier.height(u(4)))
                                Text(
                                    text = fact.label,
                                    color = backdrop.muted,
                                    style = TextStyle(fontFamily = fonts.sans, fontSize = u.sp(13), lineHeight = u.sp(18)),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(u(34)))
            MetaText(
                parts = copy.footer.map { it.uppercase(Locale.ROOT) },
                color = backdrop.eyebrow,
                style = TextStyle(fontFamily = fonts.mono, fontSize = u.sp(11), letterSpacing = 0.08.em, textAlign = TextAlign.Center),
            )
        }
    }
}

/**
 * The Play Store feature graphic (1024 x 500). Laid out in dp on a 512 x 250 dp canvas rendered
 * at 2x.
 */
@Composable
fun BannerFrame(
    copy: BannerCopy,
    appName: String,
    fonts: StoreFonts,
    icon: ImageBitmap,
    screens: List<@Composable () -> Unit>,
    looks: List<ScreenLook>,
) {
    val backdrop = Backdrop.NAVY
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backdrop.background)
            .clipToBounds(),
    ) {
        Column(modifier = Modifier.padding(start = 34.dp, top = 40.dp).width(276.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = appName,
                    color = backdrop.text,
                    style = TextStyle(fontFamily = fonts.sans, fontWeight = FontWeight.SemiBold, fontSize = 19.sp),
                )
            }
            Spacer(Modifier.height(20.dp))
            HeadlineText(
                headline = copy.headline,
                color = backdrop.text,
                accent = backdrop.accent,
                fonts = fonts,
                fontSize = 31.sp,
                lineHeight = 35.sp,
            )
            Spacer(Modifier.height(16.dp))
            MetaText(
                parts = copy.tagline.map { it.uppercase(Locale.ROOT) },
                color = backdrop.eyebrow,
                style = TextStyle(fontFamily = fonts.mono, fontSize = 10.sp, letterSpacing = 0.08.em),
            )
        }
        val slots = listOf(DeviceSlot(x = 322f, top = 30f, width = 104f), DeviceSlot(x = 398f, top = 62f, width = 104f))
        slots.indices.reversed().forEach { index ->
            val slot = slots[index]
            DeviceFrame(
                kind = DeviceKind.PHONE,
                look = looks[index],
                modifier = Modifier
                    .offset(x = slot.x.dp, y = slot.top.dp)
                    .width(slot.width.dp)
                    .wrapContentHeight(align = Alignment.Top, unbounded = true),
                content = screens[index],
            )
        }
    }
}

@Composable
private fun Eyebrow(parts: List<String>, color: Color, fonts: StoreFonts, u: Unit360) {
    MetaText(
        parts = parts.map { it.uppercase(Locale.ROOT) },
        color = color,
        style = TextStyle(
            fontFamily = fonts.mono,
            fontWeight = FontWeight.Medium,
            fontSize = u.sp(12.5),
            letterSpacing = 0.08.em,
        ),
    )
}

@Composable
private fun HeadlineText(
    headline: Headline,
    color: Color,
    accent: Color,
    fonts: StoreFonts,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    textAlign: TextAlign = TextAlign.Start,
) {
    Text(
        text = headline.annotated(accent),
        color = color,
        style = TextStyle(
            fontFamily = fonts.sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize,
            lineHeight = lineHeight,
            letterSpacing = (-0.025).em,
            textAlign = textAlign,
        ),
    )
}

private fun Headline.annotated(accentColor: Color): AnnotatedString = buildAnnotatedString {
    append(plain)
    withStyle(SpanStyle(color = accentColor)) { append(accent) }
}

private fun Modifier.topRule(color: Color, width: Dp): Modifier = drawBehind {
    drawRect(color = color, size = Size(size.width, width.toPx()))
}

/**
 * A heartbeat stretched across the canvas as a faint monitoring trace:
 * flat, one sharp beat, flat again. [centerY] is a fraction of the height, [amplitude] of the width.
 */
@Composable
private fun PulseLine(centerY: Float, amplitude: Float, color: Color) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val y = size.height * centerY
        val a = w * amplitude
        val path = Path().apply {
            moveTo(-10f, y)
            lineTo(w * 0.30f, y)
            lineTo(w * 0.36f, y - a * 0.6f)
            lineTo(w * 0.43f, y + a * 1.5f)
            lineTo(w * 0.52f, y - a * 2.4f)
            lineTo(w * 0.59f, y + a * 0.9f)
            lineTo(w * 0.64f, y)
            lineTo(w + 10f, y)
        }
        drawPath(
            path,
            brush = Brush.horizontalGradient(listOf(color, color.copy(alpha = color.alpha * 1.6f), color)),
            style = Stroke(width = w / 360f * 3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * A plain Android device drawn around a real app screen. The screen is laid out at the device's
 * logical size and rendered at a reduced density rather than scaled as a bitmap, so text and
 * strokes stay sharp at any frame size.
 */
@Composable
fun DeviceFrame(
    kind: DeviceKind,
    look: ScreenLook,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        // Bezel and radii are expressed in the device's own logical dp, so they scale with it.
        val totalWidthDp = kind.screenWidthDp + 2 * kind.bezelDp
        val scale = maxWidth.value / totalWidthDp
        val deviceDensity = Density(density.density * scale, fontScale = 1f)
        CompositionLocalProvider(LocalDensity provides deviceDensity) {
            val outer = RoundedCornerShape(kind.outerRadiusDp.dp)
            val inner = RoundedCornerShape(kind.innerRadiusDp.dp)
            Box(
                modifier = Modifier
                    .shadow(elevation = 60.dp, shape = outer, spotColor = Color.Black, ambientColor = Color.Black)
                    .background(StorePalette.Bezel, outer)
                    .border(3.dp, Color(0xFF2B313B), outer)
                    .padding(kind.bezelDp.dp),
            ) {
                Box(
                    modifier = Modifier
                        .requiredSize(kind.screenWidthDp.dp, kind.screenHeightDp.dp)
                        .clip(inner),
                ) {
                    BentoTheme(if (look.dark) ThemeMode.DARK else ThemeMode.LIGHT, look.accent) {
                        val bento = LocalBento.current
                        Column(Modifier.fillMaxSize().background(bento.bg)) {
                            FakeStatusBar(punchHole = kind.punchHole, color = bento.ink)
                            Box(modifier = Modifier.weight(1f)) { content() }
                        }
                    }
                }
            }
        }
    }
}

/** A neutral status bar: fixed 12:00, full signal and battery, no notification icons. */
@Composable
private fun FakeStatusBar(punchHole: Boolean, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .padding(horizontal = 24.dp),
    ) {
        Text(
            text = "12:00",
            color = color,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        if (punchHole) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(14.dp)
                    .background(Color.Black, CircleShape),
            )
        }
        Canvas(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(width = 52.dp, height = 14.dp),
        ) {
            val unit = size.height / 14f
            // Signal: four rising bars.
            for (i in 0 until 4) {
                val barHeight = (5 + i * 3) * unit
                drawRoundRect(
                    color = color,
                    topLeft = Offset(i * 4.5f * unit, size.height - barHeight),
                    size = Size(3f * unit, barHeight),
                    cornerRadius = CornerRadius(unit),
                )
            }
            // Battery: outline, full fill and terminal nub.
            val left = 26f * unit
            val bodyWidth = 22f * unit
            val top = 2f * unit
            val bodyHeight = 11f * unit
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(bodyWidth, bodyHeight),
                cornerRadius = CornerRadius(3f * unit),
                style = Stroke(width = 1.4f * unit),
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(left + 2f * unit, top + 2f * unit),
                size = Size(bodyWidth - 4f * unit, bodyHeight - 4f * unit),
                cornerRadius = CornerRadius(1.5f * unit),
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(left + bodyWidth + 1f * unit, top + 3.5f * unit),
                size = Size(2f * unit, 4f * unit),
                cornerRadius = CornerRadius(unit),
            )
        }
    }
}
