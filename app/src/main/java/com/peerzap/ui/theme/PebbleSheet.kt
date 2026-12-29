package com.peerzap.ui.theme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableStateOf

/** Pebble's motion, in one place: the same springs Uplixa's panel uses. */
object NavigationMotion {
    /** A sheet arriving: critically damped, settling low. */
    val Sheet: FiniteAnimationSpec<Float> =
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow)

    /** A control changing state: a switch filling, a chip choosing, a segment moving. */
    val Control: FiniteAnimationSpec<Float> =
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    /** A value moving towards its target (progress, counters): smooth and unhurried. */
    val Value: FiniteAnimationSpec<Float> =
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow)
}

/**
 * The app's panel: a card that rises from the foot of the screen, drags down to dismiss, and
 * carries a handle so it is obvious it can — the same sheet Uplixa's panel uses.
 *
 * Hand-rolled rather than Material's `ModalBottomSheet`, because that one owns its own window and
 * its own scrim alpha, and neither can be made to match a page drawn from a palette.
 */
@Composable
fun PebbleSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    // COUI's bottom sheet: ColorOS's material, drag handle, drag-down to dismiss, back to close.
    val visible = remember { mutableStateOf(true) }
    com.itos.coui.sheet.BottomSheet(
        modifier = modifier,
        visible = visible,
        onDismissRequest = { onDismiss() },
        showDragHandle = true,
        scrollableContent = false,
    ) {
        content()
    }
}

/** How far the panel has to travel, as a share of its own height, before letting go dismisses it. */
private const val DISMISS_FRACTION = 0.22f

/** A panel's name, and the line under it that says what the panel is for. */
@Composable
fun PebbleSheetTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp)) {
        Text(title, style = PebbleType.sheetTitle, color = pebble.ink)
        if (subtitle != null) {
            Text(subtitle, style = PebbleType.body, color = pebble.muted)
        }
    }
}

/** A hairline between rows inside a panel, inset to the panel's own padding. */
@Composable
fun SheetDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(pebble.hair),
    )
}
