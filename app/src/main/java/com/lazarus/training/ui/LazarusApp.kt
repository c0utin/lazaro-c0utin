package com.lazarus.training.ui

import androidx.compose.ui.platform.LocalContext
import com.lazarus.training.LazarusApplication
import com.lazarus.training.cloud.CloudConfig

import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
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
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.TopAppBarDefaults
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
    val historyEdit by vm.historyEdit.collectAsStateWithLifecycle()
    var discardEdits by rememberSaveable { mutableStateOf(false) }
    val displayData = if (historyEdit != null && historyEdit?.draft?.workout?.id == selectedId) data?.let { historyEdit!!.draft.overlay(it) } else data
    val editingHistory = historyEdit?.draft?.workout?.id == selectedId && historyEdit != null
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var returnDetailId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteSession by rememberSaveable { mutableStateOf(false) }
    val record by vm.record.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    LaunchedEffect(record) {
        if (record != null) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); delay(8000); vm.dismissRecord() }
    }
    fun goBack() {
        if (detailId != null) detailId = null
        else if (editingHistory) { if (historyEdit!!.changed || pending > 0) discardEdits = true else vm.discardHistoryEdit() }
        else if (returnDetailId != null) { detailId = returnDetailId; returnDetailId = null; vm.closeWorkout() }
        else vm.closeWorkout()
    }
    var picker by rememberSaveable { mutableStateOf(false) }
    var finish by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val workout = displayData?.workouts?.find { it.id == selectedId }
    val activeScreen = workout != null && workout.completedAt == null && detailId == null
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(vm::exportBackup) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::inspectBackup) }

    LaunchedEffect(vm) {
        vm.feedback.collect { feedback ->
            val result = snackbar.showSnackbar(feedback.message, actionLabel = if (feedback.deletedSet != null) "Undo" else null, withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) feedback.deletedSet?.let(vm::undoRemove)
        }
    }
    LaunchedEffect(selectedId) {
        picker = false; finish = false; discard = false; deleteSession = false
        if (selectedId == null && returnDetailId != null) { detailId = returnDetailId; returnDetailId = null }
    }
    LaunchedEffect(openBackupRequest) { if (openBackupRequest > 0 && historyEdit == null) { tab = 4; detailId = null; returnDetailId = null; vm.closeWorkout() } }
    BackHandler(enabled = (selectedId != null || detailId != null) && !picker) { goBack() }
    val titles = listOf("Lazarus", "Progress", "History", "Exercises", "Backup")
    val icons = listOf(Icons.Rounded.Insights, Icons.AutoMirrored.Rounded.TrendingUp, Icons.Rounded.History, Icons.Rounded.FitnessCenter, Icons.Rounded.Backup)
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            Column {
            TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background), expandedHeight = maxOf(64f, LocalDensity.current.fontScale * 48f).dp, title = {
                Column {
                    Text(if (detailId != null) "Exercise" else if (editingHistory) "Edit session" else if (workout != null) "Workout" else titles[tab], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (activeScreen || editingHistory) Text(if (pending > 0) "Saving…" else if (editingHistory) "Draft" else "Saved",  style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }, navigationIcon = {
                if (selectedId != null || detailId != null) IconButton(onClick = ::goBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            }, actions = {
                if (editingHistory && detailId == null) TextButton(onClick = { focus.clearFocus(); vm.saveHistoryEdit() }, enabled = pending == 0) { Text("Save") }
                else if (workout?.completedAt != null && detailId == null) {
                    IconButton(onClick = { vm.beginHistoryEdit(workout.id) }, enabled = pending == 0) { Icon(Icons.Rounded.Edit, "Edit session") }
                    IconButton(onClick = { deleteSession = true }) { Icon(Icons.Rounded.DeleteOutline, "Delete session") }
                }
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
            record?.let { message ->
                Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.EmojiEvents, null)
                        Column(Modifier.weight(1f)) { Text("PR", style = MaterialTheme.typography.labelSmall); Text(message, style = MaterialTheme.typography.bodyMedium) }
                        TextButton(onClick = vm::dismissRecord) { Text("Nice") }
                    }
                }
            }
            }
        },
        bottomBar = {
            if (activeScreen) {
                Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) { SessionTimer(workout) }
            } else if (selectedId == null && detailId == null) {
                NavigationBar {
                    titles.forEachIndexed { index, title ->
                        NavigationBarItem(selected = tab == index, onClick = { tab = index },
                            icon = { Icon(icons[index], null) }, label = { Text(if (index == 0) "Overview" else title) })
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
            } else if (detailId != null) {
                val exercise = current.exercises.find { it.id == detailId }
                if (exercise != null) ExerciseDetailScreen(exercise, current) { id -> returnDetailId = detailId; detailId = null; vm.openWorkout(id) }
                else TextButton(onClick = { detailId = null }) { Text("Exercise no longer available. Go back") }
            } else if (selectedId != null) {
                if (workout != null) androidx.compose.runtime.key(workout.id) {
                    WorkoutScreen(workout, displayData ?: current, vm, editingHistory = editingHistory, onExercise = { detailId = it }) { picker = true }
                }
                else Column(Modifier.padding(24.dp)) { Text("This workout is no longer available."); TextButton(onClick = vm::closeWorkout) { Text("Go back") } }
            } else when (tab) {
                0 -> AnalyticsHome(current, vm, pending == 0)
                1 -> ProgressScreen(current) { detailId = it }
                2 -> HistoryScreen(current, vm)
                3 -> LibraryScreen(current.exercises, vm::createExercise, onDetails = { detailId = it.id })
                4 -> BackupScreen(current, pending > 0, vm,
                    onExport = { exporter.launch("lazarus-${LocalDate.now()}.json") },
                    onImport = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
            }
        }
    }
    if (picker && workout != null && data != null) {
        ModalBottomSheet(onDismissRequest = { picker = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LibraryScreen(data!!.exercises, vm::createExercise,
                selected = displayData!!.entriesFor(workout.id).map { it.exerciseId }.toSet(),
                onPick = { exercise -> vm.addExercise(workout.id, exercise.id); picker = false })
        }
    }
    if (discardEdits && editingHistory) AlertDialog(onDismissRequest = { discardEdits = false }, title = { Text("Discard edits?") },
        text = { Text("The saved session will stay unchanged.") },
        confirmButton = { TextButton(onClick = { focus.clearFocus(); discardEdits = false; vm.discardHistoryEdit() }, enabled = pending == 0) { Text("Discard edits") } },
        dismissButton = { TextButton(onClick = { discardEdits = false }) { Text("Keep editing") } })
    if (finish && workout != null && data != null) {
        val completed = data!!.workoutSets(workout.id).count { it.completed }
        AlertDialog(onDismissRequest = { finish = false }, title = { Text("Finish workout?") },
            text = { Text(if (completed == 0) "Complete at least one set first. Your workout is already saved locally, so you can leave and return anytime."
                else "${quantity(completed, "completed set")} will be saved to your history. Unchecked sets remain visible but won't count toward your totals.") },
            confirmButton = { TextButton(onClick = { finish = false; vm.finishWorkout(workout.id) }, enabled = completed > 0 && pending == 0) { Text("Save workout") } },
            dismissButton = { TextButton(onClick = { finish = false }) { Text("Keep training") } })
    }
    if (deleteSession && workout?.completedAt != null) AlertDialog(onDismissRequest = { deleteSession = false }, title = { Text("Delete this session?") },
        text = { Text("${dateLabel(workout.startedAt)}\n\nThis permanently deletes the session and all its sets from this device. Records and analytics will be recalculated. Existing cloud snapshots and exported files still contain it; restoring one can bring it back.") },
        confirmButton = { Button(onClick = { deleteSession = false; vm.deleteWorkout(workout.id) }, enabled = pending == 0, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text("Delete session") } },
        dismissButton = { TextButton(onClick = { deleteSession = false }) { Text("Keep session") } })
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
private fun HistoryScreen(data: TrainingData, vm: TrainingViewModel) {
    val workouts = data.workouts.filter { it.completedAt != null }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { SectionHeading("${quantity(workouts.size, "session")}") }
        if (workouts.isEmpty()) item { InfoCard("Nothing logged yet", "Completed workouts appear here.") }
        items(workouts, key = { it.id }) { WorkoutCard(it, data) { vm.openWorkout(it.id) } }
    }
}

@Composable
private fun BackupScreen(data: TrainingData, busy: Boolean, training: TrainingViewModel, onExport: () -> Unit, onImport: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { SectionHeading("Backups", "${quantity(data.workouts.size, "workout")} · ${quantity(data.exercises.size, "exercise")} · ${quantity(data.sets.size, "set")}") }
        item { TursoPanel((LocalContext.current.applicationContext as LazarusApplication).turso, data.workouts.size) }
        if (CloudConfig.configured) item { CloudBackupPanel(training, data.workouts.size) }
        item {
            InfoCard("Keep a backup", "Export JSON to Downloads or your file provider.") {
                Button(onClick = onExport, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Export backup") }
            }
        }
        item {
            InfoCard("Restore a backup", "Inspect a backup before replacing local data.") {
                OutlinedButton(onClick = onImport, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Choose backup") }
            }
        }
        item {
            Text("Exports are unencrypted. Keep a copy outside this phone before uninstalling or clearing app storage.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Text("No usage tracking. Stats are calculated on-device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (busy) item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp)); Text("Working…") } }
    }
}
