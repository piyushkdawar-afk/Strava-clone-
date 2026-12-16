package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.ActivityVisibility
import com.example.data.model.AthleteProfile
import com.example.data.model.SportType
import com.example.data.model.UiState
import com.example.data.model.WorkoutActivity
import com.example.ui.components.EmptyActivitiesCard
import com.example.ui.components.SportFilterBar
import com.example.ui.components.WorkoutFeedCard
import com.example.ui.theme.MonoFontFamily
import com.example.util.formatDistanceShort
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    feedState: UiState<List<WorkoutActivity>>,
    myActivitiesState: UiState<List<WorkoutActivity>>,
    profileState: UiState<AthleteProfile?>,
    myKudoIds: Set<String>,
    onToggleKudo: (String) -> Unit,
    onOpenActivity: (String) -> Unit,
    onStartRecord: () -> Unit,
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
    var selectedScope by remember { mutableStateOf(0) } // 0 = Club Feed, 1 = You
    var selectedSport by remember { mutableStateOf<SportType?>(null) }
    var showManualDialog by remember { mutableStateOf(false) }

    val activeSource = if (selectedScope == 0) feedState else myActivitiesState
    val profile = (profileState as? UiState.Success)?.data
    val myActivities = (myActivitiesState as? UiState.Success)?.data.orEmpty()

    val weeklyDistanceMeters = remember(myActivities) {
        val cal = Calendar.getInstance().apply {
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val weekStart = cal.time
        myActivities.filter { (it.createdAt?.toDate() ?: weekStart) >= weekStart }
            .sumOf { it.distanceMeters }
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "PaceLine",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            actions = {
                IconButton(
                    onClick = { showManualDialog = true },
                    modifier = Modifier.testTag("log_manual_workout_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Log manual workout"
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                listOf("Club Feed", "Your Activities").forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = selectedScope == index,
                        onClick = { selectedScope = index },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = 2),
                        modifier = Modifier.testTag(
                            if (index == 0) "feed_scope_club" else "feed_scope_mine"
                        )
                    ) {
                        Text(label)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            SportFilterBar(
                selectedSport = selectedSport,
                onSelectSport = { selectedSport = it },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))

            when (activeSource) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is UiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = activeSource.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                is UiState.Success -> {
                    val filtered = remember(activeSource.data, selectedSport) {
                        if (selectedSport == null) activeSource.data
                        else activeSource.data.filter { it.sportEnum() == selectedSport }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 6.dp,
                            bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item(key = "weekly_goal_banner") {
                            WeeklyGoalStrip(
                                weeklyDistanceMeters = weeklyDistanceMeters,
                                weeklyGoalKm = profile?.weeklyGoalKm ?: 25.0
                            )
                        }

                        if (filtered.isEmpty()) {
                            item(key = "empty_feed") {
                                EmptyActivitiesCard(
                                    title = "Ready for your first stride",
                                    subtitle = "Start a live GPS workout or tap + above to log a run, ride, or hike.",
                                    primaryActionLabel = "Record GPS Activity",
                                    onPrimaryAction = onStartRecord
                                )
                            }
                        } else {
                            items(
                                items = filtered,
                                key = { it.id }
                            ) { activity ->
                                WorkoutFeedCard(
                                    activity = activity,
                                    hasKudoed = myKudoIds.contains(activity.id),
                                    onToggleKudo = { onToggleKudo(activity.id) },
                                    onOpenDetail = { onOpenActivity(activity.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        ManualWorkoutDialog(
            onDismiss = { showManualDialog = false },
            onSave = { title, notes, sport, vis, distKm, mins, elev ->
                showManualDialog = false
                onLogManualWorkout(title, notes, sport, vis, distKm, mins, elev)
            }
        )
    }
}

@Composable
private fun WeeklyGoalStrip(
    weeklyDistanceMeters: Double,
    weeklyGoalKm: Double
) {
    val goalMeters = (weeklyGoalKm * 1000.0).coerceAtLeast(1000.0)
    val progress = (weeklyDistanceMeters / goalMeters).toFloat().coerceIn(0f, 1f)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "THIS WEEK",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${formatDistanceShort(weeklyDistanceMeters)} / ${formatDistanceShort(goalMeters)}",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
fun ManualWorkoutDialog(
    initialDistanceKm: String = "5.0",
    initialTitle: String = "",
    initialSport: SportType = SportType.RUN,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        notes: String,
        sport: SportType,
        visibility: ActivityVisibility,
        distanceKm: Double,
        durationMinutes: Long,
        elevationMeters: Double
    ) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var notes by remember { mutableStateOf("") }
    var sport by remember { mutableStateOf(initialSport) }
    var visibility by remember { mutableStateOf(ActivityVisibility.PUBLIC) }
    var distanceText by remember { mutableStateOf(initialDistanceKm) }
    var durationText by remember { mutableStateOf("28") }
    var elevationText by remember { mutableStateOf("45") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Workout") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100) },
                    label = { Text("Title") },
                    placeholder = { Text(sport.verb) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_workout_title_input")
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SportType.entries.forEach { option ->
                        FilterChip(
                            selected = sport == option,
                            onClick = { sport = option },
                            label = { Text(option.label) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = distanceText,
                        onValueChange = { distanceText = it },
                        label = { Text("Dist (km)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_workout_distance_input")
                    )
                    OutlinedTextField(
                        value = durationText,
                        onValueChange = { durationText = it },
                        label = { Text("Time (min)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_workout_duration_input")
                    )
                }
                OutlinedTextField(
                    value = elevationText,
                    onValueChange = { elevationText = it },
                    label = { Text("Elevation Gain (m)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(500) },
                    label = { Text("Notes (optional)") },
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
                onClick = {
                    val dist = distanceText.toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: 0.0
                    val mins = durationText.toLongOrNull()?.coerceIn(1L, 2880L) ?: 30L
                    val elev = elevationText.toDoubleOrNull()?.coerceIn(0.0, 20000.0) ?: 0.0
                    onSave(title, notes, sport, visibility, dist, mins, elev)
                },
                modifier = Modifier.testTag("manual_workout_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
