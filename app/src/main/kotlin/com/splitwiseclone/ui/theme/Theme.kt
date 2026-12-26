package com.splitwiseclone.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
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

@Immutable
data class SplitwiseExtendedColors(
    val owedColor: Color,
    val owedContainer: Color,
    val oweColor: Color,
    val oweContainer: Color,
    val settledColor: Color,
    val brandEmerald: Color,
    val brandTeal: Color,
    val brandCoral: Color,
    val warningColor: Color,
    val cardBorder: Color,
    val chartPalette: List<Color>,
)

private val LightExtendedColors = SplitwiseExtendedColors(
    owedColor = SplitwiseEmeraldDark,
    owedContainer = Color(0xFFD9F5EE),
    oweColor = SplitwiseCoralDark,
    oweContainer = Color(0xFFFFE4DA),
    settledColor = Color(0xFF64748B),
    brandEmerald = SplitwiseEmerald,
    brandTeal = SplitwiseTeal,
    brandCoral = SplitwiseCoral,
    warningColor = Color(0xFFB45309),
    cardBorder = Color(0xFFD5E0DC),
    chartPalette = ChartPaletteLight,
)

private val DarkExtendedColors = SplitwiseExtendedColors(
    owedColor = Color(0xFF3CD6B4),
    owedContainer = Color(0xFF0A3B31),
    oweColor = Color(0xFFFF8A63),
    oweContainer = Color(0xFF4C1F10),
    settledColor = Color(0xFF94A3B8),
    brandEmerald = SplitwiseEmerald,
    brandTeal = Color(0xFF6AD5D8),
    brandCoral = Color(0xFFFF8A63),
    warningColor = Color(0xFFFBBF24),
    cardBorder = Color(0xFF2B3532),
    chartPalette = ChartPaletteDark,
)

val LocalSplitwiseColors = staticCompositionLocalOf { LightExtendedColors }

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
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

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalSplitwiseColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SplitwiseTypography,
            shapes = SplitwiseShapes,
            content = content,
        )
    }
}
