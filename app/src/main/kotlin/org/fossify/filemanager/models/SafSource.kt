package org.fossify.filemanager.models

import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import org.fossify.filemanager.helpers.getSafRootPath
import java.util.UUID

/** A folder of a documents provider (cloud, network share, …) the user granted us access to. */
data class SafSource(val name: String, val treeUri: String) {
    // derived from the URI, so that paths stay valid if the same folder is removed and added again
    val id: String get() = UUID.nameUUIDFromBytes(treeUri.toByteArray()).toString()

    val rootPath: String get() = getSafRootPath(id)

    val rootDocumentUri: Uri
        get() = getDocumentUri(DocumentsContract.getTreeDocumentId(treeUri.toUri()))

    fun getDocumentUri(documentId: String): Uri {
        return DocumentsContract.buildDocumentUriUsingTree(treeUri.toUri(), documentId)
    }
}
