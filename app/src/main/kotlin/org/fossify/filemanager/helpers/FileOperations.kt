package org.fossify.filemanager.helpers

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.helpers.isSafPath
import org.fossify.commons.models.FileDirItem

/**
 * Modifies files on behalf of the user, no matter where they are located. Implementations can ask the user for missing
 * permissions, and tell them about failures. Callbacks are called on the main thread.
 *
 * For reading and writing the content of files see [FileAccess].
 */
interface FileOperations {
    /** Calls [callback] with the new path, or with null on failure, for example if the name is taken already. */
    fun rename(file: FileDirItem, newName: String, callback: (newPath: String?) -> Unit)

    /** All [files] have to be located in the same storage location. */
    fun delete(files: List<FileDirItem>, allowFolders: Boolean, callback: (wasSuccess: Boolean) -> Unit)
}

fun getFileOperations(activity: BaseSimpleActivity, path: String): FileOperations {
    return if (path.isSafPath()) SafFileOperations(activity) else LocalFileOperations(activity)
}
