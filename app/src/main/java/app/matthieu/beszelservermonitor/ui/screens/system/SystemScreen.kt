package app.matthieu.beszelservermonitor.ui.screens.system

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.ContainerRecord
import app.matthieu.beszelservermonitor.data.model.ContainerStatsRecord
import app.matthieu.beszelservermonitor.data.model.ServiceState
import app.matthieu.beszelservermonitor.data.model.SmartDeviceRecord
import app.matthieu.beszelservermonitor.data.model.StatsRecord
import app.matthieu.beszelservermonitor.data.model.SystemDetails
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStatus
import app.matthieu.beszelservermonitor.data.model.SystemdServiceRecord
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.TileColors
import app.matthieu.beszelservermonitor.ui.WhileVisible
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.BentoIcons
import app.matthieu.beszelservermonitor.ui.components.DetailHeader
import app.matthieu.beszelservermonitor.ui.components.ErrorCard
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.components.Sparkline
import app.matthieu.beszelservermonitor.ui.components.SquareIconButton
import app.matthieu.beszelservermonitor.ui.components.UsageBar
import app.matthieu.beszelservermonitor.ui.pctTile
import app.matthieu.beszelservermonitor.ui.screens.alerts.AlertEditor
import app.matthieu.beszelservermonitor.ui.screens.alerts.AlertEditorSheet
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant

data class SystemState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val system: SystemRecord? = null,
    val details: SystemDetails? = null,
    val range: ChartRange = ChartRange.H1,
    val chartsLoading: Boolean = true,
    val charts: List<ChartData> = emptyList(),
    val latest: StatsRecord? = null,
    val containers: List<ContainerRecord> = emptyList(),
    val smart: List<SmartDeviceRecord> = emptyList(),
    val services: List<SystemdServiceRecord> = emptyList(),
    val alerts: List<AlertRecord> = emptyList(),
    /** "Max 1 min": peaks instead of averages, on ranges longer than an hour. */
    val peaks: Boolean = false,
    /** Lines the user picked on pickable charts, by chart key: line label → palette slot. */
    val picks: Map<String, Map<String, Int>> = emptyMap(),
)

class SystemViewModel(private val repo: BeszelRepository, private val id: String) : ViewModel() {
    var state by mutableStateOf(SystemState())
        private set
    private var chartsJob: Job? = null

    /** The rule editor for this system; a change reloads its rules (realtime may lag). */
    val editor = AlertEditor(repo, viewModelScope) {
        state = state.copy(alerts = repo.alerts().filter { it.system == id })
    }
    private var lastChartLoad: Instant = Instant.EPOCH
    private var lastStats: List<StatsRecord> = emptyList()
    private var lastDocker: List<ContainerStatsRecord> = emptyList()

    fun refresh(pull: Boolean = false) {
        viewModelScope.launch { load(pull) }
    }

    fun setRange(range: ChartRange) {
        if (range == state.range) return
        state = state.copy(range = range, chartsLoading = true, charts = emptyList())
        loadCharts()
    }

    fun setPeaks(peaks: Boolean) {
        if (peaks == state.peaks) return
        state = state.copy(peaks = peaks, charts = ChartSeries.build(lastStats, lastDocker, state.range, peaks && state.range != ChartRange.H1))
    }

    fun togglePick(chart: ChartData, label: String) {
        val current = state.picks[chart.key] ?: ChartPicks.default(chart)
        state = state.copy(picks = state.picks + (chart.key to ChartPicks.toggle(current, label)))
    }

    private suspend fun load(pull: Boolean = false) {
        state = state.copy(refreshing = pull, error = null)
        try {
            coroutineScope {
                val system = async { repo.system(id) }
                val details = async { runCatching { repo.systemDetails(id) }.getOrNull() }
                val containers = async { runCatching { repo.containers(id) }.getOrDefault(emptyList()) }
                val smart = async { runCatching { repo.smartDevices(id) }.getOrDefault(emptyList()) }
                val services = async { runCatching { repo.systemdServices(id) }.getOrDefault(emptyList()) }
                val alerts = async { runCatching { repo.alerts() }.getOrDefault(emptyList()).filter { it.system == id } }
                val systemResult = system.await()
                val detailsResult = details.await()
                val containersResult = containers.await()
                val smartResult = smart.await()
                val servicesResult = services.await()
                val alertsResult = alerts.await()
                state = state.copy(
                    loading = false,
                    refreshing = false,
                    system = systemResult,
                    details = detailsResult,
                    containers = containersResult,
                    smart = smartResult,
                    services = servicesResult,
                    alerts = alertsResult,
                )
            }
            loadCharts()
        } catch (e: Exception) {
            state = state.copy(loading = false, refreshing = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun loadCharts() {
        chartsJob?.cancel()
        val range = state.range
        chartsJob = viewModelScope.launch {
            lastChartLoad = Instant.now()
            try {
                coroutineScope {
                    val stats = async { repo.stats(id, range) }
                    val docker = async { runCatching { repo.containerStats(id, range) }.getOrDefault(emptyList()) }
                    val records = stats.await()
                    lastStats = records
                    lastDocker = docker.await()
                    val charts = ChartSeries.build(records, lastDocker, range, state.peaks && range != ChartRange.H1)
                    state = state.copy(
                        chartsLoading = false,
                        charts = charts,
                        latest = records.lastOrNull() ?: state.latest,
                    )
                }
            } catch (e: Exception) {
                state = state.copy(chartsLoading = false)
            }
        }
    }

    suspend fun observe() = coroutineScope {
        load()
        launch {
            repo.live("systems/$id").collect { event ->
                val record = repo.decode(event, SystemRecord.serializer()) ?: return@collect
                state = state.copy(system = record)
                // New 1-minute aggregates arrive about once a minute.
                if (state.range == ChartRange.H1 && Instant.now().isAfter(lastChartLoad.plusSeconds(55))) loadCharts()
            }
        }
        launch {
            repo.live("alerts").collect { event ->
                val record = repo.decode(event, AlertRecord.serializer()) ?: return@collect
                if (record.system != id) return@collect
                val list = state.alerts.filterNot { it.id == record.id }
                state = state.copy(alerts = if (event.action == "delete") list else list + record)
            }
        }
    }
}

@Composable
fun SystemScreen(systemId: String, onBack: () -> Unit, onDisks: (Int) -> Unit, onContainers: () -> Unit, onGuests: () -> Unit) {
    val vm = appViewModel { SystemViewModel(it.repository, systemId) }
    val state = vm.state
    val bento = LocalBento.current
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var openChart by rememberSaveable { mutableStateOf<String?>(null) }
    // The chart shown on top, picked from the tiles; the first chart until the user picks.
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    WhileVisible(vm) { vm.observe() }

    val system = state.system
    val selected = state.charts.firstOrNull { it.key == selectedKey } ?: state.charts.firstOrNull()
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Tall enough: the chart stays on top and only the tiles scroll under it.
            // Landscape and small windows scroll everything, so the tiles keep some room.
            val pinned = maxHeight >= 640.dp
            Column(Modifier.fillMaxSize().then(if (pinned) Modifier else Modifier.verticalScroll(rememberScrollState()))) {
                DetailHeader(
                    title = system?.name ?: "",
                    subtitle = system?.let { hostLine(it, state.details) }.orEmpty(),
                    onBack = onBack,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SquareIconButton(BentoIcons.Bell, stringResource(R.string.alert_editor_open), { vm.editor.open(systemId) })
                            SquareIconButton(BentoIcons.More, stringResource(R.string.system_info), { showInfo = true })
                        }
                    },
                )
                if (system != null && !state.loading) {
                    if (system.status != SystemStatus.UP) StatusBanner(system)
                    ChartPanel(
                        chart = selected,
                        loading = state.chartsLoading,
                        picks = selected?.let { state.picks[it.key] },
                        range = state.range,
                        onRange = vm::setRange,
                        onOpen = { openChart = it },
                        peaks = state.peaks,
                        onPeaks = vm::setPeaks,
                        onDetails = selected?.let { detailsOf(it.kind, onDisks, onContainers) },
                    )
                }
                Column(
                    Modifier
                        .then(if (pinned) Modifier.weight(1f).verticalScroll(rememberScrollState()) else Modifier)
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp),
                ) {
                    when {
                        state.loading -> Box(Modifier.height(400.dp)) { Loading() }
                        state.error != null && system == null -> ErrorCard(state.error, { vm.refresh() }, Modifier.padding(16.dp))
                        system != null -> {
                            Tiles(state, selected?.key, { selectedKey = it }, onDisks)
                            if (state.containers.isNotEmpty()) DockerCard(state.containers, system.info.podman || state.details?.podman == true, onContainers)
                            if (system.info.hasProxmox) ProxmoxCard(system.info.guests, onGuests)
                        }
                    }
                }
            }
        }
    }
    if (showInfo && system != null) InfoSheet(system, state.details) { showInfo = false }
    AlertEditorSheet(vm.editor)
    state.charts.firstOrNull { it.key == openChart }?.let { chart ->
        ChartSheet(
            chart = chart,
            picks = state.picks[chart.key],
            range = state.range,
            peaks = state.peaks && state.range != ChartRange.H1 && chart.kind in PEAK_KINDS,
            onToggle = { vm.togglePick(chart, it) },
            onDismiss = { openChart = null },
        )
    }
}

@Composable
private fun hostLine(system: SystemRecord, details: SystemDetails?): List<String> {
    val info = system.info
    val os = details?.osName?.takeIf { it.isNotBlank() } ?: details?.kernel?.takeIf { it.isNotBlank() } ?: info.kernel
    val cores = (details?.cores ?: 0).takeIf { it > 0 } ?: info.cores
    val cpu = shortCpu(details?.cpu?.takeIf { it.isNotBlank() } ?: info.cpuModel)
    return listOfNotNull(
        os.takeIf { it.isNotBlank() },
        listOfNotNull(cpu.takeIf { it.isNotBlank() }, cores.takeIf { it > 0 }?.let { stringResource(R.string.system_cores, it) }).joinToString(" ").ifBlank { null },
        info.uptimeSeconds.takeIf { it > 0 }?.let { stringResource(R.string.system_up, Format.uptime(it)) },
        info.agentVersion.takeIf { it.isNotBlank() }?.let { stringResource(R.string.system_agent, it) },
    )
}

/** "AMD EPYC 7763 64-Core Processor" → "EPYC 7763". */
private fun shortCpu(model: String): String = model
    .replace(Regex("\\(R\\)|\\(TM\\)|CPU|Processor|\\d+-Core|@.*$", RegexOption.IGNORE_CASE), "")
    .replace(Regex("^(AMD|Intel|Intel Core)\\s+"), "")
    .replace(Regex("\\s+"), " ")
    .trim()

@Composable
private fun StatusBanner(system: SystemRecord) {
    val bento = LocalBento.current
    val (bg, fg, text) = when (system.status) {
        SystemStatus.DOWN -> Triple(bento.hot, bento.hotFg, stringResource(R.string.system_down_since, Format.since(Format.parseDate(system.updated))))
        SystemStatus.PAUSED -> Triple(bento.surf, bento.mute, stringResource(R.string.system_paused_banner))
        else -> Triple(bento.surf, bento.mute, stringResource(R.string.status_pending))
    }
    BentoCard(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth(), background = bg, radius = 20.dp, padding = PaddingValues(14.dp)) {
        Text(text, style = BentoType.label, color = fg)
    }
}

/** Charts whose values change with "Max 1 min". */
private val PEAK_KINDS = setOf(ChartKind.CPU, ChartKind.DISK_IO, ChartKind.NETWORK, ChartKind.EXTRA_DISK_IO)

/** The screen that details what [kind] charts, if any: disks, sensors or containers. */
private fun detailsOf(kind: ChartKind, onDisks: (Int) -> Unit, onContainers: () -> Unit): (() -> Unit)? = when (kind) {
    ChartKind.DISK, ChartKind.INODES, ChartKind.DISK_IO, ChartKind.EXTRA_DISK, ChartKind.EXTRA_INODES, ChartKind.EXTRA_DISK_IO -> { { onDisks(0) } }
    ChartKind.TEMPERATURE -> { { onDisks(2) } }
    ChartKind.DOCKER_CPU, ChartKind.DOCKER_MEMORY, ChartKind.DOCKER_NETWORK, ChartKind.DOCKER_DISK_IO -> onContainers
    else -> null
}

/**
 * The chart picked on the screen, with the range picker. [onDetails] opens the chart's own screen;
 * without [onPeaks] there is no "Max 1 min" switch.
 */
@Composable
internal fun ChartPanel(
    chart: ChartData?,
    loading: Boolean,
    picks: Map<String, Int>?,
    range: ChartRange,
    onRange: (ChartRange) -> Unit,
    onOpen: (String) -> Unit,
    peaks: Boolean = false,
    onPeaks: ((Boolean) -> Unit)? = null,
    onDetails: (() -> Unit)? = null,
) {
    val bento = LocalBento.current
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(bento.chart.bg)
            .border(1.dp, bento.chart.line, RoundedCornerShape(24.dp))
            .padding(top = 16.dp, bottom = 12.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(144.dp)) {
            when {
                loading -> Loading(color = bento.chart.ink)
                chart == null -> Text(
                    stringResource(R.string.chart_no_data),
                    style = BentoType.small,
                    color = bento.chart.mute,
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> ChartPage(chart, picks, chartHeight = 110.dp) { onOpen(chart.key) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RangePicker(range, peaks, onRange, onPeaks, Modifier.weight(1f))
            if (onDetails != null) {
                Text(
                    stringResource(R.string.chart_details),
                    style = BentoType.smallStrong,
                    color = bento.chart.ink,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .border(1.dp, bento.chart.chip, RoundedCornerShape(9.dp))
                        .clickable(role = Role.Button, onClick = onDetails)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun RangePicker(current: ChartRange, peaks: Boolean, onRange: (ChartRange) -> Unit, onPeaks: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val bento = LocalBento.current
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChartRange.entries.forEach { range ->
            val selected = range == current
            Box(
                Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) bento.chart.chip else Color.Transparent)
                    .clickable(role = Role.Tab) { onRange(range) }
                    .semantics { this.selected = selected }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(rangeLabel(range), style = BentoType.smallStrong, color = if (selected) bento.chart.ink else bento.chart.mute)
            }
        }
        if (onPeaks != null && current != ChartRange.H1) {
            Spacer(Modifier.width(8.dp))
            val description = stringResource(R.string.chart_peaks_a11y)
            Box(
                Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .border(1.dp, if (peaks) bento.accent else bento.chart.chip, RoundedCornerShape(9.dp))
                    .background(if (peaks) bento.accent else Color.Transparent)
                    .toggleable(value = peaks, role = Role.Switch, onValueChange = onPeaks)
                    .semantics { contentDescription = description }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.chart_peaks),
                    style = BentoType.smallStrong,
                    color = if (peaks) bento.onAccent else bento.chart.mute,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun rangeLabel(range: ChartRange) = stringResource(
    when (range) {
        ChartRange.H1 -> R.string.range_1h
        ChartRange.H12 -> R.string.range_12h
        ChartRange.H24 -> R.string.range_24h
        ChartRange.W1 -> R.string.range_1w
        ChartRange.D30 -> R.string.range_30d
    },
)

/**
 * A tile under the chart. [chartKey] names the chart it shows on top when tapped, and its
 * sparkline; a tile without one (S.M.A.R.T., services) opens its screen with [onClick].
 */
private data class Tile(
    val label: String,
    val big: String,
    /** Facts under [big], set apart by a thin rule; empty for none. */
    val sub: List<String>,
    val colors: TileColors,
    val chartKey: String? = null,
    val onClick: (() -> Unit)? = null,
)

@Composable
private fun Tiles(state: SystemState, selectedKey: String?, onSelect: (String) -> Unit, onDisks: (Int) -> Unit) {
    val bento = LocalBento.current
    val system = state.system ?: return
    val info = system.info
    val stats = state.latest?.stats
    val neutral = TileColors(bento.surf, bento.mute)
    val warm = TileColors(bento.warm, bento.warmFg)
    val alerted = { name: String -> state.alerts.any { it.name == name && it.triggered } }

    val main = buildList {
        add(
            Tile(
                stringResource(R.string.tile_cpu),
                Format.pct(info.cpu),
                listOfNotNull(info.cores.takeIf { it > 0 }?.let { stringResource(R.string.system_cores, it) }),
                pctTile(info.cpu, bento, alerted("CPU")),
                chartKey = "cpu",
            ),
        )
        val memAlert = alerted("Memory")
        add(
            Tile(
                stringResource(if (memAlert) R.string.tile_memory_alert else R.string.tile_memory),
                Format.pct(info.memPct),
                stats?.let {
                    listOf(
                        stringResource(R.string.tile_memory_used, Format.memory(it.memUsedBytes), Format.memory(it.memTotalBytes)),
                        stringResource(R.string.tile_memory_swap, Format.memory(it.swapUsedBytes)),
                    )
                }.orEmpty(),
                pctTile(info.memPct, bento, memAlert),
                chartKey = "memory",
            ),
        )
        add(
            Tile(
                stringResource(R.string.tile_disk, info.rootDiskName.ifBlank { "/" }),
                Format.pct(info.diskPct),
                stats?.let {
                    listOf(
                        stringResource(R.string.tile_disk_read, Format.diskRate(it.diskReadBps)),
                        stringResource(R.string.tile_disk_write, Format.diskRate(it.diskWriteBps)),
                    )
                }.orEmpty(),
                pctTile(info.diskPct, bento, alerted("Disk")),
                chartKey = "disk",
            ),
        )
        add(
            Tile(
                stringResource(R.string.tile_network),
                "↓ " + Format.netRate(stats?.netRecvBps ?: 0),
                listOf("↑ " + Format.netRate(stats?.netSentBps ?: 0)),
                if (alerted("Bandwidth")) warm else neutral,
                chartKey = "network",
            ),
        )
        val temp = stats?.maxTemperature ?: info.dashboardTemp.takeIf { it > 0 }
        if (temp != null) {
            val fans = stats?.fans?.values?.maxOrNull()
            add(
                Tile(
                    stringResource(R.string.tile_temperatures),
                    Format.temp(temp),
                    listOf(fans?.let { stringResource(R.string.tile_fan, it) } ?: stringResource(R.string.tile_sensors, stats?.temperatures?.size ?: 0)),
                    if (alerted("Temperature")) warm else neutral,
                    chartKey = "temperature",
                ),
            )
        }
        if (info.loadAvg.isNotEmpty()) {
            add(
                Tile(
                    stringResource(R.string.tile_load),
                    Format.decimal(info.loadAvg.first(), 2),
                    info.loadAvg.drop(1).map { Format.decimal(it, 2) },
                    if (alerted("LoadAvg1") || alerted("LoadAvg5") || alerted("LoadAvg15")) warm else neutral,
                    chartKey = "load",
                ),
            )
        }
        if (info.gpuPct > 0) {
            add(Tile(stringResource(R.string.tile_gpu), Format.pct(info.gpuPct), emptyList(), pctTile(info.gpuPct, bento, alerted("GPU")), chartKey = "gpu"))
        }
        val battery = info.battery.getOrNull(0)
        if (battery != null && battery > 0) {
            add(Tile(stringResource(R.string.tile_battery), "$battery %", emptyList(), pctTile(100.0 - battery, bento, alerted("Battery")), chartKey = "battery"))
        }
    }
    // Every chart stays reachable: those without a tile of their own (swap, I/O, inodes, TCP,
    // containers, other disks, GPU power and VRAM) get one with their latest value.
    val covered = main.mapNotNull { it.chartKey }.toSet()
    val extra = state.charts.filter { it.key !in covered }.map { chart ->
        Tile(chartTitle(chart), chart.headline(), emptyList(), neutral, chartKey = chart.key)
    }
    val status = buildList {
        if (state.smart.isNotEmpty()) {
            val failing = state.smart.count { !it.healthy }
            add(
                Tile(
                    stringResource(R.string.tile_smart),
                    if (failing == 0) stringResource(R.string.tile_smart_ok, state.smart.size) else stringResource(R.string.tile_smart_failing, failing),
                    listOf(state.smart.joinToString { it.name.removePrefix("/dev/") }),
                    if (failing == 0) TileColors(bento.calm, bento.calmFg) else TileColors(bento.hot, bento.hotFg),
                    onClick = { onDisks(0) },
                ),
            )
        }
        val failed = state.services.filter { it.state == ServiceState.FAILED }
        if (state.services.isNotEmpty() || info.totalServices > 0) {
            val count = if (state.services.isNotEmpty()) failed.size else info.failedServices
            add(
                Tile(
                    stringResource(R.string.tile_services),
                    if (count == 0) stringResource(R.string.tile_services_ok) else stringResource(R.string.tile_services_failed, count),
                    listOf(if (failed.isNotEmpty()) failed.joinToString { it.name } else stringResource(R.string.tile_services_total, state.services.size.takeIf { it > 0 } ?: info.totalServices)),
                    if (count == 0) TileColors(bento.calm, bento.calmFg) else TileColors(bento.hot, bento.hotFg),
                    onClick = { onDisks(1) },
                ),
            )
        }
    }

    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        (main + extra + status).chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { tile ->
                    val chart = tile.chartKey?.let { key -> state.charts.firstOrNull { it.key == key } }
                    TileCard(tile, chart, selected = tile.chartKey != null && tile.chartKey == selectedKey, onSelect, Modifier.weight(1f))
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TileCard(tile: Tile, chart: ChartData?, selected: Boolean, onSelect: (String) -> Unit, modifier: Modifier) {
    val bento = LocalBento.current
    val shape = RoundedCornerShape(22.dp)
    val action = when {
        tile.chartKey != null -> Modifier.selectable(selected = selected, role = Role.Tab) { onSelect(tile.chartKey) }
        tile.onClick != null -> Modifier.clickable(role = Role.Button, onClick = tile.onClick)
        else -> Modifier
    }
    Box(
        modifier
            .height(112.dp)
            .clip(shape)
            .background(tile.colors.bg)
            .then(action),
    ) {
        // Each metric keeps its own colour (curve, dot, outline), the same as its line on top.
        val hue = chart?.let { metricColor(it.kind) }
        if (chart != null && hue != null) {
            Sparkline(
                points = chart.trend(),
                color = hue,
                max = chart.trendMax(),
                fillAlpha = if (selected) 0.24f else 0.1f,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(34.dp),
            )
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hue != null) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(hue))
                    Spacer(Modifier.width(6.dp))
                }
                Text(tile.label, style = BentoType.smallStrong, color = tile.colors.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
            Text(tile.big, style = BentoType.display(24.sp), color = bento.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tile.sub.isNotEmpty()) MetaText(tile.sub, style = BentoType.small, color = tile.colors.fg, maxLines = 1)
        }
        // Drawn last, so the sparkline's fill never covers the outline.
        if (selected) Box(Modifier.matchParentSize().border(2.dp, hue ?: bento.chart.accent, shape))
    }
}

@Composable
private fun DockerCard(containers: List<ContainerRecord>, podman: Boolean, onClick: () -> Unit) {
    val bento = LocalBento.current
    val top = containers.sortedByDescending { it.memory }.take(3)
    val maxMem = top.firstOrNull()?.memory?.takeIf { it > 0 } ?: 1.0
    BentoCard(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth(),
        radius = 22.dp,
        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = onClick,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                stringResource(if (podman) R.string.system_podman_count else R.string.system_docker_count, containers.count { it.isRunning }),
                style = BentoType.title(14.sp),
                color = bento.ink,
                modifier = Modifier.weight(1f),
            )
            Text(stringResource(R.string.system_sorted_by_memory), style = BentoType.small, color = bento.mute)
        }
        top.forEach { c ->
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, style = BentoType.smallStrong, color = bento.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(96.dp))
                Spacer(Modifier.width(10.dp))
                UsageBar((c.memory / maxMem).toFloat(), bento.ink, Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Text(Format.megabytes(c.memory), style = BentoType.small, color = bento.mute, modifier = Modifier.width(60.dp), maxLines = 1)
            }
        }
    }
}

/** Way to the guests of a Proxmox VE node; [guests] is [total, running], empty when unknown. */
@Composable
private fun ProxmoxCard(guests: List<Int>, onClick: () -> Unit) {
    val bento = LocalBento.current
    BentoCard(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth(),
        radius = 22.dp,
        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.guests_title), style = BentoType.title(14.sp), color = bento.ink)
                if (guests.size >= 2) Text(stringResource(R.string.guests_running, guests[1], guests[0]), style = BentoType.small, color = bento.mute)
            }
            Icon(BentoIcons.Chevron, contentDescription = null, tint = bento.mute, modifier = Modifier.size(18.dp))
        }
    }
}

/** "12 (3 security, 2 phased)": the counts the package manager does not report are left out. */
@Composable
private fun updatesText(counts: List<Int>): String {
    val total = counts.firstOrNull() ?: return ""
    val details = listOfNotNull(
        counts.getOrNull(1)?.takeIf { it > 0 }?.let { stringResource(R.string.info_updates_security, it) },
        counts.getOrNull(2)?.takeIf { it > 0 }?.let { stringResource(R.string.info_updates_phased, it) },
    )
    return if (details.isEmpty()) "$total" else "$total (${details.joinToString()})"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoSheet(system: SystemRecord, details: SystemDetails?, onDismiss: () -> Unit) {
    val bento = LocalBento.current
    val info = system.info
    val rows = listOf(
        R.string.info_hostname to (details?.hostname ?: info.hostname),
        R.string.info_address to listOf(system.host, system.port).filter { it.isNotBlank() }.joinToString(":"),
        R.string.info_os to (details?.osName ?: ""),
        R.string.info_kernel to (details?.kernel ?: info.kernel),
        R.string.info_arch to (details?.arch ?: ""),
        R.string.info_cpu to (details?.cpu ?: info.cpuModel),
        R.string.info_cores to listOf(details?.cores ?: info.cores, details?.threads ?: info.threads).filter { it > 0 }.joinToString(" / "),
        R.string.info_memory to (details?.memory?.takeIf { it > 0 }?.let { Format.memory(it) } ?: ""),
        R.string.info_uptime to (info.uptimeSeconds.takeIf { it > 0 }?.let { Format.uptime(it) } ?: ""),
        R.string.info_agent to info.agentVersion,
        R.string.info_updates to updatesText(info.packageUpdates),
    ).filter { it.second.isNotBlank() }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = bento.surf) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp)) {
            Text(system.name, style = BentoType.title(18.sp), color = bento.ink)
            Spacer(Modifier.height(12.dp))
            rows.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                    Text(stringResource(label), style = BentoType.small, color = bento.mute, modifier = Modifier.width(120.dp))
                    Text(value, style = BentoType.small, color = bento.ink, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
