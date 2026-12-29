package com.peerzap.qs

import java.nio.charset.StandardCharsets
import java.security.SecureRandom

/**
 * Builders and parsers for the Quick Share wire frames.
 *
 * Two nested layers:
 *  - the transport layer: OfflineFrame { version, v1: V1Frame }
 *    V1Frame types: CONNECTION_REQUEST=1, CONNECTION_RESPONSE=2, PAYLOAD_TRANSFER=3,
 *    KEEP_ALIVE=5, DISCONNECTION=6, PAIRED_KEY_ENCRYPTION=7, ...
 *  - the sharing layer, carried inside BYTES payloads:
 *    Frame { version, v1: V1Frame } with INTRODUCTION=1, RESPONSE=2,
 *    PAIRED_KEY_ENCRYPTION=3, PAIRED_KEY_RESULT=4
 */
class QsFrames private constructor() {

    /** A parsed payload transfer frame. */
    class Payload {
        @JvmField var id: Long = 0
        @JvmField var totalSize: Long = 0
        @JvmField var offset: Long = 0
        @JvmField var type: Int = 0
        @JvmField var flags: Int = 0
        @JvmField var packetType: Int = 0
        @JvmField var fileName: String? = null
        @JvmField var body: ByteArray? = null
        fun isLast(): Boolean = (flags and FLAG_LAST_CHUNK) != 0
    }

    class Disconnection {
        @JvmField var requestSafe: Boolean = false
        @JvmField var ackSafe: Boolean = false
    }

    /** One file the sender is offering. */
    class FileMeta {
        @JvmField var name: String? = null
        @JvmField var payloadId: Long = 0
        @JvmField var size: Long = 0
        @JvmField var attachmentHash: Long = 0
        @JvmField var mimeType: String? = null
        @JvmField var type: Int = 0      // FileMetadata.Type; 0 means "choose from the mime type"
    }

    companion object {
        private val RNG = SecureRandom()

        /** OsInfo.OsType.ANDROID */
        const val OS_TYPE_ANDROID = 1
        /** The keep-alive timeout we advertise, matching stock Nearby Connections. */
        const val KEEP_ALIVE_TIMEOUT_MILLIS = 600000
        /** How often we must actually send a keep-alive frame. */
        const val KEEP_ALIVE_INTERVAL_MILLIS = 10000

        // transport V1Frame types
        const val T_CONNECTION_REQUEST = 1
        const val T_CONNECTION_RESPONSE = 2
        const val T_PAYLOAD_TRANSFER = 3
        const val T_BANDWIDTH_UPGRADE = 4
        const val T_DISCONNECTION = 6
        const val T_PAIRED_KEY_ENCRYPTION = 7

        // sharing V1Frame types
        const val S_INTRODUCTION = 1
        const val S_RESPONSE = 2
        const val S_PAIRED_KEY_ENCRYPTION = 3
        const val S_PAIRED_KEY_RESULT = 4

        // payload packet types
        const val PACKET_DATA = 1
        const val PACKET_CONTROL = 2
        const val PACKET_ACK = 3

        // payload types
        const val PAYLOAD_BYTES = 1
        const val PAYLOAD_FILE = 2
        const val FLAG_LAST_CHUNK = 1

        // ------------------------------------------------------------ transport

        /** OfflineFrame { version = 1, v1 = <v1Payload> } */
        @JvmStatic
        fun offlineFrame(v1Type: Int, v1SubMessage: ByteArray?): ByteArray {
            val field = v1FieldFor(v1Type)
            val v1 = Proto.Writer().int32Always(1, v1Type.toLong()).message(field, v1SubMessage).toByteArray()
            return Proto.Writer().int32Always(1, 1L).message(2, v1).toByteArray()
        }

        private fun v1FieldFor(type: Int): Int {
            return when (type) {
                T_CONNECTION_REQUEST -> 2
                T_CONNECTION_RESPONSE -> 3
                T_PAYLOAD_TRANSFER -> 4
                T_BANDWIDTH_UPGRADE -> 5
                T_BANDWIDTH_UPGRADE_RETRY -> 13
                5 -> 6                    // keep alive
                T_DISCONNECTION -> 7
                T_PAIRED_KEY_ENCRYPTION -> 8
                else -> 2
            }
        }

        /**
         * A payload transfer frame:
         *   PayloadTransferFrame { packet_type = DATA(1), payload_header = 2, payload_chunk = 3 }
         * wrapped in an OfflineFrame of type PAYLOAD_TRANSFER.
         */
        @JvmStatic
        fun payloadFrame(id: Long, payloadType: Int, totalSize: Long,
                         fileName: String?, offset: Long, flags: Int, body: ByteArray?): ByteArray {
            val header = Proto.Writer()
                .int32(1, id)
                .int32Always(2, payloadType.toLong())
                .int32(3, totalSize)
            if (fileName != null) header.string(5, fileName)
            val chunk = Proto.Writer()
                .int32Always(1, flags.toLong())
                .int32(2, offset)
                .bytes(3, body)
            val ptf = Proto.Writer()
                .int32Always(1, PACKET_DATA.toLong())
                .message(2, header.toByteArray())
                .message(3, chunk.toByteArray())
                .toByteArray()
            return offlineFrame(T_PAYLOAD_TRANSFER, ptf)
        }

        /** Reads a payload transfer out of an OfflineFrame; null if it is not one. */
        @JvmStatic
        fun parsePayload(offlineFrame: ByteArray?): Payload? {
            val v1 = subMessage(offlineFrame, 2) ?: return null
            val type = varintField(v1, 1, -1)
            if (type != T_PAYLOAD_TRANSFER.toLong()) return null
            val ptf = subMessage(v1, 4) ?: return null
            val p = Payload()
            p.packetType = varintField(ptf, 1, 0).toInt()
            val hdr = subMessage(ptf, 2)
            val chk = subMessage(ptf, 3)
            if (hdr != null) {
                p.id = varintField(hdr, 1, 0)
                p.type = varintField(hdr, 2, 0).toInt()
                p.totalSize = varintField(hdr, 3, 0)
                p.fileName = stringField(hdr, 5)
            }
            if (chk != null) {
                p.flags = varintField(chk, 1, 0).toInt()
                p.offset = varintField(chk, 2, 0)
                p.body = subMessage(chk, 3)
            }
            return p
        }

        /**
         * The transport connection response, in the exact six-field shape stock
         * Google Nearby Connections emits. Samsung One UI validates every field
         * unconditionally, whichever role we are playing:
         *   1. status = 0                      (legacy int field)
         *   2. response = ACCEPT / REJECT      (modern enum)
         *   3. os_info.type = ANDROID          (LINUX makes Samsung FIN silently)
         *   4. multiplex_socket_bitmask = 0    (absent => One UI 8.0.5 FINs ~104ms later)
         *   5. safe_to_disconnect_version = 1  (absent => One UI 7+ drops us before consent)
         *   6. keep_alive_timeout_millis = 600000
         */
        @JvmStatic
        fun connectionResponse(response: Int): ByteArray {
            val osInfo = Proto.Writer().int32Always(1, OS_TYPE_ANDROID.toLong()).toByteArray()
            val body = Proto.Writer()
                .int32Always(1, 0L)                          // status = STATUS_OK
                .int32Always(3, response.toLong())                   // response
                .message(4, osInfo)                         // os_info
                .int32Always(5, 0L)                          // multiplex_socket_bitmask
                .int32Always(7, 1L)                          // safe_to_disconnect_version
                .int32Always(9, KEEP_ALIVE_TIMEOUT_MILLIS.toLong())  // keep_alive_timeout_millis
                .toByteArray()
            return offlineFrame(T_CONNECTION_RESPONSE, body)
        }

        // BandwidthUpgradeNegotiationFrame.EventType
        const val UPGRADE_PATH_REQUEST = 7
        const val UPGRADE_FAILURE = 5

        const val T_BANDWIDTH_UPGRADE_RETRY = 12

        /**
         * The event type of a bandwidth-upgrade frame, or -1.
         *
         * The body sits at a different V1Frame field depending on the frame type:
         * BANDWIDTH_UPGRADE_NEGOTIATION (4) uses field 5, BANDWIDTH_UPGRADE_RETRY (12)
         * uses field 13. Reading only field 5 is why a real sender's retry was logged
         * as "event=-1" and never answered.
         */
        @JvmStatic
        fun upgradeEvent(offlineFrame: ByteArray?): Int {
            val v1 = subMessage(offlineFrame, 2) ?: return -1
            val type = varintField(v1, 1, -1)
            val field: Int
            if (type == T_BANDWIDTH_UPGRADE.toLong()) field = 5
            else if (type == T_BANDWIDTH_UPGRADE_RETRY.toLong()) field = 13
            else return -1
            val neg = subMessage(v1, field) ?: return -1
            return varintField(neg, 1, -1).toInt()      // event_type = 1
        }

        /** True if this is any kind of bandwidth-upgrade frame. */
        @JvmStatic
        fun isBandwidthUpgrade(offlineFrame: ByteArray?): Boolean {
            val v1 = subMessage(offlineFrame, 2) ?: return false
            val type = varintField(v1, 1, -1)
            return type == T_BANDWIDTH_UPGRADE.toLong() || type == T_BANDWIDTH_UPGRADE_RETRY.toLong()
        }

        /**
         * A bandwidth-upgrade failure reply. Stock senders solicit an upgrade as soon
         * as the encrypted channel is up; if we cannot stand up Wi-Fi Direct we must
         * say so, otherwise the sender stalls waiting for an answer.
         */
        @JvmStatic
        fun upgradeFailure(medium: Int): ByteArray {
            val info = Proto.Writer().int32Always(1, medium.toLong()).toByteArray()   // UpgradePathInfo.medium
            val neg = Proto.Writer()
                .int32Always(1, UPGRADE_FAILURE.toLong())
                .message(2, info)                  // upgrade_path_info = 2
                .toByteArray()
            return offlineFrame(T_BANDWIDTH_UPGRADE, neg)
        }

        /** A keep-alive frame; Android expects one every 10 seconds. */
        @JvmStatic
        fun keepAlive(ack: Boolean, seq: Long): ByteArray {
            val w = Proto.Writer()
            if (ack) w.bool(1, true)
            w.int32Always(2, seq.toInt().toLong())
            return offlineFrame(5, w.toByteArray())
        }

        /** True if this offline frame is a keep-alive. */
        @JvmStatic
        fun isKeepAlive(offlineFrame: ByteArray?): Boolean {
            val v1 = subMessage(offlineFrame, 2) ?: return false
            return varintField(v1, 1, -1) == 5L
        }

        /**
         * A paired-key-encryption frame. It is meaningless without Google's servers,
         * so the fields are random filler, exactly as the reference implementations do.
         */
        @JvmStatic
        fun pairedKeyEncryption(): ByteArray {
            val signedData = ByteArray(72)
            val secretIdHash = ByteArray(6)
            RNG.nextBytes(signedData)
            RNG.nextBytes(secretIdHash)
            val msg = Proto.Writer().bytes(1, signedData).bytes(2, secretIdHash).toByteArray()
            return sharingFrame(S_PAIRED_KEY_ENCRYPTION, msg)
        }

        /**
         * A disconnection frame. Because we advertise safe_to_disconnect_version = 1,
         * One UI 7+ enforces the safe-disconnect handshake: an abrupt FIN mid-payload
         * makes the peer flag every in-flight payload as failed even when the bytes
         * already arrived. So we ask the peer to drain, and we acknowledge when asked.
         */
        /** ConnectionRequestFrame.Medium.WIFI_LAN */
        const val MEDIUM_WIFI_LAN = 5

        /**
         * A connection request, as a stock Android client sends it. Bada's notes:
         * "Stock Quick Share closes the socket immediately if these fields are absent -
         * only endpoint_id and endpoint_info is not enough on Android 14+".
         */
        @JvmStatic
        fun connectionRequest(endpointId: String?, name: String?, endpointInfo: ByteArray?): ByteArray {
            val mediumMetadata = Proto.Writer()
                .bool(1, true)                     // supports_5_ghz
                .bool(5, false)                    // mobile_radio
                .toByteArray()
            val cr = Proto.Writer()
                .string(1, endpointId)
                .string(2, name)
                .int32Always(4, 0L)                 // nonce
                .int32Always(5, MEDIUM_WIFI_LAN.toLong())   // mediums
                .bytes(6, endpointInfo)
                .message(7, mediumMetadata)
                .int32Always(8, KEEP_ALIVE_INTERVAL_MILLIS.toLong())
                .int32Always(9, KEEP_ALIVE_TIMEOUT_MILLIS.toLong())
            return offlineFrame(T_CONNECTION_REQUEST, cr.toByteArray())
        }

        // IntroductionFrame.SharingUseCase
        const val USE_CASE_NEARBY_SHARE = 1

        /**
         * An IntroductionFrame offering files.
         *
         * Two details matter to Samsung receivers (from Bada's on-device notes):
         * `use_case` must be NEARBY_SHARE, and every FileMetadata needs a non-zero
         * `id` matching its `payload_id` - One UI keys its receive-side bookkeeping on
         * `id` and silently discards attachments left at the proto default of 0.
         */
        @JvmStatic
        fun introduction(files: List<FileMeta>): ByteArray {
            val intro = Proto.Writer()
            for (m in files) {
                val fm = Proto.Writer()
                    .string(1, m.name)
                    .int32Always(2, if (m.type == 0) fileTypeFor(m.mimeType).toLong() else m.type.toLong())
                    .int32Always(3, m.payloadId)
                    .int32Always(4, m.size)
                    .string(5, if (m.mimeType == null) "application/octet-stream" else m.mimeType)
                    .int32Always(6, m.payloadId)                  // id must be non-zero
                intro.message(1, fm.toByteArray())
            }
            intro.int32Always(8, USE_CASE_NEARBY_SHARE.toLong())
            return sharingFrame(S_INTRODUCTION, intro.toByteArray())
        }

        /** The status of a sharing-layer RESPONSE frame, or -1. */
        @JvmStatic
        fun sharingResponseStatus(sharingFrame: ByteArray?): Int {
            val v1 = subMessage(sharingFrame, 2) ?: return -1
            if (varintField(v1, 1, -1) != S_RESPONSE.toLong()) return -1
            val body = subMessage(v1, 3)            // connection_response = 3
            if (body == null) return -1
            return varintField(body, 1, -1).toInt()      // status = 1
        }

        @JvmStatic
        fun disconnection(requestSafe: Boolean, ackSafe: Boolean): ByteArray {
            val w = Proto.Writer()
            if (requestSafe) w.bool(1, true)
            if (ackSafe) w.bool(2, true)
            return offlineFrame(T_DISCONNECTION, w.toByteArray())
        }

        /** The disconnection frame the peer sent us, or null. */
        @JvmStatic
        fun parseDisconnection(offlineFrame: ByteArray?): Disconnection? {
            val v1 = subMessage(offlineFrame, 2)
            if (v1 == null || varintField(v1, 1, -1) != T_DISCONNECTION.toLong()) return null
            val body = subMessage(v1, 7)
            val d = Disconnection()
            if (body != null) {
                d.requestSafe = varintField(body, 1, 0) != 0L
                d.ackSafe = varintField(body, 2, 0) != 0L
            }
            return d
        }

        // -------------------------------------------------------------- sharing

        /** A sharing Frame wrapped for the payload layer. */
        @JvmStatic
        fun sharingFrame(sharingType: Int, subMessage: ByteArray?): ByteArray {
            val field: Int = when (sharingType) {
                S_INTRODUCTION -> 2
                S_RESPONSE -> 3
                S_PAIRED_KEY_ENCRYPTION -> 4
                S_PAIRED_KEY_RESULT -> 5
                else -> 2
            }
            val v1 = Proto.Writer().int32Always(1, sharingType.toLong()).message(field, subMessage).toByteArray()
            return Proto.Writer().int32Always(1, 1L).message(2, v1).toByteArray()
        }

        /** The sharing layer's reply to an introduction: ACCEPT = 1, REJECT = 2. */
        @JvmStatic
        fun sharingResponse(status: Int): ByteArray = sharingResponse(status, null)

        /**
         * The sharing-layer response. On ACCEPT it echoes each offered file's
         * attachment hash back as an attachment detail, which is what stock
         * Nearby Connections does and what the sender expects to see.
         */
        @JvmStatic
        fun sharingResponse(status: Int, files: List<FileMeta>?): ByteArray {
            val body = Proto.Writer().int32Always(1, status.toLong())
            if (status == 1 && files != null) {
                for (m in files) {
                    if (m.attachmentHash == 0L) continue   // only files the sender hashed
                    val entry = Proto.Writer()
                        .int32(1, m.attachmentHash)
                        .message(2, attachmentDetails(m))
                        .toByteArray()
                    body.message(2, entry)               // map<int64, AttachmentDetails>
                }
            }
            return sharingFrame(S_RESPONSE, body.toByteArray())
        }

        /**
         * AttachmentDetails { type = FILE, file_attachment_details = {
         *   receiver_existing_file_size = 0, attachment_hash_payloads = { hash -> payloads } } }
         */
        private fun attachmentDetails(m: FileMeta): ByteArray {
            val payloadDetails = Proto.Writer().int32(1, m.payloadId).int32(3, m.size).toByteArray()
            val payloadsDetails = Proto.Writer().message(1, payloadDetails).toByteArray()
            val mapEntry = Proto.Writer().int32(1, m.attachmentHash)
                .message(2, payloadsDetails).toByteArray()
            val fileDetails = Proto.Writer().int32(1, 0L).message(2, mapEntry).toByteArray()
            return Proto.Writer().int32Always(1, 1L).message(2, fileDetails).toByteArray()
        }

        /** The sharing layer's paired-key result: SUCCESS=1, FAIL=2, UNABLE=3. */
        @JvmStatic
        fun pairedKeyResult(status: Int): ByteArray {
            return sharingFrame(S_PAIRED_KEY_RESULT, Proto.Writer().int32Always(1, status.toLong()).toByteArray())
        }

        /** FileMetadata.Type from a mime type. */
        @JvmStatic
        fun fileTypeFor(mime: String?): Int {
            if (mime == null) return 5
            if (mime.startsWith("image/")) return 1
            if (mime.startsWith("video/")) return 2
            if (mime.startsWith("audio/")) return 4
            if (mime.contains("vnd.android.package-archive")) return 3
            if (mime.startsWith("text/vcard")) return 6
            return 5
        }

        /** Reads an IntroductionFrame out of a sharing Frame; null if it is not one. */
        @JvmStatic
        fun parseIntroduction(sharingFrame: ByteArray?): List<FileMeta>? {
            val v1 = subMessage(sharingFrame, 2) ?: return null
            val type = varintField(v1, 1, -1)
            if (type != S_INTRODUCTION.toLong()) return null
            val intro = subMessage(v1, 2) ?: return ArrayList<FileMeta>()
            val out = ArrayList<FileMeta>()
            val r = Proto.Reader(intro)
            var f = r.next()
            while (f != null) {
                if (f.number == 1 && f.bytes != null) {
                    val m = FileMeta()
                    m.name = stringField(f.bytes, 1)
                    m.payloadId = varintField(f.bytes, 3, 0)
                    m.size = varintField(f.bytes, 4, 0)
                    m.mimeType = stringField(f.bytes, 5)
                    m.attachmentHash = varintField(f.bytes, 8, 0)
                    out.add(m)
                }
                f = r.next()
            }
            return out
        }

        /** The sharing frame type, or -1. */
        @JvmStatic
        fun sharingType(sharingFrame: ByteArray?): Int {
            val v1 = subMessage(sharingFrame, 2) ?: return -1
            return varintField(v1, 1, -1).toInt()
        }

        // ---------------------------------------------------------------- utils

        /** Reads a length-delimited field out of an encoded message. */
        @JvmStatic
        fun subMessage(encoded: ByteArray?, field: Int): ByteArray? {
            if (encoded == null) return null
            val r = Proto.Reader(encoded)
            var f = r.next()
            while (f != null) {
                if (f.number == field) return f.bytes
                f = r.next()
            }
            return null
        }

        @JvmStatic
        fun varintField(encoded: ByteArray?, field: Int, def: Long): Long {
            if (encoded == null) return def
            val r = Proto.Reader(encoded)
            var f = r.next()
            while (f != null) {
                if (f.number == field) return f.value
                f = r.next()
            }
            return def
        }

        @JvmStatic
        fun stringField(encoded: ByteArray?, field: Int): String? {
            val b = subMessage(encoded, field)
            return if (b == null) null else String(b, StandardCharsets.UTF_8)
        }
    }
}
