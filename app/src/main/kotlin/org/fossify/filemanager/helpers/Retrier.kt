package org.fossify.filemanager.helpers

import java.io.IOException
import java.util.concurrent.TimeUnit

/** Mobile devices lose connections all the time, e.g. when switching networks or to save power, so try again then. */
class Retrier(private val checkCancelled: () -> Unit, private val delaysMs: List<Long> = DEFAULT_DELAYS_MS) {
    companion object {
        private val DEFAULT_DELAYS_MS = listOf(1_000L, 4_000L)
        private const val CANCEL_CHECK_INTERVAL_MS = 100L
    }

    /** Calls [cleanUp] after each failure, but not before a lost connection had some time to recover. */
    fun run(isRemote: Boolean, cleanUp: () -> Unit, operation: () -> Unit) {
        var isComplete = false
        try {
            val delays = if (isRemote) delaysMs else emptyList()
            isComplete = delays.any { delay -> tryOnce(delay, cleanUp, operation) }
            if (!isComplete) {
                operation()
                isComplete = true
            }
        } finally {
            if (!isComplete) {
                tryCleanUp(cleanUp)
            }
        }
    }

    private fun tryOnce(delayMs: Long, cleanUp: () -> Unit, operation: () -> Unit): Boolean {
        return try {
            operation()
            true
        } catch (_: IOException) {
            waitFor(delayMs)
            tryCleanUp(cleanUp)
            false
        }
    }

    private fun waitFor(delayMs: Long) {
        val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delayMs)
        while (System.nanoTime() < end) {
            checkCancelled()
            Thread.sleep(CANCEL_CHECK_INTERVAL_MS)
        }
        checkCancelled()
    }

    private fun tryCleanUp(cleanUp: () -> Unit) {
        try {
            cleanUp()
        } catch (_: IOException) {
        } catch (_: SecurityException) {
        }
    }
}
