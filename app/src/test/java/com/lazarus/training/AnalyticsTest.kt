package com.lazarus.training

import com.lazarus.training.data.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AnalyticsTest {
    private val old = Workout("old", "Workout", 1000, 2000)
    private val current = Workout("now", "Workout", 3000)
    private val oldEntry = WorkoutExercise("old-entry", "old", "e", 0)
    private val currentEntry = WorkoutExercise("entry", "now", "e", 0)
    private val previous = WorkoutSet("previous", oldEntry.id, 0, "60", "10", completed = true)
    private val candidate = WorkoutSet("candidate", currentEntry.id, 0, "65", "10")
    private fun data(vararg sets: WorkoutSet) = TrainingData(listOf(Exercise("e", "Bench", "Chest")), listOf(old, current), listOf(oldEntry, currentEntry), sets.toList())

    @Test fun recordRequiresStrictImprovementAndExistingBaseline() {
        assertEquals(listOf("Estimated 1RM", "Heaviest weight", "10-rep best"), data(previous, candidate).recordsFor(candidate))
        assertTrue(data(previous, candidate).recordsFor(candidate.copy(weight = "60")).isEmpty())
        assertTrue(data(candidate).recordsFor(candidate).isEmpty())
    }
    @Test fun warmupsDraftsAndInvalidSetsNeverSetRecords() {
        assertTrue(data(previous).recordsFor(candidate.copy(warmup = true)).isEmpty())
        assertTrue(data(previous).recordsFor(candidate.copy(reps = "")).isEmpty())
        val dirty = data(previous.copy(completed = false), candidate.copy(completed = true), previous.copy(id = "warm", warmup = true, weight = "999"), previous.copy(id = "bad", weight = "bad"))
        assertTrue(dirty.exerciseResults("e").isEmpty())
    }
    @Test fun earlierCompletedSetsInCurrentWorkoutPreventRepeatedTies() {
        val checked = candidate.copy(id = "checked", completed = true)
        assertTrue(data(previous, checked, candidate).recordsFor(candidate).isEmpty())
    }
    @Test fun recordsAreExerciseSpecific() {
        val other = WorkoutExercise("other", old.id, "other-exercise", 1)
        val source = data(previous, candidate).let { it.copy(entries = it.entries + other, sets = it.sets + previous.copy(id = "heavy", entryId = other.id, weight = "200")) }
        assertEquals(3, source.recordsFor(candidate).size)
    }
    @Test fun bodyweightCanSetRepRecordsWithoutInventingWeight() {
        val before = previous.copy(weight = "0", reps = "8")
        val next = candidate.copy(weight = "0", reps = "10")
        assertEquals(listOf("Bodyweight reps"), data(before, next).recordsFor(next))
        assertEquals(0.0, next.e1rm, 0.0)
    }
    @Test fun previousRowsSeparateWarmupsAndKeepUncheckedGaps() {
        val warm = previous.copy(id = "warm", position = 0, warmup = true, weight = "20")
        val first = previous.copy(position = 1)
        val gap = previous.copy(id = "gap", position = 2, completed = false)
        val third = previous.copy(id = "third", position = 3, weight = "50")
        val currentWarm = candidate.copy(id = "current-warm", position = 0, warmup = true)
        val currentFirst = candidate.copy(position = 1)
        val currentSecond = candidate.copy(id = "second", position = 2)
        val currentThird = candidate.copy(id = "third-now", position = 3)
        val source = data(warm, first, gap, third, currentWarm, currentFirst, currentSecond, currentThird)
        assertEquals("warm", source.previousSetFor(currentWarm)?.set?.id)
        assertEquals("previous", source.previousSetFor(currentFirst)?.set?.id)
        assertNull(source.previousSetFor(currentSecond))
        assertEquals("third", source.previousSetFor(currentThird)?.set?.id)
        val prefill = source.previousSets("e", "now")
        assertEquals(listOf("60", "", "50"), prefill.map { it.weight })
    }
    @Test fun previousComparisonNeverUsesALaterSession() {
        val future = old.copy(id = "future", startedAt = 4000, completedAt = 5000)
        val source = data(previous, candidate).let { it.copy(workouts = it.workouts + future, entries = it.entries + oldEntry.copy(id = "future-entry", workoutId = "future"), sets = it.sets + previous.copy(id = "future-set", entryId = "future-entry", weight = "200")) }
        assertEquals("previous", source.previousSetFor(candidate)?.set?.id)
        assertEquals("previous", source.previousSets("e", "now").single().id)
    }
    @Test fun insightsGroupEachSessionAndRepCountAndRankByEstimatedStrength() {
        val heavier = previous.copy(id = "heavy", weight = "70", reps = "1", position = 1)
        val source = data(previous, heavier, candidate.copy(completed = true))
        val stats = ExerciseInsights(source.exerciseResults("e"))
        assertEquals("previous", stats.best?.set?.id) // 80kg e1RM beats a 70kg single
        assertEquals("heavy", stats.heaviest?.set?.id)
        assertEquals(1, stats.sessions.size)
        assertEquals(setOf(1, 10), stats.byReps.keys)
        assertEquals(2, stats.results.size) // active session excluded
    }
    @Test fun emptyAnalyticsAreWellDefined() {
        val insights = ExerciseInsights(emptyList())
        assertNull(insights.best)
        assertTrue(insights.byReps.isEmpty())
        assertEquals(28, TrainingData().activity(28).size)
        assertEquals(0, TrainingData().activity(28).sumOf { it.sessions })
    }
    @Test fun allTimeMonthlyActivityPreservesEmptyMonthsAndOldHistory() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 9, 5)
        val timestamp = LocalDate.of(2026, 6, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val source = data(previous).copy(workouts = listOf(old.copy(startedAt = timestamp, completedAt = timestamp + 1000)))
        val months = source.monthlyActivity(today, zone)
        assertEquals(4, months.size)
        assertEquals(listOf(1, 0, 0, 0), months.map { it.sessions })
        assertEquals(600.0, months.sumOf { it.volume }, 0.0)
    }
    @Test fun activityUsesLocalDatesAndExcludesActiveSessions() {
        val zone = ZoneId.of("America/Sao_Paulo")
        val date = LocalDate.of(2026, 9, 5)
        val timestamp = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val source = data(previous, candidate).copy(workouts = listOf(old.copy(startedAt = timestamp, completedAt = timestamp + 1000), current.copy(startedAt = timestamp)))
        val days = source.activity(28, date, zone)
        assertEquals(date.minusDays(27), days.first().date)
        assertEquals(1, days.last().sessions)
        assertEquals(600.0, days.last().volume, 0.0)
        assertEquals(0, days.dropLast(1).sumOf { it.sessions })
    }

    @Test fun progressRateIsMonthlySlopeRelativeToAverageAndNeedsTwoWeeks() {
        val day = 86_400_000L
        assertEquals(10.0 / 105 * 100, progressRate(listOf(PlotValue(0, 100.0), PlotValue(30 * day, 110.0)))!!, 1e-9)
        assertEquals(-10.0 / 105 * 100, progressRate(listOf(PlotValue(0, 110.0), PlotValue(30 * day, 100.0)))!!, 1e-9)
        assertNull(progressRate(listOf(PlotValue(0, 100.0), PlotValue(13 * day, 120.0))))
        assertNull(progressRate(listOf(PlotValue(0, 100.0))))
    }
    @Test fun progressionUsesSelectedSessionsAndBodyweightReps() {
        val day = 86_400_000L
        val workouts = listOf(Workout("a", "W", 0, 1), Workout("b", "W", 30 * day, 30 * day + 1), Workout("c", "W", 60 * day, 60 * day + 1))
        val bench = Exercise("bench", "Bench", "Chest", listOf(MuscleContribution("chest", "primary", 1.0), MuscleContribution("triceps", "secondary", 0.5)))
        val dip = Exercise("dip", "Dip", "Triceps", listOf(MuscleContribution("triceps", "primary", 1.0), MuscleContribution("chest", "secondary", 0.5)))
        val entries = workouts.flatMap { listOf(WorkoutExercise("${it.id}-bench", it.id, "bench", 0), WorkoutExercise("${it.id}-dip", it.id, "dip", 1)) }
        val sets = listOf(
            // Bench e1RM 100 → 110 between a and b; the 0 kg set is ignored for a loaded exercise. c is outside the selection.
            WorkoutSet("a1", "a-bench", 0, "100", "1", completed = true), WorkoutSet("a2", "a-bench", 1, "0", "30", completed = true),
            WorkoutSet("b1", "b-bench", 0, "110", "1", completed = true), WorkoutSet("c1", "c-bench", 0, "50", "1", completed = true),
            WorkoutSet("da", "a-dip", 0, "0", "10", completed = true), WorkoutSet("db", "b-dip", 0, "0", "12", completed = true),
        )
        val progress = TrainingData(listOf(bench, dip), workouts, entries, sets).exerciseProgress(setOf("a", "b"))
        val benchRate = 10.0 / 105 * 100
        val dipRate = 2.0 / 11 * 100
        assertEquals(listOf("dip", "bench"), progress.map { it.exercise.id })
        assertEquals(listOf(100.0, 110.0), progress[1].points.map { it.value })
        assertTrue(progress[0].bodyweight)
        assertEquals(dipRate, progress[0].ratePerMonth!!, 1e-9)
        val muscles = muscleProgress(progress).associateBy { it.muscle }
        // Two sessions each; primary weight 1.0, secondary 0.5.
        assertEquals((benchRate * 2 + dipRate * 1) / 3, muscles.getValue("chest").ratePerMonth, 1e-9)
        assertEquals((dipRate * 2 + benchRate * 1) / 3, muscles.getValue("triceps").ratePerMonth, 1e-9)
        assertEquals(listOf("bench", "dip"), muscles.getValue("chest").exercises.map { it.exercise.id })
    }
}
