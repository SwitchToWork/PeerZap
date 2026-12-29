package com.peerzap.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.peerzap.PeerZap
import com.peerzap.ui.ACCENT_CHOICES
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDivider
import com.peerzap.ui.theme.PebbleNavRow
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebbleGroup
import com.peerzap.ui.theme.PebblePill
import com.peerzap.ui.theme.PebblePrimaryButton
import com.peerzap.ui.theme.PebbleRoundButton
import com.peerzap.ui.theme.PebbleSegmented
import com.peerzap.ui.theme.PebbleSheetHeader
import com.peerzap.ui.theme.PebbleToggleRow
import com.peerzap.ui.theme.PebbleTopBar
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The Settings page: device, receiving, appearance, Quick Share, diagnostics, update. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAbout: () -> Unit = {},
    onOpenWhatsNew: () -> Unit = {},
    onOpenUpdate: () -> Unit = {},
) {
    val pal = pebble
    val st = PeerZap.settings
    val btPermissions = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { res ->
        PeerZap.setSetting("bt", res.values.all { it }.toString())
    }
    var name by remember(st.deviceName) { mutableStateOf(st.deviceName) }
    var saveDir by remember(st.saveDir) { mutableStateOf(st.saveDir) }
    var log by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            PebbleTopBar(title = "Settings", eyebrow = "PeerZap ${st.version}", onBack = onBack)
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleGroup(header = "Device") {
                    Column(Modifier.padding(PebbleDim.cardPad)) {
                        Text("Device name", style = PebbleType.caption, color = pal.muted)
                        Spacer(Modifier.height(6.dp))
                        PebbleTextField(name, { if (it.length <= 40) name = it }, "This device")
                        Spacer(Modifier.height(12.dp))
                        PebblePrimaryButton(
                            "Save name",
                            {
                                PeerZap.setSetting("deviceName", name.ifBlank { "This device" })
                                PeerZap.toast("Device name saved")
                            },
                        )
                    }
                    PebbleDivider()
                    PebbleToggleRow(
                        icon = Icons.Rounded.Visibility,
                        title = "Visible to nearby devices",
                        subtitle = "Let other phones discover this device",
                        checked = st.visible,
                        onCheckedChange = { PeerZap.setSetting("visible", it.toString()) },
                    )
                    PebbleDivider()
                    PebbleToggleRow(
                        icon = Icons.Rounded.Bluetooth,
                        title = "Bluetooth",
                        subtitle = "Find and send to nearby phones over Bluetooth, and set up a Wi-Fi link when the phones are on different networks. Off by default.",
                        checked = st.bt,
                        onCheckedChange = { on ->
                            if (on && android.os.Build.VERSION.SDK_INT >= 31) {
                                btPermissions.launch(
                                    arrayOf(
                                        android.Manifest.permission.BLUETOOTH_CONNECT,
                                        android.Manifest.permission.BLUETOOTH_SCAN,
                                    ),
                                )
                            } else {
                                PeerZap.setSetting("bt", on.toString())
                            }
                        },
                    )
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleGroup(
                    header = "Receiving",
                    footer = "Files are saved in your Downloads folder under this name.",
                ) {
                    Column(Modifier.padding(PebbleDim.cardPad)) {
                        Text("Save received files to", style = PebbleType.caption, color = pal.muted)
                        Spacer(Modifier.height(6.dp))
                        PebbleTextField(saveDir, { if (it.length <= 30) saveDir = it }, "PeerZap")
                        Spacer(Modifier.height(12.dp))
                        PebblePill("Save folder", onClick = {
                            PeerZap.setSetting("saveDir", saveDir.ifBlank { "PeerZap" })
                            PeerZap.toast("Save folder set")
                        })
                    }
                    PebbleDivider()
                    PebbleToggleRow(
                        icon = Icons.Rounded.Notifications,
                        title = "Notify for incoming files",
                        subtitle = "A notification when someone offers files",
                        checked = st.notifyIncoming,
                        onCheckedChange = { PeerZap.setSetting("notifyIncoming", it.toString()) },
                    )
                    PebbleDivider()
                    PebbleToggleRow(
                        icon = Icons.Rounded.Download,
                        title = "Notify when a transfer finishes",
                        subtitle = "A notification for completed transfers",
                        checked = st.notifyComplete,
                        onCheckedChange = { PeerZap.setSetting("notifyComplete", it.toString()) },
                    )
                    PebbleDivider()
                    PebbleToggleRow(
                        icon = Icons.Rounded.Bolt,
                        title = "Accept automatically",
                        subtitle = "Skip the Accept step for incoming requests",
                        checked = st.autoAccept,
                        onCheckedChange = { PeerZap.setSetting("autoAccept", it.toString()) },
                    )
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleGroup(header = "Appearance") {
                    Column(Modifier.padding(PebbleDim.cardPad)) {
                        Text("Theme", style = PebbleType.caption, color = pal.muted)
                        Spacer(Modifier.height(8.dp))
                        val themeIndex = when (st.theme) {
                            "dark" -> 1
                            "pitch" -> 2
                            else -> 0
                        }
                        PebbleSegmented(
                            options = listOf("Light", "Dark", "Pitch black"),
                            selected = themeIndex,
                            onSelect = {
                                PeerZap.setSetting(
                                    "theme",
                                    when (it) {
                                        1 -> "dark"
                                        2 -> "pitch"
                                        else -> "light"
                                    },
                                )
                            },
                        )
                        Spacer(Modifier.height(16.dp))
                        Text("Accent", style = PebbleType.caption, color = pal.muted)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ACCENT_CHOICES.forEach { (key, _) ->
                                PebblePill(
                                    text = key.replaceFirstChar { it.uppercase() },
                                    selected = st.accent == key,
                                    onClick = { PeerZap.setSetting("accent", key) },
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Launcher icon", style = PebbleType.caption, color = pal.muted)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                "light" to "Light",
                                "snow" to "Snow",
                                "vivid" to "Vivid",
                                "carbon" to "Carbon",
                                "midnight" to "Midnight",
                                "black" to "Black",
                            ).forEach { (key, label) ->
                                PebblePill(label, selected = st.iconStyle == key, onClick = {
                                    PeerZap.setSetting("iconStyle", key)
                                })
                            }
                        }
                    }
                    PebbleDivider()
                    PebbleToggleRow(
                        icon = Icons.Rounded.Palette,
                        title = "Glow",
                        subtitle = "The accent glow behind the hero card",
                        checked = st.glow,
                        onCheckedChange = { PeerZap.setSetting("glow", it.toString()) },
                    )
                    PebbleDivider()
                    PebbleToggleRow(
                        icon = Icons.Rounded.ColorLens,
                        title = "Glass effect",
                        subtitle = "Frosted panel and sheets",
                        checked = st.glass,
                        onCheckedChange = { PeerZap.setSetting("glass", it.toString()) },
                    )
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleGroup(
                    header = "Quick Share",
                    footer = "PeerZap can also listen for Google Quick Share senders on this network.",
                ) {
                    PebbleToggleRow(
                        icon = Icons.Rounded.Shield,
                        title = "Quick Share compatibility",
                        subtitle = "Receive from stock Quick Share on the same Wi-Fi",
                        checked = st.qsCompat,
                        onCheckedChange = { PeerZap.setSetting("qsCompat", it.toString()) },
                    )
                    PebbleDivider()
                    PebbleToggleRow(
                        icon = Icons.Rounded.Schedule,
                        title = "Run only while open",
                        subtitle = "Strict mode: stop discovery when the app is off screen",
                        checked = st.strictMode,
                        onCheckedChange = { PeerZap.setSetting("strictMode", it.toString()) },
                    )
                }
            }
        }

        if (!PeerZap.canPopup()) {
            item {
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleGroup(header = "Background") {
                        Column(Modifier.padding(PebbleDim.cardPad)) {
                            Text("Show the panel when a file arrives", style = PebbleType.row, color = pal.ink)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Needs \"Display over other apps\". Without it the incoming notification is the only prompt.",
                                style = PebbleType.body,
                                color = pal.muted,
                            )
                            Spacer(Modifier.height(12.dp))
                            PebblePrimaryButton("Allow", { PeerZap.openOverlaySettings() })
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleGroup(header = "Diagnostics") {
                    Column(Modifier.padding(PebbleDim.cardPad)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Diagnostics log", style = PebbleType.row, color = pal.ink)
                                Text(
                                    "What discovery, transfers and Quick Share did",
                                    style = PebbleType.body,
                                    color = pal.muted,
                                )
                            }
                            PebblePill("View", onClick = { log = PeerZap.qsCompatLog() })
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PebblePill("Copy log", onClick = {
                                PeerZap.copyText(PeerZap.qsCompatLog().ifEmpty { "Nothing logged yet." })
                                PeerZap.toast("Diagnostics log copied")
                            })
                            PebblePill("Clear", onClick = {
                                PeerZap.qsCompatLogClear()
                                PeerZap.toast("Diagnostics log cleared")
                            })
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                PebbleGroup(header = "About") {
                    PebbleNavRow(
                        title = "About",
                        subtitle = "The app, the creator and the licence",
                        icon = Icons.Rounded.Info,
                        chevron = true,
                        onClick = onOpenAbout,
                    )
                    PebbleDivider(startInset = PebbleDim.cardPad)
                    PebbleNavRow(
                        title = "What's new",
                        subtitle = "Release notes for ${st.version}",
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
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (log != null) {
        ModalBottomSheet(
            onDismissRequest = { log = null },
            containerColor = pal.card,
        ) {
            Column(Modifier.padding(bottom = 24.dp)) {
                PebbleSheetHeader(
                    title = "Diagnostics log",
                    subtitle = "Newest entries at the bottom",
                    onClose = { log = null },
                )
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    Text(
                        text = log!!.ifEmpty { "Nothing logged yet." },
                        style = PebbleType.caption,
                        color = pal.muted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                            .clip(RoundedCornerShape(PebbleDim.panel))
                            .background(pal.panel)
                            .padding(12.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            PebblePrimaryButton("Copy log", {
                                PeerZap.copyText(log!!.ifEmpty { "Nothing logged yet." })
                                PeerZap.toast("Diagnostics log copied")
                            })
                        }
                        Box(Modifier.weight(1f)) {
                            PebblePill("Clear log", onClick = {
                                PeerZap.qsCompatLogClear()
                                log = ""
                            })
                        }
                    }
                }
            }
        }
    }
}

/** A pill-shaped text field, matching the search field's shape. */
@Composable
private fun PebbleTextField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    val pal = pebble
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(PebbleDim.pill))
            .background(pal.chip)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = PebbleType.row, color = pal.muted)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = PebbleType.row.copy(color = pal.ink),
            cursorBrush = SolidColor(pal.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
