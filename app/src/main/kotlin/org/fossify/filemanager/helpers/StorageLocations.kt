package org.fossify.filemanager.helpers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.core.net.toUri
import java.io.File
import org.fossify.commons.extensions.getBasePath
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.helpers.SafClient
import org.fossify.commons.helpers.getSafRootPath
import org.fossify.commons.helpers.getSafSourceId
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.helpers.isSafPath
import org.fossify.commons.models.SafSource
import org.fossify.filemanager.R
import org.fossify.filemanager.extensions.config
import org.fossify.filemanager.models.StorageLocation

/** Collects everything that can be browsed: internal storage, mounted volumes and folders of documents providers. */
class StorageLocations(private val context: Context) {
    companion object {
        private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
        private val VIRTUAL_VOLUME_IDS = listOf("primary", "home")
    }

    private val config = context.config
    private val resolver = context.contentResolver

    /** Accesses the file system, so do not call it on the main thread. */
    fun load(): List<StorageLocation> {
        val volumes = getRemovableVolumes(context)
        val sources = config.safSources
        val volumeTreeUris = volumes.map { it.treeUri }

        return buildList {
            add(StorageLocation(context.getString(R.string.internal), context.internalStoragePath))
            volumes.forEach { add(getVolumeLocation(it, sources)) }
            if (config.enableRootAccess) {
                add(StorageLocation(context.getString(R.string.root), "/"))
            }

            sources
                .filter { it.treeUri !in volumeTreeUris && !isOnMissingVolume(it, volumes) }
                .forEach { add(getSourceLocation(it)) }
        }
    }

    fun addSource(treeUri: Uri, grantedFlags: Int): SafSource {
        val accessFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        resolver.takePersistableUriPermission(treeUri, grantedFlags and accessFlags)

        val sources = config.safSources
        sources.firstOrNull { it.treeUri == treeUri.toString() }?.let { return it }

        val unnamedSource = SafSource("", treeUri.toString())
        val name = SafClient(context).getDisplayName(unnamedSource)?.takeUnless { it.isBlank() || it == "/" }
            ?: getRootName(treeUri)
            ?: getProviderName(treeUri)
        return unnamedSource.copy(name = name).also { config.safSources = sources + it }
    }

    fun renameSource(source: SafSource, name: String) {
        config.safSources = config.safSources.map { if (it.id == source.id) it.copy(name = name) else it }
    }

    fun removeSource(source: SafSource) {
        config.safSources = config.safSources.filter { it.id != source.id }

        // the same permission can be in use by the SD card, USB and Android/data handling of the commons library
        if (source.treeUri in getCommonsTreeUris()) {
            return
        }

        resolver.persistedUriPermissions.firstOrNull { it.uri.toString() == source.treeUri }?.let {
            val readFlag = if (it.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0
            val writeFlag = if (it.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
            resolver.releasePersistableUriPermission(it.uri, readFlag or writeFlag)
        }
    }

    private fun getCommonsTreeUris() = listOf(
        config.sdTreeUri,
        config.OTGTreeUri,
        config.primaryAndroidDataTreeUri,
        config.sdAndroidDataTreeUri,
        config.otgAndroidDataTreeUri,
        config.primaryAndroidObbTreeUri,
        config.sdAndroidObbTreeUri,
        config.otgAndroidObbTreeUri
    )

    private fun getVolumeLocation(volume: RemovableVolume, sources: List<SafSource>): StorageLocation {
        // some volumes, mostly USB drives, can be accessed only with the help of the storage access framework
        val source = sources.firstOrNull { it.treeUri == volume.treeUri }
        return when {
            File(volume.path).list() != null -> StorageLocation(volume.name, volume.path)
            source != null && hasAccess(source) -> StorageLocation(volume.name, source.rootPath)
            else -> StorageLocation(
                name = volume.name,
                path = volume.path,
                accessRequestUri = DocumentsContract.buildRootUri(EXTERNAL_STORAGE_AUTHORITY, volume.uuid)
            )
        }
    }

    private fun getSourceLocation(source: SafSource): StorageLocation {
        return StorageLocation(
            name = source.name,
            path = source.rootPath,
            safSource = source,
            accessRequestUri = if (hasAccess(source)) null else source.rootDocumentUri
        )
    }

    private fun hasAccess(source: SafSource): Boolean {
        return resolver.persistedUriPermissions.any { it.uri.toString() == source.treeUri && it.isReadPermission }
    }

    private fun isOnMissingVolume(source: SafSource, volumes: List<RemovableVolume>): Boolean {
        val treeUri = source.treeUri.toUri()
        if (treeUri.authority != EXTERNAL_STORAGE_AUTHORITY) {
            return false
        }

        val volumeId = DocumentsContract.getTreeDocumentId(treeUri).substringBefore(':')
        return volumeId !in VIRTUAL_VOLUME_IDS && volumes.none { it.uuid == volumeId }
    }

    private fun getProviderName(treeUri: Uri): String {
        val authority = treeUri.authority.orEmpty()
        return context.packageManager.resolveContentProvider(authority, 0)
            ?.applicationInfo
            ?.loadLabel(context.packageManager)
            ?.toString()
            ?: authority
    }

    private val RemovableVolume.treeUri: String
        get() = DocumentsContract.buildTreeDocumentUri(EXTERNAL_STORAGE_AUTHORITY, "$uuid:").toString()
}

/** The root of the storage location containing [path]. */
fun List<StorageLocation>.getRootPath(context: Context, path: String): String {
    if (path.isSafPath()) {
        return getSafRootPath(path.getSafSourceId())
    }

    return map { it.path }
        .filter { it != "/" && "$path/".startsWith("$it/") }
        .maxByOrNull { it.length }
        ?: path.getBasePath(context)
}

data class RemovableVolume(val uuid: String, val name: String, val path: String)

/** All mounted SD cards and USB drives. */
fun getRemovableVolumes(context: Context): List<RemovableVolume> {
    val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
    return storageManager.storageVolumes
        .filter { !it.isPrimary && it.isMounted() }
        .mapNotNull { volume ->
            val uuid = volume.uuid ?: return@mapNotNull null
            val directory = if (isRPlus()) volume.directory else null
            RemovableVolume(
                uuid = uuid,
                name = volume.getDescription(context) ?: context.getString(R.string.sd_card),
                path = directory?.absolutePath ?: "/storage/$uuid"
            )
        }
}

private fun StorageVolume.isMounted(): Boolean {
    return state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY
}

/**
 * Only the system is allowed to read the titles of a provider's roots. But providers serving several file systems
 * commonly use document IDs like `<file system>:<path>`, e.g. RSAF with `<remote>:` for the root of a remote.
 */
private fun getRootName(treeUri: Uri): String? {
    return DocumentsContract.getTreeDocumentId(treeUri)
        .takeIf { it.endsWith(':') }
        ?.dropLast(1)
        ?.takeUnless { it.isBlank() || '/' in it || ':' in it }
}
