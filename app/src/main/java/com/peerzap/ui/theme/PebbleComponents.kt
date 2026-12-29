/**
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.peerzap.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.mutableStateOf

/**
 * Pebble's shapes and spacing, in one place.
 *
 * Pebble draws with three radii and nothing else: a card (28), an inset panel
 * inside a card (22), and a pill (fully round). Everything else — a chip, a
 * button, a switch, a nav bar — is a pill.
 */
object PebbleDim {
    // COUI's metrics: a 16dp gutter, 16dp row padding, 10dp inside a row, 16dp between groups,
    // and the 24dp continuous corner every COUI surface uses.
    val card = 24.dp
    val panel = 24.dp
    val tile = 18.dp
    val pill = 50.dp
    val gutter = 16.dp
    val cardPad = 16.dp
    val rowGap = 10.dp
    val groupGap = 16.dp
    /** Room a floating bar takes out of the page, so nothing ends up underneath it. */
    val navClearance = 96.dp
}

/** The page: a wash from [PebblePal.bgTop] down to [PebblePal.bg], and everything else on top. */
@Composable
fun PebblePage(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // COUI's page ground: one flat surface, as ColorOS draws it.
    val colors = com.itos.coui.layout.CouiPageDefaults.themeColors()
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) { content() }
}

/** A page's head: the small line, the name, and up to two round buttons. */
@Composable
fun PebbleTopBar(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    // COUI's page head: the title in the page title colour, the eyebrow in the summary colour.
    val headColors = com.itos.coui.layout.CouiPageDefaults.themeColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = PebbleDim.gutter, end = PebbleDim.gutter, top = 12.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            PebbleRoundButton(
                icon = Icons.Rounded.ArrowBackIosNew,
                description = "Back",
                onClick = onBack,
                iconSize = 16.dp,
            )
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) {
                Text(
                    text = eyebrow,
                    style = PebbleType.eyebrow,
                    color = headColors.summary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = title,
                style = PebbleType.title,
                color = headColors.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }
}

/** The circular button every Pebble page uses: a white disc with a soft shadow. */
@Composable
fun PebbleRoundButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
) {
    // COUI's round button: primary when filled, secondary (glass) when not.
    com.itos.coui.button.Button(
        modifier = modifier.size(size),
        onClick = onClick,
        style = if (filled) com.itos.coui.button.CouiButtonStyle.Primary
        else com.itos.coui.button.CouiButtonStyle.Secondary,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
    ) {
        com.itos.coui.icon.Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** A flat slab. No shadow: the page's tint is what makes a card read as raised. */
@Composable
fun PebbleCard(
    modifier: Modifier = Modifier,
    radius: Dp = PebbleDim.card,
    color: Color = com.itos.coui.layout.CouiPageDefaults.themeColors().card,
    content: @Composable ColumnScope.() -> Unit,
) {
    // COUI's page card: the ColorOS group surface, with its 24dp continuous shape.
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = com.itos.coui.layout.CouiPageDefaults.shape,
        color = color,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) { Column(content = content) }
}

/** The group inside a card — a list of rows that belong together, on their own slightly different grey. */
@Composable
fun PebblePanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = com.itos.coui.layout.CouiPageDefaults.themeColors()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(com.itos.coui.layout.CouiPageDefaults.shape)
            .background(colors.card),
        content = content,
    )
}

/** The heading over a group. Sits outside the card, on the page, the way Pebble sets it. */
@Composable
fun PebbleSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    // COUI's group title: 32dp in from the page edge, in the summary colour.
    val colors = com.itos.coui.layout.CouiPageDefaults.themeColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 32.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = PebbleType.section,
            color = colors.summary,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** A card with a heading over it — the unit every Pebble settings page is built from. */
@Composable
fun PebbleGroup(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (header != null) PebbleSectionLabel(header)
        PebbleCard { content() }
        if (footer != null) {
            Text(
                text = footer,
                style = PebbleType.caption,
                color = pebble.muted,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
            )
        }
    }
}

@Composable
fun PebbleDivider(modifier: Modifier = Modifier, startInset: Dp = 0.dp) {
    // COUI's hairline divider.
    com.itos.coui.layout.Divider(
        modifier = modifier.padding(start = startInset),
    )
}

/**
 * A segmented control, Pebble's way: one pill track, and the chosen segment filled.
 * The fill animates between segments.
 */
@Composable
fun PebbleSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    even: Boolean = true,
) {
    // COUI's segmented control, with the sliding indicator.
    com.itos.coui.segmentbutton.SegmentedControl(
        modifier = modifier.fillMaxWidth(),
        labels = options,
        selectedIndex = selected.coerceIn(0, (options.size - 1).coerceAtLeast(0)),
        onSelected = onSelect,
    )
}

/** A chip. [selected] fills it with the accent, which is how a filter says it is in force. */
@Composable
fun PebblePill(
    text: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    // COUI's chip: a capsule that fills with the accent when it is the chosen one.
    val pal = pebble
    val colors = if (selected) {
        com.itos.coui.chip.CouiChipDefaults.colors(pal.dark).copy(
            container = pal.accent,
            content = pal.onAccent,
        )
    } else {
        com.itos.coui.chip.CouiChipDefaults.colors(pal.dark)
    }
    com.itos.coui.chip.Chip(
        modifier = modifier,
        onClick = onClick,
        colors = colors,
    ) {
        if (icon != null) {
            com.itos.coui.icon.Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pebble's switch: accent track, white thumb, no border. */
@Composable
fun PebbleSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    com.itos.coui.switch.Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
    )
}

/** The row Pebble uses everywhere: an icon, a name, a line explaining it, and a switch. */
@Composable
fun PebbleToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    // COUI's settings row: the row is the target, the switch sits at the end.
    val colors = com.itos.coui.layout.CouiPageDefaults.themeColors()
    com.itos.coui.layout.Item(
        modifier = modifier,
        icon = {
            com.itos.coui.icon.Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(22.dp),
            )
        },
        title = { Text(title, style = PebbleType.row, color = colors.title) },
        summary = subtitle?.let { s ->
            { Text(s, style = PebbleType.body, color = colors.summary) }
        },
        trailing = {
            PebbleSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        },
        enabled = enabled,
        onClick = { if (enabled) onCheckedChange(!checked) },
    )
}

/**
 * A tappable row: icon, name, optional second line, optional trailing content.
 * The workhorse of every Pebble list.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PebbleNavRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    // COUI's list row.
    val colors = com.itos.coui.layout.CouiPageDefaults.themeColors()
    com.itos.coui.layout.Item(
        modifier = modifier,
        icon = when {
            leading != null -> leading
            icon != null -> {
                {
                    com.itos.coui.icon.Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            else -> null
        },
        title = { Text(title, style = PebbleType.row, color = colors.title) },
        summary = subtitle?.let { s -> { Text(s, style = PebbleType.body, color = colors.summary) } },
        trailing = {
            if (trailing != null) trailing()
            if (chevron) {
                com.itos.coui.icon.Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.summary,
                )
            }
        },
        onClick = onClick,
    )
}

/** A number with its unit and its name — the small stat tile. */
@Composable
fun PebbleStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    valueColor: Color = pebble.ink,
) {
    PebbleCard(modifier, radius = PebbleDim.panel) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 13.dp)) {
            Text(
                text = buildAnnotatedString {
                    append(value)
                    if (unit != null) {
                        withStyle(SpanStyle(fontSize = PebbleType.unit.fontSize, fontWeight = FontWeight.SemiBold)) {
                            append(unit)
                        }
                    }
                },
                style = PebbleType.stat,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(label, style = PebbleType.statLabel, color = pebble.muted, maxLines = 1)
        }
    }
}

/** The filled button at the foot of a sheet, and anywhere a page has one thing to press. */
@Composable
fun PebblePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    // COUI's primary capsule button.
    com.itos.coui.button.Button(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        enabled = enabled,
        style = com.itos.coui.button.CouiButtonStyle.Primary,
    ) {
        if (icon != null) {
            com.itos.coui.icon.Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A search field, as a pill. */
@Composable
fun PebbleSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    onSubmit: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val pal = pebble
    // COUI's search field: the group surface, capsule shape, accent cursor.
    val searchColors = com.itos.coui.layout.CouiPageDefaults.themeColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(com.itos.coui.shape.CouiCapsuleShape)
            .background(searchColors.card)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(10.dp))
        } else {
            Icon(Icons.Rounded.Search, null, tint = pal.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, style = PebbleType.body.copy(fontSize = PebbleType.row.fontSize), color = pal.muted)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = PebbleType.row.copy(color = pal.ink),
                cursorBrush = SolidColor(pal.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(pal.hair)
                    .clickable { onClear?.invoke(); if (onClear == null) onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "Clear", tint = pal.ink, modifier = Modifier.size(15.dp))
            }
        }
    }
}

/** A small word in a rounded box: "Listening", "Completed", "Declined". */
@Composable
fun PebbleBadge(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: PebbleTone = PebbleTone.Accent,
) {
    val pal = pebble
    val (bg, fg) = when (tone) {
        PebbleTone.Accent -> pal.soft to pal.accentDeep
        PebbleTone.Ok -> pal.soft to pal.ok
        PebbleTone.Warn -> pal.warn.copy(alpha = 0.16f) to pal.warn
        PebbleTone.Danger -> pal.danger.copy(alpha = 0.14f) to pal.danger
        PebbleTone.Quiet -> pal.chip to pal.muted
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(PebbleDim.pill))
            .background(bg)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(14.dp))
        Text(text, style = PebbleType.label, color = fg, maxLines = 1)
    }
}

enum class PebbleTone { Accent, Ok, Warn, Danger, Quiet }

/** What a page says when it has nothing to show. */
@Composable
fun PebbleEmpty(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val pal = pebble
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(pal.panel),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = pal.muted, modifier = Modifier.size(24.dp)) }
            Spacer(Modifier.height(16.dp))
        }
        Text(title, style = PebbleType.row, color = pal.ink, textAlign = TextAlign.Center)
        if (message != null) {
            Spacer(Modifier.height(6.dp))
            Text(message, style = PebbleType.body, color = pal.muted, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            PebblePill(actionLabel, selected = true, onClick = onAction)
        }
    }
}

/** A placeholder bar, for the frame before a list arrives. */
@Composable
fun PebbleSkeleton(modifier: Modifier = Modifier, height: Dp = 16.dp, radius: Dp = 8.dp) {
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(pebble.panel)
            .height(height),
    )
}

/** A sheet's surface: the drag handle, the title, and the content under it. */
@Composable
fun PebbleSheetHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClose: (() -> Unit)? = null,
    handle: Boolean = true,
) {
    val pal = pebble
    Column(modifier.fillMaxWidth()) {
        if (handle) {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 12.dp)
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(pal.hair),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = PebbleDim.gutter, end = PebbleDim.gutter, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = PebbleType.sheetTitle, color = pal.ink)
                if (subtitle != null) {
                    Text(subtitle, style = PebbleType.body, color = pal.muted)
                }
            }
            if (onClose != null) {
                PebbleRoundButton(Icons.Rounded.Close, "Close", onClose, size = 38.dp, iconSize = 18.dp)
            }
        }
    }
}

/** The page's own title, for a page that scrolls under its bar. */
@Composable
fun PebblePageTitle(title: String, modifier: Modifier = Modifier, eyebrow: String? = null) {
    Column(modifier.padding(horizontal = PebbleDim.gutter)) {
        if (eyebrow != null) Text(eyebrow, style = PebbleType.eyebrow, color = pebble.muted)
        Text(title, style = PebbleType.title, color = pebble.ink)
    }
}

/** A number and a name on one line, the way a settings page states a value. */
@Composable
fun PebbleValue(text: String, modifier: Modifier = Modifier, color: Color = pebble.muted) {
    Text(text, style = PebbleType.body, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** A vertical gap that matches the card rhythm, for use between groups on a page. */
@Composable
fun PebbleGap(height: Dp = PebbleDim.groupGap) = Spacer(Modifier.height(height))

/** Ignores ripple where a Pebble row already answers with colour. */
@Composable
fun noRipple(): MutableInteractionSource = remember { MutableInteractionSource() }

/** A hairline outline, for the rare card that needs an edge. */
fun Modifier.pebbleHairline(color: Color, radius: Dp = PebbleDim.card): Modifier =
    border(1.dp, color, RoundedCornerShape(radius))

/** A style with Pebble's tracking, for a caller that only needs to adjust a size. */
@Composable
fun TextStyle.pebble(size: Int, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f): TextStyle =
    copy(fontSize = size.sp, fontWeight = weight, letterSpacing = tracking.sp, fontFamily = PebbleType.family)
