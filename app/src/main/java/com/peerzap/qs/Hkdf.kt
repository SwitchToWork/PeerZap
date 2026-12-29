package com.peerzap.qs

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** HKDF-SHA256 (RFC 5869) built directly on javax.crypto.Mac - no dependencies. */
class Hkdf private constructor() {

    companion object {
        @JvmStatic
        @Throws(Exception::class)
        fun extract(salt: ByteArray?, ikm: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(if (salt == null) ByteArray(32) else salt, "HmacSHA256"))
            return mac.doFinal(ikm)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun expand(prk: ByteArray, info: ByteArray?, length: Int): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            val out = ByteArrayOutputStream()
            var t = ByteArray(0)
            var counter = 1
            while (out.size() < length) {
                mac.reset()
                mac.update(t)
                if (info != null) mac.update(info)
                mac.update(counter++.toByte())
                t = mac.doFinal()
                out.write(t, 0, t.size)
            }
            val all = out.toByteArray()
            val result = ByteArray(length)
            System.arraycopy(all, 0, result, 0, length)
            return result
        }

        @JvmStatic
        @Throws(Exception::class)
        fun derive(ikm: ByteArray, salt: ByteArray?, info: ByteArray?, length: Int): ByteArray {
            return expand(extract(salt, ikm), info, length)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun sha256(data: ByteArray): ByteArray {
            return MessageDigest.getInstance("SHA-256").digest(data)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun sha512(data: ByteArray): ByteArray {
            return MessageDigest.getInstance("SHA-512").digest(data)
        }

        @JvmStatic
        fun concat(vararg parts: ByteArray?): ByteArray {
            var n = 0
            for (p in parts) n += if (p == null) 0 else p.size
            val out = ByteArray(n)
            var o = 0
            for (p in parts) {
                if (p == null) continue
                System.arraycopy(p, 0, out, o, p.size)
                o += p.size
            }
            return out
        }
    }
}
