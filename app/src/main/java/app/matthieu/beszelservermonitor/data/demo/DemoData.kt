package app.matthieu.beszelservermonitor.data.demo

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * The made-up homelab served by [DemoHub]: ten systems, one offline and one paused, with their
 * containers, Proxmox guests, services, disks and alert rules, in the JSON of a Beszel 0.22 hub.
 */
internal object DemoData {

    class DemoSystem(
        val id: String,
        val name: String,
        val status: String,
        val host: String,
        val cpu: Double,
        val mem: Double,
        val disk: Double,
        val os: String,
        val cpuModel: String,
        val cores: Int,
        val memGb: Int,
        val uptimeDays: Int,
        val temp: Double = 0.0,
        val gpu: Double = 0.0,
        val bandwidth: Long = 0,
        val agent: String = "0.22.0",
        val services: Int = 0,
        val failedServices: Int = 0,
        /** Minutes since the agent last reported: how long an offline or paused system has been silent. */
        val silentMin: Long = 0,
        val tags: List<String> = emptyList(),
        /** Percent in use, or null without swap. */
        val swap: Double? = null,
    ) {
        /** The record as the hub lists it. With a [tick], the busy values drift from one tick to the next. */
        fun json(tick: Int?) = buildJsonObject {
            val w = if (tick != null && status == "up") wave(tick, id.hashCode() % 97) else 0.0
            val cpu = if (w == 0.0) cpu else round1((cpu * (1 + 0.25 * w)).coerceIn(0.5, 99.0))
            val mem = if (w == 0.0) mem else round1(mem + 0.8 * w)
            val bandwidth = (bandwidth * (1 + 0.4 * w)).roundToLong()
            put("id", id)
            put("name", name)
            put("status", status)
            put("host", host)
            put("port", "45876")
            put("updated", pbDate(Instant.now().minus(silentMin, ChronoUnit.MINUTES)))
            putJsonArray("tags") { tags.forEach { add(it) } }
            putJsonObject("info") {
                if (status == "pending") return@putJsonObject
                put("ls", Instant.now().epochSecond - silentMin * 60)
                put("h", name)
                put("k", "6.8.0-49-generic")
                put("c", cores)
                put("t", cores * 2)
                put("m", cpuModel)
                put("u", uptimeDays * 86_400L + 13_320)
                put("cpu", cpu)
                put("mp", mem)
                put("dp", disk)
                put("bb", bandwidth)
                put("bs", bandwidth / 4)
                put("br", bandwidth - bandwidth / 4)
                if (swap != null) put("sp", swap)
                val guests = GUESTS.filter { it.system == id }
                if (guests.isNotEmpty()) {
                    put("pvc", true)
                    putJsonArray("pve") { add(guests.size); add(guests.count { it.running }) }
                }
                val containers = CONTAINERS.filter { it.system == id }
                if (containers.isNotEmpty()) putJsonArray("cn") { add(containers.count { it.running }); add(containers.count { it.problem }) }
                put("v", agent)
                if (gpu > 0) put("g", gpu)
                if (temp > 0) put("dt", temp)
                putJsonArray("la") { add(cpu / 25); add(cpu / 30); add(cpu / 35) }
                if (services > 0) putJsonArray("sv") { add(services); add(failedServices) }
                // Journals can be read; the store screenshots, without a tick, leave the button out.
                if (services > 0 && tick != null) put("jl", true)
            }
        }

        fun details() = buildJsonObject {
            put("id", "det-$id")
            put("system", id)
            put("hostname", name)
            put("os_name", os)
            put("kernel", "6.8.0-49-generic")
            put("cpu", cpuModel)
            put("arch", "x86_64")
            put("cores", cores)
            put("threads", cores * 2)
            put("memory", memGb * GIB)
        }
    }

    class DemoContainer(
        val id: String,
        val system: String,
        val name: String,
        val image: String,
        val cpu: Double,
        val memory: Double,
        /** MB/s */
        val net: Double,
        val status: String = "Up 6 days",
        val health: Int = 2,
        val ports: String = "",
        val updatable: Boolean = false,
        /** Compose project or Swarm stack. */
        val stack: String = "",
    ) {
        /** Usual [read, write] bytes per second. */
        val disk: Pair<Long, Long> get() = (cpu * 22_000).roundToLong() to (memory * 90).roundToLong()
        val running: Boolean get() = status.startsWith("Up")
        val problem: Boolean get() = health == 3

        fun json(tick: Int?) = buildJsonObject {
            val w = if (tick != null) wave(tick, id.hashCode() % 97) else 0.0
            val cpu = if (w == 0.0) cpu else round2(max(0.05, cpu * (1 + 0.3 * w)))
            val net = if (w == 0.0) net else round2(net * (1 + 0.4 * w))
            put("id", id)
            put("system", system)
            put("name", name)
            put("status", status)
            put("health", health)
            put("cpu", cpu)
            put("memory", memory)
            put("net", (net * 1_000_000).roundToLong())
            put("image", image)
            put("ports", ports)
            put("updated", System.currentTimeMillis())
            put("updatable", updatable)
            put("stack", stack)
            put("diskIo", true)
            put("diskRead", (disk.first * (1 + 0.4 * w)).roundToLong())
            put("diskWrite", (disk.second * (1 - 0.4 * w)).roundToLong())
        }
    }

    class DemoGuest(
        val vmid: Int,
        val name: String,
        /** "qemu" or "lxc" */
        val type: String,
        /** Percent of the host's CPU. */
        val cpu: Double,
        val vcpus: Int,
        val memMb: Double,
        val memMaxGb: Int,
        val diskGb: Int,
        val diskMaxGb: Int,
        /** Bytes per second. */
        val net: Long = 0,
        val io: Long = 0,
        val uptimeDays: Int = 0,
        val status: String = "running",
        val tags: String = "",
        val ha: String = "",
        val system: String = "pve",
    ) {
        val running: Boolean get() = status == "running"

        fun json(tick: Int?) = buildJsonObject {
            val w = if (tick != null && running) wave(tick, vmid) else 0.0
            put("id", "$system-$vmid")
            put("system", system)
            put("vmid", vmid)
            put("name", name)
            put("type", type)
            put("status", status)
            put("cpu", round2(cpu * (1 + 0.3 * w)))
            put("maxcpu", vcpus)
            put("mem", (memMb * MIB).roundToLong())
            put("maxmem", memMaxGb * GIB)
            put("disk", diskGb * GIB)
            put("maxdisk", diskMaxGb * GIB)
            put("netSent", (net * 0.3 * (1 + 0.4 * w)).roundToLong())
            put("netRecv", (net * 0.7 * (1 + 0.4 * w)).roundToLong())
            put("diskRead", (io * 0.6 * (1 + 0.4 * w)).roundToLong())
            put("diskWrite", (io * 0.4 * (1 - 0.4 * w)).roundToLong())
            put("uptime", uptimeDays * 86_400L)
            put("tags", tags)
            put("hastate", ha)
            put("updated", System.currentTimeMillis())
        }
    }

    class DemoService(val id: String, val system: String, val name: String, val state: Int, val cpu: Double, val memoryMb: Long) {
        fun json() = buildJsonObject {
            put("id", id)
            put("system", system)
            put("name", name)
            put("state", state)
            put("sub", if (state == 0) 4 else 1)
            put("cpu", cpu)
            put("cpuPeak", cpu * 2.4)
            put("memory", memoryMb * MIB)
            put("memPeak", memoryMb * MIB * 3 / 2)
            put("updated", System.currentTimeMillis())
        }
    }

    class DemoDisk(
        val id: String,
        val system: String,
        val name: String,
        val model: String,
        val state: String,
        val capacity: Long,
        val temp: Int,
        val type: String,
        val hours: Int,
        val cycles: Int,
        val attributes: JsonArray,
    ) {
        fun summary() = buildJsonObject {
            put("id", id)
            put("system", system)
            put("name", name)
            put("model", model)
            put("state", state)
            put("capacity", capacity)
            put("temp", temp)
            put("firmware", "FW${id.takeLast(1)}0A")
            put("serial", "SN-${id.uppercase()}-4821")
            put("type", type)
            put("hours", hours)
            put("cycles", cycles)
        }
    }

    /** An alert rule. [since]: when it last changed state; for a triggered one, when it fired. */
    data class DemoAlert(
        val id: String,
        val system: String,
        val name: String,
        val value: Double,
        val min: Int,
        val triggered: Boolean = false,
        val since: Instant,
    ) {
        fun json() = buildJsonObject {
            put("id", id)
            put("system", system)
            put("name", name)
            put("value", value)
            put("min", min)
            put("triggered", triggered)
            put("updated", pbDate(since))
        }
    }

    /** One firing of the rule [alertId]; [resolved] is null while it is still active. */
    data class DemoHistory(
        val id: String,
        val alertId: String,
        val system: String,
        val name: String,
        val value: Double,
        val created: Instant,
        val resolved: Instant?,
    ) {
        fun json() = buildJsonObject {
            put("id", id)
            put("system", system)
            put("alert_id", alertId)
            put("name", name)
            put("value", value)
            put("created", pbDate(created))
            put("resolved", resolved?.let(::pbDate).orEmpty())
        }
    }

    const val MIB = 1_048_576L
    const val GIB = 1_073_741_824L
    /** Inodes of a root file system. */
    const val INODES = 122_101_760L
    val PB_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
    val LOG_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC)

    /** Keeps [wave]'s arithmetic within an Int. */
    const val MAX_INDEX = 100_000L

    /** Number of the current five-second step, see [DemoSystem.json]. */
    fun tick(now: Instant): Int = (now.epochSecond / TICK_SECONDS % MAX_INDEX).toInt()
    const val TICK_SECONDS = 5L

    fun pbDate(instant: Instant): String = PB_DATE.format(instant)

    val SYSTEMS = listOf(
        DemoSystem(
            "nas", "nas", "up", "10.0.0.2", cpu = 23.4, mem = 58.0, disk = 71.0, os = "Debian GNU/Linux 12 (bookworm)",
            cpuModel = "AMD Ryzen 5 5600G", cores = 6, memGb = 32, uptimeDays = 41, temp = 46.0, bandwidth = 2_400_000,
            services = 24, failedServices = 1, tags = listOf("homelab", "storage"), swap = 18.0,
        ),
        DemoSystem(
            "web", "web-01", "up", "10.0.0.3", cpu = 64.2, mem = 71.0, disk = 38.0, os = "Ubuntu 24.04.1 LTS",
            cpuModel = "Intel Xeon E-2236", cores = 6, memGb = 16, uptimeDays = 12, temp = 58.0, bandwidth = 8_900_000,
            tags = listOf("prod"), swap = 31.0,
        ),
        DemoSystem(
            "db", "db-primary", "up", "10.0.0.4", cpu = 37.8, mem = 84.0, disk = 62.0, os = "Debian GNU/Linux 12 (bookworm)",
            cpuModel = "Intel Xeon Silver 4210R", cores = 10, memGb = 64, uptimeDays = 88, temp = 52.0, bandwidth = 3_100_000,
            tags = listOf("prod"), swap = 82.0,
        ),
        DemoSystem(
            "gpu", "gpu-box", "up", "10.0.0.5", cpu = 31.0, mem = 47.0, disk = 55.0, os = "Ubuntu 24.04.1 LTS",
            cpuModel = "AMD Ryzen 9 7900", cores = 12, memGb = 64, uptimeDays = 3, temp = 67.0, gpu = 72.0, bandwidth = 650_000,
            tags = listOf("homelab"), swap = 4.0,
        ),
        DemoSystem(
            "media", "media", "up", "10.0.0.6", cpu = 18.5, mem = 42.0, disk = 92.0, os = "Debian GNU/Linux 12 (bookworm)",
            cpuModel = "Intel Core i5-12400", cores = 6, memGb = 16, uptimeDays = 27, temp = 44.0, bandwidth = 12_300_000,
            tags = listOf("homelab"), swap = 12.0,
        ),
        DemoSystem(
            "dns", "pi-hole", "up", "10.0.0.53", cpu = 3.1, mem = 24.0, disk = 18.0, os = "Raspbian GNU/Linux 12",
            cpuModel = "Cortex-A72", cores = 4, memGb = 4, uptimeDays = 133, temp = 49.0, bandwidth = 90_000,
            tags = listOf("network"), swap = 22.0,
        ),
        DemoSystem(
            "router", "router", "up", "10.0.0.1", cpu = 7.6, mem = 31.0, disk = 12.0, os = "Alpine Linux v3.20",
            cpuModel = "Intel Celeron N5105", cores = 4, memGb = 8, uptimeDays = 61, temp = 41.0, bandwidth = 5_200_000,
            tags = listOf("network"),
        ),
        DemoSystem(
            "pve", "pve-01", "up", "10.0.0.7", cpu = 26.0, mem = 63.0, disk = 44.0, os = "Debian GNU/Linux 13 (trixie)",
            cpuModel = "Intel Core i9-12900H", cores = 14, memGb = 64, uptimeDays = 54, temp = 55.0, bandwidth = 4_300_000,
            tags = listOf("homelab"), swap = 9.0,
        ),
        DemoSystem(
            "backup", "backup-offsite", "down", "backup.example.net", cpu = 0.0, mem = 0.0, disk = 0.0,
            os = "Debian GNU/Linux 12 (bookworm)", cpuModel = "Intel Atom C3558", cores = 4, memGb = 8, uptimeDays = 0,
            silentMin = 184, tags = listOf("storage"),
        ),
        DemoSystem(
            "lab", "lab-k3s", "paused", "10.0.0.9", cpu = 0.0, mem = 0.0, disk = 0.0, os = "Ubuntu 24.04.1 LTS",
            cpuModel = "Intel Core i7-8700T", cores = 6, memGb = 32, uptimeDays = 0,
            silentMin = 3_120, tags = listOf("homelab"),
        ),
    )

    val CONTAINERS = listOf(
        DemoContainer("c01", "nas", "immich-server", "ghcr.io/immich-app/immich-server:v1.122.3", 6.4, 1_480.0, 0.42, ports = "2283", stack = "immich"),
        DemoContainer("c02", "nas", "immich-ml", "ghcr.io/immich-app/immich-machine-learning:v1.122.3", 12.8, 2_210.0, 0.03, stack = "immich"),
        DemoContainer("c03", "nas", "nextcloud", "nextcloud:30-apache", 3.1, 912.0, 0.88, ports = "8080", updatable = true, stack = "nextcloud"),
        DemoContainer("c04", "nas", "postgres", "postgres:16-alpine", 2.2, 640.0, 0.12, ports = "5432", stack = "nextcloud"),
        DemoContainer("c05", "nas", "redis", "redis:7.4-alpine", 0.6, 84.0, 0.05, health = 0, stack = "nextcloud"),
        DemoContainer("c06", "nas", "traefik", "traefik:v3.2", 0.9, 61.0, 1.36, ports = "80, 443"),
        DemoContainer("c07", "nas", "grafana", "grafana/grafana:11.3.0", 0.7, 148.0, 0.02, ports = "3000", stack = "monitoring"),
        DemoContainer("c08", "nas", "prometheus", "prom/prometheus:v2.55.1", 1.8, 412.0, 0.09, ports = "9090", stack = "monitoring"),
        DemoContainer("c09", "media", "jellyfin", "jellyfin/jellyfin:10.10.3", 14.2, 1_720.0, 9.80, ports = "8096", updatable = true, stack = "media"),
        DemoContainer("c10", "media", "sonarr", "linuxserver/sonarr:4.0.11", 1.2, 286.0, 0.21, ports = "8989", stack = "media"),
        DemoContainer("c11", "media", "qbittorrent", "linuxserver/qbittorrent:5.0.2", 4.6, 356.0, 3.40, status = "Up 2 hours", health = 1, stack = "media"),
        DemoContainer("c12", "web", "nginx", "nginx:1.27-alpine", 8.9, 96.0, 4.12, ports = "80, 443", stack = "shop"),
        DemoContainer("c13", "web", "app", "registry.example.net/shop/app:2.14.0", 41.3, 1_260.0, 2.05, ports = "3000", stack = "shop"),
        DemoContainer("c14", "web", "worker", "registry.example.net/shop/worker:2.14.0", 9.7, 540.0, 0.18, health = 3, stack = "shop"),
        DemoContainer("c15", "db", "postgres-main", "postgres:16", 31.5, 18_400.0, 2.60, ports = "5432", stack = "shop"),
        DemoContainer("c16", "db", "pgbouncer", "edoburu/pgbouncer:1.23.1", 1.1, 22.0, 1.94, ports = "6432", stack = "shop"),
        DemoContainer("c17", "dns", "pihole", "pihole/pihole:2024.07.0", 1.4, 118.0, 0.07, ports = "53, 80"),
        DemoContainer("c18", "gpu", "ollama", "ollama/ollama:0.4.7", 22.6, 6_850.0, 0.31, ports = "11434"),
    )

    val GUESTS = listOf(
        DemoGuest(101, "docker-host", "qemu", 9.4, 6, 11_800.0, 16, 0, 200, net = 1_900_000, io = 2_600_000, uptimeDays = 54, tags = "docker;prod", ha = "started"),
        DemoGuest(102, "home-assistant", "qemu", 2.1, 2, 2_950.0, 4, 0, 32, net = 140_000, io = 210_000, uptimeDays = 54, tags = "prod", ha = "started"),
        DemoGuest(103, "windows-11", "qemu", 0.0, 8, 0.0, 16, 0, 256, status = "stopped", tags = "desktop"),
        DemoGuest(104, "k3s-lab", "qemu", 0.0, 4, 0.0, 8, 0, 64, status = "paused", tags = "lab"),
        DemoGuest(110, "adguard", "lxc", 0.3, 1, 96.0, 1, 1, 4, net = 60_000, io = 12_000, uptimeDays = 54, tags = "network"),
        DemoGuest(111, "paperless", "lxc", 1.6, 2, 1_780.0, 2, 14, 32, net = 35_000, io = 480_000, uptimeDays = 9),
        DemoGuest(112, "unifi", "lxc", 1.1, 2, 1_240.0, 3, 6, 16, net = 90_000, io = 150_000, uptimeDays = 21, tags = "network"),
    )

    val SERVICES = listOf(
        "containerd" to 0, "cron" to 0, "dbus" to 0, "docker" to 0, "fail2ban" to 0, "nfs-server" to 0, "nginx" to 0,
        "postfix" to 2, "rsyslog" to 0, "smartd" to 0, "ssh" to 0, "systemd-journald" to 0, "systemd-logind" to 0,
        "systemd-networkd" to 0, "systemd-resolved" to 0, "systemd-timesyncd" to 0, "tailscaled" to 0, "udisks2" to 0,
        "ufw" to 1, "unattended-upgrades" to 1, "wg-quick@wg0" to 0, "zfs-zed" to 0, "zfs-import-cache" to 1, "apparmor" to 1,
    ).mapIndexed { k, (name, state) ->
        DemoService("s$k", "nas", "$name.service", state, if (state == 0) ((k * 7) % 13) / 4.0 else 0.0, if (state == 0) 8L + (k * 37) % 180 else 0L)
    }

    val SMART = listOf(
        DemoDisk(
            "d1", "nas", "/dev/nvme0", "Samsung SSD 990 PRO 1TB", "PASSED", 1_000_204_886_016, 41, "nvme", 6_210, 214,
            buildJsonArray {
                listOf(
                    "Critical Warning" to 0, "Temperature" to 41, "Available Spare" to 100, "Percentage Used" to 2,
                    "Data Units Read" to 38_213_551, "Data Units Written" to 41_542_210, "Power Cycles" to 214,
                    "Power On Hours" to 6_210, "Unsafe Shutdowns" to 9, "Media Errors" to 0,
                ).forEach { (n, rv) -> add(buildJsonObject { put("n", n); put("rv", rv) }) }
            },
        ),
        DemoDisk("d2", "nas", "/dev/sda", "WDC WD80EFZZ-68BTXN0", "PASSED", 8_001_563_222_016, 36, "sat", 28_450, 97, ata(36, failing = false)),
        DemoDisk("d3", "nas", "/dev/sdb", "WDC WD80EFZZ-68BTXN0", "PASSED", 8_001_563_222_016, 37, "sat", 28_452, 97, ata(37, failing = false)),
        DemoDisk("d4", "nas", "/dev/sdc", "ST8000VN004-2M2101", "FAILED", 8_001_563_222_016, 39, "sat", 45_012, 131, ata(39, failing = true)),
    )

    fun ata(temp: Int, failing: Boolean) = buildJsonArray {
        fun attr(id: Int, n: String, v: Int, w: Int, t: Int, rv: Long, wf: String = "") =
            add(buildJsonObject { put("id", id); put("n", n); put("v", v); put("w", w); put("t", t); put("rv", rv); if (wf.isNotEmpty()) put("wf", wf) })
        attr(1, "Raw_Read_Error_Rate", if (failing) 77 else 200, if (failing) 64 else 200, 51, if (failing) 55_601_232 else 0)
        attr(3, "Spin_Up_Time", 177, 175, 21, 8_150)
        attr(5, "Reallocated_Sector_Ct", if (failing) 8 else 200, if (failing) 8 else 200, 10, if (failing) 3_912 else 0, if (failing) "now" else "")
        attr(9, "Power_On_Hours", 58, 58, 0, 28_450)
        attr(194, "Temperature_Celsius", 116, 103, 0, temp.toLong())
        attr(197, "Current_Pending_Sector", 200, 200, 0, if (failing) 56 else 0)
        attr(199, "UDMA_CRC_Error_Count", 200, 200, 0, 0)
    }

    /** The alert rules a demo starts with, three of them firing. */
    fun alerts(now: Instant): List<DemoAlert> {
        fun rule(id: String, system: String, name: String, value: Double, min: Int, firingMin: Long? = null) =
            DemoAlert(id, system, name, value, min, firingMin != null, now.minus(firingMin ?: 2_000, ChronoUnit.MINUTES))
        return listOf(
            rule("a1", "db", "Memory", 80.0, 10, firingMin = 47),
            rule("a2", "media", "Disk", 90.0, 10, firingMin = 26),
            rule("a3", "backup", "Status", 0.0, 5, firingMin = 184),
            rule("a4", "nas", "CPU", 80.0, 10),
            rule("a5", "nas", "Temperature", 70.0, 5),
            rule("a6", "web", "CPU", 85.0, 5),
            rule("a7", "gpu", "GPU", 95.0, 10),
            rule("a8", "router", "Bandwidth", 100.0, 5),
            rule("a9", "gpu", "Reboot", 0.0, 0),
        )
    }

    /** Past and current firings, newest first. */
    fun history(now: Instant): List<DemoHistory> {
        fun entry(id: String, rule: String, system: String, name: String, value: Double, agoMin: Long, lastedMin: Long?): DemoHistory {
            val created = now.minus(agoMin, ChronoUnit.MINUTES)
            return DemoHistory(id, rule, system, name, value, created, lastedMin?.let { created.plus(it, ChronoUnit.MINUTES) })
        }
        return listOf(
            entry("h1", "a3", "backup", "Status", 0.0, agoMin = 184, lastedMin = null),
            entry("h2", "a1", "db", "Memory", 84.0, agoMin = 47, lastedMin = null),
            entry("h3", "a2", "media", "Disk", 92.0, agoMin = 26, lastedMin = null),
            entry("h4", "a6", "web", "CPU", 91.2, agoMin = 312, lastedMin = 18),
            entry("h5", "a7", "gpu", "GPU", 97.0, agoMin = 1_440, lastedMin = 42),
            entry("h6", "a5", "nas", "Temperature", 73.5, agoMin = 2_950, lastedMin = 9),
            // As the hub records it: already resolved. It matches the uptime of the system.
            entry("h7", "a9", "gpu", "Reboot", 0.0, agoMin = 4_542, lastedMin = 0),
        ).sortedByDescending { it.created }
    }

    val INTERVALS = mapOf("1m" to 60L, "10m" to 600L, "20m" to 1_200L, "120m" to 7_200L, "480m" to 28_800L)
    val RANGES = mapOf("1m" to 3_600L, "10m" to 43_200L, "20m" to 86_400L, "120m" to 604_800L, "480m" to 2_592_000L)

    /**
     * Points of [type] up to now, each with its index: the last hour of one-minute points, etc.
     * Indexes count from the first point, so a run always draws the same curves, or, when
     * [live], from the clock, so a curve slides instead of changing shape on every refresh.
     */
    fun points(type: String, live: Boolean): List<Pair<Instant, Int>> {
        val step = INTERVALS[type] ?: 60L
        val count = ((RANGES[type] ?: 3_600L) / step).toInt()
        val end = Instant.now().truncatedTo(ChronoUnit.MINUTES).minusSeconds(30)
        return (0 until count).map { i ->
            val time = end.minusSeconds(step * (count - 1 - i))
            time to if (live) (time.epochSecond / step % MAX_INDEX).toInt() else i
        }
    }

    /** A smooth, slightly irregular wave between -1 and 1: two sines and a fixed jitter. */
    fun wave(i: Int, seed: Int): Double {
        val jitter = ((i * 7_919 + seed * 104_729) % 1_000) / 1_000.0 - 0.5
        return 0.62 * sin(i / 5.5 + seed) + 0.25 * sin(i / 1.7 + seed * 2.0) + 0.26 * jitter
    }

    fun stats(systemId: String, type: String, live: Boolean): List<JsonElement> {
        val sys = SYSTEMS.firstOrNull { it.id == systemId && it.status == "up" } ?: return emptyList()
        val seed = systemId.hashCode() % 97
        return points(type, live).map { (time, i) ->
            val w = wave(i, seed)
            val cpu = (sys.cpu * (1 + 0.45 * w)).coerceIn(0.5, 99.0)
            val memPct = (sys.mem + 3 * wave(i, seed + 3)).coerceIn(1.0, 99.0)
            val memTotal = sys.memGb * GIB
            val bw = sys.bandwidth.coerceAtLeast(200_000)
            buildJsonObject {
                put("created", pbDate(time))
                putJsonObject("stats") {
                    put("cpu", round1(cpu))
                    put("cpum", round1((cpu * 1.35).coerceAtMost(100.0)))
                    put("mp", round1(memPct))
                    putJsonArray("mem") {
                        add(memTotal)
                        add((memTotal * memPct / 100).roundToLong())
                        add(memTotal / 6)
                    }
                    if (sys.swap != null) {
                        putJsonArray("swap") { add(4 * GIB); add((4 * GIB * sys.swap / 100 * (1 + 0.15 * w)).roundToLong()) }
                        putJsonArray("swio") { add(rate((sys.swap * 900).roundToLong(), w)); add(rate((sys.swap * 1_600).roundToLong(), -w)) }
                    }
                    put("d", 1_800.0)
                    put("du", round1(1_800 * sys.disk / 100))
                    put("dp", sys.disk)
                    put("it", INODES)
                    put("iu", (INODES * sys.disk * 0.45 / 100).roundToLong())
                    putJsonArray("dio") { add(rate(4_000_000, w)); add(rate(1_600_000, -w)) }
                    putJsonArray("diom") { add(rate(12_000_000, w)); add(rate(5_200_000, -w)) }
                    putJsonArray("b") { add(rate(bw / 3, -w)); add(rate(bw, w)) }
                    putJsonArray("bm") { add(rate(bw, -w)); add(rate(bw * 3, w)) }
                    // A clean link most of the time, with a few discards on the busiest ones.
                    putJsonObject("nie") {
                        putJsonArray("eth0") { add(0); add(if (i % 23 == 5) 2 else 0); add(0); add(if (bw > 5_000_000 && i % 9 == 4) 5 + i % 4 else 0) }
                    }
                    val established = (18 + bw / 60_000) * (1 + 0.2 * w)
                    val timeWait = (6 + bw / 150_000) * (1 - 0.5 * w)
                    putJsonArray("tcp") {
                        add(established.roundToLong())
                        add(timeWait.roundToLong())
                        add((established + timeWait).roundToLong() + 14)
                    }
                    putJsonArray("la") { add(round1(cpu / 22)); add(round1(sys.cpu / 26)); add(round1(sys.cpu / 30)) }
                    if (sys.temp > 0) {
                        putJsonObject("t") {
                            put("cpu_package", round1(sys.temp + 6 * w))
                            put("nvme0", round1(sys.temp - 6 + 2 * wave(i, seed + 5)))
                            put("acpitz", round1(sys.temp - 14 + wave(i, seed + 7)))
                        }
                    }
                    if (sys.gpu > 0) {
                        putJsonObject("g") {
                            putJsonObject("0") {
                                put("n", "RTX 4070")
                                put("u", round1((sys.gpu * (1 + 0.3 * w)).coerceAtMost(100.0)))
                                put("mu", round1(7_400 + 1_400 * w))
                                put("mt", 12_282.0)
                                put("p", round1(140 + 60 * w))
                            }
                        }
                    }
                    if (systemId == "nas") {
                        putJsonObject("efs") {
                            putJsonObject("/mnt/tank") {
                                put("d", 14_900.0); put("du", 10_430.0)
                                put("it", 4 * INODES); put("iu", (0.42 * 4 * INODES).roundToLong())
                                put("rb", rate(9_000_000, w)); put("wb", rate(2_000_000, -w))
                            }
                            putJsonObject("/mnt/backup") {
                                put("d", 7_450.0); put("du", 4_980.0)
                                put("it", 2 * INODES); put("iu", (0.07 * 2 * INODES).roundToLong())
                                put("rb", rate(300_000, w)); put("wb", rate(1_200_000, w))
                            }
                        }
                    }
                }
            }
        }
    }

    fun containerStats(systemId: String, type: String, live: Boolean): List<JsonElement> {
        val containers = CONTAINERS.filter { it.system == systemId && it.memory > 0 }
        if (containers.isEmpty()) return emptyList()
        return points(type, live).map { (time, i) ->
            buildJsonObject {
                put("created", pbDate(time))
                putJsonArray("stats") {
                    containers.forEachIndexed { k, c ->
                        val w = wave(i, k * 11 + 1)
                        add(
                            buildJsonObject {
                                put("n", c.name)
                                put("c", round2(max(0.05, c.cpu * (1 + 0.5 * w))))
                                put("m", round1(c.memory * (1 + 0.08 * w)))
                                putJsonArray("b") { add(rate((c.net * 300_000).roundToLong(), w)); add(rate((c.net * 700_000).roundToLong(), -w)) }
                                putJsonArray("d") { add(rate(c.disk.first, w)); add(rate(c.disk.second, -w)) }
                            },
                        )
                    }
                }
            }
        }
    }

    fun guestStats(systemId: String, type: String, live: Boolean): List<JsonElement> {
        val guests = GUESTS.filter { it.system == systemId && it.running }
        if (guests.isEmpty()) return emptyList()
        return points(type, live).map { (time, i) ->
            buildJsonObject {
                put("created", pbDate(time))
                putJsonArray("stats") {
                    guests.forEach { g ->
                        val w = wave(i, g.vmid)
                        add(
                            buildJsonObject {
                                put("i", g.vmid)
                                put("n", g.name)
                                put("c", round2(max(0.05, g.cpu * (1 + 0.5 * w))))
                                put("m", round1(g.memMb * (1 + 0.06 * w)))
                                putJsonArray("b") { add(rate((g.net * 0.24).roundToLong(), w)); add(rate((g.net * 0.56).roundToLong(), w)) }
                                putJsonArray("d") { add(rate((g.io * 0.48).roundToLong(), -w)); add(rate((g.io * 0.32).roundToLong(), w)) }
                            },
                        )
                    }
                }
            }
        }
    }

    /** Recent log lines of a container or a service, oldest first. */
    fun logs(name: String, now: Instant): String {
        val lines = listOf(
            "INFO  $name started",
            "INFO  configuration loaded",
            "INFO  listening for connections",
            "INFO  health check passed",
            "INFO  request handled in 12 ms",
            "WARN  slow response: 1.8 s",
            "INFO  request handled in 9 ms",
            "INFO  cleanup done, 14 entries removed",
            "INFO  health check passed",
        )
        return (0 until 40).joinToString("\n") { i ->
            val line = if (i < 3) lines[i] else lines[3 + (i - 3) % (lines.size - 3)]
            "${LOG_DATE.format(now.minusSeconds((40L - i) * 47))} $line"
        }
    }

    /** A short `docker inspect` of [c]. */
    fun inspect(c: DemoContainer, now: Instant): String = buildJsonObject {
        put("Id", c.id)
        put("Name", "/${c.name}")
        put("Created", now.minus(6, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS).toString())
        putJsonObject("State") {
            put("Status", "running")
            put("Running", true)
            put("RestartCount", 0)
        }
        putJsonObject("Config") {
            put("Image", c.image)
            putJsonArray("Env") { add("TZ=Europe/Paris") }
        }
        putJsonObject("HostConfig") {
            put("NetworkMode", "bridge")
            putJsonObject("RestartPolicy") { put("Name", "unless-stopped") }
        }
    }.toString()

    fun rate(base: Long, w: Double): Long = (base * (1.25 + 0.75 * w)).roundToLong().coerceAtLeast(0)
    fun round1(v: Double) = Math.round(v * 10) / 10.0
    fun round2(v: Double) = Math.round(v * 100) / 100.0
}
