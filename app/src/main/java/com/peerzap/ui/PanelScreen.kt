package com.peerzap.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peerzap.PeerZap
import com.peerzap.Store
import com.peerzap.ui.components.TransferCard
import com.peerzap.ui.theme.CookieTile
import com.peerzap.ui.theme.PebbleBadge
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebblePrimaryButton
import com.peerzap.ui.theme.PebbleRoundButton
import com.peerzap.ui.theme.PebbleSecondaryButton
import com.peerzap.ui.theme.PebbleSegmented
import com.peerzap.ui.theme.PebbleSheet
import com.peerzap.ui.theme.PebbleTone
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.cookieRadius
import com.peerzap.ui.theme.pebble
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The panel, in Material 3's expressive register — the same sheet and cookies Uplixa's panel uses.
 *
 * A cookie tile springs in beside the title, the Send / Receive segments slide, the transfer ring
 * and its thick bar ease towards their target on a spring, and the panel itself rises from the
 * foot of the screen and drags down to dismiss.
 */
@Composable
fun PanelScreen(
    onDismiss: () -> Unit,
    onPickFiles: () -> Unit,
) {
    val pal = pebble
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // The "closing this panel does not stop a transfer" note is shown the first time only.
    val showHint = remember { !Store(ctx).panelHintShown() }
    LaunchedEffect(Unit) { if (showHint) Store(ctx).setPanelHintShown(true) }
    var mode by remember { mutableStateOf(if (PeerZap.incoming.isNotEmpty()) 1 else 0) }

    // A file arriving puts the panel on the Receive tab (unless files are queued to send).
    LaunchedEffect(PeerZap.incoming.isNotEmpty()) {
        if (PeerZap.incoming.isNotEmpty() && PeerZap.pending.isEmpty()) mode = 1
    }

    // The panel keeps the engine re-armed while it is on screen, like the app does.
    LaunchedEffect(Unit) {
        while (true) {
            delay(2500)
            PeerZap.tick()
        }
    }

    val pending = PeerZap.pending
    val devices = PeerZap.devices
    val incoming = PeerZap.incoming
    val active = PeerZap.transfers.filter { it.s("status") == "active" || it.s("status") == "waiting" }
    val activeSend = active.filter { it.s("dir") == "send" }
    val activeRecv = active.filter { it.s("dir") != "send" }

    // A transfer that just ended stays on screen for a moment, so even a small file shows its
    // 100% and "Sent to …" instead of vanishing the frame it finishes.
    var finished by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var wasActive by remember { mutableStateOf(emptyList<org.json.JSONObject>()) }
    LaunchedEffect(active.size) {
        if (wasActive.isNotEmpty() && active.isEmpty()) {
            finished = wasActive.first()
            delay(2600)
            finished = null
        }
        wasActive = active
    }

    val panelTitle = when {
        activeRecv.isNotEmpty() -> "Receiving"
        activeSend.isNotEmpty() -> "Sending"
        mode == 0 -> if (pending.isEmpty()) "Send a file" else "Send"
        else -> "Receive"
    }
    // COUI's bottom sheet, arranged the ColorOS way: title in the sheet's own title slot,
    // the close action in its trailing slot, the body under both.
    val sheetVisible = remember { mutableStateOf(true) }
    com.itos.coui.sheet.BottomSheet(
        visible = sheetVisible,
        onDismissRequest = { onDismiss() },
        showDragHandle = true,
        scrollableContent = false,
        titleContent = {
            Text(
                text = panelTitle,
                style = PebbleType.sheetTitle,
                color = com.itos.coui.layout.CouiPageDefaults.themeColors().title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingButton = com.itos.coui.sheet.CouiSheetButton(
            onClick = { onDismiss() },
            label = "Close",
        ),
    ) {

        PebbleSegmented(
            options = listOf("Send", "Receive"),
            selected = mode,
            onSelect = { mode = it },
        )
        Spacer(Modifier.height(12.dp))

        // No weight here: the sheet wraps its content, and only scrolls once the content is
        // taller than the sheet can be. A weighted child stretched the sheet to its maximum
        // height and left a block of empty space under the last card.
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            if (active.isNotEmpty()) {
                active.forEach { t ->
                    TransferCard(t) { PeerZap.cancel(it) }
                    Spacer(Modifier.height(10.dp))
                }
            }
            finished?.let { t ->
                FinishedCard(t)
                Spacer(Modifier.height(10.dp))
            }

            if (mode == 0) {
                SendBody(
                    pending = pending,
                    devices = devices,
                    onPickFiles = onPickFiles,
                    onClear = { PeerZap.clearPending() },
                    onRemove = { PeerZap.removePending(it) },
                    onSend = { d -> sendToDevice(d) },
                )
            } else {
                ReceiveBody(
                    incoming = incoming,
                    running = PeerZap.running,
                    visible = PeerZap.settings.visible,
                    localIp = PeerZap.localIp,
                    onAccept = { PeerZap.accept(it) },
                    onReject = { PeerZap.reject(it) },
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        // Said once, the first time the panel is opened, and never again.
        if (showHint) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Closing this panel does not stop a transfer.",
                style = PebbleType.caption,
                color = pal.muted,
            )
        }
    }
}

@Composable
private fun PanelHeader(title: String, onDismiss: () -> Unit) {
    val pal = pebble
    Row(verticalAlignment = Alignment.CenterVertically) {
        CookieTile(
            icon = Icons.Rounded.Send,
            size = 52.dp,
            color = pal.accent,
            tint = pal.onAccent,
            iconSize = 24.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("PeerZap", style = PebbleType.eyebrow, color = pal.muted)
            Text(title, style = PebbleType.title, color = pal.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PebbleRoundButton(
            icon = Icons.Rounded.Close,
            description = "Close the panel",
            onClick = onDismiss,
            size = 46.dp,
            iconSize = 20.dp,
        )
    }
}

/* --------------------------------------------------------------------- send */

@Composable
private fun SendBody(
    pending: List<org.json.JSONObject>,
    devices: List<org.json.JSONObject>,
    onPickFiles: () -> Unit,
    onClear: () -> Unit,
    onRemove: (Int) -> Unit,
    onSend: (org.json.JSONObject) -> Unit,
) {
    val pal = pebble
    if (pending.isEmpty()) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CookieTile(
                    icon = Icons.Rounded.Add,
                    size = 46.dp,
                    color = pal.soft,
                    tint = pal.accentDeep,
                    iconSize = 22.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Pick the files first", style = PebbleType.row, color = pal.ink)
                    Text(
                        "Then tap the device to send them to.",
                        style = PebbleType.body,
                        color = pal.muted,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            PebblePrimaryButton("Choose files", onPickFiles, icon = Icons.Rounded.Add)
        }
        Spacer(Modifier.height(10.dp))
    } else {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ready to send · ${pending.size} file(s)", style = PebbleType.row, color = pal.ink)
                    Text(
                        "${fmtSize(pending.sumOf { it.l("size") })} · pick a device",
                        style = PebbleType.caption,
                        color = pal.muted,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            pending.forEachIndexed { index, f ->
                FileRow(
                    name = f.s("name"),
                    sub = if (f.l("size") > 0) fmtSize(f.l("size")) else "Unknown size",
                    icon = fileIcon(f.s("name"), f.s("mime")),
                    trailing = "Remove",
                    onTrailing = { onRemove(index) },
                    delayMs = (index * 40L).coerceAtMost(160L),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    PebbleSecondaryButton("Clear", onClear, Modifier.fillMaxWidth())
                }
                Box(Modifier.weight(1f)) {
                    PebblePrimaryButton("Choose files", onPickFiles, Modifier.fillMaxWidth())
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        if (devices.isEmpty()) {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CookieTile(
                        icon = Icons.Rounded.PhoneAndroid,
                        size = 46.dp,
                        color = pal.panel,
                        tint = pal.accentDeep,
                        iconSize = 22.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Scanning the network…", style = PebbleType.row, color = pal.ink)
                        Text(
                            "Same Wi-Fi with PeerZap open — or bring both phones close and Wi-Fi Direct finds them.",
                            style = PebbleType.body,
                            color = pal.muted,
                        )
                    }
                }
            }
        } else {
            Card {
                devices.forEachIndexed { i, d ->
                    DevicePanelRow(d, delayMs = (i * 40L).coerceAtMost(160L)) { onSend(d) }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ receive */

@Composable
private fun ReceiveBody(
    incoming: List<org.json.JSONObject>,
    running: Boolean,
    visible: Boolean,
    localIp: String,
    onAccept: (String) -> Unit,
    onReject: (String) -> Unit,
) {
    val pal = pebble
    if (incoming.isNotEmpty()) {
        incoming.forEach { inc ->
            val auto = inc.b("auto")
            val pin = inc.s("pin")
            val files = inc.strList("files")
            val radius = cookieRadius(progress = 0.85f)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(radius))
                    .background(pal.soft)
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CookieTile(
                        icon = Icons.Rounded.ArrowDownward,
                        size = 48.dp,
                        color = pal.accent,
                        tint = pal.onAccent,
                        iconSize = 22.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "From " + inc.s("peer", "Device").ifEmpty { "Device" },
                            style = PebbleType.row,
                            color = pal.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${inc.l("count").toInt()} file(s)" + (if (pin.isNotEmpty() && !auto) " · PIN $pin" else ""),
                            style = PebbleType.body,
                            color = pal.muted,
                        )
                    }
                    if (auto) PebbleBadge("Receiving", tone = PebbleTone.Accent)
                }
                if (files.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    files.take(4).forEach { name ->
                        Text(
                            name,
                            style = PebbleType.caption,
                            color = pal.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (files.size > 4) {
                        Text("+${files.size - 4} more", style = PebbleType.caption, color = pal.muted)
                    }
                }
                if (!auto) {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            PebbleSecondaryButton("Decline", { onReject(inc.s("id")) }, Modifier.fillMaxWidth())
                        }
                        Box(Modifier.weight(1f)) {
                            PebblePrimaryButton("Accept", { onAccept(inc.s("id")) }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    } else {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CookieTile(
                    icon = Icons.Rounded.CheckCircle,
                    size = 48.dp,
                    color = if (running) pal.accent else pal.panel,
                    tint = if (running) pal.onAccent else pal.accentDeep,
                    iconSize = 22.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (running) "Listening for files" else "Starting…",
                        style = PebbleType.row,
                        color = pal.ink,
                    )
                    Text(
                        if (visible) "Visible to nearby devices" + (if (localIp.isNotEmpty()) " · $localIp" else "")
                        else "Hidden — turn on \"Visible to nearby devices\" in the app",
                        style = PebbleType.body,
                        color = pal.muted,
                    )
                }
            }
        }
    }
}

/* -------------------------------------------------------------------- parts */

/** A rounded card in the panel's own rhythm. */
@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(pebble.card)
            .padding(14.dp),
        content = content,
    )
}

/** One file in the queue: a cookie tile, its name, and a remove pill. */
@Composable
private fun FileRow(
    name: String,
    sub: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    trailing: String,
    onTrailing: () -> Unit,
    delayMs: Long = 0L,
) {
    val pal = pebble
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CookieTile(
            icon = icon,
            size = 40.dp,
            color = pal.panel,
            tint = pal.accentDeep,
            iconSize = 18.dp,
            delayMs = delayMs,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = PebbleType.body, color = pal.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = PebbleType.caption, color = pal.muted)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(pal.chip)
                .clickable(onClick = onTrailing)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Text(trailing, style = PebbleType.label, color = pal.ink)
        }
    }
}

/** One nearby device: a cookie tile, its name and address, and a Send pill. */
@Composable
private fun DevicePanelRow(d: org.json.JSONObject, delayMs: Long = 0L, onSend: () -> Unit) {
    val pal = pebble
    val sub = buildString {
        append(d.s("ip"))
        fun sep() { if (isNotEmpty()) append(" · ") }
        if (d.b("direct")) { sep(); append("Direct link") }
        else if (d.s("model").isNotEmpty()) { sep(); append(d.s("model")) }
        if (d.b("stock")) { sep(); append("Quick Share") }
    }

    // Swipe the row from right to left to send — the same thing the Send pill does.
    val density = LocalDensity.current
    val maxPx = with(density) { 128.dp.toPx() }
    val thresholdPx = with(density) { 64.dp.toPx() }
    val drag = remember(d.s("id")) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val swipe = Modifier.pointerInput(d.s("id")) {
        detectHorizontalDragGestures(
            onHorizontalDrag = { change, amount ->
                change.consume()
                scope.launch {
                    drag.snapTo((drag.value + amount).coerceIn(-maxPx, 0f))
                }
            },
            onDragEnd = {
                if (drag.value <= -thresholdPx) onSend()
                scope.launch {
                    drag.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 500f))
                }
            },
            onDragCancel = {
                scope.launch { drag.animateTo(0f) }
            },
        )
    }

    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(pal.soft),
    ) {
        // What the row uncovers as it slides: a Send mark on the right.
        Row(
            Modifier
                .matchParentSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            Text("Send", style = PebbleType.pill, color = pal.accentDeep)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(drag.value.roundToInt(), 0) }
                .clip(RoundedCornerShape(18.dp))
                .background(pal.card)
                .then(swipe)
                .clickable(onClick = onSend)
                .padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CookieTile(
                icon = Icons.Rounded.PhoneAndroid,
                size = 44.dp,
                color = pal.panel,
                tint = pal.accentDeep,
                iconSize = 20.dp,
                delayMs = delayMs,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    d.s("name", "Device").ifEmpty { "Device" },
                    style = PebbleType.row,
                    color = pal.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(sub, style = PebbleType.caption, color = pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(pal.accent)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text("Send", style = PebbleType.label, color = pal.onAccent)
            }
        }
    }
}

/** A transfer that has just finished: its own card, 100%, and what happened. */
@Composable
private fun FinishedCard(t: org.json.JSONObject) {
    val pal = pebble
    val recv = t.s("dir") != "send"
    val peer = t.s("peer", "Device").ifEmpty { "Device" }
    val ok = t.s("status") == "completed" || t.s("status").isEmpty()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(pal.soft)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CookieTile(
            icon = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
            size = 46.dp,
            color = if (ok) pal.accent else pal.danger,
            tint = pal.onAccent,
            iconSize = 20.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                (if (recv) "Received from " else "Sent to ") + peer,
                style = PebbleType.row,
                color = pal.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${t.l("count")} file(s) · ${fmtSize(t.l("size"))}" + (if (ok) " · 100%" else " · " + t.s("status")),
                style = PebbleType.caption,
                color = pal.muted,
                maxLines = 1,
            )
        }
    }
}

