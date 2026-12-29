package com.peerzap

import android.app.Application
import android.content.Context

/** The Application: one place to bring the engine's state holder up. */
class PeerZapApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // COUI-Kit's Material 3 bridge: once, before any Compose UI is created, so every COUI
        // component reads its colours and type from the app's own MaterialTheme.
        try {
            com.itos.coui.theme.Coui.initialize(defaultStyle = com.itos.coui.material3.CouiMaterial3Style())
        } catch (_: Throwable) {
        }
        PeerZap.init(this)
    }
}

/** Convenience for the services and activities that need the application context. */
val Context.peerZapApp: PeerZapApp
    get() = applicationContext as PeerZapApp
