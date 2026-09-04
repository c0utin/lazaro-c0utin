package com.lazarus.training

import com.lazarus.training.data.Backup
import com.lazarus.training.data.BackupCodec
import com.lazarus.training.data.Exercise
import com.lazarus.training.data.Workout
import com.lazarus.training.data.WorkoutExercise
import com.lazarus.training.data.WorkoutSet
import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class BackupTest {
    private fun backup() = Backup(
        createdAt = 1000,
        exercises = listOf(Exercise("e", "Bench press", "Chest")),
        workouts = listOf(Workout("w", "Workout", 1000, restEndsAt = 91_000)),
        entries = listOf(WorkoutExercise("we", "w", "e", 0)),
        sets = listOf(WorkoutSet("s", "we", 0, "60", "10", "2", completed = true)),
    )

    @Test fun roundTripsAllRecordsAndTimer() {
        val original = backup()
        assertEquals(original, BackupCodec.decode(BackupCodec.encode(original)))
        assertEquals(original, BackupCodec.read(ByteArrayInputStream(BackupCodec.encode(original).toByteArray())))
    }

    @Test fun unfinishedInputSurvivesBackup() {
        val original = backup().copy(sets = listOf(WorkoutSet("draft", "we", 0, "12,", "", "")))
        assertEquals(original, BackupCodec.decode(BackupCodec.encode(original)))
    }

    @Test fun rejectsWrongFormatAndFutureVersions() {
        assertThrows(IllegalArgumentException::class.java) { backup().copy(format = "other").validate() }
        assertThrows(IllegalArgumentException::class.java) { backup().copy(version = 2).validate() }
    }

    @Test fun requiresVersionAndFormatHeaders() {
        val encoded = BackupCodec.encode(backup())
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(encoded.replace("\"version\": 1,", "")) }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(encoded.replace("\"format\": \"lazarus-backup\",", "")) }
    }

    @Test fun rejectsDuplicateIdsAndDanglingReferences() {
        val source = backup()
        assertThrows(IllegalArgumentException::class.java) { source.copy(sets = source.sets + source.sets).validate() }
        assertThrows(IllegalArgumentException::class.java) { source.copy(exercises = emptyList()).validate() }
        assertThrows(IllegalArgumentException::class.java) { source.copy(workouts = emptyList()).validate() }
        assertThrows(IllegalArgumentException::class.java) { source.copy(entries = emptyList()).validate() }
    }

    @Test fun rejectsMultipleActiveWorkoutsAndInvalidCompletedSets() {
        val source = backup()
        assertThrows(IllegalArgumentException::class.java) { source.copy(workouts = source.workouts + Workout("w2", "Workout", 1000)).validate() }
        assertThrows(IllegalArgumentException::class.java) { source.copy(sets = source.sets.map { it.copy(reps = "") }).validate() }
    }

    @Test fun rejectsTruncatedJson() {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(BackupCodec.encode(backup()).dropLast(10)) }
    }

    @Test fun boundsInputBeforeAllocatingTheWholeFile() {
        val endless = object : InputStream() {
            override fun read(): Int = ' '.code
            override fun read(buffer: ByteArray, off: Int, len: Int): Int { buffer.fill(' '.code.toByte(), off, off + len); return len }
        }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.read(endless) }
    }
}
