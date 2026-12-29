package app.matthieu.beszelservermonitor.notify

import app.matthieu.beszelservermonitor.data.model.AlertHistoryRecord
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.AlertSpec
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStatus

/**
 * What the last background check saw: ids of offline systems and of triggered alerts, and the
 * hub's date of the latest reboot: empty when there was none, null when it was never read.
 */
data class MonitorSnapshot(val down: Set<String>, val triggered: Set<String>, val lastReboot: String? = null)

/** A change worth a notification. [key] is shared by an event and its recovery, so one replaces the other. */
sealed interface MonitorEvent {
    val key: String
    val systemId: String

    data class SystemDown(override val systemId: String, val systemName: String) : MonitorEvent {
        override val key get() = "system:$systemId"
    }

    data class SystemUp(override val systemId: String, val systemName: String) : MonitorEvent {
        override val key get() = "system:$systemId"
    }

    data class AlertTriggered(val alert: AlertRecord, val systemName: String) : MonitorEvent {
        override val key get() = "alert:${alert.id}"
        override val systemId get() = alert.system
    }

    data class AlertResolved(val alert: AlertRecord, val systemName: String) : MonitorEvent {
        override val key get() = "alert:${alert.id}"
        override val systemId get() = alert.system
    }

    /** A restart recorded at [created], the hub's date. Only the latest of a system is kept. */
    data class SystemRebooted(override val systemId: String, val systemName: String, val created: String) : MonitorEvent {
        override val key get() = "reboot:$systemId"
    }
}

object AlertDiff {
    /**
     * Compares the hub state with the previous snapshot. With no previous snapshot (first check,
     * new login) nothing is reported: the current state becomes the baseline.
     *
     * "Status" alert rules are left out: an offline system is already reported from its status,
     * and this also covers systems that have no Status rule.
     *
     * [reboots] are the "Reboot" history entries, or null when they could not be read. They are
     * compared by date rather than by id: deleting history entries brings older ones back into
     * the list. A snapshot without a reboot date (app update) takes them as its baseline.
     */
    fun diff(
        previous: MonitorSnapshot?,
        systems: List<SystemRecord>,
        alerts: List<AlertRecord>,
        reboots: List<AlertHistoryRecord>? = null,
    ): Pair<List<MonitorEvent>, MonitorSnapshot> {
        val names = systems.associate { it.id to it.name.ifBlank { it.id } }
        val down = systems.filter { it.status == SystemStatus.DOWN }.map { it.id }.toSet()
        val watched = alerts.filter { it.name != "Status" }
        val triggered = watched.filter { it.triggered }.map { it.id }.toSet()
        val lastReboot = previous?.lastReboot
        // PocketBase dates sort as text.
        val latest = if (reboots == null) lastReboot else maxOf(reboots.maxOfOrNull { it.created }.orEmpty(), lastReboot.orEmpty())
        val snapshot = MonitorSnapshot(down, triggered, latest)
        if (previous == null) return emptyList<MonitorEvent>() to snapshot

        val events = buildList {
            (down - previous.down).forEach { add(MonitorEvent.SystemDown(it, names[it] ?: it)) }
            // A system that disappeared (deleted) is not "back up".
            (previous.down - down).filter { it in names }.forEach { add(MonitorEvent.SystemUp(it, names.getValue(it))) }
            val byId = watched.associateBy { it.id }
            (triggered - previous.triggered).forEach { id ->
                val a = byId.getValue(id)
                // An offline system's metrics are stale: its down notification says enough.
                if (a.system !in down) add(MonitorEvent.AlertTriggered(a, names[a.system] ?: a.system))
            }
            (previous.triggered - triggered).mapNotNull { byId[it] }.forEach { a ->
                if (a.system !in previous.down) add(MonitorEvent.AlertResolved(a, names[a.system] ?: a.system))
            }
            if (lastReboot != null) {
                reboots.orEmpty()
                    .filter { it.name == AlertSpec.REBOOT && it.created > lastReboot && it.system in names }
                    .groupBy { it.system }
                    .forEach { (id, entries) -> add(MonitorEvent.SystemRebooted(id, names.getValue(id), entries.maxOf { it.created })) }
            }
        }
        return events to snapshot
    }
}
