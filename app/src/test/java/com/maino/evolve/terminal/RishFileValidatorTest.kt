package com.maino.evolve.terminal

import org.junit.Assert.*
import org.junit.Test

class RishFileValidatorTest {
    @Test fun acceptsExpectedRishScriptHeaderAndDexReference() {
        val script = "#!/system/bin/sh\n# load rish_shizuku.dex\n".toByteArray()
        assertTrue(RishFileValidator.isValidScript(script))
    }

    @Test fun rejectsOrdinaryShellScript() {
        assertFalse(RishFileValidator.isValidScript("#!/system/bin/sh\necho hello".toByteArray()))
    }

    @Test fun acceptsDexMagicAndVersionBytes() {
        assertTrue(RishFileValidator.isValidDex(byteArrayOf(
            0x64, 0x65, 0x78, 0x0A, 0x30, 0x33, 0x39, 0x00
        )))
    }

    @Test fun rejectsNonDexAndTruncatedFiles() {
        assertFalse(RishFileValidator.isValidDex("not a dex".toByteArray()))
        assertFalse(RishFileValidator.isValidDex(byteArrayOf(0x64, 0x65, 0x78)))
    }

    @Test fun rejectsScriptsWithNullBytesAndOversizedPayloads() {
        val withNull = "#!/system/bin/sh\n# rish_shizuku.dex\n\u0000".toByteArray()
        assertFalse(RishFileValidator.isValidScript(withNull))
        assertFalse(RishFileValidator.isValidScript(ByteArray(8 * 1024 * 1024 + 1)))
    }

    @Test fun atomicReplacementPreservesOldFileUntilNewFileIsReady() {
        val directory = java.nio.file.Files.createTempDirectory("evolve-rish-test").toFile()
        try {
            val target = java.io.File(directory, "rish")
            target.writeBytes("old-working-script".toByteArray())
            RishBridge.replacePrivateFile(directory, "rish", "new-working-script".toByteArray())
            assertEquals("new-working-script", target.readText())
            assertFalse(java.io.File(directory, "rish.tmp").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun atomicReplacementRejectsPathTraversalAndEmptyPayload() {
        val directory = java.nio.file.Files.createTempDirectory("evolve-rish-guard").toFile()
        try {
            assertTrue(runCatching {
                RishBridge.replacePrivateFile(directory, "../outside", byteArrayOf(1))
            }.isFailure)
            assertTrue(runCatching {
                RishBridge.replacePrivateFile(directory, "rish", byteArrayOf())
            }.isFailure)
        } finally {
            directory.deleteRecursively()
        }
    }
}
