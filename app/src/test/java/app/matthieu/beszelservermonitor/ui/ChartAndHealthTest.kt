package app.matthieu.beszelservermonitor.ui

import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.ContainerStat
import app.matthieu.beszelservermonitor.data.model.ContainerStatsRecord
import app.matthieu.beszelservermonitor.data.model.StatsRecord
import app.matthieu.beszelservermonitor.data.model.SystemInfo
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStats
import app.matthieu.beszelservermonitor.ui.screens.system.ChartKind
import app.matthieu.beszelservermonitor.ui.screens.system.ChartSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartAndHealthTest {

    private fun rec(time: String, cpu: Double) = StatsRecord("2026-12-05 $time:00.000Z", SystemStats(cpu = cpu))

    @Test
    fun gapLongerThanOneAndAHalfIntervalsBreaksTheLine() {
        val records = listOf(rec("10:00", 10.0), rec("10:01", 20.0), rec("10:05", 30.0))
        val cpu = ChartSeries.build(records, emptyList(), ChartRange.H1).first { it.kind == ChartKind.CPU }
        assertEquals(listOf(10f, 20f, null, 30f), cpu.series[0])
        assertEquals(1, cpu.series.size) // no docker series without container stats
    }

    @Test
    fun dockerCpuIsSummedAndAlignedToNearestPoint() {
        val records = listOf(rec("10:00", 10.0), rec("10:01", 20.0))
        val docker = listOf(
            ContainerStatsRecord("2026-12-05 10:00:02.000Z", listOf(ContainerStat("a", 1.0), ContainerStat("b", 2.0))),
            ContainerStatsRecord("2026-12-05 10:01:01.000Z", listOf(ContainerStat("a", 4.0))),
        )
        val cpu = ChartSeries.build(records, docker, ChartRange.H1).first { it.kind == ChartKind.CPU }
        assertEquals(listOf(3f, 4f), cpu.series[1])
    }

    @Test
    fun optionalPagesAppearOnlyWithData() {
        val kinds = ChartSeries.build(listOf(rec("10:00", 1.0), rec("10:01", 2.0)), emptyList(), ChartRange.H1).map { it.kind }
        assertTrue(ChartKind.TEMPERATURE !in kinds)
        assertTrue(ChartKind.GPU !in kinds)
        assertTrue(ChartSeries.build(emptyList(), emptyList(), ChartRange.H1).isEmpty())
    }

    @Test
    fun parsesPocketBaseDates() {
        assertEquals(1796496660123L, Format.parseDate("2026-12-05 18:51:00.123Z")!!.toEpochMilli())
        assertNull(Format.parseDate(""))
        assertNull(Format.parseDate("not a date"))
    }

    @Test
    fun fleetIsSortedByUrgency() {
        fun sys(id: String, status: String, cpu: Double = 5.0, mem: Double = 10.0) =
            SystemRecord(id, name = id, rawStatus = status, info = SystemInfo(cpu = cpu, memPct = mem))
        val systems = listOf(
            sys("paused", "paused"),
            sys("calm", "up"),
            sys("busy", "up", cpu = 95.0),
            sys("alerted", "up", mem = 40.0),
            sys("offline", "down"),
        )
        val alerts = listOf(AlertRecord("x", system = "alerted", name = "Memory", triggered = true))
        assertEquals(listOf("offline", "busy", "alerted", "calm", "paused"), systems.byUrgency(alerts).map { it.id })
        assertEquals(Level.WARN, systems[3].level(alerts))
    }
}
