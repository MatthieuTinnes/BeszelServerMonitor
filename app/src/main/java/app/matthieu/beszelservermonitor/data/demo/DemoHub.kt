package app.matthieu.beszelservermonitor.data.demo

import app.matthieu.beszelservermonitor.data.demo.DemoData.DemoAlert
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import java.time.Instant

/**
 * A Beszel 0.22 hub that runs inside the app, behind the login screen's "Try the demo" button:
 * it lets anyone, store reviewers included, use every screen without a server.
 *
 * It answers the requests [DemoInterceptor] catches, so the rest of the app talks to it as to
 * any hub. Alert rules can be edited; the changes live in memory until the next sign-in.
 *
 * [live]: values drift with the clock. Off for the store screenshots, which must not change
 * from one run to the next.
 */
class DemoHub(private val live: Boolean = true) {

    class Answer(val code: Int, val body: String)

    private var alerts = DemoData.alerts(Instant.now())
    private var history = DemoData.history(Instant.now())
    private var nextId = 1

    @Synchronized
    fun answer(method: String, url: HttpUrl, body: String = ""): Answer {
        val path = url.encodedPath.trim('/')
        val segments = path.split('/')
        return when {
            path == "api/collections/users/auth-with-password" -> signIn(body)
            path == "api/collections/users/auth-refresh" -> json(auth())
            path == "api/beszel/info" -> json(buildJsonObject { put("v", VERSION); put("key", "ssh-ed25519 AAAA") })
            path == "api/beszel/user-alerts" -> changeAlerts(method, Json.parseToJsonElement(body).jsonObject)
            path == "api/beszel/containers/logs" -> container(url)?.let { logs(it.name) } ?: notFound()
            path == "api/beszel/containers/info" ->
                container(url)?.let { json(buildJsonObject { put("info", DemoData.inspect(it, Instant.now())) }) } ?: notFound()
            path == "api/beszel/systemd/logs" -> url.queryParameter("service")?.let { logs(it) } ?: notFound()
            // The realtime client's subscriptions: DemoInterceptor streams every topic anyway.
            path == "api/realtime" && method == "POST" -> Answer(204, "")
            path.startsWith("api/collections/") && segments.size == 5 && segments[3] == "records" -> record(segments[2], segments[4])
            path.startsWith("api/collections/") && segments.size == 4 && segments[3] == "records" -> list(segments[2], url)
            else -> notFound()
        }
    }

    /** What a hub pushes when its agents report: (topic, data) of each realtime event. */
    fun updates(): List<Pair<String, String>> {
        val systems = DemoData.SYSTEMS.filter { it.status == "up" }.flatMap { s ->
            val event = update(s.json(tick()))
            listOf("systems" to event, "systems/${s.id}" to event)
        }
        return systems + DemoData.CONTAINERS.map { "containers" to update(it.json(tick())) }
    }

    private fun update(record: JsonObject) = buildJsonObject { put("action", "update"); put("record", record) }.toString()

    private fun tick(): Int? = if (live) DemoData.tick(Instant.now()) else null

    // ---- Auth ----------------------------------------------------------------------------

    /** Signing in starts a new demo: edited alert rules are back to the initial ones. */
    private fun signIn(body: String): Answer {
        val login = Json.parseToJsonElement(body).jsonObject
        fun field(name: String) = login[name]?.jsonPrimitive?.content
        if (field("identity") != EMAIL || field("password") != PASSWORD) return Answer(400, """{"message":"Failed to authenticate."}""")
        alerts = DemoData.alerts(Instant.now())
        history = DemoData.history(Instant.now())
        return json(auth())
    }

    private fun auth() = buildJsonObject {
        put("token", "demo")
        putJsonObject("record") {
            put("id", "demo")
            put("email", EMAIL)
            put("role", "user")
        }
    }

    // ---- Records -------------------------------------------------------------------------

    private fun record(collection: String, id: String): Answer = when (collection) {
        "systems" -> DemoData.SYSTEMS.firstOrNull { it.id == id }?.let { json(it.json(tick())) }
        "smart_devices" -> DemoData.SMART.firstOrNull { it.id == id }?.let { json(buildJsonObject { put("attributes", it.attributes) }) }
        else -> null
    } ?: notFound()

    private fun list(collection: String, url: HttpUrl): Answer {
        val filter = url.queryParameter("filter").orEmpty()
        val system = SYSTEM_FILTER.find(filter)?.groupValues?.get(1)
        val type = TYPE_FILTER.find(filter)?.groupValues?.get(1) ?: "1m"
        val items: List<JsonElement> = when (collection) {
            "systems" -> DemoData.SYSTEMS.map { it.json(tick()) }
            "system_details" -> DemoData.SYSTEMS.filter { it.id == system }.map { it.details() }
            "system_stats" -> system?.let { DemoData.stats(it, type, live) }.orEmpty()
            "container_stats" -> system?.let { DemoData.containerStats(it, type, live) }.orEmpty()
            "containers" -> DemoData.CONTAINERS.filter { system == null || it.system == system }.sortedByDescending { it.memory }.map { it.json(tick()) }
            "pve_guests" -> DemoData.GUESTS.filter { it.system == system }.map { it.json(tick()) }
            "pve_stats" -> system?.let { DemoData.guestStats(it, type, live) }.orEmpty()
            "systemd_services" -> DemoData.SERVICES.filter { it.system == system }.map { it.json() }
            "smart_devices" -> DemoData.SMART.filter { it.system == system }.map { it.summary() }
            "alerts" -> alerts.map { it.json() }
            "alerts_history" -> NAME_FILTER.find(filter)?.groupValues?.get(1).let { name -> history.filter { name == null || it.name == name } }.map { it.json() }
            else -> emptyList()
        }
        return json(
            buildJsonObject {
                put("page", 1)
                put("perPage", 500)
                put("totalItems", items.size)
                put("totalPages", 1)
                put("items", JsonArray(items))
            },
        )
    }

    private fun container(url: HttpUrl) = DemoData.CONTAINERS.firstOrNull { it.id == url.queryParameter("container") }

    private fun logs(name: String) = json(buildJsonObject { put("logs", DemoData.logs(name, Instant.now())) })

    // ---- Alert rules ---------------------------------------------------------------------

    /** POST creates or changes the rule of each system, DELETE removes it (/api/beszel/user-alerts). */
    private fun changeAlerts(method: String, body: JsonObject): Answer {
        val name = body.getValue("name").jsonPrimitive.content
        val systems = body.getValue("systems").jsonArray.map { it.jsonPrimitive.content }
        val overwrite = body["overwrite"]?.jsonPrimitive?.content == "true"
        for (system in systems) {
            val old = alerts.firstOrNull { it.system == system && it.name == name }
            if (method == "DELETE") {
                if (old != null) replace(old, null)
                continue
            }
            val value = body.getValue("value").jsonPrimitive.double
            val minutes = body.getValue("min").jsonPrimitive.int
            when {
                old == null -> replace(null, DemoAlert("new${nextId++}", system, name, value, minutes, since = Instant.now()))
                !overwrite -> Unit
                // A firing rule whose threshold moves stops firing until it is checked again.
                old.value != value -> replace(old, old.copy(value = value, min = minutes, triggered = false, since = Instant.now()))
                else -> replace(old, old.copy(min = minutes))
            }
        }
        return json(buildJsonObject { put("success", true) })
    }

    private fun replace(old: DemoAlert?, new: DemoAlert?) {
        alerts = alerts.filterNot { it.id == old?.id } + listOfNotNull(new)
        if (old?.triggered == true && new?.triggered != true) {
            history = history.map { if (it.alertId == old.id && it.resolved == null) it.copy(resolved = Instant.now()) else it }
        }
    }

    private fun json(body: JsonElement) = Answer(200, body.toString())

    private fun notFound() = Answer(404, """{"message":"Not found."}""")

    companion object {
        /** `.invalid` is reserved (RFC 2606): no real hub can have this name, and it never resolves. */
        const val HOST = "demo.invalid"
        const val URL = "https://$HOST/"

        /** Not a secret: the account of the made-up hub, which can also be typed in the login form. */
        const val EMAIL = "demo@demo.invalid"
        const val PASSWORD = "beszel-demo"

        private const val VERSION = "0.22.0"
        private val SYSTEM_FILTER = Regex("system='([^']*)'")
        private val NAME_FILTER = Regex("name='([^']*)'")
        private val TYPE_FILTER = Regex("type='([^']*)'")
    }
}
