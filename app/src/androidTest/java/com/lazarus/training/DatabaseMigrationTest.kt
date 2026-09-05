package com.lazarus.training

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.lazarus.training.data.LazarusDatabase
import com.lazarus.training.data.MIGRATION_1_2
import com.lazarus.training.data.MIGRATION_2_3
import com.lazarus.training.data.TrainingRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DatabaseMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LazarusDatabase::class.java)

    @Test fun migratesVersionTwoWithAnEmptyHistoryEditor() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "schema-two-three-test.db"
        context.deleteDatabase(name)
        helper.createDatabase(name, 2).apply {
            execSQL("INSERT INTO app_metadata (id) VALUES (1)")
            execSQL("INSERT INTO exercises (id,name,muscle) VALUES ('e','Bench','Chest')")
            execSQL("INSERT INTO workouts (id,title,startedAt,completedAt) VALUES ('w','Workout',1000,2000)")
            execSQL("INSERT INTO workout_exercises (id,workoutId,exerciseId,position) VALUES ('entry','w','e',0)")
            execSQL("INSERT INTO workout_sets (id,entryId,position,weight,reps,rir,warmup,completed) VALUES ('s','entry',0,'60','10','1',0,1)")
            close()
        }
        helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3).close()
        val db = Room.databaseBuilder(context, LazarusDatabase::class.java, name).addMigrations(MIGRATION_2_3).build()
        try {
            val repository = TrainingRepository(db)
            val before = repository.snapshot()
            assertEquals("60", before.sets.single().weight)
            assertEquals(2000L, before.workouts.single().completedAt)
            assertNull(repository.historyEdit())
            repository.beginHistoryEdit("w")
            assertEquals(before, repository.snapshot())
            assertNotNull(repository.historyEdit())
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun migratesVersionOneWithoutLosingWorkoutDraftsOrTimer() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "schema-migration-test.db"
        context.deleteDatabase(name)
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO app_metadata (id) VALUES (1)")
            execSQL("INSERT INTO exercises (id,name,muscle) VALUES ('e','Bench press','Chest')")
            execSQL("INSERT INTO workouts (id,title,startedAt,completedAt,restEndsAt) VALUES ('w','Workout',1000,NULL,91000)")
            execSQL("INSERT INTO workout_exercises (id,workoutId,exerciseId,position) VALUES ('we','w','e',0)")
            execSQL("INSERT INTO workout_sets (id,entryId,position,weight,reps,rir,warmup,completed) VALUES ('s','we',0,'62,','10','',0,0)")
            close()
        }
        helper.runMigrationsAndValidate(name, 3, true, MIGRATION_1_2, MIGRATION_2_3).close()
        val db = Room.databaseBuilder(context, LazarusDatabase::class.java, name).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        try {
            val repository = TrainingRepository(db)
            repository.seed()
            val data = repository.snapshot()
            assertEquals(1, data.exercises.size)
            assertTrue(data.exercises.single().muscleGroups.isEmpty())
            assertNull(data.exercises.single().convexSourceJson)
            assertNull(data.workouts.single().notes)
            assertEquals(91_000L, data.active!!.restEndsAt)
            assertEquals("62,", data.sets.single().weight)
            assertFalse(data.sets.single().completed)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
