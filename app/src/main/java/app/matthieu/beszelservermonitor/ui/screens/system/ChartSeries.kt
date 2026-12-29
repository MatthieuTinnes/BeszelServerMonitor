package app.matthieu.beszelservermonitor.ui.screens.system

import androidx.annotation.StringRes
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.ChartRange
import app.matthieu.beszelservermonitor.data.model.ContainerStat
import app.matthieu.beszelservermonitor.data.model.ContainerStatsRecord
import app.matthieu.beszelservermonitor.data.model.GpuStats
import app.matthieu.beszelservermonitor.data.model.PveStat
import app.matthieu.beszelservermonitor.data.model.PveStatsRecord
import app.matthieu.beszelservermonitor.data.model.StatsRecord
import app.matthieu.beszelservermonitor.data.model.SystemStats
import app.matthieu.beszelservermonitor.ui.Format
import java.time.Instant
import kotlin.math.abs

/** Kind of chart in the detail carousel, in display order. */
enum class ChartKind {
    CPU, MEMORY, SWAP, SWAP_IO, DISK, INODES, DISK_IO, NETWORK, NETWORK_ERRORS, TCP,
    DOCKER_CPU, DOCKER_MEMORY, DOCKER_NETWORK, DOCKER_DISK_IO,
    LOAD, TEMPERATURE, GPU, GPU_POWER, GPU_VRAM,
    EXTRA_DISK, EXTRA_INODES, EXTRA_DISK_IO, BATTERY,
    // Proxmox guests, on their own screen
    GUEST_CPU, GUEST_MEMORY, GUEST_NETWORK, GUEST_DISK_IO,
}

enum class ChartUnit {
    PERCENT, MEMORY, NET_RATE, DISK_RATE, CELSIUS, LOAD, WATTS, COUNT;

    fun format(value: Double): String = when (this) {
        PERCENT -> Format.pct(value)
        MEMORY -> Format.memory(value)
        NET_RATE -> Format.netRate(value.toLong())
        DISK_RATE -> Format.diskRate(value.toLong())
        CELSIUS -> Format.temp(value)
        LOAD -> Format.decimal(value, 2)
        WATTS -> Format.decimal(value, if (value < 10) 1 else 0) + " W"
        COUNT -> Format.decimal(value, 0)
    }
}

/** How the headline value of a chart is computed from its shown lines. */
enum class Headline { FIRST, SUM, AVG, MAX, ALL }

/**
 * One line of a chart. [label] names an entity (sensor, container, card, mount point)
 * or, when [labelRes] is set, is a stable key for a localized name ("read", "host"…).
 */
data class ChartLine(
    val label: String,
    val points: List<Float?>,
    @StringRes val labelRes: Int? = null,
) {
    val last: Double? get() = points.lastOrNull { it != null }?.toDouble()
}

/** Data of one carousel page: lines of the same length, null for gaps. */
data class ChartData(
    /** Stable across ranges, so the lines the user picked survive a range change. */
    val key: String,
    val kind: ChartKind,
    val lines: List<ChartLine>,
    val unit: ChartUnit,
    /** Fixed top of the y axis (100 for percentages), or null to fit the data. */
    val max: Float?,
    val headline: Headline = Headline.FIRST,
    /** Entity name shown in the title of per-entity pages (mount point, GPU). */
    val name: String = "",
    /** Lines are entities the user can show or hide, drawn in the categorical palette. */
    val pickable: Boolean = false,
    /** Lines shown until the user picks; the first [ChartPicks.MAX] lines when null. */
    val defaultShown: List<String>? = null,
    val from: Instant? = null,
    val to: Instant? = null,
    /** Time of each point, null at the gaps; same length as the lines. */
    val times: List<Instant?> = emptyList(),
) {
    val series: List<List<Float?>> get() = lines.map { it.points }

    /** The point nearest to [fraction] of the width (0 = oldest, 1 = latest), skipping gaps. */
    fun pointAt(fraction: Float): Int? {
        if (times.isEmpty()) return null
        val exact = fraction.coerceIn(0f, 1f) * (times.size - 1)
        return times.indices.filter { times[it] != null }.minByOrNull { abs(it - exact) }
    }

    /**
     * One line summing up the chart for a tile's sparkline, combined like the headline:
     * the total for SUM, the hottest sensor for MAX, the first line for FIRST and ALL.
     */
    fun trend(): List<Float?> {
        if (lines.size == 1 || headline == Headline.FIRST || headline == Headline.ALL) return lines.firstOrNull()?.points.orEmpty()
        val size = lines.maxOf { it.points.size }
        return List(size) { i ->
            val values = lines.mapNotNull { it.points.getOrNull(i) }
            if (values.isEmpty()) {
                null
            } else {
                when (headline) {
                    Headline.SUM -> values.sum()
                    Headline.MAX -> values.max()
                    else -> values.average().toFloat()
                }
            }
        }
    }

    /** Top of the y axis for [trend]: the fixed max, or the data's peak with some room. */
    fun trendMax(): Float? = max ?: trend().filterNotNull().maxOrNull()?.let { it * 1.15f }?.takeIf { it > 0f }

    /** Headline of the [shown] lines at point [at], or at their latest values when null. */
    fun headline(shown: List<ChartLine> = lines, at: Int? = null): String {
        val values = shown.mapNotNull { if (at == null) it.last else it.points.getOrNull(at)?.toDouble() }
        if (values.isEmpty()) return "—"
        return when (headline) {
            Headline.FIRST -> unit.format(values.first())
            Headline.SUM -> unit.format(values.sum())
            Headline.AVG -> unit.format(values.average())
            Headline.MAX -> unit.format(values.max())
            Headline.ALL -> values.joinToString(" ") { unit.format(it) }
        }
    }
}

/**
 * Lines shown on a pickable chart, each with its palette slot. A line keeps its slot
 * while shown, so hiding one never repaints the others.
 */
object ChartPicks {
    const val MAX = 8

    fun default(chart: ChartData): Map<String, Int> =
        chart.lines.map { it.label }
            .filter { chart.defaultShown == null || it in chart.defaultShown }
            .take(MAX)
            .withIndex()
            .associate { it.value to it.index }

    fun toggle(current: Map<String, Int>, label: String): Map<String, Int> = when {
        label in current -> current - label
        current.size >= MAX -> current
        else -> current + (label to (0 until MAX).first { it !in current.values })
    }
}

object ChartSeries {

    /** Containers, or Proxmox guests, shown on a chart until the user picks. */
    private const val DOCKER_SHOWN = 5

    /**
     * Turns stats records into carousel pages. A gap longer than 1.5 × the aggregation
     * interval becomes a null point so the line breaks, like appendData() in the web UI.
     * With [peaks], CPU and I/O show the highest 1-minute value of each aggregate
     * instead of its average ("max 1 min" in the web UI).
     */
    fun build(
        records: List<StatsRecord>,
        docker: List<ContainerStatsRecord>,
        range: ChartRange,
        peaks: Boolean = false,
    ): List<ChartData> {
        val (points, times) = withGaps(records, range, StatsRecord::created, StatsRecord::stats)
        if (points.none { it != null }) return emptyList()
        val from = times.firstOrNull { it != null }?.let(Instant::ofEpochMilli)
        val to = times.lastOrNull { it != null }?.let(Instant::ofEpochMilli)
        val instants = times.map { it?.let(Instant::ofEpochMilli) }
        val containers = alignDocker(points, times, docker, range)

        fun series(f: (SystemStats) -> Number?): List<Float?> = points.map { s -> s?.let(f)?.toFloat() }
        fun line(res: Int, key: String, f: (SystemStats) -> Number?) = ChartLine(key, series(f), res)
        fun page(key: String, kind: ChartKind, lines: List<ChartLine>, unit: ChartUnit, max: Float?, headline: Headline = Headline.FIRST, name: String = "") =
            ChartData(key, kind, lines, unit, max, headline, name, from = from, to = to, times = instants)
        fun entities(key: String, kind: ChartKind, lines: List<ChartLine>, unit: ChartUnit, max: Float?, headline: Headline, shown: Int = ChartPicks.MAX) =
            ChartData(
                key, kind, lines, unit, max, headline,
                pickable = lines.size > 1,
                defaultShown = topByMean(lines, shown),
                from = from, to = to, times = instants,
            )

        val pages = mutableListOf<ChartData>()
        val dockerCpu = containers.map { c -> c?.values?.sumOf { it.cpu }?.toFloat() }
        pages += page(
            "cpu", ChartKind.CPU,
            listOfNotNull(
                line(R.string.line_host, "host") { if (peaks) it.cpuPeak else it.cpu },
                ChartLine("containers", dockerCpu, R.string.line_containers).takeIf { dockerCpu.any { it != null } },
            ),
            ChartUnit.PERCENT, 100f,
        )
        pages += page("memory", ChartKind.MEMORY, listOf(line(R.string.line_used, "used") { it.memPct }), ChartUnit.PERCENT, 100f)
        if (records.any { it.stats.swapTotalBytes > 0 }) {
            pages += page(
                "swap", ChartKind.SWAP,
                listOf(line(R.string.line_used, "used") { it.swapUsedBytes }),
                ChartUnit.MEMORY,
                records.maxOf { it.stats.swapTotalBytes }.toFloat(),
            )
            if (records.any { it.stats.swapIo.isNotEmpty() }) {
                pages += page(
                    "swap-io", ChartKind.SWAP_IO,
                    listOf(line(R.string.line_in, "in") { it.swapIo.getOrNull(0) }, line(R.string.line_out, "out") { it.swapIo.getOrNull(1) }),
                    ChartUnit.DISK_RATE, null, Headline.SUM,
                )
            }
        }
        pages += page("disk", ChartKind.DISK, listOf(line(R.string.line_used, "used") { it.diskPct }), ChartUnit.PERCENT, 100f)
        if (records.any { it.stats.inodesPct != null }) {
            pages += page("inodes", ChartKind.INODES, listOf(line(R.string.line_used, "used") { it.inodesPct }), ChartUnit.PERCENT, 100f)
        }
        pages += page(
            "disk-io", ChartKind.DISK_IO,
            listOf(
                line(R.string.line_read, "read") { if (peaks) it.diskReadPeakBps else it.diskReadBps },
                line(R.string.line_write, "write") { if (peaks) it.diskWritePeakBps else it.diskWriteBps },
            ),
            ChartUnit.DISK_RATE, null, Headline.SUM,
        )
        pages += page(
            "network", ChartKind.NETWORK,
            listOf(
                line(R.string.line_in, "in") { if (peaks) it.netRecvPeakBps else it.netRecvBps },
                line(R.string.line_out, "out") { if (peaks) it.netSentPeakBps else it.netSentBps },
            ),
            ChartUnit.NET_RATE, null, Headline.SUM,
        )
        if (records.any { it.stats.netErrors.isNotEmpty() }) {
            // Every interface together, as in the web UI.
            pages += entities(
                "network-errors", ChartKind.NETWORK_ERRORS,
                listOf(
                    line(R.string.line_errors_in, "errors-in") { it.netErrorCount(1) },
                    line(R.string.line_errors_out, "errors-out") { it.netErrorCount(0) },
                    line(R.string.line_discards_in, "discards-in") { it.netErrorCount(3) },
                    line(R.string.line_discards_out, "discards-out") { it.netErrorCount(2) },
                ),
                ChartUnit.COUNT, null, Headline.SUM,
            )
        }
        if (records.any { it.stats.tcpConnections.isNotEmpty() }) {
            pages += page(
                "tcp", ChartKind.TCP,
                listOf(
                    line(R.string.line_tcp_established, "established") { it.tcpConnections.getOrNull(0) },
                    line(R.string.line_tcp_time_wait, "time-wait") { it.tcpConnections.getOrNull(1) },
                    line(R.string.line_tcp_total, "total") { it.tcpConnections.getOrNull(2) },
                ),
                ChartUnit.COUNT, null,
            )
        }

        if (containers.any { it != null }) {
            fun perContainer(f: (ContainerStat) -> Number?): List<ChartLine> =
                containers.filterNotNull().flatMap { it.keys }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
                    .map { name -> ChartLine(name, containers.map { c -> c?.get(name)?.let(f)?.toFloat() }) }
                    .filter { l -> l.points.any { it != null } }
            pages += entities("docker-cpu", ChartKind.DOCKER_CPU, perContainer { it.cpu }, ChartUnit.PERCENT, null, Headline.SUM, DOCKER_SHOWN)
            pages += entities(
                "docker-memory", ChartKind.DOCKER_MEMORY,
                perContainer { it.mem * 1024 * 1024 }, ChartUnit.MEMORY, null, Headline.SUM, DOCKER_SHOWN,
            )
            val net = perContainer { it.netBps }
            if (net.any { l -> l.points.any { (it ?: 0f) > 0f } }) {
                pages += entities("docker-network", ChartKind.DOCKER_NETWORK, net, ChartUnit.NET_RATE, null, Headline.SUM, DOCKER_SHOWN)
            }
            // Only the containers that report it: no line at all with an agent that does not.
            val disk = perContainer { it.diskBps }
            if (disk.isNotEmpty()) {
                pages += entities("docker-disk-io", ChartKind.DOCKER_DISK_IO, disk, ChartUnit.DISK_RATE, null, Headline.SUM, DOCKER_SHOWN)
            }
        }

        if (records.any { it.stats.loadAvg.isNotEmpty() }) {
            pages += page(
                "load", ChartKind.LOAD,
                listOf(R.string.line_load1, R.string.line_load5, R.string.line_load15).mapIndexed { i, res ->
                    line(res, "load$i") { it.loadAvg.getOrNull(i) }
                },
                ChartUnit.LOAD, null, Headline.ALL,
            )
        }

        val sensors = records.flatMap { it.stats.temperatures.keys }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
        if (sensors.isNotEmpty()) {
            pages += entities(
                "temperature", ChartKind.TEMPERATURE,
                sensors.map { name -> ChartLine(name, series { it.temperatures[name] }) },
                ChartUnit.CELSIUS, null, Headline.MAX,
            )
        }

        val gpuIds = records.flatMap { it.stats.gpus.keys }.distinct().sorted()
        if (gpuIds.isNotEmpty()) {
            val names = gpuNames(records, gpuIds)
            fun perGpu(f: (GpuStats) -> Double) =
                gpuIds.map { id -> ChartLine(names.getValue(id), series { s -> s.gpus[id]?.let(f) }) }
            pages += entities("gpu", ChartKind.GPU, perGpu { it.usage }, ChartUnit.PERCENT, 100f, Headline.AVG)
            if (records.any { r -> r.stats.gpus.values.any { it.power > 0 } }) {
                pages += entities("gpu-power", ChartKind.GPU_POWER, perGpu { it.power }, ChartUnit.WATTS, null, Headline.SUM)
            }
            gpuIds.forEach { id ->
                val total = records.maxOf { it.stats.gpus[id]?.memTotal ?: 0.0 }
                if (total > 0) {
                    pages += page(
                        "gpu-vram:$id", ChartKind.GPU_VRAM,
                        listOf(line(R.string.line_used, "used") { s -> s.gpus[id]?.let { it.memUsed * 1024 * 1024 } }),
                        ChartUnit.MEMORY, (total * 1024 * 1024).toFloat(),
                        name = names.getValue(id),
                    )
                }
            }
        }

        val mounts = records.flatMap { it.stats.extraFs.keys }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
        if (mounts.isNotEmpty()) {
            pages += entities(
                "extra-disk", ChartKind.EXTRA_DISK,
                mounts.map { name -> ChartLine(name, series { it.extraFs[name]?.pct }) },
                ChartUnit.PERCENT, 100f, Headline.MAX,
            )
            // Some file systems, such as btrfs, have no inode count.
            val withInodes = mounts.filter { name -> records.any { it.stats.extraFs[name]?.inodesPct != null } }
            if (withInodes.isNotEmpty()) {
                pages += entities(
                    "extra-inodes", ChartKind.EXTRA_INODES,
                    withInodes.map { name -> ChartLine(name, series { it.extraFs[name]?.inodesPct }) },
                    ChartUnit.PERCENT, 100f, Headline.MAX,
                )
            }
            mounts.forEach { name ->
                pages += page(
                    "extra-disk-io:$name", ChartKind.EXTRA_DISK_IO,
                    listOf(
                        line(R.string.line_read, "read") { s -> s.extraFs[name]?.let { if (peaks) it.readPeakBps else it.readBps } },
                        line(R.string.line_write, "write") { s -> s.extraFs[name]?.let { if (peaks) it.writePeakBps else it.writeBps } },
                    ),
                    ChartUnit.DISK_RATE, null, Headline.SUM, name = name,
                )
            }
        }

        if (records.any { (it.stats.batteryPct ?: 0) > 0 }) {
            pages += page("battery", ChartKind.BATTERY, listOf(line(R.string.line_charge, "charge") { it.batteryPct }), ChartUnit.PERCENT, 100f)
        }
        return pages.filter { it.lines.isNotEmpty() }
    }

    /** The charts of the Proxmox guests screen: one line per guest, null while it is not running. */
    fun guests(records: List<PveStatsRecord>, range: ChartRange): List<ChartData> {
        val (points, times) = withGaps(records, range, PveStatsRecord::created) { r -> r.stats.associateBy { it.vmid } }
        // The latest name of each guest, with its ID when two share it.
        val names = points.filterNotNull().flatMap { it.values }.associate { it.vmid to it.name.ifBlank { it.vmid.toString() } }
        if (names.isEmpty()) return emptyList()
        val shared = names.values.groupingBy { it }.eachCount()
        val labels = names
            .mapValues { (id, name) -> if (shared.getValue(name) > 1) "$name #$id" else name }
            .toList()
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second })
        val instants = times.map { it?.let(Instant::ofEpochMilli) }

        fun page(key: String, kind: ChartKind, unit: ChartUnit, f: (PveStat) -> Number): ChartData {
            val lines = labels.map { (id, label) -> ChartLine(label, points.map { p -> p?.get(id)?.let(f)?.toFloat() }) }
            return ChartData(
                key, kind, lines, unit, null, Headline.SUM,
                pickable = lines.size > 1,
                defaultShown = topByMean(lines, DOCKER_SHOWN),
                from = instants.firstOrNull { it != null }, to = instants.lastOrNull { it != null }, times = instants,
            )
        }
        return buildList {
            add(page("guest-cpu", ChartKind.GUEST_CPU, ChartUnit.PERCENT) { it.cpu })
            add(page("guest-memory", ChartKind.GUEST_MEMORY, ChartUnit.MEMORY) { it.mem * 1024 * 1024 })
            val stats = records.flatMap { it.stats }
            if (stats.any { it.netBps > 0 }) add(page("guest-network", ChartKind.GUEST_NETWORK, ChartUnit.NET_RATE) { it.netBps })
            if (stats.any { it.diskBps > 0 }) add(page("guest-disk-io", ChartKind.GUEST_DISK_IO, ChartUnit.DISK_RATE) { it.diskBps })
        }
    }

    /** The [value] of each record with a null inserted at each gap, and the time of each point. */
    private fun <R, T : Any> withGaps(records: List<R>, range: ChartRange, created: (R) -> String, value: (R) -> T): Pair<List<T?>, List<Long?>> {
        val out = ArrayList<T?>(records.size + 4)
        val times = ArrayList<Long?>(records.size + 4)
        var prev: Instant? = null
        val limit = range.intervalSeconds * 1500 // ms, 1.5 × interval
        for (r in records) {
            val t = Format.parseDate(created(r))
            if (prev != null && t != null && t.toEpochMilli() - prev.toEpochMilli() > limit) {
                out += null
                times += null
            }
            out += value(r)
            times += t?.toEpochMilli()
            if (t != null) prev = t
        }
        return out to times
    }

    /** Containers of the `container_stats` record nearest to each point, by name. */
    private fun alignDocker(
        points: List<SystemStats?>,
        times: List<Long?>,
        docker: List<ContainerStatsRecord>,
        range: ChartRange,
    ): List<Map<String, ContainerStat>?> {
        if (docker.isEmpty()) return points.map { null }
        val dockerTimes = docker.map { Format.parseDate(it.created)?.toEpochMilli() ?: 0L }
        val tolerance = range.intervalSeconds * 500 // ms, half an interval
        var di = 0
        return points.indices.map { i ->
            val t = times[i]
            if (points[i] == null || t == null) return@map null
            while (di < dockerTimes.lastIndex && dockerTimes[di + 1] <= t + tolerance) di++
            if (abs(dockerTimes[di] - t) <= tolerance) docker[di].stats.associateBy { it.name } else null
        }
    }

    /** The [n] lines with the highest average, or null when every line fits. */
    private fun topByMean(lines: List<ChartLine>, n: Int): List<String>? {
        if (lines.size <= n) return null
        return lines.sortedByDescending { l -> l.points.filterNotNull().average().takeIf { !it.isNaN() } ?: 0.0 }
            .take(n)
            .map { it.label }
    }

    /** Card names, with the id appended when two cards share a model name. */
    private fun gpuNames(records: List<StatsRecord>, ids: List<String>): Map<String, String> {
        val raw = ids.associateWith { id ->
            records.asReversed().firstNotNullOfOrNull { it.stats.gpus[id]?.name?.takeIf(String::isNotBlank) } ?: id
        }
        val dup = raw.values.groupingBy { it }.eachCount()
        return raw.mapValues { (id, name) -> if ((dup[name] ?: 0) > 1 && name != id) "$name #$id" else name }
    }
}
