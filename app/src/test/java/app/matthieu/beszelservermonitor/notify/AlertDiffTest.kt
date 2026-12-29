package app.matthieu.beszelservermonitor.notify

import app.matthieu.beszelservermonitor.data.model.AlertHistoryRecord
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertDiffTest {
    private fun sys(id: String, status: String = "up") = SystemRecord(id = id, name = "name-$id", rawStatus = status)
    private fun alert(id: String, system: String, name: String = "CPU", triggered: Boolean = false) =
        AlertRecord(id = id, system = system, name = name, value = 80.0, triggered = triggered)

    @Test
    fun firstCheckOnlyTakesABaseline() {
        val (events, snap) = AlertDiff.diff(null, listOf(sys("a", "down")), listOf(alert("x", "b", triggered = true)))
        assertTrue(events.isEmpty())
        assertEquals(MonitorSnapshot(setOf("a"), setOf("x")), snap)
    }

    @Test
    fun reportsSystemDownAndBackUp() {
        val prev = MonitorSnapshot(setOf("b"), emptySet())
        val (events, _) = AlertDiff.diff(prev, listOf(sys("a", "down"), sys("b", "up")), emptyList())
        assertEquals(
            listOf(MonitorEvent.SystemDown("a", "name-a"), MonitorEvent.SystemUp("b", "name-b")),
            events,
        )
        // Down and back-up of one system share a key, so the recovery replaces the alarm.
        assertEquals(events[0].key, MonitorEvent.SystemUp("a", "name-a").key)
    }

    @Test
    fun reportsTriggeredAndResolvedAlerts() {
        val prev = MonitorSnapshot(emptySet(), setOf("old"))
        val triggered = alert("new", "a", triggered = true)
        val resolved = alert("old", "a", name = "Memory")
        val (events, snap) = AlertDiff.diff(prev, listOf(sys("a")), listOf(triggered, resolved))
        assertEquals(
            listOf(MonitorEvent.AlertTriggered(triggered, "name-a"), MonitorEvent.AlertResolved(resolved, "name-a")),
            events,
        )
        assertEquals(setOf("new"), snap.triggered)
    }

    @Test
    fun ignoresStatusRulesAndAlertsOfOfflineSystems() {
        val prev = MonitorSnapshot(emptySet(), emptySet())
        val alerts = listOf(alert("s", "a", name = "Status", triggered = true), alert("c", "a", triggered = true))
        val (events, snap) = AlertDiff.diff(prev, listOf(sys("a", "down")), alerts)
        assertEquals(listOf(MonitorEvent.SystemDown("a", "name-a")), events)
        assertEquals(setOf("c"), snap.triggered)
    }

    private fun reboot(system: String, created: String, name: String = "Reboot") =
        AlertHistoryRecord(id = "$system-$created", system = system, name = name, created = created, resolved = created)

    @Test
    fun reportsRebootsSinceTheLastCheck() {
        val old = reboot("a", "2026-12-05 10:00:00.000Z")
        // First check, and first one after an app update (a snapshot without a reboot date): a baseline.
        listOf(null, MonitorSnapshot(emptySet(), emptySet())).forEach { previous ->
            val (events, snap) = AlertDiff.diff(previous, listOf(sys("a")), emptyList(), listOf(old))
            assertTrue(events.isEmpty())
            assertEquals(old.created, snap.lastReboot)
        }

        val prev = MonitorSnapshot(emptySet(), emptySet(), old.created)
        val history = listOf(
            reboot("b", "2026-12-05 12:30:00.000Z", name = "CPU"),
            reboot("a", "2026-12-05 12:00:00.500Z"),
            reboot("a", "2026-12-05 11:00:00.000Z"),
            reboot("gone", "2026-12-05 11:30:00.000Z"),
            old,
        )
        val (events, snap) = AlertDiff.diff(prev, listOf(sys("a"), sys("b")), emptyList(), history)
        assertEquals(listOf(MonitorEvent.SystemRebooted("a", "name-a", "2026-12-05 12:00:00.500Z")), events)
        assertTrue(AlertDiff.diff(snap, listOf(sys("a"), sys("b")), emptyList(), history).first.isEmpty())
    }

    @Test
    fun rebootsAreReportedAfterAnEmptyHistoryAndSurviveFailedReads() {
        val (_, empty) = AlertDiff.diff(null, listOf(sys("a")), emptyList(), emptyList())
        assertEquals("", empty.lastReboot)
        val first = reboot("a", "2026-12-05 10:00:00.000Z")
        val (events, seen) = AlertDiff.diff(empty, listOf(sys("a")), emptyList(), listOf(first))
        assertEquals(1, events.size)
        // The history could not be read, or was cleared: the date stays.
        assertEquals(seen, AlertDiff.diff(seen, listOf(sys("a")), emptyList(), null).second)
        assertEquals(seen, AlertDiff.diff(seen, listOf(sys("a")), emptyList(), emptyList()).second)
        assertEquals(null, AlertDiff.diff(null, listOf(sys("a")), emptyList(), null).second.lastReboot)
    }

    @Test
    fun deletedSystemIsNotReportedBackOnline() {
        val (events, snap) = AlertDiff.diff(MonitorSnapshot(setOf("gone"), emptySet()), listOf(sys("a")), emptyList())
        assertTrue(events.isEmpty())
        assertTrue(snap.down.isEmpty())
    }
}
