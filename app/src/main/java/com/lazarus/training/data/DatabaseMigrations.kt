package com.lazarus.training.data

import androidx.room.TypeConverter
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class MuscleConverters {
    @TypeConverter fun encode(groups: List<MuscleContribution>): String = Json.encodeToString(groups)
    @TypeConverter fun decode(value: String): List<MuscleContribution> = Json.decodeFromString(value)
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS session_edit_drafts (id INTEGER NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(id))")
    }
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE exercises ADD COLUMN muscleGroups TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE exercises ADD COLUMN createdAt INTEGER")
        db.execSQL("ALTER TABLE exercises ADD COLUMN updatedAt INTEGER")
        db.execSQL("ALTER TABLE workouts ADD COLUMN notes TEXT")
        db.execSQL("ALTER TABLE workout_exercises ADD COLUMN createdAt INTEGER")
        db.execSQL("ALTER TABLE workout_sets ADD COLUMN createdAt INTEGER")
        for (table in listOf("exercises", "workouts", "workout_exercises", "workout_sets")) {
            db.execSQL("ALTER TABLE $table ADD COLUMN convexSourceJson TEXT")
        }
    }
}
