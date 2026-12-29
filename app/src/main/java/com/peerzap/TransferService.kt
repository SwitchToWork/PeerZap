package com.peerzap

import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

/**
 * Keeps device discovery and the receive server alive while the app is in the
 * background, within Android's execution limits: it is a data-sync foreground
 * service with an ongoing, low-importance notification.
 */
class TransferService : Service() {

    override fun onCreate() {
        super.onCreate()
        Notifier.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForeground(Notifier.ID_SERVICE, Notifier.service(this))
            } else {
                startForeground(Notifier.ID_SERVICE, Notifier.service(this))
            }
        } catch (ignored: Throwable) {}

        val d = Discovery.get(this)
        d.start()
        TransferManager.get(this).start()
        return Service.START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
