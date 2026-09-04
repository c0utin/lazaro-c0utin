package com.lazarus.training.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.TypeConverters

@Dao
interface TrainingDao {
    @Query("SELECT COUNT(*) FROM app_metadata") suspend fun initialized(): Int
    @Insert suspend fun markInitialized(row: AppMetadata)
    @Query("SELECT * FROM exercises ORDER BY name COLLATE NOCASE") suspend fun exercises(): List<Exercise>
    @Query("SELECT * FROM workouts ORDER BY startedAt DESC") suspend fun workouts(): List<Workout>
    @Query("SELECT * FROM workout_exercises ORDER BY position") suspend fun entries(): List<WorkoutExercise>
    @Query("SELECT * FROM workout_sets ORDER BY position") suspend fun sets(): List<WorkoutSet>
    @Query("SELECT * FROM workout_sets WHERE id = :id") suspend fun set(id: String): WorkoutSet?
    @Query("SELECT * FROM workouts WHERE id = :id") suspend fun workout(id: String): Workout?
    @Query("SELECT * FROM workout_exercises WHERE id = :id") suspend fun entry(id: String): WorkoutExercise?
    @Insert suspend fun insertExercises(rows: List<Exercise>)
    @Insert suspend fun insertWorkouts(rows: List<Workout>)
    @Insert suspend fun insertEntries(rows: List<WorkoutExercise>)
    @Insert suspend fun insertSets(rows: List<WorkoutSet>)
    @Update suspend fun updateSet(row: WorkoutSet)
    @Update suspend fun updateWorkout(row: Workout)
    @Query("DELETE FROM workout_sets WHERE id = :id") suspend fun deleteSet(id: String)
    @Query("DELETE FROM workouts WHERE id = :id") suspend fun deleteWorkout(id: String)
    @Query("DELETE FROM workout_sets") suspend fun clearSets()
    @Query("DELETE FROM workout_exercises") suspend fun clearEntries()
    @Query("DELETE FROM workouts") suspend fun clearWorkouts()
    @Query("DELETE FROM exercises") suspend fun clearExercises()
}

@Database(entities = [AppMetadata::class, Exercise::class, Workout::class, WorkoutExercise::class, WorkoutSet::class], version = 2, exportSchema = true)
@TypeConverters(MuscleConverters::class)
abstract class LazarusDatabase : RoomDatabase() {
    abstract fun trainingDao(): TrainingDao
}
