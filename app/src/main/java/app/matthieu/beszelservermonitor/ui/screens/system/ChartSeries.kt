package app.matthieu.beszelservermonitor.ui.screens.system

import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.ContainerStatsRecord
import app.matthieu.beszelservermonitor.data.model.StatsRecord
import app.matthieu.beszelservermonitor.data.model.SystemStats
import app.matthieu.beszelservermonitor.ui.Format
import java.time.Instant

/** Kind of chart in the detail carousel, in display order. */
enum class ChartKind { CPU, MEMORY, DISK, DISK_IO, NETWORK, LOAD, TEMPERATURE, GPU }

/** Data of one carousel page: up to three series of the same length, null for gaps. */
data class ChartData(
    val kind: ChartKind,
    val series: List<List<Float?>>,
    /** Fixed top of the y axis (100 for percentages), or null to fit the data. */
    val max: Float?,
    val current: String,
)

object ChartSeries {

    /**
     * Turns stats records into carousel pages. A gap longer than 1.5 × the aggregation
     * interval becomes a null point so the line breaks, like appendData() in the web UI.
     */
    fun build(records: List<StatsRecord>, docker: List<ContainerStatsRecord>, range: ChartRange): List<ChartData> {
        val points = withGaps(records, range)
        if (points.none { it != null }) return emptyList()
        val last = records.lastOrNull()?.stats ?: SystemStats()
        val dockerCpu = alignDocker(records, points, docker, range)

        fun series(f: (SystemStats) -> Double?): List<Float?> = points.map { s -> s?.let(f)?.toFloat() }

        val pages = mutableListOf(
            ChartData(
                ChartKind.CPU,
                listOfNotNull(series { it.cpu }, dockerCpu.takeIf { d -> d.any { it != null } }),
                100f,
                Format.pct(last.cpu),
            ),
            ChartData(ChartKind.MEMORY, listOf(series { it.memPct }), 100f, Format.pct(last.memPct)),
            ChartData(ChartKind.DISK, listOf(series { it.diskPct }), 100f, Format.pct(last.diskPct)),
            ChartData(
                ChartKind.DISK_IO,
                listOf(series { it.diskReadBps.toDouble() }, series { it.diskWriteBps.toDouble() }),
                null,
                Format.rate(last.diskReadBps + last.diskWriteBps),
            ),
            ChartData(
                ChartKind.NETWORK,
                listOf(series { it.netRecvBps.toDouble() }, series { it.netSentBps.toDouble() }),
                null,
                Format.rate(last.netRecvBps + last.netSentBps),
            ),
        )
        if (records.any { it.stats.loadAvg.isNotEmpty() }) {
            pages += ChartData(
                ChartKind.LOAD,
                (0..2).map { i -> series { it.loadAvg.getOrNull(i) } },
                null,
                last.loadAvg.joinToString(" ") { Format.decimal(it, 2) },
            )
        }
        if (records.any { it.stats.temperatures.isNotEmpty() }) {
            pages += ChartData(
                ChartKind.TEMPERATURE,
                listOf(series { it.maxTemperature }),
                null,
                last.maxTemperature?.let { Format.temp(it) } ?: "—",
            )
        }
        if (records.any { it.stats.gpus.isNotEmpty() }) {
            pages += ChartData(
                ChartKind.GPU,
                listOf(series { s -> s.gpus.values.map { it.usage }.average().takeIf { !it.isNaN() } }),
                100f,
                Format.pct(last.gpus.values.map { it.usage }.average().takeIf { !it.isNaN() } ?: 0.0),
            )
        }
        return pages
    }

    private fun withGaps(records: List<StatsRecord>, range: ChartRange): List<SystemStats?> {
        val out = ArrayList<SystemStats?>(records.size + 4)
        var prev: Instant? = null
        val limit = range.intervalSeconds * 1500 // ms, 1.5 × interval
        for (r in records) {
            val t = Format.parseDate(r.created)
            if (prev != null && t != null && t.toEpochMilli() - prev.toEpochMilli() > limit) out += null
            out += r.stats
            if (t != null) prev = t
        }
        return out
    }

    /** Total CPU of all containers, matched to the system points by nearest timestamp. */
    private fun alignDocker(
        records: List<StatsRecord>,
        points: List<SystemStats?>,
        docker: List<ContainerStatsRecord>,
        range: ChartRange,
    ): List<Float?> {
        if (docker.isEmpty()) return emptyList()
        val dockerTimes = docker.map { (Format.parseDate(it.created)?.toEpochMilli() ?: 0L) to it.stats.sumOf { c -> c.cpu } }
        val tolerance = range.intervalSeconds * 500 // ms, half an interval
        val recordTimes = records.map { Format.parseDate(it.created)?.toEpochMilli() }
        val values = ArrayList<Float?>(points.size)
        var ri = 0
        var di = 0
        for (p in points) {
            if (p == null) {
                values += null; continue
            }
            val t = recordTimes.getOrNull(ri++)
            if (t == null) {
                values += null; continue
            }
            while (di < dockerTimes.lastIndex && dockerTimes[di + 1].first <= t + tolerance) di++
            val (dt, cpu) = dockerTimes[di]
            values += if (kotlin.math.abs(dt - t) <= tolerance) cpu.toFloat() else null
        }
        return values
    }
}
