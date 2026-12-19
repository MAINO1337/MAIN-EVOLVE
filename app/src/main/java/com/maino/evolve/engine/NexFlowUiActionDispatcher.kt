package com.maino.evolve.engine

import com.maino.evolve.accessibility.EvolveAccessibilityService
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationNode
import com.nexflow.core.automation.ui.NodeCommand
import com.nexflow.core.automation.ui.NodeSelector
import com.nexflow.core.automation.ui.ScreenSnapshot
import com.nexflow.core.automation.ui.UiFailure
import com.nexflow.core.automation.ui.UiNodeDriver
import com.nexflow.core.automation.ui.UiResult
import com.nexflow.core.flowschema.GlobalAction
import com.nexflow.core.flowschema.Locator
import com.nexflow.core.flowschema.ScrollDirection
import com.nexflow.core.flowschema.TargetSpec
import com.nexflow.core.flowschema.TextMatch
import com.nexflow.core.flowschema.TextMatchMode
import com.nexflow.core.flowschema.WindowKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * EVOLVE adapter over NexFlow's Apache-2.0 node driver. It reads one foreground snapshot
 * for the requested action, never logs screen text, fails on ambiguous selectors, and
 * rechecks the persisted approval immediately before the platform dispatch.
 */
internal class NexFlowUiActionDispatcher {
    fun dispatch(
        node: AutomationNode,
        variables: Map<String, String>,
        isApprovalCurrent: () -> Boolean
    ): WorkflowActionOutcome =
        try {
            runBlocking(Dispatchers.IO) {
                if (!isApprovalCurrent()) return@runBlocking denied()
                val resolvedConfig = linkedMapOf<String, String>()
                for ((key, raw) in node.config) {
                    val resolved = NexFlowUiConfigResolver.resolve(raw, variables).getOrElse {
                        return@runBlocking WorkflowActionOutcome(false, "UI configuration expression could not be resolved.")
                    }
                    resolvedConfig[key] = resolved
                }
                val resolvedNode = node.copy(config = resolvedConfig)
                val service = EvolveAccessibilityService.current()
                    ?: return@runBlocking WorkflowActionOutcome(false, "Accessibility service is not enabled or connected.")
                val driver = service.uiDriver()
                    ?: return@runBlocking WorkflowActionOutcome(false, "Accessibility node driver is unavailable.")
                val packageName = if (resolvedNode.type == AutomationBlockType.UI_GLOBAL_ACTION) {
                    driver.foregroundPackage() ?: return@runBlocking WorkflowActionOutcome(false, "No readable foreground app is available.")
                } else {
                    resolvedNode.config["packageName"].orEmpty()
                }
                if (resolvedNode.type != AutomationBlockType.UI_GLOBAL_ACTION &&
                    !isValidPackageName(packageName)
                ) return@runBlocking WorkflowActionOutcome(false, "Resolved target package name is invalid.")
                val observed = driver.observe(packageName)
                val snapshot = (observed as? UiResult.Available)?.value
                    ?: return@runBlocking failed(observed, "Could not read the configured foreground app.")
                if (!isApprovalCurrent()) return@runBlocking denied()

                val target = if (resolvedNode.type == AutomationBlockType.UI_GLOBAL_ACTION) null else buildTarget(resolvedNode)
                    ?: return@runBlocking WorkflowActionOutcome(false, "UI selector configuration is invalid or incomplete.")
                val acceptsFreshSnapshot: (ScreenSnapshot) -> Boolean = { isApprovalCurrent() }
                val result = when (resolvedNode.type) {
                    AutomationBlockType.UI_TAP_NODE -> driver.tap(
                        snapshot,
                        requireNotNull(target),
                        allowClickableAncestor = resolvedNode.config["allowClickableAncestor"]?.toBooleanStrictOrNull() ?: false,
                        acceptsFreshSnapshot = acceptsFreshSnapshot,
                        onDispatchStarted = {}
                    )
                    AutomationBlockType.UI_SET_TEXT -> setText(
                        driver, snapshot, requireNotNull(target), packageName,
                        resolvedNode.config["value"].orEmpty(), acceptsFreshSnapshot
                    )
                    AutomationBlockType.UI_SET_CHECKED -> setChecked(
                        driver, snapshot, requireNotNull(target),
                        resolvedNode.config["checked"]?.toBooleanStrictOrNull() ?: return@runBlocking WorkflowActionOutcome(false, "Checked state must be true or false."),
                        acceptsFreshSnapshot
                    )
                    AutomationBlockType.UI_SCROLL -> {
                        val direction = runCatching { ScrollDirection.valueOf(resolvedNode.config["direction"].orEmpty().uppercase()) }.getOrNull()
                            ?: return@runBlocking WorkflowActionOutcome(false, "Scroll direction is invalid.")
                        driver.perform(snapshot, requireNotNull(target), NodeCommand.Scroll(direction), acceptsFreshSnapshot, {})
                    }
                    AutomationBlockType.UI_GLOBAL_ACTION -> {
                        val action = runCatching { GlobalAction.valueOf(resolvedNode.config["action"].orEmpty().uppercase()) }.getOrNull()
                            ?: return@runBlocking WorkflowActionOutcome(false, "Global action is invalid.")
                        driver.global(snapshot, action, acceptsFreshSnapshot, {})
                    }
                    else -> return@runBlocking WorkflowActionOutcome(false, "Unsupported NexFlow UI action: ${resolvedNode.type.name}.")
                }
                when (result) {
                    is UiResult.Available<*> -> WorkflowActionOutcome(true, "UI action dispatched through the NexFlow node driver.")
                    is UiResult.Failed -> WorkflowActionOutcome(
                        false,
                        "UI action stopped: ${result.reason}" + (result.candidateCount?.let { " (candidates=$it)" } ?: "")
                    )
                }
            }
        } catch (error: Exception) {
            WorkflowActionOutcome(false, "UI action failed safely: ${error.javaClass.simpleName}.")
        }

    private suspend fun setText(
        driver: UiNodeDriver,
        snapshot: ScreenSnapshot,
        target: TargetSpec,
        packageName: String,
        value: String,
        acceptsFreshSnapshot: (ScreenSnapshot) -> Boolean
    ): UiResult<Unit> {
        val match = NodeSelector.resolve(snapshot, target)
        val matchedNode = (match as? UiResult.Available)?.value?.node
            ?: return match as UiResult.Failed
        if (!matchedNode.editable) return UiResult.Failed(UiFailure.TARGET_NOT_ACTIONABLE)
        if (!matchedNode.focused) {
            val focus = driver.perform(snapshot, target, NodeCommand.Focus, acceptsFreshSnapshot, {})
            if (focus is UiResult.Failed) return focus
            if (!acceptsFreshSnapshot(snapshot)) return UiResult.Failed(UiFailure.PRECONDITION_FAILED)
            val refreshed = driver.observe(packageName)
            val freshSnapshot = (refreshed as? UiResult.Available)?.value
                ?: return refreshed as UiResult.Failed
            return driver.perform(freshSnapshot, target, NodeCommand.SetText(value), acceptsFreshSnapshot, {})
        }
        return driver.perform(snapshot, target, NodeCommand.SetText(value), acceptsFreshSnapshot, {})
    }

    private suspend fun setChecked(
        driver: UiNodeDriver,
        snapshot: ScreenSnapshot,
        target: TargetSpec,
        desired: Boolean,
        acceptsFreshSnapshot: (ScreenSnapshot) -> Boolean
    ): UiResult<Unit> {
        val match = NodeSelector.resolve(snapshot, target)
        val matchedNode = (match as? UiResult.Available)?.value?.node
            ?: return match as UiResult.Failed
        val current = matchedNode.checked ?: return UiResult.Failed(UiFailure.TARGET_NOT_ACTIONABLE)
        if (current == desired) return UiResult.Available(Unit)
        return driver.perform(snapshot, target, NodeCommand.ToggleChecked, acceptsFreshSnapshot, {})
    }

    private fun buildTarget(node: AutomationNode): TargetSpec? {
        val packageName = node.config["packageName"]?.takeIf { it.isNotBlank() } ?: return null
        val resourceId = node.config["resourceId"]?.takeIf { it.isNotBlank() }
        val textValue = node.config["text"]?.takeIf { it.isNotBlank() }
        val descriptionValue = node.config["contentDescription"]?.takeIf { it.isNotBlank() }
        val className = node.config["className"]?.takeIf { it.isNotBlank() }
        if (resourceId == null && textValue == null && descriptionValue == null && className == null) return null
        val textMode = runCatching { TextMatchMode.valueOf((node.config["textMode"]?.takeIf { it.isNotBlank() } ?: "EXACT").uppercase()) }.getOrNull() ?: return null
        val descriptionMode = runCatching { TextMatchMode.valueOf((node.config["contentDescriptionMode"]?.takeIf { it.isNotBlank() } ?: "EXACT").uppercase()) }.getOrNull() ?: return null
        val occurrenceRaw = node.config["occurrence"].orEmpty()
        val occurrence = if (occurrenceRaw.isBlank()) null else occurrenceRaw.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return TargetSpec(
            primary = Locator.Node(
                packageName = packageName,
                window = WindowKind.APP,
                resourceId = resourceId,
                text = textValue?.let { TextMatch(textMode, it) },
                contentDescription = descriptionValue?.let { TextMatch(descriptionMode, it) },
                className = className,
                visible = true,
                enabled = true
            ),
            occurrence = occurrence
        )
    }

    private fun isValidPackageName(value: String): Boolean {
        if (value.isBlank() || value.length > 255 || value.any { it.isWhitespace() }) return false
        val segments = value.split('.')
        return segments.size >= 2 && segments.all { segment ->
            segment.isNotEmpty() &&
                segment.first().isLetter() &&
                segment.drop(1).all { it.isLetterOrDigit() || it == '_' }
        }
    }

    private fun denied() = WorkflowActionOutcome(false, "Workflow approval was revoked before UI dispatch.")

    private fun failed(result: UiResult<*>, message: String): WorkflowActionOutcome = when (result) {
        is UiResult.Available<*> -> WorkflowActionOutcome(false, message)
        is UiResult.Failed -> WorkflowActionOutcome(false, "$message ${result.reason}.")
    }
}
