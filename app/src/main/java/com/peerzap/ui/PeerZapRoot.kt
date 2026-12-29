package com.peerzap.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.isSystemInDarkTheme
import com.peerzap.PeerZap
import com.peerzap.ui.components.PebbleBottomBar
import com.peerzap.ui.components.PeerZapTab
import com.peerzap.ui.screens.AboutScreen
import com.peerzap.ui.screens.DevicesScreen
import com.peerzap.ui.screens.DeveloperScreen
import com.peerzap.ui.screens.FilesScreen
import com.peerzap.ui.screens.SettingsScreen
import com.peerzap.ui.screens.ShareScreen
import com.peerzap.ui.screens.TransfersScreen
import com.peerzap.ui.screens.UpdateScreen
import com.peerzap.ui.screens.WhatsNewScreen
import com.peerzap.ui.theme.PebblePal
import com.peerzap.ui.theme.PebblePalette
import com.peerzap.ui.theme.PeerZapTheme
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble
import kotlinx.coroutines.delay

/** The palette the app draws in, from the stored theme and accent. */
fun paletteFor(settings: PeerZap.SettingsState, systemDark: Boolean): PebblePal {
    val dark = when (settings.theme) {
        "dark", "pitch" -> true
        "light" -> false
        else -> systemDark
    }
    val pitch = settings.theme == "pitch"
    val hex = accentHex(settings.accent)?.let { PebblePalette.hex(it) }
    return if (hex != null) PebblePalette.tinted(dark, pitch, hex) else PebblePalette.sage(dark, pitch)
}

/** The app's root: four tabs at the bottom, the settings page over them. */
@Composable
fun PeerZapRoot(
    onPickFiles: () -> Unit,
    onExit: () -> Unit,
) {
    val settings = PeerZap.settings
    val systemDark = isSystemInDarkTheme()
    val pal = remember(settings.theme, settings.accent, systemDark) { paletteFor(settings, systemDark) }

    PeerZapTheme(pal) {
        var tab by rememberSaveable { mutableStateOf(PeerZapTab.Share) }
        // "tabs" is the four tabs; everything else is a page that sits over them.
        var screen by rememberSaveable { mutableStateOf("tabs") }

        // The old page polled the bridge every 2.5 s and that poll re-armed the engine;
        // the screens keep that up so a stopped listener is restarted on its own.
        LaunchedEffect(Unit) {
            while (true) {
                delay(2500)
                PeerZap.tick()
            }
        }

        val onTabs = screen == "tabs"
        BackHandler(enabled = !onTabs) {
            screen = when (screen) {
                "developer", "whatsnew", "update" -> "about"
                else -> "tabs"
            }
        }
        BackHandler(enabled = onTabs && tab != PeerZapTab.Share) { tab = PeerZapTab.Share }
        BackHandler(enabled = onTabs && tab == PeerZapTab.Share) { onExit() }

        // COUI's window backdrop: the page is the source the panel and the dialogs sample,
        // which is what gives them their blur material.
        com.itos.coui.menu.ProvideCouiMenuBackdrop { couiMod ->
        Box(couiMod.fillMaxSize().background(pal.bg)) {
            if (!onTabs) {
                when (screen) {
                    "settings" -> SettingsScreen(
                        onBack = { screen = "tabs" },
                        onOpenAbout = { screen = "about" },
                        onOpenWhatsNew = { screen = "whatsnew" },
                        onOpenUpdate = { screen = "update" },
                    )
                    "about" -> AboutScreen(
                        onBack = { screen = "settings" },
                        onOpenDeveloper = { screen = "developer" },
                        onOpenWhatsNew = { screen = "whatsnew" },
                        onOpenUpdate = { screen = "update" },
                    )
                    "developer" -> DeveloperScreen(onBack = { screen = "about" })
                    "whatsnew" -> WhatsNewScreen(onDone = { screen = "about" })
                    "update" -> UpdateScreen(
                        onBack = { screen = "about" },
                        onOpenWhatsNew = { screen = "whatsnew" },
                    )
                }
            } else {
                // COUI's Scaffold feeds the bottom bar its backdrop, so the bar is COUI's
                // floating capsule on Android 14+, and the app's own capsule below that.
                com.itos.coui.layout.Scaffold(
                    containerColor = pal.bg,
                    bottomBar = {
                        if (android.os.Build.VERSION.SDK_INT >= 34) {
                            com.itos.coui.navigation.NavigationBar(
                                items = PeerZapTab.entries.map {
                                    com.itos.coui.navigation.CouiNavigationItem(
                                        title = it.label,
                                        icon = it.icon,
                                    )
                                },
                                selectedIndex = tab.ordinal,
                                onSelection = { tab = PeerZapTab.entries[it] },
                            )
                        } else {
                            PebbleBottomBar(selected = tab, onSelect = { tab = it })
                        }
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                val forward = targetState.ordinal > initialState.ordinal
                                (slideInHorizontally { w -> if (forward) w / 8 else -w / 8 } + fadeIn()) togetherWith
                                    (slideOutHorizontally { w -> if (forward) -w / 8 else w / 8 } + fadeOut())
                            },
                            label = "tab",
                        ) { current ->
                            when (current) {
                                PeerZapTab.Share -> ShareScreen(
                                    onChooseFiles = onPickFiles,
                                    onOpenDevices = { tab = PeerZapTab.Devices },
                                    onOpenTransfers = { tab = PeerZapTab.Transfers },
                                    onOpenSettings = { screen = "settings" },
                                )

                                PeerZapTab.Devices -> DevicesScreen(onBack = { tab = PeerZapTab.Share })

                                PeerZapTab.Transfers -> TransfersScreen(onBack = { tab = PeerZapTab.Share })

                                PeerZapTab.Files -> FilesScreen(
                                    onBack = { tab = PeerZapTab.Share },
                                    onQueued = { tab = PeerZapTab.Devices },
                                )
                            }
                        }
                    }
                }
            }

            // The transient message, as a small floating pill.
            PeerZap.toastMessage?.let { msg ->
                LaunchedEffect(msg) {
                    delay(2200)
                    if (PeerZap.toastMessage == msg) PeerZap.consumeToast()
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 110.dp)
                        .widthIn(max = 320.dp)
                        .clip(RoundedCornerShape(50))
                        .background(pal.ink)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text(msg, style = PebbleType.label, color = pal.bg)
                }
            }
        }
        }
    }
}
