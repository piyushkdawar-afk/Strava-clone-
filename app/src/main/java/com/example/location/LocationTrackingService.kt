package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Foreground location service that keeps high-accuracy GNSS updates alive while the runner's
 * screen is locked or the app is in the background during an active workout.
 */
class LocationTrackingService : Service() {

    private lateinit var fusedClient: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null
    private var isRequestingUpdates = false

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(applicationContext)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopLocationUpdates()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_PAUSE -> {
                val sport = intent.getStringExtra(EXTRA_SPORT_LABEL) ?: "Workout"
                val metrics = intent.getStringExtra(EXTRA_METRICS_TEXT) ?: "Paused"
                stopLocationUpdates()
                if (!promoteToForeground(sport, metrics, isPaused = true)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                return START_STICKY
            }

            ACTION_UPDATE_NOTIFICATION -> {
                val sport = intent.getStringExtra(EXTRA_SPORT_LABEL) ?: "Workout"
                val metrics = intent.getStringExtra(EXTRA_METRICS_TEXT) ?: "Tracking GPS route…"
                val paused = intent.getBooleanExtra(EXTRA_IS_PAUSED, false)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(sport, metrics, paused))
                return START_STICKY
            }

            else -> {
                val sport = intent?.getStringExtra(EXTRA_SPORT_LABEL) ?: "Workout"
                val metrics = intent?.getStringExtra(EXTRA_METRICS_TEXT) ?: "Tracking GPS route…"
                if (!promoteToForeground(sport, metrics, isPaused = false)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startLocationUpdates()
                return START_STICKY
            }
        }
    }

    private fun promoteToForeground(
        sportLabel: String,
        metricsText: String,
        isPaused: Boolean
    ): Boolean {
        if (!hasAnyLocationPermission(this)) {
            Log.w(TAG, "Cannot start foreground location service without location permission")
            return false
        }
        val notification = buildNotification(sportLabel, metricsText, isPaused)
        return try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            _isServiceActive = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to enter foreground service state", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (isRequestingUpdates || !hasAnyLocationPermission(this)) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .setMaxUpdateDelayMillis(1500L)
            .setMinUpdateDistanceMeters(0f)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { location ->
                    _locations.tryEmit(location)
                }
            }
        }
        locationCallback = callback
        try {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
            isRequestingUpdates = true
        } catch (e: SecurityException) {
            Log.w(TAG, "Location permission revoked while requesting updates", e)
            isRequestingUpdates = false
        }
    }

    private fun stopLocationUpdates() {
        locationCallback?.let { cb ->
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        locationCallback = null
        isRequestingUpdates = false
    }

    private fun stopForegroundCompat() {
        _isServiceActive = false
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Active Workout Tracking",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps GPS recording active while your screen is off during a workout"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        sportLabel: String,
        metricsText: String,
        isPaused: Boolean
    ): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentIntent = PendingIntent.getActivity(this, 0, launchIntent, pendingFlags)

        val title = if (isPaused) {
            "PaceLine • $sportLabel Paused"
        } else {
            "PaceLine • Recording $sportLabel"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_paceline_logo)
            .setContentTitle(title)
            .setContentText(metricsText)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    override fun onDestroy() {
        stopLocationUpdates()
        _isServiceActive = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "LocationTrackingSvc"
        private const val CHANNEL_ID = "paceline_workout_tracking"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_START = "com.example.location.action.START"
        const val ACTION_PAUSE = "com.example.location.action.PAUSE"
        const val ACTION_UPDATE_NOTIFICATION = "com.example.location.action.UPDATE_NOTIFICATION"
        const val ACTION_STOP = "com.example.location.action.STOP"

        private const val EXTRA_SPORT_LABEL = "extra_sport_label"
        private const val EXTRA_METRICS_TEXT = "extra_metrics_text"
        private const val EXTRA_IS_PAUSED = "extra_is_paused"

        @Volatile
        private var _isServiceActive: Boolean = false
        val isServiceActive: Boolean get() = _isServiceActive

        private val _locations = MutableSharedFlow<Location>(
            replay = 0,
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        val locations: SharedFlow<Location> = _locations.asSharedFlow()

        fun hasFineLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        fun hasAnyLocationPermission(context: Context): Boolean =
            hasFineLocationPermission(context) ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

        fun start(context: Context, sportLabel: String, metricsText: String = "Acquiring GPS…") {
            if (!hasAnyLocationPermission(context)) return
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SPORT_LABEL, sportLabel)
                putExtra(EXTRA_METRICS_TEXT, metricsText)
            }
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }.onFailure { e ->
                Log.w(TAG, "Could not start foreground location service", e)
            }
        }

        fun pause(context: Context, sportLabel: String, metricsText: String) {
            if (!_isServiceActive) return
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_SPORT_LABEL, sportLabel)
                putExtra(EXTRA_METRICS_TEXT, metricsText)
                putExtra(EXTRA_IS_PAUSED, true)
            }
            runCatching { context.applicationContext.startService(intent) }
        }

        fun updateNotification(
            context: Context,
            sportLabel: String,
            metricsText: String,
            isPaused: Boolean = false
        ) {
            if (!_isServiceActive) return
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_UPDATE_NOTIFICATION
                putExtra(EXTRA_SPORT_LABEL, sportLabel)
                putExtra(EXTRA_METRICS_TEXT, metricsText)
                putExtra(EXTRA_IS_PAUSED, isPaused)
            }
            runCatching { context.applicationContext.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.applicationContext.stopService(intent) }
            _isServiceActive = false
        }
    }
}
