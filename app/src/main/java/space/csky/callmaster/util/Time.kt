package space.csky.callmaster.util

import android.content.Context
import space.csky.callmaster.R
import java.util.Calendar
import java.util.Locale

fun formatDuration(context: Context, ms: Long): String {
    if (ms < 60_000L) return context.getString(R.string.duration_less_min)
    val totalMinutes = (ms + 30_000L) / 60_000L
    return when {
        totalMinutes < 60L -> context.getString(R.string.duration_min, totalMinutes.toInt())
        else -> context.getString(
            R.string.duration_hours_min,
            (totalMinutes / 60L).toInt(),
            (totalMinutes % 60L).toInt(),
        )
    }
}

fun formatClock(minutesOfDay: Int): String {
    val normalized = ((minutesOfDay % 1440) + 1440) % 1440
    return String.format(Locale.US, "%02d:%02d", normalized / 60, normalized % 60)
}

fun minutesOfDayNow(): Int {
    val calendar = Calendar.getInstance()
    return calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
}

fun formatLogTime(epochMillis: Long): String =
    java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date(epochMillis))
