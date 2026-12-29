package com.peerzap

import android.content.Context
import android.os.Build

import org.json.JSONArray
import org.json.JSONObject

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketAddress
import java.util.ArrayList
import java.util.Enumeration
import java.util.LinkedHashMap

/**
 * Nearby device discovery over the local network using UDP broadcast.
 *
 * Every instance broadcasts a small JSON beacon every couple of seconds and
 * listens on the same UDP port, so peers on the same Wi-Fi network learn about
 * each other without any server or internet connection. Beacons are also
 * answered with a unicast reply, which makes discovery near-instant on networks
 * that filter some broadcast traffic.
 *
 * This is a plain, documented local-network mechanism. It talks to other
 * instances of this app only - it does not speak Google's proprietary Quick
 * Share protocol and does not claim to.
 */
class Discovery private constructor(c: Context) {

    interface Listener {
        fun onDevicesChanged(devices: JSONArray)
    }

    companion object {
        const val DISCOVERY_PORT = 8890
        const val TRANSFER_PORT = 8891
        private const val MAGIC = "QS1"
        private const val BEACON_MS = 2200L
        private const val EXPIRE_MS = 9000L

        @Volatile
        private var instance: Discovery? = null

        @JvmStatic
        fun get(c: Context): Discovery {
            var d = instance
            if (d == null) {
                synchronized(Discovery::class.java) {
                    d = instance
                    if (d == null) {
                        d = Discovery(c.applicationContext)
                        instance = d
                    }
                }
            }
            return d!!
        }
    }

    private val ctx: Context
    private val store: Store
    @Volatile
    private var listener: Listener? = null

    private var socket: DatagramSocket? = null
    private var rx: Thread? = null
    private var tx: Thread? = null
    @Volatile
    private var running = false
    private val devices = LinkedHashMap<String, JSONObject>()
    private val lastSeen = LinkedHashMap<String, Long>()
    @Volatile
    private var lastSig = ""

    init {
        this.ctx = c.applicationContext
        this.store = Store(c)
    }

    fun setListener(l: Listener?) {
        this.listener = l
        if (l != null) l.onDevicesChanged(devices())
    }

    @Synchronized
    fun start() {
        // A start that lost the port (or whose socket died) used to leave running=true
        // with no socket, and every later start() returned early - discovery stayed dead
        // for the rest of the process. Now the bind is retried and the loops are
        // respawned if they are gone.
        if (running && socket != null) return
        running = true
        if (socket == null) {
            try {
                val s = DatagramSocket(null as SocketAddress?)
                s.reuseAddress = true
                s.broadcast = true
                s.bind(InetSocketAddress(DISCOVERY_PORT))
                socket = s
                com.peerzap.qs.QsLog.add("engine", "discovery listening on " + DISCOVERY_PORT)
            } catch (e: Exception) {
                socket = null
                com.peerzap.qs.QsLog.add("engine", "discovery bind failed: " + e.message)
            }
        }
        if (socket == null) return
        if (rx == null || rx?.isAlive != true) {
            val r = Thread(Runnable { receiveLoop() }, "qs-discovery-rx")
            rx = r
            r.isDaemon = true
            r.start()
        }
        if (tx == null || tx?.isAlive != true) {
            val t = Thread(Runnable { sendLoop() }, "qs-discovery-tx")
            tx = t
            t.isDaemon = true
            t.start()
        }
    }

    @Synchronized
    fun stop() {
        running = false
        val s = socket
        if (s != null) {
            try { s.close() } catch (ignored: Throwable) {}
            socket = null
        }
        devices.clear()
        lastSeen.clear()
        notifyIfChanged()
    }

    fun isRunning(): Boolean = running

    @Synchronized
    fun devices(): JSONArray {
        val a = JSONArray()
        for (o in devices.values) a.put(o)
        return a
    }

    @Synchronized
    fun deviceById(id: String): JSONObject? {
        return devices[id]
    }

    private fun beacon(): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", store.deviceId())
            o.put("name", store.deviceName(ctx))
            o.put("model", (Build.MANUFACTURER + " " + Build.MODEL).trim())
            o.put("port", TRANSFER_PORT)
            o.put("t", System.currentTimeMillis())
        } catch (ignored: Exception) {}
        return o
    }

    private fun sendLoop() {
        while (running) {
            try {
                if (store.visible()) {
                    val data = (MAGIC + " " + beacon().toString()).toByteArray(Charsets.UTF_8)
                    for (addr in broadcastTargets()) {
                        try {
                            socket!!.send(DatagramPacket(data, data.size, addr, DISCOVERY_PORT))
                        } catch (ignored: Throwable) {}
                    }
                }
            } catch (ignored: Throwable) {}
            prune()
            try { Thread.sleep(BEACON_MS) } catch (e: InterruptedException) { break }
        }
    }

    private fun broadcastTargets(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        try { out.add(InetAddress.getByName("255.255.255.255")) } catch (ignored: Throwable) {}
        try {
            val nis: Enumeration<NetworkInterface>? = NetworkInterface.getNetworkInterfaces()
            while (nis != null && nis.hasMoreElements()) {
                val ni = nis.nextElement()
                if (ni.isLoopback || !ni.isUp) continue
                for (ia in ni.interfaceAddresses) {
                    val b = ia.broadcast
                    if (b != null) out.add(b)
                }
            }
        } catch (ignored: Throwable) {}
        return out
    }

    private fun receiveLoop() {
        val buf = ByteArray(8192)
        while (running && socket != null) {
            try {
                val p = DatagramPacket(buf, buf.size)
                socket!!.receive(p)
                val s = String(p.data, 0, p.length, Charsets.UTF_8)
                if (!s.startsWith(MAGIC + " ")) continue
                val o = JSONObject(s.substring(MAGIC.length + 1))
                val id = o.optString("id", "")
                if (id.isEmpty() || id == store.deviceId()) continue
                val ip = p.address.hostAddress
                // Never list ourselves: our own broadcast (and any of our own
                // addresses) must not appear as a nearby device.
                if (QsDiscovery.localAddresses().contains(ip)) continue
                o.put("ip", ip)
                o.put("port", o.optInt("port", TRANSFER_PORT))
                synchronized(this) {
                    devices.put(id, o)
                    lastSeen.put(id, System.currentTimeMillis())
                }
                // answer directly so the peer sees us immediately
                if (store.visible()) {
                    try {
                        val rep = (MAGIC + " " + beacon().toString()).toByteArray(Charsets.UTF_8)
                        socket!!.send(DatagramPacket(rep, rep.size, p.address, DISCOVERY_PORT))
                    } catch (ignored: Throwable) {}
                }
                notifyIfChanged()
            } catch (ignored: Throwable) {
                if (!running) break
            }
        }
    }

    @Synchronized
    private fun prune() {
        val now = System.currentTimeMillis()
        var changed = false
        val dead = ArrayList<String>()
        for (e in lastSeen.entries) {
            if (now - e.value > EXPIRE_MS) dead.add(e.key)
        }
        for (id in dead) { devices.remove(id); lastSeen.remove(id); changed = true }
        if (changed) notifyIfChanged()
    }

    private fun notifyIfChanged() {
        var sig = ""
        synchronized(this) {
            val sb = StringBuilder()
            for (o in devices.values)
                sb.append(o.optString("id")).append('|').append(o.optString("ip")).append('|')
                    .append(o.optString("name")).append(';')
            sig = sb.toString()
        }
        if (sig == lastSig) return
        lastSig = sig
        val l = listener
        if (l != null) l.onDevicesChanged(devices())
    }
}
