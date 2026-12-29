package app.matthieu.beszelservermonitor.data

import app.matthieu.beszelservermonitor.data.demo.DemoHub
import app.matthieu.beszelservermonitor.data.local.BiometricVault
import app.matthieu.beszelservermonitor.data.local.SavedCredential
import app.matthieu.beszelservermonitor.data.local.Session
import app.matthieu.beszelservermonitor.data.local.SessionStore
import app.matthieu.beszelservermonitor.data.model.AlertHistoryRecord
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.AlertSpec
import app.matthieu.beszelservermonitor.data.model.AuthResponse
import app.matthieu.beszelservermonitor.data.model.ContainerInfoResponse
import app.matthieu.beszelservermonitor.data.model.ContainerRecord
import app.matthieu.beszelservermonitor.data.model.ContainerStatsRecord
import app.matthieu.beszelservermonitor.data.model.HubInfo
import app.matthieu.beszelservermonitor.data.model.HubVersion
import app.matthieu.beszelservermonitor.data.model.LogsResponse
import app.matthieu.beszelservermonitor.data.model.PveGuestRecord
import app.matthieu.beszelservermonitor.data.model.PveStatsRecord
import app.matthieu.beszelservermonitor.data.model.RealtimeEvent
import app.matthieu.beszelservermonitor.data.model.SmartAttribute
import app.matthieu.beszelservermonitor.data.model.SmartAttributes
import app.matthieu.beszelservermonitor.data.model.SmartDeviceRecord
import app.matthieu.beszelservermonitor.data.model.StatsRecord
import app.matthieu.beszelservermonitor.data.model.SystemDetails
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemdServiceRecord
import app.matthieu.beszelservermonitor.data.remote.HubException
import app.matthieu.beszelservermonitor.data.remote.PocketBaseClient
import app.matthieu.beszelservermonitor.data.remote.PocketBaseClient.Companion.quote
import app.matthieu.beszelservermonitor.data.remote.RealtimeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

sealed interface SessionState {
    data object Loading : SessionState
    data object LoggedOut : SessionState
    data class LoggedIn(val session: Session) : SessionState
}

/** What [BeszelRepository.login] does with the biometric credential once the hub accepts the password. */
sealed interface CredentialChoice {
    /** Leave it as it is (sign-in with the saved credential itself). */
    data object Keep : CredentialChoice
    /** Delete it: biometric sign-in is off. */
    data object Forget : CredentialChoice
    /** Store this password, sealed by [BiometricVault.seal]. */
    data class Save(val sealed: String) : CredentialChoice
}

/** Chart ranges of the web UI, with the `system_stats` aggregation type each one reads. */
enum class ChartRange(val type: String, val seconds: Long, val intervalSeconds: Long) {
    H1("1m", 3_600, 60),
    H12("10m", 12 * 3_600, 600),
    H24("20m", 24 * 3_600, 1_200),
    W1("120m", 7 * 24 * 3_600, 7_200),
    D30("480m", 30 * 24 * 3_600, 28_800),
}

class BeszelRepository(
    private val pb: PocketBaseClient,
    private val realtime: RealtimeClient,
    private val store: SessionStore,
    private val appScope: CoroutineScope,
    val vault: BiometricVault,
) {
    private val _session = MutableStateFlow<SessionState>(SessionState.Loading)
    val session: StateFlow<SessionState> = _session.asStateFlow()

    private val _expired = MutableStateFlow(false)
    /** True when the hub rejected the session (rather than the user signing out). */
    val expired: StateFlow<Boolean> = _expired.asStateFlow()

    /** The password saved for biometric sign-in, if any. */
    val credential: Flow<SavedCredential?> = store.credential

    init {
        appScope.launch {
            pb.unauthorized.collect { expire() }
        }
    }

    // ---- Auth ----------------------------------------------------------------------------

    suspend fun restore() {
        // The demo is only in memory: a recreated activity (rotation, new language) must keep it.
        if (isDemo) return
        val saved = store.load()
        if (saved == null) {
            _session.value = SessionState.LoggedOut
            return
        }
        pb.setBaseUrl(saved.hubUrl)
        pb.token = saved.token
        _session.value = SessionState.LoggedIn(saved)
        // Refresh the token in the background; a network error keeps the stored session.
        appScope.launch {
            try {
                val auth = pb.post("api/collections/users/auth-refresh", JsonObject(emptyMap()), AuthResponse.serializer())
                pb.token = auth.token
                store.updateToken(auth.token)
            } catch (e: HubException) {
                if (e.status == 401 || e.status == 403 || e.status == 404) expire()
            }
        }
    }

    /**
     * Signs in with [password]. Once the hub accepts it, and before the app leaves the login
     * screen, [credential] says what to do with the biometric credential: it may show the
     * biometric prompt to seal the password.
     *
     * A demo session is not stored: it ends with the process, and leaves the last hub, e-mail
     * and biometric credential of the login form as they were.
     */
    suspend fun login(
        hubUrl: String,
        email: String,
        password: String,
        credential: suspend () -> CredentialChoice = { CredentialChoice.Keep },
    ) {
        cachedVersion = null
        pb.setBaseUrl(hubUrl)
        pb.token = null
        val auth = pb.post(
            "api/collections/users/auth-with-password",
            JsonObject(mapOf("identity" to JsonPrimitive(email.trim()), "password" to JsonPrimitive(password))),
            AuthResponse.serializer(),
        )
        pb.token = auth.token
        val session = Session(pb.baseUrl.toString(), auth.token, auth.record.email.ifBlank { email.trim() }, auth.record.role)
        if (!session.isDemo) {
            store.save(session)
            applyCredential(credential(), session.hubUrl, email.trim())
        }
        _expired.value = false
        _session.value = SessionState.LoggedIn(session)
    }

    /** Signs in to the hub built into the app, which needs no server nor network. */
    suspend fun loginToDemo() = login(DemoHub.URL, DemoHub.EMAIL, DemoHub.PASSWORD)

    /** True while signed in to the [DemoHub]. */
    val isDemo: Boolean get() = (_session.value as? SessionState.LoggedIn)?.session?.isDemo == true

    /**
     * Turns biometric sign-in on for the signed-in account: checks [password] with the hub
     * (a wrong one throws [HubException] 400), then stores what [seal] returns, unless it
     * returns null (prompt cancelled). Returns true when the credential was saved.
     */
    suspend fun rememberPassword(password: String, seal: suspend () -> String?): Boolean {
        val current = (_session.value as? SessionState.LoggedIn)?.session ?: return false
        val identity = current.email
        val auth = pb.post(
            "api/collections/users/auth-with-password",
            JsonObject(mapOf("identity" to JsonPrimitive(identity), "password" to JsonPrimitive(password))),
            AuthResponse.serializer(),
        )
        pb.token = auth.token
        store.updateToken(auth.token)
        val sealed = seal() ?: return false
        applyCredential(CredentialChoice.Save(sealed), current.hubUrl, identity)
        return true
    }

    /** Deletes the saved password and its key. */
    suspend fun forgetCredential() {
        store.clearCredential()
        vault.deleteKey()
    }

    private suspend fun applyCredential(choice: CredentialChoice, hubUrl: String, email: String) {
        when (choice) {
            CredentialChoice.Keep -> Unit
            CredentialChoice.Forget -> forgetCredential()
            is CredentialChoice.Save -> store.saveCredential(SavedCredential(hubUrl, email, choice.sealed))
        }
    }

    suspend fun logout() {
        cachedVersion = null
        realtime.reset()
        pb.token = null
        store.clearToken()
        _expired.value = false
        _session.value = SessionState.LoggedOut
    }

    private suspend fun expire() {
        if (_session.value !is SessionState.LoggedIn) return
        logout()
        _expired.value = true
    }

    val hubHost: String get() = pb.baseUrl?.let { url -> url.host + (if (url.port != defaultPort(url.scheme)) ":${url.port}" else "") } ?: ""

    private fun defaultPort(scheme: String) = if (scheme == "https") 443 else 80

    // ---- Records -------------------------------------------------------------------------

    suspend fun hubInfo(): HubInfo = pb.get("api/beszel/info", HubInfo.serializer())

    suspend fun systems(): List<SystemRecord> =
        pb.fullList("systems", SystemRecord.serializer(), sort = "+name", fields = "id,name,status,host,port,info,updated,tags")

    suspend fun system(id: String): SystemRecord =
        pb.get("api/collections/systems/records/$id", SystemRecord.serializer())

    suspend fun systemDetails(systemId: String): SystemDetails? =
        pb.list("system_details", SystemDetails.serializer(), perPage = 1, filter = "system=${quote(systemId)}").items.firstOrNull()

    suspend fun stats(systemId: String, range: ChartRange): List<StatsRecord> = pb.fullList(
        "system_stats",
        StatsRecord.serializer(),
        filter = "system=${quote(systemId)} && type=${quote(range.type)} && created > ${quote(since(range))}",
        sort = "created",
        fields = "created,stats",
    )

    suspend fun containerStats(systemId: String, range: ChartRange): List<ContainerStatsRecord> = pb.fullList(
        "container_stats",
        ContainerStatsRecord.serializer(),
        filter = "system=${quote(systemId)} && type=${quote(range.type)} && created > ${quote(since(range))}",
        sort = "created",
        fields = "created,stats",
    )

    suspend fun containers(systemId: String? = null): List<ContainerRecord> = pb.fullList(
        "containers",
        ContainerRecord.serializer(),
        filter = systemId?.let { "system=${quote(it)}" },
        sort = "-memory",
    )

    /** Proxmox VE guests of a system; empty on hubs before 0.22. */
    suspend fun pveGuests(systemId: String): List<PveGuestRecord> = pb.fullList(
        "pve_guests",
        PveGuestRecord.serializer(),
        filter = "system=${quote(systemId)}",
        sort = "vmid",
        optional = true,
    )

    suspend fun pveStats(systemId: String, range: ChartRange): List<PveStatsRecord> = pb.fullList(
        "pve_stats",
        PveStatsRecord.serializer(),
        filter = "system=${quote(systemId)} && type=${quote(range.type)} && created > ${quote(since(range))}",
        sort = "created",
        fields = "created,stats",
        optional = true,
    )

    suspend fun systemdServices(systemId: String): List<SystemdServiceRecord> = pb.fullList(
        "systemd_services",
        SystemdServiceRecord.serializer(),
        filter = "system=${quote(systemId)}",
        sort = "name",
    )

    suspend fun smartDevices(systemId: String): List<SmartDeviceRecord> = pb.fullList(
        "smart_devices",
        SmartDeviceRecord.serializer(),
        filter = "system=${quote(systemId)}",
        sort = "name",
        fields = "id,system,name,model,state,capacity,temp,firmware,serial,type,hours,cycles",
    )

    /** The attribute table of one disk, left out of [smartDevices] to keep that list light. */
    suspend fun smartAttributes(deviceId: String): List<SmartAttribute> = pb.get(
        "api/collections/smart_devices/records/$deviceId",
        SmartAttributes.serializer(),
        query = mapOf("fields" to "attributes"),
    ).attributes

    suspend fun alerts(): List<AlertRecord> = pb.fullList("alerts", AlertRecord.serializer(), sort = "name")

    /**
     * Creates or updates the [name] rule of every system in [systems], as the web UI does
     * (POST /api/beszel/user-alerts, hub 0.18.7 and later). [minutes] is ignored by kinds
     * without a duration.
     */
    suspend fun upsertAlert(systems: Collection<String>, name: String, value: Double, minutes: Int, overwrite: Boolean = true) {
        if (systems.isEmpty()) return
        pb.send(
            "POST",
            USER_ALERTS,
            JsonObject(
                mapOf(
                    "systems" to JsonArray(systems.map { JsonPrimitive(it) }),
                    "name" to JsonPrimitive(name),
                    "value" to JsonPrimitive(value),
                    "min" to JsonPrimitive(minutes),
                    "overwrite" to JsonPrimitive(overwrite),
                ),
            ),
        )
    }

    /** Deletes the [name] rule of every system in [systems] (DELETE /api/beszel/user-alerts). */
    suspend fun deleteAlert(systems: Collection<String>, name: String) {
        if (systems.isEmpty()) return
        pb.send(
            "DELETE",
            USER_ALERTS,
            JsonObject(mapOf("systems" to JsonArray(systems.map { JsonPrimitive(it) }), "name" to JsonPrimitive(name))),
        )
    }

    /** The hub's version, read once per session; null when the hub does not say. */
    suspend fun hubVersion(): HubVersion? {
        cachedVersion?.let { return it.takeIf { v -> v != HubVersion.ZERO } }
        // A network error is not cached: the next editor opening asks again.
        val info = runCatching { hubInfo() }.getOrNull() ?: return null
        val version = HubVersion.parse(info.version)
        cachedVersion = version ?: HubVersion.ZERO
        return version
    }

    @Volatile private var cachedVersion: HubVersion? = null

    suspend fun alertHistory(limit: Int = 100): List<AlertHistoryRecord> =
        pb.list("alerts_history", AlertHistoryRecord.serializer(), perPage = limit, sort = "-created").items

    /** The latest restarts of the systems with a "Reboot" rule (Beszel 0.22+), newest first. */
    suspend fun rebootHistory(limit: Int = 50): List<AlertHistoryRecord> = pb.list(
        "alerts_history",
        AlertHistoryRecord.serializer(),
        perPage = limit,
        filter = "name=${quote(AlertSpec.REBOOT)}",
        sort = "-created",
    ).items

    suspend fun containerLogs(systemId: String, containerId: String): String =
        pb.get("api/beszel/containers/logs", LogsResponse.serializer(), mapOf("system" to systemId, "container" to containerId)).logs

    suspend fun containerInfo(systemId: String, containerId: String): String =
        pb.get("api/beszel/containers/info", ContainerInfoResponse.serializer(), mapOf("system" to systemId, "container" to containerId)).info

    suspend fun serviceLogs(systemId: String, service: String): String =
        pb.get("api/beszel/systemd/logs", LogsResponse.serializer(), mapOf("system" to systemId, "service" to service)).logs

    // ---- Realtime ------------------------------------------------------------------------

    fun live(topic: String): Flow<RealtimeEvent> = realtime.subscribe(topic)

    fun <T> decode(event: RealtimeEvent, serializer: kotlinx.serialization.KSerializer<T>): T? =
        runCatching { pb.json.decodeFromJsonElement(serializer, event.record) }.getOrNull()

    private fun since(range: ChartRange): String =
        PB_DATE.format(Instant.now().minusSeconds(range.seconds))

    companion object {
        private const val USER_ALERTS = "api/beszel/user-alerts"

        /** PocketBase filter date format (UTC), as getPbTimestamp() in the web UI. */
        val PB_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC)
    }
}
