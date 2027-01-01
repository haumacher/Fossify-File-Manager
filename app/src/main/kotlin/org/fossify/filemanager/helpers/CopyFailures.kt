package org.fossify.filemanager.helpers

import org.fossify.commons.helpers.callProvider
import java.io.IOException

/** Collects what went wrong with single files, and gives up if there is no point in trying the remaining ones. */
class CopyFailures(private val request: CopyRequest) {
    companion object {
        // most likely the connection is lost or the storage is full
        private const val MAX_CONSECUTIVE_FAILURES = 3
    }

    class TooManyFailuresException : Exception()

    val all = ArrayList<CopyFailure>()
    private var consecutiveFailures = 0

    /** Returns null if [block] failed, after adding the failure of the file called [name]. */
    fun <T> tryOrFail(name: String, block: () -> T): T? {
        return try {
            callProvider(block).also { consecutiveFailures = 0 }
        } catch (e: IOException) {
            add(name, e)
            null
        } catch (e: SecurityException) {
            add(name, e)
            null
        }
    }

    private fun add(name: String, exception: Exception) {
        // closing a stream can fail as well after the user has cancelled
        request.checkCancelled()
        all.add(CopyFailure(name, exception.message ?: exception.javaClass.simpleName))
        consecutiveFailures++
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
            throw TooManyFailuresException()
        }
    }
}
