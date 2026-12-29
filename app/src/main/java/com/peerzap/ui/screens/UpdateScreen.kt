package com.peerzap.ui.screens

import android.app.Activity
import android.text.format.Formatter
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.peerzap.BuildConfig
import com.peerzap.Updater
import com.peerzap.core.Release
import com.peerzap.core.Releases
import com.peerzap.ui.theme.CookieTile
import com.peerzap.ui.theme.PebbleBadge
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebblePill
import com.peerzap.ui.theme.PebblePrimaryButton
import com.peerzap.ui.theme.PebbleProgressBar
import com.peerzap.ui.theme.PebbleSecondaryButton
import com.peerzap.ui.theme.PebbleSpinner
import com.peerzap.ui.theme.PebbleTopBar
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the page is doing right now. One value, so the page cannot show two answers at once. */
private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val latest: String) : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val done: Long, val total: Long) : UpdateState
    data object Downloaded : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/**
 * Update: the build in hand, the newest one published, and the way between them.
 *
 * Built like PebbleTube's update page: the mark in a cookie tile, the version change / size / date
 * as chips, the changelog as one card per line, and a Download-and-install button that fetches the
 * APK and opens the installer.
 */
@Composable
fun UpdateScreen(
    onBack: () -> Unit,
    onOpenWhatsNew: () -> Unit,
) {
    val pal = pebble
    val context = LocalContext.current
    val activity = context as? Activity
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }

    fun runCheck() {
        if (state is UpdateState.Checking) return
        state = UpdateState.Checking
        scope.launch {
            val result = withContext(Dispatchers.IO) { Releases.fetch(context) }
            state = result.fold(
                onSuccess = { list ->
                    val newer = list.firstOrNull { Releases.isNewer(it.version, BuildConfig.VERSION_NAME) }
                    if (newer != null) UpdateState.Available(newer)
                    else UpdateState.UpToDate(list.firstOrNull()?.version ?: BuildConfig.VERSION_NAME)
                },
                onFailure = { UpdateState.Failed(it.message ?: "Could not reach GitHub") },
            )
        }
    }

    fun download(release: Release) {
        val url = release.apkUrl
        if (url == null) {
            runCatching { uri.openUri(release.pageUrl) }
            return
        }
        state = UpdateState.Downloading(0, 0)
        scope.launch {
            val apk = withContext(Dispatchers.IO) {
                runCatching {
                    Updater.downloadApk(context, url, release.version, object : Updater.Progress {
                        override fun onProgress(done: Long, total: Long) {
                            state = UpdateState.Downloading(done, total)
                        }
                    })
                }.getOrNull()
            }
            if (apk == null) {
                state = UpdateState.Failed("The download did not finish")
                return@launch
            }
            state = UpdateState.Downloaded
            if (activity != null) {
                runCatching { Updater.install(activity, apk) }
                    .onFailure { state = UpdateState.Failed("Could not open the installer") }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            PebbleTopBar(eyebrow = "PeerZap", title = "Update", onBack = onBack)
        }

        item {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = PebbleDim.gutter),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CookieTile(
                    icon = Icons.Rounded.Refresh,
                    size = 80.dp,
                    color = pal.accent,
                    tint = pal.onAccent,
                    iconSize = 36.dp,
                )
                Spacer(Modifier.height(16.dp))
                Text("PeerZap", style = PebbleType.title, color = pal.ink, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text(
                    "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = PebbleType.body,
                    color = pal.muted,
                )
                Spacer(Modifier.height(18.dp))
            }
        }

        when (val s = state) {
            is UpdateState.Available -> {
                val r = s.release
                item {
                    Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FactChip(Icons.Rounded.SwapVert, "${BuildConfig.VERSION_NAME} → ${r.version}")
                            if (r.sizeBytes > 0) {
                                FactChip(Icons.Rounded.Download, Formatter.formatShortFileSize(context, r.sizeBytes))
                            }
                            if (r.published.isNotEmpty()) FactChip(Icons.Rounded.CalendarMonth, r.published)
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }
                releaseSections(r.notes).forEach { (heading, lines) ->
                    if (heading.isNotEmpty()) {
                        item {
                            Text(
                                heading,
                                style = PebbleType.label,
                                color = pal.accentDeep,
                                modifier = Modifier.padding(horizontal = PebbleDim.gutter, vertical = 6.dp),
                            )
                        }
                    }
                    lines.forEach { line ->
                        item {
                            Box(
                                Modifier
                                    .padding(horizontal = PebbleDim.gutter)
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(pal.panel)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Text(line, style = PebbleType.body, color = pal.ink)
                            }
                        }
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                        Spacer(Modifier.height(6.dp))
                        UpdateActions(
                            state = s,
                            release = r,
                            canInstall = Updater.canInstall(context),
                            onAllowInstall = { activity?.let { Updater.requestInstallPermission(it) } },
                            onDownload = { download(r) },
                            onCheck = { runCheck() },
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PebbleSecondaryButton(
                                text = "What's new",
                                onClick = onOpenWhatsNew,
                                modifier = Modifier.weight(1f),
                            )
                            PebbleSecondaryButton(
                                text = "Release page",
                                onClick = { runCatching { uri.openUri(r.pageUrl) } },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            else -> {
                item {
                    Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                        PebbleCard {
                            Column(
                                Modifier
                                    .animateContentSize()
                                    .padding(horizontal = PebbleDim.cardPad, vertical = 18.dp),
                            ) {
                                when (s) {
                                    UpdateState.Idle -> {
                                        Text("Check for a newer build", style = PebbleType.row, color = pal.ink)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "Reads the project's GitHub releases. Nothing is downloaded until you ask.",
                                            style = PebbleType.body,
                                            color = pal.muted,
                                        )
                                    }
                                    UpdateState.Checking -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            PebbleSpinner(size = 20.dp)
                                            Spacer(Modifier.width(12.dp))
                                            Text("Reading the releases…", style = PebbleType.row, color = pal.ink)
                                        }
                                    }
                                    is UpdateState.UpToDate -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            CookieTile(
                                                icon = Icons.Rounded.CheckCircle,
                                                size = 44.dp,
                                                color = pal.accent,
                                                tint = pal.onAccent,
                                                iconSize = 20.dp,
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Column {
                                                Text("You're on the latest build", style = PebbleType.row, color = pal.ink)
                                                Text(
                                                    "Newest published: ${s.latest}",
                                                    style = PebbleType.body,
                                                    color = pal.muted,
                                                )
                                            }
                                        }
                                    }
                                    is UpdateState.Failed -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Error, null, tint = pal.danger, modifier = Modifier.size(22.dp))
                                            Spacer(Modifier.width(10.dp))
                                            Column {
                                                Text("Could not check", style = PebbleType.row, color = pal.ink)
                                                Text(s.reason, style = PebbleType.body, color = pal.muted)
                                            }
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        PebblePrimaryButton(
                            text = if (s is UpdateState.Checking) "Checking…" else "Check for updates",
                            icon = Icons.Rounded.Refresh,
                            enabled = s !is UpdateState.Checking,
                            onClick = { runCheck() },
                        )
                        Spacer(Modifier.height(14.dp))
                        PebblePill(text = "What's new", onClick = onOpenWhatsNew)
                        Spacer(Modifier.height(20.dp))
                        Text(
                            "Builds are published on GitHub. PeerZap has no store listing and no silent updates: " +
                                "the APK you install is the one you chose to download.",
                            style = PebbleType.caption,
                            color = pal.muted,
                        )
                    }
                }
            }
        }
    }
}

/** The download / install button, in whichever state the update is in. */
@Composable
private fun UpdateActions(
    state: UpdateState,
    release: Release,
    canInstall: Boolean,
    onAllowInstall: () -> Unit,
    onDownload: () -> Unit,
    onCheck: () -> Unit,
) {
    val pal = pebble
    when {
        state is UpdateState.Downloading -> {
            val fraction = if (state.total > 0) state.done.toFloat() / state.total else 0f
            PebbleCard {
                Column(Modifier.padding(PebbleDim.cardPad)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PebbleSpinner(size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Downloading ${release.version}…", style = PebbleType.row, color = pal.ink)
                        Spacer(Modifier.weight(1f))
                        if (state.total > 0) {
                            Text("${(fraction * 100).toInt()}%", style = PebbleType.label, color = pal.muted)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    PebbleProgressBar(fraction, height = 12.dp)
                }
            }
        }
        state is UpdateState.Downloaded -> {
            PebbleBadge("Downloaded — opening the installer", tone = com.peerzap.ui.theme.PebbleTone.Ok)
        }
        !canInstall -> {
            PebbleCard {
                Column(Modifier.padding(PebbleDim.cardPad)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, null, tint = pal.ink, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Android needs your permission to install the update.",
                            style = PebbleType.body,
                            color = pal.ink,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    PebblePrimaryButton("Allow install", onAllowInstall)
                }
            }
        }
        else -> {
            PebblePrimaryButton(
                text = "Download and install",
                icon = Icons.Rounded.Download,
                onClick = onDownload,
            )
        }
    }
}

/** A small fact about the release: the version change, the download size, the date. */
@Composable
private fun FactChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val pal = pebble
    Row(
        Modifier
            .clip(RoundedCornerShape(PebbleDim.pill))
            .background(pal.soft)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = pal.accentDeep, modifier = Modifier.size(14.dp))
        Text(text, style = PebbleType.label, color = pal.accentDeep, maxLines = 1)
    }
}

/** A GitHub release body split into heading + bullet lines, for one card per line. */
private fun releaseSections(notes: String): List<Pair<String, List<String>>> {
    val out = ArrayList<Pair<String, MutableList<String>>>()
    var heading = ""
    var items = ArrayList<String>()
    fun close() {
        if (items.isNotEmpty() || heading.isNotEmpty()) out.add(heading to items)
        items = ArrayList()
        heading = ""
    }
    notes.lineSequence().forEach { raw ->
        val line = raw.trim()
        when {
            line.isEmpty() -> Unit
            line.startsWith("## ") -> {
                close()
                heading = line.removePrefix("## ").trim()
            }
            line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") ->
                items.add(line.removePrefix("- ").removePrefix("* ").removePrefix("• ").trim())
            else -> items.add(line)
        }
    }
    close()
    return out.filter { it.second.isNotEmpty() || it.first.isNotEmpty() }
}
