package com.peerzap.core

import org.json.JSONArray
import org.json.JSONObject

/** One published release, as the update page needs it. */
data class Release(
    val version: String,
    val notes: String,
    val apkUrl: String?,
    val pageUrl: String,
    val published: String,
    val sizeBytes: Long,
    val preRelease: Boolean,
)

/**
 * The project's GitHub releases — the one place a build is published.
 *
 * It goes through [com.peerzap.Updater], the same client the old app used, so the release list, the
 * APK download and the installer all come from one place.
 */
object Releases {
    const val REPO = "SwitchToWork/PeerZap"

    /** The releases, newest first. Returns a failure with a readable message when GitHub can't be read. */
    fun fetch(): Result<List<Release>> =
        runCatching {
            val body = com.peerzap.Updater.fetchReleases(REPO, "release")
            val arr = JSONArray(body)
            val out = ArrayList<Release>(arr.length())
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                if (r.optBoolean("draft", false)) continue
                out.add(parse(r))
            }
            out
        }

    private fun parse(r: JSONObject): Release {
        var apkUrl: String? = null
        var size = 0L
        val assets = r.optJSONArray("assets")
        if (assets != null) {
            for (k in 0 until assets.length()) {
                val a = assets.optJSONObject(k) ?: continue
                if (a.optString("name", "").lowercase().endsWith(".apk")) {
                    apkUrl = a.optString("browser_download_url", null)
                    size = a.optLong("size", 0)
                    break
                }
            }
        }
        val tag = r.optString("tag_name", "").removePrefix("v")
        val published = r.optString("published_at", "").take(10)
        return Release(
            version = tag,
            notes = r.optString("body", ""),
            apkUrl = apkUrl,
            pageUrl = r.optString("html_url", "https://github.com/$REPO/releases"),
            published = published,
            sizeBytes = size,
            preRelease = r.optBoolean("prerelease", false),
        )
    }

    /** True when [version] is a higher version than [installed]. */
    fun isNewer(version: String, installed: String): Boolean =
        Changelog.compareVersions(Changelog.versionOf(version), Changelog.versionOf(installed)) > 0
}
