package com.lazarus.training.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.lazarus.training.data.Exercise
import com.lazarus.training.data.MuscleContribution
import com.lazarus.training.data.muscleLabels
import com.lazarus.training.data.muscleSummary

@Composable
fun LibraryScreen(
    exercises: List<Exercise>,
    onCreate: (String, List<MuscleContribution>) -> Unit,
    selected: Set<String> = emptySet(),
    onDetails: ((Exercise) -> Unit)? = null,
    onPick: ((Exercise) -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(false) }
    val filtered = exercises.filter { it.name.contains(query, true) || it.muscleSummary().contains(query, true) }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            if (onPick != null) SectionHeading("Add an exercise")
        }
        item {
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Search exercises") }, leadingIcon = { Icon(Icons.Rounded.Search, null) })
        }
        item {
            TextButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, null); Text("Create exercise", Modifier.padding(start = 8.dp)) }
        }
        if (filtered.isEmpty()) item { Text("No matching exercises.", Modifier.padding(12.dp)) }
        items(filtered, key = { it.id }) { exercise ->
            val added = exercise.id in selected
            ListItem(
                headlineContent = { Text(exercise.name) },
                supportingContent = { Text(exercise.muscleSummary()) },
                trailingContent = {
                    if (onPick != null) Icon(if (added) Icons.Rounded.Check else Icons.Rounded.Add, if (added) "Already added" else null)
                },
                modifier = Modifier.heightIn(min = 72.dp).then(when {
                    onPick != null && !added -> Modifier.clickable { onPick(exercise) }
                    onPick == null && onDetails != null -> Modifier.clickable { onDetails(exercise) }
                    else -> Modifier
                }),
            )
        }
    }
    if (creating) CreateExerciseDialog(
        onDismiss = { creating = false },
        onCreate = { name, groups -> onCreate(name, groups); creating = false },
        existingNames = exercises.map { it.name },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateExerciseDialog(onDismiss: () -> Unit, onCreate: (String, List<MuscleContribution>) -> Unit, existingNames: List<String>) {
    var name by rememberSaveable { mutableStateOf("") }
    // Muscle key -> multiplier. Tapping cycles off -> 1× -> ½× -> off.
    var weights by rememberSaveable { mutableStateOf(mapOf<String, Double>()) }
    val duplicate = existingNames.any { it.equals(name.trim(), true) }
    val hasPrimary = weights.containsValue(1.0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create exercise") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { if (it.length <= 100) name = it }, label = { Text("Exercise name") }, singleLine = true,
                    isError = duplicate, supportingText = { if (duplicate) Text("This exercise already exists.") })
                Text("Muscles", style = MaterialTheme.typography.titleSmall)
                Text("Tap to cycle: 1× primary, ½× secondary, off. Muscle volume counts each set by these weights.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    muscleLabels.forEach { (key, label) ->
                        val weight = weights[key]
                        FilterChip(
                            selected = weight != null,
                            onClick = {
                                weights = when (weight) {
                                    null -> weights + (key to 1.0)
                                    1.0 -> weights + (key to 0.5)
                                    else -> weights - key
                                }
                            },
                            label = { Text(if (weight == null) label else "$label · ${if (weight == 1.0) "1×" else "½×"}") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (weight == 0.5) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = if (weight == 0.5) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            modifier = Modifier.semantics {
                                stateDescription = when (weight) { null -> "Not targeted"; 1.0 -> "Primary, 1×"; else -> "Secondary, ½×" }
                            },
                        )
                    }
                }
                if (!hasPrimary) Text("Choose at least one 1× muscle.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val groups = muscleLabels.keys.mapNotNull { key ->
                    weights[key]?.let { MuscleContribution(key, if (it == 1.0) "primary" else "secondary", it) }
                }.sortedByDescending { it.volumeMultiplier }
                onCreate(name.trim(), groups)
            }, enabled = name.isNotBlank() && !duplicate && hasPrimary) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
