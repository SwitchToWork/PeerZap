package com.peerzap

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.peerzap.qs.QsLog
import com.peerzap.qs.QsSender
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * The app's one state holder.
 *
 * The old app pushed this state into a WebView through a JavaScript bridge
 * (`QsBridge`). The screens now read it straight from here as Compose state, so
 * this object is that bridge's successor: it owns the engine's lifecycle, turns
 * the engine's listener callbacks into observable state, and exposes the same
 * operations the pages used to call across the bridge.
 */
object PeerZap {

    lateinit var app: Application
        private set

    /** Transient messages the UI shows as a toast/snackbar. */
    var toastMessage by mutableStateOf<String?>(null)

    // ------------------------------------------------------------------ state

    var devices by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    var transfers by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    var incoming by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    var history by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    var pending by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    var running by mutableStateOf(false)
        private set
    var localIp by mutableStateOf("")
    /** What Wi-Fi Direct is doing right now, shown on the Devices screen. */
    var directState by mutableStateOf("")
        private set
    var settings by mutableStateOf(SettingsState())
        private set

    /** Every setting the app persists, as one snapshot so Compose can read it. */
    data class SettingsState(
        val deviceName: String = "This device",
        val visible: Boolean = true,
        val saveDir: String = "PeerZap",
        val notifyIncoming: Boolean = true,
        val notifyComplete: Boolean = true,
        val autoAccept: Boolean = false,
        val theme: String = "light",
        val accent: String = "sage",
        val glow: Boolean = true,
        val glass: Boolean = true,
        val qsCompat: Boolean = true,
        val bt: Boolean = false,
        val strictMode: Boolean = false,
        val iconStyle: String = "light",
        val version: String = "",
        val versionCode: String = "",
    )

    // ------------------------------------------------------------- lifecycle

    private var qsBrowser: QsBrowser? = null
    private var qsSender: QsSender? = null
    private var qsDirect: QsWifiDirect? = null
    private var bt: BtTransfer? = null

    /** Live outbound Quick Share transfer, shaped like a TransferManager transfer. */
    private var liveSend: String? = null
    private var liveSendPc = -1
    private var liveSendAt = 0L

    private var uiVisible = false
    private var lastVisibleAt = 0L
    private val uiHandler = Handler(Looper.getMainLooper())
    /** Settings are re-read only when something changed, not on every progress tick. */
    private var settingsDirty = true
    private var localIpCached = ""

    private val stopWhenStillHidden: Runnable = object : Runnable {
        override fun run() {
            try {
                if (uiVisible || !Store(app).strictMode()) return
                var busy = TransferManager.get(app).hasActive()
                if (!busy && qsSender != null) busy = true
                if (!busy && qsDirect?.linkPending() == true) busy = true
                if (busy) {
                    QsLog.add("strict", "transfer in flight - keeping the engine up until it finishes")
                    uiHandler.removeCallbacks(this)
                    uiHandler.postDelayed(this, 1500)
                    return
                }
                QsLog.add("strict", "nothing on screen - shutting everything down")
                stopQsCompat()
                stopEngine()
                qsDirect?.stop()
            } catch (_: Throwable) {
            }
        }
    }

    fun init(a: Application) {
        app = a
        Notifier.ensureChannels(a)
        Discovery.get(a).setListener(
            object : Discovery.Listener {
                override fun onDevicesChanged(devices: JSONArray) {
                    uiHandler.post { refresh() }
                }
            },
        )
        TransferManager.get(a).setListener(
            object : TransferManager.Listener {
                override fun onTransfersChanged(active: JSONArray) {
                    uiHandler.post { refresh() }
                }

                override fun onHistoryChanged(history: JSONArray) {
                    uiHandler.post { refresh() }
                }

                override fun onIncoming(rec: JSONObject) {
                    uiHandler.post {
                        refresh()
                        popPanel()
                    }
                }

                override fun onToast(text: String) {
                    QsLog.add("transfer", text)
                    uiHandler.post { toast(text) }
                }
            },
        )
        refresh()
    }

    fun toast(text: String) {
        toastMessage = text
    }

    fun consumeToast() {
        toastMessage = null
    }

    /** Re-reads every piece of engine state into the Compose snapshot. */
    fun refresh() {
        if (!::app.isInitialized) return
        try {
            val d = Discovery.get(app)
            val tm = TransferManager.get(app)
            val st = Store(app)

            val all = ArrayList<JSONObject>()
            toList(d.devices()).let(all::addAll)
            qsBrowser?.let { toList(it.devices()).let(all::addAll) }
            qsDirect?.let { toList(it.devices()).let(all::addAll) }
            bt?.let { toList(it.devices()).let(all::addAll) }
            devices = all

            val act = ArrayList<JSONObject>()
            toList(tm.snapshotActive()).let(act::addAll)
            liveSend?.let { s ->
                try {
                    val ls = JSONObject(s)
                    val lst = ls.optString("status")
                    if (lst == "active" || lst == "waiting") act.add(ls)
                } catch (_: Throwable) {
                }
            }
            QsReceiveService.live()?.let { s ->
                try {
                    val lt = JSONObject(s)
                    val lst = lt.optString("status")
                    if (lst == "active" || lst == "waiting") act.add(lt)
                } catch (_: Throwable) {
                }
            }
            transfers = act

            val inc = ArrayList<JSONObject>()
            toList(tm.snapshotIncoming()).let(inc::addAll)
            QsReceiveService.pendingConsentJson()?.let { s ->
                try {
                    inc.add(JSONObject(s))
                } catch (_: Throwable) {
                }
            }
            incoming = inc

            history = toList(st.history())
            pending = toList(tm.pendingFiles())
            running = d.isRunning()
            if (localIpCached.isEmpty()) localIpCached = localIp()
            localIp = localIpCached
            directState = qsDirect?.state ?: ""
            if (settingsDirty) {
                settings = readSettings()
                settingsDirty = false
            }
        } catch (_: Throwable) {
        }
    }

    private fun readSettings(): SettingsState {
        val st = Store(app)
        var vName = ""
        var vCode = ""
        try {
            val pi = app.packageManager.getPackageInfo(app.packageName, 0)
            vName = pi.versionName ?: ""
            vCode = if (Build.VERSION.SDK_INT >= 28) {
                pi.longVersionCode.toString()
            } else {
                @Suppress("DEPRECATION")
                pi.versionCode.toString()
            }
        } catch (_: Throwable) {
        }
        return SettingsState(
            deviceName = st.deviceName(app),
            visible = st.visible(),
            saveDir = st.saveDirName(),
            notifyIncoming = st.notifyIncoming(),
            notifyComplete = st.notifyComplete(),
            autoAccept = st.autoAccept(),
            theme = st.theme() ?: "light",
            accent = st.accent() ?: "sage",
            glow = st.glow(),
            glass = st.glass(),
            qsCompat = st.qsCompat(),
            bt = st.btEnabled(),
            strictMode = st.strictMode(),
            iconStyle = st.iconStyle() ?: "light",
            version = vName,
            versionCode = vCode,
        )
    }

    // -------------------------------------------------------------- the engine

    /** True while the app or the panel is actually on screen. */
    fun setUiVisible(v: Boolean) {
        uiVisible = v
        try {
            val st = Store(app)
            uiHandler.removeCallbacks(stopWhenStillHidden)
            if (v) {
                lastVisibleAt = System.currentTimeMillis()
                startEngine()
                if (st.qsCompat()) startQsCompat()
            } else if (st.strictMode()) {
                uiHandler.postDelayed(stopWhenStillHidden, 1500)
            }
        } catch (t: Throwable) {
            QsLog.add("engine", "setUiVisible(" + v + ") failed: " + t.message)
        }
    }

    fun startQsCompat() {
        try {
            val i = Intent(app, QsReceiveService::class.java)
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
        } catch (_: Throwable) {
        }
    }

    fun stopQsCompat() {
        try {
            app.stopService(Intent(app, QsReceiveService::class.java))
        } catch (_: Throwable) {
        }
    }

    /**
     * The old WebView page polled getState() every 2.5 seconds, and getState()
     * called startEngine() each time - so a stopped listener or a bind that lost
     * a race was re-armed within a couple of seconds. The Compose screens poll
     * this instead, so the engine self-heals the same way.
     */
    fun tick() {
        try {
            if (uiVisible) {
                startEngine()
                if (Store(app).qsCompat()) startQsCompat()
                // Wi-Fi Direct discovery stops by itself after a while; keep it re-armed.
                qsDirect?.ensureDiscovering()
                if (Store(app).btEnabled()) bt?.ensureDiscovering()
            }
            refresh()
        } catch (_: Throwable) {
        }
    }

    fun startEngine() {
        try {
            TransferManager.get(app).setShutdownWhenIdle(false)
        } catch (_: Throwable) {
        }
        val wasUp = Discovery.get(app).isRunning() && TransferManager.get(app).isRunning()
        try {
            Discovery.get(app).start()
        } catch (t: Throwable) {
            QsLog.add("engine", "discovery start failed: " + t.message)
        }
        try {
            TransferManager.get(app).start()
        } catch (t: Throwable) {
            QsLog.add("engine", "transfer server start failed: " + t.message)
        }
        localIpCached = localIp()
        if (!wasUp) {
            QsLog.add("engine", "engine up (discovery " + Discovery.get(app).isRunning() +
                ", server " + TransferManager.get(app).isRunning() + ")")
        }
        try {
            if (qsDirect == null) qsDirect = QsWifiDirect(app)
            qsDirect?.start()
        } catch (_: Throwable) {
        }
        try {
            if (qsBrowser == null) qsBrowser = QsBrowser(app)
            qsBrowser?.start()
        } catch (_: Throwable) {
        }
        try {
            if (Store(app).btEnabled()) {
                if (bt == null) bt = BtTransfer.get(app)
                bt?.start()
            } else {
                // Bluetooth stays off unless the user turned it on in Settings.
                bt?.stop()
            }
        } catch (_: Throwable) {
        }
        refresh()
    }

    /**
     * Called when the panel (or the app screen) goes away.
     *
     * If a transfer is still running the engine is kept alive so it can finish;
     * otherwise the engine is stopped.
     */
    fun onVisibleUiGone() {
        if (System.currentTimeMillis() - lastVisibleAt < 1200) {
            QsLog.add("strict", "ignoring a stale gone (a UI just came up)")
            return
        }
        uiVisible = false
        try {
            if (Store(app).strictMode()) {
                uiHandler.removeCallbacks(stopWhenStillHidden)
                uiHandler.postDelayed(stopWhenStillHidden, 1500)
            }
        } catch (_: Throwable) {
        }
        try {
            val tm = TransferManager.get(app)
            if (tm.hasActive()) {
                try {
                    app.startService(Intent(app, TransferService::class.java))
                } catch (_: Throwable) {
                }
                tm.setShutdownWhenIdle(true)
                return
            }
        } catch (_: Throwable) {
        }
        stopEngine()
    }

    fun stopEngine() {
        try {
            qsBrowser?.stop()
        } catch (_: Throwable) {
        }
        try {
            Discovery.get(app).stop()
        } catch (_: Throwable) {
        }
        try {
            TransferManager.get(app).stop()
        } catch (_: Throwable) {
        }
        try {
            app.stopService(Intent(app, TransferService::class.java))
        } catch (_: Throwable) {
        }
        try {
            qsDirect?.stop()
        } catch (_: Throwable) {
        }
        try {
            bt?.stop()
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------- discovery

    fun startDiscovery() {
        Discovery.get(app).start()
        refresh()
    }

    fun stopDiscovery() {
        Discovery.get(app).stop()
        refresh()
    }

    // --------------------------------------------------------------- transfers

    fun hasPending(): Boolean = try {
        TransferManager.get(app).pendingFiles().length() > 0
    } catch (_: Throwable) {
        pending.isNotEmpty()
    }

    fun sendTo(deviceId: String): String? {
        // A Wi-Fi peer comes from the beacon list; a Bluetooth peer from BtTransfer. Both then run
        // the same TransferManager protocol (over TCP or over RFCOMM).
        val dev = Discovery.get(app).deviceById(deviceId) ?: bt?.deviceById(deviceId)
        if (dev == null) {
            QsLog.add("send", "sendTo($deviceId): device not in the list any more")
            return null
        }
        val r = TransferManager.get(app).sendTo(dev)
        QsLog.add("send", "sendTo(" + dev.optString("name") + " " + dev.optString("ip") + ":" +
            dev.optInt("port") + ") -> " + (r ?: "no transfer"))
        refresh()
        return r
    }

    fun accept(id: String) {
        // The stock Quick Share consent card carries the id "qsconsent" and its
        // answer belongs to QsReceiveService, not to the LAN TransferManager.
        if (id == "qsconsent") {
            QsLog.add("service", "user accepted the stock transfer")
            QsReceiveService.resolveConsent(true)
            refresh()
            return
        }
        QsLog.add("transfer", "accept($id)")
        TransferManager.get(app).accept(id)
        refresh()
    }

    fun reject(id: String) {
        if (id == "qsconsent") {
            QsLog.add("service", "user declined the stock transfer")
            QsReceiveService.resolveConsent(false)
            refresh()
            return
        }
        QsLog.add("transfer", "reject($id)")
        TransferManager.get(app).reject(id)
        refresh()
    }

    fun cancel(id: String) {
        TransferManager.get(app).cancel(id)
        refresh()
    }

    fun clearHistory() {
        Store(app).clearHistory()
        refresh()
    }

    fun removeHistory(id: String) {
        Store(app).removeHistory(id)
        refresh()
    }

    // ------------------------------------------------------------ pending files

    fun clearPending() {
        TransferManager.get(app).clearPending()
        refresh()
    }

    fun removePending(index: Int) {
        val live = toList(TransferManager.get(app).pendingFiles())
        val arr = JSONArray()
        live.forEachIndexed { i, o -> if (i != index) arr.put(o) }
        TransferManager.get(app).setPendingFiles(arr)
        refresh()
    }

    /** Makes a set of picked URIs the pending send. */
    fun setPendingUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val arr = describe(uris)
        TransferManager.get(app).setPendingFiles(arr)
        refresh()
    }

    /** Makes a set of file-manager refs (path or content:// URI) the pending send. */
    fun setPendingRefs(refs: List<String>) {
        val uris = refs.mapNotNull { r -> runCatching { toReadable(r) }.getOrNull() }
        if (uris.isEmpty()) return
        setPendingUris(uris)
    }

    fun sendRef(ref: String, mime: String?, name: String?) {
        try {
            val one = listOf(toReadable(ref))
            TransferManager.get(app).setPendingFiles(describe(one))
            refresh()
        } catch (_: Throwable) {
        }
    }

    fun describe(uris: List<Uri>): JSONArray {
        val arr = JSONArray()
        for (u in uris) {
            try {
                val name = FileUtil.displayName(app, u)
                val o = JSONObject()
                o.put("uri", u.toString())
                o.put("name", name)
                o.put("size", FileUtil.size(app, u))
                o.put("mime", FileUtil.mime(app, u, name))
                arr.put(o)
            } catch (_: Throwable) {
            }
        }
        return arr
    }

    // ------------------------------------------------------- Quick Share send

    /**
     * Sends the pending files to a real Quick Share device found by the mDNS
     * browse. The files are staged to the cache first so the protocol core stays
     * free of Android imports.
     */
    fun qsSendTo(deviceId: String): String {
        try {
            QsLog.add("send", "qsSendTo($deviceId)")
            val browser = qsBrowser
            if (browser == null) {
                QsLog.add("send", "browser not started")
                return "no-browser"
            }
            val dev = browser.deviceById(deviceId) ?: return "not-found"
            val ip = dev.optString("ip")
            val port = dev.optInt("port")
            if (ip.isEmpty() || port <= 0) return "no-address"
            val peerName = dev.optString("name", "Quick Share device")
            val pend = toList(TransferManager.get(app).pendingFiles())
            if (pend.isEmpty()) return "no-files"

            val entries = ArrayList<QsSender.Entry>()
            for (i in pend.indices) {
                val f = pend[i]
                val name = f.optString("name", "file")
                val uri = f.optString("uri", "")
                if (uri.isEmpty()) continue
                val tmp = File(app.cacheDir, "qssend_" + System.currentTimeMillis() + "_" + i)
                val input = FileUtil.open(app, Uri.parse(uri)) ?: continue
                val out = tmp.outputStream()
                val buf = ByteArray(65536)
                var n: Int
                while (input.read(buf).also { n = it } > 0) out.write(buf, 0, n)
                out.close()
                input.close()
                entries.add(QsSender.Entry(tmp, name, mimeOf(name)))
            }
            if (entries.isEmpty()) return "no-files"

            val st = Store(app)
            val endpointId = QsDiscovery.endpointId()
            val info = QsDiscovery.endpointInfo(st.deviceName(app))
            // When the bytes start moving, for the speed and ETA the panel shows.
            var sendStartedAt = 0L
            val sender = QsSender(
                ip, port, st.deviceName(app), endpointId, info, entries,
                object : QsSender.Listener {
                    override fun onProgress(done: Long, total: Long, current: String) {
                        QsLog.add("send", "progress $done/$total ($current)")
                        val now = System.currentTimeMillis()
                        if (sendStartedAt == 0L) sendStartedAt = now
                        val elapsed = (now - sendStartedAt).coerceAtLeast(1L)
                        val speed = done * 1000L / elapsed
                        val eta = if (speed > 0 && total > done) (total - done) / speed else -1L
                        liveSend = liveSendJson(peerName, entries.size, done, total, "active", speed, eta)
                        val pc = if (total > 0) (done * 100 / total).coerceIn(0, 100).toInt() else 0
                        val doneNow = total > 0 && done >= total
                        if (doneNow || (pc != liveSendPc && now - liveSendAt >= 500)) {
                            liveSendPc = pc
                            liveSendAt = now
                            try {
                                Notifier.progress(app, JSONObject(liveSend!!))
                            } catch (_: Throwable) {
                            }
                        }
                        refresh()
                    }

                    override fun onDone(summary: String) {
                        QsLog.add("send", summary)
                        liveSend = null
                        try {
                            Notifier.cancelProgress(app, "qssend")
                        } catch (_: Throwable) {
                        }
                        try {
                            if (Store(app).notifyComplete()) Notifier.completed(app, peerName, entries.size, false)
                        } catch (_: Throwable) {
                        }
                        try {
                            val o = JSONObject()
                            o.put("id", "qs" + System.currentTimeMillis())
                            o.put("dir", "send")
                            var realPeer = qsSender?.peerName()
                            if (realPeer.isNullOrEmpty()) realPeer = peerName
                            if (realPeer.isNullOrEmpty()) realPeer = "Quick Share device"
                            o.put("peer", realPeer)
                            val names = JSONArray()
                            var totalSize = 0L
                            for (en in entries) {
                                names.put(en.name)
                                totalSize += en.size()
                            }
                            o.put("files", names)
                            o.put("count", entries.size)
                            o.put("size", totalSize)
                            o.put("status", "completed")
                            o.put("done", totalSize)
                            o.put("time", System.currentTimeMillis())
                            Store(app).addHistory(o)
                        } catch (_: Throwable) {
                        }
                        refresh()
                    }

                    override fun onError(message: String) {
                        QsLog.add("send", "error: $message")
                        liveSend = null
                        try {
                            Notifier.cancelProgress(app, "qssend")
                        } catch (_: Throwable) {
                        }
                        refresh()
                    }
                },
            )
            qsSender = sender
            liveSend = liveSendJson(peerName, entries.size, 0, 0, "waiting")
            sender.start()
            // if the peer named itself in its response, remember it against its address
            Thread {
                try {
                    for (i in 0 until 20) {
                        val n = qsSender?.peerName()
                        if (n != null) {
                            Store(app).rememberPeerName(ip, n)
                            return@Thread
                        }
                        Thread.sleep(500)
                    }
                } catch (_: Throwable) {
                }
            }.start()
            return "started"
        } catch (t: Throwable) {
            QsLog.add("send", "could not start: ${t.message}")
            return "error:${t.message}"
        }
    }

    private fun liveSendJson(
        peer: String?,
        count: Int,
        done: Long,
        size: Long,
        status: String,
        speed: Long = 0,
        eta: Long = -1,
    ): String? {
        return try {
            val o = JSONObject()
            o.put("id", "qssend")
            o.put("dir", "send")
            o.put("peer", if (peer.isNullOrEmpty()) "Quick Share device" else peer)
            o.put("count", count)
            o.put("done", done)
            o.put("size", size)
            o.put("speed", speed)
            o.put("eta", eta)
            o.put("status", status)
            o.toString()
        } catch (_: Throwable) {
            null
        }
    }

    /** Sends to a Wi-Fi Direct peer: form the group, then run the LAN transfer on the direct link. */
    fun qsDirectSend(deviceId: String): String {
        try {
            QsLog.add("direct", "qsDirectSend($deviceId)")
            if (qsDirect == null) {
                qsDirect = QsWifiDirect(app)
                qsDirect?.start()
            }
            val direct = qsDirect ?: return "not-found"
            val dev = direct.deviceById(deviceId) ?: return "not-found"
            if (TransferManager.get(app).pendingFiles().length() == 0) return "no-files"
            direct.connect(
                deviceId,
                Runnable {
                    try {
                        val ip = direct.linkedPeerIp()
                        if (ip == null) return@Runnable
                        val dev2 = direct.deviceById(deviceId) ?: return@Runnable
                        dev2.put("ip", ip)
                        QsLog.add("direct", "sending over the direct link to $ip")
                        TransferManager.get(app).sendTo(dev2)
                        refresh()
                    } catch (t: Throwable) {
                        QsLog.add("direct", "direct send failed: ${t.message}")
                    }
                },
            )
            return "linking"
        } catch (t: Throwable) {
            QsLog.add("direct", "qsDirectSend threw: ${t.message}")
            return "error:${t.message}"
        }
    }

    fun mimeOf(name: String): String {
        val n = name.lowercase()
        val dot = n.lastIndexOf('.')
        if (dot in 0 until n.length - 1) {
            val ext = n.substring(dot + 1)
            try {
                val m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                if (!m.isNullOrEmpty()) return m
            } catch (_: Throwable) {
            }
        }
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive"
        if (n.endsWith(".zip")) return "application/zip"
        if (n.endsWith(".md") || n.endsWith(".txt")) return "text/plain"
        return "application/octet-stream"
    }

    // ------------------------------------------------------------------ files

    fun openRef(ref: String) {
        try {
            val u = toReadable(ref)
            var type = app.contentResolver.getType(u)
            if (type == null) type = FileUtil.mimeFromName(ref)
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(u, type)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
        } catch (_: Throwable) {
            toast("No app can open this file")
        }
    }

    fun shareRef(ref: String, mime: String?, name: String?) {
        try {
            val u = toReadable(ref)
            var type = mime
            if (type.isNullOrEmpty()) type = app.contentResolver.getType(u)
            if (type == null) type = FileUtil.mimeFromName(name ?: ref)
            val i = Intent(Intent.ACTION_SEND)
            i.type = type
            i.putExtra(Intent.EXTRA_STREAM, u)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(Intent.createChooser(i, "Share " + (name ?: "file")))
        } catch (_: Throwable) {
            toast("Could not share this file")
        }
    }

    fun openApp(pkg: String) {
        try {
            val i = app.packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(i)
            } else {
                toast("This app has no launcher")
            }
        } catch (_: Throwable) {
            toast("Could not open this app")
        }
    }

    fun appInfo(pkg: String) {
        try {
            val i = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            i.data = Uri.parse("package:$pkg")
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
        } catch (_: Throwable) {
        }
    }

    /** Copies an installed app's APK to cache and shares it. */
    fun shareAppApk(pkg: String) {
        Thread {
            try {
                val ai = app.packageManager.getApplicationInfo(pkg, 0)
                val src = File(ai.sourceDir)
                val dir = File(app.cacheDir, "shared")
                if (!dir.exists()) dir.mkdirs()
                val dst = File(dir, "$pkg.apk")
                src.inputStream().use { input ->
                    dst.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var n: Int
                        while (input.read(buf).also { n = it } > 0) out.write(buf, 0, n)
                    }
                }
                val u = ReceivedFileProvider.uriFor(dst.absolutePath)
                uiHandler.post {
                    try {
                        val i = Intent(Intent.ACTION_SEND)
                        i.type = "application/vnd.android.package-archive"
                        i.putExtra(Intent.EXTRA_STREAM, u)
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        app.startActivity(Intent.createChooser(i, "Share app"))
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
                toast("Could not extract this APK")
            }
        }.start()
    }

    fun dialNumber(number: String) {
        try {
            val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
        } catch (_: Throwable) {
        }
    }

    fun openHistoryFile(historyId: String) {
        try {
            val hist = Store(app).history()
            var rec: JSONObject? = null
            for (i in 0 until hist.length()) {
                val o = hist.optJSONObject(i)
                if (o != null && historyId == o.optString("id")) {
                    rec = o
                    break
                }
            }
            val files = rec?.optJSONArray("files")
            val name = if (files != null && files.length() > 0) files.optString(0) else null
            if (name.isNullOrEmpty()) return

            var uri: Uri? = null
            try {
                val c = app.contentResolver.query(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(android.provider.MediaStore.MediaColumns._ID),
                    android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                    arrayOf(name),
                    android.provider.MediaStore.MediaColumns.DATE_ADDED + " DESC",
                )
                if (c != null) {
                    if (c.moveToFirst()) {
                        uri = android.content.ContentUris.withAppendedId(
                            android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            c.getLong(0),
                        )
                    }
                    c.close()
                }
            } catch (_: Throwable) {
            }
            if (uri == null) {
                QsLog.add("file", "open: $name not found in Downloads/PeerZap")
                toast("File not found")
                return
            }
            var type = app.contentResolver.getType(uri)
            if (type == null) type = FileUtil.mimeFromName(name)
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, type)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
        } catch (t: Throwable) {
            QsLog.add("file", "openHistoryFile: ${t.message}")
        }
    }

    fun toReadable(ref: String): Uri {
        if (ref.startsWith("content://")) return Uri.parse(ref)
        if (ref.startsWith("file://")) return ReceivedFileProvider.uriFor(Uri.parse(ref).path ?: ref)
        return ReceivedFileProvider.uriFor(ref)
    }

    fun localIp(): String {
        try {
            val nis = NetworkInterface.getNetworkInterfaces()
            while (nis != null && nis.hasMoreElements()) {
                val ni = nis.nextElement()
                if (ni.isLoopback || !ni.isUp) continue
                val asIt = ni.inetAddresses
                while (asIt.hasMoreElements()) {
                    val a: InetAddress = asIt.nextElement()
                    val host = a.hostAddress
                    if (!a.isLoopbackAddress && host != null && host.indexOf(':') < 0) return host
                }
            }
        } catch (_: Throwable) {
        }
        return ""
    }

    // --------------------------------------------------------------- settings

    fun setSetting(key: String, value: String) {
        val st = Store(app)
        when (key) {
            "deviceName" -> st.setDeviceName(value)
            "visible" -> st.setVisible(value == "true")
            "bt" -> st.setBtEnabled(value == "true")
            "saveDir" -> st.setSaveDirName(value)
            "notifyIncoming" -> st.setNotifyIncoming(value == "true")
            "notifyComplete" -> st.setNotifyComplete(value == "true")
            "autoAccept" -> st.setAutoAccept(value == "true")
            "theme" -> st.setTheme(value)
            "accent" -> st.setAccent(value)
            "glow" -> st.setGlow(value == "true")
            "glass" -> st.setGlass(value == "true")
            "iconStyle" -> setIcon(value)
            "strictMode" -> {
                st.setStrictMode(value == "true")
                uiHandler.removeCallbacks(stopWhenStillHidden)
                if (st.qsCompat() && uiVisible) startQsCompat()
                else if (st.strictMode() && !uiVisible) uiHandler.postDelayed(stopWhenStillHidden, 1500)
            }
            "qsCompat" -> {
                val wasCompat = st.qsCompat()
                val nowCompat = value == "true"
                st.setQsCompat(nowCompat)
                // Stock Quick Share sends without our consent prompt, so turning
                // compatibility ON also turns auto-accept on - once.
                if (nowCompat && !wasCompat) st.setAutoAccept(true)
                if (st.qsCompat() && (!st.strictMode() || uiVisible)) startQsCompat() else stopQsCompat()
            }
        }
        settingsDirty = true
        refresh()
    }

    /** Switches the launcher icon between the four activity-alias styles. */
    fun setIcon(which: String) {
        try {
            val want = when (which) {
                "snow" -> "IconSnow"
                "vivid" -> "IconVivid"
                "carbon" -> "IconCarbon"
                "midnight" -> "IconMidnight"
                "black" -> "IconBlack"
                else -> "IconLight"
            }
            val pkg = app.packageName
            val aliases = arrayOf("IconLight", "IconSnow", "IconVivid", "IconCarbon", "IconMidnight", "IconBlack")
            val pm = app.packageManager
            pm.setComponentEnabledSetting(
                android.content.ComponentName(pkg, "$pkg.$want"),
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                android.content.pm.PackageManager.DONT_KILL_APP,
            )
            for (alias in aliases) {
                if (alias == want) continue
                pm.setComponentEnabledSetting(
                    android.content.ComponentName(pkg, "$pkg.$alias"),
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP,
                )
            }
            Store(app).setIconStyle(which)
            QsLog.add("ui", "launcher icon -> $which ($pkg.$want)")
        } catch (t: Throwable) {
            QsLog.add("ui", "setIcon FAILED: $t")
        }
    }

    // ------------------------------------------------------------ permissions

    fun hasContactsAccess(): Boolean {
        return try {
            app.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun hasAllFilesAccess(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
            else app.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    // ------------------------------------------------------------------ misc

    fun copyText(text: String) {
        try {
            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("PeerZap", text))
        } catch (_: Throwable) {
        }
    }

    fun openUrl(url: String) {
        try {
            if (url.trim().isEmpty()) return
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
        } catch (_: Throwable) {
        }
    }

    fun openWifiSettings() {
        try {
            val i = Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
        } catch (_: Throwable) {
        }
    }

    fun openOverlaySettings() {
        try {
            val i = Intent(
                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + app.packageName),
            )
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
        } catch (_: Throwable) {
        }
    }

    /**
     * Brings the panel up over whatever is on screen when a file is arriving.
     * Needs "Display over other apps"; without it the notification is the prompt.
     */
    fun popPanel(): Boolean {
        return try {
            if (!android.provider.Settings.canDrawOverlays(app)) {
                QsLog.add("panel", "panel not popped: no overlay permission (the notification is the prompt)")
                return false
            }
            val i = Intent(app, SharePanelActivity::class.java)
            i.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
            )
            app.startActivity(i)
            QsLog.add("panel", "panel popped for the incoming transfer")
            true
        } catch (t: Throwable) {
            QsLog.add("panel", "popPanel failed: " + t.message)
            false
        }
    }

    fun canPopup(): Boolean {
        return try {
            android.provider.Settings.canDrawOverlays(app)
        } catch (_: Throwable) {
            false
        }
    }

    fun requestAllFilesAccess() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val i = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                i.data = Uri.parse("package:" + app.packageName)
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(i)
            }
        } catch (_: Throwable) {
            try {
                val i = Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(i)
            } catch (_: Throwable) {
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    fun toList(arr: JSONArray?): List<JSONObject> {
        if (arr == null) return emptyList()
        val out = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    fun qsCompatLog(): String = try {
        QsLog.dump()
    } catch (_: Throwable) {
        ""
    }

    fun qsCompatLogClear() {
        try {
            QsLog.clear()
        } catch (_: Throwable) {
        }
    }

    fun qsCompatStatus(): JSONObject {
        val o = JSONObject()
        try {
            o.put("running", QsReceiveService.running)
            o.put("port", QsReceiveService.port)
            o.put("status", QsReceiveService.lastStatus ?: "")
        } catch (_: Throwable) {
        }
        return o
    }
}
