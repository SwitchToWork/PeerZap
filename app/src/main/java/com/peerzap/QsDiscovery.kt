package com.peerzap

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Base64
import android.util.Log

import java.nio.charset.StandardCharsets
import java.security.SecureRandom

/**
 * Advertises this device as a Google Quick Share receiver over mDNS, so a stock
 * Quick Share sender on the same Wi-Fi network can find it.
 *
 * Service type: _FC9F5ED42C8A._tcp.  (the first six bytes of SHA256("NearbySharing"))
 * Instance name: URL-safe base64 of { 0x23, endpointId[4], 0xFC,0x9F,0x5E, 0x00,0x00 }
 * TXT record "n": URL-safe base64 of the endpoint info
 */
class QsDiscovery(ctx: Context) {

    companion object {
        private const val TAG = "QsDiscovery"
        const val SERVICE_TYPE = "_FC9F5ED42C8A._tcp."
        const val TXT_ENDPOINT_INFO = "n"
        const val TXT_IPV4 = "IPv4"
        const val TXT_WIFI_FREQUENCY = "f"

        /**
         * NsdServiceInfo.setAttribute(String, byte[]), reached reflectively.
         * Some Android 36 platform stubs only declare the String overload, and the
         * String path is lossy for any byte >= 0x80 (AOSP runs it through UTF-8).
         */
        private val SET_BYTES: java.lang.reflect.Method? = try {
            NsdServiceInfo::class.java.getMethod("setAttribute", String::class.java, ByteArray::class.java)
        } catch (ignored: Throwable) { null }

        private fun setBinary(info: NsdServiceInfo, key: String, value: ByteArray) {
            try {
                if (SET_BYTES != null) { SET_BYTES.invoke(info, key, value); return }
            } catch (t: Throwable) {
                Log.w(TAG, "reflective setAttribute failed for " + key + ": " + t.message)
            }
            try { info.setAttribute(key, String(value, Charsets.US_ASCII)) } catch (ignored: Throwable) {}
        }

        /** The device's LAN IPv4 address, which stock senders like to have explicitly. */
        @JvmStatic
        fun localIpv4(): String? {
            try {
                val ifs = java.net.NetworkInterface.getNetworkInterfaces()
                while (ifs != null && ifs.hasMoreElements()) {
                    val ni = ifs.nextElement()
                    if (!ni.isUp || ni.isLoopback) continue
                    val addrs = ni.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val a = addrs.nextElement()
                        if (a is java.net.Inet4Address && !a.isLoopbackAddress)
                            return a.hostAddress
                    }
                }
            } catch (ignored: Throwable) {}
            return null
        }

        /** Every address this device answers on - used to filter ourselves out of results. */
        @JvmStatic
        fun localAddresses(): Set<String> {
            val out = java.util.HashSet<String>()
            try {
                val ifs = java.net.NetworkInterface.getNetworkInterfaces()
                while (ifs != null && ifs.hasMoreElements()) {
                    val ni = ifs.nextElement()
                    if (!ni.isUp) continue
                    val addrs = ni.inetAddresses
                    while (addrs.hasMoreElements()) out.add(addrs.nextElement().hostAddress)
                }
            } catch (ignored: Throwable) {}
            return out
        }

        /** A 4-character alphanumeric endpoint id, matching the advertised instance name. */
        @JvmStatic
        fun endpointId(): String {
            val raw = decode(instanceName())
            if (raw == null || raw.size < 5) return "QS00"
            val sb = StringBuilder()
            val A = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
            for (i in 1..4) sb.append(A[(raw[i].toInt() and 0xFF) % A.length])
            return sb.toString()
        }

        private fun decode(b64: String?): ByteArray? {
            try { return Base64.decode(b64, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) }
            catch (ignored: Throwable) { return null }
        }

        /** 10 bytes, URL-safe base64, no padding. */
        @JvmStatic
        fun instanceName(): String {
            val id = ByteArray(4)
            SecureRandom().nextBytes(id)
            val raw = ByteArray(10)
            raw[0] = 0x23
            System.arraycopy(id, 0, raw, 1, 4)
            raw[5] = 0xFC.toByte(); raw[6] = 0x9F.toByte(); raw[7] = 0x5E.toByte()
            raw[8] = 0; raw[9] = 0
            return Base64.encodeToString(raw, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        }

        /**
         * The endpoint info blob:
         *   1 byte  bitfield: version(3) | visibility(1) | device type(3) | reserved(1)
         *   16 bytes identity (random; meaningless without Google's servers)
         *   1 byte  name length, then the UTF-8 name (only when visible)
         */
        @JvmStatic
        fun endpointInfo(deviceName: String?): ByteArray {
            val version = 1
            val visible = 0
            val deviceType = 1   // phone
            val flags = ((version shl 5) or (visible shl 4) or (deviceType shl 1)).toByte()
            val identity = ByteArray(16)
            SecureRandom().nextBytes(identity)
            var name = (deviceName ?: "Android").toByteArray(StandardCharsets.UTF_8)
            if (name.size > 19) {                          // stock Quick Share dislikes long names
                val cut = ByteArray(19)
                System.arraycopy(name, 0, cut, 0, 19)
                name = cut
            }
            val out = ByteArray(1 + 16 + 1 + name.size)
            out[0] = flags
            System.arraycopy(identity, 0, out, 1, 16)
            out[17] = name.size.toByte()
            System.arraycopy(name, 0, out, 18, name.size)
            return out
        }
    }

    private val ctx: Context
    private var listener: NsdManager.RegistrationListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var registeredName: String? = null

    init {
        this.ctx = ctx.applicationContext
    }

    fun advertise(deviceName: String?, port: Int) {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager?

        // mDNS needs a multicast lock or the advertisement is filtered out
        try {
            val wifi = ctx.applicationContext
                    .getSystemService(Context.WIFI_SERVICE) as WifiManager?
            if (wifi != null) {
                multicastLock = wifi.createMulticastLock("quickshare-mdns")
                multicastLock!!.setReferenceCounted(true)
                multicastLock!!.acquire()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "multicast lock unavailable: " + t.message)
        }

        val info = NsdServiceInfo()
        info.setServiceType(SERVICE_TYPE)
        info.setServiceName(instanceName())
        info.setPort(port)
        // the TXT value is the endpoint info encoded in URL-safe base64
        setBinary(info, TXT_ENDPOINT_INFO, Base64.encodeToString(endpointInfo(deviceName),
                Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP).toByteArray(java.nio.charset.StandardCharsets.US_ASCII))
        // stock senders read these to reach us without relying on the mDNS A record
        val ipv4 = localIpv4()
        if (ipv4 != null) setBinary(info, TXT_IPV4, ipv4.toByteArray(java.nio.charset.StandardCharsets.US_ASCII))

        listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {
                registeredName = i.serviceName
                Log.i(TAG, "advertising as " + registeredName)
            }

            override fun onRegistrationFailed(i: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "mDNS registration failed: " + errorCode)
            }

            override fun onServiceUnregistered(i: NsdServiceInfo) {}

            override fun onUnregistrationFailed(i: NsdServiceInfo, errorCode: Int) {}
        }
        nsd!!.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stop() {
        try {
            if (listener != null) {
                val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager?
                if (nsd != null) nsd.unregisterService(listener)
            }
        } catch (t: Throwable) { Log.w(TAG, "unregister: " + t.message) }
        listener = null
        try { if (multicastLock != null && multicastLock!!.isHeld) multicastLock!!.release() }
        catch (ignored: Throwable) {}
        multicastLock = null
    }
}
