// app/src/main/java/com/example/ui/theme/Color.kt
package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.data.AppAccent

// Charcoal Gray Spectrum (Dark Theme) - strictly bounded away from #000000 and #FFFFFF
val DarkBg = Color(0xFF2E2E2E)
val DarkSurface = Color(0xFF3A3A3A)
val DarkSurfaceLow = Color(0xFF434343)
val DarkSurfaceMid = Color(0xFF505050)
val DarkSurfaceHigh = Color(0xFF5A5A5A)
val DarkBorder = Color(0xFF6B6B6B)
val DarkTextPrimary = Color(0xFFDCDCDC)
val DarkTextSecondary = Color(0xFFA6A6A6)

// Restrained Architectural Status Accents (Dark)
val DarkOnAccent = Color(0xFF222222)
val DarkRelayAccent = Color(0xFFCBB06A)
val DarkErrorAccent = Color(0xFFD67676)

// Stone Gray Spectrum (Light Theme) - strictly bounded away from #FFFFFF and #000000
val LightBg = Color(0xFFD6D6D6)
val LightSurface = Color(0xFFDFDFDF)
val LightSurfaceLow = Color(0xFFDADADA)
val LightSurfaceMid = Color(0xFFCFCFCF)
val LightSurfaceHigh = Color(0xFFC4C4C4)
val LightBorder = Color(0xFF9E9E9E)
val LightTextPrimary = Color(0xFF282828)
val LightTextSecondary = Color(0xFF545454)

// Restrained Architectural Status Accents (Light)
val LightOnAccent = Color(0xFFE0E0E0)
val LightRelayAccent = Color(0xFF8C6A24)
val LightErrorAccent = Color(0xFFA84242)

data class AccentPalette(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
)

fun accentPalette(darkTheme: Boolean, accent: AppAccent): AccentPalette {
    return if (darkTheme) {
        when (accent) {
            AppAccent.SAGE -> AccentPalette(
                primary = Color(0xFF63B3A3),
                onPrimary = DarkOnAccent,
                primaryContainer = Color(0xFF3D524E),
                onPrimaryContainer = Color(0xFFD6E6E2),
            )
            AppAccent.NEUTRAL -> AccentPalette(
                primary = Color(0xFFB8B8B8),
                onPrimary = DarkOnAccent,
                primaryContainer = Color(0xFF525252),
                onPrimaryContainer = DarkTextPrimary,
            )
            AppAccent.SLATE -> AccentPalette(
                primary = Color(0xFF7B9EC4),
                onPrimary = DarkOnAccent,
                primaryContainer = Color(0xFF3E4A59),
                onPrimaryContainer = Color(0xFFD8E1EB),
            )
            AppAccent.AMBER -> AccentPalette(
                primary = Color(0xFFCBB06A),
                onPrimary = DarkOnAccent,
                primaryContainer = Color(0xFF544B36),
                onPrimaryContainer = Color(0xFFE5DEC8),
            )
            AppAccent.CORAL -> AccentPalette(
                primary = Color(0xFFC9837B),
                onPrimary = DarkOnAccent,
                primaryContainer = Color(0xFF543D3B),
                onPrimaryContainer = Color(0xFFE6D6D4),
            )
        }
    } else {
        when (accent) {
            AppAccent.SAGE -> AccentPalette(
                primary = Color(0xFF2F7A6D),
                onPrimary = LightOnAccent,
                primaryContainer = Color(0xFFC2D4D0),
                onPrimaryContainer = Color(0xFF243330),
            )
            AppAccent.NEUTRAL -> AccentPalette(
                primary = Color(0xFF4A4A4A),
                onPrimary = LightOnAccent,
                primaryContainer = Color(0xFFC6C6C6),
                onPrimaryContainer = LightTextPrimary,
            )
            AppAccent.SLATE -> AccentPalette(
                primary = Color(0xFF3B5F85),
                onPrimary = LightOnAccent,
                primaryContainer = Color(0xFFC3CED9),
                onPrimaryContainer = Color(0xFF242F3B),
            )
            AppAccent.AMBER -> AccentPalette(
                primary = Color(0xFF8C6A24),
                onPrimary = LightOnAccent,
                primaryContainer = Color(0xFFD6CEBE),
                onPrimaryContainer = Color(0xFF382D1B),
            )
            AppAccent.CORAL -> AccentPalette(
                primary = Color(0xFF914A43),
                onPrimary = LightOnAccent,
                primaryContainer = Color(0xFFD8C5C3),
                onPrimaryContainer = Color(0xFF3A2422),
            )
        }
    }
}

fun accentSwatchColor(darkTheme: Boolean, accent: AppAccent): Color =
    accentPalette(darkTheme = darkTheme, accent = accent).primary
