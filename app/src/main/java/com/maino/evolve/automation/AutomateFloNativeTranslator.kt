package com.maino.evolve.automation

/**
 * Conservative conversion from the verified Automate v114 inspection model to
 * MAINO's editable graph. Unknown semantics remain opaque; no imported block
 * is interpreted as permission to execute a device action.
 */
object AutomateFloNativeTranslator {
    data class TranslationReport(
        val flow: AutomationFlow,
        val convertedCount: Int,
        val opaqueCount: Int,
        val warnings: List<String>
    )

    fun translate(
        name: String,
        blocks: List<AutomateFloBlockSummary>,
        sourceVersion: Int,
        originalBase64: String
    ): TranslationReport {
        require(blocks.isNotEmpty()) { "No decoded Automate blocks are available to convert." }
        require(blocks.size <= AutomationFlowCodec.MAX_BLOCKS) {
            "Decoded graph exceeds the native editor limit of ${AutomationFlowCodec.MAX_BLOCKS} blocks."
        }
        val ordered = blocks.distinctBy { it.statementId }
        require(ordered.size == blocks.size) { "Automate graph contains duplicate statement IDs." }
        val idByStatement = ordered.associate { it.statementId to "flo-${it.statementId}" }
        val warnings = mutableListOf<String>()
        var converted = 0
        val nodes = ordered.map { block ->
            val type = nativeType(block.typeId)
            if (type == null) {
                warnings += "Block ${block.statementId} (${block.typeName}) retained as opaque: semantics are not mapped."
                AutomationNode(
                    id = idByStatement.getValue(block.statementId),
                    type = AutomationBlockType.OPAQUE_IMPORTED,
                    title = "Automate: ${block.typeName}",
                    config = block.fields + mapOf(
                        "automateTypeId" to block.typeId.toString(),
                        "statementId" to block.statementId.toString(),
                        "cellX" to block.cellX.toString(),
                        "cellY" to block.cellY.toString(),
                        "translationStatus" to "OPAQUE_UNMAPPED"
                    )
                )
            } else {
                converted++
                val config = block.fields.toMutableMap()
                config["automateTypeId"] = block.typeId.toString()
                config["statementId"] = block.statementId.toString()
                when (block.typeId) {
                    1046 -> block.fields["durationSeconds"]?.toDoubleOrNull()?.let {
                        config["durationMs"] = (it * 1000.0).toLong().coerceAtLeast(0).toString()
                    }
                    1012 -> {
                        config["name"] = block.fields["variable"].orEmpty()
                        config["value"] = block.fields["value"].orEmpty()
                    }
                    1221 -> config["packageName"] = block.fields["packageName"].orEmpty()
                    1120 -> config["message"] = block.fields["message"].orEmpty()
                    1021 -> config["thresholdPercent"] = block.fields["minLevel"].orEmpty()
                    1146 -> config["ssid"] = block.fields["ssid"].orEmpty()
                }
                AutomationNode(
                    id = idByStatement.getValue(block.statementId),
                    type = type,
                    title = block.typeName,
                    config = config
                )
            }
        }
        val connections = ordered.flatMap { block ->
            block.connections.mapNotNull { (sourcePort, targetStatement) ->
                val target = idByStatement[targetStatement]
                if (target == null) {
                    warnings += "Connection from ${block.statementId} references missing statement ${targetStatement}; edge omitted."
                    null
                } else {
                    val port = when (sourcePort) {
                        "onPositive" -> "YES"
                        "onNegative" -> "NO"
                        else -> "NEXT"
                    }
                    AutomationConnection(idByStatement.getValue(block.statementId), port, target)
                }
            }
        }.distinct()
        require(connections.size <= AutomationFlowCodec.MAX_CONNECTIONS) {
            "Decoded graph exceeds the native editor connection limit."
        }
        val flow = AutomationFlow(
            name = name.ifBlank { "Imported Automate flow" },
            nodes = nodes,
            connections = connections,
            sourceFormat = "LLAMALAB_FLO_TRANSLATED_V114",
            sourceVersion = sourceVersion.toString(),
            sourceExtensions = mapOf(
                "originalFloBase64" to org.json.JSONArray().put(originalBase64).toString()
                    .let { it.substring(1, it.length - 1) },
                "translation" to "{\"converted\":$converted,\"opaque\":${nodes.size - converted}}"
            )
        )
        return TranslationReport(flow, converted, nodes.size - converted, warnings.distinct())
    }

    private fun nativeType(typeId: Int): AutomationBlockType? = when (typeId) {
        1072 -> AutomationBlockType.TRIGGER
        1046 -> AutomationBlockType.WAIT
        1221 -> AutomationBlockType.OPEN_APP
        1146 -> AutomationBlockType.CHECK_WIFI_SSID
        1120 -> AutomationBlockType.SHOW_NOTIFICATION
        1012 -> AutomationBlockType.SET_VARIABLE
        1021 -> AutomationBlockType.CHECK_BATTERY
        1147 -> AutomationBlockType.CHECK_NETWORK
        1149 -> AutomationBlockType.ACTION
        1155 -> AutomationBlockType.CONDITION
        1114 -> AutomationBlockType.ACTION
        1093 -> AutomationBlockType.LOG_EVENT
        // Car-mode semantics are intentionally not guessed into a native condition.
        else -> null
    }
}
