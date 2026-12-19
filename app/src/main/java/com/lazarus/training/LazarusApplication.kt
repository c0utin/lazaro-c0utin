package com.lazarus.training

import android.app.Application
import androidx.room.Room
import com.lazarus.training.data.LazarusDatabase
import com.lazarus.training.data.MIGRATION_1_2
import com.lazarus.training.data.MIGRATION_2_3
import com.lazarus.training.data.TrainingRepository
import com.lazarus.training.cloud.CloudManager
import com.lazarus.training.cloud.TursoSync

class LazarusApplication : Application() {
    private val database by lazy {
        Room.databaseBuilder(this, LazarusDatabase::class.java, "lazarus.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
    }
    val repository by lazy { TrainingRepository(database) }
    val cloud by lazy { CloudManager(this, repository) }
    val turso by lazy { TursoSync(this, repository) }
}
