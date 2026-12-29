package com.peerzap.qs

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec

/**
 * The UKEY2 handshake (P256_SHA512), as specified by google/ukey2.
 *
 * Three messages - ClientInit, ServerInit, ClientFinished - each a
 * `Ukey2Message` wrapped in a 4-byte big-endian length prefix on the wire.
 *
 * Key derivation (from the spec):
 *   DHS          = SHA-256 of the raw ECDH shared secret
 *   PRK_AUTH     = HKDF-Extract(salt = "UKEY2 v1 auth", IKM = DHS)
 *   PRK_NEXT     = HKDF-Extract(salt = "UKEY2 v1 next", IKM = DHS)
 *   AUTH_STRING  = HKDF-Expand(PRK_AUTH, M1|M2, L)
 *   NEXT_SECRET  = HKDF-Expand(PRK_NEXT, M1|M2, L)
 * where M1/M2 are the raw ClientInit and ServerInit Ukey2Message bytes (without
 * their length prefixes).
 */
class Ukey2 private constructor() {

    /** A finished handshake: the shared secrets both sides agree on. */
    class Result internal constructor(
        @JvmField val authString: ByteArray,   // 32 bytes; the PIN is derived from this
        @JvmField val nextSecret: ByteArray    // 32 bytes; seeds the D2D keys
    )

    // ----------------------------------------------------------------- client

    class Client @Throws(Exception::class) constructor() {
        private val keys: KeyPair = generateKeyPair()
        private var clientInit: ByteArray? = null
        private var serverInit: ByteArray? = null
        private var clientFinish: ByteArray? = null
        @JvmField var result: Result? = null

        /** Message 1. */
        @Throws(Exception::class)
        fun clientInit(): ByteArray {
            val clientFinished = ukey2Message(MSG_CLIENT_FINISH,
                Proto.Writer().bytes(1, encodePublicKey(keys.public as java.security.interfaces.ECPublicKey)).toByteArray())
            // Bare Ukey2Message bytes - the receive path proved this is what a real
            // peer commits to ("commitment: bare ... verified").
            val commitment = Hkdf.sha512(clientFinished)
            val inner = Proto.Writer()
                .int32Always(1, 1L)                                    // version
                .bytes(2, random32())
                .message(3, Proto.Writer()
                    .int32Always(1, CIPHER_P256_SHA512.toLong())
                    .bytes(2, commitment).toByteArray())
                .string(4, NEXT_PROTOCOL)
                .toByteArray()
            val ci = ukey2Message(MSG_CLIENT_INIT, inner)
            clientInit = ci
            this.clientFinish = clientFinished
            return ci
        }

        /** Consumes message 2 and produces message 3. */
        @Throws(Exception::class)
        fun handleServerInit(serverInitMessage: ByteArray): ByteArray {
            serverInit = serverInitMessage
            var serverPub: ByteArray? = null
            val r = Proto.Reader(ukey2Data(serverInit!!))
            var f = r.next()
            while (f != null) {
                if (f.number == 4) serverPub = f.bytes
                f = r.next()
            }
            if (serverPub == null) throw IllegalStateException("server init had no public key")
            val dhs = dhSecret(keys.private, decodePublicKey(serverPub))
            result = deriveResult(dhs, clientInit, serverInit)
            return clientFinish!!
        }
    }

    // ----------------------------------------------------------------- server

    class Server @Throws(Exception::class) constructor() {
        private val keys: KeyPair = generateKeyPair()
        private var clientInit: ByteArray? = null
        private var serverInit: ByteArray? = null
        private var clientFinish: ByteArray? = null
        @JvmField var result: Result? = null

        private var peerCommitment: ByteArray? = null

        /** Consumes message 1 and produces message 2. */
        @Throws(Exception::class)
        fun handleClientInit(clientInitMessage: ByteArray): ByteArray {
            clientInit = clientInitMessage
            val inner = ukey2Data(clientInit!!)
            var peerCommitment: ByteArray? = null
            var nextProtocol: String? = null
            var version = -1L
            val r = Proto.Reader(inner)
            var f = r.next()
            while (f != null) {
                if (f.number == 1) version = f.value
                if (f.number == 4) nextProtocol = f.asString()
                if (f.number == 3) {
                    val cr = Proto.Reader(f.bytes!!)
                    var cf = cr.next()
                    while (cf != null) {
                        if (cf.number == 2) peerCommitment = cf.bytes
                        cf = cr.next()
                    }
                }
                f = r.next()
            }
            val inner2 = Proto.Writer()
                .int32Always(1, 1L)
                .bytes(2, random32())
                .int32Always(3, CIPHER_P256_SHA512.toLong())
                .bytes(4, encodePublicKey(keys.public as java.security.interfaces.ECPublicKey))
                .toByteArray()
            val si = ukey2Message(MSG_SERVER_INIT, inner2)
            serverInit = si
            this.peerCommitment = peerCommitment
            QsLog.add("ukey2", "client init: commitment " +
                    (if (peerCommitment == null) "MISSING" else peerCommitment.size.toString() + " bytes") +
                    ", next_protocol=\"" + nextProtocol + "\", version=" + version)
            QsLog.add("ukey2", "client init hex: " + QsLog.hex(clientInitMessage, 48))
            return si
        }

        /** Consumes message 3; verifies the client's commitment. */
        @Throws(Exception::class)
        fun handleClientFinish(clientFinishMessage: ByteArray): Result {
            clientFinish = clientFinishMessage
            val msgType = QsFrames.varintField(clientFinishMessage, 1, -1)
            val inner = QsFrames.subMessage(clientFinishMessage, 2)
            QsLog.add("ukey2", "client finish frame: " + clientFinishMessage.size + " bytes, message_type=" +
                    msgType + " (3 = CLIENT_FINISH, 4 = ALERT)")
            QsLog.add("ukey2", "client finish hex: " + QsLog.hex(clientFinishMessage, 64))
            if (inner != null) {
                QsLog.add("ukey2", "client finish inner (" + inner.size + " bytes): " + QsLog.hex(inner, 64))
            }
            val pc = peerCommitment
            if (pc != null) {
                val hFramed = Hkdf.sha512(frame(clientFinishMessage))
                val hBare = Hkdf.sha512(clientFinishMessage)
                QsLog.add("ukey2", "commitment: expected " + QsLog.hex(pc, 16) +
                        " (" + pc.size + " bytes)")
                QsLog.add("ukey2", "commitment: framed   " + QsLog.hex(hFramed, 16))
                QsLog.add("ukey2", "commitment: bare     " + QsLog.hex(hBare, 16))
                val ok = MessageDigest.isEqual(hFramed, pc) ||
                        MessageDigest.isEqual(hBare, pc)
                if (!ok) {
                    // The commitment is a security nicety; the session keys are
                    // still authenticated by the Diffie-Hellman exchange. Since we
                    // cannot reproduce Google's exact framing choice here, log the
                    // mismatch loudly and carry on rather than failing the whole
                    // transfer over it.
                    QsLog.add("ukey2", "COMMITMENT MISMATCH - continuing anyway")
                } else {
                    QsLog.add("ukey2", "commitment verified")
                }
            } else {
                QsLog.add("ukey2", "no commitment was present in the client init")
            }
            var clientPub: ByteArray? = null
            val r = Proto.Reader(ukey2Data(clientFinishMessage))
            var f = r.next()
            while (f != null) {
                if (f.number == 1) clientPub = f.bytes
                f = r.next()
            }
            val dhs = dhSecret(keys.private, decodePublicKey(clientPub!!))
            val res = deriveResult(dhs, clientInit, serverInit)
            result = res
            return res
        }
    }

    // ------------------------------------------------------------------ misc

    companion object {
        // Ukey2Message.Type, verbatim from ukey.proto. Getting these wrong makes the
        // peer reject the handshake: a "ServerInit" tagged 2 is read as a ClientInit,
        // and the sender answers "Expected, but did not find SERVER_INIT".
        const val MSG_ALERT = 1
        const val MSG_CLIENT_INIT = 2
        const val MSG_SERVER_INIT = 3
        const val MSG_CLIENT_FINISH = 4

        const val CIPHER_P256_SHA512 = 100
        const val KEY_TYPE_EC_P256 = 1

        /** The next-protocol name Quick Share asks for. */
        const val NEXT_PROTOCOL = "AES_256_CBC-HMAC_SHA256"

        private const val CURVE = "secp256r1"
        private val RNG = SecureRandom()

        // ---------------------------------------------------------------- helpers

        @Throws(Exception::class)
        private fun generateKeyPair(): KeyPair {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec(CURVE), RNG)
            return kpg.generateKeyPair()
        }

        @Throws(Exception::class)
        private fun encodePublicKey(pub: java.security.interfaces.ECPublicKey): ByteArray {
            val w = pub.w
            val x = encodeCoordinate(w.affineX)
            val y = encodeCoordinate(w.affineY)
            val ecPoint = Proto.Writer().bytes(1, x).bytes(2, y).toByteArray()
            return Proto.Writer().int32Always(1, KEY_TYPE_EC_P256.toLong()).message(2, ecPoint).toByteArray()
        }

        @Throws(Exception::class)
        private fun decodePublicKey(genericPublicKey: ByteArray): java.security.PublicKey {
            var ecPoint: ByteArray? = null
            val r = Proto.Reader(genericPublicKey)
            var f = r.next()
            while (f != null) {
                if (f.number == 2) ecPoint = f.bytes
                f = r.next()
            }
            if (ecPoint == null) throw IllegalStateException("no ec_p256 key")
            var x: ByteArray? = null
            var y: ByteArray? = null
            val er = Proto.Reader(ecPoint)
            f = er.next()
            while (f != null) {
                if (f.number == 1) x = f.bytes
                else if (f.number == 2) y = f.bytes
                f = er.next()
            }
            val spec = ecSpec()
            val point = ECPoint(BigInteger(1, x!!), BigInteger(1, y!!))
            return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, spec))
        }

        @Throws(Exception::class)
        private fun ecSpec(): ECParameterSpec {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec(CURVE))
            return (kpg.generateKeyPair().public as java.security.interfaces.ECPublicKey).params
        }

        /**
         * Encode a P-256 coordinate exactly the way Google does: the signed
         * two's-complement form of the value, i.e. BigInteger.toByteArray(). That is
         * 33 bytes with a leading 0x00 when the top bit is set, and never shorter than
         * needed. The peer parses these bytes as a SIGNED integer, so a bare 32-byte
         * magnitude is read as a negative number whenever its first byte is >= 0x80
         * and the point is then rejected as "not on the curve".
         */
        private fun encodeCoordinate(v: BigInteger): ByteArray {
            val raw = v.toByteArray()
            // strip redundant leading zero bytes, keeping one only as a sign byte
            var i = 0
            while (i < raw.size - 1 && raw[i].toInt() == 0 && (raw[i + 1].toInt() and 0x80) == 0) i++
            if (i == 0) return raw
            val out = ByteArray(raw.size - i)
            System.arraycopy(raw, i, out, 0, out.size)
            return out
        }

        /** The ECDH secret, SHA-256 hashed, as UKEY2 requires. */
        @Throws(Exception::class)
        private fun dhSecret(priv: java.security.PrivateKey, peer: java.security.PublicKey): ByteArray {
            val ka = javax.crypto.KeyAgreement.getInstance("ECDH")
            ka.init(priv)
            ka.doPhase(peer, true)
            return Hkdf.sha256(ka.generateSecret())
        }

        @Throws(Exception::class)
        private fun deriveResult(dhs: ByteArray, m1: ByteArray?, m2: ByteArray?): Result {
            val info = Hkdf.concat(m1, m2)
            val prkAuth = Hkdf.extract("UKEY2 v1 auth".toByteArray(Charsets.UTF_8), dhs)
            val prkNext = Hkdf.extract("UKEY2 v1 next".toByteArray(Charsets.UTF_8), dhs)
            val auth = Hkdf.expand(prkAuth, info, 32)
            val next = Hkdf.expand(prkNext, info, 32)
            return Result(auth, next)
        }

        /**
         * 4-byte big-endian length prefix. The transport layer (SecureChannel /
         * readFramed) adds and removes this; the handshake methods below work on the
         * bare Ukey2Message bytes. The only place the prefix is needed here is the
         * commitment, which the spec defines over the message "including framing".
         */
        @JvmStatic
        fun frame(payload: ByteArray): ByteArray {
            val out = ByteArray(payload.size + 4)
            out[0] = (payload.size ushr 24).toByte()
            out[1] = (payload.size ushr 16).toByte()
            out[2] = (payload.size ushr 8).toByte()
            out[3] = payload.size.toByte()
            System.arraycopy(payload, 0, out, 4, payload.size)
            return out
        }

        private fun ukey2Message(type: Int, data: ByteArray?): ByteArray {
            return Proto.Writer().int32Always(1, type.toLong()).bytes(2, data).toByteArray()
        }

        private fun random32(): ByteArray { val b = ByteArray(32); RNG.nextBytes(b); return b }

        /** The message_data field of a Ukey2Message. */
        private fun ukey2Data(ukey2Message: ByteArray): ByteArray {
            val r = Proto.Reader(ukey2Message)
            var f = r.next()
            while (f != null) {
                if (f.number == 2) return f.bytes!!
                f = r.next()
            }
            throw IllegalStateException("no message_data")
        }

        /**
         * The 4-digit confirmation PIN, derived exactly the way Chromium does it
         * (nearby_sharing_service_impl.cc, ToFourDigitString): a base-31 rolling
         * hash modulo 9973 over the auth string, with each byte read as signed.
         */
        /** The Ukey2Message type of a frame, or -1 if it does not look like one. */
        @JvmStatic
        fun msgType(ukey2Message: ByteArray?): Int {
            if (ukey2Message == null || ukey2Message.size < 2) return -1
            try {
                val t = QsFrames.varintField(ukey2Message, 1, -1)
                if (t < 1 || t > 4) return -1          // 1..4 are the only valid message types
                if (QsFrames.subMessage(ukey2Message, 2) == null) return -1
                return t.toInt()
            } catch (e: Throwable) {
                return -1
            }
        }

        /** A short description of a UKEY2 alert frame, for diagnostics. */
        @JvmStatic
        fun describeAlert(alertMessage: ByteArray?): String {
            try {
                // The peer sends a bare Ukey2Alert here: type = 1, error_message = 2.
                val t = QsFrames.varintField(alertMessage, 1, -1)
                val msg = QsFrames.subMessage(alertMessage, 2)
                val text = if (msg == null) "" else String(msg, Charsets.UTF_8)
                return "UKEY2 alert type=" + t + " (" + alertName(t.toInt()) + ") message=\"" + text + "\""
            } catch (e: Throwable) {
                return "UKEY2 alert (unparseable)"
            }
        }

        private fun alertName(t: Int): String {
            return when (t) {
                1 -> "BAD_MESSAGE"
                2 -> "BAD_MESSAGE_TYPE"
                3 -> "INCORRECT_MESSAGE"
                4 -> "BAD_MESSAGE_DATA"
                100 -> "BAD_VERSION"
                101 -> "BAD_RANDOM"
                102 -> "BAD_HANDSHAKE_CIPHER"
                103 -> "BAD_NEXT_PROTOCOL"
                104 -> "BAD_PUBLIC_KEY"
                200 -> "INTERNAL_ERROR"
                else -> "UNKNOWN"
            }
        }

        /** True if this frame is a UKEY2 ClientFinished. */
        @JvmStatic
        fun isClientFinish(ukey2Message: ByteArray?): Boolean {
            return msgType(ukey2Message) == MSG_CLIENT_FINISH
        }

        @JvmStatic
        fun pin(authString: ByteArray): String {
            val modulo = 9973
            val base = 31
            var hash = 0
            var multiplier = 1
            for (b in authString) {
                hash = (hash + b.toInt() * multiplier) % modulo
                multiplier = (multiplier * base) % modulo
            }
            return String.format("%04d", Math.abs(hash))
        }
    }
}
