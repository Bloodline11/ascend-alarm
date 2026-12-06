package com.shadow.ascend.ui.components

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** British copy everywhere (design.md 0). */
private val uk: Locale = Locale.UK

data class TimeParts(val hours: String, val minutes: String, val suffix: String?)

fun timeParts(minuteOfDay: Int, use24h: Boolean): TimeParts {
    val m = Math.floorMod(minuteOfDay, 1440)
    val h = m / 60
    val min = "%02d".format(m % 60)
    if (use24h) return TimeParts("%02d".format(h), min, null)
    val h12 = if (h % 12 == 0) 12 else h % 12
    return TimeParts(h12.toString(), min, if (h < 12) "am" else "pm")
}

fun minuteOf(t: LocalTime): Int = t.hour * 60 + t.minute

/** "07:45" or "7:45 am". */
fun formatClock(minuteOfDay: Int, use24h: Boolean = true): String {
    val p = timeParts(minuteOfDay, use24h)
    return if (p.suffix == null) "${p.hours}:${p.minutes}" else "${p.hours}:${p.minutes} ${p.suffix}"
}

fun formatClock(t: LocalTime, use24h: Boolean = true): String = formatClock(minuteOf(t), use24h)

/** Kept for older call sites: always 24-hour. */
fun formatMinute(minuteOfDay: Int): String = formatClock(minuteOfDay, true)
fun formatTime(t: LocalTime): String = formatClock(t, true)

private val dayDate = DateTimeFormatter.ofPattern("EEE d MMM", uk)
private val longDate = DateTimeFormatter.ofPattern("EEEE d MMMM", uk)
private val shortDate = DateTimeFormatter.ofPattern("d MMM", uk)
private val dayShort = DateTimeFormatter.ofPattern("EEE", uk)

/** "Mon 7 Dec" */
fun formatDate(d: LocalDate): String = dayDate.format(d)

/** "SUNDAY 6 DECEMBER" */
fun formatOverlineDate(d: LocalDate): String = longDate.format(d).uppercase(uk)

/** "6 Dec" */
fun formatShortDate(d: LocalDate): String = shortDate.format(d)

/** "Mon" */
fun formatDay(d: LocalDate): String = dayShort.format(d)

/** "9 h 12 min", "45 min", "2 h" */
fun formatDuration(minutes: Long): String {
    val m = minutes.coerceAtLeast(0)
    return when {
        m < 60 -> "$m min"
        m % 60 == 0L -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} min"
    }
}

/** "2 h 30" (compact, for "Goal · 2 h 30 earlier"). */
fun formatDurationCompact(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60}"
}

/** "1 min 12 s", "48 s" */
fun formatSeconds(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return if (s < 60) "$s s" else "${s / 60} min ${s % 60} s"
}

/** "1:12" */
fun formatMinSec(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

fun plural(n: Int, one: String, many: String = one + "s"): String = if (n == 1) "$n $one" else "$n $many"
