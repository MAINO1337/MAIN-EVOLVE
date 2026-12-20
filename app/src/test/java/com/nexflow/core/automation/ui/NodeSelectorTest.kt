package com.nexflow.core.automation.ui

import com.nexflow.core.flowschema.Locator
import com.nexflow.core.flowschema.TargetSpec
import com.nexflow.core.flowschema.WindowKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NodeSelectorTest {
    private fun snapshot(nodes: List<UiNode>) = ScreenSnapshot(
        identity = ScreenIdentity(
            serviceEpoch = 1L,
            revision = 1L,
            windowId = 7,
            packageName = "com.example.app",
            displayId = 0,
            rotation = 0,
            bounds = UiBounds(0, 0, 1080, 2400),
            contentBounds = UiBounds(0, 80, 1080, 2300),
            displayBounds = UiBounds(0, 0, 1080, 2400)
        ),
        capturedAtUptimeMs = 100L,
        nodes = nodes
    )

    private fun node(path: List<Int>, top: Int, text: String = "Continue") = UiNode(
        path = path,
        resourceId = "com.example.app:id/continue",
        text = text,
        contentDescription = null,
        className = "android.widget.Button",
        bounds = UiBounds(10, top, 300, top + 80),
        visible = true,
        enabled = true,
        clickable = true,
        checked = null
    )

    private fun target(occurrence: Int? = null) = TargetSpec(
        primary = Locator.Node(
            packageName = "com.example.app",
            window = WindowKind.APP,
            resourceId = "com.example.app:id/continue"
        ),
        occurrence = occurrence
    )

    @Test fun resolvesUniqueResourceIdWithoutGuessing() {
        val result = NodeSelector.resolve(snapshot(listOf(node(listOf(0), 100))), target())
        assertTrue(result is UiResult.Available)
        assertEquals(listOf(0), (result as UiResult.Available).value.node.path)
    }

    @Test fun ambiguousMatchesFailClosedUnlessOccurrenceIsExplicit() {
        val screen = snapshot(listOf(node(listOf(0), 300), node(listOf(1), 100)))
        val ambiguous = NodeSelector.resolve(screen, target())
        assertTrue(ambiguous is UiResult.Failed && ambiguous.reason == UiFailure.AMBIGUOUS)
        val selected = NodeSelector.resolve(screen, target(occurrence = 1))
        assertTrue(selected is UiResult.Available)
        assertEquals(listOf(0), (selected as UiResult.Available).value.node.path)
    }

    @Test fun refusesTargetsFromAnotherPackage() {
        val wrong = TargetSpec(
            primary = Locator.Node(packageName = "com.other.app", resourceId = "com.other.app:id/continue")
        )
        val result = NodeSelector.resolve(snapshot(listOf(node(listOf(0), 100))), wrong)
        assertTrue(result is UiResult.Failed && result.reason == UiFailure.WRONG_WINDOW)
    }

    @Test fun clickableAncestorIsUsedOnlyWhenExplicitlyAllowed() {
        val parent = node(emptyList(), 100).copy(clickable = true)
        val child = node(listOf(0), 110).copy(clickable = false)
        val screen = snapshot(listOf(parent, child))
        assertEquals(null, NodeSelector.clickTarget(screen, child, allowClickableAncestor = false))
        assertEquals(parent.path, NodeSelector.clickTarget(screen, child, allowClickableAncestor = true)?.path)
    }
}
