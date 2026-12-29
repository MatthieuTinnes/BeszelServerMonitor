package app.matthieu.beszelservermonitor.ui

import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.ContainerStat
import app.matthieu.beszelservermonitor.data.model.ContainerStatsRecord
import app.matthieu.beszelservermonitor.data.model.FsStats
import app.matthieu.beszelservermonitor.data.model.GpuStats
import app.matthieu.beszelservermonitor.data.model.StatsRecord
import app.matthieu.beszelservermonitor.data.model.SystemStats
import app.matthieu.beszelservermonitor.data.remote.BeszelJson
import app.matthieu.beszelservermonitor.ui.screens.system.ChartData
import app.matthieu.beszelservermonitor.ui.screens.system.ChartKind
import app.matthieu.beszelservermonitor.ui.screens.system.ChartPicks
import app.matthieu.beszelservermonitor.ui.screens.system.ChartSeries
import app.matthieu.beszelservermonitor.ui.screens.system.metricSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartSeriesTest {

    private fun at(minute: Int, stats: SystemStats) = StatsRecord("2026-12-05 10:%02d:00.000Z".format(minute), stats)

    private fun build(vararg stats: SystemStats, docker: List<ContainerStatsRecord> = emptyList(), peaks: Boolean = false): List<ChartData> =
        ChartSeries.build(stats.mapIndexed { i, s -> at(i, s) }, docker, ChartRange.H1, peaks)

    private fun List<ChartData>.of(kind: ChartKind) = first { it.kind == kind }

    @Test
    fun peaksReplaceAveragesAndFallBackWhenAbsent() {
        val a = SystemStats(cpu = 10.0, cpuMax = 40.0, diskIo = listOf(100, 200), diskIoMax = listOf(500, 900))
        val b = SystemStats(cpu = 20.0) // older hub: no max fields
        val avg = build(a, b)
        val max = build(a, b, peaks = true)
        assertEquals(listOf(10f, 20f), avg.of(ChartKind.CPU).series[0])
        assertEquals(listOf(40f, 20f), max.of(ChartKind.CPU).series[0])
        assertEquals(listOf(500f, 0f), max.of(ChartKind.DISK_IO).series[0])
        assertEquals(listOf(900f, 0f), max.of(ChartKind.DISK_IO).series[1])
    }

    @Test
    fun temperatureHasOneLinePerSensorAndHeadlineFollowsShownLines() {
        val chart = build(
            SystemStats(temperatures = mapOf("cpu" to 50.0, "nvme" to 40.0)),
            SystemStats(temperatures = mapOf("cpu" to 60.0, "nvme" to 45.0, "acpi" to 30.0)),
        ).of(ChartKind.TEMPERATURE)
        assertEquals(listOf("acpi", "cpu", "nvme"), chart.lines.map { it.label })
        assertEquals(listOf(null, 30f), chart.lines[0].points)
        assertTrue(chart.pickable)
        assertEquals(Format.temp(60.0), chart.headline())
        assertEquals(Format.temp(45.0), chart.headline(chart.lines.filter { it.label == "nvme" }))
    }

    @Test
    fun picksKeepSlotsAndCapAtEight() {
        val sensors = (1..10).associate { "s%02d".format(it) to it.toDouble() }
        val chart = build(SystemStats(temperatures = sensors), SystemStats(temperatures = sensors)).of(ChartKind.TEMPERATURE)
        val default = ChartPicks.default(chart)
        assertEquals(8, default.size)
        // The eight hottest sensors are shown first.
        assertFalse("s01" in default)
        assertFalse("s02" in default)
        val hidden = ChartPicks.toggle(default, "s05")
        assertEquals(default - "s05", hidden)
        assertEquals(default["s06"], hidden["s06"]) // others keep their colour
        val full = ChartPicks.toggle(ChartPicks.toggle(hidden, "s01"), "s02")
        assertEquals(default["s05"], full["s01"]) // takes the freed slot
        assertFalse("s02" in full) // capped at eight
    }

    @Test
    fun dockerHasPerContainerPages() {
        val docker = listOf(
            ContainerStatsRecord("2026-12-05 10:00:01.000Z", listOf(ContainerStat("web", 1.0, 100.0, bandwidth = listOf(10, 20)), ContainerStat("db", 2.0, 300.0))),
            ContainerStatsRecord("2026-12-05 10:01:01.000Z", listOf(ContainerStat("web", 3.0, 200.0, netSentMb = 1.0))),
        )
        val pages = build(SystemStats(cpu = 5.0), SystemStats(cpu = 6.0), docker = docker)
        val mem = pages.of(ChartKind.DOCKER_MEMORY)
        assertEquals(listOf("db", "web"), mem.lines.map { it.label })
        assertEquals(listOf(300f * 1024 * 1024, null), mem.lines[0].points)
        assertEquals(Format.memory(200.0 * 1024 * 1024 + 300.0 * 1024 * 1024), mem.headline())
        val net = pages.of(ChartKind.DOCKER_NETWORK).lines.first { it.label == "web" }
        assertEquals(listOf(30f, 1024f * 1024), net.points)
        assertEquals(listOf(3f, 3f), pages.of(ChartKind.CPU).series[1])
    }

    @Test
    fun optionalPagesFollowTheData() {
        val s = SystemStats(
            swapBytes = listOf(4_000, 1_000),
            battery = listOf(80, 1),
            extraFs = mapOf("/mnt/data" to FsStats(totalGb = 100.0, usedGb = 25.0, readMb = 1.0, writeBytes = 2048)),
            gpus = mapOf("0" to GpuStats("RTX", usage = 50.0, memUsed = 1.0, memTotal = 8.0, power = 120.0)),
        )
        val pages = build(s, s)
        assertEquals(listOf(1000f, 1000f), pages.of(ChartKind.SWAP).series[0])
        assertEquals(4000f, pages.of(ChartKind.SWAP).max)
        assertEquals(listOf(80f, 80f), pages.of(ChartKind.BATTERY).series[0])
        assertEquals(listOf(25f, 25f), pages.of(ChartKind.EXTRA_DISK).series[0])
        val io = pages.of(ChartKind.EXTRA_DISK_IO)
        assertEquals("/mnt/data", io.name)
        assertEquals(listOf(1024f * 1024, 1024f * 1024), io.series[0])
        assertEquals(listOf(2048f, 2048f), io.series[1])
        assertEquals("RTX", pages.of(ChartKind.GPU_VRAM).name)
        assertEquals(8f * 1024 * 1024, pages.of(ChartKind.GPU_VRAM).max)
        assertEquals(listOf(120f, 120f), pages.of(ChartKind.GPU_POWER).series[0])

        val bare = build(SystemStats(cpu = 1.0), SystemStats(cpu = 2.0)).map { it.kind }
        listOf(ChartKind.SWAP, ChartKind.BATTERY, ChartKind.EXTRA_DISK, ChartKind.GPU_POWER, ChartKind.DOCKER_CPU)
            .forEach { assertFalse(it in bare) }
    }

    @Test
    fun beszel022PagesFollowTheData() {
        val stats = BeszelJson.decodeFromString(
            SystemStats.serializer(),
            """{"cpu":1,"swap":[4000,1000],"swio":[0,0],"it":200,"iu":50,"tcp":[12,3,20],
                "nie":{"eth0":[1,2,3,4],"wlan0":[10,20,30,40]},
                "efs":{"/data":{"d":10,"du":5,"it":100,"iu":90},"/btrfs":{"d":10,"du":5}}}""",
        )
        val docker = listOf(
            BeszelJson.decodeFromString(
                ContainerStatsRecord.serializer(),
                """{"created":"2026-12-05 10:00:01.000Z","stats":[{"n":"web","c":1,"m":2,"d":[100,20]},{"n":"old","c":1,"m":2}]}""",
            ),
        )
        val pages = build(stats, SystemStats(cpu = 2.0), docker = docker)
        assertEquals(listOf(25f, null), pages.of(ChartKind.INODES).series[0])
        // Zeros are a reading: the page exists.
        assertEquals(listOf(listOf(0f, null), listOf(0f, null)), pages.of(ChartKind.SWAP_IO).series)
        assertEquals(listOf(12f, 3f, 20f), pages.of(ChartKind.TCP).series.map { it[0] })
        val errors = pages.of(ChartKind.NETWORK_ERRORS)
        assertEquals(listOf("errors-in" to 22f, "errors-out" to 11f, "discards-in" to 44f, "discards-out" to 33f), errors.lines.map { it.label to it.points[0] })
        assertEquals("110", errors.headline())
        // Only the disks and containers that report the value have a line.
        assertEquals(listOf("/data" to 90f), pages.of(ChartKind.EXTRA_INODES).lines.map { it.label to it.points[0] })
        assertEquals(listOf("web" to 120f), pages.of(ChartKind.DOCKER_DISK_IO).lines.map { it.label to it.points[0] })

        // An older hub sends none of these, and swap I/O means nothing without swap.
        val old = build(SystemStats(cpu = 1.0, extraFs = mapOf("/data" to FsStats(totalGb = 1.0))), SystemStats(swapIo = listOf(1, 1)), docker = listOf(ContainerStatsRecord("2026-12-05 10:00:01.000Z", listOf(ContainerStat("web")))))
        val new = setOf(ChartKind.SWAP_IO, ChartKind.INODES, ChartKind.NETWORK_ERRORS, ChartKind.TCP, ChartKind.EXTRA_INODES, ChartKind.DOCKER_DISK_IO)
        assertTrue(old.none { it.kind in new })
    }

    @Test
    fun scrubbingPicksTheNearestPointAndSkipsGaps() {
        // 10:00, 10:01, gap, 10:05 → points 0, 1, null, 3
        val records = listOf(at(0, SystemStats(cpu = 10.0)), at(1, SystemStats(cpu = 20.0)), at(5, SystemStats(cpu = 30.0)))
        val cpu = ChartSeries.build(records, emptyList(), ChartRange.H1).of(ChartKind.CPU)
        assertEquals(4, cpu.times.size)
        assertNull(cpu.times[2])
        assertEquals(0, cpu.pointAt(0f))
        assertEquals(1, cpu.pointAt(0.4f))
        assertEquals(3, cpu.pointAt(0.8f)) // the gap at 2/3 snaps to a real point
        assertEquals(3, cpu.pointAt(1.5f))
        assertEquals(Format.pct(20.0), cpu.headline(at = 1))
        assertEquals("—", cpu.headline(at = 2))
        assertEquals(Format.pct(30.0), cpu.headline())
    }

    @Test
    fun trendCombinesLinesLikeTheHeadline() {
        val pages = build(
            SystemStats(cpu = 10.0, diskIo = listOf(100, 200), temperatures = mapOf("cpu" to 50.0, "nvme" to 40.0)),
            SystemStats(cpu = 20.0, diskIo = listOf(300, 50), temperatures = mapOf("nvme" to 45.0)),
        )
        assertEquals(listOf(10f, 20f), pages.of(ChartKind.CPU).trend()) // FIRST: the host line
        assertEquals(100f, pages.of(ChartKind.CPU).trendMax()) // fixed top kept
        assertEquals(listOf(300f, 350f), pages.of(ChartKind.DISK_IO).trend()) // SUM: read + write
        assertEquals(listOf(50f, 45f), pages.of(ChartKind.TEMPERATURE).trend()) // MAX: hottest sensor
        assertEquals(50f * 1.15f, pages.of(ChartKind.TEMPERATURE).trendMax()!!, 0.001f)

        // Gaps stay gaps: 10:00, 10:01, gap, 10:05
        val records = listOf(at(0, SystemStats(diskIo = listOf(1, 1))), at(1, SystemStats(diskIo = listOf(2, 2))), at(5, SystemStats(diskIo = listOf(3, 3))))
        assertEquals(listOf(2f, 4f, null, 6f), ChartSeries.build(records, emptyList(), ChartRange.H1).of(ChartKind.DISK_IO).trend())
    }

    @Test
    fun everyMetricHasAPaletteColourAndRelatedOnesShareIt() {
        ChartKind.entries.forEach { assertTrue(metricSlot(it) in 0 until ChartPicks.MAX) }
        assertEquals(metricSlot(ChartKind.MEMORY), metricSlot(ChartKind.SWAP))
        assertEquals(metricSlot(ChartKind.DISK), metricSlot(ChartKind.EXTRA_DISK))
        assertEquals(metricSlot(ChartKind.DOCKER_CPU), metricSlot(ChartKind.DOCKER_MEMORY))
        // The main tiles each get their own colour.
        val main = listOf(ChartKind.CPU, ChartKind.MEMORY, ChartKind.DISK, ChartKind.DISK_IO, ChartKind.NETWORK, ChartKind.TEMPERATURE, ChartKind.LOAD, ChartKind.DOCKER_CPU)
        assertEquals(main.size, main.map(::metricSlot).distinct().size)
    }

    @Test
    fun parsesPeakAndContainerNetworkFields() {
        val stats = BeszelJson.decodeFromString(
            SystemStats.serializer(),
            """{"cpu":5,"cpum":42.5,"bm":[7,9],"nsm":1,"efs":{"d":{"d":10,"du":5,"r":2,"wm":3}}}""",
        )
        assertEquals(42.5, stats.cpuPeak, 0.0)
        assertEquals(7L, stats.netSentPeakBps)
        assertEquals(2L * 1024 * 1024, stats.extraFs.getValue("d").readBps)
        assertEquals(3L * 1024 * 1024, stats.extraFs.getValue("d").writePeakBps)
        assertNull(SystemStats().cpuMax)
        val c = BeszelJson.decodeFromString(ContainerStat.serializer(), """{"n":"a","c":1,"m":2,"ns":0.5,"nr":0.5}""")
        assertEquals(1024L * 1024, c.netBps)
    }
}
