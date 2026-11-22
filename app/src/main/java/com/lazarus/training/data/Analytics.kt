package com.lazarus.training.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** All statistics use validated, checked working sets. Drafts and warm-ups never count. */
fun WorkoutSet.isWorkingResult() = completed && !warmup && setError(this) == null
val WorkoutSet.load: Double get() = parseWeight(weight) ?: 0.0
val WorkoutSet.repCount: Int get() = reps.toIntOrNull() ?: 0
val WorkoutSet.e1rm: Double get() = estimatedOneRepMax(load, repCount)

data class SetResult(val set: WorkoutSet, val workout: Workout)
private val resultOrder = compareBy<SetResult>({ it.set.e1rm }, { it.set.load }, { it.set.repCount })

fun TrainingData.exerciseResults(exerciseId: String, excludingWorkout: String? = null): List<SetResult> {
    val sessions = workouts.filter { it.completedAt != null && it.id != excludingWorkout }.associateBy { it.id }
    val exerciseEntries = entries.filter { it.exerciseId == exerciseId && it.workoutId in sessions }.associateBy { it.id }
    return sets.filter { it.entryId in exerciseEntries && it.isWorkingResult() }.map {
        SetResult(it, sessions.getValue(exerciseEntries.getValue(it.entryId).workoutId))
    }.sortedWith(compareBy({ it.workout.startedAt }, { it.workout.id }, { exerciseEntries.getValue(it.set.entryId).position }, { it.set.position }, { it.set.id }))
}
fun List<SetResult>.bestResult(): SetResult? = maxWithOrNull(resultOrder)

/** Match working and warm-up ordinals separately in the last finished session before this one. */
fun TrainingData.previousSetFor(set: WorkoutSet): SetResult? {
    val entry = entries.find { it.id == set.entryId } ?: return null
    val workout = workouts.find { it.id == entry.workoutId } ?: return null
    val previousWorkout = workouts.filter { it.completedAt != null && it.id != workout.id && it.startedAt < workout.startedAt }
        .sortedWith(compareByDescending<Workout> { it.startedAt }.thenBy { it.id }).firstOrNull { previous ->
            entriesFor(previous.id).filter { it.exerciseId == entry.exerciseId }.any { e -> setsFor(e.id).any { it.completed && setError(it) == null } }
        } ?: return null
    val index = entriesFor(workout.id).filter { it.exerciseId == entry.exerciseId }.flatMap { setsFor(it.id) }
        .filter { it.warmup == set.warmup }.indexOfFirst { it.id == set.id }
    val previousSets = entriesFor(previousWorkout.id).filter { it.exerciseId == entry.exerciseId }.flatMap { setsFor(it.id) }
        .filter { it.warmup == set.warmup }
    // Preserve gaps: an unchecked previous set must not shift later comparisons up a row.
    return previousSets.getOrNull(index)?.takeIf { it.completed && setError(it) == null }?.let { SetResult(it, previousWorkout) }
}

/** Called before committing a set. First observations establish a baseline; ties are not PRs. */
fun TrainingData.recordsFor(candidate: WorkoutSet): List<String> {
    if (candidate.warmup || setError(candidate) != null) return emptyList()
    val entry = entries.find { it.id == candidate.entryId } ?: return emptyList()
    val history = exerciseResults(entry.exerciseId, entry.workoutId).map { it.set }
    val currentEntries = entriesFor(entry.workoutId).filter { it.exerciseId == entry.exerciseId }.map { it.id }.toSet()
    val prior = history + sets.filter { it.entryId in currentEntries && it.id != candidate.id && it.isWorkingResult() }
    if (prior.isEmpty()) return emptyList()
    return buildList {
        if (candidate.e1rm > prior.maxOf { it.e1rm } + 0.000001) add("Estimated 1RM")
        if (candidate.load > prior.maxOf { it.load }) add("Heaviest weight")
        val sameReps = prior.filter { it.repCount == candidate.repCount }
        if (sameReps.isNotEmpty() && candidate.load > sameReps.maxOf { it.load }) add("${candidate.repCount}-rep best")
        if (candidate.load == 0.0 && prior.any { it.load == 0.0 } && candidate.repCount > prior.filter { it.load == 0.0 }.maxOf { it.repCount }) add("Bodyweight reps")
    }
}

data class ExerciseInsights(val results: List<SetResult>) {
    val best = results.bestResult()
    val heaviest = results.maxWithOrNull(compareBy({ it.set.load }, { it.set.repCount }))
    val sessions = results.groupBy { it.workout.id }.values.mapNotNull { it.bestResult() }.sortedBy { it.workout.startedAt }
    val byReps = results.groupBy { it.set.repCount }.toSortedMap().mapValues { (_, sets) -> sets.maxBy { it.set.load } }
}

data class DayActivity(val date: LocalDate, val sessions: Int, val volume: Double)

fun TrainingData.activity(days: Int, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<DayActivity> {
    require(days > 0)
    val grouped = workouts.filter { it.completedAt != null }.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
    return (days - 1 downTo 0).map { ago ->
        val date = today.minusDays(ago.toLong())
        val sessions = grouped[date].orEmpty()
        DayActivity(date, sessions.size, sessions.sumOf { tonnage(workoutSets(it.id)) })
    }
}

/** Inclusive range of local dates. */
data class DateWindow(val start: LocalDate, val end: LocalDate) {
    init { require(!end.isBefore(start)) }
    val days: Int get() = (ChronoUnit.DAYS.between(start, end) + 1).toInt()
    val dates: List<LocalDate> get() = (0 until days).map { start.plusDays(it.toLong()) }
}

private fun Workout.date(zone: ZoneId) = Instant.ofEpochMilli(startedAt).atZone(zone).toLocalDate()
fun TrainingData.finishedIn(window: DateWindow, zone: ZoneId = ZoneId.systemDefault()) =
    workouts.filter { it.completedAt != null && it.date(zone) in window.start..window.end }

/**
 * Weighted working sets per muscle for each day in the window. [lastTrained] looks at all history up to the
 * window's end, so a muscle untouched in the window still shows when it was last hit.
 */
data class MuscleFrequency(val muscle: String, val daily: List<Double>, val lastTrained: LocalDate?) {
    val sets: Double get() = daily.sum()
    val daysTrained: Int get() = daily.count { it > 0 }
}

/** Every muscle trained before the window ends, in [muscleLabels] order. */
fun TrainingData.muscleFrequency(window: DateWindow, zone: ZoneId = ZoneId.systemDefault()): List<MuscleFrequency> {
    val daily = mutableMapOf<String, DoubleArray>()
    val last = mutableMapOf<String, LocalDate>()
    workouts.filter { it.completedAt != null && it.date(zone) <= window.end }.forEach { workout ->
        val date = workout.date(zone)
        muscleVolume(this, workout.id).forEach { (muscle, sets) ->
            if (last[muscle]?.isBefore(date) != false) last[muscle] = date
            if (date >= window.start) daily.getOrPut(muscle) { DoubleArray(window.days) }[ChronoUnit.DAYS.between(window.start, date).toInt()] += sets
        }
    }
    return muscleLabels.keys.filter { it in last }.map { MuscleFrequency(it, daily[it]?.toList() ?: List(window.days) { 0.0 }, last[it]) }
}

/** One calendar week (Monday start) of an exercise: its best working set and totals. */
data class WeekBest(val weekStart: LocalDate, val best: SetResult, val value: Double, val sets: Int, val volume: Double)

/** Week-by-week best estimated 1RM, or best reps when every set in the window was at 0 kg. Only trained weeks appear. */
data class ExerciseWeekly(val exercise: Exercise, val bodyweight: Boolean, val weeks: List<WeekBest>) {
    /** Percentage change from the first to the last trained week in the window. */
    val change: Double? get() = percent(weeks.firstOrNull()?.value, weeks.takeIf { it.size > 1 }?.last()?.value)
    /** Percentage change from the previous trained week to the latest one. */
    val lastChange: Double? get() = percent(weeks.getOrNull(weeks.size - 2)?.value, weeks.takeIf { it.size > 1 }?.last()?.value)
}

fun percent(from: Double?, to: Double?): Double? = if (from == null || to == null || from <= 0) null else (to - from) / from * 100

fun LocalDate.weekStart(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** Exercises with working sets in the window, most recently trained first. */
fun TrainingData.weeklyProgress(window: DateWindow, zone: ZoneId = ZoneId.systemDefault()): List<ExerciseWeekly> {
    val ids = finishedIn(window, zone).map { it.id }.toSet()
    return exercises.mapNotNull { exercise ->
        val results = exerciseResults(exercise.id).filter { it.workout.id in ids }
        if (results.isEmpty()) return@mapNotNull null
        val bodyweight = results.all { it.set.load == 0.0 }
        val weeks = results.groupBy { it.workout.date(zone).weekStart() }.toSortedMap().mapNotNull { (week, sets) ->
            val ranked = sets.filter { bodyweight || it.set.load > 0 }
            val best = (if (bodyweight) ranked.maxByOrNull { it.set.repCount } else ranked.bestResult()) ?: return@mapNotNull null
            WeekBest(week, best, if (bodyweight) best.set.repCount.toDouble() else best.set.e1rm, sets.size, tonnage(sets.map { it.set }))
        }
        results.last().workout.startedAt to ExerciseWeekly(exercise, bodyweight, weeks)
    }.sortedWith(compareByDescending<Pair<Long, ExerciseWeekly>> { it.first }.thenBy { it.second.exercise.name }).map { it.second }
}
