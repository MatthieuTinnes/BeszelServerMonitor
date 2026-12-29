package app.matthieu.beszelservermonitor.ui.screens.system

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.components.LineChart
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import java.time.Instant

/**
 * Categorical palette for entity lines (sensors, containers, cards, disks), in a fixed
 * order whose neighbours stay apart under colour blindness: mid steps on the dark chart
 * panel, darker steps of the same hues on the light one so every line keeps 3:1.
 */
private val DarkSeriesPalette = listOf(
    Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05),
    Color(0xFFE24D8B), Color(0xFF0AAC23), Color(0xFF9887EF), Color(0xFFEB6263),
)
private val LightSeriesPalette = listOf(
    Color(0xFF1D6FD1), Color(0xFFC4510F), Color(0xFF00806A), Color(0xFF9A6700),
    Color(0xFFC2366F), Color(0xFF087F1B), Color(0xFF6E5BD6), Color(0xFFC93A3C),
)

@Composable
private fun seriesPalette(): List<Color> = if (LocalBento.current.isDark) DarkSeriesPalette else LightSeriesPalette

/**
 * Slot in the series palette of each kind of chart: its tile's sparkline, outline and dot,
 * and its main line on top, share it, so a metric is known by its colour. Related charts
 * share a hue: memory and swap, disks, I/O, containers.
 */
fun metricSlot(kind: ChartKind): Int = when (kind) {
    ChartKind.CPU, ChartKind.GPU, ChartKind.GUEST_CPU -> 0 // blue
    ChartKind.DISK_IO, ChartKind.EXTRA_DISK_IO, ChartKind.SWAP_IO, ChartKind.GUEST_DISK_IO, ChartKind.GPU_POWER -> 1 // orange
    ChartKind.NETWORK, ChartKind.NETWORK_ERRORS, ChartKind.TCP, ChartKind.GUEST_NETWORK -> 2 // teal
    ChartKind.DISK, ChartKind.EXTRA_DISK, ChartKind.INODES, ChartKind.EXTRA_INODES -> 3 // amber
    ChartKind.DOCKER_CPU, ChartKind.DOCKER_MEMORY, ChartKind.DOCKER_NETWORK, ChartKind.DOCKER_DISK_IO -> 4 // pink
    ChartKind.LOAD, ChartKind.BATTERY -> 5 // green
    ChartKind.MEMORY, ChartKind.SWAP, ChartKind.GPU_VRAM, ChartKind.GUEST_MEMORY -> 6 // violet
    ChartKind.TEMPERATURE -> 7 // red
}

/** The colour of [kind], in the step that suits the current theme. */
@Composable
fun metricColor(kind: ChartKind): Color = seriesPalette()[metricSlot(kind)]

private data class ShownLine(val line: ChartLine, val color: Color)

/** Lines drawn for [chart] with their colours; [picks] maps a shown line to its palette slot. */
@Composable
private fun shownLines(chart: ChartData, picks: Map<String, Int>?): List<ShownLine> {
    val bento = LocalBento.current
    if (!chart.pickable) {
        // The main line in the metric's colour, the others in neutral tones that stay apart from it.
        val fixed = listOf(metricColor(chart.kind), bento.chart.third, bento.chart.second)
        return chart.lines.mapIndexed { i, l -> ShownLine(l, fixed.getOrElse(i) { fixed.last() }) }
    }
    val slots = picks ?: ChartPicks.default(chart)
    val palette = seriesPalette()
    return chart.lines.mapNotNull { l -> slots[l.label]?.let { ShownLine(l, palette[it]) } }
}

@Composable
fun chartTitle(chart: ChartData): String = when (chart.kind) {
    ChartKind.CPU -> stringResource(R.string.chart_cpu)
    ChartKind.MEMORY, ChartKind.GUEST_MEMORY -> stringResource(R.string.chart_memory)
    ChartKind.SWAP -> stringResource(R.string.chart_swap)
    ChartKind.SWAP_IO -> stringResource(R.string.chart_swap_io)
    ChartKind.DISK -> stringResource(R.string.chart_disk)
    ChartKind.INODES -> stringResource(R.string.chart_inodes)
    ChartKind.DISK_IO, ChartKind.GUEST_DISK_IO -> stringResource(R.string.chart_disk_io)
    ChartKind.NETWORK, ChartKind.GUEST_NETWORK -> stringResource(R.string.chart_network)
    ChartKind.NETWORK_ERRORS -> stringResource(R.string.chart_network_errors)
    ChartKind.TCP -> stringResource(R.string.chart_tcp)
    ChartKind.DOCKER_CPU -> stringResource(R.string.chart_docker_cpu)
    ChartKind.DOCKER_MEMORY -> stringResource(R.string.chart_docker_memory)
    ChartKind.DOCKER_NETWORK -> stringResource(R.string.chart_docker_network)
    ChartKind.DOCKER_DISK_IO -> stringResource(R.string.chart_docker_disk_io)
    ChartKind.LOAD -> stringResource(R.string.chart_load)
    ChartKind.TEMPERATURE -> stringResource(R.string.chart_temperature)
    ChartKind.GPU -> stringResource(R.string.chart_gpu)
    ChartKind.GPU_POWER -> stringResource(R.string.chart_gpu_power)
    ChartKind.GPU_VRAM -> stringResource(R.string.chart_gpu_vram, chart.name)
    ChartKind.EXTRA_DISK -> stringResource(R.string.chart_extra_disks)
    ChartKind.EXTRA_INODES -> stringResource(R.string.chart_extra_inodes)
    ChartKind.EXTRA_DISK_IO -> stringResource(R.string.chart_extra_disk_io, chart.name)
    ChartKind.BATTERY -> stringResource(R.string.chart_battery)
    ChartKind.GUEST_CPU -> stringResource(R.string.chart_guest_cpu)
}

@Composable
private fun lineName(line: ChartLine): String = line.labelRes?.let { stringResource(it) } ?: line.label

/** The chart shown above the tiles; a tap opens [ChartSheet]. */
@Composable
fun ChartPage(chart: ChartData, picks: Map<String, Int>?, chartHeight: Dp = 84.dp, onOpen: () -> Unit) {
    val bento = LocalBento.current
    val shown = shownLines(chart, picks)
    val title = chartTitle(chart)
    val headline = chart.headline(shown.map { it.line })
    val count = if (chart.pickable && shown.size < chart.lines.size) stringResource(R.string.chart_shown, shown.size, chart.lines.size) else null
    Column(
        Modifier
            .fillMaxSize()
            .clickable(onClickLabel = stringResource(R.string.chart_open_a11y), onClick = onOpen)
            .padding(horizontal = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = BentoType.title(), color = bento.chart.ink, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (count != null) Text("  $count", style = BentoType.small, color = bento.chart.mute, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Text(headline, style = BentoType.display(22.sp), color = metricColor(chart.kind), maxLines = 1)
        }
        Spacer(Modifier.height(8.dp))
        LineChart(
            series = shown.map { it.line.points },
            colors = shown.map { it.color }.ifEmpty { listOf(metricColor(chart.kind)) },
            max = chart.max,
            modifier = Modifier.fillMaxWidth().height(chartHeight),
            gridColor = bento.chart.grid,
            description = "$title $headline",
            emphasizeFirst = !chart.pickable,
        )
    }
}

/** Bigger chart with a legend; on pickable charts the legend shows and hides lines. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChartSheet(
    chart: ChartData,
    picks: Map<String, Int>?,
    range: ChartRange,
    peaks: Boolean,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val bento = LocalBento.current
    val shown = shownLines(chart, picks)
    val slots = if (chart.pickable) picks ?: ChartPicks.default(chart) else null
    val top = chart.max ?: ((shown.flatMap { it.line.points }.filterNotNull().maxOrNull() ?: 0f) * 1.15f)
    // The point read by sliding on the chart, kept by time so a refresh does not move it.
    var selectedTime by remember(chart.key) { mutableStateOf<Instant?>(null) }
    val selected = selectedTime?.let { t -> chart.times.indexOf(t).takeIf { it >= 0 } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = bento.surf) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(chartTitle(chart), style = BentoType.title(18.sp), color = bento.ink, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(chart.headline(shown.map { it.line }, selected), style = BentoType.display(22.sp), color = bento.ink, maxLines = 1)
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                val at = selected?.let { chart.times[it] }
                Text(
                    if (at != null) stringResource(R.string.chart_at, timeLabel(at, range)) else stringResource(R.string.chart_latest),
                    style = BentoType.smallStrong,
                    color = bento.ink,
                    modifier = Modifier.weight(1f),
                )
                if (at != null) {
                    Text(
                        stringResource(R.string.chart_back_to_latest),
                        style = BentoType.smallStrong,
                        color = bento.mute,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { selectedTime = null }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
            if (peaks) {
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.chart_peaks_note), style = BentoType.small, color = bento.mute)
            }
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(bento.chart.bg)
                    .border(1.dp, bento.chart.line, RoundedCornerShape(20.dp))
                    .padding(14.dp),
            ) {
                if (top > 0f) Text(stringResource(R.string.chart_axis_top, chart.unit.format(top.toDouble())), style = BentoType.small, color = bento.chart.mute)
                Spacer(Modifier.height(6.dp))
                LineChart(
                    series = shown.map { it.line.points },
                    colors = shown.map { it.color }.ifEmpty { listOf(metricColor(chart.kind)) },
                    max = top.takeIf { it > 0f },
                    gridColor = bento.chart.grid,
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    description = chartTitle(chart),
                    emphasizeFirst = !chart.pickable,
                    highlight = selected,
                    ringColor = bento.chart.bg,
                    markColor = bento.chart.mark,
                    onScrub = { fraction -> chart.pointAt(fraction)?.let { selectedTime = chart.times[it] } },
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(chart.from?.let { timeLabel(it, range) } ?: "", style = BentoType.small, color = bento.chart.mute, modifier = Modifier.weight(1f))
                    Text(chart.to?.let { timeLabel(it, range) } ?: "", style = BentoType.small, color = bento.chart.mute)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.chart_scrub_hint), style = BentoType.small, color = bento.mute)
            Spacer(Modifier.height(10.dp))
            if (slots != null) {
                Text(stringResource(R.string.chart_pick_hint, ChartPicks.MAX), style = BentoType.small, color = bento.mute)
                Spacer(Modifier.height(4.dp))
            }
            chart.lines.forEachIndexed { i, line ->
                val slot = slots?.get(line.label)
                val color = when {
                    slots == null -> shown.getOrNull(i)?.color
                    slot != null -> seriesPalette()[slot]
                    else -> null
                }
                val rowModifier = if (slots != null) {
                    Modifier.toggleable(
                        value = slot != null,
                        enabled = slot != null || slots.size < ChartPicks.MAX,
                        role = Role.Checkbox,
                        onValueChange = { onToggle(line.label) },
                    )
                } else {
                    Modifier
                }
                Row(rowModifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .then(if (color != null) Modifier.background(color) else Modifier.border(1.5.dp, bento.mute, CircleShape)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        lineName(line),
                        style = BentoType.small,
                        color = if (color != null) bento.ink else bento.mute,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    val value = if (selected == null) line.last else line.points.getOrNull(selected)?.toDouble()
                    Text(value?.let { chart.unit.format(it) } ?: "—", style = BentoType.smallStrong, color = if (color != null) bento.ink else bento.mute)
                }
            }
        }
    }
}

private fun timeLabel(instant: Instant, range: ChartRange): String =
    if (range.seconds <= 24 * 3_600) Format.time(instant) else Format.dateTime(instant)
