package com.splitwiseclone.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/** Colours Material has no slot for. */
@Immutable
data class SplitwiseExtendedColors(
    val owedColor: Color,
    val owedContainer: Color,
    val oweColor: Color,
    val oweContainer: Color,
    val settledColor: Color,
    /** The button for paying what is owed. */
    val settleContainer: Color,
    val onSettleContainer: Color,
    val warningColor: Color,
    val hairline: Color,
    /** Second series in a two-series chart; the first uses the brand green. */
    val chartSecondary: Color,
)

private val LightExtendedColors = SplitwiseExtendedColors(
    owedColor = LightOwed,
    owedContainer = LightOwedFill,
    oweColor = LightOwe,
    oweContainer = LightOweFill,
    settledColor = LightInkMuted,
    settleContainer = LightSettle,
    onSettleContainer = Color.White,
    warningColor = LightWarning,
    hairline = LightHairline,
    chartSecondary = LightInkFaint,
)

private val DarkExtendedColors = SplitwiseExtendedColors(
    owedColor = DarkOwed,
    owedContainer = DarkOwedFill,
    oweColor = DarkOwe,
    oweContainer = DarkOweFill,
    settledColor = DarkInkMuted,
    settleContainer = DarkSettle,
    onSettleContainer = DarkOnSettle,
    warningColor = DarkWarning,
    hairline = DarkHairline,
    chartSecondary = DarkInkFaint,
)

val LocalSplitwiseColors = staticCompositionLocalOf { LightExtendedColors }

private val LightColorScheme: ColorScheme = lightColorScheme(
    primary = LightOwed,
    onPrimary = Color.White,
    primaryContainer = LightFillStrong,
    onPrimaryContainer = LightInk,
    secondary = LightInkMuted,
    onSecondary = Color.White,
    secondaryContainer = LightFill,
    onSecondaryContainer = LightInk,
    tertiary = LightOwed,
    onTertiary = Color.White,
    tertiaryContainer = LightOwedFill,
    onTertiaryContainer = LightOwed,
    background = LightCanvas,
    onBackground = LightInk,
    surface = LightCanvas,
    onSurface = LightInk,
    surfaceVariant = LightFill,
    onSurfaceVariant = LightInkMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = LightCard,
    surfaceContainerLow = LightCard,
    surfaceContainer = LightCard,
    surfaceContainerHigh = LightCard,
    surfaceContainerHighest = LightFill,
    outline = LightInkFaint,
    outlineVariant = LightHairline,
    error = LightError,
    onError = Color.White,
    errorContainer = Color(0xFFFBE4E2),
    onErrorContainer = Color(0xFF7A1812),
)

private val DarkColorScheme: ColorScheme = darkColorScheme(
    primary = DarkOwed,
    onPrimary = DarkCanvas,
    primaryContainer = DarkFillStrong,
    onPrimaryContainer = DarkInk,
    secondary = DarkInkMuted,
    onSecondary = DarkCanvas,
    secondaryContainer = DarkFill,
    onSecondaryContainer = DarkInk,
    tertiary = DarkOwed,
    onTertiary = DarkCanvas,
    tertiaryContainer = DarkOwedFill,
    onTertiaryContainer = DarkOwed,
    background = DarkCanvas,
    onBackground = DarkInk,
    surface = DarkCanvas,
    onSurface = DarkInk,
    surfaceVariant = DarkFill,
    onSurfaceVariant = DarkInkMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = DarkCard,
    surfaceContainerLow = DarkCard,
    surfaceContainer = DarkCard,
    surfaceContainerHigh = DarkCard,
    surfaceContainerHighest = DarkFill,
    outline = DarkInkFaint,
    outlineVariant = DarkHairline,
    error = DarkError,
    onError = Color(0xFF5B0F0A),
    errorContainer = Color(0xFF4A1B17),
    onErrorContainer = Color(0xFFFFDAD6),
)

object SplitwiseTheme {
    val colors: SplitwiseExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSplitwiseColors.current
}

@Composable
fun SplitwiseCloneTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalSplitwiseColors provides if (darkTheme) DarkExtendedColors else LightExtendedColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = SplitwiseTypography,
            shapes = SplitwiseShapes,
            content = content,
        )
    }
}
