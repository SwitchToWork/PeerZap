package com.peerzap.qs

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Sends files to a stock Google Quick Share receiver over Wi-Fi LAN.
 *
 * The mirror of [QsReceiver]: connects as the UKEY2 client, completes the
 * handshake and paired-key exchange, offers the files with an IntroductionFrame,
 * waits for the peer's ACCEPT, then streams each file as FILE payload chunks with
 * the split LAST_CHUNK terminator Android expects.
 */
class QsSender(
    private val host: String,
    private val port: Int,
    private val localName: String,
    private val localEndpointId: String,
    private val localEndpointInfo: ByteArray?,
    private val files: List<Entry>,
    private val listener: Listener
) {

    interface Listener {
        fun onProgress(done: Long, total: Long, currentFile: String)
        fun onDone(summary: String)
        fun onError(message: String)
    }

    /** One file to offer. */
    fun peerName(): String? = peerName

    class Entry(
        @JvmField val file: File,
        @JvmField val name: String,
        @JvmField val mimeType: String?
    ) {
        fun size(): Long = file.length()
    }

    /** The peer's real name, when its response carried one. */
    @Volatile
    private var peerName: String? = null

    /** Runs the whole send on a worker thread. */
    fun start() {
        val t = Thread(Runnable {
            try { send() }
            catch (e: Exception) {
                QsLog.add("error", e.javaClass.simpleName + ": " + e.message)
                listener.onError("Send failed: " + e.message)
            }
        }, "qs-send")
        t.isDaemon = true
        t.start()
    }

    @Throws(Exception::class)
    private fun send() {
        val socket = Socket()
        QsLog.add("send", "connecting to " + host + ":" + port)
        socket.connect(InetSocketAddress(host, port), 8000)
        socket.tcpNoDelay = true
        socket.soTimeout = 15000

        val ch = SecureChannel(socket.getInputStream(), socket.getOutputStream(), null)

        // 1. connection request
        ch.writeFramed(QsFrames.connectionRequest(localEndpointId, localName, localEndpointInfo))
        QsLog.add("send", "connection request sent")

        // 2. UKEY2 as the client
        val ukey = Ukey2.Client()
        ch.writeFramed(ukey.clientInit())
        val serverInit = ch.readFramed()
        if (serverInit == null) throw IOException("no ServerInit")
        QsLog.add("recv", "ukey2 server init " + serverInit.size + " bytes, type=" +
                Ukey2.msgType(serverInit))
        ch.writeFramed(ukey.handleServerInit(serverInit))
        QsLog.add("handshake", "key exchange complete, PIN " + Ukey2.pin(ukey.result!!.authString))

        // 3. connection response: send first, then read (Bada's note - reading first
        //    deadlocks both peers until one times out)
        ch.writeFramed(QsFrames.connectionResponse(1))
        val theirResponse = ch.readFramed()
        QsLog.add("recv", "their connection response " +
                (if (theirResponse == null) "none" else theirResponse.size.toString() + " bytes"))
        // their endpoint_info may be in the response - if it is, we learn the real
        // name without waiting for a transfer in the other direction
        try {
            val v1 = if (theirResponse == null) null else QsFrames.subMessage(theirResponse, 1)
            val info = if (v1 == null) null else QsFrames.subMessage(v1, 6)
            if (info != null && info.size >= 18) {
                val len = info[17].toInt() and 0xFF
                if (len > 0 && info.size >= 18 + len) {
                    val n = String(info, 18, len, StandardCharsets.UTF_8).trim()
                    var printable = !n.isEmpty()
                    var i = 0
                    while (printable && i < n.length) {
                        val c = n[i]
                        if (c < ' ' || c == '\u007F') printable = false
                        i++
                    }
                    if (printable) {
                        peerName = n
                        QsLog.add("peer", "name from their response=\"" + n + "\"")
                    }
                }
            }
        } catch (ignored: Throwable) {}

        // 4. the encrypted layer. The client encrypts with the CLIENT key.
        val sec = SecureChannel(socket.getInputStream(), socket.getOutputStream(),
            D2DKeys.from(ukey.result!!, false))
        QsLog.add("encrypted", "switched to the encrypted layer")

        // 5. paired-key exchange
        sendBytes(sec, nextId(), QsFrames.pairedKeyEncryption())
        receiveUntil(sec, QsFrames.S_PAIRED_KEY_ENCRYPTION, "paired key encryption")
        sendBytes(sec, nextId(), QsFrames.pairedKeyResult(3))
        receiveUntil(sec, QsFrames.S_PAIRED_KEY_RESULT, "paired key result")

        // 6. offer the files
        val metas = ArrayList<QsFrames.FileMeta>()
        var total = 0L
        for (e in files) {
            val m = QsFrames.FileMeta()
            m.name = e.name
            m.size = e.size()
            m.mimeType = e.mimeType
            m.payloadId = nextId()
            metas.add(m)
            total += m.size
        }
        sendBytes(sec, nextId(), QsFrames.introduction(metas))
        QsLog.add("send", "introduction sent, " + metas.size + " file(s)")

        // 7. wait for the peer to accept
        var status = -1
        for (i in 0 until 40) {
            if (status >= 0) break
            val frame = sec.receive()
            if (frame == null) throw IOException("peer closed before accepting")
            if (handleNonPayload(sec, frame)) continue
            val p = QsFrames.parsePayload(frame)
            if (p == null) continue
            // the response arrives as a BYTES payload; buffer its two frames
            if (p.type == QsFrames.PAYLOAD_BYTES) {
                val msg = collect(sec, frame, p)
                if (msg != null) status = QsFrames.sharingResponseStatus(msg)
            }
        }
        if (status != 1) throw IOException("peer did not accept (status " + status + ")")
        QsLog.add("recv", "peer accepted the transfer")

        // 8. stream the files
        var done = 0L
        val buf = ByteArray(CHUNK)
        for (i in 0 until metas.size) {
            val m = metas[i]
            val f = files[i].file
            val ins = FileInputStream(f)
            var off = 0L
            var n = ins.read(buf)
            while (n > 0) {
                val body = ByteArray(n)
                System.arraycopy(buf, 0, body, 0, n)
                sec.send(QsFrames.payloadFrame(m.payloadId, QsFrames.PAYLOAD_FILE, m.size,
                    m.name, off, 0, body))
                off += n
                done += n
                listener.onProgress(done, total, m.name!!)
                n = ins.read(buf)
            }
            ins.close()
            // the split terminator: an empty LAST_CHUNK at offset == size
            sec.send(QsFrames.payloadFrame(m.payloadId, QsFrames.PAYLOAD_FILE, m.size,
                m.name, off, QsFrames.FLAG_LAST_CHUNK, ByteArray(0)))
            QsLog.add("send", "sent " + m.name + " (" + off + " bytes)")
        }

        // 9. teardown.
        //
        // This used to send the safe-disconnect request and close the socket in the very next
        // statement. The protocol is a two-way handshake - we ask, the peer answers with
        // ack_safe_to_disconnect - and our own receiver implements the answering half. By not
        // waiting, we hung up while the peer was still finalising a multi-megabyte file, and
        // it reported "Couldn't receive file" even though every byte had arrived.
        //
        // So: ask, then give the peer a short window to acknowledge (and to finish writing)
        // before closing. Any inbound frame counts as evidence it is still working; we keep
        // reading until the ack arrives or the window closes.
        try { sec.send(QsFrames.disconnection(true, false)) } catch (ignored: Exception) {}
        try { socket.soTimeout = 1200 } catch (ignored: Throwable) {}
        val deadline = System.currentTimeMillis() + 6000
        var acked = false
        while (!acked && System.currentTimeMillis() < deadline) {
            var frame: ByteArray? = null
            try { frame = sec.receive() } catch (e: Exception) { break }
            if (frame == null) break                       // peer closed first - fine
            val d = QsFrames.parseDisconnection(frame)
            if (d != null) {
                acked = true
                QsLog.add("send", "peer acknowledged the disconnect")
            }
        }
        try { socket.close() } catch (ignored: IOException) {}
        QsLog.add("send", if (acked) "disconnect acknowledged" else "no disconnect ack (timed out)")
        listener.onDone("Sent " + metas.size + " file(s) to " + host)
    }

    // ---------------------------------------------------------------- helpers

    private fun nextId(): Long = 1000L + (idCounter++)
    private var idCounter = 0

    @Throws(Exception::class)
    private fun sendBytes(sec: SecureChannel, id: Long, message: ByteArray) {
        sec.send(QsFrames.payloadFrame(id, QsFrames.PAYLOAD_BYTES, message.size.toLong(), null, 0, 0, message))
        sec.send(QsFrames.payloadFrame(id, QsFrames.PAYLOAD_BYTES, message.size.toLong(), null,
            message.size.toLong(), QsFrames.FLAG_LAST_CHUNK, ByteArray(0)))
    }

    /** Waits for a BYTES payload carrying the given sharing frame type. */
    @Throws(Exception::class)
    private fun receiveUntil(sec: SecureChannel, sharingType: Int, what: String) {
        for (i in 0 until 40) {
            val frame = sec.receive()
            if (frame == null) throw IOException("peer closed while waiting for " + what)
            if (handleNonPayload(sec, frame)) continue
            val p = QsFrames.parsePayload(frame)
            if (p == null || p.type != QsFrames.PAYLOAD_BYTES) continue
            val msg = collect(sec, frame, p)
            if (msg != null && QsFrames.sharingType(msg) == sharingType) {
                QsLog.add("recv", what + " received")
                return
            }
        }
        throw IOException("never received " + what)
    }

    /** Assembles a BYTES payload from its data frame plus the LAST_CHUNK terminator. */
    @Throws(Exception::class)
    @Suppress("UNUSED_PARAMETER")
    private fun collect(sec: SecureChannel, firstFrame: ByteArray, first: QsFrames.Payload): ByteArray? {
        val buf = ByteArrayOutputStream()
        if (first.body != null) buf.write(first.body!!)
        if (first.isLast()) return buf.toByteArray()
        for (i in 0 until 20) {
            val frame = sec.receive()
            if (frame == null) return null
            if (handleNonPayload(sec, frame)) continue
            val p = QsFrames.parsePayload(frame)
            if (p == null || p.id != first.id) continue
            if (p.body != null) buf.write(p.body!!)
            if (p.isLast()) return buf.toByteArray()
        }
        return null
    }

    /** Answers keep-alives and declines bandwidth upgrades. Returns true if handled. */
    @Throws(Exception::class)
    private fun handleNonPayload(sec: SecureChannel, frame: ByteArray): Boolean {
        if (QsFrames.isKeepAlive(frame)) { QsLog.add("recv", "keep-alive"); return true }
        if (QsFrames.isBandwidthUpgrade(frame)) {
            QsLog.add("recv", "bandwidth upgrade, event=" + QsFrames.upgradeEvent(frame))
            try { sec.send(QsFrames.upgradeFailure(5)) } catch (ignored: Exception) {}
            return true
        }
        if (QsFrames.parseDisconnection(frame) != null) {
            QsLog.add("recv", "disconnection")
            return true
        }
        return false
    }

    companion object {
        private const val CHUNK = 512 * 1024
    }
}
