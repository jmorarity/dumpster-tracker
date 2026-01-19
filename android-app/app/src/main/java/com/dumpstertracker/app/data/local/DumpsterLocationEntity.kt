package com.dumpstertracker.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "dumpster_locations")
data class DumpsterLocationEntity(
    @PrimaryKey val id: String,
    val latitude: Double,
    val longitude: Double,
    val type: String,
    val address: String?,
    val description: String?,
    val status: String?,
    val startDate: String?,
    val endDate: String?,
    val detailUrl: String?,
    val updatedAt: Long
)
