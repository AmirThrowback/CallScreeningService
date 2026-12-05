package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = Amber500,
    onPrimary = Obsidian950,
    primaryContainer = Amber900,
    onPrimaryContainer = Amber200,
    secondary = Teal400,
    onSecondary = Obsidian950,
    secondaryContainer = Teal900,
    onSecondaryContainer = Teal100,
    tertiary = Coral400,
    onTertiary = Obsidian950,
    tertiaryContainer = Coral900,
    onTertiaryContainer = Coral100,
    background = Obsidian950,
    onBackground = Alabaster50,
    surface = Obsidian900,
    onSurface = Alabaster50,
    surfaceVariant = Obsidian800,
    onSurfaceVariant = Slate400,
    outline = Obsidian700,
    error = Coral400,
    onError = Obsidian950,
    errorContainer = Coral900,
    onErrorContainer = Coral100
)

private val LightColorScheme = lightColorScheme(
    primary = Amber600,
    onPrimary = Color.White,
    primaryContainer = Amber200,
    onPrimaryContainer = Amber900,
    secondary = Teal700,
    onSecondary = Color.White,
    secondaryContainer = Teal100,
    onSecondaryContainer = Teal900,
    tertiary = Coral700,
    onTertiary = Color.White,
    tertiaryContainer = Coral100,
    onTertiaryContainer = Coral900,
    background = Alabaster50,
    onBackground = Slate900,
    surface = Color.White,
    onSurface = Slate900,
    surfaceVariant = Alabaster100,
    onSurfaceVariant = Slate600,
    outline = Alabaster200,
    error = Coral700,
    onError = Color.White,
    errorContainer = Coral100,
    onErrorContainer = Coral900
)

val BusyShieldShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BusyShieldTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = BusyShieldTypography,
        shapes = BusyShieldShapes,
        content = content
    )
}
