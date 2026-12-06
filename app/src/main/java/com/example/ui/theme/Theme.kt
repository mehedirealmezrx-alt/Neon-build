package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NeonVaultDarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = ObsidianVoid,
    primaryContainer = ElevatedSlate,
    onPrimaryContainer = NeonCyan,
    secondary = NeonPurple,
    onSecondary = TextPrimary,
    secondaryContainer = ElevatedSlate,
    onSecondaryContainer = NeonPurple,
    tertiary = NeonPink,
    onTertiary = TextPrimary,
    background = ObsidianVoid,
    onBackground = TextPrimary,
    surface = CyberSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedSlate,
    onSurfaceVariant = TextSecondary,
    outline = OutlineSubtle,
    error = NeonCrimson,
    onError = TextPrimary
)

private val NeonVaultShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun NeonVaultTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NeonVaultDarkColorScheme,
        typography = NeonVaultTypography,
        shapes = NeonVaultShapes,
        content = content
    )
}
