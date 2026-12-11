// app/src/main/java/com/example/ui/theme/Theme.kt
package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.example.data.AppAccent
import com.example.data.AppLanguage

private fun buildDarkColorScheme(accent: AppAccent): ColorScheme {
    val p = accentPalette(darkTheme = true, accent = accent)
    return darkColorScheme(
        primary = p.primary,
        onPrimary = p.onPrimary,
        primaryContainer = p.primaryContainer,
        onPrimaryContainer = p.onPrimaryContainer,
        secondary = DarkTextSecondary,
        onSecondary = DarkOnAccent,
        secondaryContainer = DarkSurfaceMid,
        onSecondaryContainer = DarkTextPrimary,
        tertiary = DarkRelayAccent,
        onTertiary = DarkOnAccent,
        background = DarkBg,
        onBackground = DarkTextPrimary,
        surface = DarkSurface,
        onSurface = DarkTextPrimary,
        surfaceVariant = DarkSurfaceMid,
        onSurfaceVariant = DarkTextSecondary,
        surfaceContainerLow = DarkSurfaceLow,
        surfaceContainer = DarkSurfaceMid,
        surfaceContainerHigh = DarkSurfaceHigh,
        outline = DarkBorder,
        outlineVariant = DarkBorder,
        error = DarkErrorAccent,
        onError = DarkOnAccent,
    )
}

private fun buildLightColorScheme(accent: AppAccent): ColorScheme {
    val p = accentPalette(darkTheme = false, accent = accent)
    return lightColorScheme(
        primary = p.primary,
        onPrimary = p.onPrimary,
        primaryContainer = p.primaryContainer,
        onPrimaryContainer = p.onPrimaryContainer,
        secondary = LightTextSecondary,
        onSecondary = LightOnAccent,
        secondaryContainer = LightSurfaceMid,
        onSecondaryContainer = LightTextPrimary,
        tertiary = LightRelayAccent,
        onTertiary = LightOnAccent,
        background = LightBg,
        onBackground = LightTextPrimary,
        surface = LightSurface,
        onSurface = LightTextPrimary,
        surfaceVariant = LightSurfaceMid,
        onSurfaceVariant = LightTextSecondary,
        surfaceContainerLow = LightSurfaceLow,
        surfaceContainer = LightSurfaceMid,
        surfaceContainerHigh = LightSurfaceHigh,
        outline = LightBorder,
        outlineVariant = LightBorder,
        error = LightErrorAccent,
        onError = LightOnAccent,
    )
}

@Composable
fun HopTunnelTheme(
    darkTheme: Boolean = true,
    language: AppLanguage = AppLanguage.EN,
    accent: AppAccent = AppAccent.SAGE,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) buildDarkColorScheme(accent) else buildLightColorScheme(accent)
    val typography = buildAppTypography(language)
    val layoutDirection = if (language == AppLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
        ) {
            ProvideTextStyle(value = typography.bodyLarge) {
                content()
            }
        }
    }
}
