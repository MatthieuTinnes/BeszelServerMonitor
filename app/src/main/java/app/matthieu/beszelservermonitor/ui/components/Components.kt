package app.matthieu.beszelservermonitor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento

/** A rounded Bento tile. [dashed] draws the 2 dp dashed outline used for offline systems. */
@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    background: Color = LocalBento.current.surf,
    radius: Dp = 24.dp,
    dashed: Color? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    var m = modifier.clip(shape).background(background)
    if (dashed != null) {
        m = m.drawBehind {
            val stroke = 2.dp.toPx()
            drawRoundRect(
                color = dashed,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = size.copy(width = size.width - stroke, height = size.height - stroke),
                cornerRadius = CornerRadius(radius.toPx() - stroke / 2),
                style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
            )
        }
    }
    if (onClick != null) m = m.clickable(role = Role.Button, onClick = onClick)
    Column(m.padding(padding), content = content)
}

/** Square 48 dp icon button with a 16 dp radius, as in the design's headers. */
@Composable
fun SquareIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = LocalBento.current.surf,
    tint: Color = LocalBento.current.ink,
) {
    Box(
        modifier
            .size(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun StatusDot(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

private const val META_RULE = "rule"

/**
 * One line of short facts ("Debian 12 | 8 c | up 3 d") set apart by a thin vertical rule. The rule is
 * drawn in the text's own colour, scales with it, and is read as a comma by screen readers.
 */
@Composable
fun MetaText(
    parts: List<String>,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    val rule = InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(1.dp).fillMaxHeight(0.85f).background(color.copy(alpha = 0.45f)))
        }
    }
    Text(
        buildAnnotatedString {
            parts.filter { it.isNotBlank() }.forEachIndexed { i, part ->
                if (i > 0) {
                    // Word joiner: a line that wraps breaks after the rule, never before it.
                    append('\u2060')
                    appendInlineContent(META_RULE, ", ")
                }
                append(part)
            }
        },
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        inlineContent = mapOf(META_RULE to rule),
    )
}

/** Small pill with a number, after the chip or heading it counts. */
@Composable
fun CountBadge(
    count: Int,
    modifier: Modifier = Modifier,
    background: Color = LocalBento.current.track,
    color: Color = LocalBento.current.ink,
) {
    Box(
        modifier
            .widthIn(min = 20.dp)
            .clip(CircleShape)
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(count.toString(), style = BentoType.smallStrong, color = color, maxLines = 1)
    }
}

/** Section heading followed by the number of items under it. */
@Composable
fun CountTitle(text: String, count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, style = BentoType.title(14.sp), color = LocalBento.current.ink, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
        CountBadge(count)
    }
}

/** Horizontal usage bar (Docker memory, filesystems). */
@Composable
fun UsageBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val bento = LocalBento.current
    Box(modifier.height(height).clip(RoundedCornerShape(height / 2)).background(bento.track)) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .background(color),
        )
    }
}

/** Pill chip used for tabs and filters; [count] shows how many items it holds. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, count: Int? = null) {
    val bento = LocalBento.current
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) bento.inv else bento.surf)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(start = 16.dp, end = if (count == null) 16.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Text(text, style = BentoType.label, color = if (selected) bento.invInk else bento.ink, maxLines = 1)
        if (count != null) {
            CountBadge(
                count,
                background = if (selected) bento.invInk.copy(alpha = 0.18f) else bento.track,
                color = if (selected) bento.invInk else bento.ink,
            )
        }
    }
}

/** Chip with a leading icon, for actions that sit next to filter chips (sort, columns). */
@Composable
fun IconChip(icon: ImageVector, text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val bento = LocalBento.current
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(bento.surf)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = bento.ink, modifier = Modifier.size(16.dp))
        Text(text, style = BentoType.label, color = bento.ink, maxLines = 1)
    }
}

/** Sort chip: shows the current key and opens a menu of the others, the current one ticked. */
@Composable
fun <T> SortChip(options: List<Pair<T, String>>, selected: T, label: String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val bento = LocalBento.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconChip(BentoIcons.Sort, label, { open = true })
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = bento.surf,
            shape = RoundedCornerShape(16.dp),
        ) {
            options.forEach { (key, text) ->
                DropdownMenuItem(
                    text = { Text(text, style = if (key == selected) BentoType.label else BentoType.body, color = bento.ink) },
                    onClick = {
                        open = false
                        onSelect(key)
                    },
                    modifier = Modifier.semantics { this.selected = key == selected },
                )
            }
        }
    }
}

/** Scrolling row of chips; [counts] gives, by position, the number shown on each, if any. */
@Composable
fun ChipRow(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    counts: List<Int?> = emptyList(),
) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEachIndexed { i, label -> Chip(label, i == selected, { onSelect(i) }, count = counts.getOrNull(i)) }
    }
}

/** Line chart with optional second series; null values break the line (gaps in data). */
@Composable
fun LineChart(
    series: List<List<Float?>>,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    max: Float? = null,
    gridColor: Color = LocalBento.current.chart.grid,
    description: String = "",
    /** Draw the first series thicker, as the main value of the chart. */
    emphasizeFirst: Boolean = true,
    /** Point marked by a vertical line and a dot on each series. */
    highlight: Int? = null,
    /** Background behind the chart, used to ring the highlight dots. */
    ringColor: Color = LocalBento.current.chart.bg,
    /** Colour of the vertical line at [highlight]. */
    markColor: Color = LocalBento.current.chart.mark,
    /**
     * Called while a finger presses or slides on the chart, with its position as a fraction
     * of the width (0 = left edge). The chart then keeps the gesture to itself.
     */
    onScrub: ((Float) -> Unit)? = null,
) {
    val scrub by rememberUpdatedState(onScrub)
    val touch = if (onScrub == null) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            scrub?.invoke(down.position.x / size.width)
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                if (change.positionChanged()) scrub?.invoke(change.position.x / size.width)
                change.consume()
            }
        }
    }
    Canvas(modifier.then(touch).semantics { contentDescription = description }) {
        val top = series.flatten().filterNotNull().maxOrNull() ?: 0f
        val yMax = (max ?: (top * 1.15f)).coerceAtLeast(1e-6f)
        fun x(i: Int, count: Int) = if (count < 2) size.width / 2 else size.width * i / (count - 1)
        fun y(v: Float) = size.height - (v / yMax).coerceIn(0f, 1f) * (size.height - 2.dp.toPx()) - 1.dp.toPx()
        for (i in 1..3) {
            val y = size.height * i / 4f
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        series.forEachIndexed { index, points ->
            if (points.size < 2) return@forEachIndexed
            val path = Path()
            var drawing = false
            points.forEachIndexed { i, v ->
                if (v == null) {
                    drawing = false
                } else {
                    if (drawing) path.lineTo(x(i, points.size), y(v)) else path.moveTo(x(i, points.size), y(v))
                    drawing = true
                }
            }
            drawPath(
                path,
                colors.getOrElse(index) { colors.last() },
                style = Stroke(
                    width = (if (index == 0 && emphasizeFirst) 2.2f else if (emphasizeFirst) 1.6f else 2f).dp.toPx(),
                    join = StrokeJoin.Round,
                    cap = StrokeCap.Round,
                ),
            )
        }
        if (highlight != null) {
            val count = series.maxOfOrNull { it.size } ?: 0
            if (highlight in 0 until count) {
                val hx = x(highlight, count)
                drawLine(markColor, Offset(hx, 0f), Offset(hx, size.height), strokeWidth = 1.dp.toPx())
                series.forEachIndexed { index, points ->
                    val v = points.getOrNull(highlight) ?: return@forEachIndexed
                    drawCircle(ringColor, radius = 6.dp.toPx(), center = Offset(hx, y(v)))
                    drawCircle(colors.getOrElse(index) { colors.last() }, radius = 4.dp.toPx(), center = Offset(hx, y(v)))
                }
            }
        }
    }
}

/** Small decorative trend line with a light fill under it, for tiles; breaks at null points. */
@Composable
fun Sparkline(points: List<Float?>, color: Color, modifier: Modifier = Modifier, max: Float? = null, fillAlpha: Float = 0.12f) {
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val top = (max ?: (points.filterNotNull().maxOrNull() ?: 0f) * 1.15f).coerceAtLeast(1e-6f)
        val pad = 1.5.dp.toPx()
        fun x(i: Int) = size.width * i / (points.size - 1)
        fun y(v: Float) = size.height - (v / top).coerceIn(0f, 1f) * (size.height - 2 * pad) - pad
        // One closed area and one stroke per run of points between gaps.
        var start = -1
        fun flush(end: Int) {
            if (start < 0) return
            val line = Path()
            val area = Path()
            area.moveTo(x(start), size.height)
            for (i in start..end) {
                val v = points[i] ?: continue
                if (i == start) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v))
                area.lineTo(x(i), y(v))
            }
            area.lineTo(x(end), size.height)
            area.close()
            drawPath(area, color.copy(alpha = fillAlpha))
            drawPath(line, color, style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
            start = -1
        }
        points.forEachIndexed { i, v ->
            if (v == null) flush(i - 1) else if (start < 0) start = i
        }
        flush(points.lastIndex)
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier, color: Color = LocalBento.current.ink) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = color, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
    }
}

/** Error card with a retry action. */
@Composable
fun ErrorCard(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val bento = LocalBento.current
    BentoCard(modifier.fillMaxWidth(), background = bento.hot, onClick = onRetry) {
        Text(stringResource(R.string.error_title), style = BentoType.title(), color = bento.hotFg)
        Spacer(Modifier.height(4.dp))
        Text(message, style = BentoType.small, color = bento.hotFg)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.action_retry), style = BentoType.label, color = bento.ink)
    }
}

@Composable
fun EmptyCard(text: String, modifier: Modifier = Modifier) {
    val bento = LocalBento.current
    BentoCard(modifier.fillMaxWidth()) {
        Text(text, style = BentoType.small, color = bento.mute)
    }
}

/** Header of a top-level screen: big title, subtitle, optional trailing button. */
@Composable
fun ScreenTitle(title: String, subtitle: List<String> = emptyList(), modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    val bento = LocalBento.current
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 26.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (subtitle.isNotEmpty()) {
                MetaText(subtitle, style = BentoType.small, color = bento.mute, maxLines = 1)
            }
            Text(title, style = BentoType.display(30.sp), color = bento.ink)
        }
        trailing?.invoke()
    }
}

/** Header of a sub-screen: back button, title and subtitle, optional trailing button. */
@Composable
fun DetailHeader(
    title: String,
    subtitle: List<String>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    val bento = LocalBento.current
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SquareIconButton(BentoIcons.Back, stringResource(R.string.action_back), onBack)
        Column(Modifier.weight(1f)) {
            Text(title, style = BentoType.display(22.sp), color = bento.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) {
                MetaText(subtitle, style = BentoType.small, color = bento.mute, maxLines = 2)
            }
        }
        trailing?.invoke()
    }
}

/** Bottom sheet showing logs or JSON in a monospace, selectable, scrollable block. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextSheet(title: String, text: String?, loading: Boolean, error: String?, onDismiss: () -> Unit) {
    val bento = LocalBento.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = bento.surf,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()) {
            Text(title, style = BentoType.title(17.sp), color = bento.ink)
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(480.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(bento.hero)
                    .border(1.dp, bento.heroLine, RoundedCornerShape(16.dp)),
            ) {
                when {
                    loading -> Loading(color = bento.heroInk)
                    error != null -> Text(error, style = BentoType.small, color = bento.hotFg, modifier = Modifier.padding(12.dp))
                    text.isNullOrBlank() -> Text(stringResource(R.string.logs_empty), style = BentoType.small, color = bento.heroMute, modifier = Modifier.padding(12.dp))
                    else -> SelectionContainer {
                        Text(
                            text,
                            style = BentoType.mono,
                            color = bento.heroInk,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState(Int.MAX_VALUE))
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Rounded search field of the list screens, with a clear button once something is typed. */
@Composable
fun SearchField(
    query: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val bento = LocalBento.current
    Row(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bento.surf)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(BentoIcons.Search, contentDescription = null, tint = bento.mute, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(placeholder, style = BentoType.body, color = bento.mute)
            BasicTextField(
                query,
                onChange,
                singleLine = true,
                textStyle = BentoType.body.copy(color = bento.ink),
                cursorBrush = SolidColor(bento.ink),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                BentoIcons.Close,
                contentDescription = stringResource(R.string.action_clear),
                tint = bento.mute,
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).clickable { onChange("") }.padding(7.dp),
            )
        }
    }
}

@Composable
fun Gap(size: Dp) = Spacer(Modifier.size(size))

@Composable
fun HGap(size: Dp) = Spacer(Modifier.width(size))

