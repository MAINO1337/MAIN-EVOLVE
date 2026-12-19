package com.maino.evolve.automation
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroDroidOpenSourceAdapterTest {
    @Test fun recognizesSingleMacroExportAndMapsSafeNodes() {
        val raw = """{"macro":{"m_GUID":123,"m_name":"Morning routine","m_enabled":true,"m_triggerList":[{"m_classType":"TimerTrigger","m_SIGUID":11,"m_hour":7,"m_minute":30,"m_daysOfWeek":[true,true,true,true,true,false,false]}],"m_constraintList":[],"m_actionList":[{"m_classType":"ToastAction","m_SIGUID":22,"m_messageText":"Morning"}]},"macroExportVersion":1}"""
        assertTrue(MacroDroidOpenSourceAdapter.looksLikeMacroDroid(raw))
        val imported = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray()).imported.single()
        assertEquals("Morning routine", imported.flow.name)
        assertEquals("MACRODROID_MDR_NEXFLOW_APACHE2", imported.flow.sourceFormat)
        assertEquals(AutomationBlockType.TIME_OF_DAY, imported.flow.nodes.first().type)
        assertEquals("07:30", imported.flow.nodes.first().config["time"])
        assertEquals("WEEKDAYS", imported.flow.nodes.first().config["repeat"])
        assertEquals(null, imported.flow.nodes.first().config["days"])
        assertTrue(imported.flow.nodes.any { it.type == AutomationBlockType.SHOW_TOAST && it.config["message"] == "Morning" })
        assertFalse(imported.flow.sourcePayloadBase64.isNullOrBlank())
        assertTrue(AutomationFlowValidator().validate(imported.flow).valid)
    }

    @Test fun importsFullBackupWithoutDuplicatingTheWholeBackupForEveryMacro() {
        val one = """{"m_GUID":7,"m_name":"One","m_triggerList":[{"m_classType":"BootTrigger","m_SIGUID":1}],"m_actionList":[],"m_constraintList":[]}"""
        val two = one.replace("7", "8").replace("One", "Two")
        val raw = """{"macroList":""" + "[" + one + "," + two + "]}"
        val imported = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray()).imported
        assertEquals(2, imported.size)
        assertEquals(listOf("One", "Two"), imported.map { it.flow.name })
        val firstPayload = String(Base64.getDecoder().decode(requireNotNull(imported[0].flow.sourcePayloadBase64)), Charsets.UTF_8)
        val secondPayload = String(Base64.getDecoder().decode(requireNotNull(imported[1].flow.sourcePayloadBase64)), Charsets.UTF_8)
        assertTrue(firstPayload.contains("macroList"))
        assertTrue(secondPayload.contains("macro"))
        assertFalse(secondPayload.contains("macroList"))
    }

    @Test fun mapsOnlyActionConfigsThatMatchAnImplementedAndroidExecutor() {
        val raw = """{"macro":{"m_GUID":88,"m_name":"Actions","m_triggerList":[{"m_classType":"BootTrigger","m_SIGUID":1}],"m_constraintList":[],"m_actionList":[{"m_classType":"LaunchActivityAction","m_SIGUID":2,"m_packageToLaunch":"com.example.app"},{"m_classType":"PauseAction","m_SIGUID":3,"m_delayInSeconds":2,"m_delayInMilliSeconds":0},{"m_classType":"MakeCallAction","m_SIGUID":4,"m_number":"+27123456789"},{"m_classType":"SetBrightnessAction","m_SIGUID":5,"m_brightnessPercent":50}]}}"""
        val flow = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray()).imported.single().flow
        assertEquals("com.example.app", flow.nodes.single { it.type == AutomationBlockType.OPEN_APP }.config["packageName"])
        assertEquals("2000", flow.nodes.single { it.type == AutomationBlockType.WAIT }.config["durationMs"])
        assertEquals("+27123456789", flow.nodes.single { it.type == AutomationBlockType.DIAL_NUMBER }.config["phoneNumber"])
        assertEquals("127", flow.nodes.single { it.type == AutomationBlockType.SET_SCREEN_BRIGHTNESS }.config["brightness"])
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    @Test fun duplicateMacroGuidAndNameDoNotReuseTheWrongRawMacroPayloadOrFlowId() {
        val first = """{"m_GUID":77,"m_name":"Duplicate","m_triggerList":[{"m_classType":"BootTrigger","m_SIGUID":1}],"m_actionList":[{"m_classType":"ToastAction","m_SIGUID":2,"m_messageText":"First payload"}],"m_constraintList":[]}"""
        val second = first.replace("First payload", "Second payload")
        val raw = """{"macroList":""" + "[" + first + "," + second + "]}"
        val result = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray())
        assertEquals(2, result.imported.size)
        assertNotEquals(result.imported[0].flow.id, result.imported[1].flow.id)
        val secondPayload = String(
            Base64.getDecoder().decode(requireNotNull(result.imported[1].flow.sourcePayloadBase64)),
            Charsets.UTF_8
        )
        assertTrue(secondPayload.contains("Second payload"))
        assertFalse(secondPayload.contains("First payload"))
    }

    @Test fun partiallyInvalidBackupReportsRejectedMacrosInsteadOfDroppingThemSilently() {
        val valid = """{"m_GUID":1,"m_name":"Good","m_triggerList":[{"m_classType":"BootTrigger","m_SIGUID":1}],"m_actionList":[],"m_constraintList":[]}"""
        val invalid = """{"m_GUID":2,"m_name":"Bad","m_triggerList":[{"m_classType":"BootTrigger","m_SIGUID":2,"m_constraintList":[{"m_classType":"BatteryLevelConstraint"}]}],"m_actionList":[],"m_constraintList":[]}"""
        val raw = """{"macroList":""" + "[" + valid + "," + invalid + "]}"
        val result = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray())
        assertEquals(1, result.imported.size)
        assertEquals(1, result.rejected.size)
        assertTrue(result.rejected.single().contains("Bad"))
    }

    @Test fun unknownActionRemainsOpaqueAndIsReported() {
        val raw = """{"macro":{"m_GUID":9,"m_name":"Unknown","m_triggerList":[{"m_classType":"BootTrigger","m_SIGUID":1}],"m_actionList":[{"m_classType":"FutureMacroAction","m_SIGUID":2,"m_customValue":"keep"}],"m_constraintList":[]}}"""
        val imported = MacroDroidOpenSourceAdapter.importDocument(raw, raw.toByteArray()).imported.single()
        val opaque = imported.flow.nodes.single { it.type == AutomationBlockType.OPAQUE_IMPORTED }
        assertEquals("UNSUPPORTED", opaque.config["sourceType"])
        assertTrue(opaque.config["importWarnings"].orEmpty().contains("unsupported_action"))
        assertTrue(AutomationFlowValidator().validate(imported.flow).valid)
    }
}
