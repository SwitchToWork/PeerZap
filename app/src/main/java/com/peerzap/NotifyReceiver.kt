package com.peerzap

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Handles the Accept / Decline buttons on an incoming-transfer notification. */
class NotifyReceiver : BroadcastReceiver() {

    companion object {
        const val ACCEPT = "com.peerzap.ACCEPT"
        const val REJECT = "com.peerzap.REJECT"
    }

    override fun onReceive(c: Context, i: Intent?) {
        if (i == null) return
        val id = i.getStringExtra("id")
        if ("qsconsent" == id) {
            // a stock Quick Share sender waiting on our answer
            QsReceiveService.resolveConsent(ACCEPT == i.action)
        } else if (ACCEPT == i.action) {
            TransferManager.get(c).accept(id)
        } else if (REJECT == i.action) {
            TransferManager.get(c).reject(id)
        }
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager?
        if (nm != null) nm.cancel(Notifier.ID_INCOMING)
    }
}
