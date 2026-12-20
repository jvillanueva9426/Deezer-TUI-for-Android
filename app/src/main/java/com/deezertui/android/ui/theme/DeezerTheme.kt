package com.deezertui.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.deezertui.android.core.ThemeId

data class DeezerPalette(
    val themeId: ThemeId,
    val primary: Color,
    val secondary: Color,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val text: Color = Color(235, 235, 238),
    val textDim: Color = Color(148, 148, 158),
    val progressBg: Color = Color(48, 48, 54),
    val heart: Color = Color(255, 75, 100),
    val success: Color = Color(0, 204, 102),
    val warning: Color = Color(240, 200, 0),
    val cyan: Color = Color(0, 210, 255),
    val error: Color = Color(255, 82, 82),
) {
    val flowChipText: Color
        get() = when (themeId) {
            ThemeId.EMERALD, ThemeId.AMBER, ThemeId.DARK_ORANGE, ThemeId.DARK_YELLOW ->
                Color(24, 24, 24)
            else -> Color.White
        }

    val highlightText: Color
        get() = when (themeId) {
            ThemeId.EMERALD, ThemeId.AMBER, ThemeId.DARK_YELLOW -> Color(20, 20, 20)
            else -> Color.White
        }
}

val LocalDeezerPalette = staticCompositionLocalOf {
    paletteFor(ThemeId.DARK_PURPLE)
}

fun paletteFor(themeId: ThemeId): DeezerPalette = DeezerPalette(
    themeId = themeId,
    primary = themeId.primary,
    secondary = themeId.secondary,
    background = themeId.background,
    surface = themeId.surface,
    surfaceElevated = Color(
        red = (themeId.surface.red + 0.045f).coerceAtMost(1f),
        green = (themeId.surface.green + 0.045f).coerceAtMost(1f),
        blue = (themeId.surface.blue + 0.045f).coerceAtMost(1f),
        alpha = 1f,
    ),
    border = themeId.border,
)

@Composable
fun DeezerAndroidTheme(
    themeId: ThemeId,
    content: @Composable () -> Unit,
) {
    val palette = paletteFor(themeId)
    val colorScheme = darkColorScheme(
        primary = palette.primary,
        onPrimary = palette.highlightText,
        primaryContainer = palette.primary.copy(alpha = 0.22f),
        onPrimaryContainer = palette.text,
        secondary = palette.secondary,
        onSecondary = palette.flowChipText,
        secondaryContainer = palette.secondary.copy(alpha = 0.22f),
        onSecondaryContainer = palette.text,
        background = palette.background,
        onBackground = palette.text,
        surface = palette.surface,
        onSurface = palette.text,
        surfaceVariant = palette.surfaceElevated,
        onSurfaceVariant = palette.textDim,
        outline = palette.border,
        error = palette.error,
        onError = Color.White,
    )

    CompositionLocalProvider(LocalDeezerPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
