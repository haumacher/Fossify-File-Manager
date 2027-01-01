package org.fossify.filemanager.dialogs

import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.handleHiddenFolderPasswordProtection
import org.fossify.commons.extensions.handleLockedFolderOpening
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.isRestrictedSAFOnlyRoot
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.RadioItem
import org.fossify.filemanager.R
import org.fossify.filemanager.adapters.PickFolderAdapter
import org.fossify.filemanager.databinding.DialogPickFolderBinding
import org.fossify.filemanager.extensions.config
import org.fossify.filemanager.helpers.FileEntry
import org.fossify.filemanager.helpers.StorageLocations
import org.fossify.filemanager.helpers.getFileAccess
import org.fossify.filemanager.helpers.getPathSegments
import org.fossify.filemanager.helpers.getRootPath
import org.fossify.filemanager.helpers.isSafPath
import org.fossify.filemanager.helpers.runFileOperation
import org.fossify.filemanager.models.StorageLocation
import org.fossify.filemanager.views.LocationBar

/**
 * Lets the user pick a folder of any storage location, including the ones provided by other apps. [onDismissed] is
 * called whenever the dialog goes away, after [callback] if a folder was picked.
 */
class PickFolderDialog(
    private val activity: BaseSimpleActivity,
    private var currentPath: String,
    private val isRootAllowed: Boolean,
    private val onDismissed: () -> Unit = {},
    private val callback: (path: String) -> Unit
) : LocationBar.Listener {
    private val config = activity.config
    private val binding = DialogPickFolderBinding.inflate(activity.layoutInflater)
    private val adapter = PickFolderAdapter(activity) { open(it.path) }
    private var locations = emptyList<StorageLocation>()
    private var showHidden = config.shouldShowHidden()
    private var folders = emptyList<FileEntry>()

    // null while loading and after a failure
    private var loadedPath: String? = null
    private var dialog: AlertDialog? = null

    init {
        binding.apply {
            pickFolderLocations.isAddingEnabled = false
            pickFolderLocations.listener = this@PickFolderDialog
            pickFolderPath.onSegmentClicked = { open(it) }
            pickFolderList.adapter = adapter
            pickFolderProgress.setIndicatorColor(activity.getProperPrimaryColor())
            pickFolderCreate.setOnClickListener {
                // wait for the names already in use
                if (loadedPath == currentPath) {
                    createFolder(activity, currentPath, folders.map { it.name }) { open(it) }
                }
            }
            pickFolderFavorites.beVisibleIf(config.favorites.isNotEmpty())
            pickFolderFavorites.setOnClickListener { pickFavorite() }
            pickFolderShowHidden.beVisibleIf(!showHidden)
            pickFolderShowHidden.setOnClickListener {
                activity.handleHiddenFolderPasswordProtection {
                    showHidden = true
                    it.beGone()
                    open(currentPath)
                }
            }
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { onDismissed() }
            .apply {
                activity.setupDialogStuff(binding.root, this, R.string.select_destination) { alertDialog ->
                    dialog = alertDialog
                    alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { confirm() }
                    alertDialog.onBackPressedDispatcher.addCallback(alertDialog) { goBack() }
                }
            }

        loadLocations()
        open(currentPath)
    }

    override fun locationClicked(location: StorageLocation) = open(location.path)

    private fun loadLocations() {
        ensureBackgroundThread {
            val newLocations = StorageLocations(activity).load()
                .filter { it.accessRequestUri == null && (isRootAllowed || it.path != "/") }
            activity.runOnUiThread {
                locations = newLocations
                updatePath()
            }
        }
    }

    private fun updatePath() {
        val rootPath = locations.getRootPath(activity, currentPath)
        val segments = getPathSegments(currentPath, rootPath)
        binding.pickFolderLocations.update(locations, rootPath, isCollapsed = segments.isNotEmpty())
        binding.pickFolderPath.update(segments)
    }

    private fun open(path: String) {
        activity.handleLockedFolderOpening(path) { isUnlocked ->
            if (isUnlocked) {
                currentPath = path
                loadedPath = null
                updatePath()
                adapter.folders = emptyList()
                binding.pickFolderPlaceholder.beGone()
                binding.pickFolderProgress.show()

                if (!path.isSafPath() && activity.isRestrictedSAFOnlyRoot(path)) {
                    activity.handleAndroidSAFDialog(path) {
                        if (it) {
                            load(path)
                        } else {
                            binding.pickFolderProgress.hide()
                        }
                    }
                } else {
                    load(path)
                }
            }
        }
    }

    private fun load(path: String) {
        activity.runFileOperation(
            operation = { getFileAccess(activity, path).listFiles(path) },
            onSuccess = { files ->
                if (path == currentPath) {
                    loadedPath = path
                    folders = files.filter { it.isDirectory }
                    binding.pickFolderProgress.hide()
                    adapter.folders = folders
                        .filter { showHidden || !it.name.startsWith('.') }
                        .sortedBy { it.name.lowercase() }
                    binding.pickFolderPlaceholder.beVisibleIf(adapter.folders.isEmpty())
                }
            },
            onFailure = {
                if (path == currentPath && dialog?.isShowing == true) {
                    binding.pickFolderProgress.hide()
                    activity.showErrorToast(it)
                }
            }
        )
    }

    private fun goBack() {
        val rootPath = locations.getRootPath(activity, currentPath)
        val segments = getPathSegments(currentPath, rootPath)
        when (segments.size) {
            0 -> dialog?.dismiss()
            1 -> open(rootPath)
            else -> open(segments[segments.lastIndex - 1].path)
        }
    }

    private fun confirm() {
        // it is not possible to copy to a folder that cannot even be listed
        if (loadedPath == currentPath) {
            callback(currentPath)
            dialog?.dismiss()
        }
    }

    private fun pickFavorite() {
        val items = config.favorites.mapIndexedTo(ArrayList()) { index, path ->
            RadioItem(index, activity.humanizePath(path), path)
        }
        RadioGroupDialog(activity, items, titleId = R.string.go_to_favorite) { open(it.toString()) }
    }
}
