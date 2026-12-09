package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class ExperimentEngineTest {
 private val engine = ExperimentEngine()
 @Test fun rejectsCandidateWithoutTrigger() { assertFalse(engine.evaluate(listOf(WorkflowCandidate("a", "bad", listOf("WAIT", "END"), 1))).single().valid) }
 @Test fun acceptsBoundedCandidate() { assertTrue(engine.evaluate(listOf(WorkflowCandidate("b", "good", listOf("TRIGGER:NETWORK_LOST", "CHECK", "END"), 5))).single().valid) }
 @Test fun sortsByFitness() {
  val cheap = WorkflowCandidate("a", "cheap", listOf("TRIGGER:X", "END"), 1)
  val costly = WorkflowCandidate("b", "costly", listOf("TRIGGER:X", "END"), 50)
  assertEquals("a", engine.evaluate(listOf(costly, cheap)).first().candidate.id)
 }
}
