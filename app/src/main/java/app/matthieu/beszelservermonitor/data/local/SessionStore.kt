package app.matthieu.beszelservermonitor.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.matthieu.beszelservermonitor.data.demo.DemoHub
import app.matthieu.beszelservermonitor.notify.MonitorSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.dataStore by preferencesDataStore(name = "beszel")

data class Session(
    val hubUrl: String,
    val token: String,
    val email: String,
    val role: String,
) {
    /** Signed in to the built-in [DemoHub]: made-up data, and nothing is saved. */
    val isDemo: Boolean get() = hubUrl == DemoHub.URL
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** The four accent colours offered by design C. */
enum class Accent(val argb: Long) {
    ORANGE(0xFFFF7A45), SKY(0xFF7DD3FC), LIME(0xFFBEF264), PINK(0xFFF9A8D4)
}

data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Accent = Accent.ORANGE,
    val notifications: NotificationSettings = NotificationSettings(),
    val units: UnitPrefs = UnitPrefs(),
)

enum class TempUnit { CELSIUS, FAHRENHEIT }

/** Rates in bytes (KB/s, binary) or bits (Kbps, decimal), like the web UI's unit settings. */
enum class RateUnit { BYTES, BITS }

/** Display units, kept on the device. Values from the hub stay in °C and bytes. */
data class UnitPrefs(
    val temperature: TempUnit = TempUnit.CELSIUS,
    val network: RateUnit = RateUnit.BYTES,
    val disk: RateUnit = RateUnit.BYTES,
)

/** How the fleet is shown: Bento tiles or a table with chosen columns. */
enum class FleetView { TILES, LIST }

/** Sort keys of the fleet. [URGENCY] is design C's order (offline first, then the busiest). */
enum class FleetSortKey {
    URGENCY, NAME, CPU, MEMORY, DISK, GPU, NETWORK, LOAD, TEMPERATURE, UPTIME, AGENT, SWAP, SENT, RECEIVED, CONTAINERS, LAST_SEEN
}

/** Columns of the fleet table, as in the web UI's table view. */
enum class FleetColumn(val sort: FleetSortKey) {
    CPU(FleetSortKey.CPU),
    MEMORY(FleetSortKey.MEMORY),
    DISK(FleetSortKey.DISK),
    GPU(FleetSortKey.GPU),
    NETWORK(FleetSortKey.NETWORK),
    LOAD(FleetSortKey.LOAD),
    TEMPERATURE(FleetSortKey.TEMPERATURE),
    UPTIME(FleetSortKey.UPTIME),
    AGENT(FleetSortKey.AGENT),
    SWAP(FleetSortKey.SWAP),
    SENT(FleetSortKey.SENT),
    RECEIVED(FleetSortKey.RECEIVED),
    CONTAINERS(FleetSortKey.CONTAINERS),
    LAST_SEEN(FleetSortKey.LAST_SEEN),
}

data class FleetPrefs(
    val view: FleetView = FleetView.TILES,
    val sort: FleetSortKey = FleetSortKey.URGENCY,
    val descending: Boolean = false,
    val columns: List<FleetColumn> = DEFAULT_COLUMNS,
) {
    companion object {
        val DEFAULT_COLUMNS = listOf(FleetColumn.CPU, FleetColumn.MEMORY, FleetColumn.DISK)
    }
}

/** Background checks of the hub. Off until the user turns them on (and grants the permission). */
data class NotificationSettings(
    val enabled: Boolean = false,
    val intervalMinutes: Int = 15,
    val systemDown: Boolean = true,
    val alerts: Boolean = true,
    val resolved: Boolean = true,
) {
    companion object {
        /** WorkManager cannot run periodic work more often than every 15 minutes. */
        val INTERVALS = listOf(15, 30, 60)
    }
}

/**
 * Session and preferences in DataStore. The auth token is encrypted with an AES-GCM key
 * that never leaves the Android Keystore; backups are disabled in the manifest.
 */
class SessionStore(private val context: Context) {

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            theme = prefs[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            accent = prefs[ACCENT]?.let { runCatching { Accent.valueOf(it) }.getOrNull() } ?: Accent.ORANGE,
            notifications = NotificationSettings(
                enabled = prefs[NOTIF_ENABLED] ?: false,
                intervalMinutes = prefs[NOTIF_INTERVAL]?.takeIf { it in NotificationSettings.INTERVALS } ?: 15,
                systemDown = prefs[NOTIF_DOWN] ?: true,
                alerts = prefs[NOTIF_ALERTS] ?: true,
                resolved = prefs[NOTIF_RESOLVED] ?: true,
            ),
            units = UnitPrefs(
                temperature = prefs[UNIT_TEMP]?.let { runCatching { TempUnit.valueOf(it) }.getOrNull() } ?: TempUnit.CELSIUS,
                network = prefs[UNIT_NET]?.let { runCatching { RateUnit.valueOf(it) }.getOrNull() } ?: RateUnit.BYTES,
                disk = prefs[UNIT_DISK]?.let { runCatching { RateUnit.valueOf(it) }.getOrNull() } ?: RateUnit.BYTES,
            ),
        )
    }

    val fleetPrefs: Flow<FleetPrefs> = context.dataStore.data.map { prefs ->
        FleetPrefs(
            view = prefs[FLEET_VIEW]?.let { runCatching { FleetView.valueOf(it) }.getOrNull() } ?: FleetView.TILES,
            sort = prefs[FLEET_SORT]?.let { runCatching { FleetSortKey.valueOf(it) }.getOrNull() } ?: FleetSortKey.URGENCY,
            descending = prefs[FLEET_DESC] ?: false,
            // Stored in the user's order; unknown names (from a newer version) are dropped.
            columns = prefs[FLEET_COLUMNS]?.split(',')?.mapNotNull { name -> FleetColumn.entries.firstOrNull { it.name == name } }
                ?: FleetPrefs.DEFAULT_COLUMNS,
        )
    }

    suspend fun setFleetPrefs(value: FleetPrefs) {
        context.dataStore.edit {
            it[FLEET_VIEW] = value.view.name
            it[FLEET_SORT] = value.sort.name
            it[FLEET_DESC] = value.descending
            it[FLEET_COLUMNS] = value.columns.joinToString(",") { c -> c.name }
        }
    }

    /** Whether the containers are grouped by stack rather than by system. */
    val containersByStack: Flow<Boolean> = context.dataStore.data.map { it[CONTAINERS_BY_STACK] ?: false }

    suspend fun setContainersByStack(value: Boolean) {
        context.dataStore.edit { it[CONTAINERS_BY_STACK] = value }
    }

    /** Last hub URL and e-mail, to prefill the login form after a logout. */
    val lastLogin: Flow<Pair<String, String>> = context.dataStore.data.map {
        (it[HUB_URL] ?: "") to (it[EMAIL] ?: "")
    }

    suspend fun load(): Session? {
        val prefs = context.dataStore.data.first()
        val url = prefs[HUB_URL] ?: return null
        val token = prefs[TOKEN]?.let { runCatching { decrypt(it) }.getOrNull() } ?: return null
        return Session(url, token, prefs[EMAIL] ?: "", prefs[ROLE] ?: "")
    }

    suspend fun save(session: Session) {
        val encrypted = encrypt(session.token)
        context.dataStore.edit {
            it[HUB_URL] = session.hubUrl
            it[TOKEN] = encrypted
            it[EMAIL] = session.email
            it[ROLE] = session.role
        }
    }

    suspend fun updateToken(token: String) {
        val encrypted = encrypt(token)
        context.dataStore.edit { it[TOKEN] = encrypted }
    }

    suspend fun clearToken() {
        context.dataStore.edit { it.remove(TOKEN) }
    }

    /** Password sealed by [BiometricVault] for biometric sign-in, if the user turned it on. */
    val credential: Flow<SavedCredential?> = context.dataStore.data.map { prefs ->
        val hub = prefs[BIO_HUB] ?: return@map null
        val email = prefs[BIO_EMAIL] ?: return@map null
        val sealed = prefs[BIO_SEALED] ?: return@map null
        SavedCredential(hub, email, sealed)
    }

    suspend fun saveCredential(credential: SavedCredential) {
        context.dataStore.edit {
            it[BIO_HUB] = credential.hubUrl
            it[BIO_EMAIL] = credential.email
            it[BIO_SEALED] = credential.sealed
        }
    }

    suspend fun clearCredential() {
        context.dataStore.edit {
            it.remove(BIO_HUB)
            it.remove(BIO_EMAIL)
            it.remove(BIO_SEALED)
        }
    }

    suspend fun setTheme(mode: ThemeMode) {
        context.dataStore.edit { it[THEME] = mode.name }
    }

    suspend fun setAccent(accent: Accent) {
        context.dataStore.edit { it[ACCENT] = accent.name }
    }

    suspend fun setUnits(value: UnitPrefs) {
        context.dataStore.edit {
            it[UNIT_TEMP] = value.temperature.name
            it[UNIT_NET] = value.network.name
            it[UNIT_DISK] = value.disk.name
        }
    }

    suspend fun setNotifications(value: NotificationSettings) {
        context.dataStore.edit {
            it[NOTIF_ENABLED] = value.enabled
            it[NOTIF_INTERVAL] = value.intervalMinutes
            it[NOTIF_DOWN] = value.systemDown
            it[NOTIF_ALERTS] = value.alerts
            it[NOTIF_RESOLVED] = value.resolved
        }
    }

    /** Snapshot of the last background check, or null if it was taken for another hub (or never). */
    suspend fun loadSnapshot(hubUrl: String): MonitorSnapshot? {
        val prefs = context.dataStore.data.first()
        if (prefs[SNAP_HUB] != hubUrl) return null
        return MonitorSnapshot(prefs[SNAP_DOWN] ?: emptySet(), prefs[SNAP_TRIGGERED] ?: emptySet(), prefs[SNAP_REBOOT])
    }

    suspend fun saveSnapshot(hubUrl: String, snapshot: MonitorSnapshot) {
        context.dataStore.edit {
            it[SNAP_HUB] = hubUrl
            it[SNAP_DOWN] = snapshot.down
            it[SNAP_TRIGGERED] = snapshot.triggered
            if (snapshot.lastReboot == null) it.remove(SNAP_REBOOT) else it[SNAP_REBOOT] = snapshot.lastReboot
        }
    }

    suspend fun clearSnapshot() {
        context.dataStore.edit {
            it.remove(SNAP_HUB)
            it.remove(SNAP_DOWN)
            it.remove(SNAP_TRIGGERED)
            it.remove(SNAP_REBOOT)
        }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        return String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE))
    }

    private companion object {
        const val KEY_ALIAS = "beszel_session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        val HUB_URL = stringPreferencesKey("hub_url")
        val TOKEN = stringPreferencesKey("token")
        val EMAIL = stringPreferencesKey("email")
        val ROLE = stringPreferencesKey("role")
        val THEME = stringPreferencesKey("theme")
        val ACCENT = stringPreferencesKey("accent")
        val NOTIF_ENABLED = booleanPreferencesKey("notif_enabled")
        val NOTIF_INTERVAL = intPreferencesKey("notif_interval")
        val NOTIF_DOWN = booleanPreferencesKey("notif_down")
        val NOTIF_ALERTS = booleanPreferencesKey("notif_alerts")
        val NOTIF_RESOLVED = booleanPreferencesKey("notif_resolved")
        val UNIT_TEMP = stringPreferencesKey("unit_temp")
        val UNIT_NET = stringPreferencesKey("unit_net")
        val UNIT_DISK = stringPreferencesKey("unit_disk")
        val FLEET_VIEW = stringPreferencesKey("fleet_view")
        val FLEET_SORT = stringPreferencesKey("fleet_sort")
        val FLEET_DESC = booleanPreferencesKey("fleet_desc")
        val FLEET_COLUMNS = stringPreferencesKey("fleet_columns")
        val CONTAINERS_BY_STACK = booleanPreferencesKey("containers_by_stack")
        val BIO_HUB = stringPreferencesKey("bio_hub")
        val BIO_EMAIL = stringPreferencesKey("bio_email")
        val BIO_SEALED = stringPreferencesKey("bio_sealed")
        val SNAP_HUB = stringPreferencesKey("snap_hub")
        val SNAP_DOWN = stringSetPreferencesKey("snap_down")
        val SNAP_TRIGGERED = stringSetPreferencesKey("snap_triggered")
        val SNAP_REBOOT = stringPreferencesKey("snap_reboot")
    }
}
