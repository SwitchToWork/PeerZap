package com.peerzap

import android.content.Context
import android.content.Intent
import android.net.Uri

import com.peerzap.qs.QsLog
import org.json.JSONArray
import org.json.JSONObject

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.ArrayList
import java.util.HashMap
import java.util.LinkedHashMap
import java.util.UUID

/**
 * Peer-to-peer file transfer between instances of this app over the local network.
 *
 * The receiver runs a small TCP server. A sender connects, sends a JSON "offer"
 * (file names, sizes, MIME types) and waits for an accept/reject reply before any
 * file bytes move. On accept the sender streams each file after a one-line header
 * and finishes with a "done" marker; the receiver writes each file straight to
 * storage as it arrives (never holding a whole file in memory).
 *
 * The wire format is a simple newline-delimited JSON header followed by raw bytes.
 * It is intentionally plain and documented - see PROTOCOL.md - and it is used only
 * between two copies of this app. It is not Google's Quick Share protocol.
 */
class TransferManager private constructor(c: Context) {

    interface Listener {
        fun onTransfersChanged(active: JSONArray)
        fun onHistoryChanged(history: JSONArray)
        fun onIncoming(transfer: JSONObject)
        fun onToast(text: String)
    }

    companion object {
        @Volatile
        private var instance: TransferManager? = null

        @JvmStatic
        fun get(c: Context): TransferManager {
            var m = instance
            if (m == null) {
                synchronized(TransferManager::class.java) {
                    m = instance
                    if (m == null) {
                        m = TransferManager(c.applicationContext)
                        instance = m
                    }
                }
            }
            return m!!
        }

        private fun newId(): String {
            return "t" + System.currentTimeMillis() + Integer.toHexString((Math.random() * 0xffff).toInt())
        }

        private fun close(s: Socket?) {
            if (s != null) try { s.close() } catch (ignored: Throwable) {}
        }

        private fun writeLine(out: OutputStream, o: JSONObject) {
            out.write(o.toString().toByteArray(Charsets.UTF_8))
            out.write('\n'.code)
            out.flush()
        }

        private fun readLine(input: InputStream): String? {
            val b = ByteArrayOutputStream()
            var c = -1
            while (true) {
                c = input.read()
                if (c == -1) break
                if (c == '\n'.code) break
                if (c != '\r'.code) b.write(c)
                if (b.size() > 4 * 1024 * 1024) throw IOException("header too long")
            }
            if (c == -1 && b.size() == 0) return null
            return String(b.toByteArray(), Charsets.UTF_8)
        }
    }

    private val ctx: Context
    private val store: Store
    @Volatile
    private var listener: Listener? = null

    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile
    private var running = false

    private val active = LinkedHashMap<String, JSONObject>()
    private val incoming = LinkedHashMap<String, Incoming>()
    private val cancelled = HashMap<String, Boolean>()
    private val pendingFiles = ArrayList<JSONObject>()

    /**
     * Set when the visible UI goes away while a transfer is still running: the
     * engine is kept alive so the transfer (and its live progress notification)
     * can finish, and then shuts itself down.
     */
    @Volatile
    private var shutdownWhenIdle = false

    init {
        this.ctx = c.applicationContext
        this.store = Store(c)
    }

    @Synchronized
    fun setShutdownWhenIdle(b: Boolean) { shutdownWhenIdle = b }

    @Synchronized
    fun hasActive(): Boolean = !active.isEmpty()

    private class Incoming {
        var id: String? = null
        var closer: (() -> Unit)? = null
        var offer: JSONObject? = null
        var record: JSONObject? = null
        var decided = false
        var accepted = false
        val lock = Any()
    }

    fun setListener(l: Listener?) { this.listener = l }

    fun isRunning(): Boolean = running

    // ---------------------------------------------------------------- server

    @Synchronized
    fun start() {
        // Same self-healing rule as Discovery.start(): a start whose bind lost the port
        // must be retried, not swallowed by "already running".
        if (running && server != null) return
        if (acceptThread?.isAlive == true) return
        running = true
        val t = Thread(Runnable {
            acceptLoop()
        }, "qs-transfer-accept")
        acceptThread = t
        t.isDaemon = true
        t.start()
    }

    @Synchronized
    fun stop() {
        running = false
        val s = server
        if (s != null) {
            try { s.close() } catch (ignored: Throwable) {}
            server = null
        }
    }

    private fun acceptLoop() {
        try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(Discovery.TRANSFER_PORT))
            server = ss
            com.peerzap.qs.QsLog.add("engine", "receive server listening on " + Discovery.TRANSFER_PORT)
        } catch (t: Throwable) {
            running = false
            com.peerzap.qs.QsLog.add("engine", "receive server bind failed: " + t.message)
            return
        }
        while (running) {
            try {
                val s = server!!.accept()
                val h = Thread(Runnable {
                    handleIncoming(s)
                }, "qs-recv")
                h.isDaemon = true
                h.start()
            } catch (t: Throwable) {
                if (!running) break
            }
        }
    }

    // ---------------------------------------------------------------- picking

    @Synchronized
    fun setPendingFiles(files: JSONArray) {
        pendingFiles.clear()
        for (i in 0 until files.length()) {
            val o = files.optJSONObject(i)
            if (o != null) pendingFiles.add(o)
        }
    }

    @Synchronized
    fun pendingFiles(): JSONArray {
        val a = JSONArray()
        for (o in pendingFiles) a.put(o)
        return a
    }

    @Synchronized
    fun clearPending() { pendingFiles.clear() }

    // ---------------------------------------------------------------- sending

    /** Sends the picked files to a discovered device. Returns the transfer id. */
    @Synchronized
    fun sendTo(device: JSONObject): String? {
        if (pendingFiles.isEmpty()) return null
        val files = ArrayList<JSONObject>(pendingFiles)
        val dev = device
        val id = newId()
        pendingFiles.clear()

        val rec = newRecord(id, "send", dev.optString("name", "Device"), dev.optString("id", ""))
        try {
            val names = JSONArray()
            var total = 0L
            for (f in files) {
                names.put(f.optString("name", "file"))
                val sz = f.optLong("size", -1)
                if (sz > 0) total += sz
            }
            rec.put("files", names)
            rec.put("count", files.size)
            rec.put("size", total)
            rec.put("status", "waiting")
        } catch (ignored: Exception) {}
        active[id] = rec
        notifyTransfers()

        val t = Thread(Runnable {
            doSend(id, dev, files)
        }, "qs-send")
        t.isDaemon = true
        t.start()
        return id
    }

    private fun doSend(id: String, dev: JSONObject, files: List<JSONObject>) {
        val rec = active[id]
        var closer: (() -> Unit)? = null
        val temps = ArrayList<File>()
        try {
            // resolve any unknown sizes by staging to a temp file first
            val norm = ArrayList<JSONObject>()
            for (f in files) {
                val n = JSONObject(f.toString())
                if (n.optLong("size", -1) < 0) {
                    val tmp = stageToTemp(Uri.parse(f.optString("uri")))
                    temps.add(tmp)
                    n.put("path", tmp.absolutePath)
                    n.put("size", tmp.length())
                }
                norm.add(n)
            }
            val fl: List<JSONObject> = norm

            val out: OutputStream
            val input: InputStream
            if (dev.optString("id").startsWith("bt:")) {
                // A Bluetooth peer: same wire protocol, carried over RFCOMM — and before using it,
                // ask the peer to stand up a Wi-Fi Direct group so the file can go over Wi-Fi
                // (that is the link that works between two different Wi-Fi networks).
                val bs = BtTransfer.get(ctx).connect(dev.optString("id"))
                    ?: throw IOException("Could not reach " + dev.optString("name", "the device") + " over Bluetooth")
                val bOut = BufferedOutputStream(bs.outputStream, 64 * 1024)
                val bIn = BufferedInputStream(bs.inputStream)
                val wifiIp = tryWifiUpgrade(bOut, bIn)
                if (wifiIp != null) {
                    try { bs.close() } catch (ignored: Throwable) {}
                    val sock = Socket()
                    sock.connect(InetSocketAddress(wifiIp, Discovery.TRANSFER_PORT), 8000)
                    sock.tcpNoDelay = true
                    closer = { close(sock) }
                    out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
                    input = BufferedInputStream(sock.getInputStream())
                } else {
                    closer = { try { bs.close() } catch (ignored: Throwable) {} }
                    out = bOut
                    input = bIn
                }
            } else {
                val ip = dev.optString("ip")
                val port = dev.optInt("port", Discovery.TRANSFER_PORT)
                val sock = Socket()
                sock.connect(InetSocketAddress(ip, port), 8000)
                sock.tcpNoDelay = true
                closer = { close(sock) }
                out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
                input = BufferedInputStream(sock.getInputStream())
            }

            val offer = JSONObject()
            offer.put("t", "offer")
            offer.put("id", id)
            offer.put("name", store.deviceName(ctx))
            offer.put("model", if (android.os.Build.MODEL == null) "" else android.os.Build.MODEL)
            val arr = JSONArray()
            var total = 0L
            for (f in fl) {
                val fo = JSONObject()
                fo.put("name", f.optString("name", "file"))
                val sz = f.optLong("size", -1)
                fo.put("size", sz)
                fo.put("mime", f.optString("mime", "application/octet-stream"))
                arr.put(fo)
                if (sz > 0) total += sz
            }
            offer.put("files", arr)
            offer.put("count", fl.size)
            offer.put("total", total)
            writeLine(out, offer)

            val replyLine = readLine(input)
            val reply = if (replyLine == null) JSONObject() else JSONObject(replyLine)
            val rt = reply.optString("t", "")
            if ("reject" == rt) {
                finish(id, "rejected", "Declined by " + dev.optString("name", "device"))
                closer?.invoke()
                return
            }
            if ("accept" != rt) {
                finish(id, "failed", "No response from " + dev.optString("name", "device"))
                closer?.invoke()
                return
            }

            rec!!.put("status", "active")
            rec.put("size", total)
            val start = System.currentTimeMillis()
            var done = 0L

            for (f in fl) {
                if (isCancelled(id)) throw Cancelled()
                val name = f.optString("name", "file")
                val sz = f.optLong("size", -1)
                val hdr = JSONObject()
                hdr.put("t", "file")
                hdr.put("name", name)
                hdr.put("size", sz)
                hdr.put("mime", f.optString("mime", "application/octet-stream"))
                writeLine(out, hdr)

                val src = openSource(f)
                val buf = ByteArray(64 * 1024)
                var n = 0
                while (true) {
                    n = src.read(buf)
                    if (n <= 0) break
                    if (isCancelled(id)) { src.close(); throw Cancelled() }
                    out.write(buf, 0, n)
                    done += n
                    progress(rec, done, total, start)
                }
                out.flush()
                try { src.close() } catch (ignored: Throwable) {}
            }
            val doneMsg = JSONObject()
            doneMsg.put("t", "done")
            writeLine(out, doneMsg)
            out.flush()
            closer?.invoke()

            val entry = historyEntry(rec, "completed", done, null)
            finish(id, "completed", null)
            store.addHistory(entry)
            notifyHistory()
            if (store.notifyComplete()) Notifier.completed(ctx, rec.optString("peer", "Device"),
                    rec.optInt("count", 1), false)
            toast("Sent " + rec.optInt("count", 1) + " file(s) to " + rec.optString("peer", "device"))
        } catch (c: Cancelled) {
            closer?.invoke()
            val entry = historyEntry(rec, "cancelled", rec!!.optLong("done", 0), "Cancelled")
            finish(id, "cancelled", "Cancelled")
            store.addHistory(entry)
            notifyHistory()
        } catch (e: Exception) {
            closer?.invoke()
            val msg = if (e.message == null) e.javaClass.simpleName else e.message!!
            val entry = historyEntry(rec, "failed", rec!!.optLong("done", 0), msg)
            finish(id, "failed", msg)
            store.addHistory(entry)
            notifyHistory()
            toast("Send failed: " + msg)
        } finally {
            for (f in temps) { try { f.delete() } catch (ignored: Throwable) {} }
        }
    }

    /**
     * Asks the peer (over the Bluetooth link) to create a Wi-Fi Direct group and returns the
     * group owner's address once joined, or null to carry on over Bluetooth.
     */
    private fun tryWifiUpgrade(out: OutputStream, input: InputStream): String? {
        try {
            val ask = JSONObject()
            ask.put("t", "wifi")
            writeLine(out, ask)
            out.flush()
            val holder = arrayOfNulls<String>(1)
            val latch = java.util.concurrent.CountDownLatch(1)
            Thread(Runnable {
                try { holder[0] = readLine(input) } catch (t: Throwable) {} finally { latch.countDown() }
            }, "bt-upgrade-rx").apply { isDaemon = true }.start()
            if (!latch.await(20000, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                QsLog.add("wifi", "no answer to the Wi-Fi request in time")
                return null
            }
            val line = holder[0] ?: return null
            val r = JSONObject(line)
            if (r.optString("t") != "wifi" || !r.optBoolean("ok", false)) {
                QsLog.add("wifi", "peer could not make a Wi-Fi group")
                return null
            }
            val ssid = r.optString("ssid", "")
            val pass = r.optString("pass", "")
            if (ssid.isEmpty() || pass.isEmpty()) return null
            return WifiUpgrade.get(ctx).joinGroup(ssid, pass)
        } catch (t: Throwable) {
            QsLog.add("wifi", "upgrade failed: " + t.message)
            return null
        }
    }

    private fun openSource(f: JSONObject): InputStream {
        val p = f.optString("path", "")
        if (!p.isEmpty()) return BufferedInputStream(FileInputStream(p), 64 * 1024)
        return FileUtil.open(ctx, Uri.parse(f.optString("uri")))!!
    }

    private fun stageToTemp(uri: Uri): File {
        val tmp = File(ctx.cacheDir, "stage_" + UUID.randomUUID().toString().substring(0, 8))
        val input = FileUtil.open(ctx, uri)!!
        val fos = FileOutputStream(tmp)
        val buf = ByteArray(64 * 1024)
        var n = 0
        while (true) {
            n = input.read(buf)
            if (n <= 0) break
            fos.write(buf, 0, n)
        }
        fos.flush()
        try { fos.close() } catch (ignored: Throwable) {}
        try { input.close() } catch (ignored: Throwable) {}
        return tmp
    }

    // -------------------------------------------------------------- receiving

    private fun handleIncoming(s: Socket) {
        try { s.tcpNoDelay = true } catch (ignored: Throwable) {}
        val addr = try { if (s.inetAddress == null) "" else s.inetAddress.hostAddress } catch (t: Throwable) { "" }
        handleStream(BufferedInputStream(s.getInputStream()), BufferedOutputStream(s.getOutputStream()), addr) {
            close(s)
        }
    }

    /**
     * Handles one incoming offer on any stream pair — a TCP socket on Wi-Fi, or a Bluetooth
     * link. The wire protocol is the same either way.
     */
    fun handleStream(input: InputStream, out: OutputStream, addr: String, closer: () -> Unit) {
        var id: String? = null
        try {
            var line = readLine(input)
            if (line == null) { closer(); return }
            var offer = JSONObject(line)
            if ("wifi" == offer.optString("t", "")) {
                // The sender wants a Wi-Fi Direct group instead of the slow Bluetooth link.
                val creds = WifiUpgrade.get(ctx).createGroup()
                if (creds != null) {
                    writeLine(out, creds)
                } else {
                    val no = JSONObject()
                    no.put("t", "wifi")
                    no.put("ok", false)
                    writeLine(out, no)
                }
                out.flush()
                // If the sender joined the group it will close this link and come back over TCP;
                // otherwise the offer arrives on this same Bluetooth link.
                val next = readLine(input)
                if (next == null) { closer(); return }
                line = next
                offer = JSONObject(line)
            }
            if ("offer" != offer.optString("t", "")) { closer(); return }

            val tid = offer.optString("id", newId())
            id = tid
            val files = offer.optJSONArray("files") ?: JSONArray()

            val inc = Incoming()
            inc.id = tid
            inc.closer = closer
            inc.offer = offer

            val rec = newRecord(tid, "recv", offer.optString("name", "Device"), "")
            val names = JSONArray()
            val total = offer.optLong("total", 0)
            for (i in 0 until files.length()) {
                val fo = files.optJSONObject(i)
                if (fo != null) names.put(fo.optString("name", "file"))
            }
            rec.put("files", names)
            rec.put("count", files.length())
            rec.put("size", total)
            rec.put("status", "waiting")
            rec.put("ip", addr)
            inc.record = rec

            synchronized(this) { incoming[tid] = inc; active[tid] = rec }
            notifyTransfers()
            val l = listener
            if (l != null) l.onIncoming(rec)
            if (store.notifyIncoming()) Notifier.incoming(ctx, tid, offer.optString("name", "Device"), files.length())

            // wait for the user's decision (auto-accept skips the wait)
            if (!store.autoAccept()) {
                synchronized(inc.lock) {
                    val deadline = System.currentTimeMillis() + 60000
                    while (!inc.decided) {
                        val wait = deadline - System.currentTimeMillis()
                        if (wait <= 0) break
                        try { inc.lock.tmWait(wait) } catch (ignored: InterruptedException) {}
                    }
                }
            } else {
                synchronized(inc.lock) { inc.decided = true; inc.accepted = true }
            }

            synchronized(this) { incoming.remove(tid) }

            if (!inc.decided || !inc.accepted) {
                val rej = JSONObject()
                rej.put("t", "reject")
                try { writeLine(out, rej) } catch (ignored: Throwable) {}
                closer()
                val entry = historyEntry(rec, "rejected", 0, "Declined")
                finish(tid, "rejected", "Declined")
                store.addHistory(entry)
                notifyHistory()
                return
            }

            val acc = JSONObject()
            acc.put("t", "accept")
            writeLine(out, acc)

            rec.put("status", "active")
            val start = System.currentTimeMillis()
            var done = 0L
            val saved = JSONArray()

            for (i in 0 until files.length()) {
                val fo = files.optJSONObject(i)
                if (fo == null) continue
                val hdrLine = readLine(input)
                if (hdrLine == null) throw IOException("connection closed mid-transfer")
                val hdr = JSONObject(hdrLine)
                val fname = hdr.optString("name", "file")
                val fsize = hdr.optLong("size", -1)
                val fmime = hdr.optString("mime", FileUtil.mimeFromName(fname))
                if (fsize < 0) throw IOException("missing size for " + fname)

                if (isCancelled(tid)) throw Cancelled()

                val recRef = rec
                val counter = longArrayOf(done)
                val st = start
                val tot = total
                val result = FileUtil.saveReceived(ctx, fname, fmime, fsize,
                        Limited(input, fsize),
                        object : FileUtil.Progress {
                            override fun onBytes(written: Long) {
                                progress(recRef, counter[0] + written, tot, st)
                            }
                        })
                done += fsize
                saved.put(result.optString("uri", result.optString("path", "")))
                progress(rec, done, total, start)
            }

            try { readLine(input) } catch (ignored: Throwable) {}
            closer()

            rec.put("saved", saved)
            val entry = historyEntry(rec, "completed", done, null)
            entry.put("saved", saved)
            finish(tid, "completed", null)
            store.addHistory(entry)
            notifyHistory()
            if (store.notifyComplete()) Notifier.completed(ctx, offer.optString("name", "Device"),
                    files.length(), true)
            toast("Received " + files.length() + " file(s) from " + offer.optString("name", "device"))
        } catch (c: Cancelled) {
            closer()
            val rec = if (id == null) null else active[id]
            val entry = historyEntry(rec, "cancelled", if (rec == null) 0L else rec.optLong("done", 0), "Cancelled")
            finish(id, "cancelled", "Cancelled")
            store.addHistory(entry)
            notifyHistory()
        } catch (e: Exception) {
            closer()
            val rec = if (id == null) null else active[id]
            val msg = if (e.message == null) e.javaClass.simpleName else e.message!!
            val entry = historyEntry(rec, "failed", if (rec == null) 0L else rec.optLong("done", 0), msg)
            finish(id, "failed", msg)
            store.addHistory(entry)
            notifyHistory()
            toast("Receive failed: " + msg)
        }
    }

    // ------------------------------------------------------------- decisions

    fun accept(id: String?) {
        val inc = synchronized(this) { if (id == null) null else incoming[id] }
        if (inc == null) return
        synchronized(inc.lock) { inc.decided = true; inc.accepted = true; inc.lock.tmNotifyAll() }
    }

    fun reject(id: String?) {
        val inc = synchronized(this) { if (id == null) null else incoming[id] }
        if (inc == null) return
        synchronized(inc.lock) { inc.decided = true; inc.accepted = false; inc.lock.tmNotifyAll() }
    }

    fun cancel(id: String?) {
        synchronized(this) { if (id != null) cancelled[id] = true }
        val inc = synchronized(this) { if (id == null) null else incoming[id] }
        if (inc != null) {
            synchronized(inc.lock) { inc.decided = true; inc.accepted = false; inc.lock.tmNotifyAll() }
        }
        try { inc?.closer?.invoke() } catch (ignored: Throwable) {}
    }

    private fun isCancelled(id: String?): Boolean {
        synchronized(this) { return id != null && cancelled[id] == true }
    }

    // ---------------------------------------------------------------- records

    @Synchronized
    fun snapshotActive(): JSONArray {
        val a = JSONArray()
        for (o in active.values) a.put(o)
        return a
    }

    @Synchronized
    fun snapshotIncoming(): JSONArray {
        val a = JSONArray()
        for (inc in incoming.values) a.put(inc.record)
        return a
    }

    private fun newRecord(id: String?, dir: String, peer: String, peerId: String): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", id)
            o.put("dir", dir)
            o.put("peer", peer)
            o.put("peerId", peerId)
            o.put("status", "waiting")
            o.put("done", 0)
            o.put("size", 0)
            o.put("count", 0)
            o.put("speed", 0)
            o.put("eta", -1)
            o.put("time", System.currentTimeMillis())
        } catch (ignored: Exception) {}
        return o
    }

    private fun historyEntry(rec: JSONObject?, status: String, done: Long, error: String?): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", if (rec == null) newId() else rec.optString("id"))
            o.put("dir", if (rec == null) "send" else rec.optString("dir", "send"))
            o.put("peer", if (rec == null) "Device" else rec.optString("peer", "Device"))
            o.put("files", if (rec == null) JSONArray() else rec.optJSONArray("files"))
            o.put("count", if (rec == null) 0 else rec.optInt("count", 0))
            o.put("size", if (rec == null) 0L else rec.optLong("size", 0))
            o.put("status", status)
            o.put("done", done)
            o.put("time", System.currentTimeMillis())
            if (error != null) o.put("error", error)
            if (rec != null && rec.optJSONArray("saved") != null) o.put("saved", rec.optJSONArray("saved"))
        } catch (ignored: Exception) {}
        return o
    }

    private fun finish(id: String?, status: String, error: String?) {
        var rec: JSONObject? = null
        synchronized(this) {
            rec = if (id == null) null else active.remove(id)
            if (id != null) cancelled.remove(id)
        }
        if (rec != null) {
            try {
                rec.put("status", status)
                if (error != null) rec.put("error", error)
            } catch (ignored: Exception) {}
        }
        try { Notifier.cancelProgress(ctx, id) } catch (ignored: Throwable) {}
        notifyTransfers()
        shutdownIfIdle()
    }

    /**
     * If the UI is gone and nothing is transferring any more, close the whole
     * background down: discovery, the receive server and the foreground service.
     */
    private fun shutdownIfIdle() {
        if (!shutdownWhenIdle) return
        synchronized(this) {
            if (!active.isEmpty()) return
            shutdownWhenIdle = false
        }
        try { Discovery.get(ctx).stop() } catch (ignored: Throwable) {}
        try { ctx.stopService(Intent(ctx, TransferService::class.java)) } catch (ignored: Throwable) {}
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager?
            if (nm != null) nm.cancel(Notifier.ID_SERVICE)
        } catch (ignored: Throwable) {}
        stop()
        toast("Transfer finished - Quick Share stopped")
    }

    private fun progress(rec: JSONObject?, done: Long, total: Long, start: Long) {
        if (rec == null) return
        val now = System.currentTimeMillis()
        val last = rec.optLong("_np", 0)
        try { rec.put("done", done) } catch (ignored: Exception) {}
        if (now - last < 180 && done < total) return
        try { rec.put("_np", now) } catch (ignored: Exception) {}
        val elapsed = Math.max(1L, now - start)
        val speed = done * 1000.0 / elapsed
        try {
            rec.put("speed", speed)
            if (speed > 1 && total > done) rec.put("eta", ((total - done) / speed).toLong())
            else rec.put("eta", -1)
        } catch (ignored: Exception) {}
        // Live progress notification. This needs its own, much slower throttle than the
        // in-app figures above. The 180ms gate is right for a panel that redraws smoothly,
        // but re-posting a notification that often restarts its progress-bar animation
        // before it can settle - which reads as the notification constantly refreshing.
        //
        // So: only re-post when the whole-number percentage actually changes, and never
        // more than twice a second. A progress bar shows whole percent anyway, so nothing
        // is lost, and a transfer now posts ~100 times instead of ~5 a second.
        if ("active" == rec.optString("status", "")) {
            val npc = if (total > 0) Math.max(0L, Math.min(100L, done * 100 / total)).toInt() else 0
            val lastN = rec.optLong("_nnt", 0)
            val lastPc = rec.optInt("_npc", -1)
            val finished = total > 0 && done >= total
            if (finished || (npc != lastPc && now - lastN >= 500)) {
                try { rec.put("_nnt", now); rec.put("_npc", npc) } catch (ignored: Exception) {}
                try { Notifier.progress(ctx, rec) } catch (ignored: Throwable) {}
            }
        }
        notifyTransfers()
    }

    // ---------------------------------------------------------------- helpers

    private fun notifyTransfers() {
        val l = listener
        if (l != null) l.onTransfersChanged(snapshotActive())
    }

    private fun notifyHistory() {
        val l = listener
        if (l != null) l.onHistoryChanged(store.history())
    }

    private fun toast(t: String) {
        val l = listener
        if (l != null) l.onToast(t)
    }

    /** Marks the "transfer cancelled" condition distinctly from I/O errors. */
    private class Cancelled : IOException("cancelled")

    /**
     * Reads at most n bytes from the shared stream, then reports EOF.
     * close() is a no-op so the shared connection stays open for the next header.
     */
    private class Limited(input: InputStream, n: Long) : FilterInputStream(input) {
        private var remaining: Long = n
        override fun read(): Int {
            if (remaining <= 0) return -1
            val c = super.read()
            if (c >= 0) remaining--
            return c
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val r = super.read(b, off, Math.min(len.toLong(), remaining).toInt())
            if (r > 0) remaining -= r
            return r
        }

        override fun close() { /* keep the shared stream open */ }
    }
}

@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
private fun Any.tmWait(millis: Long) { (this as java.lang.Object).wait(millis) }

@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
private fun Any.tmNotifyAll() { (this as java.lang.Object).notifyAll() }
