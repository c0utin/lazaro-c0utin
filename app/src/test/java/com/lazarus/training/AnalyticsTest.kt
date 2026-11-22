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

    @Test fun muscleFrequencyUsesLocalDaysWeightsAndHistoryBeforeTheWindow() {
        val zone = ZoneId.of("America/Sao_Paulo")
        val end = LocalDate.of(2026, 11, 20)
        fun at(date: LocalDate, hour: Int) = date.atTime(hour, 30).atZone(zone).toInstant().toEpochMilli()
        val bench = Exercise("bench", "Bench", "Chest", listOf(MuscleContribution("chest", "primary", 1.0), MuscleContribution("triceps", "secondary", 0.5)))
        val curl = Exercise("curl", "Curl", "Biceps")
        val workouts = listOf(
            Workout("late", "W", at(end.minusDays(2), 23), at(end.minusDays(2), 23) + 1), // already the next day in UTC
            Workout("before", "W", at(end.minusDays(10), 10), at(end.minusDays(10), 11)),
            Workout("after", "W", at(end.plusDays(1), 10), at(end.plusDays(1), 11)),
            Workout("active", "W", at(end, 10)),
        )
        val entries = listOf(WorkoutExercise("l", "late", "bench", 0), WorkoutExercise("b", "before", "curl", 0),
            WorkoutExercise("a", "after", "curl", 0), WorkoutExercise("x", "active", "bench", 0))
        val sets = listOf(
            WorkoutSet("l1", "l", 0, "60", "10", completed = true), WorkoutSet("l2", "l", 1, "60", "10", completed = true),
            WorkoutSet("l3", "l", 2, "60", "10", completed = true), WorkoutSet("lw", "l", 3, "20", "10", warmup = true, completed = true),
            WorkoutSet("lu", "l", 4, "60", "10"), WorkoutSet("b1", "b", 0, "10", "10", completed = true),
            WorkoutSet("a1", "a", 0, "10", "10", completed = true), WorkoutSet("x1", "x", 0, "60", "10", completed = true),
        )
        val window = DateWindow(end.minusDays(6), end)
        val result = TrainingData(listOf(bench, curl), workouts, entries, sets).muscleFrequency(window, zone).associateBy { it.muscle }
        assertEquals(setOf("chest", "triceps", "biceps"), result.keys)
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0, 3.0, 0.0, 0.0), result.getValue("chest").daily)
        assertEquals(1.5, result.getValue("triceps").sets, 0.0)
        assertEquals(1, result.getValue("triceps").daysTrained)
        assertEquals(end.minusDays(2), result.getValue("chest").lastTrained)
        // Trained only before the window: listed with zero sets; the session after the window is ignored.
        assertEquals(0.0, result.getValue("biceps").sets, 0.0)
        assertEquals(end.minusDays(10), result.getValue("biceps").lastTrained)
    }
    @Test fun weeklyProgressGroupsByMondayWeeksAcrossSessions() {
        val zone = ZoneId.of("UTC")
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val sunday = LocalDate.of(2026, 11, 8)
        val bench = Exercise("bench", "Bench", "Chest")
        val dip = Exercise("dip", "Dip", "Triceps")
        val days = listOf(sunday.minusDays(14), sunday, sunday.plusDays(1), sunday.plusDays(3))
        val workouts = days.mapIndexed { i, d -> Workout("w$i", "W", at(d), at(d) + 1) }
        val entries = workouts.map { WorkoutExercise("${it.id}-bench", it.id, "bench", 0) } + WorkoutExercise("w1-dip", "w1", "dip", 1) + WorkoutExercise("w3-dip", "w3", "dip", 1)
        val sets = listOf(
            WorkoutSet("old", "w0-bench", 0, "100", "10", completed = true), // outside the window
            WorkoutSet("sun", "w1-bench", 0, "60", "10", completed = true), // e1RM 80, week of 2 Nov
            WorkoutSet("mon", "w2-bench", 0, "70", "1", completed = true), // e1RM 70: heavier load but not the week's best
            WorkoutSet("wed", "w3-bench", 0, "65", "10", completed = true), // e1RM 86.67, same week as Monday
            WorkoutSet("d1", "w1-dip", 0, "0", "8", completed = true), WorkoutSet("d2", "w3-dip", 0, "0", "11", completed = true),
        )
        val window = DateWindow(sunday.minusDays(6), sunday.plusDays(3))
        val progress = TrainingData(listOf(bench, dip), workouts, entries, sets).weeklyProgress(window, zone)
        assertEquals(listOf("bench", "dip"), progress.map { it.exercise.id })
        val benchWeeks = progress[0].weeks
        assertEquals(listOf(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 9)), benchWeeks.map { it.weekStart })
        assertEquals(listOf("sun", "wed"), benchWeeks.map { it.best.set.id })
        assertEquals(listOf(1, 2), benchWeeks.map { it.sets })
        assertEquals((65 * (1 + 10 / 30.0) - 80) / 80 * 100, progress[0].change!!, 1e-9)
        assertTrue(progress[1].bodyweight)
        assertEquals(listOf(8.0, 11.0), progress[1].weeks.map { it.value })
        assertEquals(37.5, progress[1].lastChange!!, 1e-9)
    }
}
