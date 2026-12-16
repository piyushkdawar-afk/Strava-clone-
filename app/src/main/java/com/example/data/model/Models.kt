package com.example.data.model

import androidx.annotation.Keep
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.BlazeOrange
import com.example.ui.theme.HikeEmerald
import com.example.ui.theme.RideBlue
import com.example.ui.theme.WalkViolet
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class SportType(
    val label: String,
    val verb: String,
    val metValue: Double,
    val accentColor: Color
) {
    RUN("Run", "Morning Run", 9.8, BlazeOrange),
    RIDE("Cycle", "Cycling Ride", 7.5, RideBlue),
    HIKE("Hike", "Trail Hike", 6.0, HikeEmerald),
    WALK("Walk", "Active Walk", 3.8, WalkViolet);

    companion object {
        fun fromRaw(raw: String?): SportType =
            entries.firstOrNull { it.name == raw } ?: RUN
    }
}

enum class ActivityVisibility(val label: String) {
    PUBLIC("Everyone"),
    PRIVATE("Only You");

    companion object {
        fun fromRaw(raw: String?): ActivityVisibility =
            entries.firstOrNull { it.name == raw } ?: PUBLIC
    }
}

@Keep
@IgnoreExtraProperties
data class RoutePoint(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val alt: Double = 0.0,
    val elapsedSec: Long = 0L
) {
    fun toMap(): Map<String, Any> = mapOf(
        "lat" to lat,
        "lng" to lng,
        "alt" to alt,
        "elapsedSec" to elapsedSec
    )
}

@Keep
@IgnoreExtraProperties
data class SplitKm(
    val kmIndex: Long = 0L,
    val paceSecPerKm: Long = 0L,
    val elevationDeltaMeters: Double = 0.0
) {
    fun toMap(): Map<String, Any> = mapOf(
        "kmIndex" to kmIndex,
        "paceSecPerKm" to paceSecPerKm,
        "elevationDeltaMeters" to elevationDeltaMeters
    )
}

@Keep
@IgnoreExtraProperties
data class AthleteProfile(
    val userId: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val bio: String? = null,
    val city: String? = null,
    val primarySport: String = SportType.RUN.name,
    val weeklyGoalKm: Double = 25.0,
    val totalDistanceMeters: Double = 0.0,
    val totalActivities: Long = 0L,
    val totalElevationGainMeters: Double = 0.0,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun sportEnum(): SportType = SportType.fromRaw(primarySport)

    @Suppress("UNCHECKED_CAST")
    fun toCreateMap(): Map<String, Any> = mapOf(
        "userId" to userId,
        "displayName" to displayName.trim().take(60).ifEmpty { "Athlete" },
        "photoUrl" to photoUrl?.take(500)?.takeIf { it.isNotBlank() },
        "bio" to bio?.trim()?.take(200)?.takeIf { it.isNotBlank() },
        "city" to city?.trim()?.take(60)?.takeIf { it.isNotBlank() },
        "primarySport" to SportType.fromRaw(primarySport).name,
        "weeklyGoalKm" to weeklyGoalKm.coerceIn(1.0, 1000.0),
        "totalDistanceMeters" to totalDistanceMeters.coerceAtLeast(0.0),
        "totalActivities" to totalActivities.coerceAtLeast(0L),
        "totalElevationGainMeters" to totalElevationGainMeters.coerceAtLeast(0.0),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    ).filterValues { it != null } as Map<String, Any>
}

@Keep
@IgnoreExtraProperties
data class WorkoutActivity(
    @DocumentId val id: String = "",
    val userId: String = "",
    val athleteName: String = "",
    val athletePhotoUrl: String? = null,
    val title: String = "",
    val notes: String? = null,
    val sportType: String = SportType.RUN.name,
    val visibility: String = ActivityVisibility.PUBLIC.name,
    val distanceMeters: Double = 0.0,
    val durationSeconds: Long = 0L,
    val movingSeconds: Long = 0L,
    val elevationGainMeters: Double = 0.0,
    val calories: Long = 0L,
    val avgPaceSecPerKm: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val kudosCount: Long = 0L,
    val commentCount: Long = 0L,
    val routePoints: List<RoutePoint> = emptyList(),
    val splits: List<SplitKm> = emptyList(),
    val startLat: Double = 0.0,
    val startLng: Double = 0.0,
    val effortScore: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun sportEnum(): SportType = SportType.fromRaw(sportType)
    fun visibilityEnum(): ActivityVisibility = ActivityVisibility.fromRaw(visibility)

    @Suppress("UNCHECKED_CAST")
    fun toCreateMap(): Map<String, Any> {
        val boundedPoints = downsamplePoints(routePoints, 500).map { it.toMap() }
        val boundedSplits = splits.take(100).map { it.toMap() }
        val firstPoint = routePoints.firstOrNull()
        val safeLat = (firstPoint?.lat ?: startLat).coerceIn(-90.0, 90.0)
        val safeLng = (firstPoint?.lng ?: startLng).coerceIn(-180.0, 180.0)

        return mapOf(
            "userId" to userId,
            "athleteName" to athleteName.trim().take(60).ifEmpty { "Athlete" },
            "athletePhotoUrl" to athletePhotoUrl?.take(500)?.takeIf { it.isNotBlank() },
            "title" to title.trim().take(100).ifEmpty { sportEnum().verb },
            "notes" to notes?.trim()?.take(500)?.takeIf { it.isNotBlank() },
            "sportType" to sportEnum().name,
            "visibility" to visibilityEnum().name,
            "distanceMeters" to distanceMeters.coerceIn(0.0, 500_000.0),
            "durationSeconds" to durationSeconds.coerceIn(1L, 172_800L),
            "movingSeconds" to movingSeconds.coerceIn(0L, 172_800L),
            "elevationGainMeters" to elevationGainMeters.coerceIn(0.0, 20_000.0),
            "calories" to calories.coerceIn(0L, 20_000L),
            "avgPaceSecPerKm" to avgPaceSecPerKm.coerceIn(0.0, 3600.0),
            "maxSpeedKmh" to maxSpeedKmh.coerceIn(0.0, 150.0),
            "kudosCount" to 0L,
            "commentCount" to 0L,
            "routePoints" to boundedPoints,
            "splits" to boundedSplits,
            "startLat" to safeLat,
            "startLng" to safeLng,
            "effortScore" to effortScore.coerceIn(0L, 1000L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class ActivityComment(
    @DocumentId val id: String = "",
    val activityId: String = "",
    val activityOwnerId: String = "",
    val activityVisibility: String = ActivityVisibility.PUBLIC.name,
    val authorId: String = "",
    val authorName: String = "",
    val authorPhotoUrl: String? = null,
    val text: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SavedRoute(
    @DocumentId val id: String = "",
    val userId: String = "",
    val creatorName: String = "",
    val name: String = "",
    val sportType: String = SportType.RUN.name,
    val visibility: String = ActivityVisibility.PUBLIC.name,
    val distanceMeters: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val waypoints: List<RoutePoint> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun sportEnum(): SportType = SportType.fromRaw(sportType)
    fun visibilityEnum(): ActivityVisibility = ActivityVisibility.fromRaw(visibility)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "userId" to userId,
        "creatorName" to creatorName.trim().take(60).ifEmpty { "Athlete" },
        "name" to name.trim().take(80).ifEmpty { "Custom Route" },
        "sportType" to sportEnum().name,
        "visibility" to visibilityEnum().name,
        "distanceMeters" to distanceMeters.coerceIn(0.0, 500_000.0),
        "elevationGainMeters" to elevationGainMeters.coerceIn(0.0, 20_000.0),
        "waypoints" to downsamplePoints(waypoints, 200).map { it.toMap() },
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class KudoRecord(
    @DocumentId val activityId: String = "",
    val userId: String = "",
    val createdAt: Timestamp? = null
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

fun downsamplePoints(points: List<RoutePoint>, maxCount: Int): List<RoutePoint> {
    if (points.size <= maxCount) return points
    val result = ArrayList<RoutePoint>(maxCount)
    val step = (points.size - 1).toDouble() / (maxCount - 1).toDouble()
    for (i in 0 until maxCount - 1) {
        val index = (i * step).toInt().coerceIn(0, points.lastIndex)
        result.add(points[index])
    }
    result.add(points.last())
    return result
}
