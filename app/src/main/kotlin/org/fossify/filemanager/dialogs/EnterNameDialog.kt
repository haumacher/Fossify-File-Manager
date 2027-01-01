package org.fossify.filemanager.dialogs

import androidx.appcompat.app.AlertDialog
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.filemanager.R
import org.fossify.filemanager.databinding.DialogEnterNameBinding

class EnterNameDialog(
    activity: BaseSimpleActivity,
    titleId: Int,
    currentName: String,
    callback: (name: String) -> Unit
) {
    init {
        val binding = DialogEnterNameBinding.inflate(activity.layoutInflater)
        binding.enterNameValue.setText(currentName)

        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this, titleId) { alertDialog ->
                    alertDialog.showKeyboard(binding.enterNameValue)
                    alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val name = binding.enterNameValue.value.trim()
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
