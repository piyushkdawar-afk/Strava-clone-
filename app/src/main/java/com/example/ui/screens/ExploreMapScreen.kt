package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.ActivityVisibility
import com.example.data.model.RoutePoint
import com.example.data.model.SavedRoute
import com.example.data.model.SportType
import com.example.data.model.UiState
import com.example.data.model.WorkoutActivity
import com.example.location.haversineDistanceMeters
import com.example.ui.components.ExploreAndRouteMap
import com.example.ui.components.SportFilterBar
import com.example.ui.components.icon
import com.example.ui.theme.MonoFontFamily
import com.example.util.formatDistanceKm
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreMapScreen(
    routesState: UiState<List<SavedRoute>>,
    feedState: UiState<List<WorkoutActivity>>,
    currentLatLng: Pair<Double, Double>?,
    onFetchLocation: () -> Unit,
    onWebGeolocationUpdate: (Double, Double, Float) -> Unit = { _, _, _ -> },
    onSaveRoute: (
        name: String,
        sportType: SportType,
        visibility: ActivityVisibility,
        waypoints: List<RoutePoint>,
        distanceMeters: Double,
        elevationGainMeters: Double
    ) -> Unit,
    onLogWorkoutFromRoute: (
        title: String,
        notes: String,
        sportType: SportType,
        visibility: ActivityVisibility,
        distanceKm: Double,
        durationMinutes: Long,
        elevationMeters: Double,
        points: List<RoutePoint>
    ) -> Unit,
    onOpenActivity: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = granted
        if (granted) onFetchLocation()
    }

    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            onFetchLocation()
        }
    }

    var isDrawingMode by remember { mutableStateOf(false) }
    var selectedSport by remember { mutableStateOf<SportType?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var focusCenter by remember { mutableStateOf<Pair<Double, Double>?>(currentLatLng) }
    var draftWaypoints by remember { mutableStateOf<List<RoutePoint>>(emptyList()) }
    var showSaveRouteDialog by remember { mutableStateOf(false) }
    var showLogRouteWorkoutDialog by remember { mutableStateOf(false) }

    LaunchedEffect(currentLatLng) {
        if (focusCenter == null && currentLatLng != null) {
            focusCenter = currentLatLng
        }
    }

    val savedRoutes = (routesState as? UiState.Success)?.data.orEmpty()
    val gpsActivities = (feedState as? UiState.Success)?.data.orEmpty()
        .filter { it.routePoints.size >= 2 }

    val filteredRoutes = remember(savedRoutes, selectedSport) {
        if (selectedSport == null) savedRoutes
        else savedRoutes.filter { it.sportEnum() == selectedSport }
    }
    val filteredActivities = remember(gpsActivities, selectedSport) {
        if (selectedSport == null) gpsActivities
        else gpsActivities.filter { it.sportEnum() == selectedSport }
    }

    val polylines = remember(filteredRoutes, filteredActivities) {
        filteredRoutes.map { "route:${it.id}" to it.waypoints } +
            filteredActivities.map { "act:${it.id}" to it.routePoints }
    }

    val draftDistanceMeters = remember(draftWaypoints) {
        if (draftWaypoints.size < 2) 0.0
        else draftWaypoints.zipWithNext().sumOf { (a, b) ->
            haversineDistanceMeters(a.lat, a.lng, b.lat, b.lng)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = "Maps & Routes",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            actions = {
                IconButton(
                    onClick = {
                        if (hasLocationPermission) {
                            onFetchLocation()
                            currentLatLng?.let { focusCenter = it }
                        } else {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    },
                    modifier = Modifier.testTag("explore_my_location_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MyLocation,
                        contentDescription = "Center on my location"
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            SegmentedButton(
                selected = !isDrawingMode,
                onClick = { isDrawingMode = false },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                modifier = Modifier.testTag("explore_mode_browse")
            ) {
                Text("Explore Routes")
            }
            SegmentedButton(
                selected = isDrawingMode,
                onClick = { isDrawingMode = true },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                modifier = Modifier.testTag("explore_mode_draw")
            ) {
                Text("Route Builder")
            }
        }

        if (!isDrawingMode) {
            Spacer(modifier = Modifier.height(8.dp))
            SportFilterBar(
                selectedSport = selectedSport,
                onSelectSport = { selectedSport = it },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            ExploreAndRouteMap(
                displayedPolylines = polylines,
                selectedPolylineId = selectedId,
                draftWaypoints = draftWaypoints,
                isDrawingMode = isDrawingMode,
                hasLocationPermission = hasLocationPermission,
                focusCenter = focusCenter,
                onMapTap = { (lat, lng) ->
                    draftWaypoints = draftWaypoints + RoutePoint(
                        lat = lat,
                        lng = lng,
                        alt = 12.0,
                        elapsedSec = draftWaypoints.size.toLong() * 30L
                    )
                },
                onRouteSelected = { id ->
                    selectedId = id
                    polylines.firstOrNull { it.first == id }?.second?.firstOrNull()?.let { pt ->
                        focusCenter = pt.lat to pt.lng
                    }
                },
                onWebGeolocationUpdate = onWebGeolocationUpdate,
                modifier = Modifier.fillMaxSize()
            )

            if (isDrawingMode) {
                Card(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(14.dp),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (draftWaypoints.isEmpty()) "Tap map to plot waypoints"
                                    else "${draftWaypoints.size} waypoints plotted",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = formatDistanceKm(draftDistanceMeters),
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFamily = MonoFontFamily
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = {
                                        if (draftWaypoints.isNotEmpty()) {
                                            draftWaypoints = draftWaypoints.dropLast(1)
                                        }
                                    },
                                    enabled = draftWaypoints.isNotEmpty(),
                                    modifier = Modifier.testTag("route_undo_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Undo,
                                        contentDescription = "Undo waypoint"
                                    )
                                }
                                IconButton(
                                    onClick = { draftWaypoints = emptyList() },
                                    enabled = draftWaypoints.isNotEmpty(),
                                    modifier = Modifier.testTag("route_clear_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Clear,
                                        contentDescription = "Clear route"
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { showSaveRouteDialog = true },
                                enabled = draftWaypoints.size >= 2,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_custom_route_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.BookmarkAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Route")
                            }
                            Button(
                                onClick = { showLogRouteWorkoutDialog = true },
                                enabled = draftWaypoints.size >= 2,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("log_route_workout_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AddLocationAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Log Run/Ride")
                            }
                        }
                    }
                }
            } else {
                LazyRow(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (filteredRoutes.isEmpty() && filteredActivities.isEmpty()) {
                        item {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                                tonalElevation = 3.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "No mapped routes yet. Switch to Route Builder to tap a path.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Button(onClick = { isDrawingMode = true }) {
                                        Text("Draw")
                                    }
                                }
                            }
                        }
                    }
                    items(filteredRoutes, key = { "r_${it.id}" }) { route ->
                        RouteCarouselCard(
                            title = route.name,
                            subtitle = "Route • ${route.creatorName}",
                            sport = route.sportEnum(),
                            distanceMeters = route.distanceMeters,
                            isSelected = selectedId == "route:${route.id}",
                            onClick = {
                                selectedId = "route:${route.id}"
                                route.waypoints.firstOrNull()?.let { pt ->
                                    focusCenter = pt.lat to pt.lng
                                }
                            }
                        )
                    }
                    items(filteredActivities, key = { "a_${it.id}" }) { act ->
                        RouteCarouselCard(
                            title = act.title,
                            subtitle = "Activity • ${act.athleteName}",
                            sport = act.sportEnum(),
                            distanceMeters = act.distanceMeters,
                            isSelected = selectedId == "act:${act.id}",
                            onClick = {
                                if (selectedId == "act:${act.id}") {
                                    onOpenActivity(act.id)
                                } else {
                                    selectedId = "act:${act.id}"
                                    act.routePoints.firstOrNull()?.let { pt ->
                                        focusCenter = pt.lat to pt.lng
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showSaveRouteDialog) {
        SaveRouteDialog(
            distanceMeters = draftDistanceMeters,
            onDismiss = { showSaveRouteDialog = false },
            onSave = { name, sport, vis ->
                showSaveRouteDialog = false
                onSaveRoute(
                    name,
                    sport,
                    vis,
                    draftWaypoints,
                    draftDistanceMeters,
                    (draftDistanceMeters / 1000.0) * 14.0
                )
                draftWaypoints = emptyList()
                isDrawingMode = false
            }
        )
    }

    if (showLogRouteWorkoutDialog) {
        val distKmStr = String.format(Locale.US, "%.2f", draftDistanceMeters / 1000.0)
        ManualWorkoutDialog(
            initialDistanceKm = distKmStr,
            initialTitle = "Mapped Route Workout",
            onDismiss = { showLogRouteWorkoutDialog = false },
            onSave = { title, notes, sport, vis, distKm, mins, elev ->
                showLogRouteWorkoutDialog = false
                onLogWorkoutFromRoute(title, notes, sport, vis, distKm, mins, elev, draftWaypoints)
                draftWaypoints = emptyList()
                isDrawingMode = false
            }
        )
    }
}

@Composable
private fun RouteCarouselCard(
    title: String,
    subtitle: String,
    sport: SportType,
    distanceMeters: Double,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .width(220.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = sport.icon(),
                    contentDescription = sport.label,
                    tint = sport.accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = formatDistanceKm(distanceMeters),
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SaveRouteDialog(
    distanceMeters: Double,
    onDismiss: () -> Unit,
    onSave: (String, SportType, ActivityVisibility) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var sport by remember { mutableStateOf(SportType.RUN) }
    var visibility by remember { mutableStateOf(ActivityVisibility.PUBLIC) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Route (${formatDistanceKm(distanceMeters)})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text("Route Name") },
                    placeholder = { Text("Bayfront Loop") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_route_name_input")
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
                onClick = { onSave(name, sport, visibility) },
                modifier = Modifier.testTag("confirm_save_route_button")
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
