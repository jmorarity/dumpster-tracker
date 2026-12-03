package com.dumpstertracker.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [DumpsterLocationEntity::class], version = 1, exportSchema = false)
abstract class DumpsterDatabase : RoomDatabase() {
    abstract fun dumpsterDao(): DumpsterDao

    companion object {
        @Volatile
        private var instance: DumpsterDatabase? = null

        fun getInstance(context: Context): DumpsterDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DumpsterDatabase::class.java,
                    "dumpsters.db"
                )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
                .also { instance = it }
            }
        }
    }
}
