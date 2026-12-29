package com.peerzap.core

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** What Telegram's own preview page says about a channel. */
data class TelegramInfo(
    val title: String,
    val members: String?,
    val photoUrl: String?,
)

/**
 * Reads a channel's public preview page.
 *
 * Telegram has no open API for a channel's title, picture or member count, so the page it serves to
 * a browser is the source: it carries all three as `og:` tags and a member line. A failure returns
 * null and the card falls back to the handle, which never needs the network.
 */
object TelegramDirectory {
    private val titlePattern = Regex("<meta property=\"og:title\" content=\"([^\"]+)\"")
    private val photoPattern = Regex("<meta property=\"og:image\" content=\"([^\"]+)\"")
    private val membersPattern = Regex("tgme_page_extra\">([^<]+)<")

    private val cache = mutableMapOf<String, TelegramInfo?>()

    /** The last answer for [handle], if there is one — so a re-composed card starts filled in. */
    fun cached(handle: String): TelegramInfo? = synchronized(cache) { cache[handle] }

    suspend fun fetch(handle: String): TelegramInfo? =
        withContext(Dispatchers.IO) {
            synchronized(cache) { cache[handle] }?.let { return@withContext it }
            val info =
                runCatching {
                    val body = get("https://t.me/$handle")
                    val name = titlePattern.find(body)?.groupValues?.get(1)?.trim() ?: return@runCatching null
                    TelegramInfo(
                        title = name,
                        members = membersPattern.find(body)?.groupValues?.get(1)?.trim(),
                        photoUrl = photoPattern.find(body)?.groupValues?.get(1),
                    )
                }.getOrNull()
            synchronized(cache) { cache[handle] = info }
            info
        }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("Accept-Language", "en")
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) PeerZap")
            if (c.responseCode != 200) return ""
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

/**
 * The pictures the app has already decoded, kept in memory — an LRU of 48 entries, so a channel
 * card that scrolls back into view draws its picture on the first frame.
 */
object ImageMemory {
    private const val MAX = 48

    private val entries =
        object : LinkedHashMap<String, ImageBitmap>(MAX, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>): Boolean =
                size > MAX
        }

    fun get(key: String): ImageBitmap? = synchronized(entries) { entries[key] }

    fun put(key: String, bitmap: ImageBitmap) {
        synchronized(entries) { entries[key] = bitmap }
    }
}
