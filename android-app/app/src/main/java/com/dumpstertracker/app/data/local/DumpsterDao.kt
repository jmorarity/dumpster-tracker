package com.dumpstertracker.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DumpsterDao {
    @Query("SELECT * FROM dumpster_locations")
    fun observeAll(): Flow<List<DumpsterLocationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<DumpsterLocationEntity>)

    @Query("DELETE FROM dumpster_locations")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM dumpster_locations")
    suspend fun count(): Int

    @Query("SELECT MAX(updatedAt) FROM dumpster_locations")
    suspend fun newestUpdate(): Long?

    @Query("SELECT id FROM dumpster_locations")
    suspend fun allIds(): List<String>
}
