package com.peerzap.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peerzap.R

/**
 * The app's face: OneGitSans, the face Pebble is set in.
 *
 * It is a variable font, so one file carries every weight the type scale asks for.
 */
@OptIn(ExperimentalTextApi::class)
val PebbleFontFamily: FontFamily =
    FontFamily(
        listOf(400, 500, 600, 700, 800).map { weight ->
            Font(
                resId = R.font.onegit_sans,
                weight = FontWeight(weight),
                variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
            )
        },
    )

/** Black or white, whichever reads on [background]. */
internal fun onColor(background: Color): Color =
    if (background.luminance() > 0.45f) Color(0xFF151515) else Color.White

/** The full Material scheme for a Pebble palette. */
fun PebblePal.toColorScheme(): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = soft,
        onPrimaryContainer = accentDeep,
        inversePrimary = accentDeep,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = soft,
        onSecondaryContainer = accentDeep,
        tertiary = ok,
        onTertiary = onColor(ok),
        tertiaryContainer = soft,
        onTertiaryContainer = accentDeep,
        background = bg,
        onBackground = ink,
        surface = card,
        onSurface = ink,
        surfaceVariant = panel,
        onSurfaceVariant = muted,
        surfaceTint = accent,
        inverseSurface = ink,
        inverseOnSurface = bg,
        error = danger,
        onError = onColor(danger),
        errorContainer = lerp(danger, card, if (dark) 0.76f else 0.86f),
        onErrorContainer = if (dark) lerp(danger, Color.White, 0.45f) else lerp(danger, Color.Black, 0.35f),
        outline = hair,
        outlineVariant = hair,
        scrim = Color.Black,
        surfaceBright = panel,
        surfaceDim = bg,
        surfaceContainerLowest = bg,
        surfaceContainerLow = card,
        surfaceContainer = card,
        surfaceContainerHigh = panel,
        surfaceContainerHighest = panel,
    )
}

/** Pebble's three radii, as Material's five shape slots: card 28, panel 22, tile 18, pill. */
@Composable
fun pebbleShapes(): Shapes =
    remember {
        Shapes(
            extraSmall = RoundedCornerShape(14.dp),
            small = RoundedCornerShape(18.dp),
            medium = RoundedCornerShape(22.dp),
            large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp),
        )
    }

/** Pebble's type scale, mapped onto Material's. */
@Composable
fun pebbleTypography(family: FontFamily): Typography {
    fun t(size: Int, weight: FontWeight, tracking: Float, lineHeight: Int): TextStyle =
        TextStyle(
            fontFamily = family,
            fontSize = size.sp,
            fontWeight = weight,
            letterSpacing = tracking.sp,
            lineHeight = lineHeight.sp,
        )

    return remember(family) {
        Typography(
            displayLarge = t(40, FontWeight.Bold, -1.2f, 44),
            displayMedium = t(32, FontWeight.Bold, -0.7f, 36),
            displaySmall = t(28, FontWeight.Bold, -0.6f, 32),
            headlineLarge = t(28, FontWeight.Bold, -0.6f, 32),
            headlineMedium = t(24, FontWeight.Bold, -0.4f, 28),
            headlineSmall = t(20, FontWeight.SemiBold, -0.2f, 25),
            titleLarge = t(20, FontWeight.SemiBold, -0.2f, 25),
            titleMedium = t(16, FontWeight.SemiBold, -0.1f, 20),
            titleSmall = t(15, FontWeight.SemiBold, 0.1f, 19),
            bodyLarge = t(16, FontWeight.Normal, 0f, 21),
            bodyMedium = t(14, FontWeight.Normal, 0f, 19),
            bodySmall = t(13, FontWeight.Normal, 0f, 18),
            labelLarge = t(14, FontWeight.Bold, 0f, 18),
            labelMedium = t(13, FontWeight.SemiBold, 0.2f, 17),
            labelSmall = t(11, FontWeight.SemiBold, 0.1f, 14),
        )
    }
}

/**
 * The app's theme: Pebble's palette, type and shapes, plus Material's roles so any
 * stock Material component in the tree comes out in Pebble's colours too.
 */
@Composable
fun PeerZapTheme(pal: PebblePal, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalPebblePal provides pal,
        // COUI-Kit does not guess light/dark from a custom palette — the app's own theme
        // choice is handed to it here.
        com.itos.coui.theme.LocalCouiDarkTheme provides pal.dark,
    ) {
        MaterialTheme(
            colorScheme = pal.toColorScheme(),
            typography = pebbleTypography(PebbleFontFamily),
            shapes = pebbleShapes(),
            content = content,
        )
    }
}
