package io.github.mki002.paritea.ui

import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Decimal units, as Unraid shows them. */
fun size(kb: Long): String {
    var v = kb.toDouble()
    val units = listOf("KB", "MB", "GB", "TB", "PB")
    var i = 0
    while (v >= 1000 && i < units.lastIndex) { v /= 1000; i++ }
    return (if (v >= 100 || v % 1.0 < .05 || i < 2) "%.0f" else "%.1f").format(Locale.getDefault(), v) + " " + units[i]
}

fun gib(bytes: Long): String = "%.1f".format(Locale.getDefault(), bytes / 1073741824.0)

fun mbit(bytesPerSecond: Double): String {
    val m = bytesPerSecond * 8 / 1e6
    return (if (m < 10) "%.1f" else "%.0f").format(Locale.getDefault(), m)
}

fun count(n: Long): String = "%,d".format(Locale.getDefault(), n)

fun uptime(bootMs: Long?, now: Long): String? {
    val min = ((now - (bootMs ?: return null)) / 60_000).coerceAtLeast(0)
    return when {
        min >= 2880 -> "up ${min / 1440} days"
        min >= 1440 -> "up 1 day"
        min >= 120 -> "up ${min / 60} hours"
        else -> "up $min min"
    }
}

fun left(seconds: Long): String = if (seconds >= 5400) "${(seconds + 1800) / 3600} h left" else "${(seconds + 59) / 60} min left"

fun date(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))
