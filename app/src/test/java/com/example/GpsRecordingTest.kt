package com.example

import android.content.Context
import android.location.Location
import androidx.test.core.app.ApplicationProvider
import com.example.data.firestore.PaceLineRepository
import com.example.location.LocationTracker
import com.example.ui.viewmodel.PaceLineViewModel
import com.example.ui.viewmodel.RecordingStatus
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GpsRecordingTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("paceline-test")
                    .setApplicationId("1:1234567890:android:abcdef")
                    .setApiKey("AIzaSyDummyKeyForUnitTestOnly123456")
                    .build()
            )
        }
    }

    @Test
    fun `jogging with moderate outdoor GPS accuracy records distance and live pace`() = runTest(
        UnconfinedTestDispatcher()
    ) {
        val fakeFlow = MutableSharedFlow<Location>(extraBufferCapacity = 16)
        var foregroundStarted = 0
        var foregroundPaused = 0
        var foregroundStopped = 0

        val fakeTracker = object : LocationTracker(context) {
            override fun hasFinePermission(): Boolean = true
            override fun hasAnyPermission(): Boolean = true
            override suspend fun getLastKnownLocation(): Location? = null
            override suspend fun getFreshLocation(timeoutMillis: Long): Location? =
                makeLocation(28.61390, 77.20900, accuracy = 18f, speedMs = 0f, timeMs = 1_000L)
            override fun locationUpdatesFlow(intervalMillis: Long): Flow<Location> = fakeFlow
            override fun startForegroundTracking(sportLabel: String, metricsText: String) {
                foregroundStarted++
            }
            override fun pauseForegroundTracking(sportLabel: String, metricsText: String) {
                foregroundPaused++
            }
            override fun updateForegroundNotification(
                sportLabel: String,
                metricsText: String,
                isPaused: Boolean
            ) = Unit
            override fun stopForegroundTracking() {
                foregroundStopped++
            }
        }

        val viewModel = PaceLineViewModel(
            repository = PaceLineRepository(FirebaseFirestore.getInstance()),
            locationTracker = fakeTracker,
            currentUserId = "athlete-1",
            currentUserName = "Runner",
            currentUserPhotoUrl = null
        )

        viewModel.fetchInitialLocation()
        advanceUntilIdle()
        assertTrue("Pre-workout warm-up should populate currentLatLng", viewModel.recordingState.value.currentLatLng != null)

        viewModel.startRecording()
        assertEquals(RecordingStatus.RECORDING, viewModel.recordingState.value.status)
        assertEquals(1, foregroundStarted)

        // Emit jogging fixes with 38m outdoor accuracy (previously dropped by the strict 30m filter)
        fakeFlow.tryEmit(makeLocation(28.61390, 77.20900, accuracy = 38f, speedMs = 2.8f, timeMs = 2_000L))
        fakeFlow.tryEmit(makeLocation(28.61405, 77.20900, accuracy = 36f, speedMs = 3.0f, timeMs = 8_000L))
        fakeFlow.tryEmit(makeLocation(28.61420, 77.20900, accuracy = 32f, speedMs = 3.1f, timeMs = 14_000L))

        val activeState = viewModel.recordingState.value
        assertTrue(
            "Expected jogging distance > 25m even at 32-38m GPS accuracy, got ${activeState.distanceMeters}",
            activeState.distanceMeters > 25.0
        )
        assertTrue("Expected live pace > 0, got ${activeState.currentPaceSecPerKm}", activeState.currentPaceSecPerKm > 0.0)
        assertTrue("Expected >= 3 route points, got ${activeState.routePoints.size}", activeState.routePoints.size >= 3)

        viewModel.pauseRecording()
        assertEquals(RecordingStatus.PAUSED, viewModel.recordingState.value.status)
        assertEquals(1, foregroundPaused)

        viewModel.discardRecording()
        assertEquals(RecordingStatus.IDLE, viewModel.recordingState.value.status)
        assertEquals(1, foregroundStopped)
    }

    private fun makeLocation(
        lat: Double,
        lng: Double,
        accuracy: Float,
        speedMs: Float,
        timeMs: Long
    ): Location = Location("gps").apply {
        latitude = lat
        longitude = lng
        this.accuracy = accuracy
        this.speed = speedMs
        this.time = timeMs
        this.elapsedRealtimeNanos = timeMs * 1_000_000L
    }
}
