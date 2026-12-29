package com.peerzap

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build

import org.json.JSONArray
import org.json.JSONObject

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.util.LinkedHashMap
import java.util.UUID

/**
 * File transfer over Bluetooth (RFCOMM).
 *
 * This is the "no shared network at all" path: the two phones only need to be within Bluetooth
 * range. It carries the very same offer / accept / file-stream protocol the Wi-Fi path uses —
 * [TransferManager.handleStream] — so a Bluetooth transfer shows up in the same list, gets the
 * same consent card, the same progress and the same history entry as a Wi-Fi one.
 *
 * Devices are found two ways: the ones already paired with this phone, and a normal Bluetooth
 * discovery scan for phones that are merely nearby. Each appears in the device list with a
 * "bt:" id, so tapping Send routes it here.
 */
class BtTransfer private constructor(c: Context) {

    companion object {
        private const val TAG = "BtTransfer"
        const val SERVICE_NAME = "PeerZap"

        /** The RFCOMM service id both ends agree on. */
        val SERVICE_UUID: UUID = UUID.fromString("5c2b1f3e-9a4d-4f7b-8e21-6d3a0c9b7f45")

        @Volatile
        private var instance: BtTransfer? = null

        fun get(c: Context): BtTransfer {
            val cur = instance
            if (cur != null) return cur
            synchronized(BtTransfer::class.java) {
                val again = instance
                if (again != null) return again
                val made = BtTransfer(c.applicationContext)
                instance = made
                return made
            }
        }
    }

    private val ctx: Context = c
    private val manager: BluetoothManager? = c.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager?
    private val adapter: BluetoothAdapter? = manager?.adapter

    @Volatile
    private var running = false
    private var server: BluetoothServerSocket? = null

    /** deviceAddress -> the device in the app's device shape. */
    private val found = LinkedHashMap<String, JSONObject>()
    private val bonded = LinkedHashMap<String, JSONObject>()

    @Volatile
    private var lastDiscoverAt = 0L
    private var rx: BroadcastReceiver? = null

    private fun hasConnect(): Boolean =
        if (Build.VERSION.SDK_INT >= 31)
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        else true

    private fun hasScan(): Boolean =
        if (Build.VERSION.SDK_INT >= 31)
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        else true

    fun isRunning(): Boolean = running

    // ------------------------------------------------------------------ server

    @Synchronized
    fun start() {
        if (running) return
        val a = adapter
        if (a == null) {
            com.peerzap.qs.QsLog.add("bt", "no Bluetooth adapter on this device")
            return
        }
        if (!hasConnect()) {
            com.peerzap.qs.QsLog.add("bt", "start: BLUETOOTH_CONNECT not granted")
            return
        }
        try {
            if (!a.isEnabled) {
                com.peerzap.qs.QsLog.add("bt", "Bluetooth is off")
                return
            }
            server = a.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
            running = true
            com.peerzap.qs.QsLog.add("bt", "listening for Bluetooth transfers")
            Thread(Runnable { acceptLoop() }, "bt-accept").apply { isDaemon = true }.start()
            registerReceiver()
            discover()
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("bt", "start failed: " + t.message)
            running = false
        }
    }

    @Synchronized
    fun stop() {
        running = false
        try { server?.close() } catch (ignored: Throwable) {}
        server = null
        try { if (rx != null) ctx.unregisterReceiver(rx) } catch (ignored: Throwable) {}
        rx = null
        synchronized(this) { found.clear(); bonded.clear() }
    }

    private fun acceptLoop() {
        while (running) {
            val srv = server ?: break
            try {
                val s = srv.accept()
                Thread(Runnable { onAccepted(s) }, "bt-handle").apply { isDaemon = true }.start()
            } catch (t: Throwable) {
                if (!running) break
                com.peerzap.qs.QsLog.add("bt", "accept failed: " + t.message)
                break
            }
        }
    }

    private fun onAccepted(s: BluetoothSocket) {
        try {
            val name = try {
                if (hasConnect()) s.remoteDevice?.name ?: "Bluetooth device" else "Bluetooth device"
            } catch (t: Throwable) {
                "Bluetooth device"
            }
            com.peerzap.qs.QsLog.add("bt", "connection from " + name)
            TransferManager.get(ctx).handleStream(
                BufferedInputStream(s.inputStream),
                BufferedOutputStream(s.outputStream),
                name,
            ) {
                try { s.close() } catch (ignored: Throwable) {}
            }
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("bt", "handle failed: " + t.message)
            try { s.close() } catch (ignored: Throwable) {}
        }
    }

    // --------------------------------------------------------------- discovery

    private fun registerReceiver() {
        if (rx != null) return
        try {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent?) {
                    if (i == null) return
                    when (i.action) {
                        BluetoothAdapter.ACTION_DISCOVERY_FINISHED ->
                            com.peerzap.qs.QsLog.add("bt", "discovery finished")
                        BluetoothAdapter.ACTION_STATE_CHANGED -> {
                            val st = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                            if (st == BluetoothAdapter.STATE_ON) {
                                com.peerzap.qs.QsLog.add("bt", "Bluetooth on")
                                discover()
                            } else if (st == BluetoothAdapter.STATE_OFF) {
                                com.peerzap.qs.QsLog.add("bt", "Bluetooth off")
                            }
                        }
                        BluetoothDevice.ACTION_FOUND -> {
                            @Suppress("DEPRECATION")
                            val d: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                            if (d != null) addDevice(d, true)
                        }
                    }
                }
            }
            val f = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_FOUND)
            }
            ctx.registerReceiver(r, f)
            rx = r
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("bt", "receiver failed: " + t.message)
        }
    }

    private fun addDevice(d: BluetoothDevice, fromScan: Boolean) {
        try {
            if (!hasConnect()) return
            val addr = d.address ?: return
            val raw = try { d.name } catch (t: Throwable) { null }
            val name = if (raw.isNullOrBlank()) "Bluetooth device" else raw.trim()
            val o = JSONObject()
            o.put("id", "bt:" + addr)
            o.put("name", name)
            // No IP on a Bluetooth link — the address goes in the "ip" slot so the row shows
            // which device it is (and the name is the real one once the phone has read it).
            o.put("ip", addr)
            o.put("port", 0)
            o.put("address", addr)
            o.put("model", "Bluetooth")
            o.put("bt", true)
            o.put("direct", false)
            synchronized(this) {
                val before = found[addr]
                found[addr] = o
                if (d.bondState == BluetoothDevice.BOND_BONDED) bonded[addr] = o
                // Name can arrive after the first sighting — log it when it changes.
                if (before == null || before.optString("name") != name) {
                    com.peerzap.qs.QsLog.add("bt", "device: " + name + " (" + addr + ")")
                }
            }
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("bt", "addDevice failed: " + t.message)
        }
    }

    /** Paired devices plus a scan for whatever is nearby. */
    @Synchronized
    fun discover() {
        val a = adapter ?: return
        if (!hasConnect()) {
            com.peerzap.qs.QsLog.add("bt", "discover: BLUETOOTH_CONNECT not granted")
            return
        }
        try {
            if (!a.isEnabled) return
            for (d in a.bondedDevices.orEmpty()) addDevice(d, false)
            if (!hasScan()) {
                com.peerzap.qs.QsLog.add("bt", "discover: BLUETOOTH_SCAN not granted (paired devices only)")
                return
            }
            if (a.isDiscovering) a.cancelDiscovery()
            val ok = a.startDiscovery()
            lastDiscoverAt = System.currentTimeMillis()
            com.peerzap.qs.QsLog.add("bt", "discovery started=" + ok + ", paired=" + bonded.size)
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("bt", "discover failed: " + t.message)
        }
    }

    /** Re-arms discovery from the app's tick, like Wi-Fi Direct does. */
    @Synchronized
    fun ensureDiscovering() {
        if (!running) return
        val now = System.currentTimeMillis()
        if (now - lastDiscoverAt < 15000) return
        discover()
    }

    @Synchronized
    fun devices(): JSONArray {
        val a = JSONArray()
        for (o in found.values) a.put(o)
        return a
    }

    @Synchronized
    fun deviceById(id: String?): JSONObject? {
        if (id == null || !id.startsWith("bt:")) return null
        return found[id.substring(3)]
    }

    /** Opens the RFCOMM link to a Bluetooth peer; null when it cannot be reached. */
    fun connect(deviceId: String): BluetoothSocket? {
        val a = adapter ?: return null
        if (!hasConnect()) {
            com.peerzap.qs.QsLog.add("bt", "connect: BLUETOOTH_CONNECT not granted")
            return null
        }
        return try {
            val addr = deviceId.removePrefix("bt:")
            try { if (a.isDiscovering) a.cancelDiscovery() } catch (ignored: Throwable) {}
            val d = a.getRemoteDevice(addr)
            val s = d.createRfcommSocketToServiceRecord(SERVICE_UUID)
            com.peerzap.qs.QsLog.add("bt", "connecting to " + addr)
            s.connect()
            com.peerzap.qs.QsLog.add("bt", "connected to " + addr)
            s
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("bt", "connect failed: " + t.message)
            null
        }
    }
}
