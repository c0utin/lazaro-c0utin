package com.lazarus.training

import com.lazarus.training.data.WorkoutSet
import com.lazarus.training.data.estimatedOneRepMax
import com.lazarus.training.data.parseWeight
import com.lazarus.training.data.setError
import com.lazarus.training.data.tonnage
import org.junit.Assert.*
import org.junit.Test

class TrainingTest {
    private val set = WorkoutSet("s", "e", 0, "60", "10", completed = true)

    @Test fun epleyMatchesTheOriginalTrainingRules() {
        assertEquals(80.0, estimatedOneRepMax(60.0, 10), 0.001)
        assertEquals(100.0, estimatedOneRepMax(100.0, 1), 0.001)
        assertEquals(0.0, estimatedOneRepMax(0.0, 10), 0.001)
        assertEquals(0.0, estimatedOneRepMax(60.0, 0), 0.001)
    }

    @Test fun acceptsBodyweightAndDecimalComma() {
        assertNull(setError(set.copy(weight = "0")))
        assertNull(setError(set.copy(weight = "12,5", rir = "0")))
        assertEquals(12.5, parseWeight("12,5")!!, 0.001)
    }

    @Test fun rejectsIncompleteAndInvalidCompletedSets() {
        listOf("", "-1", "NaN", "Infinity", "2001").forEach { assertNotNull(setError(set.copy(weight = it))) }
        listOf("", "0", "-1", "1.5", "1001").forEach { assertNotNull(setError(set.copy(reps = it))) }
        listOf("-1", "11", "1.5").forEach { assertNotNull(setError(set.copy(rir = it))) }
    }

    @Test fun volumeExcludesWarmupsDraftsAndInvalidSets() {
        val rows = listOf(set, set.copy(warmup = true), set.copy(completed = false), set.copy(weight = "NaN"))
        assertEquals(600.0, tonnage(rows), 0.001)
    }
}
