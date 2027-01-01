package org.fossify.filemanager.helpers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import org.fossify.commons.helpers.isRPlus

/** Notifies about SD cards and USB drives getting mounted or unmounted. [onChange] is called on the main thread. */
class StorageVolumesObserver(private val context: Context, private val onChange: () -> Unit) {
    private var stopAction: (() -> Unit)? = null

    fun start() {
        if (stopAction == null) {
            stopAction = if (isRPlus()) registerCallback() else registerReceiver()
        }
    }

    fun stop() {
        stopAction?.invoke()
        stopAction = null
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun registerCallback(): () -> Unit {
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        val callback = object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: StorageVolume) = onChange()
        }

        storageManager.registerStorageVolumeCallback(ContextCompat.getMainExecutor(context), callback)
        return { storageManager.unregisterStorageVolumeCallback(callback) }
    }

    private fun registerReceiver(): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = onChange()
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addDataScheme("file")
        }
        context.registerReceiver(receiver, filter)
        return { context.unregisterReceiver(receiver) }
    }
}
