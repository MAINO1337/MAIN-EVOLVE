package com.maino.evolve.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateThisUiCapturePolicyTest {
    @Test fun ignoresOwnSystemAndKeyboardPackages() {
        assertTrue(AutomateThisUiCapturePolicy.shouldIgnorePackage("com.maino.evolve", "com.maino.evolve", null))
        assertTrue(AutomateThisUiCapturePolicy.shouldIgnorePackage("com.android.systemui", "com.maino.evolve", null))
        assertTrue(AutomateThisUiCapturePolicy.shouldIgnorePackage("com.google.android.inputmethod.latin", "com.maino.evolve", "com.google.android.inputmethod.latin"))
        assertFalse(AutomateThisUiCapturePolicy.shouldIgnorePackage("com.example.app", "com.maino.evolve", "com.google.android.inputmethod.latin"))
    }

    @Test fun excludesPasswordSensitiveAndSensitiveNamedViews() {
        assertTrue(AutomateThisUiCapturePolicy.isSensitiveNode(true, false, "com.example:id/input"))
        assertTrue(AutomateThisUiCapturePolicy.isSensitiveNode(false, true, "com.example:id/input"))
        assertTrue(AutomateThisUiCapturePolicy.isSensitiveNode(false, false, "com.example:id/password_field"))
        assertFalse(AutomateThisUiCapturePolicy.isSensitiveNode(false, false, "com.example:id/continue_button"))
    }

    @Test fun storedAttributesContainOnlyStructuralMetadata() {
        val attributes = AutomateThisUiCapturePolicy.attributes(
            UiCaptureMetadata(
                eventType = "UI_NODE_CLICKED",
                packageName = "com.example.app",
                viewId = "com.example.app:id/continue",
                className = "android.widget.Button",
                clickable = true,
                editable = false
            )
        )
        assertTrue(attributes.contains("packageName=com.example.app"))
        assertTrue(attributes.contains("viewId=com.example.app:id/continue"))
        assertTrue(attributes.contains("className=android.widget.Button"))
        assertTrue(attributes.contains("clickable=true"))
        assertFalse(attributes.contains("text="))
        assertFalse(attributes.contains("contentDescription="))
        assertFalse(attributes.contains("password="))
    }

    @Test fun attributeValuesCannotBreakTheKeyValueProtocol() {
        val attributes = AutomateThisUiCapturePolicy.attributes(
            UiCaptureMetadata("UI_NODE_CLICKED", "com.example;app", "id=button", "Button")
        )
        assertFalse(attributes.contains("com.example;app"))
        assertFalse(attributes.contains("id=button"))
    }
}
