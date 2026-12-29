package com.peerzap.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.ui.graphics.vector.ImageVector
import org.json.JSONArray
import org.json.JSONObject

/** Small readers for the JSON the engine hands the UI. */

fun JSONObject.s(key: String, def: String = ""): String = optString(key, def)

fun JSONObject.l(key: String): Long = optLong(key, 0)

fun JSONObject.b(key: String): Boolean = optBoolean(key, false)

fun JSONObject.strList(key: String): List<String> {
    val a = optJSONArray(key) ?: return emptyList()
    val out = ArrayList<String>(a.length())
    for (i in 0 until a.length()) out.add(a.optString(i))
    return out
}

/** Human size, the same rounding the old page used. */
fun fmtSize(n: Long): String {
    if (n < 1024) return "$n B"
    if (n < 1048576) return String.format(if (n < 10240) "%.1f KB" else "%.0f KB", n / 1024.0)
    if (n < 1073741824L) return String.format(if (n < 10485760) "%.1f MB" else "%.0f MB", n / 1048576.0)
    return String.format("%.2f GB", n / 1073741824.0)
}

fun fmtSpeed(bps: Long): String = if (bps < 1) "" else fmtSize(bps) + "/s"

fun fmtEta(sec: Long): String {
    if (sec < 0) return ""
    if (sec < 60) return "${sec}s left"
    val m = sec / 60
    val s = sec % 60
    return "${m}m ${s}s left"
}

fun timeAgo(ms: Long): String {
    val d = System.currentTimeMillis() - ms
    if (d < 60000) return "just now"
    if (d < 3600000) return "${d / 60000}m ago"
    if (d < 86400000) return "${d / 3600000}h ago"
    return "${d / 86400000}d ago"
}

fun extOf(name: String): String {
    val i = name.lastIndexOf('.')
    return if (i >= 0) name.substring(i + 1).lowercase() else ""
}

/** The icon a file name earns, by extension or MIME. */
fun fileIcon(name: String, mime: String = "", kind: String = ""): ImageVector {
    if (kind == "dir") return Icons.Rounded.Folder
    if (kind == "app") return Icons.Rounded.Apps
    if (kind == "contact") return Icons.Rounded.Person
    val x = extOf(name)
    val m = mime.lowercase()
    if (m.startsWith("image/") || x in listOf("jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "svg")) return Icons.Rounded.Image
    if (m.startsWith("video/") || x in listOf("mp4", "mov", "mkv", "webm", "3gp", "avi")) return Icons.Rounded.VideoFile
    if (m.startsWith("audio/") || x in listOf("mp3", "wav", "ogg", "m4a", "flac", "aac")) return Icons.Rounded.MusicNote
    if (x in listOf("zip", "rar", "7z", "tar", "gz", "xz", "bz2", "iso")) return Icons.Rounded.FolderZip
    if (x == "apk") return Icons.Rounded.Android
    if (x in listOf("pdf", "doc", "docx", "txt", "md", "ppt", "pptx", "xls", "xlsx", "csv", "json", "xml", "rtf", "epub")) return Icons.Rounded.Description
    return Icons.Rounded.InsertDriveFile
}

/** The file manager's twelve categories, with the labels the old page used. */
data class FileCategory(val id: String, val label: String, val icon: ImageVector)

val FILE_CATEGORIES = listOf(
    FileCategory("recent", "Recent", Icons.Rounded.Schedule),
    FileCategory("images", "Images", Icons.Rounded.Image),
    FileCategory("documents", "Documents", Icons.Rounded.Description),
    FileCategory("audio", "Audio", Icons.Rounded.MusicNote),
    FileCategory("downloads", "Downloads", Icons.Rounded.Download),
    FileCategory("screenshots", "Screenshots", Icons.Rounded.PhotoCamera),
    FileCategory("apps", "Apps", Icons.Rounded.Apps),
    FileCategory("apk", "APK", Icons.Rounded.Android),
    FileCategory("archive", "Archive", Icons.Rounded.FolderZip),
    FileCategory("files", "Files", Icons.Rounded.InsertDriveFile),
    FileCategory("folder", "Folder", Icons.Rounded.Folder),
    FileCategory("contacts", "Contacts", Icons.Rounded.Person),
)

fun categoryLabel(id: String): String = FILE_CATEGORIES.firstOrNull { it.id == id }?.label ?: "Files"

/** The accent names the old app offered, plus Pebble's own sage (no tint). */
val ACCENT_CHOICES = listOf(
    "sage" to null,
    "blue" to "#1B6EF3",
    "indigo" to "#6366F1",
    "purple" to "#8B5CF6",
    "green" to "#12B76A",
    "teal" to "#14B8A6",
    "amber" to "#F59E0B",
    "pink" to "#EC4899",
    "red" to "#EF4444",
)

fun accentHex(name: String): String? =
    ACCENT_CHOICES.firstOrNull { it.first == name }?.second ?: name.takeIf { it.startsWith("#") }

/** True when a directory listing is a contact rather than a file. */
fun JSONObject.isDir(): Boolean = optString("kind") == "dir"

fun JSONArray.toJsonObjects(): List<JSONObject> {
    val out = ArrayList<JSONObject>(length())
    for (i in 0 until length()) optJSONObject(i)?.let { out.add(it) }
    return out
}

val DirectionIcon: ImageVector get() = Icons.Rounded.ArrowUpward
val ReceiveIcon: ImageVector get() = Icons.Rounded.ArrowDownward
