package app.matthieu.beszelservermonitor.ui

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

    fun pct(value: Double): String = "${value.roundToInt()} %".let { if (isEnglish()) it.replace(" %", "%") else it }

    /** A unit symbol in the device language; "d" (days) becomes "j" in French. */
    fun unit(symbol: String): String = if (symbol == "d" && isFrench()) "j" else symbol

    fun temp(celsius: Double): String = "${celsius.roundToInt()} °C"

    fun decimal(value: Double, digits: Int = 1): String = String.format(locale, "%.${digits}f", value)

    /** 1 536 → "1.5 KB"; binary units like the web UI. */
    fun bytes(bytes: Double): String {
        val units = listOf("B", "KB", "MB", "GB", "TB", "PB")
        var v = abs(bytes)
        var i = 0
        while (v >= 1024 && i < units.lastIndex) {
            v /= 1024; i++
        }
        val digits = if (i == 0 || v >= 100) 0 else 1
        return "${decimal(if (bytes < 0) -v else v, digits)} ${units[i]}"
    }

    fun bytes(bytes: Long): String = bytes(bytes.toDouble())

    fun rate(bytesPerSec: Long): String = bytes(bytesPerSec) + "/s"

    fun megabytes(mb: Double): String = bytes(mb * 1024 * 1024)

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
