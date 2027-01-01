package org.fossify.filemanager.helpers

import android.provider.DocumentsContract
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getSafDocumentUri
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.SafDocuments
import org.fossify.commons.helpers.SafFileAccess
import org.fossify.commons.helpers.getSafChildPath
import org.fossify.commons.helpers.runFileOperation
import org.fossify.commons.models.FileDirItem
import org.fossify.filemanager.R

/** Modifies files of documents providers. */
class SafFileOperations(private val activity: BaseSimpleActivity) : FileOperations {
    private val documents = SafDocuments(activity)

    override fun rename(file: FileDirItem, newName: String, callback: (newPath: String?) -> Unit) {
        activity.runFileOperation(
            operation = {
                val parentPath = file.getParentPath()
                // providers would choose another name on their own
                if (SafFileAccess(activity).listFiles(parentPath).any { it.name == newName }) {
                    null
                } else {
                    val newUri = documents.rename(getUri(file), newName)
                    getSafChildPath(parentPath, DocumentsContract.getDocumentId(newUri), newName)
                }
            },
            onSuccess = { newPath ->
                if (newPath == null) {
                    activity.toast(R.string.name_taken)
                }
                callback(newPath)
            },
            onFailure = {
                activity.showErrorToast(it)
                callback(null)
            }
        )
    }

    override fun delete(files: List<FileDirItem>, allowFolders: Boolean, callback: (wasSuccess: Boolean) -> Unit) {
        activity.runFileOperation(
            operation = {
                files.filter { allowFolders || !it.isDirectory }.forEach { documents.delete(getUri(it)) }
            },
            onSuccess = { callback(true) },
            onFailure = {
                activity.showErrorToast(it)
                callback(false)
            }
        )
    }

    private fun getUri(file: FileDirItem) = activity.getSafDocumentUri(file.path)
        ?: throw SecurityException("Unknown source of ${file.path}")
}
