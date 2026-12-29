package com.peerzap

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

import org.json.JSONArray
import org.json.JSONObject

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update from GitHub releases, the way the other Gitly-based apps do it.
 *
 * Two steps, deliberately separate: [fetchReleases] only asks GitHub what exists, and
 * [downloadAndInstall] only runs when the user taps Update. Nothing is downloaded without
 * that tap.
 *
 * Only two hosts are reachable, both HTTPS: the GitHub API for the release list, and
 * github.com / objects.githubusercontent.com for the asset itself. A URL that points anywhere
 * else is refused, so a malformed or tampered release cannot make the app fetch from elsewhere.
 */
internal class Updater private constructor() {

    interface Progress {
        fun onProgress(done: Long, total: Long)
    }

    companion object {

        internal const val API = "https://api.github.com/repos/"

        /** Hosts we will ever fetch from. Anything else is refused before a socket is opened. */
        private fun hostAllowed(hostIn: String?): Boolean {
            if (hostIn == null) return false
            val host = hostIn.lowercase()
            return host == "api.github.com" ||
                    host == "github.com" ||
                    host == "objects.githubusercontent.com" ||
                    host == "raw.githubusercontent.com" ||
                    host == "codeload.github.com"
        }

        private fun checkUrl(u: URL) {
            if (!"https".equals(u.protocol, ignoreCase = true)) throw IOException("Not HTTPS")
            if (!hostAllowed(u.host)) throw IOException("Host not allowed: " + u.host)
        }

        private fun open(u: URL): HttpURLConnection {
            checkUrl(u)
            val c = u.openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 20000
            // GitHub refuses requests with no User-Agent
            c.setRequestProperty("User-Agent", "PeerZap-Updater")
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.instanceFollowRedirects = true
            return c
        }

        /**
         * One answer from GitHub. [notModified] means the caller's cached copy is still good —
         * a 304 costs nothing against GitHub's per-IP request budget, where a fresh 200 does.
         */
        internal class Fetched(val body: String?, val etag: String?, val notModified: Boolean)

        /** The release list, asking GitHub to answer 304 when the caller's copy is still current. */
        @JvmStatic
        fun fetchReleasesConditional(repo: String?, channel: String?, etag: String?): Fetched {
            if (repo == null || !repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")))
                throw IOException("Repository must be owner/name")
            val u = URL(API + repo + "/releases?per_page=10")
            val c = open(u)
            try {
                if (etag != null && etag.isNotEmpty()) c.setRequestProperty("If-None-Match", etag)
                val code = c.responseCode
                if (code == 304) return Fetched(null, etag, true)
                if (code == 403 || code == 429) throw IOException("GitHub is rate-limiting this device. Try again later.")
                if (code == 404) throw IOException("Repository not found: " + repo)
                if (code != 200) throw IOException("GitHub answered " + code)
                val input = c.inputStream
                val b = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var n = 0
                try {
                    while (true) {
                        n = input.read(buf)
                        if (n <= 0) break
                        b.write(buf, 0, n)
                        if (b.size() > 1024 * 1024) throw IOException("Answer too large")
                    }
                } finally {
                    input.close()
                }
                return Fetched(b.toString("UTF-8"), c.getHeaderField("ETag"), false)
            } finally {
                c.disconnect()
            }
        }

        /**
         * The newest tag, read from github.com's own /releases/latest redirect.
         *
         * That page is not the API and is not rate-limited by the same budget, so it still answers
         * when api.github.com has told this IP to come back later.
         */
        @JvmStatic
        fun latestTagViaRedirect(repo: String?): String? {
            if (repo == null) return null
            try {
                val u = URL("https://github.com/" + repo + "/releases/latest")
                val c = u.openConnection() as HttpURLConnection
                c.connectTimeout = 10000
                c.readTimeout = 10000
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", "PeerZap-Updater")
                try {
                    val code = c.responseCode
                    if (code in 300..399) {
                        val loc = c.getHeaderField("Location") ?: return null
                        val i = loc.lastIndexOf("/tag/")
                        if (i >= 0) return loc.substring(i + 5)
                    }
                    return null
                } finally {
                    c.disconnect()
                }
            } catch (t: Throwable) {
                return null
            }
        }

        /** The release list for a repository, as JSON. Returns the body or throws. */
        @JvmStatic
        fun fetchReleases(repo: String?, channel: String?): String {
            if (repo == null || !repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")))
                throw IOException("Repository must be owner/name")
            val u = URL(API + repo + "/releases?per_page=10")
            val c = open(u)
            try {
                val code = c.responseCode
                if (code == 403 || code == 429) throw IOException("GitHub is rate-limiting this device. Try again later.")
                if (code == 404) throw IOException("Repository not found: " + repo)
                if (code != 200) throw IOException("GitHub answered " + code)
                val input = c.inputStream
                val b = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var n = 0
                try {
                    while (true) {
                        n = input.read(buf)
                        if (n <= 0) break
                        b.write(buf, 0, n)
                        if (b.size() > 1024 * 1024) throw IOException("Answer too large")
                    }
                } finally {
                    input.close()
                }
                return b.toString("UTF-8")
            } finally {
                c.disconnect()
            }
        }

        /**
         * Downloads an APK to cache and opens the system installer.
         *
         * Progress is reported through onProgress(done, total) on the calling thread; the
         * caller decides whether to hop to the UI thread.
         */
        @JvmStatic
        fun downloadApk(ctx: Context, url: String?, tag: String?, cb: Progress?): File {
            val u = URL(url)
            val c = open(u)
            val dir = File(ctx.cacheDir, "updates")
            if (!dir.exists() && !dir.mkdirs()) throw IOException("Cannot create the download folder")
            val safe = if (tag == null) "update" else tag.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val out = File(dir, "PeerZap-" + safe + ".apk")
            val part = File(dir, out.name + ".part")
            try {
                val code = c.responseCode
                if (code != 200) throw IOException("Download failed: " + code)
                val total = c.contentLengthLong
                val input = c.inputStream
                val o = FileOutputStream(part)
                try {
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var n = 0
                    while (true) {
                        n = input.read(buf)
                        if (n <= 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (cb != null) cb.onProgress(done, total)
                    }
                    o.fd.sync()
                } finally {
                    try { o.close() } catch (ignored: Throwable) {}
                    try { input.close() } catch (ignored: Throwable) {}
                }
                // only a complete file gets the real name, so a partial download is never installable
                if (!part.renameTo(out)) throw IOException("Cannot finish the download")
                return out
            } catch (t: Throwable) {
                try { part.delete() } catch (ignored: Throwable) {}
                throw t
            } finally {
                c.disconnect()
            }
        }

        /** True if this device will let us open the installer without the user changing a setting. */
        @JvmStatic
        fun canInstall(ctx: Context): Boolean {
            try {
                if (Build.VERSION.SDK_INT < 26) return true
                return ctx.packageManager.canRequestPackageInstalls()
            } catch (t: Throwable) {
                return true
            }
        }

        /** Sends the user to the "install unknown apps" screen for this app. */
        @JvmStatic
        fun requestInstallPermission(act: Activity) {
            try {
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + act.packageName))
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                act.startActivity(i)
            } catch (ignored: Throwable) {}
        }

        /** Opens the system installer for a downloaded APK. */
        @JvmStatic
        fun install(act: Activity, apk: File?) {
            if (apk == null || !apk.exists()) throw IOException("The download is missing")
            val uri = ReceivedFileProvider.uriFor(apk.absolutePath)
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, "application/vnd.android.package-archive")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            act.startActivity(i)
        }

        /** The newest usable release in a list, or null. Used so both sides agree on the choice. */
        @JvmStatic
        fun pick(list: JSONArray?, stableOnly: Boolean): JSONObject? {
            if (list == null) return null
            for (i in 0 until list.length()) {
                val r = list.optJSONObject(i)
                if (r == null) continue
                if (r.optBoolean("draft", false)) continue
                if (stableOnly && r.optBoolean("prerelease", false)) continue
                val assets = r.optJSONArray("assets")
                if (assets == null) continue
                for (k in 0 until assets.length()) {
                    val a = assets.optJSONObject(k)
                    if (a != null && a.optString("name", "").lowercase().endsWith(".apk")) return r
                }
            }
            return null
        }
    }
}
