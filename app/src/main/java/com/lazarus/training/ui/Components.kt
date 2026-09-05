package com.lazarus.training.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lazarus.training.data.TrainingData
import com.lazarus.training.data.Workout
import com.lazarus.training.data.tonnage
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun quantity(count: Int, noun: String): String = "$count $noun${if (count == 1) "" else "s"}"

fun dateLabel(timestamp: Long): String = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()))

fun shortDate(timestamp: Long): String {
    val date = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
    val pattern = if (date.year == java.time.LocalDate.now().year) "d MMM" else "d MMM yy"
    return date.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}

fun number(value: Double): String = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)
fun elapsed(start: Long, end: Long): String {
    val minutes = ((end - start).coerceAtLeast(0) / 60_000)
    return if (minutes < 60) "${minutes} min" else "${minutes / 60}h ${minutes % 60}m"
}

@Composable
fun SectionHeading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        subtitle?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun InfoCard(title: String, body: String, content: @Composable ColumnScope.() -> Unit = {}) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
fun WorkoutCard(workout: Workout, data: TrainingData, onClick: () -> Unit) {
    val sets = data.workoutSets(workout.id).filter { it.completed }
    val names = data.entriesFor(workout.id).mapNotNull { entry -> data.exercises.find { it.id == entry.exerciseId }?.name }
    Card(onClick = onClick, shape = RoundedCornerShape(16.dp), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(dateLabel(workout.startedAt), style = MaterialTheme.typography.titleMedium)
                Text(if (workout.completedAt == null) "In progress" else elapsed(workout.startedAt, workout.completedAt), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (workout.title != "Workout") Text(workout.title, style = MaterialTheme.typography.titleMedium)
            Text(names.joinToString(" · ").ifEmpty { "No exercises yet" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            Text("${quantity(sets.size, "set")}  ·  ${number(tonnage(sets))} kg volume", style = MaterialTheme.typography.labelLarge)
        }
    }
}
