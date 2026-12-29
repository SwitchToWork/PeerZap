package com.peerzap.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.peerzap.PeerZap
import com.peerzap.ui.b
import com.peerzap.ui.fileIcon
import com.peerzap.ui.fmtEta
import com.peerzap.ui.fmtSize
import com.peerzap.ui.fmtSpeed
import com.peerzap.ui.l
import com.peerzap.ui.s
import com.peerzap.ui.strList
import com.peerzap.ui.timeAgo
import com.peerzap.ui.theme.PebbleBadge
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebbleNavRow
import com.peerzap.ui.theme.PebblePrimaryButton
import com.peerzap.ui.theme.PebbleTone
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble
import org.json.JSONObject

/** A circular percentage ring, the app's live-progress mark. */
@Composable
fun ProgressRing(percent: Int, size: Dp = 52.dp) {
    val pal = pebble
    val p by animateFloatAsState(
        targetValue = (percent / 100f).coerceIn(0f, 1f),
        animationSpec = tween(420),
        label = "ring",
    )
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = this.size.minDimension * 0.11f
            val inset = stroke / 2
            drawArc(
                color = pal.hair,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(this.size.width - stroke, this.size.height - stroke),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = pal.accent,
                startAngle = -90f,
                sweepAngle = 360f * p,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(this.size.width - stroke, this.size.height - stroke),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Text(
            text = "$percent%",
            style = PebbleType.label,
            color = pal.ink,
        )
    }
}

/** A hairline progress bar. */
@Composable
fun ProgressBar(percent: Int, modifier: Modifier = Modifier) {
    val p by animateFloatAsState(
        targetValue = (percent / 100f).coerceIn(0f, 1f),
        animationSpec = tween(420),
        label = "bar",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(50))
            .background(pebble.hair),
    ) {
        Box(
            Modifier
                .fillMaxWidth(p)
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(pebble.accent),
        )
    }
}

/** An in-flight transfer: the ring, who it is with, and how far along it is. */
@Composable
fun TransferCard(t: JSONObject, onCancel: (String) -> Unit) {
    val pal = pebble
    val id = t.s("id")
    val size = t.l("size")
    val done = t.l("done")
    val pct = if (size > 0) ((done * 100) / size).coerceIn(0, 100).toInt() else 0
    val dir = t.s("dir")
    val peer = t.s("peer", "Device").ifEmpty { "Device" }
    val speed = fmtSpeed(t.l("speed"))
    val eta = fmtEta(t.l("eta"))
    PebbleCard {
        Column(Modifier.padding(PebbleDim.cardPad)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProgressRing(pct)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = (if (dir == "send") "Sending to " else "Receiving from ") + peer,
                        style = PebbleType.row,
                        color = pal.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${t.l("count")} file(s) · ${fmtSize(done)} of ${fmtSize(size)}",
                        style = PebbleType.caption,
                        color = pal.muted,
                        maxLines = 1,
                    )
                    val meta = listOf(speed, eta).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(meta, style = PebbleType.caption, color = pal.muted, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            ProgressBar(pct)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PebblePillAction("Cancel") { onCancel(id) }
            }
        }
    }
}

/** A small ghost pill button for secondary actions inside cards. */
@Composable
fun PebblePillAction(text: String, onClick: () -> Unit) {
    val pal = pebble
    Box(
        Modifier
            .clip(RoundedCornerShape(PebbleDim.pill))
            .background(pal.chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = PebbleType.pill, color = pal.ink)
    }
}

/** An incoming request: who it is from, the files, and Accept / Decline. */
@Composable
fun IncomingCard(
    inc: JSONObject,
    onAccept: (String) -> Unit,
    onReject: (String) -> Unit,
) {
    val pal = pebble
    val id = inc.s("id")
    val auto = inc.b("auto")
    val pin = inc.s("pin")
    val files = inc.strList("files")
    PebbleCard {
        Column(Modifier.padding(PebbleDim.cardPad)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ArrowDownward, null, tint = pal.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "From " + inc.s("peer", "Device").ifEmpty { "Device" },
                        style = PebbleType.row,
                        color = pal.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${inc.l("count").toInt()} file(s)" + (if (pin.isNotEmpty() && !auto) " · PIN $pin" else ""),
                        style = PebbleType.caption,
                        color = pal.muted,
                    )
                }
                if (auto) PebbleBadge("Receiving", tone = PebbleTone.Accent)
            }
            if (files.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                files.take(4).forEach { name ->
                    Text(name, style = PebbleType.caption, color = pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (files.size > 4) {
                    Text("+${files.size - 4} more", style = PebbleType.caption, color = pal.muted)
                }
            }
            if (!auto) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        PebblePillAction("Decline") { onReject(id) }
                    }
                    Box(Modifier.weight(1f)) {
                        PebblePrimaryButton("Accept", { onAccept(id) })
                    }
                }
            }
        }
    }
}

/** A finished transfer in the history list. */
@Composable
fun HistoryRow(e: JSONObject, onClick: (JSONObject) -> Unit) {
    val pal = pebble
    val recv = e.s("dir") == "recv"
    val status = e.s("status")
    val names = e.strList("files").joinToString(", ")
    PebbleNavRow(
        title = (if (recv) "From " else "To ") + e.s("peer", "Device").ifEmpty { "Device" },
        subtitle = "${e.l("count")} file(s) · ${fmtSize(e.l("size"))} · ${timeAgo(e.l("time"))}",
        icon = if (recv) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
        trailing = { StatusBadge(status) },
        onClick = { onClick(e) },
    )
    if (names.isNotEmpty()) {
        Text(
            names,
            style = PebbleType.caption,
            color = pal.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 54.dp, end = PebbleDim.cardPad, bottom = 10.dp),
        )
    }
}

@Composable
fun StatusBadge(status: String) {
    val tone = when (status) {
        "completed" -> PebbleTone.Ok
        "failed" -> PebbleTone.Danger
        "cancelled", "rejected" -> PebbleTone.Warn
        "active", "waiting" -> PebbleTone.Accent
        else -> PebbleTone.Quiet
    }
    PebbleBadge(status.ifEmpty { "done" }, tone = tone)
}

/** A nearby device, as a row: name, address, and a Send / Select files chip. */
@Composable
fun DeviceRow(d: JSONObject, hasPending: Boolean, onClick: () -> Unit) {
    val pal = pebble
    val sub = buildString {
        append(d.s("ip"))
        if (d.b("direct")) append(" · Direct link")
        else if (d.s("model").isNotEmpty()) append(" · " + d.s("model"))
        if (d.b("stock")) append(" · Quick Share")
    }
    PebbleNavRow(
        title = d.s("name", "Device").ifEmpty { "Device" },
        subtitle = sub,
        icon = Icons.Rounded.PhoneAndroid,
        trailing = {
            Text(
                text = if (hasPending) "Send" else "Select files",
                style = PebbleType.label,
                color = if (hasPending) pal.accent else pal.muted,
            )
        },
        onClick = onClick,
    )
}

/** The queued files waiting for a device. */
@Composable
fun PendingFilesCard(
    pending: List<JSONObject>,
    onClear: () -> Unit,
    onChooseDevice: () -> Unit,
    onRemove: (Int) -> Unit,
) {
    val pal = pebble
    val total = pending.sumOf { it.l("size") }
    PebbleCard {
        Column(Modifier.padding(PebbleDim.cardPad)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ready to send · ${pending.size} file(s)", style = PebbleType.row, color = pal.ink)
                    Text(
                        (if (total > 0) fmtSize(total) else "Size unknown") + " · pick a device to send to",
                        style = PebbleType.caption,
                        color = pal.muted,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            pending.forEachIndexed { index, f ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(fileIcon(f.s("name"), f.s("mime")), null, tint = pal.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            f.s("name"),
                            style = PebbleType.body,
                            color = pal.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (f.l("size") > 0) fmtSize(f.l("size")) else "Unknown size",
                            style = PebbleType.caption,
                            color = pal.muted,
                        )
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .padding(4.dp),
                    ) {
                        PebblePillAction("Remove") { onRemove(index) }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    PebblePillAction("Clear", onClear)
                }
                Box(Modifier.weight(1f)) {
                    PebblePrimaryButton("Choose device", onChooseDevice)
                }
            }
        }
    }
}

/** "Listening" / "Starting…" badge, the discoverability mark. */
@Composable
fun ListeningBadge(running: Boolean) {
    if (running) {
        PebbleBadge("Listening", icon = Icons.Rounded.CheckCircle, tone = PebbleTone.Ok)
    } else {
        PebbleBadge("Starting…", tone = PebbleTone.Quiet)
    }
}

/** A failed state badge, for the odd error line. */
@Composable
fun ErrorBadge(text: String) = PebbleBadge(text, icon = Icons.Rounded.Error, tone = PebbleTone.Danger)

@Composable
fun LiveDot(color: Color) {
    Box(
        Modifier
            .size(8.dp)
            .clip(RoundedCornerShape(50))
            .background(color),
    )
}
