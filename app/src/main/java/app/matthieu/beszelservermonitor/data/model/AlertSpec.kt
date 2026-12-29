package app.matthieu.beszelservermonitor.data.model

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * One kind of alert rule, as `alertInfo` in the web UI (internal/site/src/lib/alerts.ts).
 *
 * [value] is the threshold, between [min] and [max] by [step]; [duration] is the number of
 * minutes the average must stay past it (1–60). [below] alerts fire when the value drops under
 * the threshold. [since] is the first hub version that accepts the name.
 *
 * [sliderMax] is where the slider usually ends, for kinds whose [max] would make it too coarse.
 * [choices] are the only values of kinds whose value is an option rather than a threshold.
 */
data class AlertSpec(
    val name: String,
    val unit: String = "",
    val min: Double = 1.0,
    val max: Double = 99.0,
    val sliderMax: Double = max,
    val step: Double = 1.0,
    val defaultValue: Double = 80.0,
    val hasThreshold: Boolean = true,
    val hasDuration: Boolean = true,
    val below: Boolean = false,
    val choices: List<Double> = emptyList(),
    val since: HubVersion = HubVersion.ZERO,
) {
    /** False for kinds whose value means nothing to the hub. */
    val hasValue: Boolean get() = hasThreshold || choices.isNotEmpty()
    val decimals: Int get() = if (step < 1.0) 1 else 0
    val defaultDuration: Int get() = if (hasDuration) DEFAULT_DURATION else 0

    /** Clamps [v] to the range and rounds it to the step, as the web UI's inputs do. */
    fun clamp(v: Double): Double {
        if (choices.isNotEmpty()) return choices.minBy { abs(it - v) }
        val steps = ((v - min) / step).roundToLong()
        val rounded = min + steps * step
        // Avoid 0.30000000000000004-style values in what we send to the hub.
        val scale = if (decimals == 0) 1.0 else 10.0
        return ((rounded * scale).roundToLong() / scale).coerceIn(min, max)
    }

    companion object {
        /** Kind of a restart: never `triggered`, the hub only adds an already resolved history entry. */
        const val REBOOT = "Reboot"

        const val MIN_DURATION = 1
        const val MAX_DURATION = 60
        const val DEFAULT_DURATION = 10

        fun clampDuration(minutes: Int): Int = minutes.coerceIn(MIN_DURATION, MAX_DURATION)

        private val V0_19 = HubVersion(0, 19, 0)
        private val V0_22 = HubVersion(0, 22, 0)

        /** Every kind, in the web UI's order. */
        val ALL: List<AlertSpec> = listOf(
            AlertSpec("Status", hasThreshold = false, defaultValue = 0.0),
            AlertSpec("CPU", unit = "%"),
            AlertSpec("CPUIOWait", unit = "%", since = V0_19),
            AlertSpec("CPUSteal", unit = "%", since = V0_19),
            AlertSpec("Memory", unit = "%"),
            AlertSpec("Disk", unit = "%"),
            AlertSpec("Inodes", unit = "%", since = V0_22),
            AlertSpec("Bandwidth", unit = "MB/s", max = 5_000.0, sliderMax = 250.0),
            AlertSpec(
                "NetworkMonitorLoss", unit = "%", min = 0.0, max = 99.9, step = 0.1, defaultValue = 5.0,
                hasDuration = false, since = HubVersion(0, 20, 0),
            ),
            AlertSpec(
                "NetworkMonitorCert", unit = "d", min = 1.0, max = 365.0, defaultValue = 14.0,
                hasDuration = false, below = true, since = HubVersion(0, 21, 1),
            ),
            AlertSpec("GPU", unit = "%"),
            AlertSpec("Temperature", unit = "°C"),
            AlertSpec("LoadAvg1", min = 0.1, max = 1_000.0, sliderMax = 100.0, step = 0.1, defaultValue = 10.0),
            AlertSpec("LoadAvg5", min = 0.1, max = 1_000.0, sliderMax = 100.0, step = 0.1, defaultValue = 10.0),
            AlertSpec("LoadAvg15", min = 0.1, max = 1_000.0, sliderMax = 100.0, step = 0.1, defaultValue = 10.0),
            AlertSpec("Battery", unit = "%", defaultValue = 20.0, below = true),
            AlertSpec("ContainerHealth", hasThreshold = false, defaultValue = 0.0, since = V0_19),
            // Which updates count: 0 all, 1 security only, 2 all but security.
            AlertSpec(
                "PackageUpdates", hasThreshold = false, hasDuration = false, defaultValue = 0.0,
                choices = listOf(0.0, 1.0, 2.0), since = V0_22,
            ),
            AlertSpec("SystemdFailed", hasThreshold = false, hasDuration = false, defaultValue = 0.0, since = V0_19),
            AlertSpec(REBOOT, hasThreshold = false, hasDuration = false, defaultValue = 0.0, since = V0_22),
        )

        private val byName = ALL.associateBy { it.name }

        fun of(name: String): AlertSpec? = byName[name]

        /**
         * The kinds a hub of [version] accepts, plus any kind already used by [existing] rules so
         * they stay editable. An unknown version (blank) gets every kind.
         */
        fun available(version: HubVersion?, existing: Collection<String> = emptyList()): List<AlertSpec> =
            ALL.filter { version == null || version >= it.since || it.name in existing }
    }
}

/** A hub version such as "0.21.2"; suffixes ("-beta") and missing parts are ignored. */
data class HubVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<HubVersion> {
    override fun compareTo(other: HubVersion): Int =
        compareValuesBy(this, other, HubVersion::major, HubVersion::minor, HubVersion::patch)

    companion object {
        val ZERO = HubVersion(0, 0, 0)

        fun parse(text: String): HubVersion? {
            val parts = text.trim().removePrefix("v").split('.', '-', '+')
                .take(3)
                .map { it.toIntOrNull() }
            if (parts.isEmpty() || parts[0] == null) return null
            return HubVersion(parts[0]!!, parts.getOrNull(1) ?: 0, parts.getOrNull(2) ?: 0)
        }
    }
}
