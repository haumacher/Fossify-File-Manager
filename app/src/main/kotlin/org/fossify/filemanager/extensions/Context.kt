package org.fossify.filemanager.extensions

import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isPathOnSD
import org.fossify.commons.helpers.isRPlus
import org.fossify.filemanager.helpers.Config
import org.fossify.filemanager.helpers.PRIMARY_VOLUME_NAME
import org.fossify.filemanager.helpers.getPathSegments
import org.fossify.filemanager.helpers.getRemovableVolumes
import org.fossify.filemanager.helpers.getSafDocumentId
import org.fossify.filemanager.helpers.getSafSourceId
import org.fossify.filemanager.helpers.isSafPath
import org.fossify.filemanager.models.SafSource
import java.util.Locale

val Context.config: Config get() = Config.newInstance(applicationContext)

fun Context.isPathOnRoot(path: String): Boolean {
    return !(path.startsWith(config.internalStoragePath)
            || path.isSafPath()
            || isPathOnOTG(path)
            || isPathOnSD(path)
            || isPathOnRemovableVolume(path))
}

// before Android 11 only the volumes handled by the commons library are writable without root
private fun Context.isPathOnRemovableVolume(path: String): Boolean {
    return isRPlus() && getRemovableVolumes(this).any { "$path/".startsWith("${it.path}/") }
}

fun Config.getSafSource(path: String): SafSource? {
    val sourceId = path.getSafSourceId()
    return safSources.firstOrNull { it.id == sourceId }
}

fun Context.getSafDocumentUri(path: String): Uri? {
    val source = config.getSafSource(path) ?: return null
    return path.getSafDocumentId()?.let { source.getDocumentUri(it) } ?: source.rootDocumentUri
}

fun Context.getReadablePath(path: String): String {
    if (!path.isSafPath()) {
        return humanizePath(path)
    }

    val source = config.getSafSource(path) ?: return path
    val names = getPathSegments(path, source.rootPath).map { it.name }
    return (listOf(source.name) + names).joinToString("/")
}

fun Context.getAllVolumeNames(): List<String> {
    val volumeNames = mutableListOf(PRIMARY_VOLUME_NAME)
    val storageManager = getSystemService(Context.STORAGE_SERVICE) as StorageManager
    getExternalFilesDirs(null)
        .mapNotNull { storageManager.getStorageVolume(it) }
        .filterNot { it.isPrimary }
        .mapNotNull { it.uuid?.lowercase(Locale.US) }
        .forEach {
            volumeNames.add(it)
        }
    return volumeNames
}
