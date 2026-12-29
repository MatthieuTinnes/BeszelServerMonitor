package app.matthieu.beszelservermonitor.data

import app.matthieu.beszelservermonitor.data.demo.DemoHub
import app.matthieu.beszelservermonitor.data.demo.DemoInterceptor
import app.matthieu.beszelservermonitor.data.model.AlertHistoryRecord
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.AuthResponse
import app.matthieu.beszelservermonitor.data.model.ContainerInfoResponse
import app.matthieu.beszelservermonitor.data.model.ContainerRecord
import app.matthieu.beszelservermonitor.data.model.ContainerStatsRecord
import app.matthieu.beszelservermonitor.data.model.LogsResponse
import app.matthieu.beszelservermonitor.data.model.PveGuestRecord
import app.matthieu.beszelservermonitor.data.model.PveStatsRecord
import app.matthieu.beszelservermonitor.data.model.SmartAttributes
import app.matthieu.beszelservermonitor.data.model.SmartDeviceRecord
import app.matthieu.beszelservermonitor.data.model.StatsRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemdServiceRecord
import app.matthieu.beszelservermonitor.data.remote.HubException
import app.matthieu.beszelservermonitor.data.remote.PocketBaseClient
import app.matthieu.beszelservermonitor.data.remote.RealtimeClient
import app.matthieu.beszelservermonitor.ui.screens.system.ChartKind
import app.matthieu.beszelservermonitor.ui.screens.system.ChartSeries
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The built-in demo, read through the app's own clients: every answer must parse and be filled in. */
class DemoHubTest {
    private val pb = PocketBaseClient(OkHttpClient.Builder().addInterceptor(DemoInterceptor()).build())
        .apply { setBaseUrl(DemoHub.URL) }

    private suspend fun signIn(password: String = DemoHub.PASSWORD): AuthResponse = pb.post(
        "api/collections/users/auth-with-password",
        JsonObject(mapOf("identity" to JsonPrimitive(DemoHub.EMAIL), "password" to JsonPrimitive(password))),
        AuthResponse.serializer(),
    )

    private suspend fun alerts() = pb.fullList("alerts", AlertRecord.serializer())

    private fun rule(system: String, name: String, value: Double? = null) = JsonObject(
        buildMap {
            put("systems", JsonArray(listOf(JsonPrimitive(system))))
            put("name", JsonPrimitive(name))
            if (value != null) {
                put("value", JsonPrimitive(value))
                put("min", JsonPrimitive(5))
                put("overwrite", JsonPrimitive(true))
            }
        },
    )

    @Test
    fun acceptsOnlyItsOwnAccount() = runBlocking {
        assertEquals(DemoHub.EMAIL, signIn().record.email)
        try {
            signIn("wrong")
            fail("a wrong password must be refused")
        } catch (e: HubException) {
            assertEquals(400, e.status)
        }
    }

    @Test
    fun servesEveryScreen() = runBlocking {
        val systems = pb.fullList("systems", SystemRecord.serializer())
        assertEquals(setOf("up", "down", "paused"), systems.map { it.rawStatus }.toSet())
        assertTrue(systems.first { it.id == "nas" }.info.systemdLogs)
        assertTrue(systems.all { it.tags.isNotEmpty() })

        ChartRange.entries.forEach { range ->
            val filter = "system='nas' && type='${range.type}'"
            assertTrue(pb.fullList("system_stats", StatsRecord.serializer(), filter).size > 20)
        }

        // The nas shows every kind of chart but the GPU and battery ones.
        val nas = "system='nas' && type='1m'"
        val charts = ChartSeries.build(
            pb.fullList("system_stats", StatsRecord.serializer(), nas),
            pb.fullList("container_stats", ContainerStatsRecord.serializer(), nas),
            ChartRange.H1,
        ).map { it.kind }.toSet()
        val absent = setOf(
            ChartKind.GPU, ChartKind.GPU_POWER, ChartKind.GPU_VRAM, ChartKind.BATTERY,
            ChartKind.GUEST_CPU, ChartKind.GUEST_MEMORY, ChartKind.GUEST_NETWORK, ChartKind.GUEST_DISK_IO,
        )
        assertEquals(ChartKind.entries.toSet() - absent, charts)

        val proxmox = systems.single { it.info.hasProxmox }
        val guests = pb.fullList("pve_guests", PveGuestRecord.serializer(), "system='${proxmox.id}'")
        assertEquals(proxmox.info.guests, listOf(guests.size, guests.count { it.isRunning }))
        val guestStats = pb.fullList("pve_stats", PveStatsRecord.serializer(), "system='${proxmox.id}' && type='1m'")
        assertEquals(4, ChartSeries.guests(guestStats, ChartRange.H1).size)

        val container = pb.fullList("containers", ContainerRecord.serializer()).first()
        val query = mapOf("system" to container.system, "container" to container.id)
        assertTrue(pb.get("api/beszel/containers/logs", LogsResponse.serializer(), query).logs.isNotBlank())
        assertTrue(pb.get("api/beszel/containers/info", ContainerInfoResponse.serializer(), query).info.contains(container.image))

        val service = pb.fullList("systemd_services", SystemdServiceRecord.serializer(), "system='nas'").first()
        val journal = pb.get("api/beszel/systemd/logs", LogsResponse.serializer(), mapOf("system" to "nas", "service" to service.name))
        assertTrue(journal.logs.contains(service.name))

        val disk = pb.fullList("smart_devices", SmartDeviceRecord.serializer(), "system='nas'").first()
        assertTrue(pb.get("api/collections/smart_devices/records/${disk.id}", SmartAttributes.serializer()).attributes.isNotEmpty())
    }

    @Test
    fun editsAlertRulesUntilTheNextSignIn() = runBlocking {
        signIn()
        val before = alerts()

        pb.send("POST", "api/beszel/user-alerts", rule("dns", "CPU", 70.0))
        assertEquals(70.0, alerts().single { it.system == "dns" && it.name == "CPU" }.value, 0.0)
        pb.send("DELETE", "api/beszel/user-alerts", rule("dns", "CPU"))
        assertNull(alerts().firstOrNull { it.system == "dns" && it.name == "CPU" })

        // Raising a firing rule's threshold ends the alert, in the history too.
        val firing = before.single { it.system == "db" && it.name == "Memory" }
        assertTrue(firing.triggered)
        pb.send("POST", "api/beszel/user-alerts", rule("db", "Memory", 95.0))
        assertFalse(alerts().single { it.id == firing.id }.triggered)
        val past = pb.fullList("alerts_history", AlertHistoryRecord.serializer()).single { it.alertId == firing.id }
        assertTrue(past.resolved.isNotBlank())

        signIn()
        assertEquals(before.map { it.copy(updated = "") }, alerts().map { it.copy(updated = "") })
    }

    @Test
    fun recordsRebootsAsTheHubDoes() = runBlocking {
        val reboot = pb.list("alerts_history", AlertHistoryRecord.serializer(), filter = "name='Reboot'").items.single()
        assertEquals(reboot.created, reboot.resolved)
        assertFalse(alerts().single { it.name == "Reboot" }.triggered)
    }

    @Test
    fun streamsUpdates() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val realtime = RealtimeClient(pb, scope)
        try {
            val event = withTimeout(15_000) { realtime.subscribe("systems/nas").first() }
            assertEquals("update", event.action)
            assertNotNull(pb.json.decodeFromJsonElement(SystemRecord.serializer(), event.record))
        } finally {
            realtime.reset()
            scope.cancel()
        }
    }

    @Test
    fun leavesOtherHubsAlone() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"items":[]}"""))
            pb.setBaseUrl(server.url("/").toString())
            assertTrue(pb.fullList("systems", SystemRecord.serializer()).isEmpty())
            assertEquals(1, server.requestCount)
        }
    }
}
