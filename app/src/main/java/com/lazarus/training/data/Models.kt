package com.lazarus.training.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "app_metadata")
data class AppMetadata(@PrimaryKey val id: Int = 1)

@Serializable
@Entity(tableName = "exercises")
data class Exercise(
    @PrimaryKey val id: String,
    val name: String,
    val muscle: String,
)

@Serializable
@Entity(tableName = "workouts")
data class Workout(
    @PrimaryKey val id: String,
    val title: String,
    val startedAt: Long,
    val completedAt: Long? = null,
    val restEndsAt: Long? = null,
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
)

data class TrainingData(
    val exercises: List<Exercise> = emptyList(),
    val workouts: List<Workout> = emptyList(),
    val entries: List<WorkoutExercise> = emptyList(),
    val sets: List<WorkoutSet> = emptyList(),
) {
    val active: Workout? get() = workouts.firstOrNull { it.completedAt == null }
    fun entriesFor(workoutId: String) = entries.filter { it.workoutId == workoutId }.sortedBy { it.position }
    fun setsFor(entryId: String) = sets.filter { it.entryId == entryId }.sortedBy { it.position }
    fun workoutSets(workoutId: String): List<WorkoutSet> {
        val ids = entriesFor(workoutId).map { it.id }.toSet()
        return sets.filter { it.entryId in ids }
    }
    fun previousSets(exerciseId: String, excludingWorkout: String): List<WorkoutSet> {
        val previous = entries.filter { it.exerciseId == exerciseId && it.workoutId != excludingWorkout }
            .filter { entry -> workouts.any { it.id == entry.workoutId && it.completedAt != null } }
            .sortedByDescending { entry -> workouts.first { it.id == entry.workoutId }.startedAt }
        return previous.firstNotNullOfOrNull { entry ->
            setsFor(entry.id).filter { it.completed && !it.warmup }.takeIf { it.isNotEmpty() }
        }.orEmpty()
    }
}
