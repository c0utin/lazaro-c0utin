package com.lazarus.training.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth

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
fun TrainingData.monthlyActivity(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<DayActivity> {
    val finished = workouts.filter { it.completedAt != null && Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() <= today }
    val grouped = finished.groupBy { YearMonth.from(Instant.ofEpochMilli(it.startedAt).atZone(zone)) }
    val end = YearMonth.from(today)
    val start = grouped.keys.minOrNull() ?: end
    return generateSequence(start) { it.plusMonths(1) }.takeWhile { it <= end }.map { month ->
        val sessions = grouped[month].orEmpty()
        DayActivity(month.atDay(1), sessions.size, sessions.sumOf { tonnage(workoutSets(it.id)) })
    }.toList()
}

fun TrainingData.activity(days: Int, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<DayActivity> {
    require(days > 0)
    val grouped = workouts.filter { it.completedAt != null }.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
    return (days - 1 downTo 0).map { ago ->
        val date = today.minusDays(ago.toLong())
        val sessions = grouped[date].orEmpty()
        DayActivity(date, sessions.size, sessions.sumOf { tonnage(workoutSets(it.id)) })
    }
}

/**
 * Strength trend for one exercise: session-best estimated 1RM, or best reps when every set is bodyweight.
 * [ratePerMonth] is the least-squares slope over 30 days as a percentage of the average level, or null
 * when fewer than two sessions span at least two weeks.
 */
data class ExerciseProgress(val exercise: Exercise, val points: List<PlotValue>, val bodyweight: Boolean) {
    val ratePerMonth: Double? = progressRate(points)
}
data class PlotValue(val time: Long, val value: Double)
data class MuscleProgress(val muscle: String, val ratePerMonth: Double, val exercises: List<ExerciseProgress>)

private const val DAY_MS = 86_400_000.0

fun progressRate(points: List<PlotValue>): Double? {
    if (points.size < 2 || points.last().time - points.first().time < 14 * DAY_MS) return null
    val xs = points.map { (it.time - points.first().time) / DAY_MS }
    val ys = points.map { it.value }
    val meanX = xs.average()
    val meanY = ys.average()
    if (meanY <= 0) return null
    val slope = xs.indices.sumOf { (xs[it] - meanX) * (ys[it] - meanY) } / xs.sumOf { (it - meanX) * (it - meanX) }
    return slope * 30 / meanY * 100
}

/** Progress per exercise trained in [workoutIds], fastest-improving first; unrated exercises last. */
fun TrainingData.exerciseProgress(workoutIds: Set<String>): List<ExerciseProgress> = exercises.mapNotNull { exercise ->
    val results = exerciseResults(exercise.id).filter { it.workout.id in workoutIds }
    if (results.isEmpty()) return@mapNotNull null
    val bodyweight = results.all { it.set.load == 0.0 }
    val points = results.filter { bodyweight || it.set.load > 0 }.groupBy { it.workout.id }.values
        .map { session -> PlotValue(session.first().workout.startedAt, session.maxOf { if (bodyweight) it.set.repCount.toDouble() else it.set.e1rm }) }
        .sortedBy { it.time }
    ExerciseProgress(exercise, points, bodyweight)
}.sortedWith(compareBy<ExerciseProgress> { it.ratePerMonth == null }.thenByDescending { it.ratePerMonth ?: 0.0 }.thenBy { it.exercise.name })

/** Each muscle's rate averages its exercises' rates, weighted by contribution multiplier × sessions. */
fun muscleProgress(progress: List<ExerciseProgress>): List<MuscleProgress> {
    val rated = progress.filter { it.ratePerMonth != null }
    val byMuscle = rated.flatMap { p -> p.exercise.contributions().map { it.muscleGroup to (p to it.volumeMultiplier) } }.groupBy({ it.first }, { it.second })
    return byMuscle.map { (muscle, items) ->
        val weight = items.sumOf { (p, multiplier) -> multiplier * p.points.size }
        val rate = items.sumOf { (p, multiplier) -> p.ratePerMonth!! * multiplier * p.points.size } / weight
        MuscleProgress(muscle, rate, items.sortedWith(compareByDescending<Pair<ExerciseProgress, Double>> { it.second }.thenByDescending { it.first.ratePerMonth }).map { it.first })
    }.sortedByDescending { it.ratePerMonth }
}
