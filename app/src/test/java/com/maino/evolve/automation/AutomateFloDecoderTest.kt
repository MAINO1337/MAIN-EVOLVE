package com.maino.evolve.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class AutomateFloDecoderTest {
    @Test fun decodedImportReportsVerifiedBlockCoverageAndValidationSeparately() {
        val result = AutomationImportService.import("coverage.flo", sampleFlowBeginningToAppKill())
        assertTrue(result is AutomationImportResult.AutomateFloDecoded)
        val report = (result as AutomationImportResult.AutomateFloDecoded).compatibility!!
        assertEquals(114, report.sourceVersion)
        assertEquals(2, report.decodedStatementCount)
        assertEquals(listOf(1072, 1221), report.decodedBlockTypeIds)
        assertTrue(report.unsupportedBlockTypeIds.isEmpty())
        assertTrue(report.originalPayloadPreserved)
        assertTrue(report.fullyDecoded)
        assertTrue(report.nativeValidationPassed)
    }

    @Test fun decodesVerifiedFlowBeginningToStopAppSubset() {
        val bytes = sampleFlowBeginningToAppKill()
        val flow = AutomateFloDecoder.decode(bytes, "Sample flow")
        assertEquals("Sample flow", flow.name)
        assertEquals(3, flow.nodes.size)
        assertEquals(AutomationBlockType.TRIGGER, flow.nodes[0].type)
        assertEquals(AutomationBlockType.APP_KILL, flow.nodes[1].type)
        assertEquals(AutomationBlockType.END, flow.nodes[2].type)
        assertEquals("com.example.targetapp", flow.nodes[1].config["packageName"])
        assertEquals(2, flow.connections.size)
        assertEquals(flow.nodes[0].id, flow.connections.first().fromNodeId)
        assertEquals(flow.nodes[1].id, flow.connections.first().toNodeId)
        assertEquals(flow.nodes[2].id, flow.connections.last().toNodeId)
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    @Test fun decodesVerifiedActivityStartBlockAndRetainsOriginalBytes() {
        val bytes = sampleFlowWithActivityStart()
        val flow = AutomateFloDecoder.decode(bytes, "Launch app")
        val launch = flow.nodes.first { it.type == AutomationBlockType.OPEN_APP }
        assertEquals("com.example.targetapp", launch.config["packageName"])
        assertEquals("com.example.targetapp.MainActivity", launch.config["className"])
        assertEquals("android.intent.action.VIEW", launch.config["intentAction"])
        assertEquals("https://example.com", launch.config["dataUri"])
        assertEquals("text/plain", launch.config["mimeType"])
        assertEquals("[\"android.intent.category.DEFAULT\"]", launch.config["categoriesExpression"])
        assertEquals("{\"source\":\"maino\",\"enabled\":true}", launch.config["extrasExpression"])
        assertEquals("0x10000000", launch.config["flagsExpression"])
        assertEquals("{\"launchDisplayId\":0}", launch.config["activityOptionsExpression"])
        assertEquals("true", launch.config["chooserExpression"])
        assertEquals("LLAMALAB_FLO_PARTIAL", flow.sourceFormat)
        assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), flow.sourcePayloadBase64)
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    private fun sampleFlowWithActivityStart(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 4) // next statement ID 2
            writeUnsigned(out, 2) // FlowBeginning + ActivityStart
            writeUnsigned(out, 2144) // FlowBeginning 1072
            writeUnsigned(out, 2) // statement ID 1
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2002) // ActivityStart 1001
            writeUnsigned(out, 4) // statement ID 2
            writeUnsigned(out, 0)
            writeUnsigned(out, 12)
            writeUnsigned(out, 0) // onComplete
            writeStringExpression(out, "com.example.targetapp")
            writeStringExpression(out, "com.example.targetapp.MainActivity")
            writeStringExpression(out, "android.intent.action.VIEW")
            writeStringExpression(out, "https://example.com")
            writeStringExpression(out, "text/plain")
            writeStringExpression(out, "[\"android.intent.category.DEFAULT\"]")
            writeStringExpression(out, "{\"source\":\"maino\",\"enabled\":true}")
            writeStringExpression(out, "0x10000000")
            writeStringExpression(out, "{\"launchDisplayId\":0}")
            writeStringExpression(out, "true")
            writeUnsigned(out, 0) // FlowBeginning title
            out.writeByte(0) // hidden
            out.writeByte(0) // parallel
            writeUnsigned(out, 0) // payload variable
            writeUnsigned(out, 0) // fiber URI variable
            writeUnsigned(out, 3) // back-reference to ActivityStart
        }
    }.toByteArray()

    private fun writeStringExpression(out: DataOutputStream, value: String) {
        writeUnsigned(out, 212) // StringExpr 106
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeUnsigned(out, bytes.size.toLong())
        out.write(bytes)
    }

    @Test fun unsupportedBlockIsNotGuessed() {
        val bytes = sampleWithUnsupportedBlock(9999)
        val result = AutomationImportService.import("unknown.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        assertTrue((result as AutomationImportResult.AutomateFloRecognized).message.contains("not yet decoded"))
    }

    private fun sampleFlowBeginningToAppKill(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 4) // zigzag(2), next statement ID
            writeUnsigned(out, 2) // two top-level object references
            writeUnsigned(out, 2144) // zigzag(1072), FlowBeginning
            writeUnsigned(out, 2) // statement ID 1
            writeUnsigned(out, 0) // cell X
            writeUnsigned(out, 0) // cell Y
            writeUnsigned(out, 2442) // zigzag(1221), AppKill
            writeUnsigned(out, 4) // statement ID 2
            writeUnsigned(out, 0) // cell X
            writeUnsigned(out, 12) // cell Y = 6
            writeUnsigned(out, 0) // onComplete = null
            writeUnsigned(out, 212) // zigzag(106), StringExpr
            val packageBytes = "com.example.targetapp".toByteArray(Charsets.UTF_8)
            writeUnsigned(out, packageBytes.size.toLong())
            out.write(packageBytes)
            writeUnsigned(out, 0) // empty title
            out.writeByte(0) // hidden
            out.writeByte(0) // parallel
            writeUnsigned(out, 0) // varPayload
            writeUnsigned(out, 0) // varFiberUri
            writeUnsigned(out, 3) // zigzag(-2), back-reference to seen object index 1 (AppKill)
        }
    }.toByteArray()

    private fun sampleWithUnsupportedBlock(typeId: Int): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 0)
            writeUnsigned(out, 1)
            writeUnsigned(out, typeId.toLong() * 2L)
        }
    }.toByteArray()

    private fun writeUnsigned(out: DataOutputStream, value: Long) {
        var remaining = value
        while (remaining and 0x7F.inv().toLong() != 0L) {
            out.writeByte(((remaining and 0x7F) or 0x80).toInt())
            remaining = remaining ushr 7
        }
        out.writeByte(remaining.toInt())
    }
    @Test fun decodesWifiDecisionAndPreservesBothBranches() {
        val flow = AutomateFloDecoder.decode(sampleFlowWithWifiDecision(), "Wi-Fi decision")
        val condition = flow.nodes.first { it.type == AutomationBlockType.CONDITION }
        assertEquals("wifiEnabled", condition.config["expression"])
        assertTrue(flow.connections.any { it.fromNodeId == condition.id && it.fromPort == "YES" })
        assertTrue(flow.connections.any { it.fromNodeId == condition.id && it.fromPort == "NO" })
        assertTrue(AutomationFlowValidator().validate(flow).valid)

        val enabled = AutomationFlowSimulator().run(
            flow, "MANUAL", VirtualDeviceState(variables = mapOf("wifiEnabled" to "true"))
        )
        val disabled = AutomationFlowSimulator().run(
            flow, "MANUAL", VirtualDeviceState(variables = mapOf("wifiEnabled" to "false"))
        )
        assertTrue(enabled.completed)
        assertTrue(disabled.completed)
        assertEquals(1, enabled.finalState.simulatedLogEntries)
        assertEquals(1, disabled.finalState.simulatedLogEntries)
    }

    private fun sampleFlowWithWifiDecision(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 10) // zigzag(next statement ID 5)
            writeUnsigned(out, 4) // top-level object count
            writeUnsigned(out, 2144) // FlowBeginning 1072
            writeUnsigned(out, 2) // statement ID 1
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2294) // WifiEnabled 1147
            writeUnsigned(out, 4) // statement ID 2
            writeUnsigned(out, 0)
            writeUnsigned(out, 12)
            writeUnsigned(out, 2186) // LogAppend 1093, positive
            writeUnsigned(out, 6) // statement ID 3
            writeUnsigned(out, 0)
            writeUnsigned(out, 24)
            writeUnsigned(out, 0) // next
            writeUnsigned(out, 212) // StringExpr
            val positiveMessage = "wifi enabled".toByteArray(Charsets.UTF_8)
            writeUnsigned(out, positiveMessage.size.toLong())
            out.write(positiveMessage)
            writeUnsigned(out, 0) // whenLogging
            writeUnsigned(out, 2186) // LogAppend 1093, negative
            writeUnsigned(out, 8) // statement ID 4
            writeUnsigned(out, 0)
            writeUnsigned(out, 36)
            writeUnsigned(out, 0) // next
            writeUnsigned(out, 212) // StringExpr
            val negativeMessage = "wifi disabled".toByteArray(Charsets.UTF_8)
            writeUnsigned(out, negativeMessage.size.toLong())
            out.write(negativeMessage)
            writeUnsigned(out, 0) // whenLogging
            writeUnsigned(out, 0) // WifiEnabled continuity
            writeUnsigned(out, 0) // FlowBeginning title
            out.writeByte(0) // hidden
            out.writeByte(0) // parallel
            writeUnsigned(out, 0) // varPayload
            writeUnsigned(out, 0) // varFiberUri
            writeUnsigned(out, 3) // back-reference to WifiEnabled
            writeUnsigned(out, 5) // back-reference to positive LogAppend
            writeUnsigned(out, 9) // back-reference to negative LogAppend
        }
    }.toByteArray()

    @Test fun decodesBatteryLevelDecisionAndUsesVirtualBatteryState() {
        val flow = AutomateFloDecoder.decode(sampleFlowWithBatteryDecision(), "Battery decision")
        val condition = flow.nodes.first { it.type == AutomationBlockType.CONDITION }
        assertEquals("batteryLevel", condition.config["expression"])
        assertEquals("20.0", condition.config["minLevel"])
        assertEquals("80.0", condition.config["maxLevel"])
        assertTrue(AutomationFlowValidator().validate(flow).valid)

        val inRange = AutomationFlowSimulator().run(flow, "MANUAL", VirtualDeviceState(batteryPercent = 50))
        val belowRange = AutomationFlowSimulator().run(flow, "MANUAL", VirtualDeviceState(batteryPercent = 10))
        assertTrue(inRange.completed)
        assertTrue(belowRange.completed)
        assertEquals(1, inRange.finalState.simulatedLogEntries)
        assertEquals(1, belowRange.finalState.simulatedLogEntries)
    }

    private fun sampleFlowWithBatteryDecision(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 10)
            writeUnsigned(out, 4)
            writeUnsigned(out, 2144) // FlowBeginning
            writeUnsigned(out, 2)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2042) // BatteryLevel 1021
            writeUnsigned(out, 4)
            writeUnsigned(out, 0)
            writeUnsigned(out, 12)
            writeUnsigned(out, 2186) // positive LogAppend
            writeUnsigned(out, 6)
            writeUnsigned(out, 0)
            writeUnsigned(out, 24)
            writeUnsigned(out, 0)
            writeUnsigned(out, 212)
            val positive = "battery in range".toByteArray(Charsets.UTF_8)
            writeUnsigned(out, positive.size.toLong())
            out.write(positive)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2186) // negative LogAppend
            writeUnsigned(out, 8)
            writeUnsigned(out, 0)
            writeUnsigned(out, 36)
            writeUnsigned(out, 0)
            writeUnsigned(out, 212)
            val negative = "battery out of range".toByteArray(Charsets.UTF_8)
            writeUnsigned(out, negative.size.toLong())
            out.write(negative)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0) // continuity
            writeUnsigned(out, 208) // DoubleExpr 104
            out.writeDouble(20.0)
            writeUnsigned(out, 208) // DoubleExpr 104
            out.writeDouble(80.0)
            writeUnsigned(out, 0) // varLevel
            writeUnsigned(out, 0) // FlowBeginning title
            out.writeByte(0)
            out.writeByte(0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 3)
            writeUnsigned(out, 5)
            writeUnsigned(out, 9)
        }
    }.toByteArray()

    @Test fun decodesBatteryChargingDecisionAndSimulatesBothBranches() {
        val flow = AutomateFloDecoder.decode(sampleFlowWithBatteryChargingDecision(), "Battery charging")
        val condition = flow.nodes.first { it.type == AutomationBlockType.CONDITION }
        assertEquals("batteryCharging", condition.config["expression"])
        assertTrue(AutomationFlowValidator().validate(flow).valid)

        val charging = AutomationFlowSimulator().run(flow, "MANUAL", VirtualDeviceState(charging = true))
        val notCharging = AutomationFlowSimulator().run(flow, "MANUAL", VirtualDeviceState(charging = false))
        assertTrue(charging.completed)
        assertTrue(notCharging.completed)
        assertEquals(1, charging.finalState.simulatedLogEntries)
        assertEquals(1, notCharging.finalState.simulatedLogEntries)
    }

    private fun sampleFlowWithBatteryChargingDecision(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 10)
            writeUnsigned(out, 4)
            writeUnsigned(out, 2144) // FlowBeginning
            writeUnsigned(out, 2)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2738) // BatteryCharging 1369
            writeUnsigned(out, 4)
            writeUnsigned(out, 0)
            writeUnsigned(out, 12)
            writeUnsigned(out, 2186)
            writeUnsigned(out, 6)
            writeUnsigned(out, 0)
            writeUnsigned(out, 24)
            writeUnsigned(out, 0)
            writeUnsigned(out, 212)
            val positive = "charging".toByteArray(Charsets.UTF_8)
            writeUnsigned(out, positive.size.toLong())
            out.write(positive)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2186)
            writeUnsigned(out, 8)
            writeUnsigned(out, 0)
            writeUnsigned(out, 36)
            writeUnsigned(out, 0)
            writeUnsigned(out, 212)
            val negative = "not charging".toByteArray(Charsets.UTF_8)
            writeUnsigned(out, negative.size.toLong())
            out.write(negative)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0) // continuity
            writeUnsigned(out, 0) // varUntilFullyCharged
            writeUnsigned(out, 0) // FlowBeginning title
            out.writeByte(0)
            out.writeByte(0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 3)
            writeUnsigned(out, 5)
            writeUnsigned(out, 9)
        }
    }.toByteArray()


    @Test fun decodesCarModeDecisionAndPreservesBothBranches() {
        val flow = AutomateFloDecoder.decode(sampleFlowWithCarModeDecision(), "Car mode")
        val condition = flow.nodes.first { it.type == AutomationBlockType.CONDITION }
        assertEquals("carModeEnabled", condition.config["expression"])
        assertTrue(flow.connections.any { it.fromNodeId == condition.id && it.fromPort == "YES" })
        assertTrue(flow.connections.any { it.fromNodeId == condition.id && it.fromPort == "NO" })
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    private fun sampleFlowWithCarModeDecision(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 4)
            writeUnsigned(out, 2)
            writeUnsigned(out, 2144) // FlowBeginning
            writeUnsigned(out, 2)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2402) // CarModeEnabled 1201
            writeUnsigned(out, 4)
            writeUnsigned(out, 0)
            writeUnsigned(out, 12)
            writeUnsigned(out, 0) // positive branch
            writeUnsigned(out, 0) // negative branch
            writeUnsigned(out, 0) // continuity
            writeUnsigned(out, 0) // FlowBeginning title
            out.writeByte(0)
            out.writeByte(0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 3) // back-reference to CarModeEnabled
        }
    }.toByteArray()


    @Test fun decodesExpressionDecisionWithPrimitiveBooleanExpression() {
        val flow = AutomateFloDecoder.decode(sampleFlowWithExpressionDecision(), "Expression decision")
        val condition = flow.nodes.first { it.type == AutomationBlockType.CONDITION }
        assertEquals("true", condition.config["expression"])
        assertEquals("1", condition.config["expressionTypeId"])
        assertTrue(flow.connections.any { it.fromNodeId == condition.id && it.fromPort == "YES" })
        assertTrue(flow.connections.any { it.fromNodeId == condition.id && it.fromPort == "NO" })
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    private fun sampleFlowWithExpressionDecision(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 4)
            writeUnsigned(out, 2)
            writeUnsigned(out, 2144) // FlowBeginning
            writeUnsigned(out, 2)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2116) // ExpressionDecision 1058
            writeUnsigned(out, 4)
            writeUnsigned(out, 0)
            writeUnsigned(out, 12)
            writeUnsigned(out, 0) // positive branch
            writeUnsigned(out, 0) // negative branch
            writeUnsigned(out, 2) // BooleanExpr type 1
            out.writeByte(1)
            writeUnsigned(out, 0) // FlowBeginning title
            out.writeByte(0)
            out.writeByte(0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 3) // back-reference to ExpressionDecision
        }
    }.toByteArray()


    @Test fun decodesActivityStartCategoriesExtrasFlagsAndLaunchOptionsExpressions() {
        val flow = AutomateFloDecoder.decode(sampleActivityStartWithExtras(), "Intent extras")
        val launch = flow.nodes.single { it.type == AutomationBlockType.OPEN_APP }
        assertEquals("[\"android.intent.category.DEFAULT\"]", launch.config["categoriesExpression"])
        assertEquals("{\"android.intent.extra.TEXT\":\"hello\"}", launch.config["extrasExpression"])
        assertEquals("0.0", launch.config["flagsExpression"])
        assertEquals("true", launch.config["chooserExpression"])
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    private fun sampleActivityStartWithExtras(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 4)
            writeUnsigned(out, 2)
            writeUnsigned(out, 2144)
            writeUnsigned(out, 2)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2002)
            writeUnsigned(out, 4)
            writeUnsigned(out, 0)
            writeUnsigned(out, 12)
            writeUnsigned(out, 0)
            writeStringExpression(out, "com.example.targetapp")
            writeStringExpression(out, "com.example.targetapp.MainActivity")
            repeat(3) { writeUnsigned(out, 0) } // action, URI, MIME
            writeStringExpression(out, "[\"android.intent.category.DEFAULT\"]")
            writeStringExpression(out, "{\"android.intent.extra.TEXT\":\"hello\"}")
            writeUnsigned(out, 208) // DoubleExpr flags
            out.writeDouble(0.0)
            writeUnsigned(out, 0) // launch options
            writeStringExpression(out, "true") // chooser expression
            writeUnsigned(out, 0) // FlowBeginning title
            out.writeByte(0)
            out.writeByte(0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 3) // top-level back-reference to ActivityStart
        }
    }.toByteArray()


    @Test fun decodesImplicitActivityStartWithoutPackage() {
        val flow = AutomateFloDecoder.decode(sampleImplicitActivityStart(), "Implicit intent")
        val launch = flow.nodes.single { it.type == AutomationBlockType.OPEN_APP }
        assertEquals("", launch.config["packageName"])
        assertEquals("android.intent.action.VIEW", launch.config["intentAction"])
        assertEquals("https://example.com", launch.config["dataUri"])
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    private fun sampleImplicitActivityStart(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 4)
            writeUnsigned(out, 2)
            writeUnsigned(out, 2144)
            writeUnsigned(out, 2)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 2002)
            writeUnsigned(out, 4)
            writeUnsigned(out, 0)
            writeUnsigned(out, 12)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0) // package
            writeUnsigned(out, 0) // activity class
            writeStringExpression(out, "android.intent.action.VIEW")
            writeStringExpression(out, "https://example.com")
            writeUnsigned(out, 0) // MIME
            repeat(5) { writeUnsigned(out, 0) } // category, extras, flags, options, chooser
            writeUnsigned(out, 0) // FlowBeginning title
            out.writeByte(0)
            out.writeByte(0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 0)
            writeUnsigned(out, 3)
        }
    }.toByteArray()

}
