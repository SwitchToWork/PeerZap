package com.peerzap.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.peerzap.BuildConfig
import com.peerzap.core.Changelog
import com.peerzap.core.ChangelogRelease
import com.peerzap.core.ChangelogSection
import com.peerzap.ui.theme.CookieTile
import com.peerzap.ui.theme.PebbleBadge
import com.peerzap.ui.theme.PebbleCard
import com.peerzap.ui.theme.PebbleDim
import com.peerzap.ui.theme.PebblePill
import com.peerzap.ui.theme.PebblePrimaryButton
import com.peerzap.ui.theme.PebbleRoundButton
import com.peerzap.ui.theme.PebbleType
import com.peerzap.ui.theme.pebble

/**
 * What changed, newest first.
 *
 * Built like PebbleTube's: one statement at the top with the mark in a cookie tile, then a card per
 * release, then one large button at the foot. The build in the user's hand is always first and
 * always present — its notes ship inside the app, so the page works with no connection.
 */
@Composable
fun WhatsNewScreen(onDone: () -> Unit) {
    val pal = pebble
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(setOf(BuildConfig.VERSION_NAME)) }

    val all = remember { Changelog.load(context) }
    val notes = remember {
        all.firstOrNull { it.version == BuildConfig.VERSION_NAME }
            ?: ChangelogRelease(
                version = BuildConfig.VERSION_NAME,
                date = "",
                preRelease = false,
                sections = listOf(
                    ChangelogSection("This build", listOf("No notes were bundled with this build.")),
                ),
            )
    }
    val older = remember { all.filter { it.version != BuildConfig.VERSION_NAME } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PebbleDim.gutter,
                end = PebbleDim.gutter,
                top = 12.dp,
                bottom = 130.dp,
            ),
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PebbleRoundButton(
                            icon = Icons.Rounded.ArrowBackIosNew,
                            description = "Close",
                            onClick = onDone,
                            iconSize = 16.dp,
                        )
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    // A soft glow behind the mark, the way PebbleTube opens its What's new page.
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .width(190.dp)
                                .height(150.dp)
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            pal.accent.copy(alpha = 0.22f),
                                            pal.accent.copy(alpha = 0f),
                                        ),
                                    ),
                                ),
                        )
                        CookieTile(
                            icon = Icons.Rounded.Refresh,
                            size = 76.dp,
                            color = pal.accent,
                            tint = pal.onAccent,
                            iconSize = 34.dp,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("What's new", style = PebbleType.title, color = pal.ink, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = PebbleType.body,
                        color = pal.muted,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Everything that changed in this build, and every build before it.",
                        style = PebbleType.caption,
                        color = pal.muted,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                }
            }

            item {
                val open = expanded.contains(notes.version)
                NotesCard(
                    notes = notes,
                    expanded = open,
                    onToggle = {
                        expanded = if (open) expanded - notes.version else expanded + notes.version
                    },
                )
            }

            older.forEach { release ->
                item {
                    val open = expanded.contains(release.version)
                    Spacer(Modifier.height(12.dp))
                    NotesCard(
                        notes = release,
                        expanded = open,
                        onToggle = {
                            expanded = if (open) expanded - release.version else expanded + release.version
                        },
                    )
                }
            }
        }

        // The footer has a floor: a fade into the page, then a solid band under the button.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, pal.bg, pal.bg)))
                .padding(horizontal = PebbleDim.gutter)
                .padding(top = 24.dp, bottom = 16.dp),
        ) {
            PebblePrimaryButton(
                text = "Got it",
                icon = Icons.Rounded.Check,
                onClick = onDone,
            )
        }
    }
}

/** This build's notes, from the changelog file that shipped with it. */
@Composable
private fun NotesCard(
    notes: ChangelogRelease,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val pal = pebble
    val sections = if (expanded) notes.sections else notes.sections.take(2)
    val hidden = notes.sections.size > sections.size

    PebbleCard {
        Column(
            Modifier
                .animateContentSize()
                .padding(horizontal = PebbleDim.cardPad, vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(notes.version, style = PebbleType.row, color = pal.ink, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                PebbleBadge("Installed")
                Spacer(Modifier.weight(1f))
                if (notes.date.isNotEmpty()) {
                    Text(notes.date, style = PebbleType.caption, color = pal.muted)
                }
            }
            sections.forEach { section ->
                Spacer(Modifier.height(10.dp))
                if (section.title.isNotEmpty()) {
                    Text(section.title, style = PebbleType.label, color = pal.accentDeep)
                    Spacer(Modifier.height(4.dp))
                }
                section.items.forEach { item ->
                    Text(
                        "· $item",
                        style = PebbleType.body,
                        color = pal.ink,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
            if (hidden || expanded) {
                Spacer(Modifier.height(10.dp))
                PebblePill(
                    text = if (expanded) "Show less" else "Show all ${notes.changeCount} changes",
                    onClick = onToggle,
                    icon = if (expanded) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                )
            }
        }
    }
}
