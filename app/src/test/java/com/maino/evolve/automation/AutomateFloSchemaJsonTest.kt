package com.maino.evolve.automation

import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class AutomateFloSchemaJsonTest {
    private fun provenance(schemaJson: String, entries: Int = 1, schemaHash: String? = null): String {
        val actualHash = MessageDigest.getInstance("SHA-256")
            .digest(schemaJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        val hash = schemaHash ?: actualHash
        return """{"automate_version":"1.54.0","format_version":115,"apk_sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","generator_source":"AutomateWebBuilder reviewed extraction","generator_version":"1","schema_entries":$entries,"schema_sha256":"$hash"}"""
    }

    @Test fun verifiesSchemaDigestAndProvenanceBeforeAcceptingSchema() {
        val raw = """{"1000":{"id":1000,"cls":"example.Start","kind":"singleton"}}"""
        val schema = AutomateFloSchemaJson.parseVerified(raw, provenance(raw))
        assertTrue(schema.entries.containsKey(1000))
    }

    @Test fun rejectsSchemaDigestMismatchAndEntryCountMismatch() {
        val raw = """{"1000":{"id":1000,"cls":"example.Start","kind":"singleton"}}"""
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parseVerified(raw, provenance(raw, schemaHash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parseVerified(raw, provenance(raw, entries = 2))
        }
    }

    @Test fun rejectsMalformedOrUnknownProvenanceMetadata() {
        val raw = """{"1000":{"id":1000,"cls":"example.Start","kind":"singleton"}}"""
        val valid = provenance(raw)
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parseVerified(raw, valid.replace("\"format_version\":115", "\"format_version\":115.5"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parseVerified(raw, valid.dropLast(1) + ",\"unreviewed\":true}")
        }
    }
    @Test fun loadsGeneratedSchemaOperationsAndVersionGates() {
        val schema = AutomateFloSchemaJson.parse(
            """{"1000":{"id":1000,"cls":"example.Statement","kind":"struct","ops":[{"f":"id","op":"svar64"},{"f":"label","op":"utf","min":35}]}}"""
        )
        val entry = schema.entries.getValue(1000)
        assertEquals(FloWireSchemaEntry.Kind.STRUCT, entry.kind)
        assertEquals(FloWireOp.Kind.SVAR64, entry.operations[0].kind)
        assertEquals(35, entry.operations[1].minVersion)
    }

    @Test fun refusesManualOrUnknownLayouts() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Unknown","kind":"manual"}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Unknown","kind":"struct","ops":[{"f":"x","op":"guess"}]}}"""
            )
        }
    }

    @Test fun rejectsMismatchedSchemaIdsAndVersionRanges() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1001,"cls":"example.Bad","kind":"singleton"}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"utf","min":5,"max":2}]}}"""
            )
        }
    }

    @Test fun retainsStatementCastMetadataForEditableGraphPorts() {
        val schema = AutomateFloSchemaJson.parse(
            """{"1000":{"id":1000,"cls":"example.Statement","kind":"struct","ops":[{"f":"onComplete","op":"obj","cast":"statement"},{"f":"label","op":"utf"}]}}"""
        )
        val operations = schema.entries.getValue(1000).operations
        assertEquals("statement", operations.first().cast)
        assertNull(operations.last().cast)
    }

    @Test fun rejectsStatementCastOnNonObjectWireOperation() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"label","op":"utf","cast":"statement"}]}}"""
            )
        }
    }

    @Test fun rejectsNonStringCastMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"next","op":"obj","cast":12}]}}"""
            )
        }
    }

    @Test fun rejectsDuplicateStructFieldsAndStructsWithoutOperations() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"utf"},{"f":"x","op":"svar32"}]}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct"}}"""
            )
        }
    }

    @Test fun allowsSameFieldAcrossDisjointFormatWindows() {
        val schema = AutomateFloSchemaJson.parse(
            """{"1000":{"id":1000,"cls":"example.Versioned","kind":"struct","ops":[{"f":"value","op":"utf","min":0,"max":34},{"f":"value","op":"obj","min":35,"max":65535}]}}"""
        )
        assertEquals(2, schema.entries.getValue(1000).operations.size)
    }

    @Test fun rejectsOverlappingReadWindowsForTheSameField() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"value","op":"utf","min":0,"max":40},{"f":"value","op":"obj","min":35,"max":65535}]}}"""
            )
        }
    }

    @Test fun rejectsOperationsOnNonStructEntries() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"singleton","ops":[{"f":"x","op":"utf"}]}}"""
            )
        }
    }

    @Test fun rejectsUnverifiedPrimitiveAndBuiltinHandlers() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.CustomPrimitive","kind":"prim"}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.CustomBuiltin","kind":"builtin","builtin":"guess"}}"""
            )
        }
    }

    @Test fun rejectsUnknownEntryAndOperationMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"singleton","future":true}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"utf","future":true}]}}"""
            )
        }
    }

    @Test fun rejectsNonCanonicalIdsAndNonNumericDeclaredIds() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"01000":{"id":1000,"cls":"example.Bad","kind":"singleton"}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":"1000","cls":"example.Bad","kind":"singleton"}}"""
            )
        }
    }

    @Test fun rejectsCoercedNonStringSchemaValues() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":123,"kind":"singleton"}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":123}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":123}]}}"""
            )
        }
    }

    @Test fun permitsLegacyPairMetadataOnlyOnVarargs() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"utf","legacy2":35}]}}"""
            )
        }
        val schema = AutomateFloSchemaJson.parse(
            """{"1000":{"id":1000,"cls":"example.Legacy","kind":"struct","ops":[{"f":"args","op":"varargs","legacy2":35}]}}"""
        )
        assertEquals(35, schema.entries.getValue(1000).operations.single().legacyPairBefore)
    }

    @Test fun rejectsFloatingPointAndCoercedNumericMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000.0,"cls":"example.Bad","kind":"singleton"}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"utf","min":"5"}]}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"utf","max":5.5}]}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"varargs","legacy2":"35"}]}}"""
            )
        }
    }

    @Test fun rejectsVersionGatesOutsideAutomateFormatRange() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"utf","min":65536}]}}"""
            )
        }
    }

    @Test fun requiresDeclaredIdsAndRejectsOverflowingVersionNumbers() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"cls":"example.Bad","kind":"singleton"}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"utf","min":4294967296}]}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"struct","ops":[{"f":"x","op":"varargs","legacy2":4294967296}]}}"""
            )
        }
    }

    @Test fun rejectsNonArrayOperationsMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloSchemaJson.parse(
                """{"1000":{"id":1000,"cls":"example.Bad","kind":"singleton","ops":"not-an-array"}}"""
            )
        }
    }
}
