package com.maino.evolve.storage

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class StorageScanResult(
    val report: StorageAuditReport,
    val items: List<StorageItem>,
    val scanLimitReached: Boolean
)

/**
 * Scans media visible through Android's scoped MediaStore access and files inside a folder
 * explicitly selected through ACTION_OPEN_DOCUMENT_TREE. It never deletes or moves content.
 */
class AndroidStorageScanner(
    private val maxItems: Int = 10_000,
    private val maxHashBytes: Long = 2L * 1024L * 1024L * 1024L,
    private val maxTreeDepth: Int = 12
) {
    init {
        require(maxItems in 1..50_000)
        require(maxHashBytes >= 0)
        require(maxTreeDepth in 1..32)
    }

    suspend fun scanSharedMedia(context: Context, onProgress: (Int) -> Unit = {}): StorageScanResult = withContext(Dispatchers.IO) {
        val resolver = context.applicationContext.contentResolver
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        val items = mutableListOf<StorageItem>()
        var unsupported = 0
        var reachedLimit = false
        var processedCount = 0
        val mediaTypes = mutableListOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE,
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO,
            MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            mediaTypes += MediaStore.Files.FileColumns.MEDIA_TYPE_DOCUMENT
        }
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${mediaTypes.joinToString(",") { "?" }})"
        val args = mediaTypes.map { it.toString() }.toTypedArray()
        resolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")
            ?.use { cursor ->
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    if (processedCount > 0 && processedCount % 25 == 0) withContext(Dispatchers.Main) { onProgress(processedCount) }
                    if (processedCount >= maxItems) {
                        reachedLimit = true
                        break
                    }
                    processedCount++
                    val id = cursor.long(MediaStore.MediaColumns._ID) ?: continue
                    val uri = ContentUris.withAppendedId(collection, id)
                    val item = cursor.toStorageItem(uri, resolver)
                    if (item == null) unsupported++ else items += item
                }
            } ?: run { unsupported++ }
        StorageScanResult(StorageAuditEngine().analyse(items, unsupported), items, reachedLimit)
    }

    suspend fun scanSelectedTree(context: Context, treeUri: Uri, onProgress: (Int) -> Unit = {}): StorageScanResult =
        withContext(Dispatchers.IO) {
            require(DocumentsContract.isTreeUri(treeUri)) { "Select a folder using the Android folder picker." }
            val resolver = context.applicationContext.contentResolver
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val queue = ArrayDeque<Pair<String, Int>>()
            val visited = mutableSetOf<String>()
            val items = mutableListOf<StorageItem>()
            var unsupported = 0
            var reachedLimit = false
            var processedCount = 0
            queue.add(rootId to 0)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            while (queue.isNotEmpty()) {
                coroutineContext.ensureActive()
                val (parentId, depth) = queue.removeFirst()
                if (!visited.add(parentId)) continue
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        coroutineContext.ensureActive()
                        val mime = cursor.string(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        if (mime != DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (processedCount > 0 && processedCount % 25 == 0) withContext(Dispatchers.Main) { onProgress(processedCount) }
                            if (processedCount >= maxItems) {
                                reachedLimit = true
                                queue.clear()
                                break
                            }
                            processedCount++
                        }
                        val documentId = cursor.string(DocumentsContract.Document.COLUMN_DOCUMENT_ID) ?: continue
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < maxTreeDepth) queue.add(documentId to depth + 1)
                            else unsupported++
                            continue
                        }
                        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                        val name = cursor.string(DocumentsContract.Document.COLUMN_DISPLAY_NAME) ?: "Unnamed file"
                        val size = cursor.long(DocumentsContract.Document.COLUMN_SIZE) ?: 0L
                        val modified = cursor.long(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.div(1000L)
                        val hash = if (size in 1..maxHashBytes) hashContent(resolver, uri) else null
                        if (size > maxHashBytes || hash == null) unsupported++
                        items += StorageItem(uri.toString(), name, mime, size.coerceAtLeast(0), modified, hash)
                    }
                } ?: run { unsupported++ }
            }
            StorageScanResult(StorageAuditEngine().analyse(items, unsupported), items, reachedLimit)
        }

    private suspend fun Cursor.toStorageItem(uri: Uri, resolver: android.content.ContentResolver): StorageItem? {
        val name = string(MediaStore.MediaColumns.DISPLAY_NAME) ?: return null
        val size = long(MediaStore.MediaColumns.SIZE)?.coerceAtLeast(0) ?: return null
        val mime = string(MediaStore.MediaColumns.MIME_TYPE)
        val modified = long(MediaStore.MediaColumns.DATE_MODIFIED)
        val hash = if (size in 1..maxHashBytes) hashContent(resolver, uri) else null
        return StorageItem(uri.toString(), name, mime, size, modified, hash)
    }

    private suspend fun hashContent(resolver: android.content.ContentResolver, uri: Uri): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val source = resolver.openInputStream(uri) ?: return null
            source.use { input ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxHashBytes) return null
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun Cursor.string(column: String): String? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getString(index) else null
    }

    private fun Cursor.long(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getLong(index) else null
    }
}
