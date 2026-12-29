package com.peerzap.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peerzap.BuildConfig
import com.peerzap.PeerZap
import com.peerzap.R
import com.peerzap.core.Developer
import com.peerzap.core.ImageMemory
import com.peerzap.core.TelegramDirectory
import com.peerzap.ui.theme.CookieTile
import com.peerzap.ui.theme.PebbleBadge
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDialog
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebbleDivider
import com.peerzap.ui.theme.PebbleNavRow
import com.peerzap.ui.theme.PebblePill
import com.peerzap.ui.theme.PebbleSectionLabel
import com.peerzap.ui.theme.PebbleTopBar
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

/**
 * About: what this app is, who made it, and every way to reach them.
 *
 * The order follows PebbleTube's: the app first (a name and a version you can quote in a bug
 * report), then the two Telegram rooms, then the person, then the project, then the licence and the
 * device. Nothing here needs the app to be online — every line is already in it.
 */
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onOpenDeveloper: () -> Unit,
    onOpenWhatsNew: () -> Unit,
    onOpenUpdate: () -> Unit,
) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var dialog by remember { mutableStateOf<AboutDialog?>(null) }
    val open: (String) -> Unit = { link -> runCatching { uri.openUri(link) } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            PebbleTopBar(
                eyebrow = "Settings",
                title = "About",
                onBack = onBack,
                actions = {
                    PebblePill(
                        text = "Copy",
                        onClick = {
                            copyToClipboard(context, Developer.details())
                            PeerZap.toast("Developer details copied")
                        },
                        icon = Icons.Rounded.ContentCopy,
                    )
                },
            )
        }

        item { AboutHeader() }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                TelegramCard(
                    handle = Developer.CHANNEL,
                    label = "Channel",
                    blurb = "Releases, screenshots and what is next.",
                    onJoin = { open(Developer.CHANNEL_URL) },
                )
                Spacer(Modifier.height(10.dp))
                TelegramCard(
                    handle = Developer.GROUP,
                    label = "Support group",
                    blurb = "Ask a question, report a broken transfer.",
                    onJoin = { open(Developer.GROUP_URL) },
                )
                Spacer(Modifier.height(18.dp))
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleSectionLabel("Creator")
                PebbleCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { open(Developer.CHANNEL_URL) }
                            .padding(horizontal = PebbleDim.cardPad, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar()
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(Developer.NAME, style = PebbleType.row, color = pebble.ink, maxLines = 1)
                            Text(
                                Developer.ROLE,
                                style = PebbleType.body,
                                color = pebble.muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Rounded.ChatBubble, null, tint = pebble.muted, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(18.dp))

                PebbleSectionLabel("App")
                PebbleCard {
                    PebbleNavRow(
                        title = "Developer",
                        subtitle = "The person behind it, and every way to reach them",
                        icon = Icons.Rounded.Person,
                        chevron = true,
                        onClick = onOpenDeveloper,
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "What's new",
                        subtitle = "Release notes for ${BuildConfig.VERSION_NAME}",
                        icon = Icons.Rounded.Article,
                        chevron = true,
                        onClick = onOpenWhatsNew,
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "Update",
                        subtitle = "Check for a newer build",
                        icon = Icons.Rounded.Update,
                        chevron = true,
                        onClick = onOpenUpdate,
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "Device",
                        subtitle = "${Build.MANUFACTURER} ${Build.MODEL}",
                        icon = Icons.Rounded.Android,
                        chevron = true,
                        onClick = { dialog = AboutDialog.DEVICE },
                    )
                }
                Spacer(Modifier.height(18.dp))

                PebbleSectionLabel("Contact")
                PebbleCard {
                    PebbleNavRow(
                        title = "Telegram",
                        subtitle = "@${Developer.CHANNEL}",
                        icon = Icons.Rounded.ChatBubble,
                        chevron = true,
                        onClick = { open(Developer.CHANNEL_URL) },
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "Owned by",
                        subtitle = Developer.OWNER,
                        icon = Icons.Rounded.Person,
                        chevron = true,
                        onClick = { open(Developer.GITHUB) },
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "Website",
                        subtitle = Developer.WEBSITE_LABEL,
                        icon = Icons.Rounded.Language,
                        chevron = true,
                        onClick = { open(Developer.WEBSITE) },
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "GitHub",
                        subtitle = "Source, issues and pull requests",
                        icon = Icons.Rounded.Code,
                        chevron = true,
                        onClick = { open(Developer.GITHUB) },
                    )
                }
                Spacer(Modifier.height(18.dp))

                PebbleSectionLabel("Legal")
                PebbleCard {
                    PebbleNavRow(
                        title = "Licence",
                        subtitle = Developer.LICENSE,
                        icon = Icons.Rounded.Article,
                        chevron = true,
                        onClick = { open(Developer.LICENSE_URL) },
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "Notices",
                        subtitle = "What this app is built on",
                        icon = Icons.Rounded.Info,
                        chevron = true,
                        onClick = { dialog = AboutDialog.NOTICES },
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "${Developer.APP} · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${Developer.LICENSE}",
                    style = PebbleType.caption,
                    color = pebble.muted,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    when (dialog) {
        AboutDialog.NOTICES -> PebbleDialog(
            title = "Notices",
            body = NOTICES,
            confirmText = "Close",
            onConfirm = { dialog = null },
            onDismiss = { dialog = null },
            dismissText = null,
        )
        AboutDialog.DEVICE -> PebbleDialog(
            title = "Device",
            body = deviceLine(context),
            confirmText = "Copy",
            onConfirm = {
                copyToClipboard(context, deviceLine(context))
                PeerZap.toast("Device details copied")
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

/**
 * Developer: the person, their rooms, and what the app is made of — with one button that copies all
 * of it, because the first thing anyone asks in a support chat is "which build, and where do I find
 * you".
 */
@Composable
fun DeveloperScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val open: (String) -> Unit = { link -> runCatching { uri.openUri(link) } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            PebbleTopBar(
                eyebrow = "About",
                title = "Developer",
                onBack = onBack,
                actions = {
                    PebblePill(
                        text = "Copy",
                        onClick = {
                            copyToClipboard(context, Developer.details())
                            PeerZap.toast("Details copied")
                        },
                        icon = Icons.Rounded.ContentCopy,
                    )
                },
            )
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleCard {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PebbleDim.cardPad, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Avatar(size = 64.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(Developer.NAME, style = PebbleType.title, color = pebble.ink)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            Developer.ROLE,
                            style = PebbleType.body,
                            color = pebble.muted,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PebbleBadge("Owner · ${Developer.OWNER}")
                            PebbleBadge("v${BuildConfig.VERSION_NAME}")
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))

                PebbleSectionLabel("Rooms")
                PebbleCard {
                    PebbleNavRow(
                        title = "Channel",
                        subtitle = "@${Developer.CHANNEL} · releases and screenshots",
                        icon = Icons.Rounded.ChatBubble,
                        chevron = true,
                        onClick = { open(Developer.CHANNEL_URL) },
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "Support group",
                        subtitle = "@${Developer.GROUP} · questions and bug reports",
                        icon = Icons.Rounded.ChatBubble,
                        chevron = true,
                        onClick = { open(Developer.GROUP_URL) },
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "GitHub",
                        subtitle = Developer.WEBSITE_LABEL,
                        icon = Icons.Rounded.Code,
                        chevron = true,
                        onClick = { open(Developer.GITHUB) },
                    )
                }
                Spacer(Modifier.height(18.dp))

                PebbleSectionLabel("Built with")
                PebbleCard {
                    Developer.stack.forEachIndexed { index, (label, value) ->
                        if (index > 0) PebbleDivider(startInset = PebbleDim.cardPad)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = PebbleDim.cardPad, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = PebbleType.body, color = pebble.muted, modifier = Modifier.weight(1f))
                            Text(value, style = PebbleType.row, color = pebble.ink, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))

                PebblePill(
                    text = "Copy all details",
                    onClick = {
                        copyToClipboard(context, Developer.details())
                        PeerZap.toast("Developer details copied")
                    },
                    selected = true,
                    icon = Icons.Rounded.ContentCopy,
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "Bugs and transfer breakages are best reported in the support group, with the build number above.",
                    style = PebbleType.caption,
                    color = pebble.muted,
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/* ---------------------------------------------------------------------- parts */

private enum class AboutDialog { DEVICE, NOTICES }

@Composable
private fun AboutHeader() {
    val pal = pebble
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CookieTile(
            icon = Icons.Rounded.Send,
            size = 76.dp,
            color = pal.accent,
            tint = pal.onAccent,
            iconSize = 34.dp,
        )
        Spacer(Modifier.height(10.dp))
        Text(Developer.APP, style = PebbleType.title, color = pal.ink)
        Spacer(Modifier.height(2.dp))
        Text(
            "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            style = PebbleType.body,
            color = pal.muted,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Direct, fast, effortless nearby file sharing — send and receive over your own Wi-Fi.",
            style = PebbleType.caption,
            color = pal.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
}

/**
 * A Telegram room: its real picture and title from Telegram's own preview page, the handle, what it
 * is for, and one way in.
 */
@Composable
private fun TelegramCard(
    handle: String,
    label: String,
    blurb: String,
    onJoin: () -> Unit,
) {
    val pal = pebble
    var info by remember(handle) { mutableStateOf(TelegramDirectory.cached(handle)) }
    LaunchedEffect(handle) { info = TelegramDirectory.fetch(handle) }

    PebbleCard(Modifier.clickable(onClick = onJoin)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = PebbleDim.cardPad, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelPhoto(url = info?.photoUrl, size = 46.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = PebbleType.eyebrow, color = pal.muted)
                Text(
                    text = info?.title ?: "@$handle",
                    style = PebbleType.row,
                    color = pal.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("@$handle", style = PebbleType.caption, color = pal.accentDeep, maxLines = 1)
                if (info?.members != null) {
                    Text(info?.members ?: "", style = PebbleType.caption, color = pal.muted, maxLines = 1)
                } else {
                    Text(blurb, style = PebbleType.body, color = pal.muted, maxLines = 2)
                }
            }
            Spacer(Modifier.width(8.dp))
            PebblePill(text = "Join", onClick = onJoin, selected = true)
        }
    }
}

/** The creator's own portrait, bundled — a page about a person should not show a grey circle. */
@Composable
private fun Avatar(size: androidx.compose.ui.unit.Dp = 48.dp) {
    val pal = pebble
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(pal.soft),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.dev_avatar),
            contentDescription = "BonkerUnkil (Bonki)",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** A Telegram channel's picture, decoded at the size the card draws it. */
@Composable
private fun ChannelPhoto(url: String?, size: androidx.compose.ui.unit.Dp) {
    val pal = pebble
    val bitmap by produceState<ImageBitmap?>(initialValue = url?.let { ImageMemory.get(it) }, url) {
        if (value != null) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            url?.let { link ->
                runCatching {
                    URL(link).openStream().use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                }.getOrNull()
            }
        }
        if (loaded != null && url != null) ImageMemory.put(url, loaded)
        value = loaded
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(pal.soft),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Rounded.ChatBubble, null, tint = pal.accentDeep, modifier = Modifier.size(size * 0.45f))
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("PeerZap", text))
}

private fun deviceLine(context: Context): String =
    buildString {
        appendLine("${Developer.APP} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        append("ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
    }

private const val NOTICES =
    "PeerZap — Copyright (C) 2026 SwitchToWork. Licensed under GPL-3.0.\n\n" +
        "Design language: Pebble, carried over from PebbleTube (GPL-3.0) — palette roles, type " +
        "scale, three radii, component vocabulary and motion.\n\n" +
        "Typeface: OneGit Sans, bundled with Pebble.\n\n" +
        "Icons: Material Symbols Rounded (Apache 2.0), from google/material-design-icons.\n\n" +
        "Sharing engine: a Kotlin port of PeerZap 1.92 — UDP discovery, the TCP offer/accept/stream " +
        "transfer, the file manager, and the Quick Share wire protocol (UKEY2, D2D, framing)."
