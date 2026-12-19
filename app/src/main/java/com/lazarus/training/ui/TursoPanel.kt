package com.lazarus.training.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lazarus.training.cloud.TursoSync
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Connects this phone to your own Turso database, shared with your personal agent. */
@Composable
fun TursoPanel(sync: TursoSync, workoutCount: Int) {
    val state by sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(block: suspend () -> Unit) = scope.launch {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Sync failed. Local workouts are unchanged." }
    }
    InfoCard("Agent sync", if (state.connected) state.url else "Paste your Turso database URL and token. Your agent logs sets there, and this phone imports them. Logging here never needs a connection.") {
        if (!state.ready) return@InfoCard
        if (!state.connected) {
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Database URL") }, placeholder = { Text("libsql://name-you.turso.io") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text("Database token") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Button(onClick = { confirm = true }, enabled = !state.busy && url.isNotBlank() && token.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Connect") }
        } else {
            Button(onClick = { run { sync.sync() } }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Sync now") }
            OutlinedButton(onClick = { run { sync.disconnect() } }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Disconnect") }
        }
        if (state.status.isNotEmpty()) Text(state.status, style = MaterialTheme.typography.bodyMedium)
        state.lastSyncAt?.let { Text("Last sync: " + Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm")), style = MaterialTheme.typography.labelLarge) }
        if (state.busy) CircularProgressIndicator()
        Text("The token stays encrypted on this phone. Data in Turso is not end-to-end encrypted.", style = MaterialTheme.typography.bodySmall)
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, title = { Text("Sync with this database?") },
        text = { Text("This phone will upload its ${quantity(workoutCount, "workout")} as snapshots your agent can read, and import sets your agent logs as finished \"Muse\" workouts. It keeps ten snapshots and never deletes workouts.") },
        confirmButton = { TextButton(onClick = { confirm = false; run { sync.connect(url, token); token = "" } }) { Text("Connect and sync") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
    error?.let { AlertDialog(onDismissRequest = { error = null }, title = { Text("Agent sync") }, text = { Text(it) },
        confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } }) }
}
