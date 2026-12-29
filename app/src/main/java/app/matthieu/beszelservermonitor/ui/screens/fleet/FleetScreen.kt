package app.matthieu.beszelservermonitor.ui.screens.fleet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.matthieu.beszelservermonitor.data.local.FleetPrefs
import app.matthieu.beszelservermonitor.data.local.FleetSortKey
import app.matthieu.beszelservermonitor.data.local.FleetView
import app.matthieu.beszelservermonitor.data.local.SessionStore
import app.matthieu.beszelservermonitor.ui.components.Chip
import app.matthieu.beszelservermonitor.ui.components.IconChip
import app.matthieu.beszelservermonitor.ui.components.SearchField
import app.matthieu.beszelservermonitor.ui.components.SortChip
import app.matthieu.beszelservermonitor.ui.components.SquareIconButton
import kotlinx.coroutines.flow.Flow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.ContainerHealth
import app.matthieu.beszelservermonitor.data.model.ContainerRecord
import app.matthieu.beszelservermonitor.data.model.SystemInfo
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStatus
import app.matthieu.beszelservermonitor.ui.FloatingNavClearance
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.Level
import app.matthieu.beszelservermonitor.ui.WhileVisible
import app.matthieu.beszelservermonitor.ui.alertLabel
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.barColor
import app.matthieu.beszelservermonitor.ui.byUrgency
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.BentoIcons
import app.matthieu.beszelservermonitor.ui.components.EmptyCard
import app.matthieu.beszelservermonitor.ui.components.ErrorCard
import app.matthieu.beszelservermonitor.ui.components.LineChart
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.components.ScreenTitle
import app.matthieu.beszelservermonitor.ui.level
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import app.matthieu.beszelservermonitor.ui.tile
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

data class FleetState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val systems: List<SystemRecord> = emptyList(),
    val alerts: List<AlertRecord> = emptyList(),
    val containers: List<ContainerRecord> = emptyList(),
    /** CPU of the last hour for the featured (most urgent) system. */
    val featuredCpu: List<Float?> = emptyList(),
    val featuredId: String? = null,
    val lastUpdate: Instant? = null,
)

class FleetViewModel(private val repo: BeszelRepository, private val store: SessionStore) : ViewModel() {
    var state by mutableStateOf(FleetState())
        private set

    /** View, sort and table columns, kept between launches. */
    val prefs: Flow<FleetPrefs> = store.fleetPrefs

    fun savePrefs(value: FleetPrefs) {
        viewModelScope.launch { store.setFleetPrefs(value) }
    }

    val hubHost: String get() = repo.hubHost
    val isDemo: Boolean get() = repo.isDemo

    fun refresh(pull: Boolean = false) {
        viewModelScope.launch { load(pull) }
    }

    private suspend fun load(pull: Boolean = false) {
        state = state.copy(refreshing = pull, error = null)
        try {
            coroutineScope {
                val systems = async { repo.systems() }
                val alerts = async { runCatching { repo.alerts() }.getOrDefault(emptyList()) }
                val containers = async { runCatching { repo.containers() }.getOrDefault(emptyList()) }
                val systemsResult = systems.await()
                val alertsResult = alerts.await()
                val containersResult = containers.await()
                state = state.copy(
                    loading = false,
                    refreshing = false,
                    systems = systemsResult,
                    alerts = alertsResult,
                    containers = containersResult,
                    lastUpdate = Instant.now(),
                )
            }
            loadFeatured()
        } catch (e: Exception) {
            state = state.copy(loading = false, refreshing = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun loadFeatured() {
        val featured = featured(state) ?: return
        val points = try {
            repo.stats(featured.id, ChartRange.H1)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FleetViewModel", "featured stats failed", e)
            return
        }
        state = state.copy(featuredId = featured.id, featuredCpu = points.takeLast(30).map { it.stats.cpu.toFloat() })
    }

    /** Realtime updates while the screen is visible. */
    suspend fun observe() = coroutineScope {
        load()
        launch {
            repo.live("systems").collect { event ->
                val record = repo.decode(event, SystemRecord.serializer()) ?: return@collect
                val list = state.systems.filterNot { it.id == record.id }
                state = state.copy(
                    systems = if (event.action == "delete") list else list + record,
                    lastUpdate = Instant.now(),
                )
            }
        }
        launch {
            repo.live("alerts").collect { event ->
                val record = repo.decode(event, AlertRecord.serializer()) ?: return@collect
                val list = state.alerts.filterNot { it.id == record.id }
                state = state.copy(alerts = if (event.action == "delete") list else list + record)
            }
        }
        launch {
            repo.live("containers").collect { event ->
                val record = repo.decode(event, ContainerRecord.serializer()) ?: return@collect
                val list = state.containers.filterNot { it.id == record.id && it.system == record.system }
                state = state.copy(containers = if (event.action == "delete") list else list + record)
            }
        }
        launch {
            // The featured sparkline follows the 1-minute aggregates.
            while (true) {
                delay(60_000)
                loadFeatured()
            }
        }
    }

    companion object {
        fun featured(state: FleetState): SystemRecord? =
            state.systems.byUrgency(state.alerts).firstOrNull { it.status == SystemStatus.UP }
    }
}

@Composable
fun FleetScreen(onSystem: (String) -> Unit, onAlerts: () -> Unit, onContainers: () -> Unit) {
    val vm = appViewModel { FleetViewModel(it.repository, it.store) }
    val state = vm.state
    val prefs by vm.prefs.collectAsStateWithLifecycle(FleetPrefs())
    WhileVisible(vm) { vm.observe() }

    var text by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FleetFilter.ALL) }
    var pickedTags by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var picker by rememberSaveable { mutableStateOf(false) }
    val tags = FleetTag.of(state.systems)
    // A picked tag that no system has any more stops filtering: its chip is gone.
    val activeTags = tags.map { it.key }.filter { it in pickedTags }.toSet()
    val query = FleetQuery(text, filter, prefs.sort, prefs.descending, activeTags)
    val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val maxColumns = maxFleetColumns(windowWidth)

    // The fleet is the start screen: back first clears the search and filter, then leaves the app.
    BackHandler(enabled = text.isNotEmpty() || query.isFiltered) {
        text = ""
        filter = FleetFilter.ALL
        pickedTags = emptyList()
    }

    val now by produceState(Instant.now()) {
        while (true) {
            delay(1_000); value = Instant.now()
        }
    }

    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding().imePadding(), contentPadding = PaddingValues(bottom = FloatingNavClearance)) {
            item {
                val updated = state.lastUpdate?.let { stringResource(R.string.fleet_updated, Format.since(it, now)) }
                ScreenTitle(
                    title = stringResource(R.string.fleet_title),
                    subtitle = listOfNotNull(if (vm.isDemo) stringResource(R.string.demo_hub) else vm.hubHost.ifBlank { null }, updated),
                    trailing = if (state.systems.isEmpty()) null else ({
                        val list = prefs.view == FleetView.LIST
                        SquareIconButton(
                            if (list) BentoIcons.Fleet else BentoIcons.List,
                            stringResource(if (list) R.string.fleet_view_tiles else R.string.fleet_view_list),
                            { vm.savePrefs(prefs.copy(view = if (list) FleetView.TILES else FleetView.LIST)) },
                        )
                    }),
                )
            }
            when {
                state.loading -> item { Box(Modifier.height(320.dp)) { Loading() } }
                state.error != null && state.systems.isEmpty() -> item {
                    ErrorCard(state.error, onRetry = { vm.refresh() }, modifier = Modifier.padding(16.dp))
                }
                state.systems.isEmpty() -> item {
                    EmptyCard(stringResource(R.string.fleet_empty), Modifier.padding(16.dp))
                }
                else -> {
                    // Same order as the containers: summary of everything, then search, filters and results.
                    item { Hero(state, onAlerts) }
                    item { SearchField(text, { text = it }, stringResource(R.string.fleet_search), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) }
                    item {
                        Controls(
                            state.systems,
                            query,
                            prefs,
                            onFilter = { filter = it },
                            onSort = { key -> query.sortedBy(key).let { vm.savePrefs(prefs.copy(sort = it.sort, descending = it.descending)) } },
                            onColumns = { picker = true },
                        )
                    }
                    if (tags.isNotEmpty()) item {
                        TagChips(tags, activeTags) { key -> pickedTags = if (key in activeTags) pickedTags - key else pickedTags + key }
                    }
                    val shown = query.apply(state.systems, state.alerts)
                    when {
                        shown.isEmpty() -> item { EmptyCard(stringResource(R.string.fleet_no_match), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) }
                        prefs.view == FleetView.LIST -> item {
                            FleetTable(
                                shown,
                                state.alerts,
                                prefs.columns.take(maxColumns),
                                query,
                                now,
                                onSort = { key -> query.sortedBy(key).let { vm.savePrefs(prefs.copy(sort = it.sort, descending = it.descending)) } },
                                onSystem = onSystem,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
                            )
                        }
                        else -> item { Tiles(state, shown, featured = query.isDefault, now, onSystem) }
                    }
                    // A search or a filter is about systems: the containers summary would only be in the way.
                    if (!query.isFiltered && state.containers.isNotEmpty()) item { ContainersCard(state.containers, onContainers) }
                }
            }
        }
    }
    if (picker) {
        ColumnPickerSheet(
            prefs.columns.take(maxColumns),
            maxColumns,
            onChange = { vm.savePrefs(prefs.copy(columns = it)) },
            onDismiss = { picker = false },
        )
    }
}

/** Status filters with their counts, the sort menu and, in the table view, the column picker. */
@Composable
private fun Controls(
    systems: List<SystemRecord>,
    query: FleetQuery,
    prefs: FleetPrefs,
    onFilter: (FleetFilter) -> Unit,
    onSort: (FleetSortKey) -> Unit,
    onColumns: () -> Unit,
) {
    val counts = systems.groupingBy { it.status }.eachCount()
    Row(
        Modifier.padding(top = 12.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FleetFilter.entries.forEach { f ->
            val count = if (f.status == null) systems.size else counts[f.status] ?: 0
            // Empty statuses are hidden, unless the chip is the one selected.
            if (count == 0 && f != FleetFilter.ALL && f != query.filter) return@forEach
            val label = when (f) {
                FleetFilter.ALL -> R.string.filter_all
                FleetFilter.UP -> R.string.fleet_filter_up
                FleetFilter.DOWN -> R.string.fleet_filter_down
                FleetFilter.PAUSED -> R.string.fleet_filter_paused
                FleetFilter.PENDING -> R.string.fleet_filter_pending
            }
            Chip(stringResource(label), f == query.filter, { onFilter(f) }, count = count)
        }
        val keys = buildList {
            addAll(listOf(FleetSortKey.URGENCY, FleetSortKey.NAME, FleetSortKey.CPU, FleetSortKey.MEMORY, FleetSortKey.DISK))
            if (prefs.view == FleetView.LIST) prefs.columns.forEach { if (it.sort !in this) add(it.sort) }
            if (query.sort !in this) add(query.sort)
        }
        SortChip(
            options = keys.map { it to stringResource(sortLabel(it)) },
            selected = query.sort,
            label = stringResource(sortLabel(query.sort)) + sortArrow(query, query.sort),
            onSelect = onSort,
        )
        if (prefs.view == FleetView.LIST) IconChip(BentoIcons.Columns, stringResource(R.string.fleet_columns), onColumns)
    }
}

/** Tags of the fleet (Beszel 0.22+); several can be on, and a system with any of them is shown. */
@Composable
private fun TagChips(tags: List<FleetTag>, selected: Set<String>, onToggle: (String) -> Unit) {
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tags.forEach { tag -> Chip("#${tag.name}", tag.key in selected, { onToggle(tag.key) }, count = tag.count) }
    }
}

@Composable
private fun Hero(state: FleetState, onAlerts: () -> Unit) {
    val bento = LocalBento.current
    val systems = state.systems.byUrgency(state.alerts)
    val active = systems.count { it.status != SystemStatus.PAUSED }
    val up = systems.count { it.status == SystemStatus.UP }
    val triggered = state.alerts.count { it.triggered }
    val levels = systems.map { it.level(state.alerts) }
    val description = stringResource(
        R.string.fleet_health_a11y,
        levels.count { it == Level.OK },
        levels.count { it == Level.WARN || it == Level.CRIT },
        levels.count { it == Level.DOWN },
    )

    BentoCard(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp).fillMaxWidth().border(1.dp, bento.heroLine, RoundedCornerShape(24.dp)),
        background = bento.hero,
        padding = PaddingValues(18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    buildAnnotatedString {
                        append(up.toString())
                        withStyle(SpanStyle(color = bento.heroMute)) { append("/$active") }
                    },
                    style = BentoType.display(40.sp),
                    color = bento.heroInk,
                )
                Text(pluralStringResource(R.plurals.fleet_responding, up), style = BentoType.small.copy(fontSize = 13.sp), color = bento.heroMute)
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (triggered > 0) bento.accent else bento.heroLine)
                    .clickable(role = Role.Button, onClick = onAlerts)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    if (triggered > 0) pluralStringResource(R.plurals.fleet_alerts_button, triggered, triggered) else stringResource(R.string.fleet_no_alert),
                    style = BentoType.label,
                    color = if (triggered > 0) bento.onAccent else bento.heroInk,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().semantics { contentDescription = description },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            levels.forEach { level ->
                Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(level.barColor(bento)))
            }
        }
    }
}

@Composable
private fun Tiles(state: FleetState, systems: List<SystemRecord>, featured: Boolean, now: Instant, onSystem: (String) -> Unit) {
    // The big tile with its chart belongs to design C's default order; a search or a sort shows a plain grid.
    val featured = if (featured) FleetViewModel.featured(state) else null
    val others = systems.filter { it.id != featured?.id }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var rest = others
        if (featured != null) {
            Row(Modifier.fillMaxWidth().height(246.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FeaturedTile(featured, state, Modifier.weight(1f).fillMaxHeight()) { onSystem(featured.id) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rest.take(2).forEach { SystemTile(it, state.alerts, now, Modifier.weight(1f)) { onSystem(it.id) } }
                    if (rest.size < 2) Spacer(Modifier.weight((2 - rest.size).toFloat()))
                }
            }
            rest = rest.drop(2)
        }
        rest.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(118.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { SystemTile(it, state.alerts, now, Modifier.weight(1f)) { onSystem(it.id) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FeaturedTile(system: SystemRecord, state: FleetState, modifier: Modifier, onClick: () -> Unit) {
    val bento = LocalBento.current
    val colors = system.level(state.alerts).tile(bento)
    val info = system.info
    val alert = state.alerts.firstOrNull { it.system == system.id && it.triggered && it.name != "Status" }
    val reason = when {
        alert != null -> stringResource(R.string.fleet_alert_reason, stringResource(alertLabel(alert.name)), Format.decimal(alert.value, 0))
        else -> stringResource(R.string.fleet_uptime, Format.uptime(info.uptimeSeconds))
    }
    BentoCard(modifier, background = colors.bg, onClick = onClick) {
        Text(system.name, style = BentoType.title(16.sp), color = bento.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(reason, style = BentoType.small, color = colors.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        if (state.featuredId == system.id && state.featuredCpu.size > 1) {
            LineChart(
                series = listOf(state.featuredCpu),
                colors = listOf(if (colors.bg == bento.warm) bento.warmStroke else colors.fg),
                gridColor = Color.Transparent,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                description = stringResource(R.string.chart_cpu_hour),
            )
        }
        Spacer(Modifier.weight(1f))
        BigValue(info.cpu)
        MetaText(listOf(stringResource(R.string.metric_cpu), fullerUsage(info)), style = BentoType.small, color = colors.fg)
    }
}

@Composable
private fun BigValue(pct: Double, size: Int = 40) {
    val bento = LocalBento.current
    Text(
        buildAnnotatedString {
            append(Format.decimal(pct, 0))
            withStyle(SpanStyle(fontSize = (size / 2).sp)) { append("%") }
        },
        style = BentoType.display(size.sp),
        color = bento.ink,
    )
}

/** Next to the CPU, the fuller of memory and disk: the one that can explain the tile's colour. */
@Composable
private fun fullerUsage(info: SystemInfo): String =
    if (info.diskPct > info.memPct) {
        stringResource(R.string.fleet_disk, Format.pct(info.diskPct))
    } else {
        stringResource(R.string.fleet_ram, Format.pct(info.memPct))
    }

@Composable
private fun SystemTile(system: SystemRecord, alerts: List<AlertRecord>, now: Instant, modifier: Modifier, onClick: () -> Unit) {
    val bento = LocalBento.current
    val level = system.level(alerts)
    val colors = level.tile(bento)
    val info = system.info
    val (big, sub) = when (system.status) {
        SystemStatus.DOWN -> Format.since(Format.parseDate(system.updated), now) to listOf(stringResource(R.string.status_down))
        SystemStatus.PAUSED -> "—" to listOf(stringResource(R.string.status_paused))
        SystemStatus.PENDING -> "…" to listOf(stringResource(R.string.status_pending))
        SystemStatus.UP -> Format.pct(info.cpu) to listOf(stringResource(R.string.metric_cpu), fullerUsage(info))
    }
    BentoCard(
        modifier.fillMaxWidth().fillMaxHeight(),
        background = colors.bg,
        dashed = colors.dashed,
        padding = PaddingValues(14.dp),
        onClick = onClick,
    ) {
        Text(system.name, style = BentoType.title(), color = bento.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Text(big, style = BentoType.display(28.sp), color = bento.ink, maxLines = 1)
        MetaText(sub, style = BentoType.small, color = colors.fg, maxLines = 1)
    }
}

@Composable
private fun ContainersCard(containers: List<ContainerRecord>, onClick: () -> Unit) {
    val bento = LocalBento.current
    val unhealthy = containers.filter { it.health == ContainerHealth.UNHEALTHY }
    val failed = containers.filter { it.isCrashed }
    val running = containers.count { it.isRunning }
    val problems = unhealthy.map { stringResource(R.string.container_unhealthy_name, it.name) } +
        failed.map { stringResource(R.string.container_failed_name, it.name) }
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(bento.surf)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(BentoIcons.Containers, contentDescription = null, tint = bento.ink, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(pluralStringResource(R.plurals.containers_count, running, running), style = BentoType.title(), color = bento.ink)
            Text(
                if (problems.isEmpty()) stringResource(R.string.containers_all_healthy) else problems.joinToString(),
                style = BentoType.small,
                color = if (problems.isEmpty()) bento.mute else bento.hotFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(BentoIcons.Chevron, contentDescription = null, tint = bento.mute, modifier = Modifier.size(18.dp))
    }
}
