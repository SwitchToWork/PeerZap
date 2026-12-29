package com.peerzap.qs

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * A tiny protobuf wire-format codec.
 *
 * Quick Share is protobuf all the way down, and the app ships without any
 * protobuf runtime, so this implements the small subset the protocol needs:
 * varints, length-delimited fields, fixed32 and the repeated/message helpers.
 * It is plain Java with no Android dependency, which is what lets the protocol
 * be unit-tested on the JVM.
 */
class Proto private constructor() {

    class Writer {
        private val out = ByteArrayOutputStream()

        fun varint(v: Long): Writer {
            var x = v
            while (true) {
                if ((x and 0x7FL.inv()) == 0L) { out.write(x.toInt()); return this }
                out.write(((x and 0x7F).toInt()) or 0x80)
                x = x ushr 7
            }
        }

        private fun key(field: Int, wire: Int): Writer = varint((field.toLong() shl 3) or wire.toLong())

        /** int32 / int64 / enum */
        fun int32(field: Int, value: Long): Writer {
            if (value == 0L) return this
            key(field, 0); varint(value); return this
        }
        /** bool / enum, always written (callers pass required fields) */
        fun int32Always(field: Int, value: Long): Writer { key(field, 0); varint(value); return this }
        fun bool(field: Int, v: Boolean): Writer = if (v) int32Always(field, 1L) else this
        fun bytes(field: Int, value: ByteArray?): Writer {
            if (value == null) return this
            key(field, 2); varint(value.size.toLong()); out.write(value, 0, value.size); return this
        }
        fun string(field: Int, s: String?): Writer {
            if (s == null) return this
            return bytes(field, s.toByteArray(StandardCharsets.UTF_8))
        }
        /** a nested message, serialized first */
        fun message(field: Int, encoded: ByteArray?): Writer = bytes(field, encoded)
        fun fixed32(field: Int, v: Int): Writer {
            key(field, 5)
            out.write(v and 0xFF); out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF)
            return this
        }
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    class Reader {
        private val buf: ByteArray
        private var pos: Int

        constructor(b: ByteArray) { buf = b; pos = 0 }
        @Suppress("UNUSED_PARAMETER")
        constructor(b: ByteArray, off: Int, len: Int) { buf = b; pos = off }

        fun hasMore(): Boolean = pos < buf.size
        fun position(): Int = pos

        fun varint(): Long {
            var result = 0L; var shift = 0
            while (true) {
                val b = buf[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
                if (shift > 63) throw IllegalStateException("varint too long")
            }
        }
        private fun readTag(): Int = varint().toInt()

        fun readBytes(): ByteArray {
            val len = varint().toInt()
            val b = ByteArray(len)
            System.arraycopy(buf, pos, b, 0, len)
            pos += len
            return b
        }
        private fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> pos += varint().toInt()
                5 -> pos += 4
                else -> throw IllegalStateException("bad wire type " + wire)
            }
        }

        /** One decoded field. */
        class Field internal constructor(
            @JvmField val number: Int,
            @JvmField val wire: Int,
            @JvmField val value: Long,      // varint / fixed32
            @JvmField val bytes: ByteArray?    // length-delimited
        ) {
            fun asString(): String? {
                return if (bytes == null) null else String(bytes, StandardCharsets.UTF_8)
            }
        }

        fun next(): Field? {
            if (!hasMore()) return null
            val tag = readTag()
            val n = fieldOf(tag)
            val w = wireOf(tag)
            when (w) {
                0 -> return Field(n, w, varint(), null)
                1 -> {
                    var v = 0L
                    for (i in 0 until 8) v = v or ((buf[pos++].toInt() and 0xFF).toLong() shl (8 * i))
                    return Field(n, w, v, null)
                }
                2 -> return Field(n, w, 0L, readBytes())
                5 -> {
                    var v = 0L
                    for (i in 0 until 4) v = v or ((buf[pos++].toInt() and 0xFF).toLong() shl (8 * i))
                    return Field(n, w, v, null)
                }
                else -> throw IllegalStateException("bad wire type " + w)
            }
        }

        fun all(): List<Field> {
            val out = ArrayList<Field>()
            var f = next()
            while (f != null) { out.add(f); f = next() }
            return out
        }

        companion object {
            private fun fieldOf(tag: Int): Int = tag ushr 3
            private fun wireOf(tag: Int): Int = tag and 7
        }
    }

    companion object {
        @JvmStatic
        fun varintBytes(v: Long): ByteArray = Writer().varint(v).toByteArray()
    }
}
