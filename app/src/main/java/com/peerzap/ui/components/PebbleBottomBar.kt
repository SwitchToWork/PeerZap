package com.peerzap.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.peerzap.ui.theme.pebble

/** The four places the app has: Share, Devices, Transfers and Files. */
enum class PeerZapTab(val label: String, val icon: ImageVector) {
    Share("Share", Icons.Rounded.Send),
    Devices("Devices", Icons.Rounded.PhoneAndroid),
    Transfers("Transfers", Icons.Rounded.SwapVert),
    Files("Files", Icons.Rounded.Folder),
}

/**
 * The floating pill bar at the bottom: the open tab is a soft pill with its name, the others are
 * icons. Every target is at least 48dp tall, so the whole bar is reachable with a thumb.
 */
@Composable
fun PebbleBottomBar(
    selected: PeerZapTab,
    onSelect: (PeerZapTab) -> Unit,
) {
    // COUI's bottom capsule: the page card colour, fully round.
    Surface(
        color = com.itos.coui.layout.CouiPageDefaults.themeColors().card,
        shape = com.itos.coui.shape.CouiCapsuleShape,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PeerZapTab.entries.forEach { tab ->
                val active = tab == selected
                val tint by
                    animateColorAsState(
                        targetValue = if (active) pebble.accent else pebble.muted,
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f),
                        label = "tabTint",
                    )
                val background by
                    animateColorAsState(
                        targetValue = if (active) pebble.soft else Color.Transparent,
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f),
                        label = "tabBackground",
                    )
                val interaction = remember { MutableInteractionSource() }
                Row(
                    modifier =
                        Modifier
                            .pressScale(interaction)
                            .clip(RoundedCornerShape(50))
                            .background(background)
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                                onClick = { onSelect(tab) },
                            )
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(horizontal = if (active) 18.dp else 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = tint,
                    )
                    if (active) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = tint,
                        )
                    }
                }
            }
        }
    }
}
