package app.matthieu.beszelservermonitor.ui.screens.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import app.matthieu.beszelservermonitor.data.model.AlertHistoryRecord
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.AlertSpec
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.ui.FloatingNavClearance
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.WhileVisible
import app.matthieu.beszelservermonitor.ui.alertCurrentValue
import app.matthieu.beszelservermonitor.ui.alertLabel
import app.matthieu.beszelservermonitor.ui.alertRuleText
import app.matthieu.beszelservermonitor.ui.alertTitle
import app.matthieu.beszelservermonitor.ui.alertUnit
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.BentoIcons
import app.matthieu.beszelservermonitor.ui.components.ChipRow
import app.matthieu.beszelservermonitor.ui.components.EmptyCard
import app.matthieu.beszelservermonitor.ui.components.ErrorCard
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.components.ScreenTitle
import app.matthieu.beszelservermonitor.ui.components.StatusDot
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class AlertsState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val alerts: List<AlertRecord> = emptyList(),
    val history: List<AlertHistoryRecord> = emptyList(),
    val systems: Map<String, SystemRecord> = emptyMap(),
) {
    val active get() = alerts.filter { it.triggered }
    val resolvedToday: List<AlertHistoryRecord>
        get() {
            val today = LocalDate.now()
            return history.filter { h ->
                val resolved = Format.parseDate(h.resolved) ?: return@filter false
                resolved.atZone(ZoneId.systemDefault()).toLocalDate() == today
            }
        }

    /** When an active alert started: its open history entry. */
    fun since(alert: AlertRecord): Instant? =
        history.firstOrNull { it.alertId == alert.id && it.resolved.isBlank() }?.let { Format.parseDate(it.created) }
            ?: Format.parseDate(alert.updated)
}

class AlertsViewModel(private val repo: BeszelRepository) : ViewModel() {
    var state by mutableStateOf(AlertsState())
        private set

    /** The rule editor; a change reloads the rules in case realtime events are late or off. */
    val editor = AlertEditor(repo, viewModelScope) {
        state = state.copy(alerts = repo.alerts())
    }

    fun refresh(pull: Boolean = false) {
        viewModelScope.launch { load(pull) }
    }

    private suspend fun load(pull: Boolean = false) {
        state = state.copy(refreshing = pull, error = null)
        try {
            coroutineScope {
                val alerts = async { repo.alerts() }
                val history = async { runCatching { repo.alertHistory() }.getOrDefault(emptyList()) }
                val systems = async { repo.systems() }
                val alertsResult = alerts.await()
                val historyResult = history.await()
                val systemsResult = systems.await().associateBy { it.id }
                state = state.copy(
                    loading = false,
                    refreshing = false,
                    alerts = alertsResult,
                    history = historyResult,
                    systems = systemsResult,
                )
            }
        } catch (e: Exception) {
            state = state.copy(loading = false, refreshing = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    suspend fun observe() = coroutineScope {
        load()
        launch {
            repo.live("alerts").collect { event ->
                val record = repo.decode(event, AlertRecord.serializer()) ?: return@collect
                val list = state.alerts.filterNot { it.id == record.id }
                state = state.copy(alerts = if (event.action == "delete") list else list + record)
            }
        }
        launch {
            repo.live("alerts_history").collect { event ->
                val record = repo.decode(event, AlertHistoryRecord.serializer()) ?: return@collect
                val list = state.history.filterNot { it.id == record.id }
                state = state.copy(history = if (event.action == "delete") list else (listOf(record) + list).sortedByDescending { it.created })
            }
        }
        launch {
            repo.live("systems").collect { event ->
                val record = repo.decode(event, SystemRecord.serializer()) ?: return@collect
                state = state.copy(systems = state.systems + (record.id to record))
            }
        }
    }
}

@Composable
fun AlertsScreen(onSystem: (String) -> Unit) {
    val vm = appViewModel { AlertsViewModel(it.repository) }
    val state = vm.state
    val bento = LocalBento.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    WhileVisible(vm) { vm.observe() }

    val active = state.active
    val resolvedToday = state.resolvedToday
    val tabs = listOf(
        stringResource(R.string.alerts_tab_active),
        stringResource(R.string.alerts_tab_history),
        stringResource(R.string.alerts_tab_rules),
    )

    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = FloatingNavClearance),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                ScreenTitle(
                    stringResource(R.string.alerts_title),
                    listOf(
                        pluralStringResource(R.plurals.alerts_active, active.size, active.size),
                        pluralStringResource(R.plurals.alerts_resolved_today, resolvedToday.size, resolvedToday.size),
                    ),
                )
            }
            item { ChipRow(tabs, tab, { tab = it }, Modifier.padding(horizontal = 16.dp), counts = listOf(active.size)) }
            when {
                state.loading -> item { Box(Modifier.height(300.dp)) { Loading() } }
                state.error != null && state.alerts.isEmpty() -> item {
                    ErrorCard(state.error, { vm.refresh() }, Modifier.padding(horizontal = 16.dp))
                }
                tab == 0 -> {
                    if (active.isEmpty()) {
                        item { EmptyCard(stringResource(R.string.alerts_none_active), Modifier.padding(horizontal = 16.dp)) }
                    }
                    items(active.sortedByDescending { state.since(it) }, key = { it.id }) { alert ->
                        ActiveAlertCard(alert, state) { onSystem(alert.system) }
                    }
                    if (resolvedToday.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.alerts_resolved_today)) }
                        item { HistoryCard(resolvedToday, state) }
                    }
                    item { RulesSummary(state.alerts.size) { tab = 2 } }
                }
                tab == 1 -> {
                    if (state.history.isEmpty()) {
                        item { EmptyCard(stringResource(R.string.alerts_history_empty), Modifier.padding(horizontal = 16.dp)) }
                    } else {
                        item { HistoryCard(state.history, state) }
                    }
                }
                else -> {
                    item { AllSystemsCard { vm.editor.open(null) } }
                    if (state.alerts.isEmpty()) {
                        item { EmptyCard(stringResource(R.string.alerts_rules_empty), Modifier.padding(horizontal = 16.dp)) }
                    }
                    state.alerts.groupBy { it.system }
                        .toList()
                        .sortedBy { (id, _) -> state.systems[id]?.name?.lowercase() ?: id }
                        .forEach { (systemId, rules) ->
                            item(key = "rules-$systemId") {
                                RulesCard(state.systems[systemId]?.name ?: systemId, rules) { vm.editor.open(systemId) }
                            }
                        }
                    val withoutRules = state.systems.values
                        .filter { s -> state.alerts.none { it.system == s.id } }
                        .sortedBy { it.name.lowercase() }
                    if (withoutRules.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.alerts_rules_without)) }
                        item(key = "without-rules") { SystemsWithoutRules(withoutRules) { vm.editor.open(it) } }
                    }
                    item {
                        Text(
                            stringResource(R.string.alerts_rules_tap_hint),
                            style = BentoType.small,
                            color = bento.mute,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                }
            }
        }
    }
    AlertEditorSheet(vm.editor)
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = BentoType.title(14.sp), color = LocalBento.current.ink, modifier = Modifier.padding(start = 20.dp, top = 6.dp))
}

@Composable
private fun ActiveAlertCard(alert: AlertRecord, state: AlertsState, onOpen: () -> Unit) {
    val bento = LocalBento.current
    val system = state.systems[alert.system]
    val isStatus = alert.name == "Status"
    // Kinds without a threshold (offline, unhealthy container, failed service) show how long it lasts.
    val isState = AlertSpec.of(alert.name)?.hasThreshold == false
    val bg = if (isStatus) bento.hot else bento.warm
    val fg = if (isStatus) bento.hotFg else bento.warmFg
    val since = state.since(alert)
    val unit = alertUnit(alert.name)
    val value: Pair<String, String> = if (isState) {
        val (n, u) = Format.since(since).split(" ").let { it[0] to it.getOrElse(1) { "" } }
        n to u
    } else {
        (alertCurrentValue(alert.name, system)?.let { Format.decimal(it, if (unit == "%" || unit == "°C") 0 else 1) } ?: "—") to unit
    }
    val title = listOf(system?.name ?: alert.system, stringResource(alertLabel(alert.name)))
    val detail = when {
        isStatus -> listOf(stringResource(R.string.alert_down_since, since?.let { Format.time(it) } ?: "—"))
        else -> listOf(alertRuleText(alert.name, alert.value, alert.min), stringResource(R.string.alert_since, Format.since(since)))
    }
    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), background = bg, dashed = if (isStatus) bento.hotLine else null, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                MetaText(title, style = BentoType.title(), color = bento.ink, maxLines = 2)
                MetaText(detail, style = BentoType.small, color = fg)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                buildAnnotatedString {
                    append(value.first)
                    withStyle(SpanStyle(fontSize = 14.sp)) { append(" " + value.second) }
                },
                style = BentoType.display(32.sp),
                color = bento.ink,
            )
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(bento.inv)
                .clickable(role = Role.Button, onClick = onOpen)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(stringResource(R.string.action_open_system), style = BentoType.label, color = bento.invInk)
        }
    }
}

@Composable
private fun HistoryCard(history: List<AlertHistoryRecord>, state: AlertsState) {
    val bento = LocalBento.current
    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 6.dp)) {
        history.forEachIndexed { i, h ->
            if (i > 0) HorizontalDivider(color = bento.track, modifier = Modifier.padding(horizontal = 16.dp))
            val created = Format.parseDate(h.created)
            val resolved = Format.parseDate(h.resolved)
            // A reboot is a moment, saved as already resolved: no end nor duration to show.
            val moment = h.name == AlertSpec.REBOOT
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (resolved == null) bento.down else bento.ok)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    MetaText(
                        listOf(state.systems[h.system]?.name ?: h.system, stringResource(alertLabel(h.name))),
                        style = BentoType.smallStrong,
                        color = bento.ink,
                        maxLines = 1,
                    )
                    Text(
                        listOfNotNull(created?.let { Format.dateTime(it) }, resolved?.takeUnless { moment }?.let { "→ " + Format.time(it) }).joinToString(" "),
                        style = BentoType.small,
                        color = bento.mute,
                    )
                }
                Text(
                    when {
                        moment -> ""
                        created != null && resolved != null -> Format.duration(created, resolved)
                        resolved == null -> stringResource(R.string.alert_ongoing)
                        else -> ""
                    },
                    style = BentoType.small,
                    color = bento.mute,
                )
            }
        }
    }
}

@Composable
private fun RulesSummary(count: Int, onClick: () -> Unit) {
    val bento = LocalBento.current
    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp, onClick = onClick) {
        Text(pluralStringResource(R.plurals.alerts_rules_count, count, count), style = BentoType.title(), color = bento.ink)
        Text(stringResource(R.string.alerts_rules_hint), style = BentoType.small, color = bento.mute)
    }
}

@Composable
private fun RulesCard(systemName: String, rules: List<AlertRecord>, onEdit: () -> Unit) {
    val bento = LocalBento.current
    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 10.dp), onClick = onEdit) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(systemName, style = BentoType.title(), color = bento.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.action_edit), style = BentoType.label, color = bento.mute)
            Icon(BentoIcons.Chevron, contentDescription = null, tint = bento.mute, modifier = Modifier.size(18.dp))
        }
        val order = AlertSpec.ALL.map { it.name }
        rules.sortedBy { r -> order.indexOf(r.name).let { if (it < 0) Int.MAX_VALUE else it } }.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (r.triggered) bento.warn else bento.ok)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(alertTitle(r.name)), style = BentoType.smallStrong, color = bento.ink, modifier = Modifier.weight(1f))
                Text(alertRuleText(r.name, r.value, r.min), style = BentoType.small, color = bento.mute)
            }
        }
    }
}

@Composable
private fun AllSystemsCard(onClick: () -> Unit) {
    val bento = LocalBento.current
    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), background = bento.inv, radius = 22.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.alerts_rules_all), style = BentoType.title(), color = bento.invInk)
                Text(stringResource(R.string.alerts_rules_all_hint), style = BentoType.small, color = bento.invInk.copy(alpha = 0.75f))
            }
            Icon(BentoIcons.Plus, contentDescription = null, tint = bento.invInk, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun SystemsWithoutRules(systems: List<SystemRecord>, onEdit: (String) -> Unit) {
    val bento = LocalBento.current
    BentoCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), radius = 22.dp, padding = PaddingValues(vertical = 6.dp)) {
        systems.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = bento.track, modifier = Modifier.padding(horizontal = 16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = { onEdit(s.id) })
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(s.name.ifBlank { s.id }, style = BentoType.smallStrong, color = bento.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.alerts_rules_add), style = BentoType.label, color = bento.mute)
                Icon(BentoIcons.Chevron, contentDescription = null, tint = bento.mute, modifier = Modifier.size(18.dp))
            }
        }
    }
}
