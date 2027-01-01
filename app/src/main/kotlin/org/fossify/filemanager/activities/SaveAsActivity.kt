package org.fossify.filemanager.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import org.fossify.commons.extensions.getFilenameFromContentUri
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.models.FileDirItem
import org.fossify.filemanager.R
import org.fossify.filemanager.databinding.ActivitySaveAsBinding
import org.fossify.filemanager.extensions.config
import org.fossify.commons.dialogs.PickFolderDialog
import org.fossify.commons.helpers.CopyStarter
import org.fossify.commons.helpers.callProvider
import org.fossify.commons.helpers.runFileOperation
import org.fossify.commons.services.CopyService

/** Saves a file shared by another app to a folder of any storage location. */
class SaveAsActivity : SimpleActivity() {
    private val binding by viewBinding(ActivitySaveAsBinding::inflate)
    private var destination: String? = null

    // the shared file can only be read as long as this activity exists
    private val copyListener = CopyService.Listener {
        if (it.destination == destination) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        tryInitFileManager()
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.activitySaveAsAppbar, NavigationIcon.Arrow)
    }

    override fun onDestroy() {
        CopyService.removeListener(copyListener)
        super.onDestroy()
    }

    private fun tryInitFileManager() {
        handleStoragePermission { granted ->
            if (granted) {
                saveAsDialog()
            } else {
                toast(R.string.no_storage_permissions)
                finish()
            }
        }
    }

    private fun saveAsDialog() {
        val source = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (intent.action != Intent.ACTION_SEND || source == null) {
            toast(R.string.unknown_error_occurred)
            finish()
            return
        }

        PickFolderDialog(
            activity = this,
            currentPath = internalStoragePath,
            showHidden = config.shouldShowHidden(),
            onDismissed = {
                if (destination == null) {
                    finish()
                }
            }
        ) { pickedPath ->
            destination = pickedPath
            save(source, pickedPath)
        }
    }

    private fun save(source: Uri, destination: String) {
        runFileOperation(
            operation = { describe(source) },
            onSuccess = { file ->
                CopyStarter(this, listOf(file), destination) { CopyService.addListener(copyListener) }.start()
            },
            onFailure = {
                showErrorToast(it)
                finish()
            }
        )
    }

    private fun describe(source: Uri): FileDirItem {
        val name = getFilenameFromContentUri(source) ?: source.toString().getFilenameFromPath()
        return FileDirItem(source.toString(), sanitizeFilename(name), size = getSize(source))
    }

    /** Returns 0 if the size is not known. */
    private fun getSize(source: Uri): Long {
        return callProvider {
            contentResolver.query(source, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                // providers are free to ignore the projection
                val column = it.getColumnIndex(OpenableColumns.SIZE)
                if (column != -1 && it.moveToFirst()) it.getLong(column) else 0L
            }
        } ?: 0L
    }

    private fun sanitizeFilename(filename: String): String {
        return filename.replace("[/\\\\<>:\"|?*\u0000-\u001F]".toRegex(), "_")
            .takeIf { it.isNotBlank() } ?: "unnamed_file"
    }
}
