package com.peerzap.qs

import java.nio.charset.StandardCharsets

/**
 * The four traffic keys plus the authentication string, derived from the UKEY2
 * next-protocol secret. Constants are exactly those in the reference
 * implementation (grishka/NearDrop PROTOCOL.md):
 *
 *   D2D salt          = SHA256("D2D")            = 82AA55A0...
 *   SecureMessage salt= SHA256("SecureMessage")  = BF9D2A53...
 *   D2D sub-keys      = HKDF(salt = D2D salt, IKM = nextSecret, info = "client" / "server")
 *   ENC key           = HKDF(salt = SM salt,  IKM = own d2d key, info = "ENC:2")
 *   SIG key           = HKDF(salt = SM salt,  IKM = own d2d key, info = "SIG:1")
 *
 * The derivation is symmetric; only the role decides which side's sub-key
 * becomes "encrypt" and which becomes "decrypt".
 */
class D2DKeys private constructor(
    @JvmField val authString: ByteArray,
    @JvmField val encryptKey: ByteArray,
    @JvmField val sendHmacKey: ByteArray,
    @JvmField val decryptKey: ByteArray,
    @JvmField val receiveHmacKey: ByteArray
) {

    companion object {
        private val D2D_SALT: ByteArray = hex("82AA55A0D397F88346CA1CEE8D3909B95F13FA7DEB1D4AB38376B8256DA85510")
        private val SM_SALT: ByteArray = hex("BF9D2A53C63616D75DB0A7165B91C1EF73E537F2427405FA23610A4BE657642E")

        @JvmStatic
        @Throws(Exception::class)
        fun from(r: Ukey2.Result, isServer: Boolean): D2DKeys {
            val d2dClient = Hkdf.derive(r.nextSecret, D2D_SALT, "client".toByteArray(StandardCharsets.UTF_8), 32)
            val d2dServer = Hkdf.derive(r.nextSecret, D2D_SALT, "server".toByteArray(StandardCharsets.UTF_8), 32)
            val own = if (isServer) d2dServer else d2dClient
            val peer = if (isServer) d2dClient else d2dServer
            val enc = Hkdf.derive(own, SM_SALT, "ENC:2".toByteArray(StandardCharsets.UTF_8), 32)
            val sig = Hkdf.derive(own, SM_SALT, "SIG:1".toByteArray(StandardCharsets.UTF_8), 32)
            val dec = Hkdf.derive(peer, SM_SALT, "ENC:2".toByteArray(StandardCharsets.UTF_8), 32)
            val rcv = Hkdf.derive(peer, SM_SALT, "SIG:1".toByteArray(StandardCharsets.UTF_8), 32)
            return D2DKeys(r.authString, enc, sig, dec, rcv)
        }

        private fun hex(s: String): ByteArray {
            val out = ByteArray(s.length / 2)
            for (i in out.indices)
                out[i] = Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16).toByte()
            return out
        }
    }
}
