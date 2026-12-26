package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val MetaAutoProDarkColorScheme = darkColorScheme(
    primary = NeonPurpleBright,
    onPrimary = TextPrimary,
    primaryContainer = NeonPurple,
    onPrimaryContainer = TextPrimary,
    secondary = NeonOrange,
    onSecondary = DeepSpaceBg,
    secondaryContainer = DeepSpaceSurfaceAlt,
    onSecondaryContainer = NeonOrangeBright,
    tertiary = NeonCyan,
    onTertiary = DeepSpaceBg,
    background = DeepSpaceBg,
    onBackground = TextPrimary,
    surface = DeepSpaceSurface,
    onSurface = TextPrimary,
    surfaceVariant = DeepSpaceSurfaceAlt,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorderLight,
    outlineVariant = GlassBorderSubtle,
    error = NeonCrimson,
    onError = TextPrimary,
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MyApplicationTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = MetaAutoProDarkColorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content,
    )
}
