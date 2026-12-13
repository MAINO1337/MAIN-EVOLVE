package com.maino.evolve.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageAuditEngineTest {
    private val hash = "a".repeat(64)

    @Test fun onlyExactHashesAreGrouped() {
        val items = listOf(
            StorageItem("content://one", "photo.jpg", "image/jpeg", 100, 10, hash),
            StorageItem("content://two", "photo-copy.jpg", "image/jpeg", 100, 20, hash),
            StorageItem("content://three", "same-size.jpg", "image/jpeg", 100, 30, null)
        )
        val report = StorageAuditEngine().analyse(items)
        assertEquals(1, report.duplicateGroups.size)
        assertEquals(100L, report.potentialReclaimableBytes)
        assertEquals("photo-copy.jpg", report.duplicateGroups.single().items.first().displayName)
    }

    @Test fun noHashesMeansNoDuplicateClaims() {
        val report = StorageAuditEngine().analyse(
            listOf(StorageItem("content://one", "a.jpg", "image/jpeg", 10, null))
        )
        assertTrue(report.duplicateGroups.isEmpty())
    }
}
