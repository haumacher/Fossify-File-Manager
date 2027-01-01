package org.fossify.filemanager.dialogs

import androidx.appcompat.app.AlertDialog
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.filemanager.R
import org.fossify.filemanager.databinding.DialogRenameLocationBinding

class RenameLocationDialog(
    activity: BaseSimpleActivity,
    currentName: String,
    callback: (name: String) -> Unit
) {
    init {
        val binding = DialogRenameLocationBinding.inflate(activity.layoutInflater)
        binding.renameLocationName.setText(currentName)

        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this, R.string.rename) { alertDialog ->
                    alertDialog.showKeyboard(binding.renameLocationName)
                    alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val name = binding.renameLocationName.value.trim()
                        if (name.isEmpty()) {
                            activity.toast(R.string.empty_name)
                        } else {
                            callback(name)
                            alertDialog.dismiss()
                        }
                    }
                }
            }
    }
}
