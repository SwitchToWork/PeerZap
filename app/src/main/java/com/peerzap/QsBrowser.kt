package com.peerzap

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Base64
import android.util.Log

import org.json.JSONArray
import org.json.JSONObject

import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.util.LinkedHashMap
import java.util.Map

/**
 * Browses mDNS for real Google Quick Share devices advertising
 * _FC9F5ED42C8A._tcp., so this app can list them alongside its own peers.
 *
 * The instance name is URL-safe base64 of 10 bytes: 0x23, a 4-byte endpoint id,
 * the 3-byte service id FC 9F 5E, then two zero bytes. The TXT key "n" is
 * URL-safe base64 of the endpoint info:
 *   1 byte  version(3 bits) | visible(1) | device type(3) | reserved(1)
 *   16 bytes identity
 *   1 byte  name length, then the UTF-8 name (present when the visible bit is 0)
 */
class QsBrowser(ctx: Context) {

    companion object {
        private const val TAG = "QsBrowser"

        /** A plausible device name: not null, non-blank, and free of control bytes. */
        private fun isPrintable(s: String?): Boolean {
            if (s == null) return false
            val t = s.trim()
            if (t.isEmpty()) return false
            for (i in t.indices) {
                val c = t[i]
                if (c < '\u0020' || c == '\u007F') return false
            }
            return true
        }

        /** The 4-byte endpoint id inside the 10-byte base64 instance name. */
        @JvmStatic
        fun endpointIdFrom(instanceName: String?): String? {
            val raw = decodeBase64(instanceName)
            if (raw == null || raw.size < 5) return null
            val sb = StringBuilder()
            for (i in 1..4) sb.append(String.format("%02x", raw[i]))
            return sb.toString()
        }

        private fun decodeBase64(text: String?): ByteArray? {
            if (text == null) return null
            try {
                return Base64.decode(text, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            } catch (ignored: Throwable) {}
            try {
                return Base64.decode(text, Base64.URL_SAFE or Base64.NO_WRAP)
            } catch (ignored: Throwable) {}
            return null
        }

        private fun deviceTypeLabel(type: Int): String {
            when (type) {
                1 -> return "Phone"
                2 -> return "Tablet"
                3 -> return "Laptop"
                // no label for an unknown type: the row already appends "· Quick Share",
                // so returning one here printed "Quick Share" twice
                else -> return ""
            }
        }

        private fun hex(b: ByteArray): String {
            val sb = StringBuilder()
            var i = 0
            while (i < b.size && i < 64) { sb.append(String.format("%02x", b[i])); i++ }
            return sb.toString()
        }
    }

    private val ctx: Context
    private var listener: NsdManager.DiscoveryListener? = null
    private val found = LinkedHashMap<String, JSONObject>()
    @Volatile
    private var running = false

    init {
        this.ctx = ctx.applicationContext
    }

    @Synchronized
    fun start() {
        if (running) return
        running = true
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager?
        if (nsd == null) { running = false; return }

        listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) { Log.i(TAG, "browsing " + type) }

            override fun onServiceFound(info: NsdServiceInfo) {
                if (QsDiscovery.SERVICE_TYPE != info.serviceType) return
                Log.i(TAG, "found " + info.serviceName)
                resolve(info)
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                synchronized(this@QsBrowser) { found.remove(info.serviceName) }
            }

            override fun onDiscoveryStopped(type: String) { Log.i(TAG, "stopped " + type) }

            override fun onStartDiscoveryFailed(type: String, code: Int) {
                Log.w(TAG, "start failed " + code)
                running = false
            }

            override fun onStopDiscoveryFailed(type: String, code: Int) {}
        }

        try { nsd.discoverServices(QsDiscovery.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (t: Throwable) { Log.w(TAG, "discoverServices: " + t.message); running = false }
    }

    fun stop() {
        running = false
        try {
            val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager?
            if (nsd != null && listener != null) nsd.stopServiceDiscovery(listener)
        } catch (ignored: Throwable) {}
        listener = null
        synchronized(this) { found.clear() }
    }

    private fun resolve(info: NsdServiceInfo) {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager?
        if (nsd == null) return
        try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, code: Int) {
                    Log.w(TAG, "resolve failed for " + i.serviceName + ": " + code)
                }

                override fun onServiceResolved(r: NsdServiceInfo) {
                    // We advertise the same mDNS service type, so our own record comes
                    // back in the browse results. Drop anything resolving to one of this
                    // device's own addresses, otherwise we list ourselves as a peer.
                    val addr: InetAddress? = r.host
                    if (addr != null && QsDiscovery.localAddresses().contains(addr.hostAddress)) {
                        Log.i(TAG, "ignoring our own advertisement " + r.serviceName)
                        synchronized(this@QsBrowser) { found.remove(r.serviceName) }
                        return
                    }
                    val o = toDevice(r)
                    if (o != null) synchronized(this@QsBrowser) {
                        found.put(r.serviceName, o)
                    }
                }
            })
        } catch (t: Throwable) {
            Log.w(TAG, "resolve: " + t.message)
        }
    }

    /** Turns a resolved service into the app's device shape. */
    private fun toDevice(r: NsdServiceInfo): JSONObject? {
        try {
            val instanceName = r.serviceName
            val endpointId = endpointIdFrom(instanceName)
            var name: String? = null
            var deviceType = 0

            val raw: ByteArray? = if (r.attributes == null) null else r.attributes["n"]
            if (raw != null) {
                val decoded = decodeBase64(String(raw, StandardCharsets.US_ASCII))
                if (decoded != null) {
                    // Android's getAttributes() is inconsistent about the TXT value: some
                    // versions hand back the raw attribute value, others leave the length
                    // byte on the front. Trying offset 1 as well costs nothing and is the
                    // difference between a name and no name. Log both so the truth is
                    // visible in Diagnostics.
                    com.peerzap.qs.QsLog.add("browse", "n=" + String(raw, StandardCharsets.US_ASCII) +
                            " decoded[" + decoded.size + "]=" + hex(decoded))
                    var skip = 0
                    while (skip <= 1 && name == null) {
                        if (decoded.size >= skip + 18) {
                            val flags = decoded[skip].toInt() and 0xFF
                            // bit 4 set means the device is not advertising a name
                            val hasName = (flags and 0x10) == 0
                            val type = (flags shr 1) and 0x07
                            if (skip == 0) deviceType = type
                            if (!hasName) { if (skip == 0) deviceType = type; skip++; continue }
                            val len = decoded[skip + 17].toInt() and 0xFF
                            if (len > 0 && decoded.size >= skip + 18 + len) {
                                val candidate = String(decoded, skip + 18, len, StandardCharsets.UTF_8)
                                if (isPrintable(candidate)) {
                                    name = candidate
                                    if (skip == 0) deviceType = type
                                }
                            }
                        }
                        skip++
                    }
                    com.peerzap.qs.QsLog.add("browse", "parsed name=\"" + name + "\" type=" + deviceType)
                }
            }

            val addr = r.host
            val hostIp = if (addr == null) "" else addr.hostAddress
            // Stock Quick Share does not always put its name in the mDNS record. If we
            // have talked to this address before, use the name it gave us then.
            if (!isPrintable(name) && !hostIp.isEmpty()) {
                try {
                    val remembered = Store(ctx).peerNameFor(hostIp)
                    if (isPrintable(remembered)) name = remembered
                } catch (ignored: Throwable) {}
            }
            val o = JSONObject()
            o.put("id", "qs:" + (if (endpointId == null) instanceName else endpointId))
            o.put("name", if (isPrintable(name)) name!!.trim() else "Quick Share device")
            o.put("ip", hostIp)
            o.put("model", deviceTypeLabel(deviceType))
            o.put("port", r.port)
            o.put("endpointId", if (endpointId == null) "" else endpointId)
            o.put("stock", true)
            return o
        } catch (t: Throwable) {
            Log.w(TAG, "toDevice: " + t.message)
            return null
        }
    }

    /** The devices found so far. */
    @Synchronized
    fun devices(): JSONArray {
        val a = JSONArray()
        for (o in found.values) a.put(o)
        return a
    }

    @Synchronized
    fun count(): Int = found.size

    /** The device with this id, or null. */
    @Synchronized
    fun deviceById(id: String?): JSONObject? {
        for (o in found.values) {
            if (id != null && id == o.optString("id")) return o
        }
        return null
    }
}
