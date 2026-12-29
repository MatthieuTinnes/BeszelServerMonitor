package app.matthieu.beszelservermonitor.ui.screens.fleet

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.local.FleetColumn
import app.matthieu.beszelservermonitor.data.local.FleetSortKey
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStatus
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.Level
import app.matthieu.beszelservermonitor.ui.barColor
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.StatusDot
import app.matthieu.beszelservermonitor.ui.level
import app.matthieu.beszelservermonitor.ui.levelOf
import app.matthieu.beszelservermonitor.ui.theme.BentoColors
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import java.time.Instant

/** Width of a value column of the fleet table. */
private val CellWidth = 60.dp

/** Room kept for the system name, so it stays readable next to the value columns. */
private val NameMinWidth = 112.dp

/** How many value columns fit next to the names on a screen [width] wide. */
fun maxFleetColumns(width: Dp): Int =
    // 16 dp of screen margin and 12 dp of card padding on each side, 18 dp for the status dot.
    ((width - 56.dp - 18.dp - NameMinWidth) / CellWidth).toInt().coerceIn(1, FleetColumn.entries.size)

@StringRes
fun columnLabel(column: FleetColumn): Int = when (column) {
    FleetColumn.CPU -> R.string.column_cpu
    FleetColumn.MEMORY -> R.string.column_memory
    FleetColumn.DISK -> R.string.column_disk
    FleetColumn.GPU -> R.string.column_gpu
    FleetColumn.NETWORK -> R.string.column_network
    FleetColumn.LOAD -> R.string.column_load
    FleetColumn.TEMPERATURE -> R.string.column_temperature
    FleetColumn.UPTIME -> R.string.column_uptime
    FleetColumn.AGENT -> R.string.column_agent
    FleetColumn.SWAP -> R.string.column_swap
    FleetColumn.SENT -> R.string.column_sent
    FleetColumn.RECEIVED -> R.string.column_received
    FleetColumn.CONTAINERS -> R.string.column_containers
    FleetColumn.LAST_SEEN -> R.string.column_last_seen
}

/** Full name of a sort key, for the sort menu and the column picker. */
@StringRes
fun sortLabel(key: FleetSortKey): Int = when (key) {
    FleetSortKey.URGENCY -> R.string.sort_urgency
    FleetSortKey.NAME -> R.string.sort_name
    FleetSortKey.CPU -> R.string.metric_cpu
    FleetSortKey.MEMORY -> R.string.metric_memory
    FleetSortKey.DISK -> R.string.metric_disk
    FleetSortKey.GPU -> R.string.metric_gpu
    FleetSortKey.NETWORK -> R.string.metric_network
    FleetSortKey.LOAD -> R.string.metric_load
    FleetSortKey.TEMPERATURE -> R.string.metric_temperature
    FleetSortKey.UPTIME -> R.string.metric_uptime
    FleetSortKey.AGENT -> R.string.metric_agent
    FleetSortKey.SWAP -> R.string.metric_swap
    FleetSortKey.SENT -> R.string.metric_sent
    FleetSortKey.RECEIVED -> R.string.metric_received
    FleetSortKey.CONTAINERS -> R.string.metric_containers
    FleetSortKey.LAST_SEEN -> R.string.metric_last_seen
}

/** "↓" or "↑" after the sorted column; nothing for the urgency order, which has no direction. */
fun sortArrow(query: FleetQuery, key: FleetSortKey): String = when {
    query.sort != key || key == FleetSortKey.URGENCY -> ""
    query.descending -> " ↓"
    else -> " ↑"
}

/** The web UI's table view: one row per system, with the columns the user picked. */
@Composable
fun FleetTable(
    systems: List<SystemRecord>,
    alerts: List<AlertRecord>,
    columns: List<FleetColumn>,
    query: FleetQuery,
    now: Instant,
    onSort: (FleetSortKey) -> Unit,
    onSystem: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bento = LocalBento.current
    BentoCard(modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderCell(stringResource(R.string.fleet_column_system), FleetSortKey.NAME, query, onSort, Modifier.weight(1f).padding(start = 18.dp), TextAlign.Start)
            columns.forEach { column ->
                HeaderCell(stringResource(columnLabel(column)), column.sort, query, onSort, Modifier.width(CellWidth), TextAlign.End)
            }
        }
        systems.forEach { system ->
            HorizontalDivider(color = bento.track, modifier = Modifier.padding(horizontal = 12.dp))
            val level = system.level(alerts)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { onSystem(system.id) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDot(level.barColor(bento))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(system.name, style = BentoType.smallStrong.copy(fontSize = 13.sp), color = bento.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    statusLine(system)?.let { Text(it, style = BentoType.small, color = if (level == Level.DOWN) bento.hotFg else bento.mute, maxLines = 1) }
                }
                columns.forEach { column ->
                    val (text, color) = cell(system, column, now, bento)
                    Text(
                        text,
                        style = BentoType.small,
                        color = color,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(CellWidth),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, key: FleetSortKey, query: FleetQuery, onSort: (FleetSortKey) -> Unit, modifier: Modifier, align: TextAlign) {
    val bento = LocalBento.current
    val sorted = query.sort == key
    val state = if (sorted) stringResource(R.string.fleet_sorted_by, text) else ""
    Text(
        text + sortArrow(query, key),
        style = BentoType.smallStrong,
        color = if (sorted) bento.ink else bento.mute,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clickable(role = Role.Button) { onSort(key) }
            .semantics { stateDescription = state }
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun statusLine(system: SystemRecord): String? = when (system.status) {
    SystemStatus.DOWN -> stringResource(R.string.status_down)
    SystemStatus.PAUSED -> stringResource(R.string.status_paused)
    SystemStatus.PENDING -> stringResource(R.string.status_pending)
    SystemStatus.UP -> null
}

private fun cell(system: SystemRecord, column: FleetColumn, now: Instant, bento: BentoColors): Pair<String, Color> {
    val info = system.info
    if (column == FleetColumn.AGENT) return info.agentVersion.ifBlank { "—" } to bento.mute
    // Most useful for a system that is not up, so not a metric.
    if (column == FleetColumn.LAST_SEEN) {
        return if (info.lastSeen > 0) Format.since(Instant.ofEpochSecond(info.lastSeen), now) to bento.ink else "—" to bento.mute
    }
    val value = FleetQuery.metric(system, column.sort) ?: return "—" to bento.mute
    fun pct(): Pair<String, Color> = Format.pct(value) to when (levelOf(value)) {
        Level.CRIT -> bento.hotFg
        Level.WARN -> bento.warmFg
        else -> bento.ink
    }
    return when (column) {
        FleetColumn.CPU, FleetColumn.MEMORY, FleetColumn.DISK, FleetColumn.GPU, FleetColumn.SWAP -> pct()
        FleetColumn.NETWORK, FleetColumn.SENT, FleetColumn.RECEIVED -> Format.netRate(value.toLong()) to bento.ink
        FleetColumn.LOAD -> Format.decimal(value, 2) to bento.ink
        FleetColumn.TEMPERATURE -> Format.temp(value) to bento.ink
        FleetColumn.UPTIME -> Format.uptime(value.toLong()) to bento.ink
        FleetColumn.CONTAINERS -> {
            // "8 (1)": running, then those with a problem.
            val issues = info.containers.getOrNull(1) ?: 0
            if (issues > 0) "${value.toInt()} ($issues)" to bento.hotFg else "${value.toInt()}" to bento.ink
        }
        FleetColumn.AGENT, FleetColumn.LAST_SEEN -> "—" to bento.mute // handled above
    }
}

/** Sheet to pick the table's columns; ticking adds a column at the end, up to [max]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColumnPickerSheet(columns: List<FleetColumn>, max: Int, onChange: (List<FleetColumn>) -> Unit, onDismiss: () -> Unit) {
    val bento = LocalBento.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = bento.bg,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.fleet_columns), style = BentoType.title(19.sp), color = bento.ink)
            Text(stringResource(R.string.fleet_columns_hint, max), style = BentoType.small, color = bento.mute)
            BentoCard(Modifier.fillMaxWidth(), radius = 20.dp, padding = PaddingValues(vertical = 4.dp)) {
                FleetColumn.entries.forEach { column ->
                    val checked = column in columns
                    // At least one column stays, and no more than fit on the screen.
                    val enabled = if (checked) columns.size > 1 else columns.size < max
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(checked, enabled = enabled, role = Role.Checkbox) { on ->
                                onChange(if (on) columns + column else columns - column)
                            }
                            .padding(start = 6.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                            enabled = enabled,
                            modifier = Modifier.padding(10.dp),
                            colors = CheckboxDefaults.colors(checkedColor = bento.accent, checkmarkColor = bento.onAccent, uncheckedColor = bento.mute),
                        )
                        Text(
                            stringResource(sortLabel(column.sort)),
                            style = BentoType.body,
                            color = if (enabled || checked) bento.ink else bento.mute,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
