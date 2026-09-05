package com.lazarus.training.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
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
import androidx.compose.foundation.clickable
import com.lazarus.training.data.bestResult
import com.lazarus.training.data.exerciseResults
import com.lazarus.training.data.previousSetFor
import com.lazarus.training.data.e1rm
import com.lazarus.training.data.SetResult
import com.lazarus.training.data.Exercise
import com.lazarus.training.data.SetField
import com.lazarus.training.data.TrainingData
import com.lazarus.training.data.Workout
import com.lazarus.training.data.WorkoutExercise
import com.lazarus.training.data.WorkoutSet
import com.lazarus.training.data.tonnage
import com.lazarus.training.data.muscleLabels
import com.lazarus.training.data.muscleSummary
import com.lazarus.training.data.muscleVolume
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

@Composable
fun WorkoutScreen(workout: Workout, data: TrainingData, vm: TrainingViewModel, onExercise: (String) -> Unit = {}, onAdd: () -> Unit) {
    val editable = workout.completedAt == null
    val sets = data.workoutSets(workout.id)
    val volume = muscleVolume(data, workout.id)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (editable) "One set at a time." else "Workout complete", style = MaterialTheme.typography.headlineMedium)
                Text("${quantity(sets.count { it.completed }, "set")} completed  ·  ${number(tonnage(sets))} kg volume", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!editable) Text("${dateLabel(workout.startedAt)}  ·  ${elapsed(workout.startedAt, workout.completedAt!!)}", style = MaterialTheme.typography.labelLarge)
            }
        }
        if (data.entriesFor(workout.id).isEmpty()) item {
            InfoCard("Your first exercise", "Add an exercise, enter your weight and reps, then check off each set. Use 0 kg for bodyweight movements.")
        }
        items(data.entriesFor(workout.id), key = { it.id }) { entry ->
            val exercise = data.exercises.firstOrNull { it.id == entry.exerciseId }
            if (exercise != null) ExerciseBlock(entry, exercise, data, editable, vm) { onExercise(exercise.id) }
        }
        if (editable) item {
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Icon(Icons.Rounded.Add, null)
                Text("Add exercise", Modifier.padding(start = 8.dp))
            }
        }
        workout.notes?.takeIf { it.isNotBlank() }?.let { notes ->
            item { InfoCard("Workout notes", notes) }
        }
        if (volume.isNotEmpty()) item {
            InfoCard("Muscle volume", "Completed working sets. Secondary contributions count as half a set.") {
                volume.entries.sortedByDescending { it.value }.forEach { (muscle, count) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(muscleLabels.getValue(muscle))
                        Text("${number(count)} ${if (count == 1.0) "set" else "sets"}")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ExerciseBlock(entry: WorkoutExercise, exercise: Exercise, data: TrainingData, editable: Boolean, vm: TrainingViewModel, onDetails: () -> Unit) {
    val sets = data.setsFor(entry.id)
    val best = remember(data, exercise.id, editable) { data.exerciseResults(exercise.id, if (editable) entry.workoutId else null).bestResult() }
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(exercise.name, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onDetails), style = MaterialTheme.typography.titleLarge)
                Text(exercise.muscleSummary(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp), onClick = onDetails) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("ALL-TIME BENCHMARK", style = MaterialTheme.typography.labelSmall)
                        Text(best?.let { "${it.set.weight} kg × ${it.set.reps} · ${number(it.set.e1rm)} kg e1RM" } ?: "No finished-session benchmark yet", style = MaterialTheme.typography.titleSmall)
                        Text(best?.let { "${dateLabel(it.workout.startedAt)} · Finished sessions · View progress →" } ?: "Finish a session to establish your benchmark", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("SET", modifier = Modifier.width(48.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                Text("KG", modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                Text("REPS", modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                Text("RIR", modifier = Modifier.weight(0.85f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.width(48.dp))
            }
            sets.forEachIndexed { index, set ->
                androidx.compose.runtime.key(set.id) {
                    Column {
                        SetRow(set, index + 1, exercise.name, editable, vm)
                        val previous = data.previousSetFor(set)
                        Text(previous?.let { "Previous ${if (set.warmup) "warm-up" else "set"}: ${it.set.weight} kg × ${it.set.reps}${if (it.set.rir.isNotEmpty()) " · ${it.set.rir} RIR" else ""} · ${dateLabel(it.workout.startedAt)}" } ?: "Previous ${if (set.warmup) "warm-up" else "set"}: —",
                            Modifier.padding(start = 20.dp, end = 16.dp, top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (editable) TextButton(onClick = { vm.addSet(entry.id) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                Text("Add set", Modifier.padding(start = 8.dp))
            }
            if (sets.isEmpty()) Text("No sets", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SetRow(set: WorkoutSet, index: Int, exerciseName: String, editable: Boolean, vm: TrainingViewModel) {
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            TextButton(onClick = { menuOpen = true }, enabled = editable, modifier = Modifier.size(48.dp)
                .semantics { contentDescription = "Options for set $index, $exerciseName" }, contentPadding = PaddingValues(0.dp)) {
                Text(if (set.warmup) "W" else index.toString())
            }
            DropdownMenu(menuOpen, { menuOpen = false }) {
                DropdownMenuItem(text = { Text(if (set.warmup) "Mark as working set" else "Mark as warm-up") }, onClick = { vm.toggleWarmup(set.id); menuOpen = false })
                DropdownMenuItem(text = { Text("Delete set") }, onClick = { vm.removeSet(set.id); menuOpen = false })
            }
        }
        DraftField(set.id, set.weight, "Weight in kg, set $index, $exerciseName", KeyboardType.Decimal, editable && !set.completed,
            Modifier.weight(1f)) { vm.editSet(set.id, SetField.Weight, it) }
        DraftField(set.id, set.reps, "Reps, set $index, $exerciseName", KeyboardType.Number, editable && !set.completed,
            Modifier.weight(1f)) { vm.editSet(set.id, SetField.Reps, it) }
        DraftField(set.id, set.rir, "Reps in reserve, set $index, $exerciseName", KeyboardType.Number, editable && !set.completed,
            Modifier.weight(0.85f), last = true) { vm.editSet(set.id, SetField.Rir, it) }
        FilledIconToggleButton(checked = set.completed, onCheckedChange = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            vm.toggleCompleted(set.id)
        }, enabled = editable, modifier = Modifier.size(48.dp).semantics {
            contentDescription = if (set.completed) "Uncheck set $index, $exerciseName" else "Complete set $index, $exerciseName"
        }) {
            Icon(Icons.Rounded.Check, null)
        }
    }
}

@Composable
private fun DraftField(id: String, stored: String, label: String, keyboard: KeyboardType, enabled: Boolean, modifier: Modifier, last: Boolean = false, onChange: (String) -> Unit) {
    var draft by remember(id) { mutableStateOf(stored) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = draft,
        onValueChange = { if (it.length <= 12) { draft = it; onChange(it) } },
        enabled = enabled,
        colors = OutlinedTextFieldDefaults.colors(disabledTextColor = MaterialTheme.colorScheme.onSurface, disabledBorderColor = MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.heightIn(min = 56.dp).semantics { contentDescription = label },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (last) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }, onDone = { focus.clearFocus() }),
    )
}

@Composable
fun RestBar(workout: Workout, vm: TrainingViewModel) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(workout.restEndsAt, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            now = System.currentTimeMillis()
            val deadline = workout.restEndsAt
            while (deadline != null && now < deadline) {
                delay(250)
                now = System.currentTimeMillis()
            }
        }
    }
    val seconds = (((workout.restEndsAt ?: now) - now + 999) / 1000).coerceAtLeast(0)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(if (workout.restEndsAt == null) "Rest timer" else if (seconds == 0L) "Ready for your next set" else "Rest", style = MaterialTheme.typography.labelMedium)
                Text(if (workout.restEndsAt != null) "%d:%02d".format(seconds / 60, seconds % 60) else "1:30", style = MaterialTheme.typography.titleLarge)
            }
            if (seconds > 0) {
                TextButton(onClick = { vm.rest(workout.id, (workout.restEndsAt ?: now) + 30_000) }) { Text("+30s") }
                TextButton(onClick = { vm.rest(workout.id, null) }) { Text("Skip") }
            } else TextButton(onClick = { vm.rest(workout.id, System.currentTimeMillis() + 90_000) }) { Text("Start") }
        }
    }
}
