package app.matthieu.beszelservermonitor.ui.screens.containers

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.local.SessionStore
import app.matthieu.beszelservermonitor.data.model.ContainerHealth
import app.matthieu.beszelservermonitor.data.model.ContainerRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.ui.FloatingNavClearance
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.WhileVisible
import app.matthieu.beszelservermonitor.ui.appViewModel
import app.matthieu.beszelservermonitor.ui.components.BentoCard
import app.matthieu.beszelservermonitor.ui.components.BentoIcons
import app.matthieu.beszelservermonitor.ui.components.ChipRow
import app.matthieu.beszelservermonitor.ui.components.CountTitle
import app.matthieu.beszelservermonitor.ui.components.DetailHeader
import app.matthieu.beszelservermonitor.ui.components.EmptyCard
import app.matthieu.beszelservermonitor.ui.components.ErrorCard
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.components.MetaText
import app.matthieu.beszelservermonitor.ui.components.ScreenTitle
import app.matthieu.beszelservermonitor.ui.components.SearchField
import app.matthieu.beszelservermonitor.ui.components.StatusDot
import app.matthieu.beszelservermonitor.ui.components.TextSheet
import app.matthieu.beszelservermonitor.ui.screens.disks.LogSheet
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

data class ContainersState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val containers: List<ContainerRecord> = emptyList(),
    val systems: Map<String, SystemRecord> = emptyMap(),
)

class ContainersViewModel(
    private val repo: BeszelRepository,
    private val store: SessionStore,
    private val systemId: String?,
) : ViewModel() {
    var state by mutableStateOf(ContainersState())
        private set
    var sheet by mutableStateOf<LogSheet?>(null)
        private set

    val byStack: Flow<Boolean> = store.containersByStack

    fun setByStack(value: Boolean) {
        viewModelScope.launch { store.setContainersByStack(value) }
    }

    fun refresh(pull: Boolean = false) {
        viewModelScope.launch { load(pull) }
    }

    private suspend fun load(pull: Boolean = false) {
        state = state.copy(refreshing = pull, error = null)
        try {
            coroutineScope {
                val containers = async { repo.containers(systemId) }
                val systems = async { repo.systems() }
                val containersResult = containers.await()
                val systemsResult = systems.await().associateBy { it.id }
                state = state.copy(
                    loading = false,
                    refreshing = false,
                    containers = containersResult,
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
            repo.live("containers").collect { event ->
                val record = repo.decode(event, ContainerRecord.serializer()) ?: return@collect
                if (systemId != null && record.system != systemId) return@collect
                val list = state.containers.filterNot { it.id == record.id && it.system == record.system }
                state = state.copy(containers = if (event.action == "delete") list else list + record)
            }
        }
    }

    fun openLogs(c: ContainerRecord) = openSheet(c.name) { repo.containerLogs(c.system, c.id) }

    fun openDetails(c: ContainerRecord) = openSheet(c.name) { prettyJson(repo.containerInfo(c.system, c.id)) }

    private fun openSheet(title: String, fetch: suspend () -> String) {
        sheet = LogSheet(title)
        viewModelScope.launch {
            sheet = try {
                LogSheet(title, loading = false, text = fetch())
            } catch (e: Exception) {
                LogSheet(title, loading = false, error = e.message)
            }
        }
    }

    fun closeSheet() {
        sheet = null
    }

    private fun prettyJson(raw: String): String = runCatching {
        val pretty = Json { prettyPrint = true }
        pretty.encodeToString(JsonElement.serializer(), Json.parseToJsonElement(raw))
    }.getOrDefault(raw)
}

@Composable
fun ContainersScreen(systemId: String?, onBack: (() -> Unit)?) {
    val vm = appViewModel { ContainersViewModel(it.repository, it.store, systemId) }
    val state = vm.state
    val bento = LocalBento.current
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    WhileVisible(vm) { vm.observe() }

    // Without any stack (none in use, or a hub before 0.22) there is nothing to choose.
    val hasStacks = state.containers.any { it.stack.isNotEmpty() }
    val stackPref by vm.byStack.collectAsStateWithLifecycle(false)
    val byStack = hasStacks && stackPref
    val filtered = state.containers.filter { it.matches(query, state.systems) }
    val groups = filtered.grouped(state.systems, byStack)
    val systemCount = filtered.distinctBy { it.system }.size

    val healthy = state.containers.count { it.isRunning && !it.hasProblem }
    val unhealthy = state.containers.count { it.health == ContainerHealth.UNHEALTHY }
    val stopped = state.containers.count { !it.isRunning }

    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = if (onBack == null) FloatingNavClearance else 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                val systemName = systemId?.let { state.systems[it]?.name }
                if (onBack != null) {
                    DetailHeader(stringResource(R.string.containers_title), listOfNotNull(systemName), onBack)
                } else {
                    ScreenTitle(
                        stringResource(R.string.containers_title),
                        listOf(pluralStringResource(R.plurals.containers_subtitle, systemCount, systemCount)),
                    )
                }
            }
            when {
                state.loading -> item { Box(Modifier.height(300.dp)) { Loading() } }
                state.error != null && state.containers.isEmpty() -> item {
                    ErrorCard(state.error, { vm.refresh() }, Modifier.padding(horizontal = 16.dp))
                }
                state.containers.isEmpty() -> item { EmptyCard(stringResource(R.string.containers_empty), Modifier.padding(horizontal = 16.dp)) }
                else -> {
                    item {
                        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Counter(healthy, stringResource(R.string.containers_healthy), bento.calm, bento.calmFg, Modifier.weight(1f))
                            Counter(unhealthy, stringResource(R.string.containers_unhealthy), if (unhealthy > 0) bento.hot else bento.surf, if (unhealthy > 0) bento.hotFg else bento.mute, Modifier.weight(1f))
                            Counter(stopped, stringResource(R.string.containers_stopped), bento.surf, bento.mute, Modifier.weight(1f))
                        }
                    }
                    item { SearchField(query, { query = it }, stringResource(R.string.containers_search), Modifier.padding(horizontal = 16.dp)) }
                    if (hasStacks) item {
                        ChipRow(
                            listOf(stringResource(R.string.containers_by_system), stringResource(R.string.containers_by_stack)),
                            if (byStack) 1 else 0,
                            { vm.setByStack(it == 1) },
                            Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    groups.forEach { group ->
                        item(key = "h-${group.key}") {
                            CountTitle(
                                group.title ?: stringResource(R.string.containers_no_stack),
                                group.containers.size,
                                Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
                            )
                        }
                        items(group.containers, key = { "${it.system}/${it.id}" }) { c ->
                            val key = "${c.system}/${c.id}"
                            ContainerCard(
                                c,
                                // The heading names the system or the stack: the card says the other one.
                                place = if (!byStack) c.stack else if (systemId == null) state.systems[c.system]?.name.orEmpty() else "",
                                expanded = expanded == key || (expanded == null && c.hasProblem && c == group.containers.first()),
                                onToggle = { expanded = if (expanded == key) "" else key },
                                onLogs = { vm.openLogs(c) },
                                onDetails = { vm.openDetails(c) },
                            )
                        }
                    }
                    if (groups.isEmpty()) item { EmptyCard(stringResource(R.string.containers_no_match), Modifier.padding(horizontal = 16.dp)) }
                }
            }
        }
    }
    vm.sheet?.let { s -> TextSheet(s.title, s.text, s.loading, s.error, vm::closeSheet) }
}

@Composable
private fun Counter(count: Int, label: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    val bento = LocalBento.current
    BentoCard(modifier.height(76.dp), background = bg, radius = 20.dp, padding = PaddingValues(12.dp)) {
        Text(count.toString(), style = BentoType.display(24.sp), color = bento.ink)
        Text(label, style = BentoType.small, color = fg, maxLines = 1)
    }
}

@Composable
private fun ContainerCard(c: ContainerRecord, place: String, expanded: Boolean, onToggle: () -> Unit, onLogs: () -> Unit, onDetails: () -> Unit) {
    val bento = LocalBento.current
    val problem = c.hasProblem
    val (dot, badge) = when {
        c.isCrashed -> bento.down to stringResource(R.string.containers_failed_one)
        c.isPaused -> bento.idle to stringResource(R.string.containers_paused_one)
        !c.isRunning -> bento.idle to stringResource(R.string.containers_stopped_one)
        c.health == ContainerHealth.UNHEALTHY -> bento.down to stringResource(R.string.containers_unhealthy_one)
        c.health == ContainerHealth.STARTING -> bento.warn to stringResource(R.string.containers_starting)
        else -> bento.ok to null
    }
    BentoCard(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        background = if (problem && expanded) bento.hot else bento.surf,
        radius = 22.dp,
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        onClick = onToggle,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(dot)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(c.name, style = BentoType.title(), color = bento.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MetaText(
                    listOf(place, c.image, c.ports),
                    style = BentoType.small,
                    color = if (problem && expanded) bento.hotFg else bento.mute,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (badge != null) {
                Text(badge, style = BentoType.smallStrong, color = if (problem) bento.hotFg else bento.mute)
            } else {
                Text(Format.megabytes(c.memory), style = BentoType.small, color = bento.mute)
            }
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            MetaText(
                listOfNotNull(
                    stringResource(R.string.container_cpu, Format.pct(c.cpu)).takeIf { c.isRunning },
                    stringResource(R.string.container_ram, Format.megabytes(c.memory)).takeIf { c.isRunning },
                    c.net.takeIf { it > 0 }?.let { "⇅ " + Format.netRate(it.toLong()) },
                    stringResource(R.string.tile_disk_read, Format.diskRate(c.diskRead.toLong())).takeIf { c.diskIo && c.isRunning },
                    stringResource(R.string.tile_disk_write, Format.diskRate(c.diskWrite.toLong())).takeIf { c.diskIo && c.isRunning },
                    c.status.ifBlank { null },
                ),
                style = BentoType.small,
                color = if (problem) bento.hotFg else bento.mute,
            )
            if (c.updatable) {
                Text(stringResource(R.string.container_update_available), style = BentoType.smallStrong, color = bento.ink, modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = if (problem) bento.hotLine else bento.track)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionText(stringResource(R.string.action_logs), onLogs)
                ActionText(stringResource(R.string.action_details), onDetails)
            }
        }
    }
}

@Composable
private fun ActionText(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = BentoType.label,
        color = LocalBento.current.ink,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 10.dp),
    )
}
