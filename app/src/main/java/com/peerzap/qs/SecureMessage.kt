package com.peerzap.qs

import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom

/**
 * The Quick Share "secure message" envelope.
 *
 * SecureMessage { header_and_body = 1, signature = 2 }
 * HeaderAndBody { header = 1, body = 2 }
 * Header { signature_scheme = 1 (HMAC_SHA256), encryption_scheme = 2 (AES_256_CBC),
 *          iv = 5, public_metadata = 6 }
 *
 * The body is AES-256-CBC/PKCS7 encrypted; the signature is HMAC-SHA256 over the
 * serialized header-and-body. This class is the stateless primitive - sequence
 * numbers and key roles live in the connection layer.
 */
class SecureMessage private constructor() {

    /** Result of decrypting an envelope. */
    class Opened internal constructor(
        @JvmField val plaintext: ByteArray,
        @JvmField val publicMetadata: ByteArray?
    )

    companion object {
        const val SIG_HMAC_SHA256 = 1
        const val ENC_AES_256_CBC = 2

        private val RNG = SecureRandom()

        /**
         * public_metadata for a device-to-device message.
         *
         * The message is GcmMetadata { type = 1, version = 2 } - note the field order,
         * which is the opposite of the "version then type" wording in the protocol
         * notes. Type.DEVICE_TO_DEVICE_MESSAGE is 13, not 1. A real sender writes
         * `08 0d 10 01` here; this code was writing `08 01 10 01`, and because the
         * receiver's own decrypt routine never inspects this field, only the peer
         * noticed - it closed the connection the instant our frames arrived.
         */
        const val GCM_TYPE_DEVICE_TO_DEVICE_MESSAGE = 13
        const val GCM_METADATA_VERSION = 1

        @JvmStatic
        fun d2dPublicMetadata(): ByteArray {
            return Proto.Writer()
                .int32Always(1, GCM_TYPE_DEVICE_TO_DEVICE_MESSAGE.toLong())
                .int32Always(2, GCM_METADATA_VERSION.toLong())
                .toByteArray()
        }

        @JvmStatic
        @Throws(Exception::class)
        fun encrypt(plaintext: ByteArray, encKey: ByteArray, sigKey: ByteArray, publicMetadata: ByteArray?): ByteArray {
            val iv = ByteArray(16)
            RNG.nextBytes(iv)

            val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
            val ciphertext = c.doFinal(plaintext)

            val header = Proto.Writer()
                .int32Always(1, SIG_HMAC_SHA256.toLong())
                .int32Always(2, ENC_AES_256_CBC.toLong())
                .bytes(5, iv)
                .bytes(6, publicMetadata)
                .toByteArray()
            val headerAndBody = Proto.Writer()
                .message(1, header)
                .bytes(2, ciphertext)
                .toByteArray()

            val signature = hmac(sigKey, headerAndBody)
            QsLog.add("envelope", "sending: " + describeHeader(headerAndBody))
            return Proto.Writer().bytes(1, headerAndBody).bytes(2, signature).toByteArray()
        }

        /** A readable dump of a header, for comparing ours with the peer's. */
        @JvmStatic
        fun describeHeader(headerAndBody: ByteArray?): String {
            try {
                val h = QsFrames.subMessage(headerAndBody, 1)
                if (h == null) return "(no header)"
                val iv = QsFrames.subMessage(h, 5)
                val pm = QsFrames.subMessage(h, 6)
                val body = QsFrames.subMessage(headerAndBody, 2)
                return "sig=" + QsFrames.varintField(h, 1, -1) +
                        " enc=" + QsFrames.varintField(h, 2, -1) +
                        " iv=" + (if (iv == null) "absent" else iv.size.toString() + "B") +
                        " pubmeta=" + (if (pm == null) "absent" else QsLog.hex(pm, 16)) +
                        " body=" + (if (body == null) 0 else body.size) + "B"
            } catch (t: Throwable) { return "(unreadable: " + t + ")" }
        }

        @JvmStatic
        @Throws(Exception::class)
        fun decrypt(secureMessage: ByteArray, encKey: ByteArray, sigKey: ByteArray): Opened {
            var headerAndBody: ByteArray? = null
            var signature: ByteArray? = null
            val r = Proto.Reader(secureMessage)
            var f = r.next()
            while (f != null) {
                if (f.number == 1) headerAndBody = f.bytes
                else if (f.number == 2) signature = f.bytes
                f = r.next()
            }
            if (headerAndBody == null || signature == null) throw IllegalStateException("malformed secure message")
            QsLog.add("envelope", "received: " + describeHeader(headerAndBody))

            // verify before decrypting
            val expected = hmac(sigKey, headerAndBody)
            if (!MessageDigestEqual(expected, signature)) throw SecurityException("HMAC verification failed")

            var header: ByteArray? = null
            var body: ByteArray? = null
            val hr = Proto.Reader(headerAndBody)
            f = hr.next()
            while (f != null) {
                if (f.number == 1) header = f.bytes
                else if (f.number == 2) body = f.bytes
                f = hr.next()
            }
            if (header == null || body == null) throw IllegalStateException("malformed header-and-body")

            var iv: ByteArray? = null
            var meta: ByteArray? = null
            val hh = Proto.Reader(header)
            f = hh.next()
            while (f != null) {
                if (f.number == 5) iv = f.bytes
                else if (f.number == 6) meta = f.bytes
                f = hh.next()
            }
            if (iv == null) throw IllegalStateException("no IV")

            val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
            return Opened(c.doFinal(body), meta)
        }

        @Throws(Exception::class)
        private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            return mac.doFinal(data)
        }

        private fun MessageDigestEqual(a: ByteArray?, b: ByteArray?): Boolean {
            return java.security.MessageDigest.isEqual(a, b)
        }
    }
}
