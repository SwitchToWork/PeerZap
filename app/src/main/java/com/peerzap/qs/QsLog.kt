package com.peerzap.qs

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * A small in-memory log of what the receiver is doing, so a failure can be
 * diagnosed from the app itself rather than from adb. Deliberately free of
 * Android imports so the whole protocol core still runs on a plain JVM.
 */
class QsLog private constructor() {

    /** Lets the Android layer mirror these lines into logcat. */
    interface Sink { fun log(tag: String, message: String) }

    companion object {
        private const val MAX = 600
        private val LINES = ArrayDeque<String>()
        private val FMT = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        @Volatile
        private var sink: Sink? = null

        @JvmStatic
        fun setSink(s: Sink?) { sink = s }

        @JvmStatic
        @Synchronized
        fun add(tag: String, message: String?) {
            val line = FMT.format(Date()) + "  " + tag + "  " + message
            LINES.addLast(line)
            while (LINES.size > MAX) LINES.removeFirst()
            val s = sink
            if (s != null) { try { s.log(tag, line) } catch (ignored: Throwable) {} }
        }

        @JvmStatic
        @Synchronized
        fun dump(): String {
            val sb = StringBuilder()
            for (l in LINES) sb.append(l).append('\n')
            return sb.toString()
        }

        @JvmStatic
        @Synchronized
        fun clear() { LINES.clear() }

        /** A short hex preview, for raw bytes that did not parse. */
        @JvmStatic
        fun hex(data: ByteArray?, max: Int): String {
            if (data == null) return "(null)"
            val sb = StringBuilder()
            val n = Math.min(data.size, max)
            for (i in 0 until n) sb.append(String.format("%02x", data[i]))
            if (data.size > max) sb.append("...(").append(data.size).append(" bytes)")
            return sb.toString()
        }
    }
}
