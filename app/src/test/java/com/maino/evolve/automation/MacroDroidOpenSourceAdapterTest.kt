package com.maino.evolve.automation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
class MacroDroidOpenSourceAdapterTest {
    @Test fun recognizesSingleMacroExportAndMapsSafeNodes() {
        val raw = """{"macro":{"m_GUID":123,"m_name":"Morning routine","m_enabled":true,"m_triggerList":[{"m_classType":"TimerTrigger","m_SIGUID":11,"m_hour":7,"m_minute":30,"m_daysOfWeek":[true,true,true,true,true,false,false]}],"m_constraintList":[],"m_actionList":[{"m_classType":"ToastAction","m_SIGUID":22,"m_messageText":"Morning"}]},"macroExportVersion":1}"""
        assertTrue(MacroDroidOpenSourceAdapter.looksLikeMacroDroid(raw))
        val imported = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray()).single()
        assertEquals("Morning routine", imported.flow.name)
        assertEquals("MACRODROID_MDR_NEXFLOW_APACHE2", imported.flow.sourceFormat)
        assertEquals(AutomationBlockType.TIME_OF_DAY, imported.flow.nodes.first().type)
        assertTrue(imported.flow.nodes.any { it.type == AutomationBlockType.SHOW_TOAST && it.config["message"] == "Morning" })
        assertFalse(imported.flow.sourcePayloadBase64.isNullOrBlank())
        assertTrue(AutomationFlowValidator().validate(imported.flow).valid)
    }
    @Test fun importsFullBackupAsMultipleIndependentDrafts() {
        val one = """{"m_GUID":7,"m_name":"One","m_triggerList":[{"m_classType":"BootTrigger","m_SIGUID":1}],"m_actionList":[],"m_constraintList":[]}"""
        val two = one.replace("One", "Two")
        val raw = """{"macroList":""" + "[" + one + "," + two + "]}"
        val imported = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray())
        assertEquals(2, imported.size)
        assertEquals(listOf("One", "Two"), imported.map { it.flow.name })
    }
    @Test fun unknownActionRemainsOpaqueAndIsReported() {
        val raw = """{"macro":{"m_GUID":9,"m_name":"Unknown","m_triggerList":[{"m_classType":"BootTrigger","m_SIGUID":1}],"m_actionList":[{"m_classType":"FutureMacroAction","m_SIGUID":2,"m_customValue":"keep"}],"m_constraintList":[]}}"""
        val imported = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray()).single()
        val opaque = imported.flow.nodes.single { it.type == AutomationBlockType.OPAQUE_IMPORTED }
        assertEquals("UNSUPPORTED", opaque.config["sourceType"])
        assertTrue(opaque.config["importWarnings"].orEmpty().contains("unsupported_action"))
        assertTrue(AutomationFlowValidator().validate(imported.flow).valid)
    }
}
