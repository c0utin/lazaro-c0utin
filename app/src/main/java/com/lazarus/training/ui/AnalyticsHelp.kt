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
        text = { Text("Stats use valid, completed working sets from finished sessions. Warm-ups and unchecked sets are excluded.\n\nVolume = kg × reps.\n\nMuscle frequency counts weighted working sets per muscle: a primary muscle gets 1 set, a secondary ½. Cells show each day (or week, for longer ranges); Last is days since the muscle was trained.\n\nProgress shows each exercise's best set per week (Monday start) by estimated 1RM, or reps for bodyweight work. Change compares the first and last trained weeks in the period.\n\nBest sets are ranked by estimated 1RM using Epley, not a tested maximum. High-rep estimates are less reliable. Bodyweight is not included in the logged load.\n\nTap chart points to inspect values. All calculations stay on this device.") },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Got it") } })
}
