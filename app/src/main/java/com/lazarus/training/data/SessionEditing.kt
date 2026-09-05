package com.lazarus.training.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Entity(tableName = "session_edit_drafts")
data class SessionEditDraft(@PrimaryKey val id: Int = 1, val payload: String)

@Serializable
data class SessionRevision(val workout: Workout, val entries: List<WorkoutExercise>, val sets: List<WorkoutSet>) {
    fun updateSet(id: String, change: (WorkoutSet) -> WorkoutSet): SessionRevision {
        require(sets.any { it.id == id }) { "This set is no longer in the session." }
        return copy(sets = sets.map { if (it.id == id) change(it) else it })
    }
    fun removeExercise(entryId: String): SessionRevision {
        require(entries.any { it.id == entryId }) { "This exercise is no longer in the session." }
        return copy(entries = entries.filterNot { it.id == entryId }, sets = sets.filterNot { it.entryId == entryId })
    }
    fun addExercise(exerciseId: String): SessionRevision {
        if (entries.any { it.exerciseId == exerciseId }) return this
        val entry = WorkoutExercise(UUID.randomUUID().toString(), workout.id, exerciseId, (entries.maxOfOrNull { it.position } ?: -1) + 1, createdAt = System.currentTimeMillis())
        return copy(entries = entries + entry).addSet(entry.id)
    }
    fun addSet(entryId: String): SessionRevision {
        require(entries.any { it.id == entryId }) { "Exercise not found." }
        val last = sets.filter { it.entryId == entryId }.maxByOrNull { it.position }
        return copy(sets = sets + WorkoutSet(UUID.randomUUID().toString(), entryId, (last?.position ?: -1) + 1, last?.weight.orEmpty(), last?.reps.orEmpty(), createdAt = System.currentTimeMillis()))
    }
    fun overlay(data: TrainingData): TrainingData {
        val oldEntries = data.entriesFor(workout.id).map { it.id }.toSet()
        return data.copy(workouts = data.workouts.map { if (it.id == workout.id) workout else it },
            entries = data.entries.filterNot { it.workoutId == workout.id } + entries,
            sets = data.sets.filterNot { it.entryId in oldEntries } + sets)
    }
    companion object {
        fun capture(data: TrainingData, id: String): SessionRevision {
            val workout = requireNotNull(data.workouts.find { it.id == id }) { "This session no longer exists." }
            val entries = data.entriesFor(id)
            return SessionRevision(workout, entries, entries.flatMap { data.setsFor(it.id) })
        }
    }
}

@Serializable
data class HistoryEdit(val original: SessionRevision, val draft: SessionRevision = original) {
    val changed get() = original != draft
    companion object {
        private val json = Json { encodeDefaults = true }
        fun decode(payload: String): HistoryEdit = json.decodeFromString(payload)
        fun encode(value: HistoryEdit): String = json.encodeToString(value).also {
            require(it.toByteArray().size <= 20 * 1024 * 1024) { "This session is too large to edit." }
        }
    }
}
