package com.lazarus.training.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "app_metadata")
data class AppMetadata(@PrimaryKey val id: Int = 1)

@Serializable
data class MuscleContribution(val muscleGroup: String, val priority: String, val volumeMultiplier: Double)

@Serializable
@Entity(tableName = "exercises")
data class Exercise(
    @PrimaryKey val id: String,
    val name: String,
    val muscle: String,
    @ColumnInfo(defaultValue = "'[]'") val muscleGroups: List<MuscleContribution> = emptyList(),
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
    // Original document at import time, never consulted as live workout state.
    val convexSourceJson: String? = null,
)

@Serializable
@Entity(tableName = "workouts")
data class Workout(
    @PrimaryKey val id: String,
    val title: String,
    val startedAt: Long,
    val completedAt: Long? = null,
    // Legacy backup field. Retained for lossless imports; the UI uses startedAt for its clock.
    val restEndsAt: Long? = null,
    val notes: String? = null,
    val convexSourceJson: String? = null,
)

@Serializable
@Entity(
    tableName = "workout_exercises",
    foreignKeys = [
        ForeignKey(entity = Workout::class, parentColumns = ["id"], childColumns = ["workoutId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Exercise::class, parentColumns = ["id"], childColumns = ["exerciseId"]),
    ],
    indices = [Index("workoutId"), Index("exerciseId")],
)
data class WorkoutExercise(
    @PrimaryKey val id: String,
    val workoutId: String,
    val exerciseId: String,
    val position: Int,
    val createdAt: Long? = null,
    val convexSourceJson: String? = null,
)

// Keep input drafts as text: an empty field or trailing decimal must survive a restart.
// Only validated sets may be marked complete or included in statistics.
@Serializable
@Entity(
    tableName = "workout_sets",
    foreignKeys = [ForeignKey(entity = WorkoutExercise::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("entryId")],
)
data class WorkoutSet(
    @PrimaryKey val id: String,
    val entryId: String,
    val position: Int,
    val weight: String = "",
    val reps: String = "",
    val rir: String = "",
    val warmup: Boolean = false,
    val completed: Boolean = false,
    val createdAt: Long? = null,
    val convexSourceJson: String? = null,
)

/** A set logged by a personal agent (agent/lazarus-agent.ts), read from the cloud server's append-only agent_sets table. */
@Serializable
data class AgentSet(
    val seq: Long,
    val id: String,
    val exerciseId: String,
    val exerciseName: String,
    val muscle: String,
    val weight: String,
    val reps: String,
    val rir: String = "",
    val performedAt: Long,
)

data class TrainingData(
    val exercises: List<Exercise> = emptyList(),
    val workouts: List<Workout> = emptyList(),
    val entries: List<WorkoutExercise> = emptyList(),
    val sets: List<WorkoutSet> = emptyList(),
) {
    val active: Workout? get() = workouts.firstOrNull { it.completedAt == null }
    fun entriesFor(workoutId: String) = entries.filter { it.workoutId == workoutId }.sortedWith(compareBy({ it.position }, { it.createdAt ?: 0L }, { it.id }))
    fun setsFor(entryId: String) = sets.filter { it.entryId == entryId }.sortedWith(compareBy({ it.position }, { it.createdAt ?: 0L }, { it.id }))
    fun workoutSets(workoutId: String): List<WorkoutSet> {
        val ids = entriesFor(workoutId).map { it.id }.toSet()
        return sets.filter { it.entryId in ids }
    }
    fun previousSets(exerciseId: String, excludingWorkout: String): List<WorkoutSet> {
        val before = workouts.find { it.id == excludingWorkout }?.startedAt ?: Long.MAX_VALUE
        val previous = workouts.filter { it.id != excludingWorkout && it.completedAt != null && it.startedAt < before }
            .sortedWith(compareByDescending<Workout> { it.startedAt }.thenBy { it.id }).firstOrNull { workout ->
                entriesFor(workout.id).filter { it.exerciseId == exerciseId }.any { entry -> setsFor(entry.id).any { it.completed && setError(it) == null } }
            } ?: return emptyList()
        return entriesFor(previous.id).filter { it.exerciseId == exerciseId }.flatMap { setsFor(it.id) }.filter { !it.warmup }.map {
            if (it.isWorkingResult()) it else it.copy(weight = "", reps = "", rir = "", completed = false)
        }
    }
}
