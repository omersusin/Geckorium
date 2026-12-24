package com.omersusin.geckorium.ui

import android.content.Context
import android.text.format.DateFormat
import android.text.format.Formatter
import com.omersusin.geckorium.R
import com.omersusin.geckorium.ui.kit.appLocale
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

/** "42 s", "3 min 20 s", "1 h 5 min". */
fun Context.formatDuration(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0).toInt()
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return when {
        h > 0 -> getString(R.string.dur_h, h, m)
        m > 0 && s > 0 -> getString(R.string.dur_ms, m, s)
        m > 0 -> getString(R.string.dur_m, m)
        else -> getString(R.string.dur_s, s)
    }
}

/** "Today", "Yesterday", "24 December", or with the year when it is another one. */
fun Context.formatDay(millis: Long, now: Long = System.currentTimeMillis()): String {
    val days = dayNumber(now) - dayNumber(millis)
    if (days == 0) return getString(R.string.day_today)
    if (days == 1) return getString(R.string.day_yesterday)
    val sameYear = calendar(now).get(Calendar.YEAR) == calendar(millis).get(Calendar.YEAR)
    return pattern(if (sameYear) "dMMMM" else "dMMMMyyyy", millis)
}

/** "Today, 14:20". Follows the 12/24 hour setting of the phone. */
fun Context.formatWhen(millis: Long): String =
    getString(R.string.day_time, formatDay(millis), formatTime(millis))

fun Context.formatTime(millis: Long): String =
    pattern(if (DateFormat.is24HourFormat(this)) "Hm" else "hma", millis)

fun Context.formatSize(bytes: Long): String = Formatter.formatShortFileSize(this, bytes.coerceAtLeast(0))

private fun Context.pattern(skeleton: String, millis: Long): String {
    val locale = appLocale()
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(Date(millis))
}

private fun calendar(millis: Long): Calendar = Calendar.getInstance().apply { timeInMillis = millis }

/** A running day index in local time. Good enough to compare neighbours. */
private fun dayNumber(millis: Long): Int {
    val c = calendar(millis)
    val offset = c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)
    return Math.floorDiv(millis + offset, 86_400_000L).toInt()
}
