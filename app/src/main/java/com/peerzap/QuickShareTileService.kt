package com.peerzap

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * The Quick Settings tile. Tapping it drops the PeerZap panel up from the
 * bottom of the screen and collapses the Quick Settings shade - the full app is
 * never opened. The tile also reflects whether the device is currently
 * discoverable.
 */
class QuickShareTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        updateTile()
        val i = Intent(this, SharePanelActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    this, 0, i,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(i)
            }
        } catch (_: Throwable) {
            try {
                startActivity(i)
            } catch (_: Throwable) {
            }
        }
    }

    private fun updateTile() {
        try {
            val t = qsTile ?: return
            val visible = Store(this).visible()
            t.state = if (visible) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) {
                t.subtitle = if (visible) "Visible nearby" else "Hidden"
            }
            try {
                t.icon = Icon.createWithResource(this, R.drawable.ic_qs_tile)
            } catch (_: Throwable) {
            }
            t.updateTile()
        } catch (_: Throwable) {
        }
    }
}
