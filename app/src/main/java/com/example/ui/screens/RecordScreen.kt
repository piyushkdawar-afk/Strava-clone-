package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.ActivityVisibility
import com.example.data.model.SportType
import com.example.ui.components.LiveTrackingMap
import com.example.ui.components.MetricCell
import com.example.ui.components.icon
import com.example.ui.theme.BlazeOrange
import com.example.ui.theme.MetricHeroStyle
import com.example.ui.theme.MetricLabelStyle
import com.example.ui.theme.SummitTeal
import com.example.ui.viewmodel.LiveRecordingState
import com.example.ui.viewmodel.RecordingStatus
import com.example.util.formatDistanceKm
import com.example.util.formatDuration
import com.example.util.formatElevation
import com.example.util.formatPace
import com.example.util.formatSpeedKmh

private fun requiredTrackingPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
    } else {
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordScreen(
    recordingState: LiveRecordingState,
    onSelectSport: (SportType) -> Unit,
    onFetchInitialLocation: () -> Unit,
    onSetPreWorkoutWarmup: (Boolean) -> Unit = {},
    onWebGeolocationUpdate: (Double, Double, Float) -> Unit = { _, _, _ -> },
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onDiscardRecording: () -> Unit,
    onFinishAndSave: (title: String, notes: String, visibility: ActivityVisibility) -> Unit,
    onLogManualWorkout: (
        title: String,
        notes: String,
        sport: SportType,
        visibility: ActivityVisibility,
        distanceKm: Double,
        durationMinutes: Long,
        elevationMeters: Double
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasFineLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasCoarseLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val hasLocationPermission = hasFineLocationPermission || hasCoarseLocationPermission
    val hasApproximateOnly = !hasFineLocationPermission && hasCoarseLocationPermission

    var permissionDeniedOnce by remember { mutableStateOf(false) }
    var startAfterPermissionGrant by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        hasFineLocationPermission = fineGranted
        hasCoarseLocationPermission = coarseGranted
        val anyGranted = fineGranted || coarseGranted
        if (anyGranted) {
            permissionDeniedOnce = false
            onFetchInitialLocation()
            if (startAfterPermissionGrant && recordingState.status == RecordingStatus.IDLE) {
                startAfterPermissionGrant = false
                onStartRecording()
            }
        } else {
            startAfterPermissionGrant = false
            permissionDeniedOnce = true
        }
    }

    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            onFetchInitialLocation()
        }
    }

    DisposableEffect(hasLocationPermission, recordingState.status) {
        val shouldWarm = hasLocationPermission && recordingState.status == RecordingStatus.IDLE
        onSetPreWorkoutWarmup(shouldWarm)
        onDispose {
            onSetPreWorkoutWarmup(false)
        }
    }

    var showFinishDialog by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = when (recordingState.status) {
                            RecordingStatus.IDLE -> "Record Activity"
                            RecordingStatus.RECORDING -> "Recording ${recordingState.sportType.label}"
                            RecordingStatus.PAUSED -> "Paused"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    val isStrongGps = hasFineLocationPermission &&
                        (recordingState.lastAccuracyMeters == null || recordingState.lastAccuracyMeters <= 28f)
                    val badgeColor = when {
                        !hasLocationPermission -> MaterialTheme.colorScheme.error
                        hasApproximateOnly || !isStrongGps -> BlazeOrange
                        else -> SummitTeal
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (!hasLocationPermission) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            badgeColor.copy(alpha = 0.16f)
                        },
                        modifier = Modifier.clickable(enabled = !hasFineLocationPermission) {
                            startAfterPermissionGrant = false
                            permissionLauncher.launch(requiredTrackingPermissions())
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GpsFixed,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = badgeColor
                            )
                            val gpsText = when {
                                !hasLocationPermission -> "GPS Off"
                                hasApproximateOnly -> "Precise GPS Off"
                                recordingState.lastAccuracyMeters != null ->
                                    "GPS ±${recordingState.lastAccuracyMeters.toInt()}m"
                                recordingState.isWarmingUpGps -> "Locking GPS…"
                                else -> "GPS Ready"
                            }
                            Text(
                                text = gpsText,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor
                            )
                        }
                    }
                }
            },
            actions = {
                if (recordingState.status == RecordingStatus.IDLE) {
                    TextButton(
                        onClick = { showManualDialog = true },
                        modifier = Modifier.testTag("record_manual_entry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.EditNote,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Manual")
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LiveTrackingMap(
                points = recordingState.routePoints,
                currentLatLng = recordingState.currentLatLng,
                accuracyMeters = recordingState.lastAccuracyMeters ?: 12f,
                hasLocationPermission = hasLocationPermission,
                accentColor = recordingState.sportType.accentColor,
                onWebGeolocationUpdate = onWebGeolocationUpdate,
                modifier = Modifier.fillMaxSize()
            )

            if ((permissionDeniedOnce && !hasLocationPermission) || hasApproximateOnly) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (hasApproximateOnly) {
                                "Precise location is off. Enable Precise GPS for accurate run distance."
                            } else {
                                "Location permission is required for GPS tracking."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                startAfterPermissionGrant = false
                                permissionLauncher.launch(requiredTrackingPermissions())
                            }
                        ) {
                            Text(if (hasApproximateOnly) "Precise" else "Enable")
                        }
                    }
                }
            }
        }

        // Telemetry Cockpit
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (recordingState.status == RecordingStatus.IDLE) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SportType.entries.forEach { sport ->
                            val selected = recordingState.sportType == sport
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectSport(sport) },
                                label = { Text(sport.label) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = sport.icon(),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("record_sport_${sport.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = sport.accentColor,
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White
                                )
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Text(
                    text = "ELAPSED TIME",
                    style = MetricLabelStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatDuration(recordingState.elapsedSeconds),
                    style = MetricHeroStyle,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCell(
                            label = "Distance",
                            value = formatDistanceKm(recordingState.distanceMeters),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Live Pace",
                            value = formatPace(recordingState.currentPaceSecPerKm),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCell(
                            label = "Avg Speed",
                            value = formatSpeedKmh(recordingState.avgSpeedKmh),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Elev Gain",
                            value = "+${formatElevation(recordingState.elevationGainMeters)}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                when (recordingState.status) {
                    RecordingStatus.IDLE -> {
                        Button(
                            onClick = {
                                if (hasFineLocationPermission) {
                                    onStartRecording()
                                } else {
                                    startAfterPermissionGrant = true
                                    permissionLauncher.launch(requiredTrackingPermissions())
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("start_recording_button"),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BlazeOrange,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "START ${recordingState.sportType.label.uppercase()}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    RecordingStatus.RECORDING -> {
                        Button(
                            onClick = onPauseRecording,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("pause_recording_button"),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "PAUSE",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    RecordingStatus.PAUSED -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onDiscardRecording,
                                modifier = Modifier
                                    .size(52.dp)
                                    .background(
                                        MaterialTheme.colorScheme.errorContainer,
                                        CircleShape
                                    )
                                    .testTag("discard_recording_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Discard workout",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            OutlinedButton(
                                onClick = onResumeRecording,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("resume_recording_button"),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Resume")
                            }
                            Button(
                                onClick = { showFinishDialog = true },
                                enabled = !recordingState.isSaving,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("finish_recording_button"),
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BlazeOrange,
                                    contentColor = Color.White
                                )
                            ) {
                                if (recordingState.isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Filled.Check, contentDescription = null)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Finish")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFinishDialog) {
        FinishRecordingDialog(
            sportType = recordingState.sportType,
            distanceMeters = recordingState.distanceMeters,
            durationSeconds = recordingState.elapsedSeconds,
            avgSpeedKmh = recordingState.avgSpeedKmh,
            onDismiss = { showFinishDialog = false },
            onSave = { title, notes, vis ->
                showFinishDialog = false
                onFinishAndSave(title, notes, vis)
            }
        )
    }

    if (showManualDialog) {
        ManualWorkoutDialog(
            initialSport = recordingState.sportType,
            onDismiss = { showManualDialog = false },
            onSave = { title, notes, sport, vis, distKm, mins, elev ->
                showManualDialog = false
                onLogManualWorkout(title, notes, sport, vis, distKm, mins, elev)
            }
        )
    }
}

@Composable
private fun FinishRecordingDialog(
    sportType: SportType,
    distanceMeters: Double,
    durationSeconds: Long,
    avgSpeedKmh: Double,
    onDismiss: () -> Unit,
    onSave: (String, String, ActivityVisibility) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var visibility by remember { mutableStateOf(ActivityVisibility.PUBLIC) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save ${sportType.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${formatDistanceKm(distanceMeters)} • ${formatDuration(durationSeconds)} • ${formatSpeedKmh(avgSpeedKmh)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100) },
                    label = { Text("Activity Title") },
                    placeholder = { Text(sportType.verb) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_recording_title_input")
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(500) },
                    label = { Text("How did it feel?") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActivityVisibility.entries.forEach { vis ->
                        FilterChip(
                            selected = visibility == vis,
                            onClick = { visibility = vis },
                            label = { Text(vis.label) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, notes, visibility) },
                modifier = Modifier.testTag("confirm_save_recording_button")
            ) {
                Text("Save Activity")
            }
        },
        dismissButton = {
            FilledTonalButton(onClick = onDismiss) {
                Text("Keep Editing")
            }
        }
    )
}
