package com.lazarus.training.ui

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lazarus.training.cloud.CloudEvent
import com.lazarus.training.cloud.CloudViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun CloudBackupPanel(training: TrainingViewModel, workoutCount: Int, vm: CloudViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val backups by vm.backups.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmEnable by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is CloudEvent.OpenBrowser -> try {
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(event.url))
                } catch (_: Exception) { vm.browserUnavailable() }
                is CloudEvent.Restore -> training.previewCloudRestore(event.value)
            }
        }
    }
    InfoCard("Cloud backup", when {
        state.storageError -> "Cloud credentials need attention. Your local workouts are unaffected."
        !state.configured -> "The cloud server URL and WorkOS client must be configured for this build. File backup and offline training still work."
        state.user == null -> "Sign in with your existing WorkOS account to back up this device or restore a backup from another device."
        else -> state.user!!.email
    }) {
        if (state.ready && state.configured && !state.storageError) {
            if (state.user == null) {
                Button(onClick = vm::signIn, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Sign in for cloud backup") }
            } else {
                if (state.accountMismatch) Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer, shape = MaterialTheme.shapes.medium) {
                    Text("These workouts belong to another cloud account. Uploads are off. Sign into that account, or export your data before restoring a different library.", Modifier.padding(12.dp))
                }
                else if (!state.enabled) Button(onClick = { confirmEnable = true }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Enable cloud backup") }
                else {
                    Button(onClick = vm::backupNow, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Back up now") }
                    TextButton(onClick = vm::disable, enabled = !state.busy) { Text("Turn off automatic backup") }
                }
                OutlinedButton(onClick = vm::list, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Restore from cloud") }
                TextButton(onClick = vm::signOut, enabled = !state.busy) { Text("Sign out of cloud") }
            }
        }
        if (state.configured || state.storageError) {
            Text(state.status, style = MaterialTheme.typography.bodyMedium)
            state.lastBackupAt?.let { Text("Last successful backup: ${cloudDate(it)}", style = MaterialTheme.typography.labelLarge) }
            TextButton(onClick = { confirmReset = true }, enabled = !state.busy) { Text("Reset cloud connection") }
        }
        if (state.busy) CircularProgressIndicator()
        Text("Cloud backup is optional. It never gates workout logging. Backups are not end-to-end encrypted.", style = MaterialTheme.typography.bodySmall)
    }
    if (confirmEnable) AlertDialog(
        onDismissRequest = { confirmEnable = false }, title = { Text("Back up to this account?") },
        text = { Text("Associate the ${quantity(workoutCount, "workout")} on this device with ${state.user?.email.orEmpty()}?\n\nThis uploads the full local library now, after completed workouts, and periodically when connected with sufficient battery. It keeps ten snapshots per device and does not merge device data.") },
        confirmButton = { TextButton(onClick = { confirmEnable = false; vm.enable() }) { Text("Associate and enable") } },
        dismissButton = { TextButton(onClick = { confirmEnable = false }) { Text("Cancel") } },
    )
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, title = { Text("Reset cloud connection?") },
        text = { Text("This removes saved cloud sign-in and backup settings on this device. It does not delete local workouts or stored cloud snapshots. You'll need to confirm an account before uploading again.") },
        confirmButton = { TextButton(onClick = { confirmReset = false; vm.reset() }) { Text("Reset connection") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
    backups?.let { snapshots ->
        AlertDialog(onDismissRequest = vm::dismissList, title = { Text("Choose a cloud backup") },
            text = {
                if (snapshots.isEmpty()) Text("No backups found for this account. Upload from your other device first.")
                else LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(snapshots, key = { it.id }) { snapshot ->
                        Card(onClick = { vm.dismissList(); vm.select(snapshot) }) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(snapshot.deviceName, style = MaterialTheme.typography.titleMedium)
                                Text("Uploaded ${cloudDate(snapshot.uploadedAt)}")
                                Text("${quantity(snapshot.workoutCount, "workout")} · ${quantity(snapshot.setCount, "set")}")
                                Text("Data captured ${cloudDate(snapshot.createdAt)}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = vm::dismissList) { Text("Close") } })
    }
    error?.let { message -> AlertDialog(onDismissRequest = vm::dismissError, title = { Text("Cloud backup") }, text = { Text(message) },
        confirmButton = { TextButton(onClick = vm::dismissError) { Text("OK") } }) }
}

private fun cloudDate(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm"))
