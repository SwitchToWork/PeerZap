package com.peerzap.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peerzap.Files
import com.peerzap.PeerZap
import com.peerzap.ui.FILE_CATEGORIES
import com.peerzap.ui.categoryLabel
import com.peerzap.ui.fileIcon
import com.peerzap.ui.fmtSize
import com.peerzap.ui.l
import com.peerzap.ui.s
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebbleEmpty
import com.peerzap.ui.theme.PebblePrimaryButton
import com.peerzap.ui.theme.PebbleRoundButton
import com.peerzap.ui.theme.PebbleSearchField
import com.peerzap.ui.theme.PebbleTopBar
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The built-in file manager: twelve categories on a grid, then a category's
 * listing, then a folder browser. Files can be opened, sent with PeerZap, or
 * handed to another app from the row's sheet.
 */
@Composable
fun FilesScreen(
    onBack: (() -> Unit)? = null,
    onQueued: () -> Unit = {},
) {
    val pal = pebble
    var category by remember { mutableStateOf<String?>(null) }
    var folderPath by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var roots by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var counts by remember { mutableStateOf<JSONObject?>(null) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var hasAccess by remember { mutableStateOf(PeerZap.hasAllFilesAccess()) }
    var sheetItem by remember { mutableStateOf<JSONObject?>(null) }
    val scope = rememberCoroutineScope()

    // The Contacts category needs READ_CONTACTS at run time; ask when it is opened.
    val contactsPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            category = "contacts"
            query = ""
        } else {
            PeerZap.toast("Contacts access was not granted")
        }
    }

    fun loadCategory(cat: String) {
        loading = true
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { Files.list(PeerZap.app, cat).let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                } }.getOrDefault(emptyList())
            }
            items = list
            loading = false
        }
    }

    fun loadFolder(path: String) {
        loading = true
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { Files.folder(PeerZap.app, path).let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                } }.getOrDefault(emptyList())
            }
            items = list
            loading = false
        }
    }

    fun loadRoots() {
        loading = true
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { Files.roots(PeerZap.app).let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                } }.getOrDefault(emptyList())
            }
            roots = list
            items = list
            loading = false
        }
    }

    fun loadCounts() {
        scope.launch {
            val c = withContext(Dispatchers.IO) {
                runCatching { Files.counts(PeerZap.app) }.getOrNull()
            }
            counts = c
        }
    }

    LaunchedEffect(Unit) {
        hasAccess = PeerZap.hasAllFilesAccess()
        loadCounts()
    }

    when {
        folderPath != null -> {
            val path = folderPath ?: ""
            LaunchedEffect(path) { loadFolder(path) }
            val shown = items.filter { it.s("name").lowercase().contains(query.lowercase()) }
            Column(Modifier.fillMaxSize()) {
                PebbleTopBar(
                    title = path.substringAfterLast('/').ifEmpty { "Storage" },
                    eyebrow = path,
                    onBack = { folderPath = path.substringBeforeLast('/', "").takeIf { it.isNotEmpty() && it != path } },
                    actions = {
                        PebbleRoundButton(Icons.Rounded.Refresh, "Refresh", onClick = { loadFolder(path) })
                    },
                )
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleSearchField(query, { query = it }, placeholder = "Search this folder")
                }
                Spacer(Modifier.height(8.dp))
                if (shown.isEmpty()) {
                    PebbleEmpty(
                        title = if (loading) "Loading…" else "Nothing here.",
                        message = if (loading) null else "This folder has no readable files.",
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(horizontal = PebbleDim.gutter, vertical = 8.dp)) {
                        items(shown) { e ->
                            FileRow(e, onTap = {
                                if (e.s("kind") == "dir") folderPath = e.s("path") else sheetItem = e
                            })
                        }
                    }
                }
            }
        }

        category != null -> {
            val cat = category ?: "files"
            LaunchedEffect(cat) {
                if (cat == "folder") loadRoots() else loadCategory(cat)
            }
            val shown = items.filter { it.s("name").lowercase().contains(query.lowercase()) }
            Column(Modifier.fillMaxSize()) {
                PebbleTopBar(
                    title = categoryLabel(cat),
                    eyebrow = if (loading) "Loading…" else "${shown.size} item(s)",
                    onBack = { category = null; query = "" },
                    actions = {
                        PebbleRoundButton(Icons.Rounded.Refresh, "Refresh", onClick = {
                            if (cat == "folder") loadRoots() else loadCategory(cat)
                        })
                    },
                )
                Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                    PebbleSearchField(query, { query = it }, placeholder = "Search ${categoryLabel(cat).lowercase()}")
                }
                Spacer(Modifier.height(8.dp))
                if (shown.isEmpty()) {
                    PebbleEmpty(
                        title = if (loading) "Loading…" else "Nothing here.",
                        message = if (loading) null else "No files in this category.",
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(horizontal = PebbleDim.gutter, vertical = 8.dp)) {
                        items(shown) { e ->
                            FileRow(e, onTap = {
                                when {
                                    e.s("kind") == "dir" -> {
                                        category = null
                                        folderPath = e.s("path")
                                    }
                                    e.s("kind") == "app" -> sheetItem = e
                                    e.s("kind") == "contact" -> sheetItem = e
                                    else -> sheetItem = e
                                }
                            })
                        }
                    }
                }
            }
        }

        else -> {
            // The overview: twelve category tiles with live counts.
            Column(Modifier.fillMaxSize()) {
                PebbleTopBar(
                    title = "Files",
                    eyebrow = "Everything on this device",
                    onBack = onBack,
                    actions = {
                        PebbleRoundButton(Icons.Rounded.Refresh, "Refresh", onClick = { loadCounts() })
                    },
                )
                if (!hasAccess) {
                    AccessCard()
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(horizontal = PebbleDim.gutter, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(FILE_CATEGORIES) { c ->
                        val count = when (c.id) {
                            "folder" -> null
                            "apps" -> null
                            "contacts" -> null
                            else -> counts?.optInt(c.id, 0)
                        }
                        CategoryTile(c.label, c.icon, count) {
                            if (c.id == "contacts" && !PeerZap.hasContactsAccess()) {
                                contactsPermission.launch(android.Manifest.permission.READ_CONTACTS)
                            } else {
                                category = c.id
                                query = ""
                            }
                        }
                    }
                }
            }
        }
    }

    if (sheetItem != null) {
        FileActionSheet(
            e = sheetItem!!,
            onDismiss = { sheetItem = null },
            onQueued = onQueued,
        )
    }
}

@Composable
private fun AccessCard() {
    val pal = pebble
    PebbleCard(Modifier.padding(horizontal = PebbleDim.gutter, vertical = 6.dp)) {
        Column(Modifier.padding(PebbleDim.cardPad)) {
            Text("Allow access to all files", style = PebbleType.row, color = pal.ink)
            Spacer(Modifier.height(4.dp))
            Text(
                "PeerZap reads the file list on this device to show it here. Nothing leaves the phone unless you send it.",
                style = PebbleType.body,
                color = pal.muted,
            )
            Spacer(Modifier.height(12.dp))
            PebblePrimaryButton("Open the grant screen", { PeerZap.requestAllFilesAccess() })
        }
    }
}

@Composable
private fun CategoryTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, count: Int?, onClick: () -> Unit) {
    val pal = pebble
    Column(
        Modifier
            .clip(RoundedCornerShape(PebbleDim.panel))
            .background(pal.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        Icon(icon, null, tint = pal.accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(10.dp))
        Text(label, style = PebbleType.row, color = pal.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                count == null -> "Browse"
                else -> "$count"
            },
            style = PebbleType.caption,
            color = pal.muted,
        )
    }
}

@Composable
private fun FileRow(e: JSONObject, onTap: () -> Unit) {
    val pal = pebble
    val kind = e.s("kind")
    val name = e.s("name")
    val sub = when (kind) {
        "dir", "root" -> "Folder"
        "app" -> "App" + (if (e.s("version").isNotEmpty()) " · ${e.s("version")}" else "")
        "contact" -> e.s("number")
        else -> (if (e.l("size") > 0) fmtSize(e.l("size")) else "Unknown size")
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            fileIcon(name, e.s("mime"), kind),
            null,
            tint = pal.muted,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = PebbleType.row, color = pal.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = PebbleType.caption, color = pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What you can do with one file: open it, send it with PeerZap, or share it elsewhere. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FileActionSheet(
    e: JSONObject,
    onDismiss: () -> Unit,
    onQueued: () -> Unit,
) {
    val pal = pebble
    val kind = e.s("kind")
    val name = e.s("name")
    val ref = e.s("uri").ifEmpty { e.s("path") }
    val mime = e.s("mime")
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = pal.card,
    ) {
        Column(Modifier.padding(bottom = 24.dp)) {
            com.peerzap.ui.theme.PebbleSheetHeader(
                title = name,
                subtitle = when (kind) {
                    "app" -> "App · ${e.s("package")}"
                    "contact" -> e.s("number")
                    else -> if (e.l("size") > 0) fmtSize(e.l("size")) else "File"
                },
                onClose = onDismiss,
            )
            Column(Modifier.padding(horizontal = PebbleDim.gutter)) {
                when (kind) {
                    "app" -> {
                        SheetAction("Open app") {
                            PeerZap.openApp(e.s("package"))
                            onDismiss()
                        }
                        SheetAction("Send APK with PeerZap") {
                            PeerZap.shareAppApk(e.s("package"))
                            onDismiss()
                        }
                        SheetAction("App info") {
                            PeerZap.appInfo(e.s("package"))
                            onDismiss()
                        }
                    }
                    "contact" -> {
                        SheetAction("Call") {
                            PeerZap.dialNumber(e.s("number"))
                            onDismiss()
                        }
                        SheetAction("Copy number") {
                            PeerZap.copyText(e.s("number"))
                            PeerZap.toast("Number copied")
                            onDismiss()
                        }
                    }
                    else -> {
                        SheetAction("Open") {
                            PeerZap.openRef(ref)
                            onDismiss()
                        }
                        SheetAction("Send with PeerZap") {
                            PeerZap.sendRef(ref, mime, name)
                            PeerZap.toast("Ready to send · ${name}")
                            onDismiss()
                            onQueued()
                        }
                        SheetAction("Share with another app") {
                            PeerZap.shareRef(ref, mime, name)
                            onDismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetAction(text: String, onClick: () -> Unit) {
    val pal = pebble
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = PebbleType.row, color = pal.ink)
    }
}
