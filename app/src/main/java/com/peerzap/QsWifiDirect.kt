package com.peerzap

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.WifiP2pWfdInfo
import android.net.wifi.p2p.WifiP2pManager.ActionListener
import android.net.wifi.p2p.WifiP2pManager.Channel
import android.net.wifi.p2p.WifiP2pManager.ConnectionInfoListener
import android.net.wifi.p2p.WifiP2pManager.PeerListListener
import android.os.Build
import android.os.Looper

import org.json.JSONArray
import org.json.JSONObject

import java.util.LinkedHashMap
import java.util.Map

/**
 * Wi-Fi Direct (peer-to-peer) discovery and link setup.
 *
 * This exists so two phones that are near each other but NOT on the same Wi-Fi
 * network - one on a hotspot, one on home Wi-Fi, or one on mobile data with Wi-Fi
 * on - can still reach each other. It does not transfer anything itself: once the
 * direct group is up it hands the peer's address to TransferManager, which runs the
 * same transfer it already runs over a LAN. Nothing in the existing paths changes.
 *
 * It cannot help two phones that are far apart; that needs a relay or NAT
 * traversal, which needs a server this app does not have.
 */
class QsWifiDirect(c: Context) {

    companion object {
        private const val TAG = "QsWifiDirect"

        /** The group owner is always the DHCP server of the P2P subnet. */
        const val GROUP_OWNER_IP = "192.168.49.1"
        /** The first client to join is handed this address by convention. */
        const val FIRST_CLIENT_IP = "192.168.49.2"
    }

    private val ctx: Context
    private var mgr: WifiP2pManager? = null
    private var ch: Channel? = null
    private var rx: BroadcastReceiver? = null
    private var started = false

    /** deviceAddress -> the framework's device record, for connect(). */
    private val peers = LinkedHashMap<String, WifiP2pDevice>()
    /** the same peers in the app's device shape, for the list. */
    private val found = LinkedHashMap<String, JSONObject?>()

    private var connectingAddress: String? = null
    private var onLinked: Runnable? = null
    /** When discoverPeers was last issued, so a tick can re-arm it without hammering the radio. */
    @Volatile
    private var lastDiscoverAt = 0L
    /** True once the framework says the P2P radio is enabled. */
    @Volatile
    private var p2pEnabled = false
    /** One line saying what Wi-Fi Direct is doing, for the Devices screen. */
    @Volatile
    var state: String = "off"
        private set
    /** The peer's address on the direct link, once the group is formed. */
    @Volatile
    private var linkedPeerIp: String? = null

    init {
        this.ctx = c.applicationContext
    }

    // --------------------------------------------------------------- lifecycle

    @Synchronized
    fun start() {
        if (started) return
        try {
            val perm = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.NEARBY_WIFI_DEVICES
            else android.Manifest.permission.ACCESS_FINE_LOCATION
            val granted = ctx.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED
            com.peerzap.qs.QsLog.add("direct", "start: " + perm.substringAfterLast('.') + " granted=" + granted)
            if (!granted) {
                state = "permission missing (" + perm.substringAfterLast('.') + ")"
                return
            }
            val m = ctx.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager?
            if (m == null) {
                state = "not supported on this phone"
                com.peerzap.qs.QsLog.add("direct", "no WifiP2pManager on this device")
                return
            }
            mgr = m
            ch = m.initialize(ctx, Looper.getMainLooper(), null)
            if (ch == null) return

            rx = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent?) {
                    if (i == null || i.action == null) return
                    when (i.action) {
                        WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> onP2pStateChanged(i)
                        WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION ->
                            requestPeers()
                        WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION ->
                            onConnectionChanged(i)
                        else -> {
                        }
                    }
                }
            }
            val f = IntentFilter()
            f.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            f.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            f.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            ctx.registerReceiver(rx, f)
            started = true
            state = "starting…"
            com.peerzap.qs.QsLog.add("direct", "wifi direct started")
            discover()
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("direct", "start failed: " + t.message)
        }
    }

    @Synchronized
    fun stop() {
        if (!started) return
        try { ctx.unregisterReceiver(rx) } catch (ignored: Throwable) {}
        try { if (mgr != null) mgr!!.removeGroup(ch, null) } catch (ignored: Throwable) {}
        started = false
        peers.clear(); found.clear()
    }

    fun isStarted(): Boolean = started

    // --------------------------------------------------------------- discovery

    fun discover() {
        if (mgr == null || ch == null) return
        lastDiscoverAt = System.currentTimeMillis()
        try {
            mgr!!.discoverPeers(ch, object : ActionListener {
                override fun onSuccess() {
                    state = if (found.isEmpty()) "scanning…" else found.size.toString() + " peer(s)"
                    com.peerzap.qs.QsLog.add("direct", "peer discovery started")
                }

                override fun onFailure(reason: Int) {
                    // reason 0 usually means a permission was refused (location on
                    // older Android, NEARBY_WIFI_DEVICES on 13+), or the P2P radio is
                    // not ready yet right after initialize()
                    state = "discovery failed" + reasonName(reason)
                    com.peerzap.qs.QsLog.add("direct", "discoverPeers failed, reason=" + reason + reasonName(reason))
                }
            })
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("direct", "discover threw: " + t.message)
        }
    }

    private fun reasonName(reason: Int): String = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> " (P2P_UNSUPPORTED)"
        WifiP2pManager.BUSY -> " (BUSY)"
        WifiP2pManager.ERROR -> " (ERROR — permission refused or radio not ready)"
        else -> ""
    }

    /** The framework tells us when the P2P radio comes up; discovery only works after that. */
    private fun onP2pStateChanged(i: Intent) {
        val state = i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
        val enabled = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED
        if (enabled == p2pEnabled) return
        p2pEnabled = enabled
        com.peerzap.qs.QsLog.add("direct", if (enabled) "p2p radio enabled" else "p2p radio disabled")
        if (enabled) discover()
    }

    /**
     * Keeps discovery alive while a screen is showing the device list.
     *
     * Android's peer discovery stops after a while on its own, and the first call made
     * right after initialize() fails on phones whose P2P radio is not up yet. Both leave
     * the list empty with nothing to bring it back, so the app's 2.5 s tick calls this:
     * it re-issues discoverPeers every few seconds until a peer appears.
     */
    @Synchronized
    fun ensureDiscovering() {
        if (!started || mgr == null || ch == null) return
        if (connectingAddress != null) return
        val now = System.currentTimeMillis()
        val quiet = if (found.isEmpty()) 6000L else 30000L
        if (now - lastDiscoverAt < quiet) return
        discover()
    }

    private fun requestPeers() {
        if (mgr == null || ch == null) return
        try {
            mgr!!.requestPeers(ch, object : PeerListListener {
                override fun onPeersAvailable(list: android.net.wifi.p2p.WifiP2pDeviceList?) {
                    synchronized(this@QsWifiDirect) {
                        peers.clear(); found.clear()
                        if (list != null) for (d in list.deviceList) {
                            if (d == null || d.deviceAddress == null) continue
                            peers.put(d.deviceAddress, d)
                            found.put(d.deviceAddress, toDevice(d))
                        }
                    }
                    state = if (peers.isEmpty()) "scanning…" else peers.size.toString() + " peer(s)"
                    com.peerzap.qs.QsLog.add("direct", "peers: " + peers.size)
                }
            })
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("direct", "requestPeers threw: " + t.message)
        }
    }

    private fun toDevice(d: WifiP2pDevice): JSONObject? {
        try {
            val o = JSONObject()
            o.put("id", "p2p:" + d.deviceAddress)
            var name = d.deviceName
            if (name == null || name.trim().isEmpty()) name = "Direct device"
            o.put("name", name.trim())
            // the address on the direct link is only known once a group forms
            o.put("ip", "")
            o.put("port", Discovery.TRANSFER_PORT)
            o.put("address", d.deviceAddress)
            o.put("direct", true)
            o.put("model", "Wi-Fi Direct")
            return o
        } catch (t: Throwable) {
            return null
        }
    }

    /** The direct-link peers, in the app's device shape. */
    @Synchronized
    fun devices(): JSONArray {
        val a = JSONArray()
        for (o in found.values) a.put(o)
        return a
    }

    @Synchronized
    fun deviceById(id: String?): JSONObject? {
        if (id == null || !id.startsWith("p2p:")) return null
        return found[id.substring(4)]
    }

    // ------------------------------------------------------------- link setup

    /**
     * Forms a direct group with this peer and calls onReady once the link is up.
     * The peer's address on the link is then available from linkedPeerIp().
     */
    fun connect(deviceId: String?, onReady: Runnable?) {
        if (mgr == null || ch == null) {
            com.peerzap.qs.QsLog.add("direct", "connect: wifi direct not started")
            return
        }
        val d: WifiP2pDevice? = synchronized(this) { peers[if (deviceId == null) "" else deviceId.replace("p2p:", "")] }
        if (d == null) {
            com.peerzap.qs.QsLog.add("direct", "connect: peer not in the list")
            return
        }
        try {
            val cfg = WifiP2pConfig()
            cfg.deviceAddress = d.deviceAddress
            cfg.wps.setup = android.net.wifi.WpsInfo.PBC
            connectingAddress = d.deviceAddress
            onLinked = onReady
            linkedPeerIp = null
            com.peerzap.qs.QsLog.add("direct", "connecting to " + d.deviceName +
                    " (" + d.deviceAddress + ")")
            armLinkTimeout()
            mgr!!.connect(ch, cfg, object : ActionListener {
                override fun onSuccess() {
                    com.peerzap.qs.QsLog.add("direct", "connect requested")
                }

                override fun onFailure(reason: Int) {
                    com.peerzap.qs.QsLog.add("direct", "connect failed, reason=" + reason)
                    connectingAddress = null; onLinked = null
                }
            })
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("direct", "connect threw: " + t.message)
        }
    }

    /** True while a group is being formed and the link has not settled yet. */
    @Synchronized
    fun linkPending(): Boolean = connectingAddress != null

    /** The peer's address on the direct link, or null until a group is formed. */
    fun linkedPeerIp(): String? = linkedPeerIp

    /**
     * Finds the peer's real address on the P2P subnet.
     *
     * The group owner is always the DHCP server, at a fixed address, so a client can always
     * reach it. The reverse is not true: a client's address is assigned by the owner's DHCP
     * pool and is NOT reliably the first address in it. The old code assumed 192.168.49.2 and
     * sent there regardless, so whenever the peer happened to land elsewhere the transfer went
     * to an address with nothing on it and failed silently.
     *
     * So when we are the owner we look for the peer instead. The only host that answers on the
     * app's transfer port is a device running this app, which makes the probe unambiguous - and
     * it is bounded, so it cannot hang the caller.
     */
    private fun resolvePeerOnP2p(preferred: String?): String? {
        if (preferred != null && !preferred.isEmpty() && canReach(preferred)) return preferred
        for (host in 2..20) {
            val ip = "192.168.49." + host
            if (ip == preferred) continue
            if (canReach(ip)) {
                com.peerzap.qs.QsLog.add("direct", "peer answered on " + ip)
                return ip
            }
        }
        return null
    }

    /** A short TCP probe of the app's transfer port - true only if something is listening. */
    private fun canReach(ip: String): Boolean {
        val s = java.net.Socket()
        try {
            s.connect(java.net.InetSocketAddress(ip, Discovery.TRANSFER_PORT), 260)
            return true
        } catch (t: Throwable) {
            return false
        } finally {
            try { s.close() } catch (ignored: Throwable) {}
        }
    }

    private fun onConnectionChanged(intent: Intent) {
        try {
            val ni: NetworkInfo? = intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
            if (ni == null || !ni.isConnected) return
            if (mgr == null || ch == null) return
            mgr!!.requestConnectionInfo(ch, object : ConnectionInfoListener {
                override fun onConnectionInfoAvailable(info: WifiP2pInfo?) {
                    if (info == null || !info.groupFormed) return
                    // The group owner is the subnet's gateway; a client can always
                    // reach it at a fixed address. When we ARE the group owner the
                    // peer is the client, which the framework hands the next address.
                    // A client always knows the owner's address; an owner has to find the
                    // client. The probe runs off the main thread because it blocks on sockets.
                    val owner = info.isGroupOwner
                    val ownerIp = if (info.groupOwnerAddress == null)
                        GROUP_OWNER_IP
                    else
                        info.groupOwnerAddress.hostAddress
                    val guess = if (owner) FIRST_CLIENT_IP else ownerIp
                    com.peerzap.qs.QsLog.add("direct", "group formed, we are " +
                            (if (owner) "owner" else "client") + ", looking for the peer")
                    Thread(Runnable {
                        val peerIp = if (owner) resolvePeerOnP2p(guess) else ownerIp
                        if (peerIp == null) {
                            com.peerzap.qs.QsLog.add("direct",
                                    "no peer answered on the direct link - is the other" +
                                            " device running PeerZap and listening?")
                            return@Runnable
                        }
                        linkedPeerIp = peerIp
                        com.peerzap.qs.QsLog.add("direct", "peer at " + peerIp)
                        val r = onLinked
                        onLinked = null
                        if (r != null) {
                            try { r.run() } catch (t: Throwable) {
                                com.peerzap.qs.QsLog.add("direct",
                                        "onLinked threw: " + t.message)
                            }
                        }
                    }, "p2p-resolve").start()
                    /* the old code ran onLinked inline here - see the thread above */
                }
            })
        } catch (t: Throwable) {
            com.peerzap.qs.QsLog.add("direct", "connectionChanged threw: " + t.message)
        }
    }

    /**
     * Fails the pending link if no group forms in time, instead of leaving the caller waiting
     * forever with nothing in the log. Group formation involves a WPS exchange on both devices
     * and can genuinely take a while, so the window is generous.
     */
    private fun armLinkTimeout() {
        val want = connectingAddress
        if (want == null) return
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(Runnable {
            if (linkedPeerIp != null) return@Runnable              // it worked
            if (want != connectingAddress) return@Runnable          // a newer attempt replaced this one
            com.peerzap.qs.QsLog.add("direct",
                    "group did not form within 30s - the other device may have declined," +
                            " or Wi-Fi Direct may be off")
            onLinked = null
            connectingAddress = null
        }, 30000)
    }

    /** Tears the group down once a transfer is done, so Wi-Fi returns to normal. */
    fun disconnect() {
        try {
            if (mgr != null && ch != null) mgr!!.removeGroup(ch, null)
        } catch (ignored: Throwable) {}
        linkedPeerIp = null
    }
}
