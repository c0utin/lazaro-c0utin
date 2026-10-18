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
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Info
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.stateDescription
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
    val progress = remember(data, ids) { data.exerciseProgress(ids) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Button(onClick = { data.active?.let { vm.openWorkout(it.id) } ?: vm.startWorkout() }, enabled = ready,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                Text(if (data.active == null) "Start workout" else "Resume workout", Modifier.padding(start = 8.dp))
                data.active?.let { Text(" · ${data.workoutSets(it.id).count { set -> set.completed }} sets", style = MaterialTheme.typography.labelMedium) }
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
            MetricGrid(listOf("Sessions" to completed.size.toString(), "Working sets" to sets.size.toString(), "Volume · kg" to compact(tonnage(sets)), "Training days" to completed.map { day(it.startedAt) }.distinct().size.toString()))
        }
        item {
            AnalyticsCard("Activity", "28 days") {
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
            AnalyticsCard("Volume", "${if (range == 0) "Monthly" else "Weekly"} · kg × reps") { TrendChart(points, "kg", zeroBaseline = true) }
        }
        if (muscles.isEmpty()) item { Text("No completed sessions in this period.", style = MaterialTheme.typography.bodyMedium) }
        else item {
            AnalyticsCard("Muscle balance", "Weighted sets") {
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
        item { ProgressionCard(progress, onExercise) }
        item { SectionHeading("Recent sessions") }
        items(completed.take(3), key = { it.id }) { WorkoutCard(it, data) { vm.openWorkout(it.id) } }
        item { AnalyticsHelp() }
    }
}

private fun rate(value: Double) = "${if (value > 0) "+" else ""}${number(value)}%"

@Composable
private fun rateColor(value: Double?) = when {
    value == null || abs(value) < 0.5 -> MaterialTheme.colorScheme.onSurfaceVariant
    value > 0 -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.error
}

/** Strength progression per muscle (diverging bars) or per exercise (sparklines), over the selected period. */
@Composable
fun ProgressionCard(progress: List<ExerciseProgress>, onExercise: (String) -> Unit) {
    var byMuscle by rememberSaveable { mutableStateOf(true) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val muscles = remember(progress) { muscleProgress(progress) }
    AnalyticsCard("Progression", "Strength trend · % per month") {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(true to "Muscles", false to "Exercises").forEachIndexed { index, (muscleMode, label) ->
                SegmentedButton(selected = byMuscle == muscleMode, onClick = { byMuscle = muscleMode; showAll = false },
                    shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(label) }
            }
        }
        if (progress.isEmpty()) { Text("No completed sessions in this period.", color = MaterialTheme.colorScheme.onSurfaceVariant); return@AnalyticsCard }
        val pending = progress.count { it.ratePerMonth == null }
        if (byMuscle) {
            if (muscles.isEmpty()) Text("Trends appear once an exercise has 2+ sessions spanning 2+ weeks.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val scale = muscles.maxOfOrNull { abs(it.ratePerMonth) }?.coerceAtLeast(1.0) ?: 1.0
            // Bars grow from a centre line only when something regressed; otherwise they use the full width.
            val diverging = muscles.any { it.ratePerMonth < 0 }
            muscles.take(if (showAll) muscles.size else 6).forEach { muscle ->
                val open = expanded == muscle.muscle
                MuscleRateRow(muscle, scale, diverging, open) { expanded = if (open) null else muscle.muscle }
                if (open) muscle.exercises.forEach { ExerciseRateRow(it, indent = true) { onExercise(it.exercise.id) } }
            }
            if (muscles.size > 6) TextButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showAll) "Show fewer" else "Show all ${muscles.size} muscles")
            }
        } else {
            progress.take(if (showAll) progress.size else 6).forEach { ExerciseRateRow(it) { onExercise(it.exercise.id) } }
            if (progress.size > 6) TextButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showAll) "Show fewer" else "Show all ${progress.size} exercises")
            }
        }
        if (pending > 0) Text("${quantity(pending, "exercise")} without a trend yet: needs 2+ sessions spanning 2+ weeks.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MuscleRateRow(muscle: MuscleProgress, scale: Double, diverging: Boolean, open: Boolean, onClick: () -> Unit) {
    val color = rateColor(muscle.ratePerMonth)
    val track = MaterialTheme.colorScheme.outlineVariant
    val label = muscleLabels[muscle.muscle] ?: muscle.muscle
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
        .semantics(mergeDescendants = true) {
            contentDescription = "$label, ${rate(muscle.ratePerMonth)} per month, from ${quantity(muscle.exercises.size, "exercise")}"
            stateDescription = if (open) "Expanded" else "Collapsed"
        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(0.9f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        Canvas(Modifier.weight(1.4f).height(14.dp)) {
            val center = if (diverging) size.width / 2 else 0f
            drawLine(track, Offset(center, 0f), Offset(center, size.height), 1.dp.toPx())
            val length = (abs(muscle.ratePerMonth) / scale).toFloat() * (size.width - center - 2.dp.toPx())
            val left = if (muscle.ratePerMonth >= 0) center else center - length
            drawRoundRect(color, Offset(left, size.height * 0.2f), androidx.compose.ui.geometry.Size(length.coerceAtLeast(2.dp.toPx()), size.height * 0.6f),
                androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        }
        Text(rate(muscle.ratePerMonth), Modifier.widthIn(min = 52.dp), style = MaterialTheme.typography.labelLarge, color = color, textAlign = TextAlign.End)
    }
}

@Composable
private fun ExerciseRateRow(progress: ExerciseProgress, indent: Boolean = false, onClick: () -> Unit) {
    val value = progress.ratePerMonth
    val color = rateColor(value)
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
        .padding(start = if (indent) 16.dp else 0.dp).semantics(mergeDescendants = true) {
            contentDescription = "${progress.exercise.name}, ${value?.let { "${rate(it)} per month" } ?: "not enough history for a trend"}"
        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(progress.exercise.name, style = if (indent) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall, maxLines = 1)
            val latest = progress.points.lastOrNull()?.value
            Text(when {
                latest == null -> "No loaded sets"
                progress.bodyweight -> "${latest.toInt()} reps best"
                else -> "${number(latest)} kg e1RM"
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Sparkline(progress.points.map { it.value }, color, Modifier.width(72.dp).height(26.dp))
        Text(value?.let(::rate) ?: "—", Modifier.widthIn(min = 52.dp), style = MaterialTheme.typography.labelLarge, color = color, textAlign = TextAlign.End)
    }
}

@Composable
private fun Sparkline(values: List<Double>, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val low = values.min()
        val span = (values.max() - low).takeIf { it > 0 } ?: 1.0
        val inset = 3.dp.toPx()
        val points = values.mapIndexed { i, v ->
            Offset(if (values.size == 1) size.width / 2 else inset + i * (size.width - inset * 2) / values.lastIndex,
                if (values.size == 1 || values.max() == low) size.height / 2 else inset + ((values.max() - v) / span).toFloat() * (size.height - inset * 2))
        }
        if (points.size > 1) drawPath(Path().apply { moveTo(points[0].x, points[0].y); points.drop(1).forEach { lineTo(it.x, it.y) } }, color, style = Stroke(1.75.dp.toPx()))
        drawCircle(color, 2.5.dp.toPx(), points.last())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseDetailScreen(exercise: Exercise, data: TrainingData, onWorkout: (String) -> Unit) {
    val insights = remember(data, exercise.id) { ExerciseInsights(data.exerciseResults(exercise.id)) }
    LazyColumn(modifier = Modifier.testTag("exercise-insights"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        item { MetricGrid(listOf("Est. 1RM · kg" to (insights.best?.set?.e1rm?.let(::number) ?: "—"), "Heaviest · kg" to (insights.heaviest?.set?.load?.let(::number) ?: "—"), "Working sets" to insights.results.size.toString(), "Last trained" to (insights.sessions.lastOrNull()?.workout?.startedAt?.let { shortDate(it) } ?: "—"))) }
        insights.best?.let { best -> item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.EmojiEvents, "Best set by estimated 1RM", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                Text("${best.set.weight} kg × ${best.set.reps}", style = MaterialTheme.typography.titleMedium)
                Text(shortDate(best.workout.startedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } }
        item {
            AnalyticsCard("Strength", "Session-best e1RM") {
                TrendChart(insights.sessions.map { PlotPoint(it.workout.startedAt, it.set.e1rm, dateLabel(it.workout.startedAt)) }, "kg")
                if (insights.sessions.size >= 2) {
                    val delta = insights.sessions.last().set.e1rm - insights.sessions.first().set.e1rm
                    Text("${if (delta > 0) "+" else ""}${number(delta)} kg since first session", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item {
            SectionHeading("Best by reps")
            if (LocalDensity.current.fontScale <= 1.4f) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                listOf("Reps" to 0.5f, "Kg" to 1f, "e1RM" to 1f, "Date" to 1f).forEach { (label, width) ->
                    Text(label, Modifier.weight(width), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (insights.results.isEmpty()) item { Text("No completed working sets.", style = MaterialTheme.typography.bodyMedium) }
        items(insights.byReps.entries.toList(), key = { "reps-${it.key}" }) { (reps, result) ->
            Surface(onClick = { onWorkout(result.workout.id) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                if (LocalDensity.current.fontScale > 1.4f) Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Text("$reps reps", style = MaterialTheme.typography.titleMedium); Text(shortDate(result.workout.startedAt), style = MaterialTheme.typography.bodySmall) }
                    Column(horizontalAlignment = Alignment.End) { Text("${result.set.weight} kg", style = MaterialTheme.typography.titleMedium); Text("${number(result.set.e1rm)} e1RM", style = MaterialTheme.typography.bodySmall) }
                } else Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(reps.toString(), Modifier.weight(0.5f), style = MaterialTheme.typography.bodyMedium)
                    Text(result.set.weight, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(number(result.set.e1rm), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(shortDate(result.workout.startedAt), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { SectionHeading("Sessions") }
        items(insights.sessions.asReversed(), key = { it.workout.id }) { result ->
            WorkoutCard(result.workout, data) { onWorkout(result.workout.id) }
        }
        item { AnalyticsHelp() }
    }
}

@Composable
fun MetricGrid(values: List<Pair<String, String>>) {
    val columns = if (LocalDensity.current.fontScale > 1.4f) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        values.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, value) ->
                    Surface(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalyticsCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("${number(active.y)} $unit", style = MaterialTheme.typography.titleLarge)
        Text(active.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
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
    Text("${number(minimum)}–${number(maximum)} $unit", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
