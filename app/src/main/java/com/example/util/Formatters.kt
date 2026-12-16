package com.example.util

import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

fun formatDistanceKm(meters: Double): String {
    val km = meters / 1000.0
    return String.format(Locale.US, "%.2f km", km)
}

fun formatDistanceShort(meters: Double): String {
    val km = meters / 1000.0
    return if (km >= 100.0) String.format(Locale.US, "%.0f km", km)
    else String.format(Locale.US, "%.1f km", km)
}

fun formatDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hrs = safe / 3600
    val mins = (safe % 3600) / 60
    val secs = safe % 60
    return if (hrs > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

fun formatPace(secPerKm: Double): String {
    if (secPerKm <= 0.0 || secPerKm > 3599.0) return "--:-- /km"
    val total = secPerKm.roundToInt()
    val mins = total / 60
    val secs = total % 60
    return String.format(Locale.US, "%d:%02d /km", mins, secs)
}

fun formatSpeedKmh(speedKmh: Double): String {
    return String.format(Locale.US, "%.1f km/h", speedKmh.coerceAtLeast(0.0))
}

fun formatElevation(meters: Double): String {
    return "${meters.roundToInt()} m"
}

fun formatTimestamp(ts: Timestamp?): String {
    val date = ts?.toDate() ?: Date()
    val fmt = SimpleDateFormat("MMM d • h:mm a", Locale.getDefault())
    return fmt.format(date)
}

fun formatShortDate(ts: Timestamp?): String {
    val date = ts?.toDate() ?: Date()
    val fmt = SimpleDateFormat("MMM d", Locale.getDefault())
    return fmt.format(date)
}
