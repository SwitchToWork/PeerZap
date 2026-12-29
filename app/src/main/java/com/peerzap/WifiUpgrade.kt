package com.peerzap

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.WifiP2pManager.ActionListener
import android.os.Build
import android.os.Looper

import org.json.JSONObject

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The Wi-Fi Direct "group" path — how two phones on different Wi-Fi networks get a fast link.
 *
 * It is the way a stock Quick Share phone does it, and the way Bada does it: the receiver creates
 * a Wi-Fi Direct group (a soft access point with a random name and passphrase), hands those
 * credentials to the sender over whatever link already exists between them (here: Bluetooth), and
 * the sender joins the group. Once joined, the two phones are on one private subnet and the
 * normal TCP transfer runs over it at Wi-Fi speed.
 *
 * Unlike [QsWifiDirect], this does not need peer discovery to work — nothing has to be found; one
 * side creates the group and the other joins it with the credentials.
 */
class WifiUpgrade private constructor(c: Context) {

    companion object {
        private const val TAG = "WifiUpgrade"

        @Volatile
        private var instance: WifiUpgrade? = null

        fun get(c: Context): WifiUpgrade {
            val cur = instance
            if (cur != null) return cur
            synchronized(WifiUpgrade::class.java) {
                val again = instance
                if (again != null) return again
                val made = WifiUpgrade(c.applicationContext)
                instance = made
                return made
            }
        }

        private fun randomSsid(): String {
            val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
            return "peerzap-" + (1..8).map { chars[kotlin.random.Random.nextInt(chars.length)] }.joinToString("")
        }

        private fun randomPass(): String {
            val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
            return (1..12).map { chars[kotlin.random.Random.nextInt(chars.length)] }.joinToString("")
        }
    }

    private val ctx: Context

    init {
        this.ctx = c.applicationContext
    }

    private fun manager(): WifiP2pManager? =
        ctx.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager

    /**
     * Receiver side: create a group and return its credentials, or null.
     * Blocking — call from a worker thread.
     */
    fun createGroup(timeoutMs: Long = 12000): JSONObject? {
        if (Build.VERSION.SDK_INT < 29) return null
        val mgr = manager() ?: return null
        val ch = mgr.initialize(ctx, Looper.getMainLooper(), null) ?: return null
        try {
            val ssid = randomSsid()
            val pass = randomPass()
            val cfg = WifiP2pConfig.Builder()
                .setNetworkName(ssid)
                .setPassphrase(pass)
                .enablePersistentMode(false)
                .build()
            val created = CountDownLatch(1)
            var ok = false
            mgr.createGroup(ch, cfg, object : ActionListener {
                override fun onSuccess() { ok = true; created.countDown() }
                override fun onFailure(reason: Int) {
                    com.peerzap.qs.QsLog.add("wifi", "createGroup failed, reason=$reason")
                    created.countDown()
                }
            })
            created.await(timeoutMs / 2, TimeUnit.MILLISECONDS)
            if (!ok) return null

            // The group's owner address is our address on the new subnet; wait for it.
            val ip = waitForGroupOwnerIp(mgr, ch, timeoutMs)
            com.peerzap.qs.QsLog.add("wifi", "group ready ssid=$ssid ip=" + (ip ?: "?"))
            if (ip == null) return null
            val out = JSONObject()
            out.put("t", "wifi")
            out.put("ok", true)
            out.put("ssid", ssid)
            out.put("pass", pass)
            out.put("ip", ip)
            out.put("port", Discovery.TRANSFER_PORT)
            return out
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("wifi", "createGroup threw: " + t.message)
            return null
        }
    }

    private fun waitForGroupOwnerIp(mgr: WifiP2pManager, ch: WifiP2pManager.Channel, timeoutMs: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val latch = CountDownLatch(1)
            var ip: String? = null
            try {
                mgr.requestConnectionInfo(ch, WifiP2pManager.ConnectionInfoListener { info: WifiP2pInfo? ->
                    if (info != null && info.groupFormed && info.groupOwnerAddress != null) {
                        ip = info.groupOwnerAddress.hostAddress
                    }
                    latch.countDown()
                })
            } catch (t: Throwable) {
                latch.countDown()
            }
            latch.await(1500, TimeUnit.MILLISECONDS)
            if (ip != null) return ip
            Thread.sleep(300)
        }
        return null
    }

    /**
     * Sender side: join the group with the credentials the receiver sent. Blocking.
     * Returns the group owner's IP on the new subnet, or null.
     */
    fun joinGroup(ssid: String, pass: String, timeoutMs: Long = 15000): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        val mgr = manager() ?: return null
        val ch = mgr.initialize(ctx, Looper.getMainLooper(), null) ?: return null
        try {
            val cfg = WifiP2pConfig.Builder()
                .setNetworkName(ssid)
                .setPassphrase(pass)
                .enablePersistentMode(false)
                .build()
            val latch = CountDownLatch(1)
            var ok = false
            mgr.connect(ch, cfg, object : ActionListener {
                override fun onSuccess() { ok = true; latch.countDown() }
                override fun onFailure(reason: Int) {
                    com.peerzap.qs.QsLog.add("wifi", "join connect failed, reason=$reason")
                    latch.countDown()
                }
            })
            latch.await(timeoutMs / 3, TimeUnit.MILLISECONDS)
            if (!ok) return null
            val ip = waitForGroupOwnerIp(mgr, ch, timeoutMs)
            com.peerzap.qs.QsLog.add("wifi", "joined group, owner at " + (ip ?: "?"))
            return ip
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("wifi", "join threw: " + t.message)
            return null
        }
    }
}
