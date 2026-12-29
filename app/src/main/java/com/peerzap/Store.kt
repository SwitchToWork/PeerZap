package com.peerzap

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings

import org.json.JSONArray
import org.json.JSONObject

import java.util.UUID

/** Local persistence: device identity, settings and transfer history. */
class Store(c: Context) {

    private val sp: SharedPreferences

    companion object {
        private const val PREF = "quickshare"

        private fun defaultName(c: Context): String {
            val m = if (Build.MANUFACTURER == null) "" else Build.MANUFACTURER
            val mo = if (Build.MODEL == null) "" else Build.MODEL
            var s = (m + " " + mo).trim()
            if (s.isEmpty()) s = "Android device"
            // Title-case the manufacturer, keep the model as-is
            if (s.length > 0) s = Character.toUpperCase(s[0]) + s.substring(1)
            return s
        }
    }

    init {
        sp = c.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    }

    fun deviceId(): String {
        var id = sp.getString("deviceId", null)
        if (id == null) {
            id = UUID.randomUUID().toString().replace("-", "").substring(0, 12)
            sp.edit().putString("deviceId", id).apply()
        }
        return id
    }

    fun deviceName(c: Context): String {
        var n = sp.getString("deviceName", null)
        if (n == null || n.trim().isEmpty()) n = defaultName(c)
        return n
    }

    fun setDeviceName(n: String?) { sp.edit().putString("deviceName", n).apply() }

    /**
     * A peer's real name, learned from a connection. Stock Quick Share does not
     * always advertise its name in the mDNS record, so the browse list has nothing
     * to show until we have talked to the device once. Keyed by address, which is
     * the one thing the browse result and a live connection share.
     */
    fun peerNameFor(ip: String?): String? {
        if (ip == null || ip.isEmpty()) return null
        return sp.getString("peer:" + ip, null)
    }

    fun rememberPeerName(ip: String?, name: String?) {
        if (ip == null || ip.isEmpty() || name == null || name.trim().isEmpty()) return
        sp.edit().putString("peer:" + ip, name.trim()).apply()
    }

    fun visible(): Boolean = sp.getBoolean("visible", true)
    fun setVisible(v: Boolean) { sp.edit().putBoolean("visible", v).apply() }

    fun saveDirName(): String = sp.getString("saveDir", "PeerZap")!!
    fun setSaveDirName(d: String?) { sp.edit().putString("saveDir", d).apply() }

    fun notifyIncoming(): Boolean = sp.getBoolean("notifyIncoming", true)
    fun setNotifyIncoming(v: Boolean) { sp.edit().putBoolean("notifyIncoming", v).apply() }

    fun notifyComplete(): Boolean = sp.getBoolean("notifyComplete", true)
    fun setNotifyComplete(v: Boolean) { sp.edit().putBoolean("notifyComplete", v).apply() }

    fun autoAccept(): Boolean = sp.getBoolean("autoAccept", false)
    fun setAutoAccept(v: Boolean) { sp.edit().putBoolean("autoAccept", v).apply() }

    // ---- appearance (kept natively so the panel matches the app exactly) ----

    fun theme(): String? = sp.getString("theme", "light")
    fun setTheme(v: String?) { sp.edit().putString("theme", v).apply() }

    fun accent(): String? = sp.getString("accent", "sage")
    fun setAccent(v: String?) { sp.edit().putString("accent", v).apply() }

    fun glow(): Boolean = sp.getBoolean("glow", true)
    fun setGlow(v: Boolean) { sp.edit().putBoolean("glow", v).apply() }

    /** The frosted-glass surface on the panel and the bottom sheets. */
    fun glass(): Boolean = sp.getBoolean("glass", true)
    fun setGlass(v: Boolean) { sp.edit().putBoolean("glass", v).apply() }

    /** Experimental: talk to stock Google Quick Share over Wi-Fi LAN. */
    /** Which launcher icon style the user picked. */
    fun iconStyle(): String? = sp.getString("iconStyle", "light")
    fun setIconStyle(v: String?) { sp.edit().putString("iconStyle", v).apply() }

    /** True once the panel has shown its one-time note that closing it does not stop a transfer. */
    fun panelHintShown(): Boolean = sp.getBoolean("panelHint", false)

    fun setPanelHintShown(v: Boolean) { sp.edit().putBoolean("panelHint", v).apply() }

    /** The last release list GitHub gave us, and its ETag, so a rate-limited check still answers. */
    fun releaseCacheJson(): String? = sp.getString("releaseCache", null)

    fun releaseEtag(): String? = sp.getString("releaseEtag", null)

    fun setReleaseCache(json: String?, etag: String?) {
        sp.edit().putString("releaseCache", json).putString("releaseEtag", etag).apply()
    }

    /** Bluetooth transfer / discovery — off by default, switched on in Settings. */
    fun btEnabled(): Boolean = sp.getBoolean("bt", false)

    fun setBtEnabled(v: Boolean) { sp.edit().putBoolean("bt", v).apply() }

    fun qsCompat(): Boolean = sp.getBoolean("qsCompat", true)   // on by default

    /** Strict mode: nothing runs in the background. The listener only lives while the
     *  app or the panel is actually on screen. */
    fun strictMode(): Boolean = sp.getBoolean("strictMode", false)
    fun setStrictMode(v: Boolean) { sp.edit().putBoolean("strictMode", v).apply() }
    fun setQsCompat(v: Boolean) { sp.edit().putBoolean("qsCompat", v).apply() }

    /** Hex for the current accent, used to tint notifications. */
    fun accentHex(): String {
        val a = accent()
        // a custom accent is already a hex value - use it as-is
        if (a != null && a.startsWith("#") && a.length == 7) return a
        if ("sage" == a) return "#4C6B2F"
        if ("purple" == a) return "#8B5CF6"
        if ("green" == a) return "#12B76A"
        if ("pink" == a) return "#EC4899"
        if ("amber" == a) return "#F59E0B"
        if ("teal" == a) return "#14B8A6"
        if ("red" == a) return "#EF4444"
        if ("indigo" == a) return "#6366F1"
        return "#1B6EF3"
    }

    // ---- history ----

    @Synchronized
    fun history(): JSONArray {
        try {
            return JSONArray(sp.getString("history", "[]"))
        } catch (e: Exception) {
            return JSONArray()
        }
    }

    /** Prepend a completed/failed transfer record; keeps the newest 200. */
    @Synchronized
    fun addHistory(entry: JSONObject) {
        val a = history()
        val out = JSONArray()
        out.put(entry)
        var i = 0
        while (i < a.length() && out.length() < 200) { out.put(a.opt(i)); i++ }
        sp.edit().putString("history", out.toString()).apply()
    }

    @Synchronized
    fun clearHistory() { sp.edit().putString("history", "[]").apply() }

    /** Remove a single history entry by id. */
    @Synchronized
    fun removeHistory(id: String?) {
        val a = history()
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o == null) continue
            if (id != null && id == o.optString("id")) continue
            out.put(o)
        }
        sp.edit().putString("history", out.toString()).apply()
    }
}
