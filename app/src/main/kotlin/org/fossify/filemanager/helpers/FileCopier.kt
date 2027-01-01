package org.fossify.filemanager.helpers

import android.content.Context
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CancellationException
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getAvailableStorageB
import org.fossify.commons.helpers.CONFLICT_KEEP_BOTH
import org.fossify.commons.helpers.CONFLICT_MERGE
import org.fossify.commons.helpers.CONFLICT_OVERWRITE
import org.fossify.commons.helpers.CONFLICT_SKIP
import org.fossify.commons.helpers.FileEntry
import org.fossify.commons.helpers.getFileAccess
import org.fossify.commons.helpers.isSafPath
import org.fossify.filemanager.R

class CopyRequest(
    val files: List<FileEntry>,
    val destination: String,
    // by path of the copied file
    val conflictResolutions: Map<String, Int>,
    /** Whether to remove each file from its source, as soon as it has been copied. */
    val isMove: Boolean = false
) {
    @Volatile
    var isCancelled = false

    fun checkCancelled() {
        if (isCancelled) {
            throw CancellationException()
        }
    }
}

data class CopyProgress(val fileName: String, val copiedBytes: Long, val totalBytes: Long)

data class CopyFailure(val name: String, val reason: String)

data class CopyResult(
    val copiedFiles: Int,
    val skippedFiles: Int,
    val failures: List<CopyFailure>,
    val isCancelled: Boolean
)

/** Copies or moves files and folders between local storage and documents providers, in any direction. */
class FileCopier(
    private val context: Context,
    private val request: CopyRequest,
    private val retrier: Retrier = Retrier(request::checkCancelled),
    private val onProgress: (CopyProgress) -> Unit
) {
    companion object {
        private const val BUFFER_SIZE = 128 * 1024
    }

    private class Node(val entry: FileEntry, val children: List<Node>) {
        val files: List<FileEntry>
            get() = if (entry.isDirectory) children.flatMap { it.files } else listOf(entry)
    }

    private val destinationAccess = getFileAccess(context, request.destination)

    // files copied from one documents provider to another are downloaded completely first
    private val passes = if (request.destination.isSafPath() && request.files.any { it.path.isSafPath() }) 2 else 1
    private val failures = CopyFailures(request)
    private var copiedFiles = 0
    private var skippedFiles = 0
    private var copiedBytes = 0L
    private var totalBytes = 0L

    fun copy(): CopyResult {
        var isCancelled = false
        try {
            // collect everything first, so that we never copy files we have just created
            val (skipped, wanted) = request.files.partition { request.conflictResolutions[it.path] == CONFLICT_SKIP }
            skippedFiles += skipped.size
            val nodes = wanted.mapNotNull { scan(it) }
            if (hasEnoughSpace()) {
                copyNodes(nodes, request.destination, isNewFolder = false) { request.conflictResolutions[it.path] }
            }
        } catch (_: CancellationException) {
            isCancelled = true
        } catch (_: CopyFailures.TooManyFailuresException) {
            // the failures are part of the result
        }
        return CopyResult(copiedFiles, skippedFiles, failures.all, isCancelled)
    }

    private fun scan(entry: FileEntry): Node? {
        request.checkCancelled()
        if (!entry.isDirectory) {
            totalBytes += entry.size
            return Node(entry, emptyList())
        }

        val children = failures.tryOrFail(entry.name) { getFileAccess(context, entry.path).listFiles(entry.path) }
        return children?.let { Node(entry, it.mapNotNull(::scan)) }
    }

    private fun hasEnoughSpace(): Boolean {
        if (request.destination.isSafPath()) {
            return true
        }

        val availableBytes = request.destination.getAvailableStorageB()
        if (availableBytes == -1L || totalBytes < availableBytes) {
            return true
        }

        val reason = context.getString(R.string.no_space, totalBytes.formatSize(), availableBytes.formatSize())
        failures.all.add(CopyFailure("", reason))
        return false
    }

    private fun copyNodes(
        nodes: List<Node>,
        folderPath: String,
        isNewFolder: Boolean,
        getResolution: (FileEntry) -> Int?
    ): Boolean {
        val isListingNeeded = !isNewFolder && nodes.isNotEmpty()
        val existingFiles = if (isListingNeeded) {
            failures.tryOrFail(nodes.first().entry.name) { destinationAccess.listFiles(folderPath) } ?: return false
        } else {
            emptyList()
        }

        val folder = TargetFolder(folderPath, destinationAccess, existingFiles)
        var isComplete = true
        nodes.forEach { node ->
            request.checkCancelled()
            if (!copyNode(node, folder, getResolution(node.entry))) {
                isComplete = false
            }
        }
        return isComplete
    }

    /** Returns whether everything has arrived at the destination, in contrast to being skipped or having failed. */
    private fun copyNode(node: Node, folder: TargetFolder, requestedResolution: Int?): Boolean {
        val isDirectory = node.entry.isDirectory
        val resolution = folder.getResolution(node.entry, requestedResolution)
        if (resolution == CONFLICT_SKIP || (resolution == CONFLICT_MERGE && !isDirectory)) {
            skippedFiles += node.files.size
            totalBytes -= node.files.sumOf { it.size }
            return false
        }

        val existing = if (resolution == CONFLICT_KEEP_BOTH) null else folder.getExisting(node.entry)
        val name = existing?.name ?: folder.getFreeName(node.entry)
        val newEntry = failures.tryOrFail(node.entry.name) { copyTo(folder, node, name, existing) } ?: return false

        folder.addCopied(name, newEntry)
        val childResolution = if (resolution == CONFLICT_OVERWRITE) CONFLICT_OVERWRITE else CONFLICT_MERGE
        val isComplete = !isDirectory ||
                copyNodes(node.children, newEntry.path, isNewFolder = existing == null) { childResolution }
        if (isComplete && request.isMove) {
            removeSource(node.entry)
        }
        return isComplete
    }

    /** Returns the entry at the destination for folders, as their content is copied there next. */
    private fun copyTo(folder: TargetFolder, node: Node, name: String, existing: FileEntry?): FileEntry {
        if (node.entry.isDirectory) {
            return existing ?: destinationAccess.createFolder(folder.path, name)
        }

        val bytesBefore = copiedBytes
        retrier.run(
            isRemote = node.entry.path.isSafPath() || folder.path.isSafPath(),
            cleanUp = { if (existing == null) destinationAccess.removeRemainder(folder.path, name) }
        ) {
            copiedBytes = bytesBefore
            copyFile(node.entry, folder.path, name, existing)
        }
        return node.entry
    }

    private fun removeSource(source: FileEntry) {
        failures.tryOrFail(source.name) {
            val access = getFileAccess(context, source.path)
            // files that were added to a folder in the meantime have not been copied
            if (!source.isDirectory || access.listFiles(source.path).isEmpty()) {
                access.delete(source.path)
            }
        }
    }

    private fun copyFile(source: FileEntry, folderPath: String, name: String, existing: FileEntry?) {
        val bytesBefore = copiedBytes
        // stopping halfway would leave a truncated file
        val isCancellable = existing == null || destinationAccess.isReplacingAtomic
        var isComplete = false
        try {
            openSource(source).use { input ->
                destinationAccess.writeFile(folderPath, name, existing, source.modified) { output ->
                    copyContent(source, input, output, isCancellable)
                }
            }
            copiedFiles++
            isComplete = true
        } finally {
            if (!isComplete) {
                copiedBytes = bytesBefore + source.size * passes
            }
        }
    }

    /** Ensures that a lost connection to the source cannot result in an incomplete file at another server. */
    private fun openSource(source: FileEntry): InputStream {
        val input = getFileAccess(context, source.path).openFile(source.path)
        if (passes == 1) {
            return input
        }

        val downloadedFile = File.createTempFile("copy", null, context.cacheDir)
        try {
            input.use { FileOutputStream(downloadedFile).use { output -> copyContent(source, it, output, true) } }
            return FileInputStream(downloadedFile)
        } finally {
            // the content stays accessible until the stream gets closed
            downloadedFile.delete()
        }
    }

    private fun copyContent(source: FileEntry, input: InputStream, output: OutputStream, isCancellable: Boolean) {
        var size = 0L
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            if (isCancellable) {
                request.checkCancelled()
            }
            onProgress(CopyProgress(source.name, copiedBytes, totalBytes * passes))

            val count = input.read(buffer)
            if (count < 0) {
                break
            }
            output.write(buffer, 0, count)
            size += count
            copiedBytes += count
        }

        if (size < source.size) {
            // a lost connection does not necessarily result in an exception
            throw EOFException(context.getString(R.string.copying_incomplete))
        }
    }
}
