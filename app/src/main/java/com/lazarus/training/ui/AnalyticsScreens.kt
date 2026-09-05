package com.lazarus.training.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lazarus.training.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

private fun compact(value: Double) = if (value >= 10000) "${number(value / 1000)}k" else number(value)
private fun day(timestamp: Long) = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalyticsHome(data: TrainingData, vm: TrainingViewModel, ready: Boolean, onExercise: (String) -> Unit) {
    var range by rememberSaveable { mutableIntStateOf(28) }
    var allMuscles by rememberSaveable { mutableStateOf(false) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { today = LocalDate.now(); delay(60_000) }
        }
    }
    val completed = remember(data.workouts, range, today) { data.workouts.filter { it.completedAt != null && (range == 0 || day(it.startedAt) >= today.minusDays(range.toLong() - 1)) && day(it.startedAt) <= today }.sortedByDescending { it.startedAt } }
    val ids = completed.map { it.id }.toSet()
    val entries = data.entries.filter { it.workoutId in ids }.map { it.id }.toSet()
    val sets = data.sets.filter { it.entryId in entries && it.isWorkingResult() }
    val activity = remember(data, today) { data.activity(84, today) }
    val muscles = remember(data, ids) {
        val totals = mutableMapOf<String, Double>()
        completed.forEach { w -> muscleVolume(data, w.id).forEach { (name, value) -> totals[name] = (totals[name] ?: 0.0) + value } }
        totals.entries.sortedByDescending { it.value }
    }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            Surface(color = TrainingInk, contentColor = Color.White, shape = RoundedCornerShape(28.dp)) {
                Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("TRAINING LOG", style = MaterialTheme.typography.labelSmall, color = TrainingLime)
                        Icon(Icons.Rounded.FitnessCenter, null, tint = TrainingLime)
                    }
                    Text(if (data.active != null) "Back to work." else "${data.workouts.count { it.completedAt != null }} sessions.\nYour work, recorded.", style = MaterialTheme.typography.headlineLarge)
                    if (data.active != null) Text("${data.workoutSets(data.active!!.id).count { it.completed }} sets checked · workout in progress", color = Color(0xFFBECAB4))
                    Button(onClick = { data.active?.let { vm.openWorkout(it.id) } ?: vm.startWorkout() }, enabled = ready,
                        colors = ButtonDefaults.buttonColors(containerColor = TrainingLime, contentColor = TrainingInk),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Text(if (data.active == null) "Start workout" else "Resume workout", Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(28 to "4 weeks", 84 to "12 weeks", 0 to "All time").forEach { (days, label) ->
                    FilterChip(selected = range == days, onClick = { range = days }, label = { Text(label) })
                }
            }
        }
        item {
            MetricGrid(listOf("SESSIONS" to completed.size.toString(), "WORKING SETS" to sets.size.toString(), "VOLUME · KG" to compact(tonnage(sets)), "TRAINING DAYS" to completed.map { day(it.startedAt) }.distinct().size.toString()))
        }
        item {
            AnalyticsCard("Show up. Stack days.", "Last 28 days · filled squares are training days") {
                val recent = activity.takeLast(28)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    recent.chunked(7).forEach { week ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            week.forEach { d ->
                                Box(Modifier.weight(1f).aspectRatio(1f).background(if (d.sessions > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
                                    .semantics { contentDescription = "${d.date}: ${d.sessions} sessions" }, contentAlignment = Alignment.Center) {
                                    Text(d.date.dayOfMonth.toString(), color = if (d.sessions > 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            val points = if (range == 0) data.monthlyActivity(today).map { month ->
                PlotPoint(month.date.toEpochDay(), month.volume, month.date.format(DateTimeFormatter.ofPattern("MMM yy")))
            } else activity.takeLast(range).chunked(7).map { week ->
                PlotPoint(week.first().date.toEpochDay(), week.sumOf { it.volume }, week.first().date.format(DateTimeFormatter.ofPattern("d MMM")))
            }
            AnalyticsCard("Volume over time", "${if (range == 0) "Monthly" else "Weekly"} totals · kg × reps · tap a point") { TrendChart(points, "kg", zeroBaseline = true) }
        }
        item { SectionHeading("Muscle balance", "Weighted working sets in the selected period") }
        if (muscles.isEmpty()) item { InfoCard("Your first data point", "Finish a workout to see volume, muscle balance and exercise trends. Everything is calculated on this device.") }
        else item {
            AnalyticsCard("Where the work went", "Secondary muscles use their saved contribution weights.") {
                muscles.take(if (allMuscles) muscles.size else 6).forEach { (name, value) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(muscleLabels[name] ?: name, style = MaterialTheme.typography.bodyMedium)
                            Text(number(value), style = MaterialTheme.typography.labelLarge)
                        }
                        LinearProgressIndicator(progress = { (value / muscles.first().value).toFloat() }, modifier = Modifier.fillMaxWidth().height(5.dp), drawStopIndicator = {})
                    }
                }
                if (muscles.size > 6) TextButton(onClick = { allMuscles = !allMuscles }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (allMuscles) "Show fewer muscles" else "Show all ${muscles.size} muscle groups")
                }
            }
        }
        item { SectionHeading("Exercise insights", "Open an exercise to inspect its progress") }
        val trained = completed.flatMap { data.entriesFor(it.id) }.map { it.exerciseId }.distinct()
        items(trained.take(6), key = { "exercise-$it" }) { id ->
            data.exercises.find { it.id == id }?.let { exercise ->
                Surface(onClick = { onExercise(id) }, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(exercise.name, style = MaterialTheme.typography.titleMedium)
                            Text(exercise.muscleSummary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, "View exercise")
                    }
                }
            }
        }
        item { SectionHeading("Recent sessions", "Open a session to review its sets") }
        items(completed.take(3), key = { it.id }) { WorkoutCard(it, data) { vm.openWorkout(it.id) } }
        item { Text("Only completed sessions and valid working sets contribute to analytics. Warm-ups and unchecked sets are excluded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseDetailScreen(exercise: Exercise, data: TrainingData, onWorkout: (String) -> Unit) {
    val insights = remember(data, exercise.id) { ExerciseInsights(data.exerciseResults(exercise.id)) }
    LazyColumn(modifier = Modifier.testTag("exercise-insights"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("EXERCISE / PROGRESS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(exercise.name, style = MaterialTheme.typography.displaySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    exercise.contributions().forEach { group ->
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(50)) {
                            Text("${muscleLabels[group.muscleGroup]}${if (group.priority == "secondary") " · ½" else ""}", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        item { MetricGrid(listOf("BEST EST. 1RM · KG" to (insights.best?.set?.e1rm?.let(::number) ?: "—"), "HEAVIEST · KG" to (insights.heaviest?.set?.load?.let(::number) ?: "—"), "WORKING SETS" to insights.results.size.toString(), "LAST TRAINED" to (insights.sessions.lastOrNull()?.workout?.startedAt?.let { day(it).format(DateTimeFormatter.ofPattern("d MMM yyyy")) } ?: "—"))) }
        insights.best?.let { best -> item {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("YOUR BENCHMARK", style = MaterialTheme.typography.labelSmall)
                    Text("${best.set.weight} kg × ${best.set.reps}", style = MaterialTheme.typography.headlineLarge)
                    Text("${dateLabel(best.workout.startedAt)} · best by estimated 1RM", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } }
        item {
            AnalyticsCard("Strength, over time", "Each session's best estimated 1RM · tap a point") {
                TrendChart(insights.sessions.map { PlotPoint(it.workout.startedAt, it.set.e1rm, dateLabel(it.workout.startedAt)) }, "kg")
                if (insights.sessions.size >= 2) {
                    val delta = insights.sessions.last().set.e1rm - insights.sessions.first().set.e1rm
                    Text("${if (delta > 0) "+" else ""}${number(delta)} kg from first to latest session", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Text("Epley estimate, not a tested max. Higher rep counts are less reliable. Bodyweight is not included in the load.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { SectionHeading("Best by reps", "Heaviest completed working set at each rep count") }
        if (insights.results.isEmpty()) item { InfoCard("No working sets yet", "Finish a session with this exercise to establish your first benchmark.") }
        items(insights.byReps.entries.toList(), key = { "reps-${it.key}" }) { (reps, result) ->
            Surface(onClick = { onWorkout(result.workout.id) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Text("$reps reps", style = MaterialTheme.typography.titleMedium); Text(dateLabel(result.workout.startedAt), style = MaterialTheme.typography.bodySmall) }
                    Column(horizontalAlignment = Alignment.End) { Text("${result.set.weight} kg", style = MaterialTheme.typography.titleMedium); Text("${number(result.set.e1rm)} kg e1RM", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
        }
        item { SectionHeading("Session history", "Tap a session for the complete workout") }
        items(insights.sessions.asReversed(), key = { it.workout.id }) { result ->
            WorkoutCard(result.workout, data) { onWorkout(result.workout.id) }
        }
    }
}

@Composable
fun MetricGrid(values: List<Pair<String, String>>) {
    val columns = if (LocalDensity.current.fontScale > 1.4f) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        values.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, value) ->
                    Surface(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AnalyticsCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionHeading(title, subtitle)
            content()
        }
    }
}

data class PlotPoint(val x: Long, val y: Double, val label: String)
@Composable
fun TrendChart(points: List<PlotPoint>, unit: String, zeroBaseline: Boolean = false) {
    if (points.isEmpty()) { Text("No completed sessions yet.", color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    var selected by remember(points) { mutableIntStateOf(points.lastIndex) }
    val primary = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val minimum = if (zeroBaseline) 0.0 else points.minOf { it.y } * 0.95
    val maximum = maxOf(points.maxOf { it.y }, minimum + 1)
    fun fraction(index: Int): Float = if (points.size == 1) 0.5f else if (points.last().x == points.first().x) index.toFloat() / points.lastIndex else ((points[index].x - points.first().x).toDouble() / (points.last().x - points.first().x)).toFloat()
    val active = points[selected]
    Text("${number(active.y)} $unit", style = MaterialTheme.typography.headlineMedium)
    Text(active.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    Text("${number(maximum)} $unit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Canvas(Modifier.fillMaxWidth().height(148.dp).semantics {
        contentDescription = "${points.size} points. Selected: ${active.label}, ${number(active.y)} $unit. Range ${number(minimum)} to ${number(maximum)} $unit."
        customActions = listOf(
            CustomAccessibilityAction("Previous point") { if (selected > 0) { selected--; true } else false },
            CustomAccessibilityAction("Next point") { if (selected < points.lastIndex) { selected++; true } else false },
        )
    }.pointerInput(points) {
        detectTapGestures { tap -> selected = points.indices.minBy { abs((8.dp.toPx() + fraction(it) * (size.width - 16.dp.toPx())) - tap.x) } }
    }) {
        val inset = 8.dp.toPx()
        val locations = points.indices.map { i -> Offset(inset + fraction(i) * (size.width - inset * 2), inset + ((maximum - points[i].y) / (maximum - minimum)).toFloat() * (size.height - inset * 2)) }
        listOf(inset, size.height / 2, size.height - inset).forEach { y -> drawLine(grid, Offset(inset, y), Offset(size.width - inset, y), 1.dp.toPx()) }
        if (locations.size > 1) {
            val line = Path().apply { moveTo(locations.first().x, locations.first().y); locations.drop(1).forEach { lineTo(it.x, it.y) } }
            val area = Path().apply { addPath(line); lineTo(locations.last().x, size.height - inset); lineTo(locations.first().x, size.height - inset); close() }
            drawPath(area, Brush.verticalGradient(listOf(primary.copy(alpha = 0.2f), Color.Transparent)))
            drawPath(line, primary, style = Stroke(width = 2.5.dp.toPx()))
        }
        locations.forEachIndexed { index, point -> drawCircle(primary, if (index == selected) 5.dp.toPx() else 2.5.dp.toPx(), point) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(points.first().label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        if (points.size > 1) Text(points.last().label, style = MaterialTheme.typography.labelSmall)
    }
    Text("Range ${number(minimum)}–${number(maximum)} $unit", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
