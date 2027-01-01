package org.fossify.filemanager.dialogs

import androidx.appcompat.app.AlertDialog
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.databinding.DialogRenameItemBinding
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.isAValidFilename
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.commons.models.FileDirItem
import org.fossify.filemanager.R
import org.fossify.filemanager.helpers.getFileOperations

/** Same as the RenameItemDialog of the commons library, but not limited to local files. */
class RenameFileDialog(
    private val activity: BaseSimpleActivity,
    private val file: FileDirItem,
    private val callback: (newPath: String) -> Unit
) {
    private val binding = DialogRenameItemBinding.inflate(activity.layoutInflater)
    private var ignoreClicks = false

    init {
        val dotAt = if (file.isDirectory) -1 else file.name.lastIndexOf('.')
        if (dotAt > 0) {
            binding.renameItemName.setText(file.name.substring(0, dotAt))
            binding.renameItemExtension.setText(file.name.substring(dotAt + 1))
        } else {
            binding.renameItemName.setText(file.name)
            binding.renameItemExtensionHint.beGone()
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this, R.string.rename) { alertDialog ->
                    alertDialog.showKeyboard(binding.renameItemName)
                    alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        if (!ignoreClicks) {
                            confirm(alertDialog)
                        }
                    }
                }
            }
    }

    private fun confirm(alertDialog: AlertDialog) {
        val name = binding.renameItemName.value
        val extension = binding.renameItemExtension.value
        val newName = if (extension.isEmpty()) name else "$name.$extension"
        when {
            name.isEmpty() -> activity.toast(R.string.empty_name)
            !name.isAValidFilename() -> activity.toast(R.string.invalid_name)
            newName == file.name -> activity.toast(R.string.name_taken)
            else -> rename(newName, alertDialog)
        }
    }

    private fun rename(newName: String, alertDialog: AlertDialog) {
        ignoreClicks = true
        getFileOperations(activity, file.path).rename(file, newName) { newPath ->
            ignoreClicks = false
            if (newPath != null) {
                callback(newPath)
                alertDialog.dismiss()
            }
        }
    }
}
