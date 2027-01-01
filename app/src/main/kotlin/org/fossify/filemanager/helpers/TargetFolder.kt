package org.fossify.filemanager.helpers

import org.fossify.commons.helpers.CONFLICT_KEEP_BOTH
import org.fossify.commons.helpers.CONFLICT_SKIP
import org.fossify.commons.helpers.FileAccess
import org.fossify.commons.helpers.FileEntry

/** Keeps track of the names in use at a folder while files are being copied to it. */
class TargetFolder(val path: String, private val access: FileAccess, existingFiles: List<FileEntry>) {
    private class Target(val entry: FileEntry, val isCopied: Boolean)

    private val targets = existingFiles.associateTo(HashMap()) {
        access.getNameKey(it.name) to Target(it, isCopied = false)
    }

    fun getExisting(source: FileEntry) = getTarget(source)?.entry

    /** How to deal with [source], given what the user wants to happen with already existing files. */
    fun getResolution(source: FileEntry, requestedResolution: Int?): Int {
        val target = getTarget(source) ?: return CONFLICT_KEEP_BOTH
        return when {
            // never replace what we have just copied
            target.isCopied -> CONFLICT_KEEP_BOTH
            // the file appeared after the user was asked
            requestedResolution == null -> CONFLICT_KEEP_BOTH
            requestedResolution == CONFLICT_SKIP -> CONFLICT_SKIP
            // files and folders cannot replace each other
            target.entry.isDirectory != source.isDirectory -> CONFLICT_KEEP_BOTH
            else -> requestedResolution
        }
    }

    fun getFreeName(source: FileEntry): String {
        val name = access.getValidName(path, source.name)
        val dotIndex = if (source.isDirectory) -1 else name.lastIndexOf('.')
        val baseLength = if (dotIndex > 0) dotIndex else name.length
        return generateSequence(1) { it + 1 }
            .map { "${name.take(baseLength)}($it)${name.drop(baseLength)}" }
            .let { sequenceOf(name) + it }
            .first { access.getNameKey(it) !in targets }
    }

    fun addCopied(name: String, entry: FileEntry) {
        targets[access.getNameKey(name)] = Target(entry, isCopied = true)
    }

    private fun getTarget(source: FileEntry) = targets[access.getNameKey(access.getValidName(path, source.name))]
}
