package com.peerzap

import android.app.Application
import android.content.Context

/** The Application: one place to bring the engine's state holder up. */
class PeerZapApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PeerZap.init(this)
    }
}

/** Convenience for the services and activities that need the application context. */
val Context.peerZapApp: PeerZapApp
    get() = applicationContext as PeerZapApp
