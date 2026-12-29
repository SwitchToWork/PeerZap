package com.peerzap

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build

import org.json.JSONObject

/**
 * Builds the app's notifications: the foreground-service notice, incoming-file
 * requests, completed transfers, and a live progress notification for a running
 * transfer.
 *
 * On Android 16 (API 36) the progress notification uses [Notification.ProgressStyle],
 * which is what makes it eligible to be shown as a Live Update - a progress chip in
 * the status bar and on the lock screen. On older versions the same notification
 * falls back to the classic determinate progress bar. The accent colour chosen in
 * the app tints it either way.
 */
class Notifier {

    companion object {

        const val CH_SERVICE = "qs_service"
        const val CH_INCOMING = "qs_incoming"
        const val CH_DONE = "qs_done"
        const val CH_PROGRESS = "qs_progress"

        const val ID_SERVICE = 1
        const val ID_INCOMING = 2
        const val ID_DONE = 3
        private const val ID_PROGRESS_BASE = 100

        @JvmStatic
        fun ensureChannels(c: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm == null) return
            if (nm.getNotificationChannel(CH_SERVICE) == null) {
                val ch = NotificationChannel(CH_SERVICE, c.getString(R.string.svc_channel),
                        NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
            if (nm.getNotificationChannel(CH_INCOMING) == null) {
                val ch = NotificationChannel(CH_INCOMING, c.getString(R.string.incoming_channel),
                        NotificationManager.IMPORTANCE_HIGH)
                nm.createNotificationChannel(ch)
            }
            if (nm.getNotificationChannel(CH_DONE) == null) {
                val ch = NotificationChannel(CH_DONE, "Completed transfers",
                        NotificationManager.IMPORTANCE_DEFAULT)
                nm.createNotificationChannel(ch)
            }
            if (nm.getNotificationChannel(CH_PROGRESS) == null) {
                val ch = NotificationChannel(CH_PROGRESS, "Transfer progress",
                        NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        }

        private fun progressId(transferId: String?): Int {
            val h = if (transferId == null) 0 else Math.abs(transferId.hashCode())
            return ID_PROGRESS_BASE + (h % 800)
        }

        private fun open(c: Context): PendingIntent {
            val i = Intent(c, MainActivity::class.java)
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getActivity(c, 0, i, flags)
        }

        private fun action(c: Context, act: String, id: String?, req: Int): PendingIntent {
            val i = Intent(c, NotifyReceiver::class.java)
            i.setAction(act)
            i.putExtra("id", id)
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(c, req, i, flags)
        }

        private fun builder(c: Context, channel: String): Notification.Builder {
            if (Build.VERSION.SDK_INT >= 26) return Notification.Builder(c, channel)
            return Notification.Builder(c)
        }

        private fun accent(c: Context): Int {
            try { return Color.parseColor(Store(c).accentHex()) } catch (t: Throwable) { return 0xFF1B6EF3.toInt() }
        }

        @JvmStatic
        fun service(c: Context): Notification {
            ensureChannels(c)
            val b = builder(c, CH_SERVICE)
            b.setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(c.getString(R.string.svc_title))
                    .setContentText(c.getString(R.string.svc_text))
                    .setOngoing(true)
                    .setColor(accent(c))
                    .setContentIntent(open(c))
            return b.build()
        }

        @JvmStatic
        fun incoming(c: Context, id: String?, peer: String?, count: Int) {
            ensureChannels(c)
            val b = builder(c, CH_INCOMING)
            b.setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle("Incoming file" + (if (count == 1) "" else "s"))
                    .setContentText(count.toString() + " file(s) from " + peer)
                    .setAutoCancel(true)
                    .setColor(accent(c))
                    .setContentIntent(open(c))
            b.addAction(Notification.Action.Builder(
                    android.R.drawable.ic_menu_save, "Accept", action(c, NotifyReceiver.ACCEPT, id, 10)).build())
            b.addAction(Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, "Decline", action(c, NotifyReceiver.REJECT, id, 11)).build())
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager?
            if (nm != null) nm.notify(ID_INCOMING, b.build())
        }

        /** Like incoming(), but shows the PIN the sender is displaying. */
        @JvmStatic
        fun incomingWithPin(c: Context, id: String?, peer: String?, count: Int, pin: String?) {
            ensureChannels(c)
            val b = builder(c, CH_INCOMING)
            val sub = count.toString() + " file(s) from " + peer +
                    (if (pin == null || pin.isEmpty()) "" else " \u00b7 PIN " + pin)
            b.setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle("Incoming file" + (if (count == 1) "" else "s"))
                    .setContentText(sub)
                    .setStyle(Notification.BigTextStyle().bigText(
                            sub + "\nEnter this PIN on the sender to confirm."))
                    .setAutoCancel(true)
                    .setColor(accent(c))
                    .setContentIntent(open(c))
            b.addAction(Notification.Action.Builder(
                    android.R.drawable.ic_menu_save, "Accept", action(c, NotifyReceiver.ACCEPT, id, 10)).build())
            b.addAction(Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, "Decline", action(c, NotifyReceiver.REJECT, id, 11)).build())
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager?
            if (nm != null) nm.notify(ID_INCOMING, b.build())
        }

        /**
         * Live progress for a running transfer. Re-posted as bytes move, so the
         * notification (and, on Android 16, the Live Update chip) tracks the transfer.
         */
        @JvmStatic
        fun progress(c: Context, rec: JSONObject?) {
            val n = buildProgress(c, rec)
            if (n == null) return
            try {
                val id = rec!!.optString("id", "")
                val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager?
                if (nm != null) nm.notify(progressId(id), n)
            } catch (ignored: Throwable) {}
        }

        /** Builds the live progress notification without posting it, so a foreground
         *  service can hand it to startForeground() and have one live notification
         *  rather than a plain one plus a progress one. */
        @JvmStatic
        fun buildProgress(c: Context, rec: JSONObject?): Notification? {
            if (rec == null) return null
            ensureChannels(c)
            try {
                val id = rec.optString("id", "")
                val sending = "recv" != rec.optString("dir", "send")
                val peer = rec.optString("peer", "device")
                val done = rec.optLong("done", 0)
                val size = rec.optLong("size", 0)
                val count = rec.optInt("count", 0)
                val speed = rec.optDouble("speed", 0.0)
                val eta = rec.optLong("eta", -1)
                val pct = if (size > 0) Math.max(0L, Math.min(100L, done * 100 / size)).toInt() else 0

                val title = (if (sending) "Sending to " else "Receiving from ") + peer
                val sub = StringBuilder()
                if (count > 1) sub.append(count).append(" files \u00b7 ")
                sub.append(fmtSize(done))
                if (size > 0) sub.append(" of ").append(fmtSize(size))
                if (speed > 1) sub.append(" \u00b7 ").append(fmtSize(speed.toLong())).append("/s")
                if (eta > 0) sub.append(" \u00b7 ").append(eta).append("s left")

                val b = builder(c, CH_PROGRESS)
                b.setSmallIcon(android.R.drawable.stat_sys_upload)
                        .setContentTitle(title)
                        .setContentText(sub.toString())
                        .setColor(accent(c))
                        .setOngoing(true)
                        .setOnlyAlertOnce(true)
                        .setShowWhen(false)
                        .setContentIntent(open(c))
                        .setProgress(100, pct, false)

                if (Build.VERSION.SDK_INT >= 36) styleLive(b, c, pct)

                return b.build()
            } catch (ignored: Throwable) { return null }
        }

        /** Android 16+ only: attach a ProgressStyle so the system can show a Live Update. */
        private fun styleLive(b: Notification.Builder, c: Context, pct: Int) {
            try {
                val ps = Notification.ProgressStyle()
                        .setProgress(pct)
                        .setStyledByProgress(true)
                        .setProgressTrackerIcon(Icon.createWithResource(c, R.drawable.ic_qs_tile))
                b.setStyle(ps)
                b.setShortCriticalText(pct.toString() + "%")
            } catch (ignored: Throwable) {}
        }

        @JvmStatic
        fun cancelProgress(c: Context, id: String?) {
            try {
                val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager?
                if (nm != null) nm.cancel(progressId(id))
            } catch (ignored: Throwable) {}
        }

        @JvmStatic
        fun completed(c: Context, peer: String?, count: Int, received: Boolean) {
            ensureChannels(c)
            val b = builder(c, CH_DONE)
            b.setSmallIcon(if (received) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_sys_upload_done)
                    .setContentTitle(if (received) "Files received" else "Files sent")
                    .setContentText(count.toString() + " file(s) " + (if (received) "from " else "to ") + peer)
                    .setAutoCancel(true)
                    .setColor(accent(c))
                    .setContentIntent(open(c))
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager?
            if (nm != null) nm.notify(ID_DONE, b.build())
        }

        private fun fmtSize(n: Long): String {
            if (n < 1024) return n.toString() + " B"
            if (n < 1048576) return (n / 1024).toString() + " KB"
            if (n < 1073741824L) return String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0)
            return String.format(java.util.Locale.US, "%.2f GB", n / 1073741824.0)
        }
    }
}
