package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.auth.authStateFlow
import com.example.data.firestore.PaceLineRepository
import com.example.location.LocationTracker
import com.example.ui.screens.ActivityDetailScreen
import com.example.ui.screens.AnalyticsProfileScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ExploreMapScreen
import com.example.ui.screens.FeedScreen
import com.example.ui.screens.RecordScreen
import com.example.ui.theme.PaceLineTheme
import com.example.ui.viewmodel.PaceLineViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private object PaceLineRoutes {
    const val FEED = "feed"
    const val MAPS = "maps"
    const val RECORD = "record"
    const val YOU = "you"
    const val ACTIVITY_DETAIL = "activity/{activityId}"

    fun detail(activityId: String) = "activity/$activityId"
}

private data class TopDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TOP_DESTINATIONS = listOf(
    TopDestination(
        route = PaceLineRoutes.FEED,
        label = "Feed",
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    TopDestination(
        route = PaceLineRoutes.MAPS,
        label = "Maps",
        selectedIcon = Icons.Filled.Explore,
        unselectedIcon = Icons.Outlined.Explore
    ),
    TopDestination(
        route = PaceLineRoutes.RECORD,
        label = "Record",
        selectedIcon = Icons.Filled.RadioButtonChecked,
        unselectedIcon = Icons.Outlined.RadioButtonChecked
    ),
    TopDestination(
        route = PaceLineRoutes.YOU,
        label = "You",
        selectedIcon = Icons.Filled.Person,
        unselectedIcon = Icons.Outlined.Person
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PaceLineTheme {
                PaceLineAppRoot()
            }
        }
    }
}

@Composable
fun PaceLineAppRoot(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            PaceLineAuthenticatedShell(user = user)
        }
    }
}

@Composable
private fun PaceLineAuthenticatedShell(user: FirebaseUser) {
    val uid = user.uid
    val displayName = user.displayName?.takeIf { it.isNotBlank() } ?: "PaceLine Athlete"
    val photoUrl = user.photoUrl?.toString()

    val viewModel: PaceLineViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                PaceLineViewModel(
                    repository = PaceLineRepository(db),
                    locationTracker = LocationTracker(app),
                    currentUserId = uid,
                    currentUserName = displayName,
                    currentUserPhotoUrl = photoUrl
                )
            }
        }
    )

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val feedState by viewModel.feedState.collectAsStateWithLifecycle()
    val myActivitiesState by viewModel.myActivitiesState.collectAsStateWithLifecycle()
    val myKudoIds by viewModel.myKudoIds.collectAsStateWithLifecycle()
    val routesState by viewModel.routesState.collectAsStateWithLifecycle()
    val recordingState by viewModel.recordingState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showChrome = currentRoute in TOP_DESTINATIONS.map { it.route }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showChrome && !useRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showChrome && useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = PaceLineRoutes.FEED,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(PaceLineRoutes.FEED) {
                        FeedScreen(
                            feedState = feedState,
                            myActivitiesState = myActivitiesState,
                            profileState = profileState,
                            myKudoIds = myKudoIds,
                            onToggleKudo = viewModel::toggleKudo,
                            onOpenActivity = { id ->
                                navController.navigate(PaceLineRoutes.detail(id))
                            },
                            onStartRecord = {
                                navController.navigate(PaceLineRoutes.RECORD) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onLogManualWorkout = { title, notes, sport, vis, distKm, mins, elev ->
                                viewModel.logManualWorkout(
                                    title = title,
                                    notes = notes,
                                    sportType = sport,
                                    visibility = vis,
                                    distanceKm = distKm,
                                    durationMinutes = mins,
                                    elevationMeters = elev,
                                    onSaved = { newId ->
                                        navController.navigate(PaceLineRoutes.detail(newId))
                                    }
                                )
                            }
                        )
                    }

                    composable(PaceLineRoutes.MAPS) {
                        ExploreMapScreen(
                            routesState = routesState,
                            feedState = feedState,
                            currentLatLng = recordingState.currentLatLng,
                            onFetchLocation = viewModel::fetchInitialLocation,
                            onWebGeolocationUpdate = viewModel::onWebGeolocationFix,
                            onSaveRoute = { name, sport, vis, pts, dist, elev ->
                                viewModel.saveCustomRoute(name, sport, vis, pts, dist, elev)
                            },
                            onLogWorkoutFromRoute = { title, notes, sport, vis, distKm, mins, elev, pts ->
                                viewModel.logManualWorkout(
                                    title = title,
                                    notes = notes,
                                    sportType = sport,
                                    visibility = vis,
                                    distanceKm = distKm,
                                    durationMinutes = mins,
                                    elevationMeters = elev,
                                    routePoints = pts,
                                    onSaved = { newId ->
                                        navController.navigate(PaceLineRoutes.detail(newId))
                                    }
                                )
                            },
                            onOpenActivity = { id ->
                                navController.navigate(PaceLineRoutes.detail(id))
                            }
                        )
                    }

                    composable(PaceLineRoutes.RECORD) {
                        RecordScreen(
                            recordingState = recordingState,
                            onSelectSport = viewModel::selectRecordingSport,
                            onFetchInitialLocation = viewModel::fetchInitialLocation,
                            onSetPreWorkoutWarmup = viewModel::setPreWorkoutGpsWarmup,
                            onWebGeolocationUpdate = viewModel::onWebGeolocationFix,
                            onStartRecording = viewModel::startRecording,
                            onPauseRecording = viewModel::pauseRecording,
                            onResumeRecording = viewModel::resumeRecording,
                            onDiscardRecording = viewModel::discardRecording,
                            onFinishAndSave = { title, notes, vis ->
                                viewModel.finishAndSaveRecording(title, notes, vis) { newId ->
                                    navController.navigate(PaceLineRoutes.detail(newId))
                                }
                            },
                            onLogManualWorkout = { title, notes, sport, vis, distKm, mins, elev ->
                                viewModel.logManualWorkout(
                                    title = title,
                                    notes = notes,
                                    sportType = sport,
                                    visibility = vis,
                                    distanceKm = distKm,
                                    durationMinutes = mins,
                                    elevationMeters = elev,
                                    onSaved = { newId ->
                                        navController.navigate(PaceLineRoutes.detail(newId))
                                    }
                                )
                            }
                        )
                    }

                    composable(PaceLineRoutes.YOU) {
                        AnalyticsProfileScreen(
                            profileState = profileState,
                            myActivitiesState = myActivitiesState,
                            routesState = routesState,
                            currentUserId = uid,
                            fallbackDisplayName = displayName,
                            fallbackPhotoUrl = photoUrl,
                            onUpdateProfile = viewModel::updateProfile,
                            onDeleteRoute = viewModel::deleteRoute
                        )
                    }

                    composable(
                        route = PaceLineRoutes.ACTIVITY_DETAIL,
                        arguments = listOf(navArgument("activityId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val activityId = backStackEntry.arguments?.getString("activityId") ?: ""
                        ActivityDetailScreen(
                            activityId = activityId,
                            viewModel = viewModel,
                            myKudoIds = myKudoIds,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
