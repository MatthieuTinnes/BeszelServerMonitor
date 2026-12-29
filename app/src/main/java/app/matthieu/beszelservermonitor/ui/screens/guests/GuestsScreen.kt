package app.matthieu.beszelservermonitor.ui.screens.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.PveGuestRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.Thresholds
import app.matthieu.beszelservermonitor.ui.WhileVisible
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.ChipRow
import app.matthieu.beszelservermonitor.ui.components.DetailHeader
import app.matthieu.beszelservermonitor.ui.components.EmptyCard
import app.matthieu.beszelservermonitor.ui.components.ErrorCard
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.components.SearchField
import app.matthieu.beszelservermonitor.ui.components.StatusDot
import app.matthieu.beszelservermonitor.ui.components.UsageBar
import app.matthieu.beszelservermonitor.ui.screens.system.ChartData
import app.matthieu.beszelservermonitor.ui.screens.system.ChartKind
import app.matthieu.beszelservermonitor.ui.screens.system.ChartPanel
import app.matthieu.beszelservermonitor.ui.screens.system.ChartPicks
import app.matthieu.beszelservermonitor.ui.screens.system.ChartSeries
import app.matthieu.beszelservermonitor.ui.screens.system.ChartSheet
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant

data class GuestsState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val system: SystemRecord? = null,
    val guests: List<PveGuestRecord> = emptyList(),
    val range: ChartRange = ChartRange.H1,
    val chartsLoading: Boolean = true,
    val charts: List<ChartData> = emptyList(),
    /** Lines the user picked, by chart key: line label → palette slot. */
    val picks: Map<String, Map<String, Int>> = emptyMap(),
)

class GuestsViewModel(private val repo: BeszelRepository, private val id: String) : ViewModel() {
    var state by mutableStateOf(GuestsState())
        private set
    private var chartsJob: Job? = null
    private var lastLoad: Instant = Instant.EPOCH

    fun refresh(pull: Boolean = false) {
        viewModelScope.launch { load(pull) }
    }

    fun setRange(range: ChartRange) {
        if (range == state.range) return
        state = state.copy(range = range, chartsLoading = true, charts = emptyList())
        loadCharts()
    }

    fun togglePick(chart: ChartData, label: String) {
        val current = state.picks[chart.key] ?: ChartPicks.default(chart)
        state = state.copy(picks = state.picks + (chart.key to ChartPicks.toggle(current, label)))
    }

    private suspend fun load(pull: Boolean = false) {
        state = state.copy(refreshing = pull, error = null)
        lastLoad = Instant.now()
        try {
            coroutineScope {
                val system = async { repo.system(id) }
                val guests = async { repo.pveGuests(id) }
                val systemResult = system.await()
                val guestsResult = guests.await()
                state = state.copy(loading = false, refreshing = false, system = systemResult, guests = guestsResult)
            }
            loadCharts()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = state.copy(loading = false, refreshing = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun loadCharts() {
        chartsJob?.cancel()
        val range = state.range
        chartsJob = viewModelScope.launch {
            try {
                val charts = ChartSeries.guests(repo.pveStats(id, range), range)
                state = state.copy(chartsLoading = false, charts = charts)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(chartsLoading = false)
            }
        }
    }

    /** The hub sends no event for the guests: a new report of their system, once a minute, reloads them. */
    suspend fun observe() {
        load()
        repo.live("systems/$id").collect {
            if (Instant.now().isAfter(lastLoad.plusSeconds(55))) load()
        }
    }
}

/** Guests whose name, ID or tags contain [text]: running ones first, by memory, then by ID. */
fun List<PveGuestRecord>.query(text: String): List<PveGuestRecord> {
    val needle = text.trim()
    return filter { g -> needle.isEmpty() || (g.tags + g.name + g.vmid.toString()).any { it.contains(needle, ignoreCase = true) } }
        .sortedWith(compareByDescending<PveGuestRecord> { it.isRunning }.thenByDescending { it.mem }.thenBy { it.vmid })
}

/** The virtual machines and LXC containers of a Proxmox VE node, with charts of the running ones. */
@Composable
fun GuestsScreen(systemId: String, onBack: () -> Unit) {
    val vm = appViewModel { GuestsViewModel(it.repository, systemId) }
    val state = vm.state
    var text by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var openChart by rememberSaveable { mutableStateOf<String?>(null) }
    WhileVisible(vm) { vm.observe() }

    val shown = state.guests.query(text)
    val selected = state.charts.firstOrNull { it.key == selectedKey } ?: state.charts.firstOrNull()
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding().imePadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                val running = stringResource(R.string.guests_running, state.guests.count { it.isRunning }, state.guests.size)
                DetailHeader(
                    stringResource(R.string.guests_title),
                    listOfNotNull(state.system?.name, running.takeIf { state.guests.isNotEmpty() }),
                    onBack,
                )
            }
            when {
                state.loading -> item { Box(Modifier.height(300.dp)) { Loading() } }
                state.error != null && state.guests.isEmpty() -> item {
                    ErrorCard(state.error, { vm.refresh() }, Modifier.padding(horizontal = 16.dp))
                }
                state.guests.isEmpty() -> item { EmptyCard(stringResource(R.string.guests_empty), Modifier.padding(horizontal = 16.dp)) }
                else -> {
                    item {
                        ChartPanel(
                            chart = selected,
                            loading = state.chartsLoading,
                            picks = selected?.let { state.picks[it.key] },
                            range = state.range,
                            onRange = vm::setRange,
                            onOpen = { openChart = it },
                        )
                    }
                    if (state.charts.size > 1) item {
                        ChipRow(
                            state.charts.map { chartChip(it.kind) },
                            state.charts.indexOf(selected),
                            { selectedKey = state.charts[it].key },
                            Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    item { SearchField(text, { text = it }, stringResource(R.string.guests_search), Modifier.padding(horizontal = 16.dp)) }
                    items(shown, key = { it.id }) { guest ->
                        GuestCard(guest, expanded == guest.id) { expanded = if (expanded == guest.id) null else guest.id }
                    }
                    if (shown.isEmpty()) item { EmptyCard(stringResource(R.string.guests_no_match), Modifier.padding(horizontal = 16.dp)) }
                }
            }
        }
    }
    state.charts.firstOrNull { it.key == openChart }?.let { chart ->
        ChartSheet(
            chart = chart,
            picks = state.picks[chart.key],
            range = state.range,
            peaks = false,
            onToggle = { vm.togglePick(chart, it) },
            onDismiss = { openChart = null },
        )
    }
}

@Composable
private fun chartChip(kind: ChartKind): String = stringResource(
    when (kind) {
        ChartKind.GUEST_MEMORY -> R.string.metric_memory
        ChartKind.GUEST_NETWORK -> R.string.metric_network
        ChartKind.GUEST_DISK_IO -> R.string.disks_io
        else -> R.string.metric_cpu
    },
)

@Composable
private fun GuestCard(guest: PveGuestRecord, expanded: Boolean, onToggle: () -> Unit) {
    val bento = LocalBento.current
    BentoCard(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        radius = 22.dp,
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        onClick = onToggle,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(
                when (guest.status) {
                    "running" -> bento.ok
                    "stopped" -> bento.idle
                    else -> bento.warn
                },
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(guest.name.ifBlank { guest.vmid.toString() }, style = BentoType.title(), color = bento.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MetaText(
                    listOf(stringResource(if (guest.isVm) R.string.guest_vm else R.string.guest_lxc, guest.vmid)) + guest.tags.map { "#$it" },
                    style = BentoType.small,
                    color = bento.mute,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (guest.isRunning) {
                Text(stringResource(R.string.container_cpu, Format.pct(guest.cpu)), style = BentoType.smallStrong, color = bento.ink)
            } else {
                Text(guestStatus(guest.status), style = BentoType.smallStrong, color = bento.mute)
            }
        }
        if (guest.isRunning && guest.memTotal > 0) {
            Spacer(Modifier.height(10.dp))
            val color = when {
                guest.memPct >= Thresholds.CRIT -> bento.hotLine
                guest.memPct >= Thresholds.WARN -> bento.warmStroke
                else -> bento.ink
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                UsageBar((guest.memPct / 100).toFloat(), color, Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.container_ram, stringResource(R.string.tile_memory_used, Format.memory(guest.mem), Format.memory(guest.memTotal))),
                    style = BentoType.small,
                    color = bento.mute,
                )
            }
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            MetaText(guestDetails(guest), style = BentoType.small, color = bento.mute)
        }
    }
}

@Composable
private fun guestDetails(guest: PveGuestRecord): List<String> = listOfNotNull(
    guest.vcpus.takeIf { it > 0 }?.let { stringResource(R.string.guest_vcpus, Format.decimal(it, if (it % 1.0 == 0.0) 0 else 1)) },
    stringResource(R.string.container_ram, Format.memory(guest.memTotal)).takeIf { !guest.isRunning && guest.memTotal > 0 },
    when {
        guest.diskTotal <= 0 -> null
        // Proxmox only knows the disk usage of LXC containers: a VM shows the size of its disks.
        guest.isVm || guest.disk <= 0 -> stringResource(R.string.fleet_disk, Format.bytes(guest.diskTotal))
        else -> stringResource(R.string.fleet_disk, stringResource(R.string.tile_memory_used, Format.bytes(guest.disk), Format.bytes(guest.diskTotal)))
    },
    ("↓ " + Format.netRate(guest.netRecv)).takeIf { guest.isRunning },
    ("↑ " + Format.netRate(guest.netSent)).takeIf { guest.isRunning },
    stringResource(R.string.tile_disk_read, Format.diskRate(guest.diskRead)).takeIf { guest.isRunning },
    stringResource(R.string.tile_disk_write, Format.diskRate(guest.diskWrite)).takeIf { guest.isRunning },
    guest.uptimeSeconds.takeIf { it > 0 }?.let { stringResource(R.string.system_up, Format.uptime(it)) },
    guest.haState.takeIf { it.isNotBlank() }?.let { stringResource(R.string.guest_ha, it) },
)

@Composable
private fun guestStatus(status: String): String = when (status) {
    "stopped" -> stringResource(R.string.containers_stopped_one)
    "paused" -> stringResource(R.string.containers_paused_one)
    "suspended" -> stringResource(R.string.guest_suspended)
    "", "unknown" -> stringResource(R.string.guest_unknown)
    else -> status
}
