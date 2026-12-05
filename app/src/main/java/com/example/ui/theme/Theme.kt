package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class GlucoseSemanticColors(
    val inRange: Color,
    val inRangeContainer: Color,
    val high: Color,
    val highContainer: Color,
    val low: Color,
    val lowContainer: Color,
    val info: Color
)

val LocalGlucoseColors = staticCompositionLocalOf {
    GlucoseSemanticColors(
        inRange = GlucoseInRange,
        inRangeContainer = GlucoseInRangeSoft,
        high = GlucoseHigh,
        highContainer = GlucoseHighSoft,
        low = GlucoseLow,
        lowContainer = GlucoseLowSoft,
        info = GlucoseInfoBlue
    )
}

private val LightColorScheme = lightColorScheme(
    primary = ClinicalTeal,
    onPrimary = Color.White,
    primaryContainer = ClinicalMint,
    onPrimaryContainer = DeepTealContainer,
    secondary = GlucoseInfoBlue,
    onSecondary = Color.White,
    background = AlabasterBg,
    onBackground = InkPrimaryLight,
    surface = CrispWhiteSurface,
    onSurface = InkPrimaryLight,
    surfaceVariant = SoftSlateSurface,
    onSurfaceVariant = InkSecondaryLight,
    outline = Color(0xFFC9D6E2),
    error = GlucoseLow,
    onError = Color.White
)

private val DarkColorScheme = darkColorScheme(
    primary = ClinicalTealDark,
    onPrimary = Color(0xFF042226),
    primaryContainer = DeepTealContainer,
    onPrimaryContainer = ClinicalMint,
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF0A1B33),
    background = ObsidianBg,
    onBackground = InkPrimaryDark,
    surface = ObsidianSurface,
    onSurface = InkPrimaryDark,
    surfaceVariant = ObsidianCardElevated,
    onSurfaceVariant = InkSecondaryDark,
    outline = Color(0xFF283C4F),
    error = Color(0xFFF87171),
    onError = Color(0xFF2E0808)
)

private val LibrePulseShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LibrePulseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) {
        GlucoseSemanticColors(
            inRange = Color(0xFF34D399),
            inRangeContainer = Color(0xFF0B3B2E),
            high = Color(0xFFFBBF24),
            highContainer = Color(0xFF3D2A07),
            low = Color(0xFFF87171),
            lowContainer = Color(0xFF421417),
            info = Color(0xFF60A5FA)
        )
    } else {
        GlucoseSemanticColors(
            inRange = GlucoseInRange,
            inRangeContainer = GlucoseInRangeSoft,
            high = GlucoseHigh,
            highContainer = GlucoseHighSoft,
            low = GlucoseLow,
            lowContainer = GlucoseLowSoft,
            info = GlucoseInfoBlue
        )
    }

    CompositionLocalProvider(LocalGlucoseColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LibrePulseTypography,
            shapes = LibrePulseShapes,
            content = content
        )
    }
}
