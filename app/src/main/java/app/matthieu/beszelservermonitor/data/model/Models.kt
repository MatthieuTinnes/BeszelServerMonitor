package app.matthieu.beszelservermonitor.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Records of the Beszel hub (PocketBase collections), as of Beszel 0.22.
 * Field names follow the hub's compact JSON keys; see internal/entities/system/system.go
 * and internal/migrations in henrygd/beszel. Every field has a default so older hubs and
 * agents that omit keys still parse.
 */

@Serializable
data class ListResult<T>(
    val page: Int = 1,
    val perPage: Int = 0,
    val totalItems: Int = -1,
    val totalPages: Int = -1,
    val items: List<T> = emptyList(),
)

@Serializable
data class AuthResponse(
    val token: String,
    val record: UserRecord,
)

@Serializable
data class UserRecord(
    val id: String = "",
    val email: String = "",
    val username: String = "",
    val role: String = "",
)

@Serializable
data class HubInfo(
    @SerialName("v") val version: String = "",
    val key: String = "",
)

enum class SystemStatus { UP, DOWN, PAUSED, PENDING;

    companion object {
        fun from(value: String) = when (value) {
            "up" -> UP
            "down" -> DOWN
            "paused" -> PAUSED
            else -> PENDING
        }
    }
}

@Serializable
data class SystemRecord(
    val id: String,
    val name: String = "",
    @SerialName("status") val rawStatus: String = "pending",
    val host: String = "",
    val port: String = "",
    val info: SystemInfo = SystemInfo(),
    val updated: String = "",
    /** Names given in the web UI, compared ignoring case; null or missing before Beszel 0.22. */
    val tags: List<String> = emptyList(),
) {
    val status: SystemStatus get() = SystemStatus.from(rawStatus)
}

/** The `info` field of a system: the latest summary sent by its agent. */
@Serializable
data class SystemInfo(
    @SerialName("h") val hostname: String = "",
    @SerialName("k") val kernel: String = "",
    @SerialName("c") val cores: Int = 0,
    @SerialName("t") val threads: Int = 0,
    @SerialName("m") val cpuModel: String = "",
    @SerialName("u") val uptimeSeconds: Long = 0,
    val cpu: Double = 0.0,
    @SerialName("mp") val memPct: Double = 0.0,
    @SerialName("dp") val diskPct: Double = 0.0,
    /** Root file system only; 0 before Beszel 0.22. */
    @SerialName("ip") val inodesPct: Double = 0.0,
    /** Deprecated bandwidth in MB/s, used when [bandwidthBytes] is absent. */
    @SerialName("b") val bandwidthMb: Double = 0.0,
    @SerialName("bb") val bandwidthBytes: Long = 0,
    @SerialName("v") val agentVersion: String = "",
    @SerialName("g") val gpuPct: Double = 0.0,
    @SerialName("dt") val dashboardTemp: Double = 0.0,
    @SerialName("os") val os: Int = 0,
    @SerialName("la") val loadAvg: List<Double> = emptyList(),
    @SerialName("efs") val extraFsPct: Map<String, Double> = emptyMap(),
    /** [total services, failed services] */
    @SerialName("sv") val services: List<Int> = emptyList(),
    /** [percent, charge state] */
    @SerialName("bat") val battery: List<Int> = emptyList(),
    @SerialName("rdn") val rootDiskName: String = "",
    /** [total, security, phased]: security is missing when unknown, phased (not in the total) when 0. */
    @SerialName("pu") val packageUpdates: List<Int> = emptyList(),
    @SerialName("jl") val systemdLogs: Boolean = false,
    @SerialName("p") val podman: Boolean = false,
    // Set by the hub since Beszel 0.22, missing before.
    /** Null when the system has no swap. */
    @SerialName("sp") val swapPct: Double? = null,
    /** Bytes per second. */
    @SerialName("bs") val sentBytes: Long? = null,
    @SerialName("br") val receivedBytes: Long? = null,
    /** [running, with issues]: unhealthy running containers and crashed ones. */
    @SerialName("cn") val containers: List<Int> = emptyList(),
    /** Unix seconds of the last data from the agent; 0 when unknown. */
    @SerialName("ls") val lastSeen: Long = 0,
    /** The agent is set up to read Proxmox VE, even if its last attempt failed. */
    @SerialName("pvc") val proxmoxConfigured: Boolean = false,
    /** Proxmox VE guests: [total, running]; missing when the last attempt failed. */
    @SerialName("pve") val guests: List<Int> = emptyList(),
) {
    val hasProxmox: Boolean get() = proxmoxConfigured || guests.isNotEmpty()
    val bandwidthBytesPerSec: Long
        get() = if (bandwidthBytes > 0) bandwidthBytes else (bandwidthMb * 1024 * 1024).toLong()
    val failedServices: Int get() = services.getOrNull(1) ?: 0
    val totalServices: Int get() = services.getOrNull(0) ?: 0
}

/** `system_details`: static host facts (newer agents; older ones put them in [SystemInfo]). */
@Serializable
data class SystemDetails(
    val id: String = "",
    val system: String = "",
    val hostname: String = "",
    val os: Int = 0,
    @SerialName("os_name") val osName: String = "",
    val kernel: String = "",
    val cpu: String = "",
    val arch: String = "",
    val cores: Int = 0,
    val threads: Int = 0,
    val memory: Long = 0,
    val podman: Boolean = false,
)

/** One point of `system_stats`. */
@Serializable
data class StatsRecord(
    val created: String = "",
    val stats: SystemStats = SystemStats(),
)

@Serializable
data class SystemStats(
    val cpu: Double = 0.0,
    /** Highest 1-minute CPU inside a longer aggregate ("max 1 min" in the web UI). */
    @SerialName("cpum") val cpuMax: Double? = null,
    @SerialName("m") val memGb: Double = 0.0,
    @SerialName("mu") val memUsedGb: Double = 0.0,
    @SerialName("mp") val memPct: Double = 0.0,
    @SerialName("mb") val memBuffCacheGb: Double = 0.0,
    @SerialName("s") val swapGb: Double = 0.0,
    @SerialName("su") val swapUsedGb: Double = 0.0,
    @SerialName("d") val diskTotalGb: Double = 0.0,
    @SerialName("du") val diskUsedGb: Double = 0.0,
    @SerialName("dp") val diskPct: Double = 0.0,
    @SerialName("dr") val diskReadMb: Double = 0.0,
    @SerialName("dw") val diskWriteMb: Double = 0.0,
    @SerialName("ns") val netSentMb: Double = 0.0,
    @SerialName("nr") val netRecvMb: Double = 0.0,
    @SerialName("drm") val diskReadMaxMb: Double? = null,
    @SerialName("dwm") val diskWriteMaxMb: Double? = null,
    @SerialName("nsm") val netSentMaxMb: Double? = null,
    @SerialName("nrm") val netRecvMaxMb: Double? = null,
    /** Max of [bandwidth]: [sent, received] bytes per second */
    @SerialName("bm") val bandwidthMax: List<Long> = emptyList(),
    /** [sent, received] bytes per second */
    @SerialName("b") val bandwidth: List<Long> = emptyList(),
    @SerialName("t") val temperatures: Map<String, Double> = emptyMap(),
    @SerialName("efs") val extraFs: Map<String, FsStats> = emptyMap(),
    @SerialName("g") val gpus: Map<String, GpuStats> = emptyMap(),
    @SerialName("la") val loadAvg: List<Double> = emptyList(),
    @SerialName("bat") val battery: List<Int> = emptyList(),
    /** [read, write] bytes per second */
    @SerialName("dio") val diskIo: List<Long> = emptyList(),
    /** Max of [diskIo]: [read, write] bytes per second */
    @SerialName("diom") val diskIoMax: List<Long> = emptyList(),
    @SerialName("f") val fans: Map<String, Int> = emptyMap(),
    /** [total, used, buff/cache, zfs arc] bytes */
    @SerialName("mem") val memBytes: List<Long> = emptyList(),
    /** [total, used] bytes */
    @SerialName("swap") val swapBytes: List<Long> = emptyList(),
    // Since Beszel 0.22; missing before, and when the agent's OS does not report them.
    /** Inodes of the root file system. */
    @SerialName("it") val inodesTotal: Double = 0.0,
    @SerialName("iu") val inodesUsed: Double = 0.0,
    /** TCP sockets: [established, time wait, total] */
    @SerialName("tcp") val tcpConnections: List<Long> = emptyList(),
    /** [in, out] bytes per second; zeros are a real reading */
    @SerialName("swio") val swapIo: List<Long> = emptyList(),
    /** By interface, counts since the previous point: [errors sent, errors received, discards sent, discards received] */
    @SerialName("nie") val netErrors: Map<String, List<Long>> = emptyMap(),
) {
    val memTotalBytes: Long get() = memBytes.getOrNull(0) ?: gb(memGb)
    val memUsedBytes: Long get() = memBytes.getOrNull(1) ?: gb(memUsedGb)
    val swapTotalBytes: Long get() = swapBytes.getOrNull(0) ?: gb(swapGb)
    val swapUsedBytes: Long get() = swapBytes.getOrNull(1) ?: gb(swapUsedGb)
    val netSentBps: Long get() = bandwidth.getOrNull(0) ?: mb(netSentMb)
    val netRecvBps: Long get() = bandwidth.getOrNull(1) ?: mb(netRecvMb)
    val diskReadBps: Long get() = diskIo.getOrNull(0) ?: mb(diskReadMb)
    val diskWriteBps: Long get() = diskIo.getOrNull(1) ?: mb(diskWriteMb)
    val inodesPct: Double? get() = if (inodesTotal > 0) inodesUsed / inodesTotal * 100 else null
    val maxTemperature: Double? get() = temperatures.values.maxOrNull()

    // Peaks of a longer aggregate; equal to the averages when the hub sent none.
    val cpuPeak: Double get() = cpuMax ?: cpu
    val netSentPeakBps: Long get() = bandwidthMax.getOrNull(0) ?: netSentMaxMb?.let(this::mb) ?: netSentBps
    val netRecvPeakBps: Long get() = bandwidthMax.getOrNull(1) ?: netRecvMaxMb?.let(this::mb) ?: netRecvBps
    val diskReadPeakBps: Long get() = diskIoMax.getOrNull(0) ?: diskReadMaxMb?.let(this::mb) ?: diskReadBps
    val diskWritePeakBps: Long get() = diskIoMax.getOrNull(1) ?: diskWriteMaxMb?.let(this::mb) ?: diskWriteBps
    val batteryPct: Int? get() = battery.getOrNull(0)

    /** The [index] count of [netErrors] over every interface, or null when there is none. */
    fun netErrorCount(index: Int): Long? =
        if (netErrors.isEmpty()) null else netErrors.values.sumOf { it.getOrNull(index) ?: 0L }

    private fun gb(v: Double) = (v * 1024 * 1024 * 1024).toLong()
    private fun mb(v: Double) = (v * 1024 * 1024).toLong()
}

@Serializable
data class FsStats(
    @SerialName("d") val totalGb: Double = 0.0,
    @SerialName("du") val usedGb: Double = 0.0,
    /** Deprecated MB/s, used when the byte fields are absent. */
    @SerialName("r") val readMb: Double = 0.0,
    @SerialName("w") val writeMb: Double = 0.0,
    @SerialName("rm") val readMaxMb: Double? = null,
    @SerialName("wm") val writeMaxMb: Double? = null,
    @SerialName("rb") val readBytes: Long? = null,
    @SerialName("wb") val writeBytes: Long? = null,
    @SerialName("rbm") val readMaxBytes: Long? = null,
    @SerialName("wbm") val writeMaxBytes: Long? = null,
    @SerialName("it") val inodesTotal: Double = 0.0,
    @SerialName("iu") val inodesUsed: Double = 0.0,
) {
    val inodesPct: Double? get() = if (inodesTotal > 0) inodesUsed / inodesTotal * 100 else null
    val pct: Double get() = if (totalGb > 0) usedGb / totalGb * 100 else 0.0
    val readBps: Long get() = readBytes ?: mb(readMb)
    val writeBps: Long get() = writeBytes ?: mb(writeMb)
    val readPeakBps: Long get() = readMaxBytes ?: readMaxMb?.let(this::mb) ?: readBps
    val writePeakBps: Long get() = writeMaxBytes ?: writeMaxMb?.let(this::mb) ?: writeBps

    private fun mb(v: Double) = (v * 1024 * 1024).toLong()
}

@Serializable
data class GpuStats(
    @SerialName("n") val name: String = "",
    @SerialName("u") val usage: Double = 0.0,
    @SerialName("mu") val memUsed: Double = 0.0,
    @SerialName("mt") val memTotal: Double = 0.0,
    @SerialName("p") val power: Double = 0.0,
)

/** One point of `container_stats`: every container of a system at that time. */
@Serializable
data class ContainerStatsRecord(
    val created: String = "",
    val stats: List<ContainerStat> = emptyList(),
)

@Serializable
data class ContainerStat(
    @SerialName("n") val name: String = "",
    @SerialName("c") val cpu: Double = 0.0,
    /** MB */
    @SerialName("m") val mem: Double = 0.0,
    /** Deprecated MB/s, used when [bandwidth] is absent. */
    @SerialName("ns") val netSentMb: Double = 0.0,
    @SerialName("nr") val netRecvMb: Double = 0.0,
    /** [sent, received] bytes per second */
    @SerialName("b") val bandwidth: List<Long> = emptyList(),
    /** [read, write] bytes per second; missing when not reported */
    @SerialName("d") val diskIo: List<Long> = emptyList(),
) {
    val diskBps: Long? get() = if (diskIo.size >= 2) diskIo[0] + diskIo[1] else null
    val netBps: Long
        get() = if (bandwidth.size >= 2) bandwidth[0] + bandwidth[1] else ((netSentMb + netRecvMb) * 1024 * 1024).toLong()
}

enum class ContainerHealth { NONE, STARTING, HEALTHY, UNHEALTHY;

    companion object {
        fun from(value: Int) = entries.getOrElse(value) { NONE }
    }
}

private val EXIT_CODE = Regex("""^Exited \((\d+)\)""")

/** `containers`: the live state of one Docker / Podman container. */
@Serializable
data class ContainerRecord(
    val id: String,
    val system: String = "",
    val name: String = "",
    val status: String = "",
    @SerialName("health") val rawHealth: Int = 0,
    val cpu: Double = 0.0,
    /** MB */
    val memory: Double = 0.0,
    /** Sent and received, bytes per second */
    val net: Double = 0.0,
    val image: String = "",
    val ports: String = "",
    /** Unix milliseconds */
    val updated: Long = 0,
    val updatable: Boolean = false,
    /** Swarm stack or Compose project; empty for a lone container and before Beszel 0.22. */
    val stack: String = "",
    /** False when the agent does not report disk I/O: [diskRead] and [diskWrite] then mean nothing. */
    val diskIo: Boolean = false,
    /** Bytes per second */
    val diskRead: Double = 0.0,
    val diskWrite: Double = 0.0,
) {
    val health: ContainerHealth get() = ContainerHealth.from(rawHealth)

    // Same rules as the hub (IsStoppedStatus and IsCrashedStatus in entities/container). Stopped
    // containers are only listed when the agent has DOCKER_STOPPED_CONTAINERS=true.
    val isPaused: Boolean get() = status.endsWith("(Paused)", ignoreCase = true)
    /** Old agents send running containers without a status. */
    val isRunning: Boolean get() = status.isEmpty() || (status.startsWith("Up", ignoreCase = true) && !isPaused)
    /** Restarting in a loop, dead, or exited with an error; 0 and 143 (SIGTERM) are normal stops. */
    val isCrashed: Boolean
        get() = status.startsWith("Restarting") || status.startsWith("Dead") ||
            EXIT_CODE.find(status)?.groupValues?.get(1)?.let { it != "0" && it != "143" } == true
    val hasProblem: Boolean get() = health == ContainerHealth.UNHEALTHY || isCrashed
}

/** `pve_guests`: a virtual machine or LXC container of a Proxmox VE node (Beszel 0.22+). */
@Serializable
data class PveGuestRecord(
    val id: String,
    val system: String = "",
    val vmid: Long = 0,
    val name: String = "",
    /** "qemu" or "lxc" */
    val type: String = "",
    /** "running", "stopped", "paused", "suspended" or "unknown" */
    val status: String = "",
    /** Percent of the host's CPU */
    val cpu: Double = 0.0,
    /** vCPUs; can be fractional for LXC */
    @SerialName("maxcpu") val vcpus: Double = 0.0,
    /** Bytes */
    val mem: Long = 0,
    @SerialName("maxmem") val memTotal: Long = 0,
    /** Bytes used; always 0 for qemu, whose usage Proxmox does not know */
    val disk: Long = 0,
    @SerialName("maxdisk") val diskTotal: Long = 0,
    /** Bytes per second */
    val netSent: Long = 0,
    val netRecv: Long = 0,
    val diskRead: Long = 0,
    val diskWrite: Long = 0,
    @SerialName("uptime") val uptimeSeconds: Long = 0,
    @SerialName("tags") val rawTags: String = "",
    /** State in the high-availability manager; empty when not managed */
    @SerialName("hastate") val haState: String = "",
) {
    val isRunning: Boolean get() = status == "running"
    val isVm: Boolean get() = type == "qemu"
    val tags: List<String> get() = rawTags.split(';').map { it.trim() }.filter { it.isNotEmpty() }
    val memPct: Double get() = if (memTotal > 0) mem * 100.0 / memTotal else 0.0
}

/** One point of `pve_stats`: every running guest of a system at that time. */
@Serializable
data class PveStatsRecord(
    val created: String = "",
    val stats: List<PveStat> = emptyList(),
)

@Serializable
data class PveStat(
    @SerialName("i") val vmid: Long = 0,
    @SerialName("n") val name: String = "",
    /** Percent of the host's CPU */
    @SerialName("c") val cpu: Double = 0.0,
    /** MB */
    @SerialName("m") val mem: Double = 0.0,
    /** [sent, received] bytes per second; left out when both are 0 */
    @SerialName("b") val bandwidth: List<Long> = emptyList(),
    /** [read, write] bytes per second; left out when both are 0 */
    @SerialName("d") val diskIo: List<Long> = emptyList(),
) {
    val netBps: Long get() = bandwidth.sum()
    val diskBps: Long get() = diskIo.sum()
}

enum class ServiceState { ACTIVE, INACTIVE, FAILED, ACTIVATING, DEACTIVATING, RELOADING;

    companion object {
        fun from(value: Int) = entries.getOrElse(value) { INACTIVE }
    }
}

@Serializable
data class SystemdServiceRecord(
    val id: String,
    val system: String = "",
    val name: String = "",
    @SerialName("state") val rawState: Int = 1,
    val sub: Int = 4,
    val cpu: Double = 0.0,
    val cpuPeak: Double = 0.0,
    /** bytes */
    val memory: Long = 0,
    val memPeak: Long = 0,
    val updated: Long = 0,
) {
    val state: ServiceState get() = ServiceState.from(rawState)
}

@Serializable
data class SmartDeviceRecord(
    val id: String,
    val system: String = "",
    val name: String = "",
    val model: String = "",
    val state: String = "",
    /** bytes */
    val capacity: Long = 0,
    val temp: Double = 0.0,
    val firmware: String = "",
    val serial: String = "",
    val type: String = "",
    val hours: Long = 0,
    val cycles: Long = 0,
) {
    val healthy: Boolean get() = state.equals("PASSED", true) || state.equals("OK", true)
}

/** The `attributes` field of a `smart_devices` record, fetched on demand (it can be long). */
@Serializable
data class SmartAttributes(
    val attributes: List<SmartAttribute> = emptyList(),
)

/**
 * One S.M.A.R.T. attribute (smart.SmartAttribute in the agent). ATA disks fill the normalised
 * [value], [worst] and [threshold]; NVMe counters only have a [name] and a [raw] value.
 */
@Serializable
data class SmartAttribute(
    @SerialName("id") val id: Int = 0,
    @SerialName("n") val name: String = "",
    @SerialName("v") val value: Int = 0,
    @SerialName("w") val worst: Int = 0,
    @SerialName("t") val threshold: Int = 0,
    @SerialName("rv") val raw: ULong = 0u,
    /** Raw value as smartctl prints it, when it is not a plain number. */
    @SerialName("rs") val rawString: String = "",
    /** "now" or "past" when the attribute fell below its threshold. */
    @SerialName("wf") val whenFailed: String = "",
) {
    val rawText: String get() = rawString.ifBlank { raw.toString() }
    val hasNormalised: Boolean get() = value > 0 || worst > 0 || threshold > 0
    val failing: Boolean get() = whenFailed.isNotBlank() || (threshold > 0 && value in 1..threshold)
}

@Serializable
data class AlertRecord(
    val id: String,
    val system: String = "",
    val name: String = "",
    val value: Double = 0.0,
    /** minutes the value must stay above the threshold */
    val min: Double = 0.0,
    val triggered: Boolean = false,
    val updated: String = "",
)

@Serializable
data class AlertHistoryRecord(
    val id: String,
    val system: String = "",
    @SerialName("alert_id") val alertId: String = "",
    val name: String = "",
    val value: Double = 0.0,
    val created: String = "",
    /** empty while the alert is still active */
    val resolved: String = "",
)

@Serializable
data class LogsResponse(val logs: String = "")

@Serializable
data class ContainerInfoResponse(val info: String = "")

/** A PocketBase realtime event for a record of a subscribed collection. */
data class RealtimeEvent(
    val topic: String,
    val action: String,
    val record: kotlinx.serialization.json.JsonObject,
)
