package com.peerzap.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.peerzap.PeerZap
import com.peerzap.ui.components.DeviceRow
import com.peerzap.ui.components.IncomingCard
import com.peerzap.ui.components.PendingFilesCard
import com.peerzap.ui.sendToDevice
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebbleEmpty
import com.peerzap.ui.theme.PebbleRoundButton
import com.peerzap.ui.theme.PebbleTopBar
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble

/** The Devices page: everything the app can see on this network, and what to send to it. */
@Composable
fun DevicesScreen(onBack: (() -> Unit)? = null) {
    val pal = pebble
    val devices = PeerZap.devices
    val pending = PeerZap.pending

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            PebbleTopBar(
                title = "Devices",
                eyebrow = if (devices.isEmpty()) "Scanning the network…" else "${devices.size} device(s) found",
                onBack = onBack,
                actions = {
                    PebbleRoundButton(
                        icon = Icons.Rounded.Refresh,
                        description = "Refresh",
                        onClick = {
                            PeerZap.toast("Scanning…")
                            PeerZap.startDiscovery()
                        },
                    )
                },
            )
        }

        if (PeerZap.incoming.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PeerZap.incoming.forEach { inc ->
                        IncomingCard(inc, { PeerZap.accept(it) }, { PeerZap.reject(it) })
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        if (pending.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PendingFilesCard(
                        pending = pending,
                        onClear = { PeerZap.clearPending() },
                        onChooseDevice = {},
                        onRemove = { PeerZap.removePending(it) },
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }

        if (devices.isEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleCard {
                        PebbleEmpty(
                            title = "No devices found yet.",
                            message = "Both devices on the same Wi-Fi with PeerZap open — or near each other, " +
                                "where Wi-Fi Direct links them without a shared network.",
                        )
                    }
                }
            }
        } else {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleCard {
                        devices.forEach { d ->
                            DeviceRow(d, pending.isNotEmpty()) { sendToDevice(d) }
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                Spacer(Modifier.height(14.dp))
                PebbleCard {
                    Column(Modifier.padding(PebbleDim.cardPad)) {
                        Text("Not seeing the other device?", style = PebbleType.row, color = pal.ink)
                        if (PeerZap.directState.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Wi-Fi Direct: " + PeerZap.directState,
                                style = PebbleType.caption,
                                color = pal.muted,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Check that both phones are on the same Wi-Fi, or near each other with Wi-Fi " +
                                "switched on for Wi-Fi Direct, and that \"Visible to nearby devices\" is on. " +
                                "Mobile data alone cannot reach the other phone — neither phone has a route " +
                                "to it without a shared network or a direct link.",
                            style = PebbleType.body,
                            color = pal.muted,
                        )
                    }
                }
            }
        }
    }
}
