package app.matthieu.beszelservermonitor.ui.screens.alerts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.AlertSpec
import app.matthieu.beszelservermonitor.data.model.HubVersion
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.remote.HubException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The settings of one alert kind as shown in the editor. */
data class AlertDraft(val enabled: Boolean, val value: Double, val minutes: Int)

/** Who the editor writes to: one system, or every system of the hub. */
sealed interface EditorScope {
    data class One(val systemId: String) : EditorScope
    data object All : EditorScope
}

/** Pure rules of the editor, kept apart from Compose state so they can be unit tested. */
object AlertEditorRules {
    /** The draft of a kind on one system: its rule if it has one, else the kind's defaults, off. */
    fun draftOf(spec: AlertSpec, rule: AlertRecord?): AlertDraft = if (rule != null) {
        AlertDraft(
            enabled = true,
            // Not clamped: changing the duration must not change a threshold set elsewhere.
            value = rule.value,
            minutes = if (spec.hasDuration) AlertSpec.clampDuration(rule.min.toInt()) else 0,
        )
    } else {
        AlertDraft(enabled = false, value = spec.defaultValue, minutes = spec.defaultDuration)
    }

    /** Systems lacking each kind: what "all systems" changes when it may not overwrite. */
    fun lacking(systems: Collection<String>, alerts: List<AlertRecord>): Map<String, Set<String>> {
        val has = alerts.groupBy({ it.name }, { it.system }).mapValues { it.value.toSet() }
        return AlertSpec.ALL.associate { spec -> spec.name to systems.filterNot { it in (has[spec.name] ?: emptySet()) }.toSet() }
    }

    /** The systems an "all systems" change of [name] writes to. */
    fun targets(name: String, overwrite: Boolean, systems: Collection<String>, lacking: Map<String, Set<String>>): Set<String> =
        if (overwrite) systems.toSet() else lacking[name].orEmpty()
}

/**
 * Creates, changes and deletes alert rules through the hub's user-alerts endpoint, as the web
 * UI's alerts sheet: every change is sent at once (sliders when released, steppers after a short
 * pause), so there is no save button.
 *
 * Lives in the hosting screen's ViewModel so a request still finishes when the sheet closes.
 */
class AlertEditor(
    private val repo: BeszelRepository,
    private val scope: CoroutineScope,
    private val onChanged: suspend () -> Unit = {},
) {
    /** The open editor's target; null while the sheet is closed. */
    var target by mutableStateOf<EditorScope?>(null)
        private set
    /** The system the sheet was opened for, kept while it shows "all systems". */
    var homeSystem by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var unsupported by mutableStateOf(false)
        private set
    var overwrite by mutableStateOf(false)
    var version by mutableStateOf<HubVersion?>(null)
        private set
    var systems by mutableStateOf<List<SystemRecord>>(emptyList())
        private set
    var alerts by mutableStateOf<List<AlertRecord>>(emptyList())
        private set

    /** Local edits not confirmed by the hub yet, keyed by kind; in "all systems" they are the only state. */
    val drafts = mutableStateMapOf<String, AlertDraft>()
    /** Kinds with a request in flight. */
    val saving = mutableStateMapOf<String, Int>()

    private var lacking: Map<String, Set<String>> = emptyMap()
    private val debounces = HashMap<String, Job>()
    private val locks = HashMap<String, Mutex>()
    private var loadJob: Job? = null

    val specs: List<AlertSpec>
        get() = AlertSpec.available(version, alerts.map { it.name })

    fun open(systemId: String?) {
        homeSystem = systemId
        target = if (systemId != null) EditorScope.One(systemId) else EditorScope.All
        drafts.clear()
        error = null
        unsupported = false
        overwrite = false
        load()
    }

    fun close() {
        target = null
        drafts.clear()
    }

    fun showAll(all: Boolean) {
        val home = homeSystem
        target = if (all || home == null) EditorScope.All else EditorScope.One(home)
        drafts.clear()
        error = null
        overwrite = false
        if (all) lacking = AlertEditorRules.lacking(systems.map { it.id }, alerts)
    }

    private fun load() {
        loadJob?.cancel()
        loading = true
        loadJob = scope.launch {
            try {
                coroutineScope {
                    val v = async { repo.hubVersion() }
                    val s = async { repo.systems() }
                    val a = async { repo.alerts() }
                    version = v.await()
                    systems = s.await()
                    alerts = a.await()
                }
                lacking = AlertEditorRules.lacking(systems.map { it.id }, alerts)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: e.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }

    /** The current settings of [spec] in the open target. */
    fun draft(spec: AlertSpec): AlertDraft {
        drafts[spec.name]?.let { return it }
        return when (val t = target) {
            is EditorScope.One -> AlertEditorRules.draftOf(spec, alerts.firstOrNull { it.system == t.systemId && it.name == spec.name })
            else -> AlertDraft(enabled = false, value = spec.defaultValue, minutes = spec.defaultDuration)
        }
    }

    /** How many systems have a [name] rule now. */
    fun countOf(name: String): Int = alerts.count { it.name == name }

    /** Systems an "all systems" change of [name] would write to. */
    fun allTargets(name: String): Set<String> = AlertEditorRules.targets(name, overwrite, systems.map { it.id }, lacking)

    fun setEnabled(spec: AlertSpec, enabled: Boolean) {
        val next = draft(spec).copy(enabled = enabled)
        drafts[spec.name] = next
        schedule(spec, next, delayMs = 0)
    }

    /** Changes the threshold or duration; [commit] sends it (after [delayMs], merging quick taps). */
    fun edit(spec: AlertSpec, value: Double? = null, minutes: Int? = null, commit: Boolean, delayMs: Long = 0) {
        val current = draft(spec)
        val next = current.copy(
            value = value?.let { spec.clamp(it) } ?: current.value,
            minutes = minutes?.let { AlertSpec.clampDuration(it) } ?: current.minutes,
        )
        drafts[spec.name] = next
        if (commit && next.enabled) schedule(spec, next, delayMs)
    }

    /** Sends the current settings of [spec] (a slider was released). */
    fun commit(spec: AlertSpec) {
        val current = draft(spec)
        if (current.enabled) schedule(spec, current, delayMs = 0)
    }

    fun clearError() {
        error = null
    }

    private fun schedule(spec: AlertSpec, draft: AlertDraft, delayMs: Long) {
        val t = target ?: return
        val systemsToWrite = when (t) {
            is EditorScope.One -> setOf(t.systemId)
            EditorScope.All -> allTargets(spec.name)
        }
        debounces[spec.name]?.cancel()
        debounces[spec.name] = scope.launch {
            if (delayMs > 0) delay(delayMs)
            // Past the pause the request is not cancelled, and requests of one kind go in order,
            // so a quick on → off cannot reach the hub reversed.
            withContext(NonCancellable) {
                locks.getOrPut(spec.name) { Mutex() }.withLock { send(t, spec, draft, systemsToWrite) }
            }
        }
    }

    private suspend fun send(t: EditorScope, spec: AlertSpec, draft: AlertDraft, systemIds: Set<String>) {
        if (systemIds.isEmpty()) return
        saving[spec.name] = (saving[spec.name] ?: 0) + 1
        try {
            if (draft.enabled) {
                repo.upsertAlert(systemIds, spec.name, if (spec.hasValue) draft.value else 0.0, if (spec.hasDuration) draft.minutes else 0)
            } else {
                repo.deleteAlert(systemIds, spec.name)
            }
            alerts = runCatching { repo.alerts() }.getOrDefault(alerts)
            // In one system, the hub's rule is the truth again unless the user changed it meanwhile.
            if (t is EditorScope.One && drafts[spec.name] == draft) drafts.remove(spec.name)
            runCatching { onChanged() }
        } catch (e: HubException) {
            if (e.status == 404) unsupported = true else error = e.message
            if (t is EditorScope.One && drafts[spec.name] == draft) drafts.remove(spec.name)
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
            if (t is EditorScope.One && drafts[spec.name] == draft) drafts.remove(spec.name)
        } finally {
            val left = (saving[spec.name] ?: 1) - 1
            if (left <= 0) saving.remove(spec.name) else saving[spec.name] = left
        }
    }
}
