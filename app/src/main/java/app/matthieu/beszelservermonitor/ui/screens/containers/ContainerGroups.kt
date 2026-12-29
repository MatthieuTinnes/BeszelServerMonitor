package app.matthieu.beszelservermonitor.ui.screens.containers

import app.matthieu.beszelservermonitor.data.model.ContainerRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord

/** Containers listed under one heading: those of a system or of a stack. */
data class ContainerGroup(
    /** System id or stack name; empty for the containers without a stack. */
    val key: String,
    /** System or stack name; null for the containers without a stack. */
    val title: String?,
    /** Ones with a problem first, then by memory. */
    val containers: List<ContainerRecord>,
)

/** True when [text] is in the name, image, ports, stack or system of the container. */
fun ContainerRecord.matches(text: String, systems: Map<String, SystemRecord>): Boolean {
    val needle = text.trim()
    return needle.isEmpty() || listOf(name, image, ports, stack, systems[system]?.name.orEmpty()).any { it.contains(needle, ignoreCase = true) }
}

/**
 * Groups by system or, with [byStack], by stack: a Swarm stack can span several systems, so its
 * containers are gathered whatever their system, as in the web UI. Groups with a problem come
 * first, and the containers without a stack last.
 */
fun List<ContainerRecord>.grouped(systems: Map<String, SystemRecord>, byStack: Boolean): List<ContainerGroup> =
    groupBy { if (byStack) it.stack else it.system }
        .map { (key, list) ->
            ContainerGroup(
                key,
                if (byStack) key.ifEmpty { null } else systems[key]?.name ?: key,
                list.sortedWith(compareByDescending<ContainerRecord> { it.hasProblem }.thenByDescending { it.memory }),
            )
        }
        .sortedWith(
            compareBy<ContainerGroup> { it.title == null }
                .thenByDescending { g -> g.containers.any { it.hasProblem } }
                .thenBy { it.title?.lowercase() },
        )
