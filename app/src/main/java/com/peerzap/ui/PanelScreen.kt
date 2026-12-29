package com.peerzap.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peerzap.PeerZap
import com.peerzap.ui.components.DeviceRow
import com.peerzap.ui.components.IncomingCard
import com.peerzap.ui.components.ListeningBadge
import com.peerzap.ui.components.PebblePillAction
import com.peerzap.ui.components.TransferCard
import com.peerzap.ui.theme.PebbleBadge
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebblePill
import com.peerzap.ui.theme.PebblePrimaryButton
import com.peerzap.ui.theme.PebbleSegmented
import com.peerzap.ui.theme.PebbleSheetHeader
import com.peerzap.ui.theme.PebbleTone
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble

/**
 * The panel: a bottom sheet over whatever the user was doing, opened by the
 * Quick Settings tile or the Android sharesheet. Send / Receive as a segmented
 * control, the queued files, the devices, and the live transfer.
 */
@Composable
fun PanelScreen(
    onDismiss: () -> Unit,
    onPickFiles: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val pal = pebble
    var mode by remember { mutableStateOf(0) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    // The panel keeps the engine re-armed while it is on screen, like the app does.
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(2500)
            PeerZap.tick()
        }
    }

    val pending = PeerZap.pending
    val devices = PeerZap.devices
    val incoming = PeerZap.incoming
    val active = PeerZap.transfers.filter { it.s("status") == "active" || it.s("status") == "waiting" }

    Box(Modifier.fillMaxSize()) {
        // The scrim: taps outside the sheet dismiss it.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        AnimatedVisibility(
            visible = shown,
            enter = slideInVertically(tween(260)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .background(if (PeerZap.settings.glass) pal.card.copy(alpha = 0.96f) else pal.card)
                    .navigationBarsPadding(),
            ) {
                PebbleSheetHeader(
                    title = "PeerZap",
                    subtitle = "Direct. Fast. Effortless.",
                    onClose = onDismiss,
                )

                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleSegmented(
                        options = listOf("Send", "Receive"),
                        selected = mode,
                        onSelect = { mode = it },
                    )
                    Spacer(Modifier.height(12.dp))

                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (active.isNotEmpty()) {
                            active.forEach { t ->
                                TransferCard(t) { PeerZap.cancel(it) }
                                Spacer(Modifier.height(10.dp))
                            }
                        }

                        if (mode == 0) {
                            // Send
                            if (pending.isNotEmpty()) {
                                PebbleCard {
                                    Column(Modifier.padding(PebbleDim.cardPad)) {
                                        Text(
                                            "Ready to send · ${pending.size} file(s)",
                                            style = PebbleType.row,
                                            color = pal.ink,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        pending.take(3).forEach { f ->
                                            Text(
                                                f.s("name"),
                                                style = PebbleType.caption,
                                                color = pal.muted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            PebblePill("Choose files", icon = Icons.Rounded.Add, onClick = onPickFiles)
                                            PebblePillAction("Clear") { PeerZap.clearPending() }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                if (devices.isEmpty()) {
                                    PebbleCard {
                                        Column(Modifier.padding(PebbleDim.cardPad)) {
                                            Text("Scanning the network…", style = PebbleType.row, color = pal.ink)
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                "Both phones need to be on the same Wi-Fi with PeerZap open.",
                                                style = PebbleType.body,
                                                color = pal.muted,
                                            )
                                        }
                                    }
                                } else {
                                    PebbleCard {
                                        devices.forEach { d ->
                                            DeviceRow(d, true) { sendToDevice(d) }
                                        }
                                    }
                                }
                            } else {
                                PebbleCard {
                                    Column(Modifier.padding(PebbleDim.cardPad)) {
                                        Text("Send a file", style = PebbleType.row, color = pal.ink)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "Pick the files first, then tap the device to send them to.",
                                            style = PebbleType.body,
                                            color = pal.muted,
                                        )
                                        Spacer(Modifier.height(12.dp))
                                        PebblePrimaryButton(
                                            "Choose files",
                                            onPickFiles,
                                            icon = Icons.Rounded.Add,
                                        )
                                    }
                                }
                            }
                        } else {
                            // Receive
                            if (incoming.isNotEmpty()) {
                                incoming.forEach { inc ->
                                    IncomingCard(inc, { PeerZap.accept(it) }, { PeerZap.reject(it) })
                                    Spacer(Modifier.height(10.dp))
                                }
                            } else {
                                PebbleCard {
                                    Column(Modifier.padding(PebbleDim.cardPad)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            ListeningBadge(PeerZap.running)
                                            Spacer(Modifier.width(8.dp))
                                            if (PeerZap.localIp.isNotEmpty()) {
                                                PebbleBadge(PeerZap.localIp, tone = PebbleTone.Quiet)
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            if (PeerZap.settings.visible) "This device is visible to nearby devices."
                                            else "This device is hidden. Turn on \"Visible to nearby devices\" in the app.",
                                            style = PebbleType.body,
                                            color = pal.muted,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }

                // The footer: open the full app.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PebbleDim.gutter, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onOpenApp)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.OpenInNew, null, tint = pal.muted, modifier = Modifier.size(18.dp))
                        Text("Open app", style = PebbleType.label, color = pal.muted)
                    }
                }
            }
        }
    }
}
