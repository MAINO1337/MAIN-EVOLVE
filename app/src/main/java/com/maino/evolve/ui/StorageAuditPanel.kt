package com.maino.evolve.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.storage.StorageScanResult
import com.maino.evolve.storage.DuplicateGroup
import com.maino.evolve.storage.StorageCleanupPlanner
import java.util.Locale

@Composable
fun StorageAuditPanel(
    result: StorageScanResult?,
    status: String,
    scanning: Boolean,
    onScanSharedMedia: () -> Unit,
    onCancelScan: () -> Unit,
    onSelectFolder: () -> Unit,
    onDeleteMediaDuplicates: (List<String>) -> Unit
) {
    var pendingGroup by remember(result) { mutableStateOf<DuplicateGroup?>(null) }
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.075f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("DEEP STORAGE AUDIT", color = Color(0xFFD6C8FF), fontSize = 12.sp)
            Text(status, color = Color(0xFFB9B5D4), fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = if (scanning) onCancelScan else onScanSharedMedia,
                    modifier = Modifier.weight(1f)
                ) { Text(if (scanning) "CANCEL SCAN" else "SCAN MEDIA", fontSize = 9.sp) }
                OutlinedButton(
                    onClick = onSelectFolder,
                    enabled = !scanning,
                    modifier = Modifier.weight(1f)
                ) { Text("SCAN FOLDER", fontSize = 9.sp) }
            }
            if (result != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StorageMetric("FILES", result.report.scannedItems.toString(), Modifier.weight(1f))
                    StorageMetric("DUPLICATES", result.report.duplicateGroups.size.toString(), Modifier.weight(1f))
                    StorageMetric("POTENTIAL", formatBytes(result.report.potentialReclaimableBytes), Modifier.weight(1f))
                }
                result.report.duplicateGroups.take(3).forEach { group ->
                    Column(Modifier.fillMaxWidth().padding(top = 3.dp)) {
                        Text(
                            "${group.items.size} exact matches • ${formatBytes(group.reclaimableBytes)} recoverable",
                            color = Color(0xFF9CE9DA), fontSize = 10.sp
                        )
                        Text(
                            group.items.joinToString("  ·  ") { it.displayName }.take(180),
                            color = Color(0xFFE5E1F6), fontSize = 10.sp
                        )
                        Text(
                            "KEEP ORIGINAL: ${group.items.first().displayName}",
                            color = Color(0xFFB8A6FF), fontSize = 9.sp
                        )
                        TextButton(onClick = { pendingGroup = group }) {
                            Text("REVIEW DUPLICATE REMOVAL", color = Color(0xFFE4C987), fontSize = 9.sp)
                        }
                    }
                }
                if (result.scanLimitReached) {
                    Text("Scan limit reached. Run another scan to inspect a different subset.", color = Color(0xFFE4C987), fontSize = 9.sp)
                }
                if (result.report.unsupportedItems > 0) {
                    Text(
                        "${result.report.unsupportedItems} items could not be fully hashed or read.",
                        color = Color(0xFFB9B5D4), fontSize = 9.sp
                    )
                }
            }
            Text(
                "Exact-content matching only. No files are deleted during an audit. Cloud storage is a separate account scan.",
                color = Color(0xFF9C98B8), fontSize = 9.sp
            )
            pendingGroup?.let { group ->
                AlertDialog(
                    onDismissRequest = { pendingGroup = null },
                    title = { Text("Remove exact duplicate copies?") },
                    text = {
                        Text(
                            "Keep ${group.items.first().displayName} as the original and request removal of ${group.items.size - 1} exact copies. Android will show its own final approval screen. This cannot be undone from EVOLVE."
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val plan = StorageCleanupPlanner().plan(group, group.items.first().uri)
                            pendingGroup = null
                            onDeleteMediaDuplicates(plan.duplicateUris)
                        }) { Text("CONTINUE") }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingGroup = null }) { Text("CANCEL") }
                    }
                )
            }
        }
    }
}

@Composable
private fun StorageMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = Color.White.copy(alpha = 0.06f),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(Modifier.padding(9.dp)) {
            Text(label, color = Color(0xFFB8B0DE), fontSize = 8.sp)
            Text(value, color = Color.White, fontSize = 12.sp)
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "${bytes} B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 1024.0) String.format(Locale.US, "%.1f MB", mb)
    else String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
