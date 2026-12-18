package com.example.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

open class LocationTracker(context: Context) {
    private val appContext: Context = context.applicationContext
    private val client: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(appContext)

    open fun hasFinePermission(): Boolean =
        LocationTrackingService.hasFineLocationPermission(appContext)

    open fun hasAnyPermission(): Boolean =
        LocationTrackingService.hasAnyLocationPermission(appContext)

    @SuppressLint("MissingPermission")
    open suspend fun getLastKnownLocation(): Location? {
        if (!hasAnyPermission()) return null
        return try {
            val loc = client.lastLocation.await()
            if (loc != null && !isStale(loc, maxAgeMillis = 5 * 60_000L)) loc else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Actively wakes the GNSS radio for a fresh high-accuracy fix rather than relying only on a
     * stale cached lastLocation.
     */
    @SuppressLint("MissingPermission")
    open suspend fun getFreshLocation(timeoutMillis: Long = 8_000L): Location? {
        if (!hasAnyPermission()) return null
        val tokenSource = CancellationTokenSource()
        return try {
            val request = CurrentLocationRequest.Builder()
                .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                .setMaxUpdateAgeMillis(4_000L)
                .setDurationMillis(timeoutMillis)
                .build()
            client.getCurrentLocation(request, tokenSource.token).await()
        } catch (_: Exception) {
            null
        } finally {
            tokenSource.cancel()
        }
    }

    /**
     * Streams continuous 1 Hz high-accuracy GNSS fixes without an OS-level displacement freeze,
     * merging updates from [LocationTrackingService] so tracking stays alive when the screen locks.
     */
    @SuppressLint("MissingPermission")
    open fun locationUpdatesFlow(intervalMillis: Long = 1000L): Flow<Location> = callbackFlow {
        if (!hasAnyPermission()) {
            close()
            return@callbackFlow
        }

        var lastEmittedNanos = -1L
        var lastEmittedTime = -1L

        fun emitUnique(loc: Location) {
            val nanos = loc.elapsedRealtimeNanos
            val wallTime = loc.time
            if (nanos > 0L && nanos == lastEmittedNanos) return
            if (nanos == 0L && wallTime == lastEmittedTime) return
            lastEmittedNanos = nanos
            lastEmittedTime = wallTime
            trySend(loc)
        }

        val serviceCollector = launch {
            LocationTrackingService.locations.collect { loc ->
                emitUnique(loc)
            }
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMillis)
            .setMinUpdateIntervalMillis((intervalMillis / 2).coerceAtLeast(400L))
            .setMaxUpdateDelayMillis(intervalMillis + 500L)
            .setMinUpdateDistanceMeters(0f)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { loc ->
                    emitUnique(loc)
                }
            }
        }

        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (_: SecurityException) {
            serviceCollector.cancel()
            close()
            return@callbackFlow
        }

        awaitClose {
            serviceCollector.cancel()
            runCatching { client.removeLocationUpdates(callback) }
        }
    }

    open fun startForegroundTracking(sportLabel: String, metricsText: String = "Acquiring GPS…") {
        LocationTrackingService.start(appContext, sportLabel, metricsText)
    }

    open fun pauseForegroundTracking(sportLabel: String, metricsText: String) {
        LocationTrackingService.pause(appContext, sportLabel, metricsText)
    }

    open fun updateForegroundNotification(
        sportLabel: String,
        metricsText: String,
        isPaused: Boolean = false
    ) {
        LocationTrackingService.updateNotification(appContext, sportLabel, metricsText, isPaused)
    }

    open fun stopForegroundTracking() {
        LocationTrackingService.stop(appContext)
    }

    private fun isStale(location: Location, maxAgeMillis: Long): Boolean {
        val elapsedNanos = location.elapsedRealtimeNanos
        if (elapsedNanos > 0L) {
            val nowNanos = SystemClock.elapsedRealtimeNanos()
            if (nowNanos > elapsedNanos) {
                val ageMs = (nowNanos - elapsedNanos) / 1_000_000L
                return ageMs > maxAgeMillis
            }
        }
        val wallAge = System.currentTimeMillis() - location.time
        return location.time > 0L && wallAge > maxAgeMillis
    }
}

fun haversineDistanceMeters(
    lat1: Double,
    lng1: Double,
    lat2: Double,
    lng2: Double
): Double {
    val earthRadiusMeters = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
    val c = 2 * atan2(sqrt(a), sqrt(1 - a))
    return earthRadiusMeters * c
}
