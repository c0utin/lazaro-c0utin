package com.lazarus.training

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lazarus.training.data.Backup
import com.lazarus.training.data.Exercise
import com.lazarus.training.data.MuscleContribution
import com.lazarus.training.data.WorkoutExercise
import com.lazarus.training.data.WorkoutSet
import com.lazarus.training.data.muscleVolume
import com.lazarus.training.data.LazarusDatabase
import com.lazarus.training.data.SetField
import com.lazarus.training.data.TrainingRepository
import com.lazarus.training.data.Workout
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "repository-test-${UUID.randomUUID()}.db"
    private lateinit var db: LazarusDatabase
    private lateinit var repository: TrainingRepository

    private fun open() {
        db = Room.databaseBuilder(context, LazarusDatabase::class.java, name).build()
        repository = TrainingRepository(db)
    }
    @Before fun setup() { open() }
    @After fun cleanup() { db.close(); context.deleteDatabase(name) }

    @Test fun importedRecordsRoundTripAndPrefilledSetsDoNotReuseProvenance() = runBlocking {
        val source = Backup(
            exercises = listOf(Exercise("e", "Bench press", "Chest", listOf(MuscleContribution("chest", "primary", 1.0), MuscleContribution("triceps", "secondary", 0.5)), convexSourceJson = """{"_id":"e","ownerId":"original-owner"}""")),
            workouts = listOf(Workout("w", "Workout", 1000, 2000, notes = "Original note")),
            entries = listOf(WorkoutExercise("we", "w", "e", 0, 1100)),
            sets = listOf(WorkoutSet("s", "we", 0, "60", "10", completed = true, createdAt = 1200, convexSourceJson = """{"_id":"s","clientId":"old-client"}""")),
        )
        repository.restore(source)
        val exported = repository.backup()
        assertEquals(source.exercises, exported.exercises)
        assertEquals(source.workouts, exported.workouts)
        assertEquals(source.entries, exported.entries)
        assertEquals(source.sets, exported.sets)
        assertEquals(mapOf("chest" to 1.0, "triceps" to 0.5), muscleVolume(repository.snapshot(), "w"))
        val next = repository.startWorkout()
        repository.addToWorkout(next, "e")
        val data = repository.snapshot()
        val copied = data.setsFor(data.entriesFor(next).single().id).single()
        assertNull(copied.convexSourceJson)
        assertNotNull(copied.createdAt)
        repository.backup().validate()
    }

    @Test fun createdExercisesKeepWeightedMusclesAndRequireAPrimary() = runBlocking {
        val groups = listOf(MuscleContribution("lats", "primary", 1.0), MuscleContribution("biceps", "secondary", 0.5))
        repository.addExercise("Chin-up", groups)
        val created = repository.snapshot().exercises.single { it.name == "Chin-up" }
        assertEquals("Lats", created.muscle)
        assertEquals(groups, created.muscleGroups)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repository.addExercise("Curl", listOf(MuscleContribution("biceps", "secondary", 0.5))) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repository.addExercise("Row", listOf(MuscleContribution("lats", "primary", 0.75))) } }
        Unit
    }

    @Test fun draftsAndCompletedSetsSurviveDatabaseReopenWithoutStartingRest() = runBlocking {
        repository.seed()
        val id = repository.startWorkout()
        repository.addToWorkout(id, repository.snapshot().exercises.first().id)
        val row = repository.snapshot().sets.first()
        repository.editSet(row.id, SetField.Weight, "62,5")
        repository.editSet(row.id, SetField.Reps, "10")
        repository.toggleCompleted(row.id)
        repository.addSet(row.entryId)
        val draft = repository.snapshot().sets.last()
        repository.editSet(draft.id, SetField.Weight, "65,")
        val before = repository.snapshot()
        db.close()
        open()
        assertEquals(before, repository.snapshot())
        assertEquals(id, repository.startWorkout())
        assertNull(repository.snapshot().active!!.restEndsAt)
    }

    @Test fun restoreReplacesInsteadOfMergingAndInvalidRestoreLeavesDataUntouched() = runBlocking {
        repository.seed()
        val original = repository.backup()
        repository.startWorkout()
        repository.restore(original)
        assertTrue(repository.snapshot().workouts.isEmpty())
        repository.startWorkout()
        val before = repository.snapshot()
        try {
            repository.restore(original.copy(workouts = listOf(Workout("bad", "Workout", -1))))
            fail("Invalid restore should fail")
        } catch (_: IllegalArgumentException) { }
        assertEquals(before, repository.snapshot())
    }

    @Test fun completedWorkoutSeedsNextWorkoutAndUndoRestoresSet() = runBlocking {
        repository.seed()
        val exercise = repository.snapshot().exercises.first().id
        val first = repository.startWorkout()
        repository.addToWorkout(first, exercise)
        val row = repository.snapshot().sets.first()
        repository.editSet(row.id, SetField.Weight, "60")
        repository.editSet(row.id, SetField.Reps, "10")
        repository.toggleCompleted(row.id)
        repository.finishWorkout(first)
        val second = repository.startWorkout()
        repository.addToWorkout(second, exercise)
        val next = repository.snapshot().sets.last()
        assertEquals("60", next.weight)
        assertEquals("10", next.reps)
        assertFalse(next.completed)
        val removed = repository.removeSet(next.id)
        assertFalse(repository.snapshot().sets.any { it.id == next.id })
        repository.addSet(next.entryId)
        repository.undoRemove(removed)
        val restored = repository.snapshot().setsFor(next.entryId)
        assertEquals(next.id, restored.first().id)
        assertEquals(listOf(0, 1), restored.map { it.position })
    }

    @Test fun failedInsertionRollsBackTheWholeRestore() = runBlocking {
        repository.seed()
        repository.startWorkout()
        val original = repository.backup()
        val before = repository.snapshot()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_restore BEFORE INSERT ON workouts BEGIN SELECT RAISE(ABORT, 'Injected restore failure'); END")
        try {
            repository.restore(original)
            fail("The injected database error must abort restore")
        } catch (_: android.database.sqlite.SQLiteException) { }
        assertEquals(before, repository.snapshot())
    }

    @Test fun deliberatelyEmptyBackupStaysEmptyAfterRestart() = runBlocking {
        repository.seed()
        repository.restore(Backup(exercises = emptyList(), workouts = emptyList(), entries = emptyList(), sets = emptyList()))
        db.close()
        open()
        repository.seed()
        assertTrue(repository.snapshot().exercises.isEmpty())
    }

    @Test fun deletingFinishedSessionCascadesOnlyItsOwnDataAndPersists() = runBlocking {
        val source = Backup(
            exercises = listOf(Exercise("e", "Bench", "Chest")),
            workouts = listOf(Workout("w", "Workout", 1000, 2000), Workout("active", "Workout", 3000)),
            entries = listOf(WorkoutExercise("entry", "w", "e", 0), WorkoutExercise("active-entry", "active", "e", 0)),
            sets = listOf(WorkoutSet("s", "entry", 0, "60", "10", completed = true), WorkoutSet("draft", "active-entry", 0)),
        )
        repository.restore(source)
        try { repository.deleteFinishedWorkout("active"); fail("Must not delete active session through history") } catch (_: IllegalArgumentException) { }
        assertEquals(2, repository.snapshot().workouts.size)
        repository.deleteFinishedWorkout("w")
        db.close(); open()
        val after = repository.snapshot()
        assertEquals(listOf("active"), after.workouts.map { it.id })
        assertEquals(listOf("draft"), after.sets.map { it.id })
        assertEquals(listOf("active-entry"), after.entries.map { it.id })
        assertEquals(source.exercises, after.exercises)
        repository.backup().validate()
    }

    @Test fun completedSetReturnsRecordOnlyAfterValidatedCommit() = runBlocking {
        repository.restore(Backup(
            exercises = listOf(Exercise("e", "Bench", "Chest")),
            workouts = listOf(Workout("old", "Workout", 1000, 2000), Workout("active", "Workout", 3000)),
            entries = listOf(WorkoutExercise("old-entry", "old", "e", 0), WorkoutExercise("entry", "active", "e", 0)),
            sets = listOf(WorkoutSet("old-set", "old-entry", 0, "60", "10", completed = true), WorkoutSet("new-set", "entry", 0, "65", "10")),
        ))
        assertEquals(3, repository.toggleCompleted("new-set").size)
        assertTrue(repository.snapshot().sets.first { it.id == "new-set" }.completed)
        assertTrue(repository.toggleCompleted("new-set").isEmpty())
        repository.editSet("new-set", SetField.Reps, "")
        try { repository.toggleCompleted("new-set"); fail("Invalid set") } catch (_: IllegalArgumentException) { }
        assertFalse(repository.snapshot().sets.first { it.id == "new-set" }.completed)
    }

    @Test fun cannotCompleteInvalidSetOrEditFinishedWorkout() = runBlocking {
        repository.seed()
        val id = repository.startWorkout()
        repository.addToWorkout(id, repository.snapshot().exercises.first().id)
        val row = repository.snapshot().sets.first()
        try { repository.toggleCompleted(row.id); fail("Empty set must not complete") } catch (_: IllegalArgumentException) { }
        assertFalse(repository.snapshot().sets.first().completed)
        repository.editSet(row.id, SetField.Weight, "0")
        repository.editSet(row.id, SetField.Reps, "10")
        repository.toggleCompleted(row.id)
        repository.finishWorkout(id)
        try { repository.addSet(row.entryId); fail("Finished workout must be read-only") } catch (_: IllegalArgumentException) { }
    }
}
