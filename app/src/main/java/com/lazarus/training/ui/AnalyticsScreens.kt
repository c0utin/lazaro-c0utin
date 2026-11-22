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
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.abs
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

private fun compact(value: Double) = if (value >= 10000) "${number(value / 1000)}k" else number(value)
private fun day(timestamp: Long) = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()

/** Today's date, refreshed while the screen is visible so a screen left open past midnight moves on. */
@Composable
fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { today = LocalDate.now(); delay(60_000) }
        }
    }
    return today
}

/** A preset number of days ending today, or a custom inclusive range when [days] is 0. */
@Stable
class RangeSelection(days: Int, custom: DateWindow? = null) {
    var days by mutableIntStateOf(days)
    var custom by mutableStateOf(custom)
    fun window(today: LocalDate): DateWindow = custom?.takeIf { days == 0 } ?: DateWindow(today.minusDays(days - 1L), today)
}

@Composable
fun rememberRange(defaultDays: Int): RangeSelection = rememberSaveable(saver = listSaver(
    save = { listOf(it.days.toLong(), it.custom?.start?.toEpochDay() ?: -1L, it.custom?.end?.toEpochDay() ?: -1L) },
    restore = { RangeSelection(it[0].toInt(), if (it[1] < 0) null else DateWindow(LocalDate.ofEpochDay(it[1]), LocalDate.ofEpochDay(it[2]))) },
)) { RangeSelection(defaultDays) }

private fun dayLabel(date: LocalDate, today: LocalDate = LocalDate.now()) =
    date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yy"))
fun windowLabel(window: DateWindow) = if (window.days == 1) dayLabel(window.start) else "${dayLabel(window.start)} – ${dayLabel(window.end)}"
private fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun utcDate(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RangeFilter(range: RangeSelection, presets: List<Pair<Int, String>>, today: LocalDate) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val window = range.window(today)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { (days, label) -> FilterChip(selected = range.days == days, onClick = { range.days = days }, label = { Text(label) }) }
            FilterChip(selected = range.days == 0, onClick = { picking = true }, label = { Text("Custom") },
                leadingIcon = { Icon(Icons.Rounded.DateRange, null, Modifier.size(18.dp)) })
        }
        Text("${windowLabel(window)} · ${quantity(window.days, "day")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (picking) {
        val state = rememberDateRangePickerState(window.start.utcMillis(), window.end.utcMillis(),
            selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today.utcMillis() })
        DatePickerDialog(onDismissRequest = { picking = false }, dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(enabled = state.selectedStartDateMillis != null, onClick = {
                    val start = utcDate(state.selectedStartDateMillis!!)
                    range.custom = DateWindow(start, state.selectedEndDateMillis?.let(::utcDate) ?: start)
                    range.days = 0
                    picking = false
                }) { Text("Apply") }
            }) {
            DateRangePicker(state, Modifier.weight(1f), title = { Text("Select dates", Modifier.padding(start = 24.dp, top = 16.dp)) })
        }
    }
}

@Composable
fun AnalyticsHome(data: TrainingData, vm: TrainingViewModel, ready: Boolean) {
    val today = rememberToday()
    val range = rememberRange(7)
    val window = range.window(today)
    val sessions = remember(data, window) { data.finishedIn(window).sortedByDescending { it.startedAt } }
    val frequency = remember(data, window) { data.muscleFrequency(window) }
    val days = remember(data, window) { data.activity(window.days, window.end) }
    val sets = remember(data, sessions) { sessions.flatMap { data.workoutSets(it.id) }.filter { it.isWorkingResult() } }
    val lastSession = data.workouts.filter { it.completedAt != null }.maxOfOrNull { day(it.startedAt) }
    LazyColumn(Modifier.testTag("overview"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Button(onClick = { data.active?.let { vm.openWorkout(it.id) } ?: vm.startWorkout() }, enabled = ready,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                Text(if (data.active == null) "Start workout" else "Resume workout", Modifier.padding(start = 8.dp))
                data.active?.let { Text(" · ${data.workoutSets(it.id).count { set -> set.completed }} sets", style = MaterialTheme.typography.labelMedium) }
            }
        }
        item { RangeFilter(range, listOf(7 to "7d", 14 to "14d", 30 to "30d", 90 to "90d"), today) }
        item {
            MetricGrid(listOf("Sessions" to sessions.size.toString(), "Working sets" to sets.size.toString(), "Volume · kg" to compact(tonnage(sets)),
                "Last session" to (lastSession?.let { ago(it, today) } ?: "—")))
        }
        item { MuscleFrequencyCard(frequency, days, window) }
        if (sessions.isNotEmpty()) {
            item { SectionHeading("Sessions in range") }
            items(sessions, key = { it.id }) { WorkoutCard(it, data) { vm.openWorkout(it.id) } }
        }
        item { AnalyticsHelp() }
    }
}

private fun ago(date: LocalDate, reference: LocalDate) = when (val d = ChronoUnit.DAYS.between(date, reference)) {
    0L -> "Today"
    1L -> "1 day ago"
    else -> "$d days ago"
}

/**
 * Per-muscle weighted sets across the window: one cell per day for windows up to 31 days, otherwise one per
 * week (or several weeks, so a row never exceeds 14 cells), counted back from the window's end. A partial
 * first bucket is drawn narrower, in proportion to its days.
 */
@Composable
private fun MuscleFrequencyCard(muscles: List<MuscleFrequency>, days: List<DayActivity>, window: DateWindow) {
    var byLastTrained by rememberSaveable { mutableStateOf(false) }
    val bucket = if (window.days <= 31) 1 else 7 * ceil(window.days / 98.0).toInt()
    val widths = (0 until window.days).reversed().chunked(bucket).map { it.size.toFloat() }.reversed()
    fun buckets(values: List<Double>) = values.reversed().chunked(bucket).map { it.sum() }.reversed()
    val perWeek = window.days > 7
    AnalyticsCard("Muscle frequency", "Weighted sets") {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(false to "Most sets", true to "Longest rest").forEachIndexed { index, (value, label) ->
                SegmentedButton(selected = byLastTrained == value, onClick = { byLastTrained = value }, shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(label) }
            }
        }
        if (muscles.isEmpty()) { Text("No finished sessions yet.", color = MaterialTheme.colorScheme.onSurfaceVariant); return@AnalyticsCard }
        val sorted = if (byLastTrained) muscles.sortedWith(compareBy<MuscleFrequency> { it.lastTrained }.thenBy { it.sets })
            else muscles.sortedWith(compareByDescending<MuscleFrequency> { it.sets }.thenByDescending { it.lastTrained })
        val cells = sorted.associate { it.muscle to buckets(it.daily) }
        val peak = cells.values.flatten().maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val trainedDays = buckets(days.map { it.sessions.toDouble() })
        val numbers = trainedDays.size <= 8
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f))
            Row(Modifier.weight(1.5f), horizontalArrangement = Arrangement.spacedBy(if (trainedDays.size > 14) 1.dp else 3.dp)) {
                trainedDays.forEachIndexed { i, sessions ->
                    // Long daily strips have no room for weekday letters; mark training days instead.
                    if (bucket == 1 && trainedDays.size > 14) Box(Modifier.weight(1f).height(4.dp).background(if (sessions > 0) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(2.dp)))
                    else {
                        val label = if (bucket == 1) window.end.minusDays((trainedDays.lastIndex - i).toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()) else ""
                        Text(label, Modifier.weight(widths[i]), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                            color = if (sessions > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (sessions > 0) FontWeight.Bold else null)
                    }
                }
            }
            Text("Sets", Modifier.width(44.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
            Text("Last", Modifier.width(36.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
        }
        sorted.forEach { muscle ->
            val label = muscleLabels[muscle.muscle] ?: muscle.muscle
            val rest = muscle.lastTrained?.let { ChronoUnit.DAYS.between(it, window.end) }
            val dim = if (muscle.sets == 0.0) 0.5f else 1f
            Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).semantics(mergeDescendants = true) {
                contentDescription = "$label: ${number(muscle.sets)} sets on ${quantity(muscle.daysTrained, "day")}, last trained ${rest?.let { "$it days" } ?: "never"} before ${dayLabel(window.end)}"
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim))
                Row(Modifier.weight(1.5f), horizontalArrangement = Arrangement.spacedBy(if (trainedDays.size > 14) 1.dp else 3.dp)) {
                    cells.getValue(muscle.muscle).forEachIndexed { i, value ->
                        val fill = if (value > 0) MaterialTheme.colorScheme.primary.copy(alpha = (0.3 + 0.7 * value / peak).toFloat()) else MaterialTheme.colorScheme.surfaceContainerHigh
                        Box(Modifier.weight(widths[i]).height(22.dp).background(fill, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                            if (numbers && value > 0) Text(number(value), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                color = if (value / peak > 0.4) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Column(Modifier.width(44.dp), horizontalAlignment = Alignment.End) {
                    Text(number(muscle.sets), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim))
                    if (perWeek) Text("${number(muscle.sets * 7 / window.days)}/wk", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Text(rest?.let { "${it}d" } ?: "—", Modifier.width(36.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(buildString {
            append(if (bucket == 1) "One cell per day" else "One cell per ${if (bucket == 7) "week" else "${bucket / 7} weeks"}")
            append(". Primary muscle = 1 set, secondary = ½. Last = days since trained")
            if (window.end != LocalDate.now()) append(", counted from ${dayLabel(window.end)}")
            append(".")
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun rate(value: Double) = "${if (value > 0) "+" else ""}${number(value)}%"

@Composable
private fun rateColor(value: Double?) = when {
    value == null || abs(value) < 0.5 -> MaterialTheme.colorScheme.onSurfaceVariant
    value > 0 -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.error
}

/** Week-by-week strength per exercise over a selectable period, filterable by muscle. */
@Composable
fun ProgressScreen(data: TrainingData, onExercise: (String) -> Unit) {
    val today = rememberToday()
    val range = rememberRange(84)
    val window = range.window(today)
    var muscle by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val all = remember(data, window) { data.weeklyProgress(window) }
    val muscles = remember(all) { all.flatMap { e -> e.exercise.contributions().map { it.muscleGroup } }.toSet().let { set -> muscleLabels.keys.filter { it in set } } }
    val shown = all.filter { e -> muscle == null || e.exercise.contributions().any { it.muscleGroup == muscle } }
    LazyColumn(Modifier.testTag("progress"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { RangeFilter(range, listOf(28 to "4w", 84 to "12w", 182 to "6m", 365 to "1y"), today) }
        if (muscles.size > 1) item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = muscle == null, onClick = { muscle = null }, label = { Text("All") })
                muscles.forEach { m -> FilterChip(selected = muscle == m, onClick = { muscle = if (muscle == m) null else m }, label = { Text(muscleLabels.getValue(m)) }) }
            }
        }
        if (shown.isEmpty()) item { Text("No finished sessions in this period.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(shown, key = { it.exercise.id }) { progress ->
            val open = expanded == progress.exercise.id
            ExerciseWeeklyCard(progress, open, { expanded = if (open) null else progress.exercise.id }) { onExercise(progress.exercise.id) }
        }
        item {
            Text("Each point is the week's best set (Monday start): estimated 1RM, or reps for bodyweight work. Change compares the first and last trained weeks in the period.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun weekLabel(week: LocalDate) = "Wk ${dayLabel(week)}"
private fun bestLabel(week: WeekBest) = "${week.best.set.weight} × ${week.best.set.reps}"

@Composable
private fun ExerciseWeeklyCard(progress: ExerciseWeekly, open: Boolean, onToggle: () -> Unit, onDetails: () -> Unit) {
    val change = progress.change
    val color = rateColor(change)
    val latest = progress.weeks.lastOrNull()
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onToggle).padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "${progress.exercise.name}, ${quantity(progress.weeks.size, "week")} trained, ${change?.let { "${rate(it)} change" } ?: "no change yet"}"
                    stateDescription = if (open) "Expanded" else "Collapsed"
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(progress.exercise.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(latest?.let { "${bestLabel(it)} · ${if (progress.bodyweight) "best reps" else "${number(it.value)} e1RM"}" } ?: "No loaded sets",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Sparkline(progress.weeks.map { it.value }, color, Modifier.width(72.dp).height(28.dp))
                Column(Modifier.widthIn(min = 56.dp), horizontalAlignment = Alignment.End) {
                    Text(change?.let(::rate) ?: "—", style = MaterialTheme.typography.labelLarge, color = color)
                    Text(quantity(progress.weeks.size, "wk"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TrendChart(progress.weeks.map { PlotPoint(it.weekStart.toEpochDay(), it.value, weekLabel(it.weekStart)) }, if (progress.bodyweight) "reps" else "kg e1RM")
                Row(Modifier.fillMaxWidth()) {
                    listOf("Week" to 1.2f, "Best set" to 1f, (if (progress.bodyweight) "Reps" else "e1RM") to 0.8f, "Sets" to 0.5f, "Δ" to 0.7f).forEach { (label, width) ->
                        Text(label, Modifier.weight(width), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (label == "Week" || label == "Best set") TextAlign.Start else TextAlign.End)
                    }
                }
                progress.weeks.indices.reversed().forEach { i ->
                    val week = progress.weeks[i]
                    val delta = percent(progress.weeks.getOrNull(i - 1)?.value, week.value)
                    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(dayLabel(week.weekStart), Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall)
                        Text(bestLabel(week), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(if (progress.bodyweight) week.best.set.reps else number(week.value), Modifier.weight(0.8f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
                        Text(week.sets.toString(), Modifier.weight(0.5f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(delta?.let(::rate) ?: "—", Modifier.weight(0.7f), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End, color = rateColor(delta))
                    }
                }
                TextButton(onClick = onDetails) { Text("Exercise details"); Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.padding(start = 4.dp).size(16.dp)) }
            }
        }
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
