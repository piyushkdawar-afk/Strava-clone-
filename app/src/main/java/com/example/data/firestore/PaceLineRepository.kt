package com.example.data.firestore

import android.content.Context
import com.example.R
import com.example.data.model.ActivityComment
import com.example.data.model.ActivityVisibility
import com.example.data.model.AthleteProfile
import com.example.data.model.SavedRoute
import com.example.data.model.SportType
import com.example.data.model.WorkoutActivity
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class PaceLineRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    suspend fun ensureProfileExists(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid) { "Signed-in user changed; refusing cross-user write." }
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val initialProfile = AthleteProfile(
                    userId = uid,
                    displayName = user.displayName?.trim()?.take(60)?.ifEmpty { "PaceLine Athlete" }
                        ?: "PaceLine Athlete",
                    photoUrl = user.photoUrl?.toString()?.take(500),
                    primarySport = SportType.RUN.name,
                    weeklyGoalKm = 25.0
                )
                docRef.set(initialProfile.toCreateMap()).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeProfile(userId: String): Flow<AthleteProfile?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        AthleteProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    suspend fun updateProfile(
        userId: String,
        displayName: String,
        bio: String,
        city: String,
        primarySport: SportType,
        weeklyGoalKm: Double
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            val cleanName = displayName.trim().take(60).ifEmpty { "Athlete" }
            val updates = mutableMapOf<String, Any>(
                "displayName" to cleanName,
                "primarySport" to primarySport.name,
                "weeklyGoalKm" to weeklyGoalKm.coerceIn(1.0, 1000.0),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (bio.isNotBlank()) updates["bio"] = bio.trim().take(200)
            else updates["bio"] = FieldValue.delete()
            if (city.isNotBlank()) updates["city"] = city.trim().take(60)
            else updates["city"] = FieldValue.delete()

            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observePublicFeed(userId: String): Flow<List<WorkoutActivity>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val publicFlow = db.collection("activities")
            .whereEqualTo("visibility", ActivityVisibility.PUBLIC.name)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    WorkoutActivity::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                logStreamErrorIfActive(error, OperationType.LIST, "activities", userId)
                throw error
            }

        val mineFlow = db.collection("activities")
            .whereEqualTo("userId", userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    WorkoutActivity::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                logStreamErrorIfActive(error, OperationType.LIST, "activities", userId)
                throw error
            }

        emitAll(
            combine(publicFlow, mineFlow) { publicList, myList ->
                (publicList + myList)
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            }
        )
    }

    fun observeMyActivities(userId: String): Flow<List<WorkoutActivity>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "activities"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WorkoutActivity::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeActivity(activityId: String): Flow<WorkoutActivity?> = flow {
        require(activityId.isNotBlank()) { "Activity ID must not be blank" }
        val uid = requireUserId()
        val path = "activities/$activityId"
        emitAll(
            db.collection("activities").document(activityId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        WorkoutActivity::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    fun observeMyKudoIds(userId: String): Flow<Set<String>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/kudos"
        emitAll(
            db.collection("users").document(userId).collection("kudos")
                .snapshots()
                .map { snapshot -> snapshot.documents.mapTo(HashSet()) { it.id } }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun createActivity(activity: WorkoutActivity): Result<String> {
        var docPath = "activities"
        return try {
            val uid = requireUserId()
            val activityRef = db.collection("activities").document()
            docPath = activityRef.path
            val userRef = db.collection("users").document(uid)

            val payload = activity.copy(userId = uid).toCreateMap()
            val distance = (payload["distanceMeters"] as? Double) ?: 0.0
            val elevation = (payload["elevationGainMeters"] as? Double) ?: 0.0

            val userSnapshot = userRef.get().await()
            val batch = db.batch()
            batch.set(activityRef, payload)
            if (userSnapshot.exists()) {
                batch.update(
                    userRef,
                    mapOf(
                        "totalDistanceMeters" to FieldValue.increment(distance),
                        "totalActivities" to FieldValue.increment(1L),
                        "totalElevationGainMeters" to FieldValue.increment(elevation),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(activityRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateActivity(
        activityId: String,
        title: String,
        notes: String,
        visibility: ActivityVisibility,
        sportType: SportType
    ): Result<Unit> {
        val docPath = "activities/$activityId"
        return try {
            requireUserId()
            require(activityId.isNotBlank()) { "Activity ID must not be blank" }
            val cleanTitle = title.trim().take(100).ifEmpty { sportType.verb }
            val updates = mutableMapOf<String, Any>(
                "title" to cleanTitle,
                "visibility" to visibility.name,
                "sportType" to sportType.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (notes.isNotBlank()) {
                updates["notes"] = notes.trim().take(500)
            } else {
                updates["notes"] = FieldValue.delete()
            }
            db.document(docPath).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteActivity(activityId: String): Result<Unit> {
        val docPath = "activities/$activityId"
        return try {
            requireUserId()
            require(activityId.isNotBlank()) { "Activity ID must not be blank" }
            db.document(docPath).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleKudo(activityId: String, currentlyKudoed: Boolean): Result<Unit> {
        val docPath = "activities/$activityId"
        return try {
            val uid = requireUserId()
            require(activityId.isNotBlank()) { "Activity ID must not be blank" }
            val activityRef = db.collection("activities").document(activityId)
            val kudoRef = db.collection("users").document(uid).collection("kudos").document(activityId)

            val batch = db.batch()
            if (currentlyKudoed) {
                batch.delete(kudoRef)
                batch.update(
                    activityRef,
                    mapOf(
                        "kudosCount" to FieldValue.increment(-1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    kudoRef,
                    mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    activityRef,
                    mapOf(
                        "kudosCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeComments(
        activityId: String,
        activityVisibility: ActivityVisibility,
        currentUserId: String
    ): Flow<List<ActivityComment>> = flow {
        require(activityId.isNotBlank()) { "Activity ID must not be blank" }
        val path = "activities/$activityId/comments"
        val baseCollection = db.collection("activities").document(activityId).collection("comments")
        val query = if (activityVisibility == ActivityVisibility.PUBLIC) {
            baseCollection.whereEqualTo("activityVisibility", ActivityVisibility.PUBLIC.name)
        } else {
            baseCollection.whereEqualTo("activityOwnerId", currentUserId)
        }

        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ActivityComment::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, currentUserId)
                    throw error
                }
        )
    }

    suspend fun addComment(
        activity: WorkoutActivity,
        authorName: String,
        authorPhotoUrl: String?,
        text: String
    ): Result<Unit> {
        val docPath = "activities/${activity.id}/comments"
        return try {
            val uid = requireUserId()
            val cleanText = text.trim().take(300)
            require(cleanText.isNotEmpty()) { "Comment cannot be empty" }
            require(activity.id.isNotBlank()) { "Activity ID must not be blank" }

            val activityRef = db.collection("activities").document(activity.id)
            val commentRef = activityRef.collection("comments").document()

            @Suppress("UNCHECKED_CAST")
            val commentPayload = mapOf(
                "activityId" to activity.id,
                "activityOwnerId" to activity.userId,
                "activityVisibility" to activity.visibilityEnum().name,
                "authorId" to uid,
                "authorName" to authorName.trim().take(60).ifEmpty { "Athlete" },
                "authorPhotoUrl" to authorPhotoUrl?.take(500)?.takeIf { it.isNotBlank() },
                "text" to cleanText,
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            val batch = db.batch()
            batch.set(commentRef, commentPayload)
            batch.update(
                activityRef,
                mapOf(
                    "commentCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    fun observeRoutes(userId: String): Flow<List<SavedRoute>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val publicRoutes = db.collection("routes")
            .whereEqualTo("visibility", ActivityVisibility.PUBLIC.name)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    SavedRoute::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                logStreamErrorIfActive(error, OperationType.LIST, "routes", userId)
                throw error
            }

        val myRoutes = db.collection("routes")
            .whereEqualTo("userId", userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    SavedRoute::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                logStreamErrorIfActive(error, OperationType.LIST, "routes", userId)
                throw error
            }

        emitAll(
            combine(publicRoutes, myRoutes) { pubList, ownList ->
                (pubList + ownList)
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            }
        )
    }

    suspend fun saveRoute(route: SavedRoute): Result<String> {
        var docPath = "routes"
        return try {
            val uid = requireUserId()
            require(route.waypoints.size >= 2) { "Route requires at least 2 waypoints" }
            val ref = db.collection("routes").document()
            docPath = ref.path
            ref.set(route.copy(userId = uid).toCreateMap()).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteRoute(routeId: String): Result<Unit> {
        val docPath = "routes/$routeId"
        return try {
            requireUserId()
            require(routeId.isNotBlank()) { "Route ID must not be blank" }
            db.document(docPath).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        opType: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, opType, path)
        }
    }
}
