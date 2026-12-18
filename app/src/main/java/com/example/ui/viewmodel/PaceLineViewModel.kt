package com.example.ui.viewmodel

import android.location.Location
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firestore.PaceLineRepository
import com.example.data.model.ActivityComment
import com.example.data.model.ActivityVisibility
import com.example.data.model.AthleteProfile
import com.example.data.model.RoutePoint
import com.example.data.model.SavedRoute
import com.example.data.model.SplitKm
import com.example.data.model.SportType
import com.example.data.model.UiState
import com.example.data.model.WorkoutActivity
import com.example.location.LocationTracker
import com.example.location.haversineDistanceMeters
import com.example.util.formatDistanceKm
import com.example.util.formatDuration
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

enum class RecordingStatus {
    IDLE,
    RECORDING,
    PAUSED
}

data class LiveRecordingState(
    val status: RecordingStatus = RecordingStatus.IDLE,
    val sportType: SportType = SportType.RUN,
    val elapsedSeconds: Long = 0L,
    val movingSeconds: Long = 0L,
    val distanceMeters: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val currentSpeedKmh: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val currentPaceSecPerKm: Double = 0.0,
    val lastAccuracyMeters: Float? = null,
    val isWarmingUpGps: Boolean = false,
    val filteredFixCount: Int = 0,
    val routePoints: List<RoutePoint> = emptyList(),
    val splits: List<SplitKm> = emptyList(),
    val currentLatLng: Pair<Double, Double>? = null,
    val isSaving: Boolean = false
)

class PaceLineViewModel(
    private val repository: PaceLineRepository,
    private val locationTracker: LocationTracker,
    val currentUserId: String,
    val currentUserName: String,
    val currentUserPhotoUrl: String?
) : ViewModel() {

    val profileState: StateFlow<UiState<AthleteProfile?>> =
        repository.observeProfile(currentUserId)
            .toUiState("Failed to load athlete profile")

    val feedState: StateFlow<UiState<List<WorkoutActivity>>> =
        repository.observePublicFeed(currentUserId)
            .toUiState("Failed to load activity feed")

    val myActivitiesState: StateFlow<UiState<List<WorkoutActivity>>> =
        repository.observeMyActivities(currentUserId)
            .toUiState("Failed to load your activities")

    val myKudoIds: StateFlow<Set<String>> =
        repository.observeMyKudoIds(currentUserId)
            .catch { error ->
                val firestoreError = unwrapFirestoreError(error)
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing kudos", firestoreError ?: error)
                emit(emptySet())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptySet()
            )

    val routesState: StateFlow<UiState<List<SavedRoute>>> =
        repository.observeRoutes(currentUserId)
            .toUiState("Failed to load saved routes")

    private val _recordingState = MutableStateFlow(LiveRecordingState())
    val recordingState: StateFlow<LiveRecordingState> = _recordingState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var timerJob: Job? = null
    private var locationJob: Job? = null
    private var warmupJob: Job? = null
    private var lastSplitDistanceMeters = 0.0
    private var lastSplitElapsedSec = 0L
    private var lastSplitAltMeters = 0.0
    private var lastAcceptedLocation: Location? = null
    private var lastMovementElapsedSec = 0L
    private var smoothedSpeedKmh = 0.0

    init {
        viewModelScope.launch {
            runCatching {
                Firebase.auth.currentUser?.let { user ->
                    repository.ensureProfileExists(user)
                }
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun selectRecordingSport(sport: SportType) {
        if (_recordingState.value.status == RecordingStatus.IDLE) {
            _recordingState.update { it.copy(sportType = sport) }
        }
    }

    /**
     * Quickly seeds the map with any recent cached location, then actively wakes the GNSS radio for
     * a fresh high-accuracy fix so satellites lock before the user starts jogging.
     */
    fun fetchInitialLocation() {
        viewModelScope.launch {
            _recordingState.update { it.copy(isWarmingUpGps = true) }
            val cached = locationTracker.getLastKnownLocation()
            if (cached != null) {
                applyPreviewLocation(cached)
            }
            val fresh = locationTracker.getFreshLocation()
            if (fresh != null) {
                applyPreviewLocation(fresh)
            }
            _recordingState.update { it.copy(isWarmingUpGps = false) }
        }
    }

    /**
     * Keeps high-accuracy GNSS warm while the user is on the Record screen in IDLE mode so starting
     * a run begins with a tight satellite lock instead of a 30-60 second cold start.
     */
    fun setPreWorkoutGpsWarmup(active: Boolean) {
        if (!active || _recordingState.value.status != RecordingStatus.IDLE) {
            warmupJob?.cancel()
            warmupJob = null
            _recordingState.update { it.copy(isWarmingUpGps = false) }
            return
        }
        if (warmupJob?.isActive == true) return
        warmupJob = viewModelScope.launch {
            _recordingState.update { it.copy(isWarmingUpGps = true) }
            locationTracker.locationUpdatesFlow(1500L).collect { location ->
                if (_recordingState.value.status != RecordingStatus.IDLE) return@collect
                applyPreviewLocation(location)
            }
        }
    }

    private fun applyPreviewLocation(loc: Location) {
        if (loc.latitude == 0.0 && loc.longitude == 0.0) return
        val acc = if (loc.hasAccuracy()) loc.accuracy else null
        _recordingState.update { state ->
            val currentAcc = state.lastAccuracyMeters
            val shouldAccept = state.currentLatLng == null ||
                acc == null ||
                currentAcc == null ||
                acc <= currentAcc + 15f
            if (shouldAccept) {
                state.copy(
                    currentLatLng = loc.latitude to loc.longitude,
                    lastAccuracyMeters = acc ?: state.lastAccuracyMeters,
                    isWarmingUpGps = false
                )
            } else {
                state
            }
        }
    }

    fun onWebGeolocationFix(lat: Double, lng: Double, accuracy: Float) {
        if (lat == 0.0 && lng == 0.0) return
        if (accuracy > 100f) return
        _recordingState.update { state ->
            if (state.currentLatLng == null) {
                state.copy(
                    currentLatLng = lat to lng,
                    lastAccuracyMeters = accuracy
                )
            } else {
                state
            }
        }
    }

    fun startRecording() {
        if (_recordingState.value.status == RecordingStatus.RECORDING) return
        warmupJob?.cancel()
        warmupJob = null

        val previousState = _recordingState.value
        val sport = previousState.sportType
        lastSplitDistanceMeters = 0.0
        lastSplitElapsedSec = 0L
        lastSplitAltMeters = 0.0
        lastAcceptedLocation = null
        lastMovementElapsedSec = 0L
        smoothedSpeedKmh = 0.0

        val seedPoints = if (
            previousState.currentLatLng != null &&
            (previousState.lastAccuracyMeters == null || previousState.lastAccuracyMeters <= INITIAL_ACCEPTED_ACCURACY_METERS)
        ) {
            listOf(
                RoutePoint(
                    lat = previousState.currentLatLng.first,
                    lng = previousState.currentLatLng.second,
                    alt = 0.0,
                    elapsedSec = 0L
                )
            )
        } else {
            emptyList()
        }

        _recordingState.value = LiveRecordingState(
            status = RecordingStatus.RECORDING,
            sportType = sport,
            routePoints = seedPoints,
            currentLatLng = previousState.currentLatLng,
            lastAccuracyMeters = previousState.lastAccuracyMeters
        )
        locationTracker.startForegroundTracking(
            sportLabel = sport.label,
            metricsText = "0.00 km • 00:00"
        )
        launchTimerAndLocation()
    }

    fun pauseRecording() {
        if (_recordingState.value.status != RecordingStatus.RECORDING) return
        timerJob?.cancel()
        locationJob?.cancel()
        smoothedSpeedKmh = 0.0
        val snap = _recordingState.value
        locationTracker.pauseForegroundTracking(
            sportLabel = snap.sportType.label,
            metricsText = "${formatDistanceKm(snap.distanceMeters)} • ${formatDuration(snap.elapsedSeconds)}"
        )
        _recordingState.update {
            it.copy(
                status = RecordingStatus.PAUSED,
                currentSpeedKmh = 0.0,
                currentPaceSecPerKm = 0.0
            )
        }
    }

    fun resumeRecording() {
        if (_recordingState.value.status != RecordingStatus.PAUSED) return
        // Reset segment baseline after a pause so distance spent walking while paused isn't
        // rejected as an implausible speed spike or added as a straight-line jump.
        lastAcceptedLocation = null
        smoothedSpeedKmh = 0.0
        val snap = _recordingState.value
        _recordingState.update { it.copy(status = RecordingStatus.RECORDING) }
        locationTracker.startForegroundTracking(
            sportLabel = snap.sportType.label,
            metricsText = "${formatDistanceKm(snap.distanceMeters)} • ${formatDuration(snap.elapsedSeconds)}"
        )
        launchTimerAndLocation()
    }

    fun discardRecording() {
        timerJob?.cancel()
        locationJob?.cancel()
        locationTracker.stopForegroundTracking()
        lastAcceptedLocation = null
        smoothedSpeedKmh = 0.0
        val sport = _recordingState.value.sportType
        val lastPos = _recordingState.value.currentLatLng
        val lastAcc = _recordingState.value.lastAccuracyMeters
        _recordingState.value = LiveRecordingState(
            status = RecordingStatus.IDLE,
            sportType = sport,
            currentLatLng = lastPos,
            lastAccuracyMeters = lastAcc
        )
    }

    private fun launchTimerAndLocation() {
        timerJob?.cancel()
        locationJob?.cancel()

        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                var notifySport: String? = null
                var notifyMetrics: String? = null
                _recordingState.update { state ->
                    if (state.status == RecordingStatus.RECORDING) {
                        val newElapsed = state.elapsedSeconds + 1L
                        val idleSinceMove = newElapsed - lastMovementElapsedSec
                        val decayedSpeed = if (idleSinceMove >= STALE_SPEED_DECAY_SECONDS) {
                            smoothedSpeedKmh *= 0.55
                            if (smoothedSpeedKmh < 0.4) 0.0 else smoothedSpeedKmh
                        } else {
                            state.currentSpeedKmh
                        }
                        val decayedPace = if (decayedSpeed > 0.6) 3600.0 / decayedSpeed else 0.0
                        val isMoving = decayedSpeed > 0.8
                        val avgSpeed = if (newElapsed > 0L) {
                            (state.distanceMeters / 1000.0) / (newElapsed / 3600.0)
                        } else 0.0

                        if (newElapsed % NOTIFICATION_UPDATE_INTERVAL_SEC == 0L) {
                            notifySport = state.sportType.label
                            notifyMetrics = "${formatDistanceKm(state.distanceMeters)} • ${formatDuration(newElapsed)}"
                        }

                        state.copy(
                            elapsedSeconds = newElapsed,
                            movingSeconds = state.movingSeconds + if (isMoving) 1L else 0L,
                            currentSpeedKmh = decayedSpeed,
                            currentPaceSecPerKm = decayedPace,
                            avgSpeedKmh = avgSpeed
                        )
                    } else state
                }
                if (notifySport != null && notifyMetrics != null) {
                    locationTracker.updateForegroundNotification(notifySport!!, notifyMetrics!!)
                }
            }
        }

        locationJob = viewModelScope.launch {
            locationTracker.locationUpdatesFlow(1000L).collect { location ->
                if (_recordingState.value.status != RecordingStatus.RECORDING) return@collect
                if (location.latitude == 0.0 && location.longitude == 0.0) return@collect

                val hasAcc = location.hasAccuracy()
                val accuracy = if (hasAcc) location.accuracy else 15f
                val prev = lastAcceptedLocation
                val maxAllowedAccuracy = if (prev == null) {
                    INITIAL_ACCEPTED_ACCURACY_METERS
                } else {
                    MAX_ACCEPTED_ACCURACY_METERS
                }

                if (hasAcc && accuracy > maxAllowedAccuracy) {
                    _recordingState.update {
                        it.copy(
                            currentLatLng = it.currentLatLng ?: (location.latitude to location.longitude),
                            lastAccuracyMeters = accuracy,
                            filteredFixCount = it.filteredFixCount + 1
                        )
                    }
                    return@collect
                }

                if (prev == null) {
                    lastAcceptedLocation = location
                    lastMovementElapsedSec = _recordingState.value.elapsedSeconds
                    if (location.hasAltitude()) {
                        lastSplitAltMeters = location.altitude
                    }
                    val initialSpeedKmh = if (location.hasSpeed() && location.speed > 0.3f) {
                        (location.speed * 3.6).coerceIn(0.0, 120.0)
                    } else 0.0
                    smoothedSpeedKmh = initialSpeedKmh
                    val initialPace = if (initialSpeedKmh > 0.6) 3600.0 / initialSpeedKmh else 0.0

                    _recordingState.update { state ->
                        val anchorPoint = RoutePoint(
                            lat = location.latitude,
                            lng = location.longitude,
                            alt = if (location.hasAltitude()) location.altitude else 0.0,
                            elapsedSec = state.elapsedSeconds
                        )
                        val updatedRoute = if (state.routePoints.size <= 1 && state.distanceMeters == 0.0) {
                            listOf(anchorPoint)
                        } else {
                            state.routePoints + anchorPoint
                        }
                        state.copy(
                            currentSpeedKmh = initialSpeedKmh,
                            currentPaceSecPerKm = initialPace,
                            lastAccuracyMeters = accuracy,
                            routePoints = updatedRoute,
                            currentLatLng = location.latitude to location.longitude
                        )
                    }
                    return@collect
                }

                val dist = haversineDistanceMeters(
                    prev.latitude,
                    prev.longitude,
                    location.latitude,
                    location.longitude
                )
                val dtSec = computeDeltaSeconds(prev, location)
                val impliedSpeedMs = dist / dtSec

                if (impliedSpeedMs > MAX_PLAUSIBLE_SPEED_MS) {
                    _recordingState.update {
                        it.copy(
                            lastAccuracyMeters = accuracy,
                            filteredFixCount = it.filteredFixCount + 1
                        )
                    }
                    return@collect
                }

                // If our initial anchor had loose cold-start accuracy and a much tighter fix
                // arrives before we've actually recorded movement, snap the anchor cleanly.
                val prevAcc = if (prev.hasAccuracy()) prev.accuracy else 20f
                if (_recordingState.value.distanceMeters == 0.0 &&
                    prevAcc > 20f &&
                    accuracy + 10f < prevAcc &&
                    dist < prevAcc
                ) {
                    lastAcceptedLocation = location
                    if (location.hasAltitude()) {
                        lastSplitAltMeters = location.altitude
                    }
                    _recordingState.update { state ->
                        val refinedAnchor = RoutePoint(
                            lat = location.latitude,
                            lng = location.longitude,
                            alt = if (location.hasAltitude()) location.altitude else 0.0,
                            elapsedSec = state.elapsedSeconds
                        )
                        state.copy(
                            lastAccuracyMeters = accuracy,
                            routePoints = listOf(refinedAnchor),
                            currentLatLng = location.latitude to location.longitude
                        )
                    }
                    return@collect
                }

                val dopplerSpeedKmh = if (location.hasSpeed() && location.speed >= 0f) {
                    (location.speed * 3.6).coerceIn(0.0, 120.0)
                } else null

                val minMoveThreshold = maxOf(1.5, (accuracy * 0.22).toDouble().coerceAtMost(5.0))
                if (dist < minMoveThreshold && _recordingState.value.routePoints.isNotEmpty()) {
                    // Still refresh live speed/pace using GNSS Doppler velocity so pace responds
                    // smoothly instead of freezing during micro-steps or stopping.
                    val subThresholdSpeed = when {
                        dopplerSpeedKmh != null && dopplerSpeedKmh >= 1.2 ->
                            blendSpeed(smoothedSpeedKmh, dopplerSpeedKmh)
                        dopplerSpeedKmh != null && dopplerSpeedKmh < 0.5 ->
                            (smoothedSpeedKmh * 0.5).let { if (it < 0.4) 0.0 else it }
                        else -> smoothedSpeedKmh
                    }
                    smoothedSpeedKmh = subThresholdSpeed
                    val subPace = if (subThresholdSpeed > 0.6) 3600.0 / subThresholdSpeed else 0.0
                    _recordingState.update {
                        it.copy(
                            currentLatLng = location.latitude to location.longitude,
                            lastAccuracyMeters = accuracy,
                            currentSpeedKmh = subThresholdSpeed,
                            currentPaceSecPerKm = subPace
                        )
                    }
                    return@collect
                }

                val deltaMeters = dist
                var elevDelta = 0.0
                if (location.hasAltitude() && prev.hasAltitude()) {
                    val rawAltDiff = location.altitude - prev.altitude
                    if (rawAltDiff in 0.5..40.0) {
                        elevDelta = rawAltDiff
                    }
                }

                lastAcceptedLocation = location
                lastMovementElapsedSec = _recordingState.value.elapsedSeconds

                val segmentSpeedKmh = ((deltaMeters / dtSec) * 3.6).coerceIn(0.0, 120.0)
                val rawInstantSpeedKmh = if (dopplerSpeedKmh != null && dopplerSpeedKmh > 0.4) {
                    dopplerSpeedKmh * 0.65 + segmentSpeedKmh * 0.35
                } else {
                    segmentSpeedKmh
                }
                val speedKmh = blendSpeed(smoothedSpeedKmh, rawInstantSpeedKmh)
                smoothedSpeedKmh = speedKmh

                _recordingState.update { state ->
                    val newDistance = state.distanceMeters + deltaMeters
                    val newElevation = state.elevationGainMeters + elevDelta
                    val newPoint = RoutePoint(
                        lat = location.latitude,
                        lng = location.longitude,
                        alt = if (location.hasAltitude()) location.altitude else 0.0,
                        elapsedSec = state.elapsedSeconds
                    )
                    val newSplits = state.splits.toMutableList()
                    while (newDistance - lastSplitDistanceMeters >= 1000.0 && newSplits.size < 100) {
                        val splitIndex = (newSplits.size + 1).toLong()
                        val splitDuration = (state.elapsedSeconds - lastSplitElapsedSec).coerceAtLeast(1L)
                        val currentAlt = if (location.hasAltitude()) location.altitude else lastSplitAltMeters
                        val splitElev = currentAlt - lastSplitAltMeters
                        newSplits.add(
                            SplitKm(
                                kmIndex = splitIndex,
                                paceSecPerKm = splitDuration,
                                elevationDeltaMeters = splitElev
                            )
                        )
                        lastSplitDistanceMeters += 1000.0
                        lastSplitElapsedSec = state.elapsedSeconds
                        lastSplitAltMeters = currentAlt
                    }

                    val pace = if (speedKmh > 0.6) 3600.0 / speedKmh else 0.0
                    val avgSpeed = if (state.elapsedSeconds > 0L) {
                        (newDistance / 1000.0) / (state.elapsedSeconds / 3600.0)
                    } else speedKmh
                    state.copy(
                        distanceMeters = newDistance,
                        elevationGainMeters = newElevation,
                        currentSpeedKmh = speedKmh,
                        avgSpeedKmh = avgSpeed,
                        maxSpeedKmh = maxOf(state.maxSpeedKmh, speedKmh),
                        currentPaceSecPerKm = pace,
                        lastAccuracyMeters = accuracy,
                        routePoints = state.routePoints + newPoint,
                        splits = newSplits,
                        currentLatLng = location.latitude to location.longitude
                    )
                }
            }
        }
    }

    private fun computeDeltaSeconds(prev: Location, curr: Location): Double {
        val prevNanos = prev.elapsedRealtimeNanos
        val currNanos = curr.elapsedRealtimeNanos
        if (prevNanos > 0L && currNanos > prevNanos) {
            return ((currNanos - prevNanos) / 1_000_000_000.0).coerceAtLeast(0.5)
        }
        return ((curr.time - prev.time) / 1000.0).coerceAtLeast(0.5)
    }

    private fun blendSpeed(previousKmh: Double, sampleKmh: Double): Double =
        if (previousKmh <= 0.3) sampleKmh
        else previousKmh * 0.4 + sampleKmh * 0.6

    fun finishAndSaveRecording(
        title: String,
        notes: String,
        visibility: ActivityVisibility,
        onSaved: (String) -> Unit
    ) {
        val snapshot = _recordingState.value
        timerJob?.cancel()
        locationJob?.cancel()
        locationTracker.stopForegroundTracking()

        viewModelScope.launch {
            _recordingState.update { it.copy(isSaving = true) }
            val duration = snapshot.elapsedSeconds.coerceAtLeast(1L)
            val moving = snapshot.movingSeconds.coerceAtLeast(
                if (snapshot.distanceMeters > 0) duration else 0L
            )
            val distKm = snapshot.distanceMeters / 1000.0
            val avgPace = if (distKm > 0.05) duration / distKm else 0.0
            val calories = ((snapshot.sportType.metValue * 70.0 * (duration / 3600.0))).roundToLong()
                .coerceAtLeast(1L)
            val effort = ((duration / 60.0) * (snapshot.sportType.metValue / 5.0) +
                (snapshot.elevationGainMeters / 15.0)).roundToLong().coerceIn(5L, 1000L)

            val profileName = (profileState.value as? UiState.Success)?.data?.displayName
                ?: currentUserName
            val profilePhoto = (profileState.value as? UiState.Success)?.data?.photoUrl
                ?: currentUserPhotoUrl

            val activity = WorkoutActivity(
                userId = currentUserId,
                athleteName = profileName,
                athletePhotoUrl = profilePhoto,
                title = title.ifBlank { snapshot.sportType.verb },
                notes = notes.takeIf { it.isNotBlank() },
                sportType = snapshot.sportType.name,
                visibility = visibility.name,
                distanceMeters = snapshot.distanceMeters,
                durationSeconds = duration,
                movingSeconds = moving,
                elevationGainMeters = snapshot.elevationGainMeters,
                calories = calories,
                avgPaceSecPerKm = avgPace,
                maxSpeedKmh = snapshot.maxSpeedKmh,
                routePoints = snapshot.routePoints,
                splits = snapshot.splits,
                startLat = snapshot.routePoints.firstOrNull()?.lat ?: snapshot.currentLatLng?.first ?: 0.0,
                startLng = snapshot.routePoints.firstOrNull()?.lng ?: snapshot.currentLatLng?.second ?: 0.0,
                effortScore = effort
            )

            repository.createActivity(activity)
                .onSuccess { newId ->
                    lastAcceptedLocation = null
                    smoothedSpeedKmh = 0.0
                    _recordingState.value = LiveRecordingState(
                        status = RecordingStatus.IDLE,
                        sportType = snapshot.sportType,
                        currentLatLng = snapshot.currentLatLng,
                        lastAccuracyMeters = snapshot.lastAccuracyMeters
                    )
                    _statusMessage.value = "Activity saved to your log"
                    onSaved(newId)
                }
                .onFailure { err ->
                    _recordingState.update { it.copy(isSaving = false) }
                    _statusMessage.value = err.localizedMessage ?: "Could not save activity"
                }
        }
    }

    fun logManualWorkout(
        title: String,
        notes: String,
        sportType: SportType,
        visibility: ActivityVisibility,
        distanceKm: Double,
        durationMinutes: Long,
        elevationMeters: Double,
        routePoints: List<RoutePoint> = emptyList(),
        onSaved: (String) -> Unit
    ) {
        viewModelScope.launch {
            val safeDuration = (durationMinutes * 60L).coerceIn(60L, 172_800L)
            val safeDistMeters = (distanceKm * 1000.0).coerceIn(0.0, 500_000.0)
            val avgPace = if (distanceKm > 0.05) safeDuration / distanceKm else 0.0
            val avgSpeedKmh = if (safeDuration > 0) (distanceKm / (safeDuration / 3600.0)) else 0.0
            val calories = (sportType.metValue * 70.0 * (safeDuration / 3600.0)).roundToLong()
                .coerceAtLeast(1L)
            val effort = ((safeDuration / 60.0) * (sportType.metValue / 5.0) +
                (elevationMeters / 15.0)).roundToLong().coerceIn(5L, 1000L)

            val generatedSplits = if (distanceKm >= 1.0 && avgPace > 0.0) {
                val wholeKms = distanceKm.toInt().coerceAtMost(50)
                (1..wholeKms).map { km ->
                    SplitKm(
                        kmIndex = km.toLong(),
                        paceSecPerKm = avgPace.roundToLong(),
                        elevationDeltaMeters = elevationMeters / wholeKms
                    )
                }
            } else emptyList()

            val profileName = (profileState.value as? UiState.Success)?.data?.displayName
                ?: currentUserName
            val profilePhoto = (profileState.value as? UiState.Success)?.data?.photoUrl
                ?: currentUserPhotoUrl

            val activity = WorkoutActivity(
                userId = currentUserId,
                athleteName = profileName,
                athletePhotoUrl = profilePhoto,
                title = title.trim().ifEmpty { sportType.verb },
                notes = notes.trim().takeIf { it.isNotEmpty() },
                sportType = sportType.name,
                visibility = visibility.name,
                distanceMeters = safeDistMeters,
                durationSeconds = safeDuration,
                movingSeconds = safeDuration,
                elevationGainMeters = elevationMeters.coerceIn(0.0, 20_000.0),
                calories = calories,
                avgPaceSecPerKm = avgPace,
                maxSpeedKmh = avgSpeedKmh.coerceIn(0.0, 150.0),
                routePoints = routePoints,
                splits = generatedSplits,
                startLat = routePoints.firstOrNull()?.lat ?: 0.0,
                startLng = routePoints.firstOrNull()?.lng ?: 0.0,
                effortScore = effort
            )

            repository.createActivity(activity)
                .onSuccess { newId ->
                    _statusMessage.value = "Workout logged"
                    onSaved(newId)
                }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Failed to log workout"
                }
        }
    }

    fun observeActivityDetail(activityId: String): Flow<UiState<WorkoutActivity?>> =
        repository.observeActivity(activityId)
            .toUiStateFlow("Failed to load workout")

    fun observeComments(
        activityId: String,
        visibility: ActivityVisibility
    ): Flow<List<ActivityComment>> =
        repository.observeComments(activityId, visibility, currentUserId)
            .catch { error ->
                val firestoreError = unwrapFirestoreError(error)
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing comments", firestoreError ?: error)
                emit(emptyList())
            }

    fun toggleKudo(activityId: String) {
        val currentlyKudoed = myKudoIds.value.contains(activityId)
        viewModelScope.launch {
            repository.toggleKudo(activityId, currentlyKudoed)
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not update kudos"
                }
        }
    }

    fun addComment(activity: WorkoutActivity, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val profileName = (profileState.value as? UiState.Success)?.data?.displayName
            ?: currentUserName
        val profilePhoto = (profileState.value as? UiState.Success)?.data?.photoUrl
            ?: currentUserPhotoUrl

        viewModelScope.launch {
            repository.addComment(activity, profileName, profilePhoto, trimmed)
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not post comment"
                }
        }
    }

    fun updateActivity(
        activityId: String,
        title: String,
        notes: String,
        visibility: ActivityVisibility,
        sportType: SportType
    ) {
        viewModelScope.launch {
            repository.updateActivity(activityId, title, notes, visibility, sportType)
                .onSuccess { _statusMessage.value = "Activity updated" }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not update activity"
                }
        }
    }

    fun deleteActivity(activityId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteActivity(activityId)
                .onSuccess {
                    _statusMessage.value = "Activity deleted"
                    onDeleted()
                }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not delete activity"
                }
        }
    }

    fun saveCustomRoute(
        name: String,
        sportType: SportType,
        visibility: ActivityVisibility,
        waypoints: List<RoutePoint>,
        distanceMeters: Double,
        elevationGainMeters: Double,
        onSaved: () -> Unit = {}
    ) {
        val profileName = (profileState.value as? UiState.Success)?.data?.displayName
            ?: currentUserName
        val route = SavedRoute(
            userId = currentUserId,
            creatorName = profileName,
            name = name.trim().ifEmpty { "${sportType.label} Route" },
            sportType = sportType.name,
            visibility = visibility.name,
            distanceMeters = distanceMeters,
            elevationGainMeters = elevationGainMeters,
            waypoints = waypoints
        )
        viewModelScope.launch {
            repository.saveRoute(route)
                .onSuccess {
                    _statusMessage.value = "Route saved to Explore"
                    onSaved()
                }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not save route"
                }
        }
    }

    fun deleteRoute(routeId: String) {
        viewModelScope.launch {
            repository.deleteRoute(routeId)
                .onSuccess { _statusMessage.value = "Route deleted" }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not delete route"
                }
        }
    }

    fun updateProfile(
        displayName: String,
        bio: String,
        city: String,
        primarySport: SportType,
        weeklyGoalKm: Double
    ) {
        viewModelScope.launch {
            repository.updateProfile(
                userId = currentUserId,
                displayName = displayName,
                bio = bio,
                city = city,
                primarySport = primarySport,
                weeklyGoalKm = weeklyGoalKm
            )
                .onSuccess { _statusMessage.value = "Profile updated" }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not update profile"
                }
        }
    }

    override fun onCleared() {
        warmupJob?.cancel()
        timerJob?.cancel()
        locationJob?.cancel()
        locationTracker.stopForegroundTracking()
        super.onCleared()
    }

    private fun <T> Flow<T>.toUiStateFlow(fallbackMessage: String): Flow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreError(error)
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, fallbackMessage, rootError)
                emit(UiState.Error(rootError.localizedMessage ?: fallbackMessage))
            }

    private fun <T> Flow<T>.toUiState(fallbackMessage: String): StateFlow<UiState<T>> =
        this.toUiStateFlow(fallbackMessage)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private companion object {
        const val TAG = "PaceLineVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val INITIAL_ACCEPTED_ACCURACY_METERS = 65f
        const val MAX_ACCEPTED_ACCURACY_METERS = 50f
        const val MAX_PLAUSIBLE_SPEED_MS = 45.0
        const val STALE_SPEED_DECAY_SECONDS = 4L
        const val NOTIFICATION_UPDATE_INTERVAL_SEC = 5L
    }
}
