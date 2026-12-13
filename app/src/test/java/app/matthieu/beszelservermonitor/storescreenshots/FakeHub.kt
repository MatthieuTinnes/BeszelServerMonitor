package app.matthieu.beszelservermonitor.storescreenshots

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * A Beszel 0.21 hub on a [MockWebServer], serving a small homelab: the same answers every run,
 * except timestamps, which follow the clock so the app's "last 1 h" filters keep matching.
 * Realtime is not served (404): the app then simply keeps the data it loaded.
 */
class FakeHub : AutoCloseable {

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
        }
        start()
    }

    /** Base URL to point the app's PocketBase client at. */
    val url: String get() = server.url("/").toString()

    override fun close() = server.shutdown()

    private fun answer(request: RecordedRequest): MockResponse {
        val url = request.requestUrl ?: return notFound()
        val segments = url.pathSegments
        val filter = url.queryParameter("filter").orEmpty()
        val system = SYSTEM_FILTER.find(filter)?.groupValues?.get(1)
        val type = TYPE_FILTER.find(filter)?.groupValues?.get(1)
        return when {
            url.encodedPath == "/api/beszel/info" -> json(buildJsonObject { put("v", "0.21.2"); put("key", "ssh-ed25519 AAAA") })
            segments.size == 5 && segments[0] == "api" && segments[1] == "collections" && segments[3] == "records" ->
                record(segments[2], segments[4])
            segments.size == 4 && segments[0] == "api" && segments[1] == "collections" && segments[3] == "records" ->
                list(collection(segments[2], system, type))
            else -> notFound()
        }
    }

    private fun record(collection: String, id: String): MockResponse = when (collection) {
        "systems" -> SYSTEMS.firstOrNull { it.id == id }?.let { json(it.json()) } ?: notFound()
        "smart_devices" -> SMART.firstOrNull { it.id == id }?.let { json(buildJsonObject { put("attributes", it.attributes) }) } ?: notFound()
        else -> notFound()
    }

    private fun collection(name: String, system: String?, type: String?): List<JsonElement> = when (name) {
        "systems" -> SYSTEMS.map { it.json() }
        "system_details" -> SYSTEMS.filter { it.id == system }.map { it.details() }
        "system_stats" -> system?.let { stats(it, type ?: "1m") }.orEmpty()
        "container_stats" -> system?.let { containerStats(it, type ?: "1m") }.orEmpty()
        "containers" -> CONTAINERS.filter { system == null || it.system == system }.sortedByDescending { it.memory }.map { it.json() }
        "systemd_services" -> SERVICES.filter { it.system == system }.map { it.json() }
        "smart_devices" -> SMART.filter { it.system == system }.map { it.summary() }
        "alerts" -> ALERTS.map { it.json() }
        "alerts_history" -> HISTORY.map { it.json() }
        else -> emptyList()
    }

    private fun list(items: List<JsonElement>) = json(
        buildJsonObject {
            put("page", 1)
            put("perPage", 500)
            put("totalItems", items.size)
            put("totalPages", 1)
            put("items", JsonArray(items))
        },
    )

    private fun json(body: JsonElement) = MockResponse().setHeader("Content-Type", "application/json").setBody(body.toString())

    private fun notFound() = MockResponse().setResponseCode(404).setBody("""{"message":"Not found."}""")

    // ---- The homelab ------------------------------------------------------------------------

    private class FakeSystem(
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
        val agent: String = "0.21.2",
        val services: Int = 0,
        val failedServices: Int = 0,
        /** Minutes since the agent last reported: how long an offline system has been down. */
        val silentMin: Long = 0,
    ) {
        fun json() = buildJsonObject {
            put("id", id)
            put("name", name)
            put("status", status)
            put("host", host)
            put("port", "45876")
            put("updated", pbDate(Instant.now().minus(silentMin, ChronoUnit.MINUTES)))
            putJsonObject("info") {
                if (status == "pending") return@putJsonObject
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
                put("v", agent)
                if (gpu > 0) put("g", gpu)
                if (temp > 0) put("dt", temp)
                putJsonArray("la") { add(cpu / 25); add(cpu / 30); add(cpu / 35) }
                if (services > 0) putJsonArray("sv") { add(services); add(failedServices) }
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

    private class FakeContainer(
        val id: String,
        val system: String,
        val name: String,
        val image: String,
        val cpu: Double,
        val memory: Double,
        val net: Double,
        val status: String = "Up 6 days",
        val health: Int = 2,
        val ports: String = "",
        val updatable: Boolean = false,
    ) {
        fun json() = buildJsonObject {
            put("id", id)
            put("system", system)
            put("name", name)
            put("status", status)
            put("health", health)
            put("cpu", cpu)
            put("memory", memory)
            put("net", net)
            put("image", image)
            put("ports", ports)
            put("updated", System.currentTimeMillis())
            put("updatable", updatable)
        }
    }

    private class FakeService(val id: String, val system: String, val name: String, val state: Int, val cpu: Double, val memoryMb: Long) {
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

    private class FakeDisk(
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

    /** [sinceMin]: for a triggered alert, how long ago it fired. */
    private class FakeAlert(
        val id: String,
        val system: String,
        val name: String,
        val value: Double,
        val min: Int,
        val triggered: Boolean = false,
        val sinceMin: Long = 2_000,
    ) {
        fun json() = buildJsonObject {
            put("id", id)
            put("system", system)
            put("name", name)
            put("value", value)
            put("min", min)
            put("triggered", triggered)
            put("updated", pbDate(Instant.now().minus(sinceMin, ChronoUnit.MINUTES)))
        }
    }

    private class FakeHistory(val id: String, val system: String, val name: String, val value: Double, val agoMin: Long, val lastedMin: Long?) {
        fun json() = buildJsonObject {
            val created = Instant.now().minus(agoMin, ChronoUnit.MINUTES)
            put("id", id)
            put("system", system)
            put("alert_id", "a-$id")
            put("name", name)
            put("value", value)
            put("created", pbDate(created))
            put("resolved", lastedMin?.let { pbDate(created.plus(it, ChronoUnit.MINUTES)) } ?: "")
        }
    }

    private companion object {
        const val MIB = 1_048_576L
        const val GIB = 1_073_741_824L
        val SYSTEM_FILTER = Regex("system='([^']*)'")
        val TYPE_FILTER = Regex("type='([^']*)'")
        val PB_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

        fun pbDate(instant: Instant): String = PB_DATE.format(instant)

        val SYSTEMS = listOf(
            FakeSystem(
                "nas", "nas", "up", "10.0.0.2", cpu = 23.4, mem = 58.0, disk = 71.0, os = "Debian GNU/Linux 12 (bookworm)",
                cpuModel = "AMD Ryzen 5 5600G", cores = 6, memGb = 32, uptimeDays = 41, temp = 46.0, bandwidth = 2_400_000,
                services = 24, failedServices = 1,
            ),
            FakeSystem(
                "web", "web-01", "up", "10.0.0.3", cpu = 64.2, mem = 71.0, disk = 38.0, os = "Ubuntu 24.04.1 LTS",
                cpuModel = "Intel Xeon E-2236", cores = 6, memGb = 16, uptimeDays = 12, temp = 58.0, bandwidth = 8_900_000,
            ),
            FakeSystem(
                "db", "db-primary", "up", "10.0.0.4", cpu = 37.8, mem = 84.0, disk = 62.0, os = "Debian GNU/Linux 12 (bookworm)",
                cpuModel = "Intel Xeon Silver 4210R", cores = 10, memGb = 64, uptimeDays = 88, temp = 52.0, bandwidth = 3_100_000,
            ),
            FakeSystem(
                "gpu", "gpu-box", "up", "10.0.0.5", cpu = 31.0, mem = 47.0, disk = 55.0, os = "Ubuntu 24.04.1 LTS",
                cpuModel = "AMD Ryzen 9 7900", cores = 12, memGb = 64, uptimeDays = 3, temp = 67.0, gpu = 72.0, bandwidth = 650_000,
            ),
            FakeSystem(
                "media", "media", "up", "10.0.0.6", cpu = 18.5, mem = 42.0, disk = 92.0, os = "Debian GNU/Linux 12 (bookworm)",
                cpuModel = "Intel Core i5-12400", cores = 6, memGb = 16, uptimeDays = 27, temp = 44.0, bandwidth = 12_300_000,
            ),
            FakeSystem(
                "dns", "pi-hole", "up", "10.0.0.53", cpu = 3.1, mem = 24.0, disk = 18.0, os = "Raspbian GNU/Linux 12",
                cpuModel = "Cortex-A72", cores = 4, memGb = 4, uptimeDays = 133, temp = 49.0, bandwidth = 90_000,
            ),
            FakeSystem(
                "router", "router", "up", "10.0.0.1", cpu = 7.6, mem = 31.0, disk = 12.0, os = "Alpine Linux v3.20",
                cpuModel = "Intel Celeron N5105", cores = 4, memGb = 8, uptimeDays = 61, temp = 41.0, bandwidth = 5_200_000,
            ),
            FakeSystem(
                "backup", "backup-offsite", "down", "backup.example.net", cpu = 0.0, mem = 0.0, disk = 0.0,
                os = "Debian GNU/Linux 12 (bookworm)", cpuModel = "Intel Atom C3558", cores = 4, memGb = 8, uptimeDays = 0,
                silentMin = 184,
            ),
            FakeSystem(
                "lab", "lab-k3s", "paused", "10.0.0.9", cpu = 0.0, mem = 0.0, disk = 0.0, os = "Ubuntu 24.04.1 LTS",
                cpuModel = "Intel Core i7-8700T", cores = 6, memGb = 32, uptimeDays = 0,
            ),
        )

        val CONTAINERS = listOf(
            FakeContainer("c01", "nas", "immich-server", "ghcr.io/immich-app/immich-server:v1.122.3", 6.4, 1_480.0, 0.42, ports = "2283"),
            FakeContainer("c02", "nas", "immich-ml", "ghcr.io/immich-app/immich-machine-learning:v1.122.3", 12.8, 2_210.0, 0.03),
            FakeContainer("c03", "nas", "nextcloud", "nextcloud:30-apache", 3.1, 912.0, 0.88, ports = "8080", updatable = true),
            FakeContainer("c04", "nas", "postgres", "postgres:16-alpine", 2.2, 640.0, 0.12, ports = "5432"),
            FakeContainer("c05", "nas", "redis", "redis:7.4-alpine", 0.6, 84.0, 0.05, health = 0),
            FakeContainer("c06", "nas", "traefik", "traefik:v3.2", 0.9, 61.0, 1.36, ports = "80, 443"),
            FakeContainer("c07", "nas", "grafana", "grafana/grafana:11.3.0", 0.7, 148.0, 0.02, ports = "3000"),
            FakeContainer("c08", "nas", "prometheus", "prom/prometheus:v2.55.1", 1.8, 412.0, 0.09, ports = "9090"),
            FakeContainer("c09", "media", "jellyfin", "jellyfin/jellyfin:10.10.3", 14.2, 1_720.0, 9.80, ports = "8096", updatable = true),
            FakeContainer("c10", "media", "sonarr", "linuxserver/sonarr:4.0.11", 1.2, 286.0, 0.21, ports = "8989"),
            FakeContainer("c11", "media", "qbittorrent", "linuxserver/qbittorrent:5.0.2", 4.6, 356.0, 3.40, status = "Up 2 hours", health = 1),
            FakeContainer("c12", "web", "nginx", "nginx:1.27-alpine", 8.9, 96.0, 4.12, ports = "80, 443"),
            FakeContainer("c13", "web", "app", "registry.example.net/shop/app:2.14.0", 41.3, 1_260.0, 2.05, ports = "3000"),
            FakeContainer("c14", "web", "worker", "registry.example.net/shop/worker:2.14.0", 9.7, 540.0, 0.18, health = 3),
            FakeContainer("c15", "db", "postgres-main", "postgres:16", 31.5, 18_400.0, 2.60, ports = "5432"),
            FakeContainer("c16", "db", "pgbouncer", "edoburu/pgbouncer:1.23.1", 1.1, 22.0, 1.94, ports = "6432"),
            FakeContainer("c17", "dns", "pihole", "pihole/pihole:2024.07.0", 1.4, 118.0, 0.07, ports = "53, 80"),
            FakeContainer("c18", "gpu", "ollama", "ollama/ollama:0.4.7", 22.6, 6_850.0, 0.31, ports = "11434"),
        )

        val SERVICES = listOf(
            "containerd" to 0, "cron" to 0, "dbus" to 0, "docker" to 0, "fail2ban" to 0, "nfs-server" to 0, "nginx" to 0,
            "postfix" to 2, "rsyslog" to 0, "smartd" to 0, "ssh" to 0, "systemd-journald" to 0, "systemd-logind" to 0,
            "systemd-networkd" to 0, "systemd-resolved" to 0, "systemd-timesyncd" to 0, "tailscaled" to 0, "udisks2" to 0,
            "ufw" to 1, "unattended-upgrades" to 1, "wg-quick@wg0" to 0, "zfs-zed" to 0, "zfs-import-cache" to 1, "apparmor" to 1,
        ).mapIndexed { k, (name, state) ->
            FakeService("s$k", "nas", "$name.service", state, if (state == 0) ((k * 7) % 13) / 4.0 else 0.0, if (state == 0) 8L + (k * 37) % 180 else 0L)
        }

        val SMART = listOf(
            FakeDisk(
                "d1", "nas", "/dev/nvme0", "Samsung SSD 990 PRO 1TB", "PASSED", 1_000_204_886_016, 41, "nvme", 6_210, 214,
                buildJsonArray {
                    listOf(
                        "Critical Warning" to 0, "Temperature" to 41, "Available Spare" to 100, "Percentage Used" to 2,
                        "Data Units Read" to 38_213_551, "Data Units Written" to 41_542_210, "Power Cycles" to 214,
                        "Power On Hours" to 6_210, "Unsafe Shutdowns" to 9, "Media Errors" to 0,
                    ).forEach { (n, rv) -> add(buildJsonObject { put("n", n); put("rv", rv) }) }
                },
            ),
            FakeDisk("d2", "nas", "/dev/sda", "WDC WD80EFZZ-68BTXN0", "PASSED", 8_001_563_222_016, 36, "sat", 28_450, 97, ata(36, failing = false)),
            FakeDisk("d3", "nas", "/dev/sdb", "WDC WD80EFZZ-68BTXN0", "PASSED", 8_001_563_222_016, 37, "sat", 28_452, 97, ata(37, failing = false)),
            FakeDisk("d4", "nas", "/dev/sdc", "ST8000VN004-2M2101", "FAILED", 8_001_563_222_016, 39, "sat", 45_012, 131, ata(39, failing = true)),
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

        val ALERTS = listOf(
            FakeAlert("a1", "db", "Memory", 80.0, 10, triggered = true, sinceMin = 47),
            FakeAlert("a2", "media", "Disk", 90.0, 10, triggered = true, sinceMin = 26),
            FakeAlert("a3", "backup", "Status", 0.0, 5, triggered = true, sinceMin = 184),
            FakeAlert("a4", "nas", "CPU", 80.0, 10),
            FakeAlert("a5", "nas", "Temperature", 70.0, 5),
            FakeAlert("a6", "web", "CPU", 85.0, 5),
            FakeAlert("a7", "gpu", "GPU", 95.0, 10),
            FakeAlert("a8", "router", "Bandwidth", 100.0, 5),
        )

        val HISTORY = listOf(
            FakeHistory("h1", "backup", "Status", 0.0, agoMin = 184, lastedMin = null),
            FakeHistory("h2", "db", "Memory", 84.0, agoMin = 47, lastedMin = null),
            FakeHistory("h3", "media", "Disk", 92.0, agoMin = 26, lastedMin = null),
            FakeHistory("h4", "web", "CPU", 91.2, agoMin = 312, lastedMin = 18),
            FakeHistory("h5", "gpu", "GPU", 97.0, agoMin = 1_440, lastedMin = 42),
            FakeHistory("h6", "nas", "Temperature", 73.5, agoMin = 2_950, lastedMin = 9),
        )

        val INTERVALS = mapOf("1m" to 60L, "10m" to 600L, "20m" to 1_200L, "120m" to 7_200L, "480m" to 28_800L)
        val RANGES = mapOf("1m" to 3_600L, "10m" to 43_200L, "20m" to 86_400L, "120m" to 604_800L, "480m" to 2_592_000L)

        /** Points of [type] up to now, each with its index: the last hour of one-minute points, etc. */
        fun points(type: String): List<Pair<Instant, Int>> {
            val step = INTERVALS[type] ?: 60L
            val count = ((RANGES[type] ?: 3_600L) / step).toInt()
            val end = Instant.now().truncatedTo(ChronoUnit.MINUTES).minusSeconds(30)
            return (0 until count).map { i -> end.minusSeconds(step * (count - 1 - i)) to i }
        }

        /** A smooth, slightly irregular wave between -1 and 1: two sines and a fixed jitter. */
        fun wave(i: Int, seed: Int): Double {
            val jitter = ((i * 7_919 + seed * 104_729) % 1_000) / 1_000.0 - 0.5
            return 0.62 * sin(i / 5.5 + seed) + 0.25 * sin(i / 1.7 + seed * 2.0) + 0.26 * jitter
        }

        fun stats(systemId: String, type: String): List<JsonElement> {
            val sys = SYSTEMS.firstOrNull { it.id == systemId && it.status == "up" } ?: return emptyList()
            val seed = systemId.hashCode() % 97
            return points(type).map { (time, i) ->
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
                        putJsonArray("swap") { add(4 * GIB); add((0.6 * GIB * (1.2 + w)).roundToLong()) }
                        put("d", 1_800.0)
                        put("du", round1(1_800 * sys.disk / 100))
                        put("dp", sys.disk)
                        putJsonArray("dio") { add(rate(4_000_000, w)); add(rate(1_600_000, -w)) }
                        putJsonArray("diom") { add(rate(12_000_000, w)); add(rate(5_200_000, -w)) }
                        putJsonArray("b") { add(rate(bw / 3, -w)); add(rate(bw, w)) }
                        putJsonArray("bm") { add(rate(bw, -w)); add(rate(bw * 3, w)) }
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
                                    put("rb", rate(9_000_000, w)); put("wb", rate(2_000_000, -w))
                                }
                                putJsonObject("/mnt/backup") {
                                    put("d", 7_450.0); put("du", 4_980.0)
                                    put("rb", rate(300_000, w)); put("wb", rate(1_200_000, w))
                                }
                            }
                        }
                    }
                }
            }
        }

        fun containerStats(systemId: String, type: String): List<JsonElement> {
            val containers = CONTAINERS.filter { it.system == systemId && it.memory > 0 }
            if (containers.isEmpty()) return emptyList()
            return points(type).map { (time, i) ->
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
                                },
                            )
                        }
                    }
                }
            }
        }

        fun rate(base: Long, w: Double): Long = (base * (1.25 + 0.75 * w)).roundToLong().coerceAtLeast(0)
        fun round1(v: Double) = Math.round(v * 10) / 10.0
        fun round2(v: Double) = Math.round(v * 100) / 100.0
    }
}

