package com.lazarus.training

import android.app.Application
import androidx.room.Room
import com.lazarus.training.data.LazarusDatabase
import com.lazarus.training.data.TrainingRepository

class LazarusApplication : Application() {
    private val database by lazy {
        Room.databaseBuilder(this, LazarusDatabase::class.java, "lazarus.db").build()
    }
    val repository by lazy { TrainingRepository(database) }
}
