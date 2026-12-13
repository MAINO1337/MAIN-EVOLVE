package com.maino.evolve.storage

data class StorageItem(
    val uri: String,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val modifiedEpochSeconds: Long?,
    val sha256: String? = null
) {
    init {
        require(uri.isNotBlank())
        require(sizeBytes >= 0)
        require(sha256 == null || sha256.matches(Regex("[a-fA-F0-9]{64}")))
    }
}

data class DuplicateGroup(val sha256: String, val items: List<StorageItem>) {
    val reclaimableBytes: Long
        get() = items.drop(1).sumOf { it.sizeBytes }
}

data class StorageAuditReport(
    val scannedItems: Int,
    val totalBytes: Long,
    val duplicateGroups: List<DuplicateGroup>,
    val unsupportedItems: Int
) {
    val potentialReclaimableBytes: Long
        get() = duplicateGroups.sumOf { it.reclaimableBytes }
}

/** Groups exact-content duplicates only. Similar names/sizes are never treated as duplicates. */
class StorageAuditEngine {
    fun analyse(items: List<StorageItem>, unsupportedItems: Int = 0): StorageAuditReport {
        require(unsupportedItems >= 0)
        val groups = items.asSequence()
            .filter { !it.sha256.isNullOrBlank() }
            .groupBy { it.sha256!!.lowercase() }
            .filterValues { it.size > 1 }
            .map { (hash, matches) ->
                DuplicateGroup(hash, matches.sortedWith(
                    compareByDescending<StorageItem> { it.modifiedEpochSeconds ?: 0L }
                        .thenBy { it.displayName.lowercase() }
                ))
            }
            .sortedByDescending { it.reclaimableBytes }
        return StorageAuditReport(
            scannedItems = items.size,
            totalBytes = items.sumOf { it.sizeBytes },
            duplicateGroups = groups,
            unsupportedItems = unsupportedItems
        )
    }
}


data class StorageDeletionPlan(
    val originalUri: String,
    val duplicateUris: List<String>,
    val expectedReclaimableBytes: Long,
    val requiresUserConfirmation: Boolean = true
)

/** Creates a reviewable plan only; execution belongs to a separate Android consent flow. */
class StorageCleanupPlanner {
    fun plan(group: DuplicateGroup, keepUri: String): StorageDeletionPlan {
        require(group.items.size > 1) { "A duplicate group must contain at least two files." }
        require(group.items.all { it.sha256?.equals(group.sha256, ignoreCase = true) == true }) {
            "Every item must have the exact group content hash."
        }
        require(group.items.map { it.uri }.distinct().size == group.items.size) {
            "Duplicate group contains repeated file references."
        }
        require(group.items.any { it.uri == keepUri }) { "The selected original must belong to this duplicate group." }
        val duplicates = group.items.filterNot { it.uri == keepUri }
        require(duplicates.isNotEmpty()) { "There are no duplicate copies to remove." }
        return StorageDeletionPlan(
            originalUri = keepUri,
            duplicateUris = duplicates.map { it.uri },
            expectedReclaimableBytes = duplicates.sumOf { it.sizeBytes }
        )
    }
}
