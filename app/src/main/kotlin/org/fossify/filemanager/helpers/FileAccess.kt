package org.fossify.filemanager.helpers

import android.app.Activity
import android.content.Context
import org.fossify.commons.helpers.ensureBackgroundThread
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

data class FileEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long
)

/**
 * Uniform access to local files and to documents providers, as needed for copying between them. All functions are
 * blocking and throw an [java.io.IOException] or a [SecurityException] on failure.
 */
interface FileAccess {
    fun listFiles(folderPath: String): List<FileEntry>

    fun openFile(path: String): InputStream

    fun createFolder(parentPath: String, name: String): FileEntry

    /**
     * Creates a file with the content provided by [write], or replaces the content of [existing]. A new file is removed
     * again if [write] fails. An existing one can be left incomplete in that case, see [isReplacingAtomic].
     */
    fun writeFile(
        parentPath: String,
        name: String,
        existing: FileEntry?,
        modified: Long,
        write: (OutputStream) -> Unit
    )

    /** Removes the empty file that can be left if [writeFile] failed to create [name] because of a lost connection. */
    fun removeRemainder(parentPath: String, name: String)

    /** Whether the old content is kept if writing to an existing file fails. */
    val isReplacingAtomic: Boolean

    /** Returns [name] with everything replaced that is not allowed at [parentPath]. */
    fun getValidName(parentPath: String, name: String): String

    /** Two files having the same key cannot exist in the same folder. */
    fun getNameKey(name: String): String
}

fun getFileAccess(context: Context, path: String): FileAccess {
    return when {
        path.isSafPath() -> SafFileAccess(context)
        path.isSharedUri() -> SharedFileAccess(context)
        else -> LocalFileAccess(context)
    }
}

/** Runs [operation] in the background and reports back on the main thread, unless the activity is gone by then. */
fun <T> Activity.runFileOperation(operation: () -> T, onSuccess: (T) -> Unit, onFailure: (Exception) -> Unit) {
    fun report(block: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                block()
            }
        }
    }

    ensureBackgroundThread {
        try {
            val result = callProvider(operation)
            report { onSuccess(result) }
        } catch (e: IOException) {
            report { onFailure(e) }
        } catch (e: SecurityException) {
            report { onFailure(e) }
        }
    }
}
