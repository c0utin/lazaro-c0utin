package com.lazarus.training

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lazarus.training.data.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

class SessionEditingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "editing-${UUID.randomUUID()}.db"
    private lateinit var db: LazarusDatabase
    private lateinit var repository: TrainingRepository
    private val fixture = Backup(
        exercises = listOf(Exercise("e", "Bench", "Chest"), Exercise("curl", "Curl", "Biceps")),
        workouts = listOf(Workout("past", "Workout", 1000, 2000, notes = "Original"), Workout("active", "Workout", 3000, restEndsAt = 91000)),
        entries = listOf(WorkoutExercise("p1", "past", "e", 0), WorkoutExercise("p2", "past", "curl", 1), WorkoutExercise("a1", "active", "e", 0)),
        sets = listOf(WorkoutSet("s1", "p1", 0, "60", "10", completed = true), WorkoutSet("s2", "p2", 0, "20", "8", completed = true), WorkoutSet("a-set", "a1", 0, "62,", "")),
    )
    private fun open() { db = Room.databaseBuilder(context, LazarusDatabase::class.java, name).build(); repository = TrainingRepository(db) }
    @Before fun setup() = runBlocking { open(); repository.restore(fixture) }
    @After fun close() { db.close(); context.deleteDatabase(name) }

    @Test fun removingAnActiveExerciseCascadesOnlyItsSets() = runBlocking {
        repository.removeExercise("a1")
        val after = repository.snapshot()
        assertEquals(fixture.exercises, after.exercises)
        assertEquals(2, after.workouts.size)
        assertEquals(setOf("s1", "s2"), after.sets.map { it.id }.toSet())
        assertEquals(setOf("p1", "p2"), after.entries.map { it.id }.toSet())
        try { repository.removeExercise("p1"); fail("Finished sessions require edit mode") } catch (_: IllegalArgumentException) { }
        assertEquals(after, repository.snapshot())
    }
    @Test fun historicalDraftSurvivesReopenWithoutChangingPublishedData() = runBlocking {
        val before = repository.snapshot()
        repository.beginHistoryEdit("past")
        repository.changeHistoryEdit { it.updateSet("s1") { row -> row.copy(weight = "") } }
        db.close(); open()
        assertEquals("", repository.historyEdit()!!.draft.sets.first { it.id == "s1" }.weight)
        assertEquals(before, repository.snapshot())
        assertEquals("60", repository.backup().sets.first { it.id == "s1" }.weight)
        try { repository.saveHistoryEdit(); fail("Invalid completed set must not commit") } catch (_: IllegalArgumentException) { }
        assertEquals(before, repository.snapshot())
        assertNotNull(repository.historyEdit())
    }
    @Test fun savingAppliesOneSessionWithoutChangingDatesTimersOrOtherWorkouts() = runBlocking {
        val before = repository.snapshot()
        repository.beginHistoryEdit("past")
        repository.changeHistoryEdit { it.updateSet("s1") { row -> row.copy(weight = "65", rir = "2") }.removeExercise("p2") }
        repository.changeHistoryEdit { it.copy(workout = it.workout.copy(title = "Push", notes = "Corrected")) }
        repository.saveHistoryEdit()
        db.close(); open()
        val after = repository.snapshot()
        assertNull(repository.historyEdit())
        assertEquals("65", after.sets.first { it.id == "s1" }.weight)
        assertEquals("2", after.sets.first { it.id == "s1" }.rir)
        assertFalse(after.entries.any { it.id == "p2" })
        assertFalse(after.sets.any { it.id == "s2" })
        val updated = after.workouts.first { it.id == "past" }
        assertEquals(1000L, updated.startedAt)
        assertEquals(2000L, updated.completedAt)
        assertNull(updated.restEndsAt)
        assertEquals("Push", updated.title)
        assertEquals("Corrected", updated.notes)
        assertEquals(before.active, after.active)
        assertEquals(before.exercises, after.exercises)
        assertEquals(before.workoutSets("active"), after.workoutSets("active"))
        assertEquals(650.0, tonnage(after.workoutSets("past")), 0.0)
        repository.backup().validate()
    }
    @Test fun cancelDropsAddedAndRemovedRowsWithoutTouchingTheSession() = runBlocking {
        val before = repository.snapshot()
        repository.beginHistoryEdit("past")
        repository.changeHistoryEdit { it.removeExercise("p2").addExercise("curl").addSet("p1") }
        assertEquals(3, repository.historyEdit()!!.draft.sets.size)
        repository.discardHistoryEdit()
        assertNull(repository.historyEdit())
        assertEquals(before, repository.snapshot())
    }
    @Test fun saveFailureRollsBackRowsAndRetainsTheDraft() = runBlocking {
        val before = repository.snapshot()
        repository.beginHistoryEdit("past")
        repository.changeHistoryEdit { it.updateSet("s1") { row -> row.copy(weight = "65") } }
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_edit BEFORE INSERT ON workout_sets BEGIN SELECT RAISE(ABORT, 'Injected failure'); END")
        try { repository.saveHistoryEdit(); fail("Expected transaction failure") } catch (_: android.database.sqlite.SQLiteException) { }
        assertEquals(before, repository.snapshot())
        assertNotNull(repository.historyEdit())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_edit")
        repository.saveHistoryEdit()
        assertNull(repository.historyEdit())
    }
    @Test fun saveDetectsChangedOriginalAndRefusesCrossSessionRows() = runBlocking {
        repository.beginHistoryEdit("past")
        repository.changeHistoryEdit { it.copy(entries = it.entries.map { row -> row.copy(workoutId = "active") }) }
        try { repository.saveHistoryEdit(); fail("Wrong workout scope") } catch (_: IllegalArgumentException) { }
        repository.discardHistoryEdit()
        repository.beginHistoryEdit("past")
        db.trainingDao().updateWorkout(fixture.workouts.first().copy(notes = "Changed elsewhere"))
        try { repository.saveHistoryEdit(); fail("Stale edit must not overwrite new data") } catch (_: IllegalArgumentException) { }
        assertEquals("Changed elsewhere", repository.snapshot().workouts.first { it.id == "past" }.notes)
        assertNotNull(repository.historyEdit())
    }
    @Test fun editorNeverReopensACompletedWorkoutAndRestoreInvalidatesDraft() = runBlocking {
        try { repository.beginHistoryEdit("active"); fail("Use live workout editing") } catch (_: IllegalArgumentException) { }
        repository.beginHistoryEdit("past")
        repository.changeHistoryEdit { it.copy(workout = it.workout.copy(completedAt = null)) }
        try { repository.saveHistoryEdit(); fail("Must keep original dates and completion state") } catch (_: IllegalArgumentException) { }
        repository.restore(fixture)
        assertNull(repository.historyEdit())
        assertEquals(1, repository.snapshot().workouts.count { it.completedAt == null })
    }
    @Test fun addedHistoricalExercisesAndSetsSaveWithNewIds() = runBlocking {
        repository.beginHistoryEdit("past")
        val edit = repository.changeHistoryEdit { it.removeExercise("p2").addExercise("curl").addSet("p1") }
        val newSets = edit.draft.sets.filter { it.id !in setOf("s1", "s2") }
        assertEquals(2, newSets.size)
        newSets.forEach { set -> repository.changeHistoryEdit { revision -> revision.updateSet(set.id) { it.copy(weight = "25", reps = "8", completed = true) } } }
        repository.saveHistoryEdit()
        val data = repository.snapshot()
        assertEquals(3, data.workoutSets("past").size)
        assertFalse(data.sets.any { it.id == "s2" })
        assertTrue(newSets.all { added -> data.sets.any { it.id == added.id && it.completed && it.convexSourceJson == null } })
        assertEquals(2000L, data.workouts.first { it.id == "past" }.completedAt)
        repository.backup().validate()
    }
    @Test fun invalidRestoreKeepsBothTheSessionAndItsDraft() = runBlocking {
        repository.beginHistoryEdit("past")
        val edit = repository.changeHistoryEdit { it.updateSet("s1") { row -> row.copy(weight = "65") } }
        val before = repository.snapshot()
        try { repository.restore(fixture.copy(workouts = listOf(fixture.workouts.first().copy(startedAt = -1)))); fail("Invalid backup") } catch (_: IllegalArgumentException) { }
        assertEquals(before, repository.snapshot())
        assertEquals(edit, repository.historyEdit())
    }

    @Test fun cannotSaveAnEmptyCompletedSession() = runBlocking {
        repository.beginHistoryEdit("past")
        repository.changeHistoryEdit { it.removeExercise("p1").removeExercise("p2") }
        try { repository.saveHistoryEdit(); fail("Delete a session instead") } catch (_: IllegalArgumentException) { }
        assertEquals(2, repository.snapshot().workoutSets("past").size)
    }
}
