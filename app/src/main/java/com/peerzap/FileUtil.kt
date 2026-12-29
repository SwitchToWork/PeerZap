package com.peerzap

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap

import org.json.JSONObject

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/** Content-URI metadata helpers and streaming save of received files. */
class FileUtil {

    interface Progress {
        fun onBytes(written: Long)
    }

    companion object {

        /** Best-effort display name for a content:// or file:// uri. */
        @JvmStatic
        fun displayName(ctx: Context, u: Uri?): String {
            if (u == null) return "file"
            if ("file" == u.scheme) {
                val p = u.lastPathSegment
                return p ?: "file"
            }
            var c: Cursor? = null
            try {
                c = ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                if (c != null && c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) {
                        val n = c.getString(i)
                        if (n != null && !n.isEmpty()) return n
                    }
                }
            } catch (ignored: Throwable) {
            } finally {
                if (c != null) try { c.close() } catch (ignored: Throwable) {}
            }
            val p = u.lastPathSegment
            return p ?: "file"
        }

        /** Size in bytes, or -1 when unknown. */
        @JvmStatic
        fun size(ctx: Context, u: Uri?): Long {
            if (u == null) return -1
            if ("file" == u.scheme) {
                try { val f = File(u.path); return f.length() } catch (t: Throwable) { return -1 }
            }
            var c: Cursor? = null
            try {
                c = ctx.contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)
                if (c != null && c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.SIZE)
                    if (i >= 0 && !c.isNull(i)) return c.getLong(i)
                }
            } catch (ignored: Throwable) {
            } finally {
                if (c != null) try { c.close() } catch (ignored: Throwable) {}
            }
            return -1
        }

        @JvmStatic
        fun mime(ctx: Context, u: Uri, name: String?): String {
            try {
                val m = ctx.contentResolver.getType(u)
                if (m != null && !m.isEmpty()) return m
            } catch (ignored: Throwable) {}
            return mimeFromName(name)
        }

        @JvmStatic
        fun mimeFromName(name: String?): String {
            if (name == null) return "application/octet-stream"
            val dot = name.lastIndexOf('.')
            if (dot < 0) return "application/octet-stream"
            val ext = name.substring(dot + 1).lowercase()
            val m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            return if (m == null) "application/octet-stream" else m
        }

        @JvmStatic
        fun open(ctx: Context, u: Uri): InputStream? {
            return ctx.contentResolver.openInputStream(u)
        }

        /** Strip path separators so a hostile filename cannot escape the target folder. */
        @JvmStatic
        fun safeName(name: String?): String {
            var s: String = if (name == null || name.trim().isEmpty()) "file" else name
            s = s.replace('\\', '_').replace('/', '_').trim()
            if (s == "." || s == "..") s = "file"
            if (s.length > 160) {
                val dot = s.lastIndexOf('.')
                val ext = if (dot > 0) s.substring(dot) else ""
                s = s.substring(0, 120) + ext
            }
            return s
        }

        private fun uniqueName(dir: File, name: String): String {
            val f = File(dir, name)
            if (!f.exists()) return name
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            for (i in 1 until 10000) {
                val cand = base + " (" + i + ")" + ext
                if (!File(dir, cand).exists()) return cand
            }
            return base + "_" + System.currentTimeMillis() + ext
        }

        /**
         * Streams a received file to the public Downloads folder (API 29+ via MediaStore,
         * older via the legacy public directory), falling back to the app's own external
         * files directory when the public location is unavailable.
         *
         * @return JSONObject {name, path, uri, size}
         */
        @JvmStatic
        fun saveReceived(ctx: Context, rawName: String?, mime: String?, size: Long,
                         input: InputStream, cb: Progress?): JSONObject {
            var name = safeName(rawName)
            val dirName = Store(ctx).saveDirName()
            val out = JSONObject()

            if (Build.VERSION.SDK_INT >= 29) {
                val cr = ctx.contentResolver
                var uri: Uri? = null
                try {
                    val rel = Environment.DIRECTORY_DOWNLOADS + "/" + dirName
                    name = uniqueMediaStoreName(cr, rel, name)
                    val v = ContentValues()
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    if (mime != null && !mime.isEmpty()) v.put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                    v.put(MediaStore.MediaColumns.IS_PENDING, 1)
                    uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                } catch (e: Exception) {
                    uri = null
                }
                if (uri != null) {
                    try {
                        val os = cr.openOutputStream(uri)
                        if (os == null) throw Exception("no output stream")
                        copy(input, os, cb)
                        val done = ContentValues()
                        done.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        cr.update(uri, done, null, null)
                        out.put("name", name)
                        out.put("path", "Download/" + dirName + "/" + name)
                        out.put("uri", uri.toString())
                        out.put("size", size)
                        return out
                    } catch (e: Exception) {
                        // remove the incomplete entry and report the failure - do not
                        // silently write a second copy somewhere else
                        try { cr.delete(uri, null, null) } catch (ignored: Throwable) {}
                        throw e
                    }
                }
            } else {
                try {
                    val dir = File(Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS), dirName)
                    if (!dir.exists()) dir.mkdirs()
                    name = uniqueName(dir, name)
                    val f = File(dir, name)
                    val fos = FileOutputStream(f)
                    copy(input, fos, cb)
                    out.put("name", name)
                    out.put("path", "Download/" + dirName + "/" + name)
                    out.put("uri", ReceivedFileProvider.uriFor(f.absolutePath).toString())
                    out.put("size", size)
                    return out
                } catch (e: Exception) {
                    // fall through
                }
            }

            // Fallback: app-specific external files dir (always writable, no permission)
            val base: File = ctx.getExternalFilesDir(null) ?: ctx.filesDir
            val dir = File(base, "received")
            if (!dir.exists()) dir.mkdirs()
            name = uniqueName(dir, name)
            val f = File(dir, name)
            val fos = FileOutputStream(f)
            copy(input, fos, cb)
            out.put("name", name)
            out.put("path", f.absolutePath)
            out.put("uri", ReceivedFileProvider.uriFor(f.absolutePath).toString())
            out.put("size", size)
            return out
        }

        private fun uniqueMediaStoreName(cr: ContentResolver, rel: String, name: String): String {
            try {
                val q = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val c = cr.query(q, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                        MediaStore.MediaColumns.RELATIVE_PATH + "=?", arrayOf(rel), null)
                val have = java.util.HashSet<String>()
                if (c != null) {
                    while (c.moveToNext()) {
                        val n = c.getString(0)
                        if (n != null) have.add(n)
                    }
                    c.close()
                }
                if (!have.contains(name)) return name
                val dot = name.lastIndexOf('.')
                val base = if (dot > 0) name.substring(0, dot) else name
                val ext = if (dot > 0) name.substring(dot) else ""
                for (i in 1 until 10000) {
                    val cand = base + " (" + i + ")" + ext
                    if (!have.contains(cand)) return cand
                }
            } catch (ignored: Throwable) {}
            return name
        }

        private fun copy(input: InputStream, out: OutputStream, cb: Progress?) {
            val buf = ByteArray(64 * 1024)
            var total = 0L
            var n = 0
            try {
                while (true) {
                    n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                    if (cb != null) cb.onBytes(total)
                }
                out.flush()
            } finally {
                try { input.close() } catch (ignored: Throwable) {}
                try { out.close() } catch (ignored: Throwable) {}
            }
        }
    }
}
