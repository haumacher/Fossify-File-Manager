package org.fossify.filemanager.helpers

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.FileConflictDialog
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.FileEntry
import org.fossify.commons.helpers.getFileAccess
import org.fossify.commons.helpers.isSafPath
import org.fossify.commons.helpers.isSharedUri
import org.fossify.commons.helpers.runFileOperation
import org.fossify.commons.models.FileDirItem
import org.fossify.filemanager.R
import org.fossify.filemanager.services.CopyService

/** Clarifies everything that needs the user's attention, before files are copied or moved in the background. */
class CopyStarter(
    private val activity: BaseSimpleActivity,
    private val files: List<FileDirItem>,
    private val destination: String,
    private val isMove: Boolean = false,
    private val onStarted: () -> Unit
) {
    private class Conflict(val sourcePath: String, val existing: FileEntry)

    private val resolutions = HashMap<String, Int>()

    fun start() {
        when {
            files.any { it.getParentPath() == destination } -> activity.toast(R.string.source_and_destination_same)
            files.any { it.isDirectory && "$destination/".startsWith("${it.path}/") } -> {
                activity.toast(R.string.copying_into_itself)
            }

            else -> requestLocalAccess { resolveConflicts() }
        }
    }

    private fun requestLocalAccess(callback: () -> Unit) {
        val localPath = (files.map { it.path } + destination).firstOrNull { !it.isSafPath() && !it.isSharedUri() }
        if (localPath == null) {
            callback()
            return
        }

        activity.handleSAFDialog(localPath) { isGranted ->
            if (isGranted) {
                activity.handleSAFDialogSdk30(localPath) {
                    if (it) {
                        callback()
                    }
                }
            }
        }
    }

    private fun resolveConflicts() {
        activity.runFileOperation(
            operation = { findConflicts() },
            onSuccess = { askForResolution(it) },
            onFailure = { activity.showErrorToast(it) }
        )
    }

    private fun findConflicts(): List<Conflict> {
        val access = getFileAccess(activity, destination)
        val existingFiles = access.listFiles(destination).associateBy { access.getNameKey(it.name) }
        return files.mapNotNull { file ->
            val key = access.getNameKey(access.getValidName(destination, file.name))
            // files and folders cannot replace each other, both are kept in that case
            existingFiles[key]
                ?.takeIf { it.isDirectory == file.isDirectory }
                ?.let { Conflict(file.path, it) }
        }
    }

    private fun askForResolution(conflicts: List<Conflict>) {
        val conflict = conflicts.firstOrNull()
        if (conflict == null) {
            startService()
            return
        }

        val existing = FileDirItem(conflict.existing.path, conflict.existing.name, conflict.existing.isDirectory)
        FileConflictDialog(activity, existing, conflicts.size > 1) { resolution, applyForAll ->
            if (applyForAll) {
                conflicts.forEach { resolutions[it.sourcePath] = resolution }
                startService()
            } else {
                resolutions[conflict.sourcePath] = resolution
                askForResolution(conflicts.drop(1))
            }
        }
    }

    private fun startService() {
        // copying works without the permission as well, there is just no progress to be seen
        activity.handleNotificationPermission {
            val entries = files.map { FileEntry(it.path, it.name, it.isDirectory, it.size, it.modified) }
            CopyService.start(activity, CopyRequest(entries, destination, resolutions, isMove))
            activity.toast(if (isMove) R.string.moving else R.string.copying)
            onStarted()
        }
    }
}
