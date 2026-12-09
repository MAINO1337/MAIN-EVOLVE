package com.maino.evolve.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [DeviceEvent::class], version = 1, exportSchema = true)
abstract class EvolveDatabase : RoomDatabase() {
 abstract fun eventDao(): EventDao
 companion object {
  @Volatile private var instance: EvolveDatabase? = null
  fun getInstance(context: Context): EvolveDatabase = instance ?: synchronized(this) {
   instance ?: Room.databaseBuilder(context.applicationContext, EvolveDatabase::class.java, "maino_evolve.db").build().also { instance = it }
  }
 }
}
