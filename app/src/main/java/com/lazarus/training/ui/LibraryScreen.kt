package com.lazarus.training.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lazarus.training.data.Exercise
import com.lazarus.training.data.muscleGroups
import com.lazarus.training.data.muscleSummary

@Composable
fun LibraryScreen(
    exercises: List<Exercise>,
    onCreate: (String, String) -> Unit,
    selected: Set<String> = emptySet(),
    onDetails: ((Exercise) -> Unit)? = null,
    onPick: ((Exercise) -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(false) }
    val filtered = exercises.filter { it.name.contains(query, true) || it.muscleSummary().contains(query, true) }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SectionHeading(if (onPick == null) "Your exercise library" else "Add an exercise", "Search by exercise or muscle. Everything is available offline.")
        }
        item {
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Search exercises") }, leadingIcon = { Icon(Icons.Rounded.Search, null) })
        }
        item {
            TextButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, null); Text("Create exercise", Modifier.padding(start = 8.dp)) }
        }
        if (filtered.isEmpty()) item { Text("No matches. Try another name or create your own exercise.", Modifier.padding(12.dp)) }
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
        onCreate = { name, muscle -> onCreate(name, muscle); creating = false },
        existingNames = exercises.map { it.name },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateExerciseDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit, existingNames: List<String>) {
    var name by rememberSaveable { mutableStateOf("") }
    var muscle by rememberSaveable { mutableStateOf(muscleGroups.first()) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val duplicate = existingNames.any { it.equals(name.trim(), true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create exercise") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(name, { if (it.length <= 100) name = it }, label = { Text("Exercise name") }, singleLine = true,
                    isError = duplicate, supportingText = { if (duplicate) Text("This exercise already exists.") })
                ExposedDropdownMenuBox(expanded, { expanded = it }) {
                    OutlinedTextField(muscle, {}, readOnly = true, label = { Text("Primary muscle") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable))
                    ExposedDropdownMenu(expanded, { expanded = false }) {
                        muscleGroups.forEach { group -> DropdownMenuItem(text = { Text(group) }, onClick = { muscle = group; expanded = false }) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(name.trim(), muscle) }, enabled = name.isNotBlank() && !duplicate) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
