package dev.haven.app.library

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.database.Cursor
import java.util.Locale

data class ScannedMediaFile(
    val documentId: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
)

data class LibraryScanResult(
    val files: List<ScannedMediaFile>,
    val inaccessibleFolders: Int,
    val truncated: Boolean
) {
    val videoFiles: List<ScannedMediaFile>
        get() = files.filter { it.mimeType.startsWith("video/") || isVideoExtension(it.displayName) }

    companion object {
        private val VIDEO_EXTENSIONS = setOf("mkv", "mp4", "m4v", "avi", "mov", "wmv", "webm", "ts", "m2ts")

        fun isVideoExtension(name: String): Boolean {
            val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return extension in VIDEO_EXTENSIONS
        }
    }
}

/**
 * Read-only SAF scanner. It never deletes or moves files and stops at a fixed
 * file limit so a large drive cannot monopolise the app process.
 */
class SafLibraryScanner(
    private val resolver: ContentResolver,
    private val maxFiles: Int = 20_000
) {
    fun scan(treeUri: Uri): LibraryScanResult {
        require(DocumentsContract.isTreeUri(treeUri)) { "Choose a folder, not an individual file." }
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val pending = ArrayDeque<String>()
        val visited = HashSet<String>()
        val files = mutableListOf<ScannedMediaFile>()
        var inaccessible = 0
        var truncated = false
        pending.add(rootId)

        while (pending.isNotEmpty()) {
            val parentId = pending.removeFirst()
            if (!visited.add(parentId)) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val cursor: Cursor? = try {
                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                    ),
                    null, null, null
                )
            } catch (_: Exception) {
                inaccessible++
                null
            }
            if (cursor == null) {
                inaccessible++
                continue
            }
            cursor.use {
                val idCol = it.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = it.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = it.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = it.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (idCol < 0 || nameCol < 0 || mimeCol < 0) {
                    inaccessible++
                    return@use
                }
                while (it.moveToNext()) {
                    val id = it.getString(idCol) ?: continue
                    val name = it.getString(nameCol).orEmpty()
                    val mime = it.getString(mimeCol).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        pending.add(id)
                    } else {
                        if (files.size >= maxFiles) {
                            truncated = true
                            pending.clear()
                            break
                        }
                        val size = if (sizeCol >= 0 && !it.isNull(sizeCol)) it.getLong(sizeCol) else -1L
                        files += ScannedMediaFile(id, name, mime, size)
                    }
                }
            }
        }
        return LibraryScanResult(files, inaccessible, truncated)
    }
}
