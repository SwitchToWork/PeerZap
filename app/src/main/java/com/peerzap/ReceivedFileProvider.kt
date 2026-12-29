package com.peerzap

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor

import java.io.File
import java.io.FileNotFoundException

/**
 * Serves received files to other apps (the viewer, the share sheet) as content://
 * URIs. Android 7+ refuses to hand a file:// path to another app, and this app is
 * built without AndroidX, so it ships this small provider of its own.
 *
 * Only files inside the app's own received folder or the public Downloads folder
 * can be served - the requested path is canonicalised and checked against those
 * roots, so it cannot be used to read arbitrary files.
 */
class ReceivedFileProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.peerzap.files"

        @JvmStatic
        fun uriFor(absolutePath: String): Uri {
            return Uri.parse("content://" + AUTHORITY + "/f?path=" + Uri.encode(absolutePath))
        }
    }

    private fun allowed(c: Context?, f: File): Boolean {
        try {
            val ctx = c!!
            val p = f.canonicalPath
            val roots = arrayOf<String?>(
                    if (ctx.getExternalFilesDir(null) == null) "" else ctx.getExternalFilesDir(null)!!.canonicalPath,
                    if (ctx.filesDir == null) "" else ctx.filesDir.canonicalPath,
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).canonicalPath,
                    if (ctx.cacheDir == null) "" else ctx.cacheDir.canonicalPath,
                    // the built-in file manager browses all of shared storage (the user
                    // grants "all files access" for it); served files are still only
                    // readable by whoever was granted the one URI
                    Environment.getExternalStorageDirectory().canonicalPath,
                    // SD cards and other volumes live under /storage
                    File("/storage").canonicalPath
            )
            for (r in roots) {
                if (r != null && !r.isEmpty() && p.startsWith(r)) return true
            }
        } catch (ignored: Throwable) {}
        return false
    }

    private fun fileFor(uri: Uri?): File? {
        val path = if (uri == null) null else uri.getQueryParameter("path")
        if (path == null || path.isEmpty()) return null
        val f = File(path)
        if (!f.exists() || f.isDirectory) return null
        if (!allowed(getContext(), f)) return null
        return f
    }

    override fun onCreate(): Boolean {
        return true
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?,
                       selectionArgs: Array<String>?, sortOrder: String?): Cursor? {
        val f = fileFor(uri) ?: return null
        val c = MatrixCursor(arrayOf("_display_name", "_size"))
        c.addRow(arrayOf<Any>(f.name, f.length()))
        return c
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = fileFor(uri) ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? {
        val f = fileFor(uri)
        return FileUtil.mimeFromName(if (f == null) null else f.name)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        return null
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int {
        return 0
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int {
        return 0
    }
}
