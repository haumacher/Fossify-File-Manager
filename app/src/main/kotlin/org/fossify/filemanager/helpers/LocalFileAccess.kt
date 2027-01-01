package org.fossify.filemanager.helpers

import android.content.Context
import org.fossify.commons.extensions.createDirectorySync
import org.fossify.commons.extensions.getAndroidSAFFileItems
import org.fossify.commons.extensions.getFileInputStreamSync
import org.fossify.commons.extensions.getFileOutputStreamSync
import org.fossify.commons.extensions.getMimeType
import org.fossify.commons.extensions.getOTGItems
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isAccessibleWithSAFSdk30
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isRestrictedSAFOnlyRoot
import org.fossify.commons.extensions.needsStupidWritePermissions
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.tryFastDocumentDelete
import org.fossify.commons.models.FileDirItem
import org.fossify.filemanager.R
import org.fossify.filemanager.extensions.config
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class LocalFileAccess(private val context: Context) : FileAccess {
    companion object {
        private val SEPARATORS = Regex("[/\\x00]")
        private val INVALID_FAT_CHARACTERS = Regex("[\\x00-\\x1f\"*/:<>?\\\\|\\x7f]")
    }

    override val isReplacingAtomic = true

    override fun listFiles(folderPath: String): List<FileEntry> {
        var items: List<FileDirItem>? = null
        when {
            context.isRestrictedSAFOnlyRoot(folderPath) -> {
                context.getAndroidSAFFileItems(folderPath, true, false) { items = it }
            }

            context.isPathOnOTG(folderPath) && context.config.OTGTreeUri.isNotEmpty() -> {
                context.getOTGItems(folderPath, true, false) { items = it }
            }

            else -> return File(folderPath).listFiles()?.map { it.toEntry() }
                ?: throw FileNotFoundException(folderPath)
        }

        return items?.map { FileEntry(it.path, it.name, it.isDirectory, it.size, it.modified) }
            ?: throw FileNotFoundException(folderPath)
    }

    override fun openFile(path: String): InputStream {
        return context.getFileInputStreamSync(path) ?: throw FileNotFoundException(path)
    }

    override fun createFolder(parentPath: String, name: String): FileEntry {
        val path = getChildPath(parentPath, name)
        if (!context.createDirectorySync(path)) {
            throw IOException(context.getString(R.string.could_not_create_folder, path))
        }
        return FileEntry(path, name, isDirectory = true, size = 0, modified = 0)
    }

    override fun writeFile(
        parentPath: String,
        name: String,
        existing: FileEntry?,
        modified: Long,
        write: (OutputStream) -> Unit
    ) {
        val path = existing?.path ?: getChildPath(parentPath, name)
        if (isWritableDirectly(path)) {
            writeDirectly(path, write)
        } else {
            writeWithCommons(path, isNew = existing == null, write)
        }

        if (modified > 0 && context.config.keepLastModified) {
            File(path).setLastModified(modified)
        }
        context.rescanPaths(listOf(path))
    }

    override fun removeRemainder(parentPath: String, name: String) = Unit

    override fun getValidName(parentPath: String, name: String): String {
        // SD cards and USB drives are usually formatted with a variant of FAT
        val isInternal = "$parentPath/".startsWith("${context.internalStoragePath}/")
        val validName = name.replace(if (isInternal) SEPARATORS else INVALID_FAT_CHARACTERS, "_")
        return if (validName.isEmpty() || validName == "." || validName == "..") "_" else validName
    }

    // shared storage is case insensitive
    override fun getNameKey(name: String) = name.lowercase()

    private fun isWritableDirectly(path: String): Boolean {
        return !context.needsStupidWritePermissions(path)
                && !context.isRestrictedSAFOnlyRoot(path)
                && !context.isAccessibleWithSAFSdk30(path)
    }

    private fun writeDirectly(path: String, write: (OutputStream) -> Unit) {
        val file = File(path)
        // do not derive it from the actual name, that could already be as long as the file system allows
        val temporaryFile = File(file.parentFile, ".fossify-${System.nanoTime()}.part")
        try {
            FileOutputStream(temporaryFile).use(write)
            if (!temporaryFile.renameTo(file)) {
                throw IOException(context.getString(R.string.could_not_create_file, path))
            }
        } finally {
            temporaryFile.delete()
        }
    }

    private fun writeWithCommons(path: String, isNew: Boolean, write: (OutputStream) -> Unit) {
        var isComplete = false
        try {
            val stream = context.getFileOutputStreamSync(path, path.getMimeType())
                ?: throw IOException(context.getString(R.string.could_not_create_file, path))
            stream.use(write)
            isComplete = true
        } finally {
            if (!isComplete && isNew && !File(path).delete()) {
                context.tryFastDocumentDelete(path, false)
            }
        }
    }
}

private fun getChildPath(parentPath: String, name: String) = "${parentPath.trimEnd('/')}/$name"

private fun File.toEntry() = FileEntry(absolutePath, name, isDirectory, length(), lastModified())
