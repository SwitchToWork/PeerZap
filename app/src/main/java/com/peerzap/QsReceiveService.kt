package com.peerzap

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.util.Log

import com.peerzap.qs.QsFrames
import com.peerzap.qs.QsReceiver

import java.io.File

/**
 * Keeps a Quick Share receiver alive while the user wants to accept transfers
 * from stock Quick Share: a foreground service of type connectedDevice, an
 * mDNS advertisement, and the TCP session handler.
 */
class QsReceiveService : Service() {

    companion object {
        private const val TAG = "QsReceiveService"
        private const val CH = "qs_compat2"
        private const val NOTIF_ID = 7301

        @Volatile
        @JvmField
        var running = false
        @Volatile
        @JvmField
        var port = -1
        @Volatile
        @JvmField
        var lastStatus = ""
        /** Live transfer state for the UI, shaped like a TransferManager transfer so
         *  the panel's existing progress card renders it with no extra UI code. */
        @Volatile
        @JvmField
        var liveTransfer: String? = null

        @JvmStatic
        fun live(): String? { return liveTransfer }

        /** A stock send waiting on the user's Accept/Decline, with its PIN. */
        private val CONSENT_LOCK = Any()
        @Volatile
        private var pendingConsent: String? = null
        @Volatile
        private var consentDecision: Boolean? = null

        @JvmStatic
        fun pendingConsentJson(): String? { return pendingConsent }

        /** Called from the notification's Accept/Decline buttons. */
        @JvmStatic
        fun resolveConsent(accept: Boolean) {
            synchronized(CONSENT_LOCK) {
                consentDecision = accept
                CONSENT_LOCK.qsNotifyAll()
            }
        }

        /** "1 image", "3 files" - the same shorthand the stock prompt uses. */
        private fun fileKind(files: List<QsFrames.FileMeta>?): String {
            if (files == null || files.isEmpty()) return "file"
            val kinds = java.util.LinkedHashSet<String>()
            for (fm in files) {
                val fn = fm.name
                val n = if (fn == null) "" else fn.lowercase(java.util.Locale.US)
                if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                        || n.endsWith(".webp") || n.endsWith(".gif")) kinds.add("image")
                else if (n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".mov")
                        || n.endsWith(".webm")) kinds.add("video")
                else if (n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".wav")) kinds.add("audio")
                else if (n.endsWith(".pdf") || n.endsWith(".doc") || n.endsWith(".docx")
                        || n.endsWith(".txt") || n.endsWith(".md")) kinds.add("document")
                else kinds.add("file")
            }
            if (kinds.size != 1) return files.size.toString() + " files"
            val one = kinds.iterator().next()
            return if (files.size == 1) "1 " + one else files.size.toString() + " " + one + "s"
        }

        /**
         * The MIME type for a filename, from the system's own table.
         *
         * This used to be a short hardcoded list that stopped at images, video, pdf, apk and
         * text, so everything else - zips, rars, 7z, docx, anything with a real extension -
         * was filed as application/octet-stream. Android uses this type to decide what a file
         * is, so a zip stored as octet-stream gets no "extract" action anywhere and needs a
         * specialised tool to open. MimeTypeMap knows the real type for hundreds of
         * extensions, so use it and keep the hardcoded cases only as a fallback.
         */
        private fun mimeOf(name: String?): String {
            val n = if (name == null) "" else name.lowercase(java.util.Locale.US)
            val dot = n.lastIndexOf('.')
            if (dot >= 0 && dot < n.length - 1) {
                val ext = n.substring(dot + 1)
                try {
                    val m = android.webkit.MimeTypeMap.getSingleton()
                            .getMimeTypeFromExtension(ext)
                    if (m != null && !m.isEmpty()) return m
                } catch (ignored: Throwable) {}
            }
            if (n.endsWith(".apk")) return "application/vnd.android.package-archive"
            if (n.endsWith(".zip")) return "application/zip"
            if (n.endsWith(".md") || n.endsWith(".txt")) return "text/plain"
            return "application/octet-stream"
        }
    }

    @Volatile
    private var currentFile: String? = ""

    private fun setLive(
        peer: String?,
        count: Int,
        done: Long,
        size: Long,
        status: String,
        speed: Long = 0,
        eta: Long = -1,
    ) {
        try { if (currentFile != null && !currentFile!!.isEmpty()) {} } catch (ignored: Throwable) {}
        try {
            val o = org.json.JSONObject()
            o.put("id", "compat")
            o.put("dir", "recv")
            o.put("peer", if (peer == null || peer.isEmpty()) "Quick Share device" else peer)
            o.put("count", count)
            o.put("done", done)
            o.put("size", size)
            o.put("speed", speed)
            o.put("eta", eta)
            o.put("status", status)
            o.put("current", if (currentFile == null) "" else currentFile)
            liveTransfer = o.toString()
        } catch (ignored: Throwable) {}
    }

    /** When the current incoming transfer's bytes started moving, for the speed and ETA. */
    private var recvStartedAt = 0L

    private var receiver: QsReceiver? = null
    private var discovery: QsDiscovery? = null

    override fun onCreate() {
        super.onCreate()
        // mirror the protocol log into logcat as well as the in-app buffer
        com.peerzap.qs.QsLog.setSink(object : com.peerzap.qs.QsLog.Sink {
            override fun log(tag: String, message: String) {
                android.util.Log.i("QsProto", tag + " " + message)
            }
        })
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return Service.START_STICKY

        com.peerzap.qs.QsLog.add("service", "starting")
        startForegroundCompat()

        // Stage incoming files in an app-private directory. getExternalStoragePublicDirectory
        // needs "All files access"; without it mkdirs() fails and the old fallback
        // (Android/data/...) is invisible to file managers. Files are published into
        // MediaStore on completion instead, which needs no permission and is visible
        // everywhere.
        val dir = File(cacheDir, "incoming")
        if (!dir.exists()) dir.mkdirs()
        com.peerzap.qs.QsLog.add("service", "staging incoming files in " + dir.absolutePath)

        receiver = QsReceiver(object : QsReceiver.Listener {
            override fun onConsent(peer: String, files: List<QsFrames.FileMeta>, pin: String): Boolean {
                peerName = peer
                // The UI shows the PIN; the service accepts so a transfer can
                // complete while the app is in the foreground.
                lastStatus = "Incoming from " + peer + " (PIN " + pin + ")"
                receivedCount = 0
                receivedBytes = 0
                synchronized(receivedNames) {
                    while (receivedNames.length() > 0) receivedNames.remove(0)
                    if (files != null) for (fm in files) {
                        val fn = fm.name
                        receivedNames.put(if (fn == null) "file" else fn)
                    }
                }
                var sz = 0L
                try { for (fm in files!!) sz += fm.size } catch (ignored: Throwable) {}
                recvStartedAt = 0L
                setLive(peer, if (files == null) 0 else files.size, 0, sz, "waiting")

                // Stock Quick Share has no consent prompt of its own, so we show the
                // card ourselves. With auto-accept on it is informational - what is
                // arriving, then it receives. With it off the card carries the PIN and
                // the Accept/Decline buttons and the connection waits for the answer.
                val auto = Store(this@QsReceiveService).autoAccept()

                try {
                    val req = org.json.JSONObject()
                    req.put("id", "qsconsent")
                    req.put("peer", if (peer == null) "Quick Share device" else peer)
                    req.put("pin", if (pin == null) "" else pin)
                    req.put("count", if (files == null) 0 else files.size)
                    req.put("size", sz)
                    val names = org.json.JSONArray()
                    if (files != null) for (fm in files) {
                        val fn = fm.name
                        names.put(if (fn == null) "file" else fn)
                    }
                    req.put("files", names)
                    req.put("compat", true)
                    req.put("auto", auto)
                    req.put("kind", fileKind(files))
                    pendingConsent = req.toString()
                } catch (ignored: Throwable) {}

                // bring the panel up so the user can see what is arriving - either the
                // Accept/Decline card, or the receiving progress in auto mode. Android
                // only allows this from the background with the overlay permission, so
                // it is wrapped and the notification remains the fallback.
                popPanel()

                if (auto) {
                    // show what is arriving, then let it through
                    updateLiveNotification()
                    com.peerzap.qs.QsLog.add("service",
                            "auto-accepting " + (if (files == null) 0 else files.size) + " file(s)")
                    return true
                }

                consentDecision = null
                updateNotification("Incoming from " + peer + " - PIN " + pin)
                try {
                    if (peerAddress == null && receiver != null) peerAddress = receiver!!.peerAddress()
                    if (peerAddress != null && peer != null) {
                        Store(this@QsReceiveService).rememberPeerName(peerAddress!!, peer)
                    }
                } catch (ignored: Throwable) {}
                Notifier.incomingWithPin(this@QsReceiveService, "qsconsent",
                        if (peer == null) "Quick Share device" else peer,
                        if (files == null) 0 else files.size, pin)

                val deadline = System.currentTimeMillis() + 120000
                synchronized(CONSENT_LOCK) {
                    while (consentDecision == null && System.currentTimeMillis() < deadline) {
                        try { CONSENT_LOCK.qsWait(1000) } catch (e: InterruptedException) { break }
                    }
                }
                val accepted = consentDecision == true
                pendingConsent = null
                com.peerzap.qs.QsLog.add("service",
                        "consent for " + peer + ": " + (if (accepted) "accepted" else "declined/timed out"))
                if (accepted) updateLiveNotification()
                return accepted
            }

            override fun onProgress(done: Long, total: Long, current: String) {
                currentFile = if (current == null) "" else current
                lastStatus = "Receiving " + current + " - " + (if (total > 0) (done * 100 / total).toString() + "%" else done.toString() + " bytes")
                val now = System.currentTimeMillis()
                if (recvStartedAt == 0L) recvStartedAt = now
                val elapsed = (now - recvStartedAt).coerceAtLeast(1L)
                val speed = done * 1000L / elapsed
                val eta = if (speed > 0 && total > done) (total - done) / speed else -1L
                setLive(peerName, receivedCount, done, total, "active", speed, eta)
                updateLiveNotification()
            }

            override fun onFileSaved(file: File) {
                Log.i(TAG, "staged " + file.absolutePath)
                publish(file)
            }

            override fun onFinished(summary: String) {
                lastStatus = if (summary == null) "" else summary
                setLive(peerName, receivedCount, receivedBytes, receivedBytes, "completed")
                updateNotification(summary)
                if (Store(this@QsReceiveService).notifyComplete() && receivedCount > 0) {
                    Notifier.completed(this@QsReceiveService, peerName, receivedCount, true)
                }
                pendingConsent = null
                if (receivedCount > 0) recordHistory(peerName, receivedCount, receivedBytes)
            }

            override fun onError(message: String) {
                Log.w(TAG, message ?: "")
                lastStatus = if (message == null) "" else message
                setLive(peerName, receivedCount, receivedBytes, receivedBytes, "failed")
            }
        }, dir)

        val name = Store(this).deviceName(this)
        receiver!!.setLocalName(name)
        try {
            port = receiver!!.start()
            com.peerzap.qs.QsLog.add("service", "listening on port " + port)
            discovery = QsDiscovery(this)
            discovery!!.advertise(name, port)
            com.peerzap.qs.QsLog.add("service", "advertised as \"" + name + "\" on port " + port)
            running = true
            lastStatus = "Waiting for Quick Share - port " + port
            updateNotification("Visible to Quick Share")
            Log.i(TAG, "receiver listening on " + port)
        } catch (e: Exception) {
            Log.e(TAG, "could not start receiver", e)
            lastStatus = "Could not start: " + e.message
            stopSelf()
        }
        return Service.START_STICKY
    }

    override fun onDestroy() {
        com.peerzap.qs.QsLog.add("service", "stopping")
        writeLogFile()
        running = false
        port = -1
        try { if (discovery != null) discovery!!.stop() } catch (ignored: Throwable) {}
        try { if (receiver != null) receiver!!.stop() } catch (ignored: Throwable) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private var peerName: String? = "Quick Share device"
    @Volatile
    private var peerAddress: String? = null
    private var receivedCount = 0
    private val receivedNames = org.json.JSONArray()
    private var receivedBytes = 0L

    /**
     * Move a staged file into the public Downloads collection via MediaStore, so it
     * shows up in file managers and the gallery without needing MANAGE_EXTERNAL_STORAGE.
     */
    private fun publish(staged: File) {
        try {
            receivedCount++
            receivedBytes += staged.length()
            if (Build.VERSION.SDK_INT >= 29) {
                val v = android.content.ContentValues()
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, staged.name)
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeOf(staged.name))
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/PeerZap")
                v.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                val uri = contentResolver
                        .insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                if (uri == null) throw java.io.IOException("MediaStore insert returned null")
                val os = contentResolver.openOutputStream(uri)
                val ins = java.io.FileInputStream(staged)
                val buf = ByteArray(65536)
                var n = 0
                while (true) {
                    n = ins.read(buf)
                    if (n <= 0) break
                    os!!.write(buf, 0, n)
                }
                ins.close()
                os!!.flush()
                os.close()
                v.clear()
                v.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                contentResolver.update(uri, v, null, null)
                staged.delete()
                val dirName = Store(this).saveDirName()
                com.peerzap.qs.QsLog.add("file", "published to Download/" + dirName + "/" + staged.name)
                lastStatus = "Saved " + staged.name + " to Download/" + dirName
            } else {
                sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE,
                        android.net.Uri.fromFile(staged)))
                com.peerzap.qs.QsLog.add("file", "scanned " + staged.absolutePath)
            }
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("file", "publish failed: " + t.message)
            lastStatus = "Could not save: " + t.message
        }
    }

    /** Record the received transfer in the app's history, like the app's own transfers. */
    /** Brings the Quick Share panel to the front, if Android permits it. */
    private fun popPanel() {
        try {
            if (!android.provider.Settings.canDrawOverlays(this)) {
                com.peerzap.qs.QsLog.add("service",
                        "panel not popped: no overlay permission (use the notification)")
                return
            }
            val i = Intent(this, SharePanelActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            startActivity(i)
            com.peerzap.qs.QsLog.add("service", "panel popped for the incoming transfer")
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("service", "popPanel failed: " + t.message)
        }
    }

    private fun recordHistory(peer: String?, count: Int, size: Long) {
        try {
            val o = org.json.JSONObject()
            o.put("id", "qs" + System.currentTimeMillis())
            o.put("dir", "receive")
            o.put("peer", peer)
            o.put("count", count)
            o.put("size", size)
            // a normal history record carries the file names; without this the
            // detail sheet shows only a count and a size
            synchronized(receivedNames) { o.put("files", org.json.JSONArray(receivedNames.toString())) }
            o.put("status", "completed")
            o.put("done", size)
            o.put("time", System.currentTimeMillis())
            Store(this).addHistory(o)
            com.peerzap.qs.QsLog.add("history", "recorded receipt from " + peer)
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("history", "could not record: " + t.message)
        }
    }

    /** Leaves the diagnostics on disk too, in case the UI is awkward to copy from. */
    private fun writeLogFile() {
        try {
            // the configured folder, not a hardcoded name - the diagnostics log has to
            // land wherever received files actually go, or it is not there to send in
            val dir = File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), Store(this).saveDirName())
            if (!dir.exists()) dir.mkdirs()
            val f = File(dir, "qs-diagnostics.txt")
            val out = java.io.FileOutputStream(f, false)
            out.write(com.peerzap.qs.QsLog.dump().toByteArray(Charsets.UTF_8))
            out.close()
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "could not write diagnostics: " + t.message)
        }
    }

    // ------------------------------------------------------------- notification

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(CH) == null) {
                val c = NotificationChannel(CH, "Quick Share compatibility",
                        NotificationManager.IMPORTANCE_DEFAULT)
                c.setShowBadge(false)
                nm.createNotificationChannel(c)
            }
        }
    }

    private fun build(text: String?): Notification {
        val b = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(this, CH) else Notification.Builder(this)
        b.setContentTitle("Quick Share")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_qs_tile)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
        return b.build()
    }

    private fun startForegroundCompat() {
        val n = build("Starting...")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    /** Re-posts the foreground notification as the live progress one. */
    private fun updateLiveNotification() {
        try {
            val live = liveTransfer
            if (live == null) return
            val n = Notifier.buildProgress(this, org.json.JSONObject(live))
            if (n == null) return
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (ignored: Throwable) {}
    }

    private fun updateNotification(text: String?) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager?
        if (nm != null) nm.notify(NOTIF_ID, build(text))
    }
}

@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
private fun Any.qsWait(millis: Long) { (this as java.lang.Object).wait(millis) }

@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
private fun Any.qsNotifyAll() { (this as java.lang.Object).notifyAll() }
