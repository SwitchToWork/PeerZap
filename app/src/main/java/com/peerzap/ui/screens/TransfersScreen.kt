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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.peerzap.PeerZap
import com.peerzap.ui.components.HistoryRow
import com.peerzap.ui.components.IncomingCard
import com.peerzap.ui.components.PebblePillAction
import com.peerzap.ui.components.StatusBadge
import com.peerzap.ui.components.TransferCard
import com.peerzap.ui.fmtSize
import com.peerzap.ui.l
import com.peerzap.ui.s
import com.peerzap.ui.strList
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebbleDivider
import com.peerzap.ui.theme.PebbleEmpty
import com.peerzap.ui.theme.PebbleGap
import com.peerzap.ui.theme.PebblePrimaryButton
import com.peerzap.ui.theme.PebbleRoundButton
import com.peerzap.ui.theme.PebbleSectionLabel
import com.peerzap.ui.theme.PebbleSheetHeader
import com.peerzap.ui.theme.PebbleTopBar
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble
import org.json.JSONObject

/** The Transfers page: incoming requests, what is running now, and the history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen(onBack: (() -> Unit)? = null) {
    val pal = pebble
    val incoming = PeerZap.incoming
    val active = PeerZap.transfers.filter { it.s("status") == "active" || it.s("status") == "waiting" }
    val history = PeerZap.history
    var detail by remember { mutableStateOf<JSONObject?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            PebbleTopBar(
                title = "Transfers",
                eyebrow = if (active.isEmpty()) "Nothing in flight" else "${active.size} in progress",
                onBack = onBack,
                actions = {
                    if (history.isNotEmpty()) {
                        PebbleRoundButton(
                            icon = Icons.Rounded.DeleteSweep,
                            description = "Clear history",
                            onClick = {
                                PeerZap.clearHistory()
                                PeerZap.toast("History cleared")
                            },
                        )
                    }
                },
            )
        }

        if (incoming.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleSectionLabel("Incoming requests")
                }
            }
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    incoming.forEach { inc ->
                        IncomingCard(inc, { PeerZap.accept(it) }, { PeerZap.reject(it) })
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleSectionLabel("Active")
            }
        }
        if (active.isEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleCard { PebbleEmpty(title = "No transfers in progress.") }
                }
            }
        } else {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    active.forEach { t ->
                        TransferCard(t) { PeerZap.cancel(it) }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleSectionLabel("History")
            }
        }
        if (history.isEmpty()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleCard { PebbleEmpty(title = "No transfers yet.") }
                }
            }
        } else {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleCard {
                        history.forEachIndexed { i, e ->
                            HistoryRow(e) { detail = it }
                            if (i != history.lastIndex) PebbleDivider(Modifier.padding(start = 54.dp))
                        }
                    }
                }
            }
        }

        item { PebbleGap(8.dp) }
    }

    detail?.let { rec ->
        ModalBottomSheet(
            onDismissRequest = { detail = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = pal.card,
        ) {
            HistoryDetail(
                rec = rec,
                onOpen = { name ->
                    PeerZap.openHistoryFile(rec.s("id"))
                },
                onRemove = {
                    PeerZap.removeHistory(rec.s("id"))
                    detail = null
                },
                onClose = { detail = null },
            )
        }
    }
}

/** One history record, as a sheet: who, when, the files, and what can be done with them. */
@Composable
private fun HistoryDetail(
    rec: JSONObject,
    onOpen: (String) -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
) {
    val pal = pebble
    val files = rec.strList("files")
    Column(Modifier.padding(bottom = 24.dp)) {
        PebbleSheetHeader(
            title = (if (rec.s("dir") == "recv") "From " else "To ") + rec.s("peer", "Device").ifEmpty { "Device" },
            subtitle = "${rec.l("count")} file(s) · ${fmtSize(rec.l("size"))}",
            onClose = onClose,
        )
        Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                StatusBadge(rec.s("status"))
                Spacer(Modifier.weight(1f))
                Text(
                    text = com.peerzap.ui.timeAgo(rec.l("time")),
                    style = PebbleType.caption,
                    color = pal.muted,
                )
            }
            Spacer(Modifier.height(12.dp))
            PebbleCard {
                Column(Modifier.padding(PebbleDim.cardPad)) {
                    if (files.isEmpty()) {
                        Text("No file names recorded.", style = PebbleType.body, color = pal.muted)
                    }
                    files.forEachIndexed { i, name ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Text(
                                name,
                                style = PebbleType.body,
                                color = pal.ink,
                                modifier = Modifier.weight(1f),
                            )
                            PebblePillAction("Open") { onOpen(name) }
                        }
                        if (i != files.lastIndex) PebbleDivider()
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    PebblePillAction("Remove record", onRemove)
                }
                Box(Modifier.weight(1f)) {
                    PebblePrimaryButton("Close", onClose)
                }
            }
        }
    }
}
