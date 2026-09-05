package com.lazarus.training.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lazarus.training.data.TrainingData
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LazarusApp(vm: TrainingViewModel, openBackupRequest: Int = 0) {
    val data by vm.data.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val failure by vm.failure.collectAsStateWithLifecycle()
    val restore by vm.restore.collectAsStateWithLifecycle()
    val selectedId by vm.selectedWorkout.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var picker by rememberSaveable { mutableStateOf(false) }
    var finish by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val workout = data?.workouts?.find { it.id == selectedId }
    val activeScreen = workout != null && workout.completedAt == null
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(vm::exportBackup) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::inspectBackup) }

    LaunchedEffect(vm) {
        vm.feedback.collect { feedback ->
            val result = snackbar.showSnackbar(feedback.message, actionLabel = if (feedback.deletedSet != null) "Undo" else null, withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) feedback.deletedSet?.let(vm::undoRemove)
        }
    }
    LaunchedEffect(selectedId) { picker = false; finish = false; discard = false }
    LaunchedEffect(openBackupRequest) { if (openBackupRequest > 0) { tab = 3; vm.closeWorkout() } }
    BackHandler(enabled = selectedId != null && !picker) { vm.closeWorkout() }
    val titles = listOf("Lazarus", "History", "Exercises", "Backup")
    val icons = listOf(Icons.Rounded.FitnessCenter, Icons.Rounded.History, Icons.Rounded.Inventory2, Icons.Rounded.Backup)
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(title = {
                Column {
                    Text(if (workout != null) if (activeScreen) "Your workout" else "Workout" else titles[tab])
                    if (activeScreen) Text(if (pending > 0) "Saving on this device…" else "Saved on this device", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }, navigationIcon = {
                if (selectedId != null) IconButton(onClick = vm::closeWorkout) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            }, actions = {
                if (activeScreen) {
                    TextButton(onClick = { finish = true }, enabled = pending == 0) { Text("Finish") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Workout options") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Discard workout") }, onClick = { menu = false; discard = true })
                        }
                    }
                }
            })
        },
        bottomBar = {
            if (activeScreen) {
                Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) { RestBar(workout, vm) }
            } else if (selectedId == null) {
                NavigationBar {
                    titles.forEachIndexed { index, title ->
                        NavigationBarItem(selected = tab == index, onClick = { tab = index },
                            icon = { Icon(icons[index], null) }, label = { Text(if (index == 0) "Train" else title) })
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val current = data
            if (current == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (failure == null) CircularProgressIndicator() else Text("Your data could not be opened. Close and reopen the app to retry.", Modifier.padding(24.dp))
                }
            } else if (selectedId != null) {
                if (workout != null) WorkoutScreen(workout, current, vm) { picker = true }
                else Column(Modifier.padding(24.dp)) { Text("This workout is no longer available."); TextButton(onClick = vm::closeWorkout) { Text("Go back") } }
            } else when (tab) {
                0 -> HomeScreen(current, vm, pending == 0)
                1 -> HistoryScreen(current, vm)
                2 -> LibraryScreen(current.exercises, vm::createExercise)
                3 -> BackupScreen(current, pending > 0, vm,
                    onExport = { exporter.launch("lazarus-${LocalDate.now()}.json") },
                    onImport = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
            }
        }
    }
    if (picker && workout != null && data != null) {
        ModalBottomSheet(onDismissRequest = { picker = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LibraryScreen(data!!.exercises, vm::createExercise,
                selected = data!!.entriesFor(workout.id).map { it.exerciseId }.toSet(),
                onPick = { exercise -> vm.addExercise(workout.id, exercise.id); picker = false })
        }
    }
    if (finish && workout != null && data != null) {
        val completed = data!!.workoutSets(workout.id).count { it.completed }
        AlertDialog(onDismissRequest = { finish = false }, title = { Text("Finish workout?") },
            text = { Text(if (completed == 0) "Complete at least one set first. Your workout is already saved locally, so you can leave and return anytime."
                else "${quantity(completed, "completed set")} will be saved to your history. Unchecked sets remain visible but won't count toward your totals.") },
            confirmButton = { TextButton(onClick = { finish = false; vm.finishWorkout(workout.id) }, enabled = completed > 0 && pending == 0) { Text("Save workout") } },
            dismissButton = { TextButton(onClick = { finish = false }) { Text("Keep training") } })
    }
    if (discard && workout != null) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Discard this workout?") },
        text = { Text("This deletes this workout and its sets from this device. This cannot be undone.") },
        confirmButton = { TextButton(onClick = { discard = false; vm.discardWorkout(workout.id) }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep workout") } })
    restore?.let { preview ->
        val backup = preview.backup
        AlertDialog(onDismissRequest = vm::cancelRestore, title = { Text("Replace local data?") },
            text = { Text("Backup from ${dateLabel(backup.createdAt)}\n\n${quantity(backup.workouts.size, "workout")} · ${quantity(backup.exercises.size, "exercise")} · ${quantity(backup.sets.size, "set")}\n\nThis replaces ALL training data on this device, including any active workout. Export your current data first if you want to keep it. Cloud uploads will pause until you enable them again.") },
            confirmButton = { TextButton(onClick = vm::confirmRestore, enabled = pending == 0) { Text("Replace and restore") } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("Cancel") } })
    }
    failure?.let { message ->
        AlertDialog(onDismissRequest = vm::clearFailure, title = { Text("Couldn't complete that") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = vm::clearFailure) { Text("OK") } })
    }
}

@Composable
private fun HomeScreen(data: TrainingData, vm: TrainingViewModel, ready: Boolean) {
    val completed = data.workouts.filter { it.completedAt != null }
    val active = data.active
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(dateLabel(System.currentTimeMillis()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(if (active == null) "Make time\nto get stronger." else "Pick up where\nyou left off.", style = MaterialTheme.typography.displaySmall)
            }
        }
        item {
            Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(32.dp))
                    Text(if (active == null) "Ready when you are" else "Workout in progress", style = MaterialTheme.typography.headlineSmall)
                    Text(if (active == null) "Your exercises, previous sets, and history. Right here, even without a connection."
                        else "${quantity(data.workoutSets(active.id).count { it.completed }, "set")} completed. Your progress is saved on this device.", style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = { if (active == null) vm.startWorkout() else vm.openWorkout(active.id) }, enabled = ready,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Text(if (active == null) "Start workout" else "Resume workout", Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
        item { SectionHeading("Recent training", if (completed.isEmpty()) "Your first workout starts the story." else "${quantity(completed.size, "workout")} saved on this device") }
        if (completed.isEmpty()) item {
            InfoCard("A simple training log", "Log your weight and reps. Tap the check to complete a set and start a 90-second rest. Tap a set number for warm-up and delete options.")
        }
        items(completed.take(3), key = { it.id }) { WorkoutCard(it, data) { vm.openWorkout(it.id) } }
    }
}

@Composable
private fun HistoryScreen(data: TrainingData, vm: TrainingViewModel) {
    val workouts = data.workouts.filter { it.completedAt != null }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { SectionHeading("The work adds up.", "Your completed workouts, available offline.") }
        if (workouts.isEmpty()) item { InfoCard("Nothing logged yet", "Finish a workout and it will appear here. An unfinished workout stays on the Train tab.") }
        items(workouts, key = { it.id }) { WorkoutCard(it, data) { vm.openWorkout(it.id) } }
    }
}

@Composable
private fun BackupScreen(data: TrainingData, busy: Boolean, training: TrainingViewModel, onExport: () -> Unit, onImport: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { SectionHeading("Your data. Your copy.", "${quantity(data.workouts.size, "workout")} · ${quantity(data.exercises.size, "exercise")} · ${quantity(data.sets.size, "set")}") }
        item { CloudBackupPanel(training, data.workouts.size) }
        item {
            InfoCard("Keep a backup", "Save a complete, versioned JSON file. Choose Downloads, an external drive, or Google Drive if it appears in your Android file picker.") {
                Button(onClick = onExport, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Export backup") }
            }
        }
        item {
            InfoCard("Restore a backup", "Choose a Lazarus backup to inspect it before replacing anything. Invalid files leave your current data untouched.") {
                OutlinedButton(onClick = onImport, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Choose backup") }
            }
        }
        item {
            Text("File backups are manual and not encrypted. Store them somewhere private. Uninstalling the app or clearing its storage deletes your local data. Export a backup first.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Text("No analytics. Sign-in is only required for optional cloud backup.\nRest timers resume when you reopen the app; this MVP does not send background timer alerts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (busy) item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp)); Text("Working…") } }
    }
}
