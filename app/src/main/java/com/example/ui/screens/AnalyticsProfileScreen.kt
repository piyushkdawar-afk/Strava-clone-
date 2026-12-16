package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.auth.signOut
import com.example.data.model.AthleteProfile
import com.example.data.model.SavedRoute
import com.example.data.model.SportType
import com.example.data.model.UiState
import com.example.data.model.WorkoutActivity
import com.example.ui.components.AthleteAvatar
import com.example.ui.components.DailyVolumeBar
import com.example.ui.components.MetricCell
import com.example.ui.components.WeeklyDistanceBarChart
import com.example.ui.components.icon
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PaceAmber
import com.example.util.formatDistanceKm
import com.example.util.formatDistanceShort
import com.example.util.formatElevation
import com.example.util.formatPace
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsProfileScreen(
    profileState: UiState<AthleteProfile?>,
    myActivitiesState: UiState<List<WorkoutActivity>>,
    routesState: UiState<List<SavedRoute>>,
    currentUserId: String,
    fallbackDisplayName: String,
    fallbackPhotoUrl: String?,
    onUpdateProfile: (
        displayName: String,
        bio: String,
        city: String,
        primarySport: SportType,
        weeklyGoalKm: Double
    ) -> Unit,
    onDeleteRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var showEditProfile by remember { mutableStateOf(false) }

    val profile = (profileState as? UiState.Success)?.data
    val myActivities = (myActivitiesState as? UiState.Success)?.data.orEmpty()
    val myRoutes = (routesState as? UiState.Success)?.data.orEmpty()
        .filter { it.userId == currentUserId }

    val weeklyBars = remember(myActivities) {
        buildWeeklyVolumeBars(myActivities)
    }

    val totalDistance = myActivities.sumOf { it.distanceMeters }
    val totalElevation = myActivities.sumOf { it.elevationGainMeters }
    val longestActivity = myActivities.maxByOrNull { it.distanceMeters }
    val highestClimb = myActivities.maxByOrNull { it.elevationGainMeters }
    val fastestPace = myActivities.filter { it.avgPaceSecPerKm > 10.0 && it.distanceMeters >= 500.0 }
        .minByOrNull { it.avgPaceSecPerKm }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "You & Analytics",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            actions = {
                IconButton(
                    onClick = { showEditProfile = true },
                    modifier = Modifier.testTag("edit_profile_button")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit profile")
                }
                IconButton(
                    onClick = { signOut(credentialManager, scope) },
                    modifier = Modifier.testTag("sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = "Sign out"
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "athlete_header") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AthleteAvatar(
                            name = profile?.displayName ?: fallbackDisplayName,
                            photoUrl = profile?.photoUrl ?: fallbackPhotoUrl,
                            size = 64.dp
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile?.displayName ?: fallbackDisplayName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            val subtitle = listOfNotNull(
                                profile?.sportEnum()?.label,
                                profile?.city?.takeIf { it.isNotBlank() }
                            ).joinToString(" • ")
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (!profile?.bio.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = profile?.bio.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item(key = "weekly_chart") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "WEEKLY VOLUME",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${formatDistanceShort(weeklyBars.sumOf { it.distanceKm } * 1000.0)} this week",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "Goal ${profile?.weeklyGoalKm?.toInt() ?: 25} km",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        WeeklyDistanceBarChart(days = weeklyBars)
                    }
                }
            }

            item(key = "lifetime_totals") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "ALL-TIME TOTALS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            MetricCell(
                                label = "Activities",
                                value = "${myActivities.size}",
                                modifier = Modifier.weight(0.8f)
                            )
                            MetricCell(
                                label = "Distance",
                                value = formatDistanceShort(totalDistance),
                                modifier = Modifier.weight(1f)
                            )
                            MetricCell(
                                label = "Elev Gain",
                                value = "+${formatElevation(totalElevation)}",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item(key = "personal_records") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.EmojiEvents,
                                contentDescription = null,
                                tint = PaceAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "PERSONAL RECORDS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        RecordRow(
                            label = "Longest Distance",
                            value = longestActivity?.let { formatDistanceKm(it.distanceMeters) } ?: "--"
                        )
                        RecordRow(
                            label = "Biggest Climb",
                            value = highestClimb?.let { "+${formatElevation(it.elevationGainMeters)}" } ?: "--"
                        )
                        RecordRow(
                            label = "Fastest Avg Pace",
                            value = fastestPace?.let { formatPace(it.avgPaceSecPerKm) } ?: "--:-- /km"
                        )
                    }
                }
            }

            if (myRoutes.isNotEmpty()) {
                item(key = "saved_routes_header") {
                    Text(
                        text = "YOUR SAVED ROUTES (${myRoutes.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(myRoutes, key = { "my_route_${it.id}" }) { route ->
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = route.sportEnum().icon(),
                                contentDescription = route.sportEnum().label,
                                tint = route.sportEnum().accentColor
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = route.name,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = formatDistanceKm(route.distanceMeters),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onDeleteRoute(route.id) },
                                modifier = Modifier.testTag("delete_route_${route.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete route"
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditProfile) {
        EditProfileDialog(
            initialName = profile?.displayName ?: fallbackDisplayName,
            initialBio = profile?.bio.orEmpty(),
            initialCity = profile?.city.orEmpty(),
            initialSport = profile?.sportEnum() ?: SportType.RUN,
            initialGoalKm = profile?.weeklyGoalKm ?: 25.0,
            onDismiss = { showEditProfile = false },
            onSave = { name, bio, city, sport, goal ->
                showEditProfile = false
                onUpdateProfile(name, bio, city, sport, goal)
            }
        )
    }
}

@Composable
private fun RecordRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun buildWeeklyVolumeBars(activities: List<WorkoutActivity>): List<DailyVolumeBar> {
    val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val dayTotals = DoubleArray(7)
    val now = Calendar.getInstance()
    val todayDayOfWeek = when (now.get(Calendar.DAY_OF_WEEK)) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        else -> 6
    }

    val weekStart = Calendar.getInstance().apply {
        firstDayOfWeek = Calendar.MONDAY
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.time

    activities.forEach { act ->
        val date = act.createdAt?.toDate() ?: return@forEach
        if (date >= weekStart) {
            val c = Calendar.getInstance().apply { time = date }
            val idx = when (c.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 0
                Calendar.TUESDAY -> 1
                Calendar.WEDNESDAY -> 2
                Calendar.THURSDAY -> 3
                Calendar.FRIDAY -> 4
                Calendar.SATURDAY -> 5
                else -> 6
            }
            dayTotals[idx] += act.distanceMeters / 1000.0
        }
    }

    return labels.mapIndexed { idx, label ->
        DailyVolumeBar(
            dayLabel = label,
            distanceKm = dayTotals[idx],
            isToday = idx == todayDayOfWeek
        )
    }
}

@Composable
private fun EditProfileDialog(
    initialName: String,
    initialBio: String,
    initialCity: String,
    initialSport: SportType,
    initialGoalKm: Double,
    onDismiss: () -> Unit,
    onSave: (String, String, String, SportType, Double) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var bio by remember { mutableStateOf(initialBio) }
    var city by remember { mutableStateOf(initialCity) }
    var sport by remember { mutableStateOf(initialSport) }
    var goalText by remember { mutableStateOf(initialGoalKm.toInt().toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Athlete Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = city,
                    onValueChange = { city = it.take(60) },
                    label = { Text("City / Trailhead") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it.take(200) },
                    label = { Text("Bio") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = goalText,
                    onValueChange = { goalText = it },
                    label = { Text("Weekly Goal (km)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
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
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val goal = goalText.toDoubleOrNull()?.coerceIn(1.0, 1000.0) ?: 25.0
                    onSave(name, bio, city, sport, goal)
                }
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
