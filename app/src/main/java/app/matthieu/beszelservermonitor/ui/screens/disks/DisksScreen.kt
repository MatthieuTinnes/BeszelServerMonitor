package app.matthieu.beszelservermonitor.ui.screens.disks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import app.matthieu.beszelservermonitor.ui.components.BentoIcons
import app.matthieu.beszelservermonitor.ui.components.Chip
import app.matthieu.beszelservermonitor.ui.components.SearchField
import app.matthieu.beszelservermonitor.ui.components.SortChip
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.ServiceState
import app.matthieu.beszelservermonitor.data.model.SmartDeviceRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStats
import app.matthieu.beszelservermonitor.data.model.SystemdServiceRecord
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.Thresholds
import app.matthieu.beszelservermonitor.ui.WhileVisible
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.ChipRow
import app.matthieu.beszelservermonitor.ui.components.CountTitle
import app.matthieu.beszelservermonitor.ui.components.DetailHeader
import app.matthieu.beszelservermonitor.ui.components.EmptyCard
import app.matthieu.beszelservermonitor.ui.components.ErrorCard
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.components.StatusDot
import app.matthieu.beszelservermonitor.ui.components.TextSheet
import app.matthieu.beszelservermonitor.ui.components.UsageBar
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

data class DisksState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val system: SystemRecord? = null,
    val stats: SystemStats? = null,
    val smart: List<SmartDeviceRecord> = emptyList(),
    val services: List<SystemdServiceRecord> = emptyList(),
)

data class LogSheet(val title: String, val loading: Boolean = true, val text: String? = null, val error: String? = null)

class DisksViewModel(private val repo: BeszelRepository, private val id: String) : ViewModel() {
    var state by mutableStateOf(DisksState())
        private set
    var sheet by mutableStateOf<LogSheet?>(null)
        private set
    var smartSheet by mutableStateOf<SmartSheetState?>(null)
        private set

    fun refresh(pull: Boolean = false) {
        viewModelScope.launch { load(pull) }
    }

    suspend fun load(pull: Boolean = false) {
        state = state.copy(refreshing = pull, error = null)
        try {
            coroutineScope {
                val system = async { repo.system(id) }
                val stats = async { runCatching { repo.stats(id, ChartRange.H1).lastOrNull()?.stats }.getOrNull() }
                val smart = async { runCatching { repo.smartDevices(id) }.getOrDefault(emptyList()) }
                val services = async { runCatching { repo.systemdServices(id) }.getOrDefault(emptyList()) }
                val systemResult = system.await()
                val statsResult = stats.await()
                val smartResult = smart.await()
                val servicesResult = services.await()
                state = state.copy(
                    loading = false,
                    refreshing = false,
                    system = systemResult,
                    stats = statsResult,
                    smart = smartResult,
                    services = servicesResult,
                )
            }
        } catch (e: Exception) {
            state = state.copy(loading = false, refreshing = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    fun openJournal(service: SystemdServiceRecord) {
        sheet = LogSheet(service.name)
        viewModelScope.launch {
            sheet = try {
                LogSheet(service.name, loading = false, text = repo.serviceLogs(id, service.name))
            } catch (e: Exception) {
                LogSheet(service.name, loading = false, error = e.message)
            }
        }
    }

    fun closeSheet() {
        sheet = null
    }

    /** Opens the attribute table of [device], fetched on demand. */
    fun openSmart(device: SmartDeviceRecord) {
        smartSheet = SmartSheetState(device)
        viewModelScope.launch {
            val result = try {
                SmartSheetState(device, loading = false, attributes = repo.smartAttributes(device.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SmartSheetState(device, loading = false, error = e.message ?: e.javaClass.simpleName)
            }
            // The sheet may have been closed, or another disk opened, in the meantime.
            if (smartSheet?.device?.id == device.id) smartSheet = result
        }
    }

    fun closeSmart() {
        smartSheet = null
    }
}

/** Status filter of the systemd services. */
enum class ServiceFilter { ALL, ACTIVE, FAILED, INACTIVE }

enum class ServiceSort { NAME, CPU, MEMORY }

fun ServiceFilter.matches(state: ServiceState): Boolean = when (this) {
    ServiceFilter.ALL -> true
    ServiceFilter.ACTIVE -> state == ServiceState.ACTIVE || state == ServiceState.RELOADING || state == ServiceState.ACTIVATING
    ServiceFilter.FAILED -> state == ServiceState.FAILED
    ServiceFilter.INACTIVE -> state == ServiceState.INACTIVE || state == ServiceState.DEACTIVATING
}

/** Services matching [text] and [filter], failed ones first, then in [sort] order. */
fun List<SystemdServiceRecord>.query(text: String, filter: ServiceFilter, sort: ServiceSort): List<SystemdServiceRecord> {
    val needle = text.trim()
    val order = compareBy<SystemdServiceRecord> { it.state != ServiceState.FAILED }.let { failedFirst ->
        when (sort) {
            ServiceSort.NAME -> failedFirst.thenBy { it.name.lowercase() }
            ServiceSort.CPU -> failedFirst.thenByDescending { it.cpu }.thenBy { it.name.lowercase() }
            ServiceSort.MEMORY -> failedFirst.thenByDescending { it.memory }.thenBy { it.name.lowercase() }
        }
    }
    return filter { filter.matches(it.state) && (needle.isEmpty() || it.name.contains(needle, ignoreCase = true)) }.sortedWith(order)
}

@Composable
fun DisksScreen(systemId: String, initialTab: Int, onBack: () -> Unit) {
    val vm = appViewModel { DisksViewModel(it.repository, systemId) }
    val state = vm.state
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var serviceText by rememberSaveable { mutableStateOf("") }
    var serviceFilter by rememberSaveable { mutableStateOf(ServiceFilter.ALL) }
    var serviceSort by rememberSaveable { mutableStateOf(ServiceSort.NAME) }
    WhileVisible(vm) { vm.load() }

    val failed = state.services.count { it.state == ServiceState.FAILED }
    val tabs = listOf(
        stringResource(R.string.disks_tab_disks),
        if (failed > 0) stringResource(R.string.disks_tab_services_failed, failed) else stringResource(R.string.disks_tab_services),
        stringResource(R.string.disks_tab_sensors),
    )

    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DetailHeader(stringResource(R.string.disks_title), listOfNotNull(state.system?.name), onBack)
            ChipRow(tabs, tab, { tab = it }, Modifier.padding(horizontal = 16.dp))
            when {
                state.loading -> Box(Modifier.height(300.dp)) { Loading() }
                state.error != null -> ErrorCard(state.error, { vm.refresh() }, Modifier.padding(horizontal = 16.dp))
                else -> Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (tab) {
                        0 -> DisksTab(state, onSmart = vm::openSmart)
                        1 -> ServicesTab(
                            state,
                            ServiceControls(serviceText, serviceFilter, serviceSort),
                            onText = { serviceText = it },
                            onFilter = { serviceFilter = it },
                            onSort = { serviceSort = it },
                            journal = state.system?.info?.systemdLogs == true,
                            onJournal = vm::openJournal,
                        )
                        else -> SensorsTab(state)
                    }
                }
            }
        }
    }
    vm.sheet?.let { s ->
        TextSheet(stringResource(R.string.journal_title, s.title), s.text, s.loading, s.error, vm::closeSheet)
    }
    vm.smartSheet?.let { s -> SmartSheet(s, onRetry = { vm.openSmart(s.device) }, onDismiss = vm::closeSmart) }
}

data class ServiceControls(val text: String, val filter: ServiceFilter, val sort: ServiceSort)

@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = BentoType.title(14.sp), color = LocalBento.current.ink, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
}

@Composable
private fun DisksTab(state: DisksState, onSmart: (SmartDeviceRecord) -> Unit) {
    val bento = LocalBento.current
    if (state.smart.isNotEmpty()) {
        SectionTitle(stringResource(R.string.disks_smart))
        state.smart.forEach { d ->
            val open = stringResource(R.string.smart_open, d.name.removePrefix("/dev/"))
            BentoCard(
                Modifier.fillMaxWidth(),
                background = if (d.healthy) bento.calm else bento.hot,
                radius = 22.dp,
                padding = PaddingValues(14.dp),
                onClick = { onSmart(d) },
            ) {
                val fg = if (d.healthy) bento.calmFg else bento.hotFg
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.name.removePrefix("/dev/"), style = BentoType.title(), color = bento.ink, modifier = Modifier.weight(1f))
                    Text(
                        if (d.healthy) stringResource(R.string.smart_healthy) else d.state.ifBlank { stringResource(R.string.smart_unknown) },
                        style = BentoType.smallStrong,
                        color = fg,
                    )
                    if (d.temp > 0) {
                        Spacer(Modifier.width(10.dp))
                        Text(Format.temp(d.temp), style = BentoType.smallStrong, color = bento.ink)
                    }
                    Spacer(Modifier.width(6.dp))
                    Icon(BentoIcons.Chevron, contentDescription = open, tint = fg, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.height(4.dp))
                MetaText(
                    listOfNotNull(
                        d.model.ifBlank { null },
                        d.capacity.takeIf { it > 0 }?.let { Format.bytes(it) },
                        d.hours.takeIf { it > 0 }?.let { stringResource(R.string.smart_hours, it) },
                        d.cycles.takeIf { it > 0 }?.let { stringResource(R.string.smart_cycles, it) },
                    ),
                    style = BentoType.small,
                    color = fg,
                )
            }
        }
    }

    val info = state.system?.info
    val stats = state.stats
    val filesystems = buildList {
        if (stats != null && stats.diskTotalGb > 0) {
            add(Triple(info?.rootDiskName?.ifBlank { null } ?: "/", stats.diskPct, stats.diskTotalGb))
        } else if (info != null) {
            add(Triple(info.rootDiskName.ifBlank { "/" }, info.diskPct, 0.0))
        }
        stats?.extraFs?.forEach { (name, fs) -> add(Triple(name, fs.pct, fs.totalGb)) }
    }
    SectionTitle(stringResource(R.string.disks_filesystems))
    BentoCard(Modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(16.dp)) {
        filesystems.forEachIndexed { i, (mount, pct, total) ->
            if (i > 0) Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(mount, style = BentoType.smallStrong, color = bento.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                MetaText(
                    listOfNotNull(Format.pct(pct), total.takeIf { it > 0 }?.let { Format.bytes(it * 1024 * 1024 * 1024) }),
                    style = BentoType.small,
                    color = bento.mute,
                )
            }
            Spacer(Modifier.height(6.dp))
            val color = when {
                pct >= Thresholds.CRIT -> bento.hotLine
                pct >= Thresholds.WARN -> bento.warmStroke
                else -> bento.ink
            }
            UsageBar((pct / 100).toFloat(), color, Modifier.fillMaxWidth())
        }
    }
    if (stats != null) {
        SectionTitle(stringResource(R.string.disks_io))
        BentoCard(Modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(16.dp)) {
            MetaText(
                listOf(
                    stringResource(R.string.tile_disk_read, Format.diskRate(stats.diskReadBps)),
                    stringResource(R.string.tile_disk_write, Format.diskRate(stats.diskWriteBps)),
                ),
                style = BentoType.body,
                color = bento.ink,
            )
        }
    }
}

@Composable
private fun ServicesTab(
    state: DisksState,
    controls: ServiceControls,
    onText: (String) -> Unit,
    onFilter: (ServiceFilter) -> Unit,
    onSort: (ServiceSort) -> Unit,
    journal: Boolean,
    onJournal: (SystemdServiceRecord) -> Unit,
) {
    val bento = LocalBento.current
    if (state.services.isEmpty()) {
        EmptyCard(stringResource(R.string.services_empty))
        return
    }
    SearchField(controls.text, onText, stringResource(R.string.services_search))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ServiceFilter.entries.forEach { f ->
            val count = state.services.count { f.matches(it.state) }
            // Empty filters are hidden, unless the chip is the one selected.
            if (count == 0 && f != ServiceFilter.ALL && f != controls.filter) return@forEach
            val label = when (f) {
                ServiceFilter.ALL -> R.string.filter_all
                ServiceFilter.ACTIVE -> R.string.services_filter_active
                ServiceFilter.FAILED -> R.string.services_filter_failed
                ServiceFilter.INACTIVE -> R.string.services_filter_inactive
            }
            Chip(stringResource(label), f == controls.filter, { onFilter(f) }, count = count)
        }
        val sortLabels = ServiceSort.entries.map {
            it to stringResource(
                when (it) {
                    ServiceSort.NAME -> R.string.sort_name
                    ServiceSort.CPU -> R.string.metric_cpu
                    ServiceSort.MEMORY -> R.string.metric_memory
                },
            )
        }
        SortChip(sortLabels, controls.sort, sortLabels.first { it.first == controls.sort }.second, onSort)
    }

    val shown = state.services.query(controls.text, controls.filter, controls.sort)
    if (shown.isEmpty()) {
        EmptyCard(stringResource(R.string.services_no_match))
        return
    }
    val failed = shown.filter { it.state == ServiceState.FAILED }
    failed.forEach { s ->
        BentoCard(Modifier.fillMaxWidth(), background = bento.hot, radius = 22.dp, padding = PaddingValues(14.dp)) {
            Text(s.name, style = BentoType.title(), color = bento.ink)
            Text(stringResource(R.string.service_failed_line), style = BentoType.small, color = bento.hotFg)
            if (journal) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.action_journal),
                    style = BentoType.label,
                    color = bento.ink,
                    modifier = Modifier.clickable(role = Role.Button) { onJournal(s) }.padding(vertical = 6.dp),
                )
            }
        }
    }
    val others = shown.filter { it.state != ServiceState.FAILED }
    if (others.isEmpty()) return
    CountTitle(stringResource(R.string.services_count), others.size, Modifier.padding(start = 4.dp, top = 6.dp))
    BentoCard(Modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 6.dp)) {
        others.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = bento.track, modifier = Modifier.padding(horizontal = 16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(if (journal) Modifier.clickable(role = Role.Button) { onJournal(s) } else Modifier)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDot(
                    when (s.state) {
                        ServiceState.ACTIVE, ServiceState.RELOADING -> bento.ok
                        ServiceState.ACTIVATING, ServiceState.DEACTIVATING -> bento.warn
                        ServiceState.FAILED -> bento.down
                        ServiceState.INACTIVE -> bento.idle
                    },
                )
                Spacer(Modifier.width(10.dp))
                Text(s.name, style = BentoType.smallStrong, color = bento.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                MetaText(
                    listOfNotNull(
                        s.cpu.takeIf { it > 0 }?.let { Format.pct(it) },
                        s.memory.takeIf { it > 0 }?.let { Format.memory(it) },
                    ),
                    style = BentoType.small,
                    color = bento.mute,
                )
            }
        }
    }
}

@Composable
private fun SensorsTab(state: DisksState) {
    val stats = state.stats
    if (stats == null || (stats.temperatures.isEmpty() && stats.fans.isEmpty() && stats.battery.isEmpty())) {
        EmptyCard(stringResource(R.string.sensors_empty))
        return
    }
    if (stats.temperatures.isNotEmpty()) {
        SectionTitle(stringResource(R.string.tile_temperatures))
        KeyValueCard(stats.temperatures.entries.sortedByDescending { it.value }.map { it.key to Format.temp(it.value) })
    }
    if (stats.fans.isNotEmpty()) {
        SectionTitle(stringResource(R.string.sensors_fans))
        KeyValueCard(stats.fans.entries.map { it.key to stringResource(R.string.tile_fan, it.value) })
    }
    stats.battery.getOrNull(0)?.let { pct ->
        SectionTitle(stringResource(R.string.tile_battery))
        KeyValueCard(listOf(stringResource(R.string.tile_battery) to "$pct %"))
    }
}

@Composable
internal fun KeyValueCard(rows: List<Pair<String, String>>) {
    val bento = LocalBento.current
    BentoCard(Modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 6.dp)) {
        rows.forEachIndexed { i, (k, v) ->
            if (i > 0) HorizontalDivider(color = bento.track, modifier = Modifier.padding(horizontal = 16.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(k, style = BentoType.small, color = bento.mute, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(v, style = BentoType.smallStrong, color = bento.ink)
            }
        }
    }
}
