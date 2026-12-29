package app.matthieu.beszelservermonitor.ui

import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.PveGuestRecord
import app.matthieu.beszelservermonitor.data.model.PveStatsRecord
import app.matthieu.beszelservermonitor.data.remote.BeszelJson
import app.matthieu.beszelservermonitor.ui.screens.guests.query
import app.matthieu.beszelservermonitor.ui.screens.system.ChartKind
import app.matthieu.beszelservermonitor.ui.screens.system.ChartSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Proxmox guests screen: its charts and its search. */
class GuestsTest {

    private fun record(minute: Int, stats: String) = BeszelJson.decodeFromString(
        PveStatsRecord.serializer(),
        """{"created":"2026-12-05 10:%02d:00.000Z","stats":$stats}""".format(minute),
    )

    @Test
    fun chartsHaveOneLinePerGuestAndBreakAtGaps() {
        val charts = ChartSeries.guests(
            listOf(
                record(0, """[{"i":101,"n":"old-name","c":10,"m":1024,"b":[10,20]},{"i":102,"n":"web","c":1,"m":1}]"""),
                record(1, """[{"i":101,"n":"docker","c":12,"m":2048}]"""),
                record(5, """[{"i":101,"n":"docker","c":14,"m":2048},{"i":103,"n":"web","c":2,"m":1}]"""),
            ),
            ChartRange.H1,
        )
        // No disk I/O anywhere: no chart for it.
        assertEquals(listOf(ChartKind.GUEST_CPU, ChartKind.GUEST_MEMORY, ChartKind.GUEST_NETWORK), charts.map { it.kind })
        val cpu = charts[0]
        // A renamed guest keeps one line, under its latest name; two guests of the same name get their ID.
        assertEquals(listOf("docker", "web #102", "web #103"), cpu.lines.map { it.label })
        assertEquals(listOf(10f, 12f, null, 14f), cpu.lines[0].points)
        assertEquals(listOf(1f, null, null, null), cpu.lines[1].points)
        assertEquals(4, cpu.times.size)
        assertEquals(1024f * 1024 * 1024, charts[1].lines[0].points[0])
        // The hub leaves zero rates out.
        assertEquals(listOf(30f, 0f, null, 0f), charts[2].lines[0].points)
    }

    @Test
    fun noChartWithoutARunningGuest() {
        assertTrue(ChartSeries.guests(emptyList(), ChartRange.H1).isEmpty())
        assertTrue(ChartSeries.guests(listOf(record(0, "[]")), ChartRange.H1).isEmpty())
    }

    @Test
    fun searchCoversNameIdAndTagsWithRunningGuestsFirst() {
        fun guest(vmid: Long, name: String, mem: Long, tags: String = "", status: String = "running") =
            PveGuestRecord(id = "g$vmid", vmid = vmid, name = name, status = status, mem = mem, rawTags = tags)
        val guests = listOf(
            guest(101, "small", 1, "prod"),
            guest(104, "off-b", 0, status = "stopped"),
            guest(102, "big", 9),
            guest(103, "off-a", 0, "Prod", status = "stopped"),
        )
        assertEquals(listOf("big", "small", "off-a", "off-b"), guests.query("").map { it.name })
        assertEquals(listOf("small", "off-a"), guests.query(" prod ").map { it.name })
        assertEquals(listOf("big"), guests.query("102").map { it.name })
    }
}
