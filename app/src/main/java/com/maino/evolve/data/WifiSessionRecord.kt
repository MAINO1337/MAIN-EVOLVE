package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Local SSID-free record of a validated Wi-Fi connectivity session. */
@Entity(tableName = "wifi_session_records", indices = [Index("startedAt"), Index("endedAt")])
data class WifiSessionRecord(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val lastValidatedAt: Long,
    val endedAt: Long? = null,
    val endReason: String = ""
)
