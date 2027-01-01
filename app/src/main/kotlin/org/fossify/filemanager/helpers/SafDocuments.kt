package org.fossify.filemanager.helpers

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import org.fossify.filemanager.R
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream

/** Modifies single documents of documents providers. */
class SafDocuments(private val context: Context) {
    companion object {
        private const val GENERIC_MIME_TYPE = "application/octet-stream"
    }

    private val resolver = context.contentResolver

    fun create(parentUri: Uri, mimeType: String, name: String): Uri {
        return callProvider { DocumentsContract.createDocument(resolver, parentUri, mimeType, name) }
            ?: throw IOException(context.getString(R.string.could_not_create_file, name))
    }

    fun write(uri: Uri, mode: String, write: (OutputStream) -> Unit) {
        val stream = callProvider { resolver.openOutputStream(uri, mode) }
            ?: throw FileNotFoundException(uri.toString())
        stream.use(write)
    }

    fun rename(uri: Uri, name: String): Uri {
        // the URI stays the same if nothing is returned
        return callProvider { DocumentsContract.renameDocument(resolver, uri, name) } ?: uri
    }

    /** Deletes folders with everything they contain. */
    fun delete(uri: Uri) {
        if (!callProvider { DocumentsContract.deleteDocument(resolver, uri) }) {
            throw IOException(context.getString(R.string.unknown_error_occurred))
        }
    }

    fun tryDelete(uri: Uri) {
        try {
            delete(uri)
        } catch (_: IOException) {
        } catch (_: SecurityException) {
        }
    }

    /** Providers append the default extension of the MIME type if the name has a different one, e.g. `a.jpeg.jpg`. */
    fun getMimeType(name: String): String {
        val extension = name.substringAfterLast('.', "")
        val mimeTypes = MimeTypeMap.getSingleton()
        return mimeTypes.getMimeTypeFromExtension(extension)
            ?.takeIf { mimeTypes.getExtensionFromMimeType(it) == extension }
            ?: GENERIC_MIME_TYPE
    }
}
