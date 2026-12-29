package com.peerzap.qs

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A Quick Share receiver: binds a TCP port, completes the UKEY2 handshake with
 * an incoming stock-Quick-Share sender, then streams the offered files to disk.
 *
 * The transport and crypto layers are covered by JVM tests; the sharing FSM
 * below is written from the protocol spec and needs a real peer to confirm.
 */
class QsReceiver(
    private val listener: Listener,
    private val outDir: File
) {

    interface Listener {
        /** Called on a worker thread; return true to accept the transfer. */
        fun onConsent(peerName: String, files: List<QsFrames.FileMeta>, pin: String): Boolean
        fun onProgress(done: Long, total: Long, currentFile: String)
        fun onFileSaved(file: File)
        fun onFinished(summary: String)
        fun onError(message: String)
    }

    private var server: ServerSocket? = null
    private val pool: ExecutorService = Executors.newCachedThreadPool()
    private val running = AtomicBoolean(false)

    @Volatile
    private var localName: String = "Android"

    fun setLocalName(name: String) { localName = name }

    /** The peer's address on this connection, for name caching. */
    fun peerAddress(): String? = peerAddr

    @Volatile
    private var peerAddr: String? = null

    /** Binds an ephemeral port and starts accepting. Returns the port. */
    @Throws(IOException::class)
    fun start(): Int {
        val s = ServerSocket(0)
        server = s
        QsLog.add("listen", "bound TCP server on 0.0.0.0:" + s.localPort)
        running.set(true)
        pool.execute(Runnable { acceptLoop() })
        return s.localPort
    }

    fun port(): Int = if (server == null) -1 else server!!.localPort

    private val payloadIds = AtomicLong(1000)
    private fun nextPayloadId(): Long = payloadIds.incrementAndGet()

    @Volatile
    private var keepAliveRunning: Boolean = false
    private var keepAliveThread: Thread? = null

    /** Android sends a keep-alive every 10s and drops the peer if we do not. */
    private fun startKeepAlive(sec: SecureChannel) {
        keepAliveRunning = true
        keepAliveThread = Thread(Runnable {
            var seq = 0L
            while (keepAliveRunning) {
                try {
                    Thread.sleep(10000)
                    if (!keepAliveRunning) break
                    sec.send(QsFrames.keepAlive(false, seq++))
                    QsLog.add("send", "keep-alive seq=" + (seq - 1))
                } catch (e: InterruptedException) { return@Runnable }
                catch (e: Exception) { return@Runnable }
            }
        })
        keepAliveThread!!.setDaemon(true)
        keepAliveThread!!.start()
    }

    private fun stopKeepAlive() {
        keepAliveRunning = false
        if (keepAliveThread != null) keepAliveThread!!.interrupt()
    }

    fun stop() {
        running.set(false)
        try { if (server != null) server!!.close() } catch (ignored: IOException) {}
        pool.shutdownNow()
    }

    private fun acceptLoop() {
        QsLog.add("listen", "accept loop started")
        while (running.get()) {
            try {
                val s = server!!.accept()
                QsLog.add("listen", "incoming from " + s.remoteSocketAddress)
                val sock = s
                pool.execute(Runnable { session(sock) })
            } catch (e: IOException) {
                if (!running.get() || server == null || server!!.isClosed) return
                // a transient accept failure must not kill the listener
                QsLog.add("listen", "accept failed: " + e.message + " (continuing)")
            }
        }
    }

    // ------------------------------------------------------------------ session

    private fun session(socket: Socket) {
        try {
            val ra = socket.inetAddress
            if (ra != null) peerAddr = ra.hostAddress
        } catch (ignored: Throwable) {}
        var peer = "Unknown device"
        QsLog.add("session", "accepted TCP connection from " + socket.remoteSocketAddress)
        try {
            socket.tcpNoDelay = true
            val ch = SecureChannel(socket.getInputStream(), socket.getOutputStream(), null)

            // 1. plaintext CONNECTION_REQUEST
            val req = ch.readFramed()
            QsLog.add("recv", "connection request " + (if (req == null) "-> end of stream"
                    else req.size.toString() + " bytes  " + QsLog.hex(req, 24)))
            if (req != null) {
                val v1 = QsFrames.subMessage(req, 2)
                val cr = if (v1 == null) null else QsFrames.subMessage(v1, 2)
                if (cr != null) {
                    // The readable device name lives in endpoint_info (field 6), not
                    // in endpoint_name (field 2) - reading field 2 gives binary junk.
                    // endpoint_info is: 1 byte flags | 16 bytes identity |
                    // 1 byte name length | UTF-8 name.
                    var name: String? = null
                    val info = QsFrames.subMessage(cr, 6)
                    if (info != null && info.size >= 18) {
                        val len = info[17].toInt() and 0xFF
                        if (info.size >= 18 + len) {
                            name = String(info, 18, len, java.nio.charset.StandardCharsets.UTF_8)
                        }
                    }
                    if (name == null || name.trim().isEmpty()) {
                        val alt = QsFrames.stringField(cr, 2)
                        if (alt != null && isPrintable(alt)) name = alt
                    }
                    if (name != null && !name.trim().isEmpty()) peer = name.trim()
                    QsLog.add("peer", "name=\"" + peer + "\"")
                }
            }

            // 2. UKEY2
            val ukey = Ukey2.Server()
            val clientInit = ch.readFramed()
            QsLog.add("recv", "ukey2 client init " + (if (clientInit == null) "-> end of stream"
                    else clientInit.size.toString() + " bytes"))
            if (clientInit == null) throw IOException("no ClientInit")
            val serverInit = ukey.handleClientInit(clientInit)
            ch.writeFramed(serverInit)
            QsLog.add("send", "ukey2 server init " + serverInit.size + " bytes")
            // Do not assume the frame right after ServerInit is the ClientFinished.
            // Stock senders do not always send the handshake frames in the order
            // the spec describes, so classify each frame by its UKEY2 message type
            // and skip anything that is not a ClientFinish.
            var clientFinish: ByteArray? = null
            var i = 0
            while (i < 6 && clientFinish == null) {
                val f = ch.readFramed()
                if (f == null) break
                val t = Ukey2.msgType(f)
                QsLog.add("recv", "handshake frame " + f.size + " bytes, ukey2 type=" + t +
                        (if (t == Ukey2.MSG_ALERT) " (ALERT)" else "") +
                        "  " + QsLog.hex(f, 40))
                if (t == Ukey2.MSG_CLIENT_FINISH) {
                    clientFinish = f
                } else if (t == Ukey2.MSG_ALERT) {
                    QsLog.add("ukey2", Ukey2.describeAlert(f))
                    break
                } else {
                    QsLog.add("ukey2", "skipping a non-ClientFinished handshake frame")
                }
                i++
            }
            if (clientFinish == null) throw IOException("no UKEY2 ClientFinished arrived")
            QsLog.add("recv", "ukey2 client finish " + clientFinish.size + " bytes")
            ukey.handleClientFinish(clientFinish)
            QsLog.add("handshake", "key exchange complete")

            val keys = D2DKeys.from(ukey.result!!, true)
            val pin = Ukey2.pin(ukey.result!!.authString)
            QsLog.add("handshake", "confirmation PIN " + pin)

            // 3. a plaintext connection response goes each way
            ch.writeFramed(QsFrames.connectionResponse(1))
            QsLog.add("send", "connection response (accept)")
            try {
                socket.soTimeout = 6000
                val theirResponse = ch.readFramed()
                QsLog.add("recv", "their connection response " +
                        (if (theirResponse == null) "-> end of stream" else theirResponse.size.toString() + " bytes"))
            } catch (ignored: java.net.SocketTimeoutException) {
                QsLog.add("recv", "no connection response within 6s, carrying on")
            } finally {
                socket.soTimeout = 0
            }

            // 4. everything from here is encrypted
            val sec = SecureChannel(socket.getInputStream(), socket.getOutputStream(), keys)
            startKeepAlive(sec)
            QsLog.add("encrypted", "switched to the encrypted layer")
            // Bada's receiver runs the bandwidth-upgrade exchange BEFORE the
            // sharing negotiation: a stock sender solicits an upgrade as soon as
            // the encrypted channel is up, and answering the paired-key frame
            // first makes it hang up. Give the peer a moment to make its offer,
            // decline it (we only run one Wi-Fi LAN socket), then negotiate.
            // Bada's order, verbatim: after the handshake the receiver sends its
            // paired-key frame IMMEDIATELY. runServerUpgradeIfAvailable returns
            // without waiting when no upgrade medium is available, and only then
            // does startNegotiation() emit the frame. Waiting for the peer's frame
            // first (a previous round's invention) made the sender hang up sooner.
            // The upgrade exchange, when the sender does solicit one, is handled
            // inside the receive loop below.
            sendBytes(sec, nextPayloadId(), QsFrames.pairedKeyEncryption())
            receiveLoop(sec, peer, pin, null, false)
            stopKeepAlive()

        } catch (e: Exception) {
            QsLog.add("error", e.javaClass.simpleName + ": " + e.message)
            listener.onError("Quick Share session ended: " + e.message)
        } finally {
            QsLog.add("session", "connection closed")
            try { socket.close() } catch (ignored: IOException) {}
        }
    }

    @Throws(Exception::class)
    private fun receiveLoop(sec: SecureChannel, peer: String, pin: String, pending: ByteArray?,
                            peerPkeAlreadyAnswered: Boolean) {
        val loopStart = System.currentTimeMillis()
        val byteBuffers = HashMap<Long, ByteArrayOutputStream>()
        val fileStreams = HashMap<Long, FileOutputStream>()
        val fileTargets = HashMap<Long, File>()
        val fileWritten = HashMap<Long, Long>()
        var totalBytes = 0L
        var doneBytes = 0L
        var fileCount = 0
        var consented = false
        var offered: List<QsFrames.FileMeta> = ArrayList<QsFrames.FileMeta>()
        val expectedPayloads = HashSet<Long>()
        val completedPayloads = HashSet<Long>()
        var pendingFrame = pending

        while (true) {
            val frame: ByteArray? = if (pendingFrame != null) {
                val f = pendingFrame
                pendingFrame = null
                f
            } else {
                try { sec.receive() }
                catch (ex: Exception) {
                    QsLog.add("recv", "read failed: " + ex.javaClass.simpleName + ": " + ex.message)
                    throw ex
                }
            }
            if (frame == null) { QsLog.add("recv", "peer closed the connection (EOF)"); break }

            val v1 = QsFrames.subMessage(frame, 2)
            if (v1 == null) {
                QsLog.add("recv", "encrypted frame with no v1 body: " + QsLog.hex(frame, 24))
                continue
            }
            val type = QsFrames.varintField(v1, 1, -1)

            if (type == QsFrames.T_DISCONNECTION.toLong()) {
                val d = QsFrames.parseDisconnection(frame)
                QsLog.add("recv", "disconnection requestSafe=" + (d != null && d.requestSafe) +
                        " ackSafe=" + (d != null && d.ackSafe))
                if (d != null && d.requestSafe) {
                    try { sec.send(QsFrames.disconnection(false, true)) } catch (ignored: Exception) {}
                }
                break
            }
            if (QsFrames.isKeepAlive(frame)) { QsLog.add("recv", "keep-alive"); continue }

            if (QsFrames.isBandwidthUpgrade(frame)) {
                val ev = QsFrames.upgradeEvent(frame)
                QsLog.add("recv", "bandwidth upgrade frame, event=" + ev +
                        " (7 = PATH_REQUEST, 5 = FAILURE)")
                if (ev != QsFrames.UPGRADE_FAILURE) {
                    // We only run a single Wi-Fi LAN socket, so decline politely
                    // rather than leaving the sender waiting.
                    try {
                        sec.send(QsFrames.upgradeFailure(5))   // WIFI_LAN
                        QsLog.add("send", "bandwidth upgrade failure (staying on Wi-Fi LAN)")
                    } catch (ignored: Exception) {}
                }
                continue
            }

            if (type != QsFrames.T_PAYLOAD_TRANSFER.toLong()) {
                QsLog.add("recv", "offline frame type " + type + " (ignored)")
                continue
            }

            val p = QsFrames.parsePayload(frame)
            if (p == null) {
                QsLog.add("recv", "payload frame did not parse: " + QsLog.hex(frame, 32))
                continue
            }
            QsLog.add("recv", "payload id=" + p.id + " packet=" + p.packetType + " type=" + p.type +
                    " off=" + p.offset + " len=" + (if (p.body == null) 0 else p.body!!.size) +
                    " flags=" + p.flags)

            if (p.type == QsFrames.PAYLOAD_BYTES) {
                var buf = byteBuffers[p.id]
                if (buf == null) { buf = ByteArrayOutputStream(); byteBuffers.put(p.id, buf) }
                if (p.body != null) buf.write(p.body!!)
                if (p.isLast()) {
                    val message = buf.toByteArray()
                    byteBuffers.remove(p.id)
                    val st = QsFrames.sharingType(message)
                    QsLog.add("recv", "bytes payload id=" + p.id + " sharing type " + st +
                            " (" + message.size + " bytes)")
                    if (st == QsFrames.S_INTRODUCTION) {
                        val files = QsFrames.parseIntroduction(message)
                        offered = files ?: ArrayList<QsFrames.FileMeta>()
                        for (m in offered) {
                            if (m.size > 0) totalBytes += m.size
                            if (m.payloadId != 0L) expectedPayloads.add(m.payloadId)
                        }
                        QsLog.add("intro", "offered " + offered.size + " file(s) from " + peer)
                        consented = listener.onConsent(peer, offered, pin)
                        sendBytes(sec, nextPayloadId(),
                            QsFrames.sharingResponse(if (consented) 1 else 2, offered))
                        if (!consented) break
                    } else if (st == QsFrames.S_PAIRED_KEY_ENCRYPTION) {
                        if (peerPkeAlreadyAnswered) {
                            QsLog.add("recv", "peer's paired-key frame (already answered)")
                        } else {
                            sendBytes(sec, nextPayloadId(), QsFrames.pairedKeyResult(3))
                        }
                    } else if (st == QsFrames.S_PAIRED_KEY_RESULT) {
                        // informational; the sender proceeds regardless
                    } else if (st == QsFrames.S_RESPONSE) {
                        // Samsung sends a preemptive RESPONSE after the introduction;
                        // ACCEPT/UNKNOWN just means it is declaring readiness
                    }
                }
                continue
            }

            if (p.type == QsFrames.PAYLOAD_FILE) {
                var fos = fileStreams[p.id]
                if (fos == null) {
                    var meta: QsFrames.FileMeta? = null
                    for (m in offered) if (m.payloadId == p.id) meta = m
                    val name = if (meta != null && meta.name != null) meta.name!!
                        else (if (p.fileName != null) p.fileName!! else "received-" + p.id + ".bin")
                    val target = uniqueTarget(safeName(name))
                    fos = FileOutputStream(target)
                    fileStreams.put(p.id, fos)
                    fileTargets.put(p.id, target)
                    fileWritten.put(p.id, 0L)
                    fileCount++
                }
                if (p.body != null) {
                    fos.write(p.body!!)
                    doneBytes += p.body!!.size
                    fileWritten.put(p.id, fileWritten[p.id]!! + p.body!!.size)
                }
                listener.onProgress(doneBytes, totalBytes, fileTargets[p.id]!!.name)
                if (p.isLast()) {
                    fos.close()
                    fileStreams.remove(p.id)
                    val done = fileTargets[p.id]!!
                    var announced = 0L
                    for (m in offered) if (m.payloadId == p.id) announced = m.size
                    QsLog.add("file", "saved " + done.name + " (" + done.length() + " bytes)" +
                            (if (announced > 0 && announced != done.length())
                                " - ANNOUNCED " + announced + ", SHORT BY " +
                                        (announced - done.length()) else ""))
                    listener.onFileSaved(done)
                    completedPayloads.add(p.id)
                    if (!expectedPayloads.isEmpty() &&
                        completedPayloads.containsAll(expectedPayloads)) {
                        // Every announced file has arrived. Bada's receiver sends a
                        // Disconnection and closes here; without it both sides wait
                        // each other out for the full keep-alive timeout.
                        QsLog.add("session", "all announced payloads received - disconnecting")
                        try {
                            sec.send(QsFrames.disconnection(true, false))
                            QsLog.add("send", "disconnection (all files received)")
                        } catch (ignored: Exception) {}
                        break
                    }
                }
            }
        }

        QsLog.add("session", "receive loop ended after " + (System.currentTimeMillis() - loopStart) +
                "ms in the encrypted phase")
        stopKeepAlive()
        for (f in fileStreams.values) try { f.close() } catch (ignored: IOException) {}
        // we advertised safe_to_disconnect_version = 1, so One UI enforces the
        // handshake: ask it to drain before we close
        try {
            sec.send(QsFrames.disconnection(true, false))
            QsLog.add("send", "disconnection (requesting safe disconnect)")
        } catch (ignored: Exception) {}
        if (consented && fileCount > 0) {
            listener.onFinished("Received " + fileCount + " file(s) from " + peer)
        }
    }

    @Throws(Exception::class)
    private fun sendBytes(sec: SecureChannel, id: Long, message: ByteArray) {
        QsLog.add("send", "bytes payload id=" + id + " sharing type " +
                QsFrames.sharingType(message) + " (" + message.size + " bytes)")
        sec.send(QsFrames.payloadFrame(id, QsFrames.PAYLOAD_BYTES, message.size.toLong(), null, 0, 0, message))
        // Android sends the whole message then an empty LAST_CHUNK frame
        sec.send(QsFrames.payloadFrame(id, QsFrames.PAYLOAD_BYTES, message.size.toLong(), null,
            message.size.toLong(), QsFrames.FLAG_LAST_CHUNK, ByteArray(0)))
    }

    /** True if a string looks like a real device name rather than binary junk. */
    private fun safeName(name: String): String {
        val base = File(name).name
        val sb = StringBuilder()
        for (c in base.toCharArray()) sb.append(if (c == '/' || c == '\\' || c == '\u0000') '_' else c)
        if (sb.length == 0) sb.append("received.bin")
        return sb.toString()
    }

    private fun uniqueTarget(name: String): File {
        var f = File(outDir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        for (i in 2 until 10000) {
            f = File(outDir, stem + " (" + i + ")" + ext)
            if (!f.exists()) return f
        }
        return f
    }

    companion object {
        private fun isPrintable(s: String?): Boolean {
            if (s == null || s.isEmpty()) return false
            for (i in 0 until s.length) {
                val c = s[i]
                if (c < ' ' && c != '\t') return false
            }
            return true
        }
    }
}
