package com.maino.evolve.data

import kotlinx.coroutines.flow.Flow
import java.util.UUID

class EventRepository(private val dao: EventDao) {
 fun observeRecentEvents(): Flow<List<DeviceEvent>> = dao.observeRecent()
 fun observeEventCount(): Flow<Int> = dao.observeCount()
 suspend fun record(type: String, source: String, summary: String, attributes: String = "") {
  dao.insert(DeviceEvent(UUID.randomUUID().toString(), type, source, System.currentTimeMillis(), summary, attributes))
 }
}
