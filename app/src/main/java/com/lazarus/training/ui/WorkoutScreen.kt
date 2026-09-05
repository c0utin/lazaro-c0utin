package com.lazarus.training.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lazarus.training.data.*
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

@Composable
fun WorkoutScreen(workout: Workout, data: TrainingData, vm: TrainingViewModel, editingHistory: Boolean = false, onExercise: (String) -> Unit = {}, onAdd: () -> Unit) {
    val editable = workout.completedAt == null || editingHistory
    val sets = data.workoutSets(workout.id)
    val volume = muscleVolume(data, workout.id)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (workout.title != "Workout" && !editingHistory) Text(workout.title, style = MaterialTheme.typography.titleLarge)
                Text("${dateLabel(workout.startedAt)}${workout.completedAt?.let { " · ${elapsed(workout.startedAt, it)}" }.orEmpty()}", style = MaterialTheme.typography.labelLarge)
                Text("${quantity(sets.count { it.completed }, "set")} · ${number(tonnage(sets))} kg", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(data.entriesFor(workout.id), key = { it.id }) { entry ->
            data.exercises.firstOrNull { it.id == entry.exerciseId }?.let { exercise ->
                ExerciseBlock(entry, exercise, data, editable, editingHistory, vm) { onExercise(exercise.id) }
            }
        }
        if (editable) item {
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text("Add exercise", Modifier.padding(start = 8.dp))
            }
        }
        if (editingHistory) item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SessionText(workout.id, workout.title, "Session title", 100) { vm.editSessionInfo(title = it) }
                SessionText(workout.id, workout.notes.orEmpty(), "Notes", 10_000, multiline = true) { vm.editSessionInfo(notes = it) }
            }
        } else workout.notes?.takeIf { it.isNotBlank() }?.let { notes ->
            item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Text("Notes", style = MaterialTheme.typography.labelLarge); Text(notes, style = MaterialTheme.typography.bodyMedium) } }
        }
        if (volume.isNotEmpty()) item {
            var expanded by rememberSaveable(workout.id) { mutableStateOf(false) }
            Column {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                    Text("Muscle volume", Modifier.weight(1f), textAlign = TextAlign.Start)
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "Collapse muscle volume" else "Expand muscle volume")
                }
                if (expanded) volume.entries.sortedByDescending { it.value }.forEach { (muscle, count) ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(muscleLabels.getValue(muscle), style = MaterialTheme.typography.bodyMedium)
                        Text("${number(count)} sets", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseBlock(entry: WorkoutExercise, exercise: Exercise, data: TrainingData, editable: Boolean, editingHistory: Boolean, vm: TrainingViewModel, onDetails: () -> Unit) {
    val sets = data.setsFor(entry.id)
    val best = remember(data, exercise.id, editable) { data.exerciseResults(exercise.id, if (editable) entry.workoutId else null).bestResult() }
    val previousDate = sets.firstNotNullOfOrNull { data.previousSetFor(it)?.workout?.startedAt }
    var menu by remember { mutableStateOf(false) }
    var removing by rememberSaveable(entry.id) { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).heightIn(min = 48.dp).then(if (!editingHistory) Modifier.clickable(onClick = onDetails) else Modifier), verticalArrangement = Arrangement.Center) {
                    Text(exercise.name, style = MaterialTheme.typography.titleMedium)
                    Text(exercise.muscleSummary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (editable) Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Exercise options, ${exercise.name}") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Remove exercise") }, leadingIcon = { Icon(Icons.Rounded.RemoveCircleOutline, null) }, onClick = { menu = false; removing = true })
                    }
                } else IconButton(onClick = onDetails) { Icon(Icons.Rounded.ChevronRight, "View ${exercise.name} progress", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (best != null) Row(Modifier.heightIn(min = 24.dp)
                    .semantics { contentDescription = "Best set: ${best.set.weight} kg, ${best.set.reps} reps, ${number(best.set.e1rm)} kg estimated one rep max, ${dateLabel(best.workout.startedAt)}" },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Text("${best.set.weight} kg × ${best.set.reps}", style = MaterialTheme.typography.labelLarge)
                    Text("${number(best.set.e1rm)} e1RM", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                previousDate?.let { Text("Prev ${shortDate(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("SET", Modifier.width(if (editable) 48.dp else 32.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                Text("KG", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                Text("REPS", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                Text("RIR", Modifier.weight(0.85f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.width(if (editable) 48.dp else 24.dp))
            }
            sets.forEachIndexed { index, set ->
                key(set.id) {
                    Column {
                        SetRow(set, index + 1, exercise.name, editable, editingHistory, vm)
                        val previous = data.previousSetFor(set)
                        if (previousDate != null) Text(previous?.let { "Prev ${it.set.weight} × ${it.set.reps}${if (it.set.rir.isNotEmpty()) " · ${it.set.rir} RIR" else ""}" } ?: "Prev —",
                            Modifier.padding(start = if (editable) 20.dp else 14.dp, end = 14.dp, bottom = 6.dp).semantics {
                                contentDescription = previous?.let { "Previous ${if (set.warmup) "warm-up" else "working set"}: ${it.set.weight} kg, ${it.set.reps} reps, ${it.set.rir.ifBlank { "unspecified" }} RIR, ${dateLabel(it.workout.startedAt)}" } ?: "No previous result"
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (editable) TextButton(onClick = { vm.addSet(entry.id) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text("Add set", Modifier.padding(start = 6.dp))
            }
        }
    }
    if (removing) AlertDialog(onDismissRequest = { removing = false }, title = { Text("Remove ${exercise.name}?") },
        text = { Text("${quantity(sets.size, "set")} will be removed from this session. The exercise stays in your library.") },
        confirmButton = { Button(onClick = { removing = false; vm.removeExercise(entry.id) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text("Remove exercise") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Keep exercise") } })
}

@Composable
private fun SetRow(set: WorkoutSet, index: Int, exerciseName: String, editable: Boolean, editingHistory: Boolean, vm: TrainingViewModel) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val fields = editingHistory || (editable && !set.completed)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = if (editable) 48.dp else 36.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (editable) Box {
            TextButton(onClick = { menu = true }, modifier = Modifier.size(48.dp).semantics { contentDescription = "Options for set $index, $exerciseName" }, contentPadding = PaddingValues(0.dp)) { Text(if (set.warmup) "W" else index.toString()) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (set.warmup) "Mark as working set" else "Mark as warm-up") }, onClick = { vm.toggleWarmup(set.id); menu = false })
                DropdownMenuItem(text = { Text("Delete set") }, onClick = { vm.removeSet(set.id); menu = false })
            }
        } else Text(if (set.warmup) "W" else index.toString(), Modifier.width(32.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (fields) {
            DraftField(set.id, set.weight, "Weight in kg, set $index, $exerciseName", KeyboardType.Decimal, Modifier.weight(1f), invalid = set.completed && parseWeight(set.weight) == null) { vm.editSet(set.id, SetField.Weight, it) }
            DraftField(set.id, set.reps, "Reps, set $index, $exerciseName", KeyboardType.Number, Modifier.weight(1f), invalid = set.completed && set.reps.toIntOrNull()?.let { it in 1..1000 } != true) { vm.editSet(set.id, SetField.Reps, it) }
            DraftField(set.id, set.rir, "Reps in reserve, set $index, $exerciseName", KeyboardType.Number, Modifier.weight(0.85f), last = true, invalid = set.completed && set.rir.isNotBlank() && set.rir.toIntOrNull()?.let { it in 0..10 } != true) { vm.editSet(set.id, SetField.Rir, it) }
        } else {
            Text(set.weight.ifBlank { "—" }, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
            Text(set.reps.ifBlank { "—" }, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
            Text(set.rir.ifBlank { "—" }, Modifier.weight(0.85f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (editable) FilledIconToggleButton(checked = set.completed, onCheckedChange = {
            if (!editingHistory) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            vm.toggleCompleted(set.id)
        }, modifier = Modifier.size(48.dp).semantics { contentDescription = if (set.completed) "Uncheck set $index, $exerciseName" else "Complete set $index, $exerciseName" }) { Icon(Icons.Rounded.Check, null) }
        else Icon(if (set.completed) Icons.Rounded.Check else Icons.Rounded.Remove, if (set.completed) "Completed set $index" else "Unchecked set $index", Modifier.width(24.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DraftField(id: String, stored: String, label: String, keyboard: KeyboardType, modifier: Modifier, last: Boolean = false, invalid: Boolean = false, onChange: (String) -> Unit) {
    var draft by remember(id) { mutableStateOf(stored) }
    val focus = LocalFocusManager.current
    OutlinedTextField(value = draft, onValueChange = { if (it.length <= 12) { draft = it; onChange(it) } },
        modifier = modifier.heightIn(min = 52.dp).semantics { contentDescription = label }, isError = invalid, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center), shape = RoundedCornerShape(10.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (last) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }, onDone = { focus.clearFocus() }))
}

@Composable
private fun SessionText(id: String, value: String, label: String, limit: Int, multiline: Boolean = false, onChange: (String) -> Unit) {
    var draft by remember(id) { mutableStateOf(value) }
    OutlinedTextField(draft, { if (it.length <= limit) { draft = it; onChange(it) } }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = !multiline, minLines = if (multiline) 2 else 1, maxLines = if (multiline) 6 else 1)
}

@Composable
fun RestBar(workout: Workout, vm: TrainingViewModel) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(workout.restEndsAt, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            now = System.currentTimeMillis()
            val deadline = workout.restEndsAt
            while (deadline != null && now < deadline) { delay(250); now = System.currentTimeMillis() }
        }
    }
    val seconds = (((workout.restEndsAt ?: now) - now + 999) / 1000).coerceAtLeast(0)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(if (workout.restEndsAt == null) "Rest timer" else if (seconds == 0L) "Ready" else "Rest", style = MaterialTheme.typography.labelMedium)
                Text(if (workout.restEndsAt != null) "%d:%02d".format(seconds / 60, seconds % 60) else "1:30", style = MaterialTheme.typography.titleLarge)
            }
            if (seconds > 0) {
                TextButton(onClick = { vm.rest(workout.id, (workout.restEndsAt ?: now) + 30_000) }) { Text("+30s") }
                TextButton(onClick = { vm.rest(workout.id, null) }) { Text("Skip") }
            } else TextButton(onClick = { vm.rest(workout.id, System.currentTimeMillis() + 90_000) }) { Text("Start") }
        }
    }
}
