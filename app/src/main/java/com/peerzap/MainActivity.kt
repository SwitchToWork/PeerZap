package com.peerzap

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import com.peerzap.ui.PeerZapRoot
import com.peerzap.ui.paletteFor
import com.peerzap.ui.theme.PeerZapTheme

/**
 * The full app screen. The engine's state lives in [PeerZap]; this activity only
 * owns the window, the file picker and the engine's visible/hidden lifecycle.
 */
class MainActivity : ComponentActivity() {

    private val pickFiles =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            if (uris.isNotEmpty()) {
                // Keep the read grant: a transfer can outlive this activity.
                for (u in uris) {
                    try {
                        contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Throwable) {
                    }
                }
                PeerZap.setPendingUris(uris)
                PeerZap.toast("${uris.size} file(s) ready to send")
            }
        }

    private val askPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Re-assert the chosen launcher icon on every start.
        PeerZap.setIcon(Store(this).iconStyle() ?: "light")
        Notifier.ensureChannels(this)
        requestNeededPermissions()
        handleShareIntent(intent)

        setContent {
            val settings = PeerZap.settings
            val pal = paletteFor(settings, androidx.compose.foundation.isSystemInDarkTheme())
            PeerZapTheme(pal) {
                Box(Modifier.fillMaxSize().background(pal.bg).systemBarsPadding()) {
                    PeerZapRoot(
                        onPickFiles = { pickFiles.launch(arrayOf("*/*")) },
                        onExit = { finish() },
                    )
                }
            }
        }
    }

    private fun requestNeededPermissions() {
        val want = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            want.add(Manifest.permission.POST_NOTIFICATIONS)
            want.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            want.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            want.add(Manifest.permission.BLUETOOTH_CONNECT)
            want.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        try {
            askPermissions.launch(want.toTypedArray())
        } catch (_: Throwable) {
        }
    }

    /** A share from another app queues its files as the pending send. */
    private fun handleShareIntent(i: Intent?) {
        if (i == null) return
        val action = i.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return
        val uris = ArrayList<Uri>()
        try {
            if (action == Intent.ACTION_SEND_MULTIPLE) {
                @Suppress("DEPRECATION")
                i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
            } else {
                @Suppress("DEPRECATION")
                i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.add(it) }
            }
        } catch (_: Throwable) {
        }
        if (uris.isNotEmpty()) {
            PeerZap.setPendingUris(uris)
        }
    }

    override fun onResume() {
        super.onResume()
        PeerZap.setUiVisible(true)
    }

    override fun onStop() {
        // Leaving the app stops PeerZap - unless a transfer is still running,
        // in which case it finishes first.
        PeerZap.onVisibleUiGone()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }
}
