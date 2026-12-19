package com.maino.evolve.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkflowImportIdPolicyTest {
    @Test fun collisionSuffixPreservesTheOriginalIdAndCreatesANewDraftId() {
        assertEquals("macrodroid-42-import-copy-1", WorkflowImportIdPolicy.resolve("macrodroid-42", "copy-1"))
    }
}
