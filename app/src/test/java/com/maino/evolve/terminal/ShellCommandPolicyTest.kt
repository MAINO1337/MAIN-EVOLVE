package com.maino.evolve.terminal

import org.junit.Assert.*
import org.junit.Test

class ShellCommandPolicyTest {
    @Test fun permitsOnlyExactReadOnlyDiagnostics() {
        assertEquals("id", ShellCommandPolicy.validate(" id "))
        assertEquals("cmd wifi status", ShellCommandPolicy.validate("cmd   wifi status"))
    }

    @Test fun rejectsShellOperatorsAndUnlistedCommands() {
        assertNull(ShellCommandPolicy.validate("id; reboot"))
        assertNull(ShellCommandPolicy.validate("settings put global airplane_mode_on 1"))
        assertNull(ShellCommandPolicy.validate("cat /data/system/packages.xml"))
        assertNull(ShellCommandPolicy.validate("id && whoami"))
    }

    @Test fun rejectsEmptyAndOversizedCommands() {
        assertNull(ShellCommandPolicy.validate(""))
        assertNull(ShellCommandPolicy.validate("x".repeat(161)))
    }
}
