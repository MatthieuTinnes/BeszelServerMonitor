package app.matthieu.beszelservermonitor.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.model.AlertRecord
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
    "Memory" -> R.string.alert_memory
    "Disk" -> R.string.alert_disk
    "Temperature" -> R.string.alert_temperature
    "Bandwidth" -> R.string.alert_bandwidth
    "GPU" -> R.string.alert_gpu
    "LoadAvg1" -> R.string.alert_load1
    "LoadAvg5" -> R.string.alert_load5
    "LoadAvg15" -> R.string.alert_load15
    "Battery" -> R.string.alert_battery
    else -> R.string.alert_other
}

fun alertUnit(name: String): String = when (name) {
    "CPU", "Memory", "Disk", "GPU", "Battery" -> "%"
    "Temperature" -> "°C"
    "Bandwidth" -> "MB/s"
    else -> ""
}

/** The live value an alert watches, read from the system summary. */
fun alertCurrentValue(name: String, system: SystemRecord?): Double? {
    val info = system?.info ?: return null
    return when (name) {
        "CPU" -> info.cpu
        "Memory" -> info.memPct
        "Disk" -> info.diskPct
        "Temperature" -> info.dashboardTemp
        "Bandwidth" -> info.bandwidthBytesPerSec / 1024.0 / 1024.0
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
