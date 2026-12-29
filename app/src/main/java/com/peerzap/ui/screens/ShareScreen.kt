package com.peerzap.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peerzap.PeerZap
import com.peerzap.ui.components.DeviceRow
import com.peerzap.ui.components.HistoryRow
import com.peerzap.ui.components.IncomingCard
import com.peerzap.ui.components.ListeningBadge
import com.peerzap.ui.components.PendingFilesCard
import com.peerzap.ui.components.PebblePillAction
import com.peerzap.ui.s
import com.peerzap.ui.theme.PebbleBadge
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebbleGap
import com.peerzap.ui.theme.PebblePill
import com.peerzap.ui.theme.PebbleRoundButton
import com.peerzap.ui.theme.PebbleSectionLabel
import com.peerzap.ui.theme.PebbleTone
import com.peerzap.ui.theme.PebbleTopBar
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble

/**
 * The Share page: this device, the incoming requests, the files queued to send,
 * the devices around it and the last few transfers.
 */
@Composable
fun ShareScreen(
    onChooseFiles: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val pal = pebble
    val st = PeerZap.settings
    val devices = PeerZap.devices
    val incoming = PeerZap.incoming
    val pending = PeerZap.pending
    val history = PeerZap.history

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            PebbleTopBar(
                title = "PeerZap",
                eyebrow = st.deviceName,
                actions = {
                    PebbleRoundButton(
                        icon = Icons.Rounded.Settings,
                        description = "Settings",
                        onClick = onOpenSettings,
                    )
                },
            )
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                // The hero: who this device is and whether it is listening.
                PebbleCard {
                    Column(Modifier.padding(PebbleDim.cardPad)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = st.deviceName.ifEmpty { "This device" },
                                    style = PebbleType.title,
                                    color = pal.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = (if (st.visible) "Visible to nearby devices" else "Hidden from nearby devices") +
                                        (if (PeerZap.localIp.isNotEmpty()) " · ${PeerZap.localIp}" else ""),
                                    style = PebbleType.body,
                                    color = pal.muted,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ListeningBadge(PeerZap.running)
                            PebbleBadge("${devices.size} nearby", tone = PebbleTone.Quiet)
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.weight(1f)) {
                                PebblePill("Choose files", icon = Icons.Rounded.Add, onClick = onChooseFiles)
                            }
                            Box(Modifier.weight(1f)) {
                                PebblePill(
                                    if (devices.isNotEmpty()) "Send to a device" else "Find devices",
                                    icon = Icons.Rounded.PhoneAndroid,
                                    onClick = onOpenDevices,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (incoming.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter, vertical = 8.dp)) {
                    incoming.forEach { inc ->
                        IncomingCard(
                            inc = inc,
                            onAccept = { PeerZap.accept(it) },
                            onReject = { PeerZap.reject(it) },
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        if (pending.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter, vertical = 8.dp)) {
                    PendingFilesCard(
                        pending = pending,
                        onClear = { PeerZap.clearPending() },
                        onChooseDevice = onOpenDevices,
                        onRemove = { PeerZap.removePending(it) },
                    )
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleSectionLabel("Nearby devices")
            }
        }

        if (devices.isEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleCard {
                        Column(Modifier.padding(PebbleDim.cardPad)) {
                            Text(
                                "No devices yet.",
                                style = PebbleType.row,
                                color = pal.ink,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Open PeerZap on the other device and keep both phones on the same Wi-Fi network.",
                                style = PebbleType.body,
                                color = pal.muted,
                            )
                        }
                    }
                }
            }
        } else {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleCard {
                        devices.take(4).forEach { d ->
                            DeviceRow(d, pending.isNotEmpty()) { onOpenDevices() }
                        }
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleSectionLabel(
                        text = "Recent transfers",
                        trailing = {
                            Text(
                                "See all",
                                style = PebbleType.label,
                                color = pal.accent,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        },
                    )
                }
            }
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleCard {
                        history.take(4).forEach { e ->
                            HistoryRow(e) { onOpenTransfers() }
                        }
                    }
                }
            }
        }

        item { PebbleGap(8.dp) }
    }
}
