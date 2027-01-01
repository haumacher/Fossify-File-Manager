package org.fossify.filemanager.dialogs

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.CreateNewFolderDialog
import org.fossify.commons.extensions.isAValidFilename
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.filemanager.R
import org.fossify.filemanager.helpers.getFileAccess
import org.fossify.filemanager.helpers.isSafPath
import org.fossify.filemanager.helpers.runFileOperation

/** Asks for a name and creates a folder at [parentPath], which can be located at a documents provider. */
fun createFolder(
    activity: BaseSimpleActivity,
    parentPath: String,
    existingNames: List<String>,
    callback: (path: String) -> Unit
) {
    if (!parentPath.isSafPath()) {
        CreateNewFolderDialog(activity, parentPath, callback)
        return
    }

    EnterNameDialog(activity, R.string.create_new_folder, "") { name ->
        when {
            !name.isAValidFilename() -> activity.toast(R.string.invalid_name)
            name in existingNames -> activity.toast(R.string.name_taken)
            else -> activity.runFileOperation(
                operation = { getFileAccess(activity, parentPath).createFolder(parentPath, name) },
                onSuccess = { callback(it.path) },
                onFailure = { activity.showErrorToast(it) }
            )
        }
    }
}
