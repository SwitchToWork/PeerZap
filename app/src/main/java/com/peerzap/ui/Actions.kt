package com.peerzap.ui

import com.peerzap.PeerZap
import org.json.JSONObject

/**
 * Sends the pending files to [d], picking the right path for what the device is:
 * a stock Quick Share peer goes through the Quick Share protocol, a Wi-Fi Direct
 * peer forms the link first, and anything else uses the app's own LAN transfer.
 */
fun sendToDevice(d: JSONObject) {
    val id = d.s("id")
    val name = d.s("name", "device").ifEmpty { "device" }
    if (PeerZap.pending.isEmpty()) {
        PeerZap.toast("Choose files first")
        return
    }
    val stock = d.b("stock") || id.startsWith("qs:")
    if (stock) {
        when (PeerZap.qsSendTo(id)) {
            "started" -> PeerZap.toast("Sending to $name…")
            "no-files" -> PeerZap.toast("Choose files first")
            "not-found" -> PeerZap.toast("That device is no longer nearby")
            "no-address" -> PeerZap.toast("Could not reach that device")
            else -> PeerZap.toast("Could not send")
        }
        return
    }
    if (id.startsWith("p2p:")) {
        when (PeerZap.qsDirectSend(id)) {
            "linking" -> PeerZap.toast("Linking directly…")
            "no-files" -> PeerZap.toast("Choose files first")
            "not-found" -> PeerZap.toast("That device is no longer nearby")
            else -> PeerZap.toast("Could not link")
        }
        return
    }
    val tid = PeerZap.sendTo(id)
    if (tid != null) PeerZap.toast("Sending…")
    else PeerZap.toast("That device is not available for a direct send")
}
