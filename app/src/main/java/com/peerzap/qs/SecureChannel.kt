package com.peerzap.qs

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * A framed, encrypted channel: every message after the handshake is a
 * DeviceToDeviceMessage { message = 1, sequence_number = 2 } sealed in a
 * SecureMessage envelope, with a 4-byte big-endian length prefix on the socket.
 * Sequence numbers start at 1 and are per-direction.
 */
class SecureChannel(
    private val `in`: InputStream,
    private val out: OutputStream,
    private val keys: D2DKeys?
) {

    private var sendSeq = 0
    private var recvSeq = 0

    @Synchronized
    @Throws(Exception::class)
    fun send(offlineFrame: ByteArray) {
        sendSeq++
        val d2d = Proto.Writer()
            .bytes(1, offlineFrame)
            .int32Always(2, sendSeq.toLong())
            .toByteArray()
        val envelope = SecureMessage.encrypt(d2d, keys!!.encryptKey, keys!!.sendHmacKey,
            SecureMessage.d2dPublicMetadata())
        writeFramed(envelope)
    }

    @Throws(Exception::class)
    fun receive(): ByteArray? {
        val envelope = readFramed() ?: return null
        val opened = SecureMessage.decrypt(envelope, keys!!.decryptKey, keys!!.receiveHmacKey)
        val seq = QsFrames.varintField(opened.plaintext, 2, -1)
        if (seq != (recvSeq + 1).toLong()) {
            throw IOException("out-of-order sequence: expected " + (recvSeq + 1) + " got " + seq)
        }
        recvSeq++
        return QsFrames.subMessage(opened.plaintext, 1)
    }

    // --------------------------------------------------------- plain framing

    @Throws(IOException::class)
    fun writeFramed(payload: ByteArray) {
        out.write((payload.size ushr 24) and 0xFF)
        out.write((payload.size ushr 16) and 0xFF)
        out.write((payload.size ushr 8) and 0xFF)
        out.write(payload.size and 0xFF)
        out.write(payload)
        out.flush()
    }

    /** Returns null at a clean end of stream. */
    @Throws(IOException::class)
    fun readFramed(): ByteArray? {
        val d = DataInputStream(`in`)
        val len: Int
        try { len = d.readInt() } catch (e: EOFException) { return null }
        if (len < 0 || len > 32 * 1024 * 1024) throw IOException("bad frame length " + len)
        val buf = ByteArray(len)
        d.readFully(buf)
        return buf
    }
}
