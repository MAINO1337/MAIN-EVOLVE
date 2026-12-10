package com.maino.evolve.observer

import org.junit.Assert.*
import org.junit.Test

class AccessibilitySignalSanitizerTest {
    @Test fun acceptsOnlyStructuralMetadata() {
        val result = AccessibilitySignalSanitizer.sanitize(
            "com.example.app", "CLICK", "android.widget.Button", "com.example:id/continue", false
        )
        assertNotNull(result)
        assertEquals("com.example.app", result?.packageName)
        assertEquals("CLICK", result?.eventType)
    }

    @Test fun rejectsPasswordNodes() {
        assertNull(AccessibilitySignalSanitizer.sanitize(
            "com.example.app", "CLICK", "android.widget.Button", "continue", true
        ))
    }

    @Test fun rejectsEditableTextControls() {
        assertNull(AccessibilitySignalSanitizer.sanitize(
            "com.example.app", "CLICK", "android.widget.EditText", "username", false
        ))
    }

    @Test fun rejectsUnknownEventTypesAndBlankPackages() {
        assertNull(AccessibilitySignalSanitizer.sanitize("", "CLICK", "Button", "id", false))
        assertNull(AccessibilitySignalSanitizer.sanitize("com.example.app", "TEXT", "Button", "id", false))
    }

    @Test fun boundsStructuralIdentifiers() {
        val result = AccessibilitySignalSanitizer.sanitize(
            "com.example.app", "SCREEN", "C".repeat(250), "I".repeat(300), false
        )
        assertEquals(180, result?.className?.length)
        assertEquals(240, result?.viewId?.length)
    }
}
