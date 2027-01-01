package org.fossify.filemanager.models

import android.net.Uri
import org.fossify.commons.models.SafSource

/** An entry point into the file system, shown as a chip above the file list. */
data class StorageLocation(
    val name: String,
    val path: String,
    // set if the user can rename and remove the location
    val safSource: SafSource? = null,
    // set if the user has to grant access first, points to the folder to preselect at the system picker
    val accessRequestUri: Uri? = null
)
