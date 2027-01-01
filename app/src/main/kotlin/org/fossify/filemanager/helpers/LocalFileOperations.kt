package org.fossify.filemanager.helpers

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.deleteFiles
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.renameFile
import org.fossify.commons.extensions.toast
import org.fossify.commons.models.FileDirItem
import org.fossify.filemanager.R
import org.fossify.filemanager.extensions.isPathOnRoot

/** Leaves the work to the commons library, or to root tools where it cannot help. */
class LocalFileOperations(private val activity: BaseSimpleActivity) : FileOperations {
    override fun rename(file: FileDirItem, newName: String, callback: (newPath: String?) -> Unit) {
        val newPath = "${file.getParentPath()}/$newName"
        // allow changing nothing but the case
        val isSameFile = file.path.equals(newPath, ignoreCase = true)
        val error = when {
            !activity.getDoesFilePathExist(file.path) -> {
                activity.getString(R.string.source_file_doesnt_exist, file.path)
            }

            !isSameFile && activity.getDoesFilePathExist(newPath) -> activity.getString(R.string.name_taken)
            else -> null
        }

        if (error != null) {
            activity.toast(error)
            callback(null)
            return
        }

        activity.renameFile(file.path, newPath, false) { wasSuccess, _ ->
            activity.runOnUiThread { callback(if (wasSuccess) newPath else null) }
        }
    }

    override fun delete(files: List<FileDirItem>, allowFolders: Boolean, callback: (wasSuccess: Boolean) -> Unit) {
        if (activity.isPathOnRoot(files.first().path)) {
            RootHelpers(activity).deleteFiles(ArrayList(files))
            return
        }

        activity.deleteFiles(files, allowFolders) { wasSuccess ->
            activity.runOnUiThread {
                if (!wasSuccess) {
                    activity.toast(R.string.unknown_error_occurred)
                }
                callback(wasSuccess)
            }
        }
    }
}
