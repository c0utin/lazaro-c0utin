package com.lazarus.training.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
fun AnalyticsHelp() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Icon(Icons.Rounded.Info, null); Text("How stats work") }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("Training stats") },
        text = { Text("Stats use valid, completed working sets from finished sessions. Warm-ups and unchecked sets are excluded.\n\nVolume = kg × reps. Muscle totals use each exercise's saved contribution weights.\n\nProgression is the strength trend in % per month: the slope of session-best e1RM (or reps for bodyweight work), needing 2+ sessions over 2+ weeks. Muscle rates average their exercises, weighted by contribution and sessions.\n\nBest sets are ranked by estimated 1RM using Epley, not a tested maximum. High-rep estimates are less reliable. Bodyweight is not included in the logged load.\n\nTap chart points to inspect values. All calculations stay on this device.") },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Got it") } })
}
