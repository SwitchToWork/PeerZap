package com.peerzap

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import com.peerzap.ui.PanelScreen
import com.peerzap.ui.paletteFor
import com.peerzap.ui.theme.PeerZapTheme

/**
 * The PeerZap panel. It is launched by the Quick Settings tile (or by the Android
 * sharesheet) and appears over whatever the user was doing as a bottom sheet -
 * the app's full screen never opens.
 *
 * The activity itself is transparent and Compose draws the scrim and the sheet,
 * so the sheet can slide up in the same visual language as the rest of the app.
 */
class SharePanelActivity : ComponentActivity() {

    private val pickFiles =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            if (uris.isNotEmpty()) {
                for (u in uris) {
                    try {
                        contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Throwable) {
                    }
                }
                PeerZap.setPendingUris(uris)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            if (Build.VERSION.SDK_INT >= 31 && PeerZap.settings.glass) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setBackgroundBlurRadius(52)
            }
        } catch (_: Throwable) {
        }
        try {
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setDimAmount(0f)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        } catch (_: Throwable) {
        }
        enableEdgeToEdge()

        setContent {
            val settings = PeerZap.settings
            val pal = paletteFor(settings, isSystemInDarkTheme())
            PeerZapTheme(pal) {
                BackHandler { dismiss() }
                Box(Modifier.fillMaxSize()) {
                    PanelScreen(
                        onDismiss = { dismiss() },
                        onPickFiles = { pickFiles.launch(arrayOf("*/*")) },
                        onOpenApp = { openApp() },
                    )
                }
            }
        }

        // make sure the engine is up even if the app was never opened
        PeerZap.setUiVisible(true)
        hideSystemBars()

        // a share from the system sheet opens the panel, not the app
        handleShareIntent(intent)
    }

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
        if (uris.isNotEmpty()) PeerZap.setPendingUris(uris)
    }

    private fun openApp() {
        try {
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(i)
        } catch (_: Throwable) {
        }
    }

    /** While the sheet is up the system navigation bar is hidden. */
    private fun hideSystemBars() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val c = window.insetsController
                c?.hide(WindowInsets.Type.navigationBars())
                c?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } catch (_: Throwable) {
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        PeerZap.setUiVisible(true)
        hideSystemBars()
    }

    override fun onStop() {
        super.onStop()
        // the panel is hidden: stop PeerZap, unless a transfer is still running
        PeerZap.onVisibleUiGone()
    }

    override fun onDestroy() {
        PeerZap.onVisibleUiGone()
        super.onDestroy()
    }

    /** Slides the panel out and closes this overlay. */
    fun dismiss() {
        finish()
    }

    override fun finish() {
        super.finish()
        try {
            overridePendingTransition(R.anim.panel_in, R.anim.panel_out)
        } catch (_: Throwable) {
        }
    }
}
