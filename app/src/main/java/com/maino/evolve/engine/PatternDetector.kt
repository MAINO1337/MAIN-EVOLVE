package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class PatternFinding(val key: String, val count: Int, val description: String, val confidence: Double)

class PatternDetector {
 fun detect(events: List<DeviceEvent>, minimumOccurrences: Int = 3): List<PatternFinding> {
  require(minimumOccurrences >= 2)
  return events.groupBy { it.type }.mapNotNull { (type, matching) ->
   if (matching.size < minimumOccurrences) null else PatternFinding(type, matching.size, "$type observed ${matching.size} times in the selected history.", (matching.size.toDouble() / (matching.size + 2)).coerceIn(0.0, 0.95))
  }.sortedByDescending { it.count }
 }
}
