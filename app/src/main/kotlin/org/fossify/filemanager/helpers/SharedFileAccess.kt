package org.fossify.filemanager.helpers

import android.content.Context
import androidx.core.net.toUri
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Whether this is the URI of a file another app has shared with us, in contrast to a path. */
fun String.isSharedUri() = startsWith("content://") || startsWith("file://")

/** Reads single files other apps have shared with us by URI. There are no folders, and nothing can be written. */
class SharedFileAccess(private val context: Context) : FileAccess {
    override fun openFile(path: String): InputStream {
        return callProvider { context.contentResolver.openInputStream(path.toUri()) }
            ?: throw FileNotFoundException(path)
    }

    override fun listFiles(folderPath: String) = unsupported(folderPath)

    override fun createFolder(parentPath: String, name: String) = unsupported(parentPath)

    override fun writeFile(
        parentPath: String,
        name: String,
        existing: FileEntry?,
        modified: Long,
        write: (OutputStream) -> Unit
    ) = unsupported(parentPath)

    override fun removeRemainder(parentPath: String, name: String) = unsupported(parentPath)

    override val isReplacingAtomic = false

    override fun getValidName(parentPath: String, name: String) = name

    override fun getNameKey(name: String) = name

    private fun unsupported(path: String): Nothing = throw IOException("Not a folder: $path")
}
