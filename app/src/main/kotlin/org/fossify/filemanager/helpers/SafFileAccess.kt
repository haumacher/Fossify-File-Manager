package org.fossify.filemanager.helpers

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import org.fossify.filemanager.extensions.getSafDocumentUri
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

class SafFileAccess(private val context: Context) : FileAccess {
    private val resolver = context.contentResolver
    private val documents = SafDocuments(context)

    override fun listFiles(folderPath: String): List<FileEntry> {
        var children = emptyList<SafDocument>()
        SafClient(context).listChildren(folderPath, { true }) { result, _ -> children = result }
        return children.map { FileEntry(it.path, it.name, it.isDirectory, it.size, it.modified) }
    }

    override fun openFile(path: String): InputStream {
        return callProvider { resolver.openInputStream(getUri(path)) } ?: throw FileNotFoundException(path)
    }

    override fun createFolder(parentPath: String, name: String): FileEntry {
        val uri = documents.create(getUri(parentPath), Document.MIME_TYPE_DIR, name)
        val path = getSafChildPath(parentPath, DocumentsContract.getDocumentId(uri), name)
        return FileEntry(path, name, isDirectory = true, size = 0, modified = 0)
    }

    override fun writeFile(
        parentPath: String,
        name: String,
        existing: FileEntry?,
        modified: Long,
        write: (OutputStream) -> Unit
    ) {
        if (existing != null) {
            // Do not write to a temporary file first. Document management systems would treat that as another document,
            // and the existing one would lose its history, tags and shares.
            documents.write(getUri(existing.path), "wt", write)
            return
        }

        val uri = documents.create(getUri(parentPath), documents.getMimeType(name), name)
        var isComplete = false
        try {
            documents.write(uri, "w", write)
            isComplete = true
        } finally {
            if (!isComplete) {
                documents.tryDelete(uri)
            }
        }
    }

    // providers can keep a file they failed to upload, and would choose another name for the next one
    override fun removeRemainder(parentPath: String, name: String) {
        listFiles(parentPath)
            .filter { it.name == name && !it.isDirectory && it.size == 0L }
            .forEach { documents.delete(getUri(it.path)) }
    }

    override val isReplacingAtomic = false

    override fun getValidName(parentPath: String, name: String) = name

    override fun getNameKey(name: String) = name

    private fun getUri(path: String): Uri {
        return context.getSafDocumentUri(path) ?: throw SecurityException("Unknown source of $path")
    }
}
