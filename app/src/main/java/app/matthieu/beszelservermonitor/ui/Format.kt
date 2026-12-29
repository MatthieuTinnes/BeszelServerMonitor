package app.matthieu.beszelservermonitor.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.matthieu.beszelservermonitor.data.local.RateUnit
import app.matthieu.beszelservermonitor.data.local.TempUnit
import app.matthieu.beszelservermonitor.data.local.UnitPrefs
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Formatting helpers shared by every screen; numbers follow the device locale. */
object Format {

    private val locale: Locale get() = Locale.getDefault()

    /**
     * The user's display units, set by MainActivity from the settings. Snapshot state,
     * so composables that formatted a value recompose when the user changes a unit.
     */
    var units by mutableStateOf(UnitPrefs())

    fun pct(value: Double): String = "${value.roundToInt()} %".let { if (isEnglish()) it.replace(" %", "%") else it }

    /** A unit symbol in the device language; "d" (days) becomes "j" in French. */
    fun unit(symbol: String): String = if (symbol == "d" && isFrench()) "j" else symbol

    fun temp(celsius: Double): String = when (units.temperature) {
        TempUnit.CELSIUS -> "${celsius.roundToInt()} °C"
        TempUnit.FAHRENHEIT -> "${(celsius * 9 / 5 + 32).roundToInt()} °F"
    }

    fun decimal(value: Double, digits: Int = 1): String = String.format(locale, "%.${digits}f", value)

    /** Storage and throughput: 1 500 → "1.5 KB"; decimal units like the web UI since Beszel 0.22. */
    fun bytes(bytes: Double): String = scaled(bytes, 1000, listOf("B", "KB", "MB", "GB", "TB", "PB"))

    fun bytes(bytes: Long): String = bytes(bytes.toDouble())

    /** RAM, swap and VRAM: 1 536 → "1.5 KiB"; binary units like the web UI. */
    fun memory(bytes: Double): String = scaled(bytes, 1024, listOf("B", "KiB", "MiB", "GiB", "TiB", "PiB"))

    fun memory(bytes: Long): String = memory(bytes.toDouble())

    private fun scaled(value: Double, base: Int, units: List<String>): String {
        var v = abs(value)
        var i = 0
        while (v >= base && i < units.lastIndex) {
            v /= base; i++
        }
        val digits = if (i == 0 || v >= 100) 0 else 1
        return "${decimal(if (value < 0) -v else v, digits)} ${units[i]}"
    }

    fun rate(bytesPerSec: Long, unit: RateUnit = RateUnit.BYTES): String = when (unit) {
        RateUnit.BYTES -> bytes(bytesPerSec) + "/s"
        RateUnit.BITS -> bits(bytesPerSec * 8.0)
    }

    /** Network throughput in the user's unit. */
    fun netRate(bytesPerSec: Long): String = rate(bytesPerSec, units.network)

    /** Disk read/write throughput in the user's unit. */
    fun diskRate(bytesPerSec: Long): String = rate(bytesPerSec, units.disk)

    /** 1 500 000 bits/s → "1.5 Mbps"; decimal units like the web UI. */
    private fun bits(bitsPerSec: Double): String = scaled(bitsPerSec, 1000, listOf("bps", "Kbps", "Mbps", "Gbps", "Tbps"))

    /** Container memory, which the hub stores in units of 1024 × 1024 bytes. */
    fun megabytes(mb: Double): String = memory(mb * 1024 * 1024)

    fun uptime(seconds: Long): String {
        val days = seconds / 86_400
        val hours = (seconds % 86_400) / 3_600
        val minutes = (seconds % 3_600) / 60
        val (d, h, m) = if (isFrench()) Triple("j", "h", "min") else Triple("d", "h", "min")
        return when {
            days > 0 -> "$days $d"
            hours > 0 -> "$hours $h"
            else -> "$minutes $m"
        }
    }

    /** "8 s", "14 min", "3 h", "2 d" since [instant]. */
    fun since(instant: Instant?, now: Instant = Instant.now()): String {
        if (instant == null) return "—"
        val s = Duration.between(instant, now).seconds.coerceAtLeast(0)
        return uptime(s).takeIf { s >= 60 } ?: "$s s"
    }

    fun time(instant: Instant): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(instant.atZone(ZoneId.systemDefault()))

    fun dateTime(instant: Instant): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale)
            .format(LocalDateTime.ofInstant(instant, ZoneId.systemDefault()))

    fun duration(from: Instant, to: Instant): String = uptime(Duration.between(from, to).seconds.coerceAtLeast(0))

    /** Parses PocketBase dates ("2026-12-05 18:51:00.123Z"). */
    fun parseDate(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return runCatching { Instant.parse(value.trim().replace(' ', 'T')) }.getOrNull()
    }

    private fun isFrench() = locale.language == "fr"
    private fun isEnglish() = locale.language == "en"
}
