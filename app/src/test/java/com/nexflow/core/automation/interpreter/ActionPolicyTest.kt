package com.nexflow.core.automation.interpreter

import com.nexflow.core.automation.model.Action
import com.nexflow.core.automation.model.ActionType
import com.nexflow.core.automation.model.Flow
import com.nexflow.core.automation.model.TriggerLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPolicyTest {
    @Test fun countsDirectSmsCallAndHttpActionsAgainstTheirBudgets() {
        assertEquals(RateLimitCategory.SMS, RateLimitCategory.of(action(ActionType.SEND_SMS)))
        assertEquals(RateLimitCategory.CALL, RateLimitCategory.of(action(ActionType.CALL_PHONE)))
        assertEquals(RateLimitCategory.HTTP, RateLimitCategory.of(action(ActionType.HTTP_REQUEST)))
        assertNull(RateLimitCategory.of(action(ActionType.OPEN_APP)))
    }

    @Test fun recognisesPercentEncodedAndLegacyCallShortcutUris() {
        val encoded = action(ActionType.LAUNCH_SHORTCUT, mapOf(
            "intent_uri" to "intent:#Intent;action=android.intent.action.%43ALL;end"
        ))
        val legacy = action(ActionType.LAUNCH_SHORTCUT, mapOf(
            "intent_uri" to "intent:#Intent;#action(android.intent.action.CALL);end"
        ))
        assertEquals(RateLimitCategory.CALL, RateLimitCategory.of(encoded))
        assertEquals(RateLimitCategory.CALL, RateLimitCategory.of(legacy))
    }

    @Test fun rateLimiterEnforcesSlidingWindowAndResetsOnlyAfterWindowExpires() {
        var now = 1_000L
        val limiter = SlidingWindowRateLimiter(nowMillis = { now })
        val flow = flow()
        val call = action(ActionType.CALL_PHONE)
        repeat(5) { assertTrue(limiter.tryAcquire(flow, call, RateLimitCategory.CALL)) }
        assertFalse(limiter.tryAcquire(flow, call, RateLimitCategory.CALL))
        now += 59_999L
        assertFalse(limiter.tryAcquire(flow, call, RateLimitCategory.CALL))
        now += 1L
        assertTrue(limiter.tryAcquire(flow, call, RateLimitCategory.CALL))
    }

    @Test fun budgetsAreIsolatedByFlowAndCategory() {
        val limiter = SlidingWindowRateLimiter(nowMillis = { 10_000L })
        val first = flow("first")
        val second = flow("second")
        repeat(5) { assertTrue(limiter.tryAcquire(first, action(ActionType.CALL_PHONE), RateLimitCategory.CALL)) }
        assertTrue(limiter.tryAcquire(second, action(ActionType.CALL_PHONE), RateLimitCategory.CALL))
        assertTrue(limiter.tryAcquire(first, action(ActionType.HTTP_REQUEST), RateLimitCategory.HTTP))
    }

    @Test fun callShortcutAndDirectCallShareTheSameBudget() {
        val limiter = SlidingWindowRateLimiter(nowMillis = { 10_000L })
        val flow = flow()
        repeat(4) { assertTrue(limiter.tryAcquire(flow, action(ActionType.CALL_PHONE), RateLimitCategory.CALL)) }
        val shortcut = action(ActionType.LAUNCH_SHORTCUT, mapOf(
            "intent_uri" to "intent:#Intent;action=android.intent.action.CALL;end"
        ))
        assertTrue(limiter.tryAcquire(flow, shortcut, RateLimitCategory.CALL))
        assertFalse(limiter.tryAcquire(flow, action(ActionType.CALL_PHONE), RateLimitCategory.CALL))
    }

    private fun action(type: ActionType, config: Map<String, String> = emptyMap()) =
        Action("action", type, config, 0, true)

    private fun flow(id: String = "flow") = Flow(
        id = id,
        schemaVersion = 1,
        name = id,
        description = "",
        author = null,
        tags = emptyList(),
        enabled = true,
        createdAt = 0L,
        updatedAt = 0L,
        triggers = emptyList(),
        triggerLogic = TriggerLogic.ANY,
        conditions = emptyList(),
        actions = emptyList(),
        variables = emptyList()
    )
}
