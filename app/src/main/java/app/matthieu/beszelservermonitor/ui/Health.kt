package app.matthieu.beszelservermonitor.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.AlertSpec
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStatus
import app.matthieu.beszelservermonitor.ui.theme.BentoColors

/** Health of a system, from worst to best; drives tile colours and the fleet ordering. */
enum class Level { DOWN, CRIT, WARN, PENDING, OK, PAUSED }

/**
 * Usage thresholds for tile colours. Design C keeps tiles calm until a system is under real
 * pressure (or an alert fires), so the warning level is higher than the web UI's 65 % meters.
 */
object Thresholds {
    const val WARN = 80.0
    const val CRIT = 90.0
}

fun levelOf(pct: Double): Level = when {
    pct >= Thresholds.CRIT -> Level.CRIT
    pct >= Thresholds.WARN -> Level.WARN
    else -> Level.OK
}

fun SystemRecord.peakUsage(): Double = maxOf(info.cpu, info.memPct, info.diskPct)

fun SystemRecord.level(alerts: List<AlertRecord>): Level = when (status) {
    SystemStatus.DOWN -> Level.DOWN
    SystemStatus.PAUSED -> Level.PAUSED
    SystemStatus.PENDING -> Level.PENDING
    SystemStatus.UP -> {
        val usage = levelOf(peakUsage())
        val alerted = alerts.any { it.system == id && it.triggered }
        if (alerted && usage > Level.WARN) Level.WARN else usage
    }
}

/** Sorts systems by urgency: offline first, then the most loaded; paused last. */
fun List<SystemRecord>.byUrgency(alerts: List<AlertRecord>): List<SystemRecord> =
    sortedWith(compareBy<SystemRecord> { it.level(alerts).ordinal }.thenByDescending { it.peakUsage() }.thenBy { it.name.lowercase() })

fun Level.barColor(c: BentoColors): Color = when (this) {
    Level.DOWN -> c.down
    Level.CRIT, Level.WARN -> c.warn
    Level.OK -> c.ok
    Level.PENDING, Level.PAUSED -> c.idle
}

data class TileColors(val bg: Color, val fg: Color, val dashed: Color? = null)

fun Level.tile(c: BentoColors): TileColors = when (this) {
    Level.DOWN -> TileColors(c.hot, c.hotFg, c.hotLine)
    Level.CRIT -> TileColors(c.hot, c.hotFg)
    Level.WARN -> TileColors(c.warm, c.warmFg)
    Level.OK -> TileColors(c.calm, c.calmFg)
    Level.PENDING, Level.PAUSED -> TileColors(c.surf, c.mute)
}

/** Colours of a metric tile for a percentage. */
fun pctTile(pct: Double, c: BentoColors, alerted: Boolean = false): TileColors = when {
    pct >= Thresholds.CRIT -> TileColors(c.hot, c.hotFg)
    alerted || pct >= Thresholds.WARN -> TileColors(c.warm, c.warmFg)
    else -> TileColors(c.surf, c.mute)
}

// ---- Alerts ------------------------------------------------------------------------------

@StringRes
fun alertLabel(name: String): Int = when (name) {
    "Status" -> R.string.alert_status
    "CPU" -> R.string.alert_cpu
    "CPUIOWait" -> R.string.alert_cpu_iowait
    "CPUSteal" -> R.string.alert_cpu_steal
    "Memory" -> R.string.alert_memory
    "Disk" -> R.string.alert_disk
    "Inodes" -> R.string.alert_inodes
    "Temperature" -> R.string.alert_temperature
    "Bandwidth" -> R.string.alert_bandwidth
    "NetworkMonitorLoss" -> R.string.alert_netmon_loss
    "NetworkMonitorCert" -> R.string.alert_netmon_cert
    "GPU" -> R.string.alert_gpu
    "LoadAvg1" -> R.string.alert_load1
    "LoadAvg5" -> R.string.alert_load5
    "LoadAvg15" -> R.string.alert_load15
    "Battery" -> R.string.alert_battery
    "ContainerHealth" -> R.string.alert_container_health
    "PackageUpdates" -> R.string.alert_package_updates
    "SystemdFailed" -> R.string.alert_systemd_failed
    "Reboot" -> R.string.alert_reboot
    else -> R.string.alert_other
}

/** Title of an alert kind in the rule editor. */
@StringRes
fun alertTitle(name: String): Int = when (name) {
    "Status" -> R.string.alert_title_status
    "CPU" -> R.string.alert_title_cpu
    "CPUIOWait" -> R.string.alert_title_cpu_iowait
    "CPUSteal" -> R.string.alert_title_cpu_steal
    "Memory" -> R.string.alert_title_memory
    "Disk" -> R.string.alert_title_disk
    "Inodes" -> R.string.alert_title_inodes
    "Temperature" -> R.string.alert_title_temperature
    "Bandwidth" -> R.string.alert_title_bandwidth
    "NetworkMonitorLoss" -> R.string.alert_title_netmon_loss
    "NetworkMonitorCert" -> R.string.alert_title_netmon_cert
    "GPU" -> R.string.alert_title_gpu
    "LoadAvg1" -> R.string.alert_title_load1
    "LoadAvg5" -> R.string.alert_title_load5
    "LoadAvg15" -> R.string.alert_title_load15
    "Battery" -> R.string.alert_title_battery
    "ContainerHealth" -> R.string.alert_title_container_health
    "PackageUpdates" -> R.string.alert_title_package_updates
    "SystemdFailed" -> R.string.alert_title_systemd_failed
    "Reboot" -> R.string.alert_title_reboot
    else -> R.string.alert_other
}

/** What an alert kind watches, as the web UI's description. */
@StringRes
fun alertDescription(name: String): Int? = when (name) {
    "Status" -> R.string.alert_desc_status
    "CPU" -> R.string.alert_desc_cpu
    "CPUIOWait" -> R.string.alert_desc_cpu_iowait
    "CPUSteal" -> R.string.alert_desc_cpu_steal
    "Memory" -> R.string.alert_desc_memory
    "Disk" -> R.string.alert_desc_disk
    "Inodes" -> R.string.alert_desc_inodes
    "Temperature" -> R.string.alert_desc_temperature
    "Bandwidth" -> R.string.alert_desc_bandwidth
    "NetworkMonitorLoss" -> R.string.alert_desc_netmon_loss
    "NetworkMonitorCert" -> R.string.alert_desc_netmon_cert
    "GPU" -> R.string.alert_desc_gpu
    "LoadAvg1" -> R.string.alert_desc_load1
    "LoadAvg5" -> R.string.alert_desc_load5
    "LoadAvg15" -> R.string.alert_desc_load15
    "Battery" -> R.string.alert_desc_battery
    "ContainerHealth" -> R.string.alert_desc_container_health
    "PackageUpdates" -> R.string.alert_desc_package_updates
    "SystemdFailed" -> R.string.alert_desc_systemd_failed
    "Reboot" -> R.string.alert_desc_reboot
    else -> null
}

/** Which updates a "PackageUpdates" rule counts, from its value. */
@StringRes
fun alertChoiceLabel(value: Double): Int = when (value) {
    1.0 -> R.string.alert_updates_security
    2.0 -> R.string.alert_updates_normal
    else -> R.string.alert_updates_all
}

fun alertUnit(name: String): String = Format.unit(AlertSpec.of(name)?.unit.orEmpty())

/** A threshold with its unit, such as "80 %" or "2.5". */
fun alertThreshold(name: String, value: Double): String {
    val spec = AlertSpec.of(name)
    val unit = alertUnit(name)
    // A threshold set in the web UI can be finer than the app's step: show it as it is.
    val decimals = if (value % 1.0 != 0.0) 1 else spec?.decimals ?: 0
    return Format.decimal(value, decimals) + if (unit.isEmpty()) "" else " $unit"
}

/** One-line summary of a rule: "> 80 % for 10 min", "offline for 5 min"… */
@Composable
fun alertRuleText(name: String, value: Double, minutes: Double): String {
    val spec = AlertSpec.of(name)
    val min = Format.decimal(minutes, 0)
    return when {
        name == "Status" -> stringResource(R.string.rule_status, min)
        name == "ContainerHealth" -> stringResource(R.string.rule_unhealthy, min)
        spec != null && spec.choices.isNotEmpty() -> stringResource(alertChoiceLabel(value))
        spec != null && !spec.hasThreshold -> stringResource(R.string.rule_any)
        spec != null && !spec.hasDuration ->
            stringResource(if (spec.below) R.string.rule_below_now else R.string.rule_above_now, alertThreshold(name, value))
        spec?.below == true -> stringResource(R.string.rule_threshold_below, alertThreshold(name, value), min)
        else -> stringResource(R.string.rule_threshold, alertThreshold(name, value), min)
    }
}

/** The live value an alert watches, read from the system summary. */
fun alertCurrentValue(name: String, system: SystemRecord?): Double? {
    val info = system?.info ?: return null
    return when (name) {
        "CPU" -> info.cpu
        "Memory" -> info.memPct
        "Disk" -> info.diskPct
        "Inodes" -> info.inodesPct
        "Temperature" -> info.dashboardTemp
        "Bandwidth" -> info.bandwidthBytesPerSec / 1_000_000.0
        "GPU" -> info.gpuPct
        "LoadAvg1" -> info.loadAvg.getOrNull(0)
        "LoadAvg5" -> info.loadAvg.getOrNull(1)
        "LoadAvg15" -> info.loadAvg.getOrNull(2)
        "Battery" -> info.battery.getOrNull(0)?.toDouble()
        else -> null
    }
}

/**
 * Runs [block] while the screen is at least STARTED: realtime subscriptions live only while
 * the user can see the screen, and restart (with a fresh load) when they come back.
 */
@Composable
fun WhileVisible(key: Any, block: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(key, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { block() }
    }
}
