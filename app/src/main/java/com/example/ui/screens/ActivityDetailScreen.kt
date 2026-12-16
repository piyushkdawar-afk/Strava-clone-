package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ActivityComment
import com.example.data.model.ActivityVisibility
import com.example.data.model.SportType
import com.example.data.model.UiState
import com.example.data.model.WorkoutActivity
import com.example.ui.components.ActivityRouteMap
import com.example.ui.components.AthleteAvatar
import com.example.ui.components.ElevationProfileChart
import com.example.ui.components.MetricCell
import com.example.ui.components.SplitsPaceChart
import com.example.ui.components.icon
import com.example.ui.viewmodel.PaceLineViewModel
import com.example.util.formatDistanceKm
import com.example.util.formatDuration
import com.example.util.formatElevation
import com.example.util.formatPace
import com.example.util.formatSpeedKmh
import com.example.util.formatTimestamp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityDetailScreen(
    activityId: String,
    viewModel: PaceLineViewModel,
    myKudoIds: Set<String>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val activityFlow = remember(activityId) { viewModel.observeActivityDetail(activityId) }
    val activityState by activityFlow.collectAsStateWithLifecycle(initialValue = UiState.Loading)

    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var commentDraft by remember { mutableStateOf("") }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TopAppBar(
            title = { Text("Activity Details") },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back"
                    )
                }
            },
            actions = {
                val act = (activityState as? UiState.Success)?.data
                if (act != null && act.userId == viewModel.currentUserId) {
                    IconButton(
                        onClick = { showEditDialog = true },
                        modifier = Modifier.testTag("detail_edit_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit activity")
                    }
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("detail_delete_button")
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete activity")
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        Box(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
        ) {
            when (val state = activityState) {
                is UiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                is UiState.Error -> {
                    Text(
                        text = state.message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }

                is UiState.Success -> {
                    val activity = state.data
                    if (activity == null) {
                        Text(
                            text = "Activity not found.",
                            modifier = Modifier.align(Alignment.Center)
                        )
                    } else {
                        val commentsFlow = remember(activity.id, activity.visibility) {
                            viewModel.observeComments(activity.id, activity.visibilityEnum())
                        }
                        val comments by commentsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
                        val hasKudoed = myKudoIds.contains(activity.id)
                        val sport = activity.sportEnum()

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            item(key = "header") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AthleteAvatar(
                                        name = activity.athleteName,
                                        photoUrl = activity.athletePhotoUrl,
                                        size = 46.dp
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activity.athleteName,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "${sport.label} • ${formatTimestamp(activity.createdAt)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = sport.accentColor.copy(alpha = 0.14f)
                                    ) {
                                        Icon(
                                            imageVector = sport.icon(),
                                            contentDescription = sport.label,
                                            tint = sport.accentColor,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = activity.title,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (!activity.notes.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = activity.notes,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (activity.routePoints.size >= 2) {
                                item(key = "route_map") {
                                    ActivityRouteMap(
                                        points = activity.routePoints,
                                        routeColor = sport.accentColor,
                                        interactive = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(250.dp)
                                    )
                                }
                            }

                            item(key = "metrics_grid") {
                                Card(
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            MetricCell(
                                                label = "Distance",
                                                value = formatDistanceKm(activity.distanceMeters),
                                                modifier = Modifier.weight(1f)
                                            )
                                            MetricCell(
                                                label = "Moving Time",
                                                value = formatDuration(activity.movingSeconds),
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            MetricCell(
                                                label = "Avg Pace",
                                                value = formatPace(activity.avgPaceSecPerKm),
                                                modifier = Modifier.weight(1f)
                                            )
                                            MetricCell(
                                                label = "Elev Gain",
                                                value = "+${formatElevation(activity.elevationGainMeters)}",
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            val avgSpeed = if (activity.durationSeconds > 0) {
                                                (activity.distanceMeters / 1000.0) / (activity.durationSeconds / 3600.0)
                                            } else 0.0
                                            MetricCell(
                                                label = "Avg Speed",
                                                value = formatSpeedKmh(avgSpeed),
                                                modifier = Modifier.weight(1f)
                                            )
                                            MetricCell(
                                                label = "Max Speed",
                                                value = formatSpeedKmh(activity.maxSpeedKmh),
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            MetricCell(
                                                label = "Calories",
                                                value = "${activity.calories} kcal",
                                                modifier = Modifier.weight(1f)
                                            )
                                            MetricCell(
                                                label = "Relative Effort",
                                                value = "${activity.effortScore}",
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }

                            if (activity.routePoints.size >= 2) {
                                item(key = "elevation_chart") {
                                    Card(
                                        shape = MaterialTheme.shapes.large,
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surface
                                        )
                                    ) {
                                        ElevationProfileChart(
                                            points = activity.routePoints,
                                            modifier = Modifier.padding(16.dp)
                                        )
                                    }
                                }
                            }

                            if (activity.splits.isNotEmpty()) {
                                item(key = "splits_chart") {
                                    Card(
                                        shape = MaterialTheme.shapes.large,
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surface
                                        )
                                    ) {
                                        SplitsPaceChart(
                                            splits = activity.splits,
                                            accentColor = sport.accentColor,
                                            modifier = Modifier.padding(16.dp)
                                        )
                                    }
                                }
                            }

                            item(key = "kudos_bar") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = { viewModel.toggleKudo(activity.id) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (hasKudoed) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = if (hasKudoed) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurface
                                        ),
                                        modifier = Modifier.testTag("detail_kudo_button")
                                    ) {
                                        Icon(
                                            imageVector = if (hasKudoed) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("${activity.kudosCount} Kudos")
                                    }
                                    Text(
                                        text = "${comments.size} Comments",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                HorizontalDivider(modifier = Modifier.padding(top = 12.dp))
                            }

                            items(comments, key = { it.id }) { comment ->
                                CommentItem(comment = comment)
                            }

                            item(key = "comment_composer") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = commentDraft,
                                        onValueChange = { commentDraft = it.take(300) },
                                        placeholder = { Text("Add encouragement or note...") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("comment_input")
                                    )
                                    IconButton(
                                        onClick = {
                                            val text = commentDraft
                                            commentDraft = ""
                                            viewModel.addComment(activity, text)
                                        },
                                        enabled = commentDraft.isNotBlank(),
                                        modifier = Modifier.testTag("send_comment_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Send,
                                            contentDescription = "Send comment",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(24.dp))
                            }
                        }

                        if (showEditDialog) {
                            EditActivityDialog(
                                activity = activity,
                                onDismiss = { showEditDialog = false },
                                onSave = { title, notes, vis, spt ->
                                    showEditDialog = false
                                    viewModel.updateActivity(activity.id, title, notes, vis, spt)
                                }
                            )
                        }

                        if (showDeleteConfirm) {
                            AlertDialog(
                                onDismissRequest = { showDeleteConfirm = false },
                                title = { Text("Delete Activity?") },
                                text = { Text("This permanently removes the workout from your log.") },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            showDeleteConfirm = false
                                            viewModel.deleteActivity(activity.id, onDeleted = onBack)
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.error
                                        ),
                                        modifier = Modifier.testTag("confirm_delete_activity_button")
                                    ) {
                                        Text("Delete")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showDeleteConfirm = false }) {
                                        Text("Cancel")
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentItem(comment: ActivityComment) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        AthleteAvatar(
            name = comment.authorName,
            photoUrl = comment.authorPhotoUrl,
            size = 34.dp
        )
        Spacer(modifier = Modifier.width(10.dp))
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.weight(1f)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = comment.authorName,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = formatTimestamp(comment.createdAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = comment.text,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun EditActivityDialog(
    activity: WorkoutActivity,
    onDismiss: () -> Unit,
    onSave: (String, String, ActivityVisibility, SportType) -> Unit
) {
    var title by remember { mutableStateOf(activity.title) }
    var notes by remember { mutableStateOf(activity.notes.orEmpty()) }
    var visibility by remember { mutableStateOf(activity.visibilityEnum()) }
    var sport by remember { mutableStateOf(activity.sportEnum()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Activity") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100) },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(500) },
                    label = { Text("Notes") },
                    maxLines = 3,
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
            Button(onClick = { onSave(title, notes, visibility, sport) }) {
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
