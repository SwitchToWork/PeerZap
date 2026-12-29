package com.peerzap.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.ColumnScope

/** Pebble's dialog: a rounded card over a dim scrim, a title, a block of text, and up to two pills. */
@Composable
fun PebbleDialog(
    title: String,
    body: String,
    confirmText: String = "OK",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String? = "Cancel",
) {
    // COUI's dialog: a card with the confirm action in the accent and the dismiss under it.
    var shown by remember { mutableStateOf(true) }
    com.itos.coui.dialog.Dialog(
        visible = shown,
        onDismissRequest = {
            shown = false
            onDismiss()
        },
        title = title,
        message = body,
        confirmAction = com.itos.coui.dialog.CouiDialogAction(confirmText, {
            shown = false
            onConfirm()
        }),
        dismissAction = dismissText?.let {
            com.itos.coui.dialog.CouiDialogAction(it, {
                shown = false
                onDismiss()
            })
        },
        placement = com.itos.coui.dialog.CouiDialogPlacement.Center,
    )
}
