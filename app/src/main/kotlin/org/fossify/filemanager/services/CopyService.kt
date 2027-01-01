package org.fossify.filemanager.services

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.fossify.filemanager.helpers.CopyNotifications
import org.fossify.filemanager.helpers.CopyRequest
import org.fossify.filemanager.helpers.FileCopier
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Copies or moves files one request after the other. As foreground service it keeps going while the app is not visible.
 */
class CopyService : Service() {
    fun interface Listener {
        /** Called on the main thread. */
        fun copyFinished(request: CopyRequest)
    }

    companion object {
        private const val ACTION_CANCEL = "org.fossify.filemanager.action.CANCEL_COPY"
        private val MAX_DURATION_MS = TimeUnit.HOURS.toMillis(6)

        // requests can be too large for an intent
        private val newRequests = ConcurrentLinkedQueue<CopyRequest>()
        private val listeners = CopyOnWriteArraySet<Listener>()

        fun start(context: Context, request: CopyRequest) {
            newRequests.add(request)
            ContextCompat.startForegroundService(context, Intent(context, CopyService::class.java))
        }

        fun addListener(listener: Listener) {
            listeners.add(listener)
        }

        fun removeListener(listener: Listener) {
            listeners.remove(listener)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    // both are accessed on the main thread only
    private val activeRequests = ArrayList<CopyRequest>()
    private var lastStartId = 0
    private lateinit var notifications: CopyNotifications

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val cancelIntent = Intent(this, CopyService::class.java).setAction(ACTION_CANCEL)
        notifications = CopyNotifications(
            context = this,
            cancelIntent = PendingIntent.getService(this, 0, cancelIntent, PendingIntent.FLAG_IMMUTABLE)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_CANCEL) {
            activeRequests.forEach { it.isCancelled = true }
        } else {
            ServiceCompat.startForeground(
                this,
                CopyNotifications.PROGRESS_ID,
                notifications.getProgressNotification(null, isMove = false),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )

            generateSequence { newRequests.poll() }.forEach { request ->
                activeRequests.add(request)
                executor.execute { process(request) }
            }
        }

        stopIfIdle()
        return START_NOT_STICKY
    }

    // the system limits how long services of this type may run
    override fun onTimeout(startId: Int, fgsType: Int) {
        activeRequests.forEach { it.isCancelled = true }
        stopSelf()
    }

    override fun onDestroy() {
        activeRequests.forEach { it.isCancelled = true }
        executor.shutdown()
        super.onDestroy()
    }

    private fun process(request: CopyRequest) {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:copy")
        wakeLock.acquire(MAX_DURATION_MS)
        try {
            val result = FileCopier(this, request) { notifications.showProgress(it, request.isMove) }.copy()
            notifications.showResult(result, request.isMove)
        } finally {
            if (wakeLock.isHeld) {
                wakeLock.release()
            }
            mainHandler.post {
                activeRequests.remove(request)
                listeners.forEach { it.copyFinished(request) }
                stopIfIdle()
            }
        }
    }

    private fun stopIfIdle() {
        if (activeRequests.isEmpty()) {
            // does nothing if another request is already on its way
            stopSelf(lastStartId)
        }
    }
}
