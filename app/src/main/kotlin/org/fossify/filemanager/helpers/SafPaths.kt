package org.fossify.filemanager.helpers

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Documents of a documents provider are identified by opaque IDs, while the rest of the app works with paths.
 * Therefore they are addressed by virtual paths of the form `saf://<source ID>/<document ID>:<name>/…`.
 *
 * Both parts of a segment are URL encoded, so they never contain a slash or a colon. The name is stored last to keep
 * extension based checks working. As the path carries the document IDs of all its ancestors, it can be resolved
 * without any lookup, even if a provider returns several documents with the same name.
 */
private const val SAF_PREFIX = "saf://"
private const val ID_NAME_SEPARATOR = ':'
private const val CHARSET = "UTF-8"

data class PathSegment(val name: String, val path: String)

fun String.isSafPath() = startsWith(SAF_PREFIX)

fun getSafRootPath(sourceId: String) = "$SAF_PREFIX$sourceId"

fun getSafChildPath(parentPath: String, documentId: String, name: String): String {
    return "${parentPath.trimEnd('/')}/${documentId.encodeSegment()}$ID_NAME_SEPARATOR${name.encodeSegment()}"
}

fun String.getSafSourceId() = removePrefix(SAF_PREFIX).substringBefore('/')

/** The ID of the document at this path, or null for the root folder of a source. */
fun String.getSafDocumentId(): String? {
    val segment = removePrefix(SAF_PREFIX).substringAfter('/', "").substringAfterLast('/')
    return segment.substringBefore(ID_NAME_SEPARATOR).decodeSegment().ifEmpty { null }
}

/** All folders between [rootPath] (exclusive) and [path] (inclusive). */
fun getPathSegments(path: String, rootPath: String): List<PathSegment> {
    var currentPath = rootPath.trimEnd('/')
    return path.removePrefix(currentPath)
        .split('/')
        .filter { it.isNotEmpty() }
        .map { segment ->
            currentPath += "/$segment"
            val name = if (path.isSafPath()) {
                segment.substringAfter(ID_NAME_SEPARATOR).decodeSegment()
            } else {
                segment
            }
            PathSegment(name, currentPath)
        }
}

private fun String.encodeSegment() = URLEncoder.encode(this, CHARSET).replace("+", "%20")

private fun String.decodeSegment() = URLDecoder.decode(this, CHARSET)
