package com.peerzap

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.ContactsContract
import android.provider.MediaStore

import org.json.JSONArray
import org.json.JSONObject

import java.io.File
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.Comparator
import java.util.LinkedHashSet
import java.util.List
import java.util.Set

/**
 * The data behind the built-in file manager: MediaStore-backed categories
 * (recent, images, documents, audio, downloads, screenshots, apk, archive, files),
 * a plain folder browser over shared storage, the installed-apps list and the
 * contacts list.
 *
 * Every entry is returned as a small JSON object the web UI renders with the
 * app's own design language. No thumbnails are shipped over the bridge - the UI
 * draws a type icon from the name/MIME, which keeps the list fast.
 */
class Files {

    companion object {

        @JvmField
        val CATEGORIES: Array<String> = arrayOf(
                "recent", "images", "documents", "audio", "downloads", "screenshots",
                "apps", "apk", "archive", "files", "folder", "contacts"
        )

        // ------------------------------------------------------------- categories

        @JvmStatic
        fun list(ctx: Context, category: String?): JSONArray {
            val cat: String = category ?: "files"
            return when (cat) {
                "recent" -> recent(ctx)
                "images" -> media(ctx, imagesUris(ctx), null, "date", 400)
                "audio" -> media(ctx, audioUris(ctx), null, "date", 400)
                "documents" -> media(ctx, filesUris(ctx), nameLike(DOC_EXT), "date", 400)
                "downloads" -> downloads(ctx)
                "screenshots" -> screenshots(ctx)
                "apk" -> media(ctx, filesUris(ctx), nameLike(arrayOf("apk")), "date", 400)
                "archive" -> media(ctx, filesUris(ctx), nameLike(ARCHIVE_EXT), "date", 400)
                "apps" -> apps(ctx)
                "contacts" -> contacts(ctx)
                "files" -> media(ctx, filesUris(ctx), sizePositive(), "date", 500)
                else -> JSONArray()
            }
        }

        /** Counts per category, for the tiles on the overview screen. */
        @JvmStatic
        fun counts(ctx: Context): JSONObject {
            val o = JSONObject()
            for (c in CATEGORIES) {
                if ("folder" == c || "apps" == c || "contacts" == c) continue
                try { o.put(c, list(ctx, c).length()) } catch (ignored: Throwable) {}
            }
            return o
        }

        private val DOC_EXT: Array<String> = arrayOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
                "txt", "csv", "md", "rtf", "epub", "odt", "ods", "json", "xml")
        private val ARCHIVE_EXT: Array<String> = arrayOf("zip", "rar", "7z", "tar", "gz", "xz", "bz2", "iso")

        private fun filesUri(): Uri = MediaStore.Files.getContentUri("external")

        /** Every mounted storage volume - internal shared storage plus any SD card. */
        @JvmStatic
        fun volumes(ctx: Context): Array<String> {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val v = MediaStore.getExternalVolumeNames(ctx)
                    if (v != null && !v.isEmpty()) return v.toTypedArray()
                }
            } catch (ignored: Throwable) {}
            return arrayOf("external")
        }

        private fun filesUris(ctx: Context): Array<Uri> {
            val vols = volumes(ctx)
            val out = Array<Uri>(vols.size) { i -> MediaStore.Files.getContentUri(vols[i]) }
            return out
        }

        private fun imagesUris(ctx: Context): Array<Uri> {
            if (Build.VERSION.SDK_INT < 29) return arrayOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            val vols = volumes(ctx)
            val out = Array<Uri>(vols.size) { i -> MediaStore.Images.Media.getContentUri(vols[i]) }
            return out
        }

        private fun audioUris(ctx: Context): Array<Uri> {
            if (Build.VERSION.SDK_INT < 29) return arrayOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            val vols = volumes(ctx)
            val out = Array<Uri>(vols.size) { i -> MediaStore.Audio.Media.getContentUri(vols[i]) }
            return out
        }

        private fun nameLike(exts: Array<String>): String {
            val sb = StringBuilder()
            for (i in exts.indices) {
                if (i > 0) sb.append(" OR ")
                sb.append(MediaStore.MediaColumns.DISPLAY_NAME).append(" LIKE '%.").append(exts[i]).append("'")
            }
            return sb.toString()
        }

        private fun sizePositive(): String = MediaStore.MediaColumns.SIZE + " > 0"

        private fun pathLike(needle: String): String {
            if (Build.VERSION.SDK_INT >= 29)
                return MediaStore.MediaColumns.RELATIVE_PATH + " LIKE '%" + needle + "%'"
            return MediaStore.MediaColumns.DATA + " LIKE '%" + needle + "%'"
        }

        private fun recent(ctx: Context): JSONArray {
            return media(ctx, filesUris(ctx), sizePositive(), "date", 250)
        }

        private fun downloads(ctx: Context): JSONArray {
            return media(ctx, filesUris(ctx), "(" + sizePositive() + ") AND (" + pathLike("Download") + ")", "date", 300)
        }

        private fun screenshots(ctx: Context): JSONArray {
            val sel = "(" + sizePositive() + ") AND (" + pathLike("Screenshot") + ")"
            return media(ctx, filesUris(ctx), sel, "date", 300)
        }

        // ------------------------------------------------------------- MediaStore

        /** Queries every volume and merges the rows. */
        private fun media(ctx: Context, uris: Array<Uri>?, selection: String?, order: String?, limit: Int): JSONArray {
            val out = JSONArray()
            if (uris == null) return out
            for (u in uris) {
                if (out.length() >= limit) break
                val part = mediaOne(ctx, u, selection, order, limit - out.length())
                for (i in 0 until part.length()) out.put(part.opt(i))
            }
            return out
        }

        private fun mediaOne(ctx: Context, uri: Uri, selection: String?, order: String?, limit: Int): JSONArray {
            val out = JSONArray()
            val cr = ctx.contentResolver
            val modern = Build.VERSION.SDK_INT >= 29
            val cols: Array<String> = if (modern)
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED,
                        MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.RELATIVE_PATH)
            else
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED,
                        MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATA)
            val sort = if ("date" == order)
                MediaStore.MediaColumns.DATE_ADDED + " DESC"
            else
                MediaStore.MediaColumns.DISPLAY_NAME + " ASC"
            var c: Cursor? = null
            try {
                c = cr.query(uri, cols, selection, null, sort)
                if (c == null) return out
                val iId = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val iName = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val iSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val iDate = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val iMime = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val iPath = c.getColumnIndex(cols[5])
                while (c.moveToNext() && out.length() < limit) {
                    val name = if (iName >= 0) c.getString(iName) else null
                    if (name == null || name.isEmpty()) continue
                    if (name.startsWith(".")) continue                    // hidden
                    val o = JSONObject()
                    val id = if (iId >= 0) c.getLong(iId) else -1
                    o.put("kind", "file")
                    o.put("name", name)
                    o.put("uri", ContentUris.withAppendedId(uri, id).toString())
                    o.put("size", if (iSize >= 0) c.getLong(iSize) else 0L)
                    o.put("date", if (iDate >= 0) c.getLong(iDate) * 1000L else 0L)
                    o.put("mime", if (iMime >= 0) "" + c.getString(iMime) else "")
                    o.put("path", if (iPath >= 0) "" + c.getString(iPath) else "")
                    out.put(o)
                }
            } catch (ignored: Throwable) {
            } finally {
                if (c != null) try { c.close() } catch (ignored: Throwable) {}
            }
            return out
        }

        // ----------------------------------------------------------------- folders

        /**
         * Storage roots the browser can start from: internal shared storage plus any
         * SD card / other mounted volume, with a name and a removable flag for each.
         */
        @JvmStatic
        fun roots(ctx: Context): JSONArray {
            val out = JSONArray()
            val seen = LinkedHashSet<String>()
            try {
                val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager?
                if (sm != null) {
                    val vols = sm.storageVolumes
                    if (vols != null) for (v in vols) {
                        var dir: File? = null
                        try { if (Build.VERSION.SDK_INT >= 30) dir = v.directory } catch (ignored: Throwable) {}
                        if (dir == null) {
                            try {
                                val uuid = v.uuid
                                if (uuid != null) dir = File("/storage/" + uuid)
                            } catch (ignored: Throwable) {}
                        }
                        if (dir == null || !dir.isDirectory || !dir.canRead()) continue
                        var label: String? = null
                        try { label = v.getDescription(ctx) } catch (ignored: Throwable) {}
                        if (label == null || label.trim().isEmpty()) label = dir.name
                        var removable = false
                        try { removable = v.isRemovable } catch (ignored: Throwable) {}
                        addRoot(out, seen, dir, label, removable)
                    }
                }
            } catch (ignored: Throwable) {}

            // always offer the primary shared storage
            try { addRoot(out, seen, Environment.getExternalStorageDirectory(), "Internal storage", false) }
            catch (ignored: Throwable) {}

            // and anything else mounted under /storage (an SD card is /storage/XXXX-XXXX)
            try {
                val kids = File("/storage").listFiles()
                if (kids != null) for (f in kids) {
                    if (!f.isDirectory || !f.canRead()) continue
                    val removable = "emulated" != f.name && "self" != f.name
                    addRoot(out, seen, f, if (removable) "SD card (" + f.name + ")" else f.name, removable)
                }
            } catch (ignored: Throwable) {}
            return out
        }

        private fun addRoot(out: JSONArray, seen: MutableSet<String>, dir: File, label: String, removable: Boolean) {
            try {
                val p = dir.canonicalPath
                if (!seen.add(p)) return
                val o = JSONObject()
                o.put("kind", "root")
                o.put("name", label)
                o.put("path", p)
                o.put("removable", removable)
                out.put(o)
            } catch (ignored: Throwable) {}
        }

        /** Contents of one folder: sub-folders first, then files. */
        @JvmStatic
        fun folder(ctx: Context, path: String?): JSONArray {
            val out = JSONArray()
            if (path == null || path.isEmpty()) return out
            val dir = File(path)
            if (!dir.isDirectory || !dir.canRead()) return out
            val kids = dir.listFiles() ?: return out
            val list = ArrayList(Arrays.asList(*kids))
            Collections.sort(list, object : Comparator<File> {
                override fun compare(a: File, b: File): Int {
                    if (a.isDirectory != b.isDirectory) return if (a.isDirectory) -1 else 1
                    return a.name.compareTo(b.name, ignoreCase = true)
                }
            })
            var n = 0
            for (f in list) {
                if (f.name.startsWith(".")) continue
                if (n++ > 800) break
                try {
                    val o = JSONObject()
                    o.put("kind", if (f.isDirectory) "dir" else "file")
                    o.put("name", f.name)
                    o.put("path", f.absolutePath)
                    o.put("size", if (f.isDirectory) 0L else f.length())
                    o.put("date", f.lastModified())
                    o.put("mime", if (f.isDirectory) "" else FileUtil.mimeFromName(f.name))
                    if (!f.isDirectory) o.put("uri", ReceivedFileProvider.uriFor(f.absolutePath).toString())
                    out.put(o)
                } catch (ignored: Throwable) {}
            }
            return out
        }

        // -------------------------------------------------------------------- apps

        @JvmStatic
        fun apps(ctx: Context): JSONArray {
            val out = JSONArray()
            try {
                val pm = ctx.packageManager
                val list = pm.getInstalledApplications(0)
                Collections.sort(list, object : Comparator<ApplicationInfo> {
                    override fun compare(a: ApplicationInfo, b: ApplicationInfo): Int {
                        return ("" + a.loadLabel(pm)).compareTo("" + b.loadLabel(pm), ignoreCase = true)
                    }
                })
                for (ai in list) {
                    try {
                        val o = JSONObject()
                        o.put("kind", "app")
                        o.put("name", "" + pm.getApplicationLabel(ai))
                        o.put("package", ai.packageName)
                        val src = ai.sourceDir
                        o.put("path", src ?: "")
                        val size = if (src == null) 0L else File(src).length()
                        o.put("size", size)
                        o.put("system", (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
                        try {
                            o.put("version", "" + pm.getPackageInfo(ai.packageName, 0).versionName)
                        } catch (ignored: Throwable) {}
                        o.put("launchable", pm.getLaunchIntentForPackage(ai.packageName) != null)
                        out.put(o)
                    } catch (ignored: Throwable) {}
                }
            } catch (ignored: Throwable) {}
            return out
        }

        // ---------------------------------------------------------------- contacts

        @JvmStatic
        fun contacts(ctx: Context): JSONArray {
            val out = JSONArray()
            var c: Cursor? = null
            try {
                val proj = arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                c = ctx.contentResolver.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")
                if (c == null) return out
                val seen = java.util.HashSet<String>()
                val iName = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val iNum = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext() && out.length() < 800) {
                    val name = if (iName >= 0) c.getString(iName) else null
                    val num = if (iNum >= 0) c.getString(iNum) else null
                    if (name == null || name.isEmpty()) continue
                    val key = name + "|" + num
                    if (!seen.add(key)) continue
                    val o = JSONObject()
                    o.put("kind", "contact")
                    o.put("name", name)
                    o.put("number", num ?: "")
                    out.put(o)
                }
            } catch (ignored: Throwable) {
            } finally {
                if (c != null) try { c.close() } catch (ignored: Throwable) {}
            }
            return out
        }

        // ------------------------------------------------------------------ details

        @JvmStatic
        fun info(ctx: Context, ref: String?): JSONObject {
            val o = JSONObject()
            try {
                o.put("ref", ref)
                if (ref != null && ref.startsWith("content://")) {
                    val c = ctx.contentResolver.query(Uri.parse(ref),
                            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
                                    MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_ADDED),
                            null, null, null)
                    if (c != null && c.moveToFirst()) {
                        o.put("name", "" + c.getString(0))
                        o.put("size", c.getLong(1))
                        o.put("mime", "" + c.getString(2))
                        o.put("date", c.getLong(3) * 1000L)
                        c.close()
                    }
                } else if (ref != null && ref.startsWith("file://")) {
                    val f = File(Uri.parse(ref).path)
                    o.put("name", f.name)
                    o.put("size", f.length())
                    o.put("date", f.lastModified())
                    o.put("mime", FileUtil.mimeFromName(f.name))
                    o.put("path", f.absolutePath)
                }
            } catch (ignored: Throwable) {}
            return o
        }
    }
}
