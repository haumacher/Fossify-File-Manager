package org.fossify.filemanager.helpers

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import org.fossify.filemanager.extensions.config
import org.fossify.filemanager.extensions.getSafSource
import org.fossify.filemanager.models.SafSource
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class SafDocument(
    val path: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val modified: Long
) {
    val isDirectory: Boolean get() = mimeType == Document.MIME_TYPE_DIR
}

/** Reads from documents providers. All functions may access the network, so never call them on the main thread. */
class SafClient(private val context: Context) {
    companion object {
        private const val LOADING_TIMEOUT_MS = 60_000L
        private const val REQUERY_INTERVAL_MS = 5_000L

        private val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED
        )
    }

    /**
     * Lists the folder at [path]. Providers can return a preliminary result while they are still fetching data. In that
     * case [onResult] is called with `isLoading = true` first, and again as soon as more data is available.
     *
     * @throws SecurityException if access to the source was not granted or has been revoked
     * @throws IOException if the provider fails to list the folder
     */
    fun listChildren(
        path: String,
        isActive: () -> Boolean,
        onResult: (documents: List<SafDocument>, isLoading: Boolean) -> Unit
    ) {
        val childrenUri = getChildrenUri(path)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LOADING_TIMEOUT_MS)

        while (isActive() && loadChildren(childrenUri, path, onResult)) {
            if (System.nanoTime() > deadline) {
                throw IOException("Timeout")
            }
        }
    }

    /** Returns true if the provider is still loading and the folder has to be queried again. */
    private fun loadChildren(
        childrenUri: Uri,
        path: String,
        onResult: (documents: List<SafDocument>, isLoading: Boolean) -> Unit
    ): Boolean {
        return queryChildren(childrenUri).use { cursor ->
            val extras = callProvider { cursor.extras }
            val isLoading = extras?.getBoolean(DocumentsContract.EXTRA_LOADING) == true
            val documents = callProvider { readDocuments(cursor, path) }
            if (documents.isEmpty() && !isLoading) {
                extras?.getString(DocumentsContract.EXTRA_ERROR)?.let { throw IOException(it) }
            }

            onResult(documents, isLoading)
            if (isLoading) {
                // the cursor has to stay open, providers may cancel loading once it gets closed
                awaitChange(cursor)
            }
            isLoading
        }
    }

    private fun getChildrenUri(path: String): Uri {
        val source = context.config.getSafSource(path) ?: throw SecurityException("Unknown source of $path")
        val treeUri = source.treeUri.toUri()
        val documentId = path.getSafDocumentId() ?: DocumentsContract.getTreeDocumentId(treeUri)
        return DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
    }

    fun getDisplayName(source: SafSource): String? {
        return try {
            context.contentResolver
                .query(source.rootDocumentUri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use {
                    // providers are free to ignore the projection
                    val column = it.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
                    if (it.moveToFirst()) it.getStringOrNull(column) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryChildren(childrenUri: Uri): Cursor {
        return callProvider { context.contentResolver.query(childrenUri, PROJECTION, null, null, null) }
            ?: throw FileNotFoundException(childrenUri.toString())
    }

    private fun readDocuments(cursor: Cursor, parentPath: String): List<SafDocument> {
        // providers are free to ignore the projection
        val idColumn = cursor.getColumnIndex(Document.COLUMN_DOCUMENT_ID)
        val nameColumn = cursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
        val mimeTypeColumn = cursor.getColumnIndex(Document.COLUMN_MIME_TYPE)
        val sizeColumn = cursor.getColumnIndex(Document.COLUMN_SIZE)
        val modifiedColumn = cursor.getColumnIndex(Document.COLUMN_LAST_MODIFIED)

        val documents = ArrayList<SafDocument>(cursor.count)
        while (cursor.moveToNext()) {
            val id = cursor.getStringOrNull(idColumn) ?: continue
            val name = cursor.getStringOrNull(nameColumn) ?: id.substringAfterLast('/')
            documents.add(
                SafDocument(
                    path = getSafChildPath(parentPath, id, name),
                    name = name,
                    mimeType = cursor.getStringOrNull(mimeTypeColumn).orEmpty(),
                    size = cursor.getLongOrZero(sizeColumn),
                    modified = cursor.getLongOrZero(modifiedColumn)
                )
            )
        }
        return documents
    }

    private fun awaitChange(cursor: Cursor) {
        val changed = CountDownLatch(1)
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = changed.countDown()
        }

        cursor.registerContentObserver(observer)
        try {
            // query again after a while even without notification, it could have been sent before we were listening
            changed.await(REQUERY_INTERVAL_MS, TimeUnit.MILLISECONDS)
        } finally {
            cursor.unregisterContentObserver(observer)
        }
    }

    private fun Cursor.getStringOrNull(column: Int) = if (column == -1) null else getString(column)

    private fun Cursor.getLongOrZero(column: Int) = if (column == -1) 0L else getLong(column)
}

/** Whatever goes wrong inside of a provider, it must not crash us. */
@Suppress("TooGenericExceptionCaught")
internal inline fun <T> callProvider(block: () -> T): T {
    return try {
        block()
    } catch (e: SecurityException) {
        throw e
    } catch (e: RuntimeException) {
        throw IOException(e.message, e)
    }
}
