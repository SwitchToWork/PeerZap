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

    /**
     * The releases, newest first. Returns a failure with a readable message when GitHub can't be read.
     *
     * GitHub rate-limits the API per IP, and a phone shares its IP with everyone else on that
     * network, so a plain GET fails often. Three things keep the page working anyway: the request
     * carries the ETag of the last answer (a 304 does not count against the budget), the last
     * good list is cached and used when GitHub says no, and when there is no cache the tag is
     * read from github.com's own /releases/latest redirect, which is not the API.
     */
    fun fetch(ctx: android.content.Context? = null): Result<List<Release>> =
        runCatching {
            val st = ctx?.let { com.peerzap.Store(it) }
            val cached = st?.releaseCacheJson()
            try {
                val f = com.peerzap.Updater.fetchReleasesConditional(REPO, "release", st?.releaseEtag())
                if (f.notModified) {
                    if (cached != null) return@runCatching parseList(cached)
                    val body = com.peerzap.Updater.fetchReleases(REPO, "release")
                    st?.setReleaseCache(body, null)
                    return@runCatching parseList(body)
                }
                val body = f.body ?: throw java.io.IOException("GitHub sent an empty answer")
                st?.setReleaseCache(body, f.etag)
                parseList(body)
            } catch (t: Throwable) {
                val fromCache = if (cached != null) runCatching { parseList(cached) }.getOrNull() else null
                fromCache ?: fallbackViaWeb() ?: throw t
            }
        }

    private fun parseList(body: String): List<Release> {
        val arr = JSONArray(body)
        val out = ArrayList<Release>(arr.length())
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            if (r.optBoolean("draft", false)) continue
            out.add(parse(r))
        }
        return out
    }

    /** No API answer and nothing cached: read the newest tag off the plain releases page. */
    private fun fallbackViaWeb(): List<Release>? {
        val tag = com.peerzap.Updater.latestTagViaRedirect(REPO) ?: return null
        val ver = tag.removePrefix("v")
        return listOf(
            Release(
                version = ver,
                notes = "",
                apkUrl = "https://github.com/$REPO/releases/download/$tag/PeerZap-$tag.apk",
                pageUrl = "https://github.com/$REPO/releases/tag/$tag",
                published = "",
                sizeBytes = 0,
                preRelease = false,
            ),
        )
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
