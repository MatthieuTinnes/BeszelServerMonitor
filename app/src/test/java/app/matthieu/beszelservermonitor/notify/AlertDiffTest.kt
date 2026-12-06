package app.matthieu.beszelservermonitor.notify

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

    @Test
    fun deletedSystemIsNotReportedBackOnline() {
        val (events, snap) = AlertDiff.diff(MonitorSnapshot(setOf("gone"), emptySet()), listOf(sys("a")), emptyList())
        assertTrue(events.isEmpty())
        assertTrue(snap.down.isEmpty())
    }
}
