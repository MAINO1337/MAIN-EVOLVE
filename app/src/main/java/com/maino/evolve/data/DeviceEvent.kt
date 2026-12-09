package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "device_events")
data class DeviceEvent(@PrimaryKey val id: String, val type: String, val source: String, val timestamp: Long, val summary: String, val attributes: String = "")
