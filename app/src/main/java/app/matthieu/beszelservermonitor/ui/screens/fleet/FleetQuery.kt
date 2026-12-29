package app.matthieu.beszelservermonitor.ui.screens.fleet

import app.matthieu.beszelservermonitor.data.local.FleetSortKey
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStatus
import app.matthieu.beszelservermonitor.ui.byUrgency

/** Status filter of the fleet, as in the web UI (pending systems have their own chip). */
enum class FleetFilter(val status: SystemStatus?) {
    ALL(null), UP(SystemStatus.UP), DOWN(SystemStatus.DOWN), PAUSED(SystemStatus.PAUSED), PENDING(SystemStatus.PENDING)
}

/** One tag of the fleet, in its first spelling, with the number of systems that have it. */
data class FleetTag(val name: String, val count: Int) {
    val key: String get() = tagKey(name)

    companion object {
        /** Tags are compared ignoring case, as in the web UI. */
        fun tagKey(tag: String): String = tag.lowercase()

        /** Every tag of [systems] by name, numbers in numeric order: "rack-2" before "rack-10". */
        fun of(systems: List<SystemRecord>): List<FleetTag> = systems
            .sortedBy { it.name.lowercase() }
            .flatMap { it.tags.distinctBy(::tagKey) }
            .groupBy(::tagKey)
            .values
            .map { FleetTag(it.first(), it.size) }
            .sortedBy { tag -> tag.key.replace(NUMBER) { it.value.padStart(12, '0') } }

        private val NUMBER = Regex("""\d+""")
    }
}

/** Search, filter and sort of the fleet. [tags] holds tag keys: a system with any of them is kept. */
data class FleetQuery(
    val text: String = "",
    val filter: FleetFilter = FleetFilter.ALL,
    val sort: FleetSortKey = FleetSortKey.URGENCY,
    val descending: Boolean = false,
    val tags: Set<String> = emptySet(),
) {
    /** True when the fleet is shown as design C intended it: everything, most urgent first. */
    val isDefault: Boolean get() = !isFiltered && sort == FleetSortKey.URGENCY

    /** True when a search or a filter may hide some systems. */
    val isFiltered: Boolean get() = text.isNotBlank() || filter != FleetFilter.ALL || tags.isNotEmpty()

    fun matches(system: SystemRecord): Boolean {
        if (filter.status != null && system.status != filter.status) return false
        if (tags.isNotEmpty() && system.tags.none { FleetTag.tagKey(it) in tags }) return false
        val needle = text.trim()
        if (needle.isEmpty()) return true
        return (listOf(system.name, system.host, system.info.hostname) + system.tags).any { it.contains(needle, ignoreCase = true) }
    }

    fun apply(systems: List<SystemRecord>, alerts: List<AlertRecord>): List<SystemRecord> {
        val kept = systems.filter(::matches)
        if (sort == FleetSortKey.URGENCY) return kept.byUrgency(alerts)
        val byName = compareBy<SystemRecord> { it.name.lowercase() }
        if (sort == FleetSortKey.NAME) return kept.sortedWith(if (descending) byName.reversed() else byName)
        if (sort == FleetSortKey.AGENT) {
            val byVersion = compareBy<SystemRecord, String?>(nullsLast(order())) { it.info.agentVersion.ifBlank { null }?.let(::versionKey) }
            return kept.sortedWith(byVersion.then(byName))
        }
        if (sort == FleetSortKey.LAST_SEEN) {
            // The table shows how long ago: the oldest contact is the highest value.
            val byAge = compareBy<SystemRecord, Long?>(nullsLast(order())) { s -> s.info.lastSeen.takeIf { it > 0 }?.let { -it } }
            return kept.sortedWith(byAge.then(byName))
        }
        // Metrics of systems that are not up are stale or empty: they always go last.
        val byValue = compareBy<SystemRecord, Double?>(nullsLast(order())) { metric(it, sort) }
        return kept.sortedWith(byValue.then(byName))
    }

    private fun <T : Comparable<T>> order(): Comparator<T> = if (descending) reverseOrder() else naturalOrder()

    /** Default direction when the user picks [key]: names A→Z, metrics highest first. */
    fun sortedBy(key: FleetSortKey): FleetQuery = when {
        key == sort && key != FleetSortKey.URGENCY -> copy(descending = !descending)
        else -> copy(sort = key, descending = key != FleetSortKey.NAME && key != FleetSortKey.URGENCY)
    }

    companion object {
        /** Numeric value of [key] for a system that is up, or null. */
        fun metric(system: SystemRecord, key: FleetSortKey): Double? {
            if (system.status != SystemStatus.UP) return null
            val info = system.info
            return when (key) {
                FleetSortKey.CPU -> info.cpu
                FleetSortKey.MEMORY -> info.memPct
                FleetSortKey.DISK -> info.diskPct
                FleetSortKey.GPU -> info.gpuPct.takeIf { it > 0 }
                FleetSortKey.NETWORK -> info.bandwidthBytesPerSec.toDouble()
                FleetSortKey.LOAD -> info.loadAvg.firstOrNull()
                FleetSortKey.TEMPERATURE -> info.dashboardTemp.takeIf { it > 0 }
                FleetSortKey.UPTIME -> info.uptimeSeconds.toDouble().takeIf { it > 0 }
                FleetSortKey.SWAP -> info.swapPct
                FleetSortKey.SENT -> info.sentBytes?.toDouble()
                FleetSortKey.RECEIVED -> info.receivedBytes?.toDouble()
                FleetSortKey.CONTAINERS -> info.containers.firstOrNull()?.toDouble()
                FleetSortKey.URGENCY, FleetSortKey.NAME, FleetSortKey.AGENT, FleetSortKey.LAST_SEEN -> null
            }
        }

        /** "0.9.1" sorts before "0.12.0": each number is zero-padded. */
        private fun versionKey(version: String): String =
            version.split('.', '-').joinToString(".") { part -> part.toIntOrNull()?.let { "%06d".format(it) } ?: part }
    }
}
