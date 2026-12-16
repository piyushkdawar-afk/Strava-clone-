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
    primary = BlazeOrangeBright,
    onPrimary = Color.White,
    primaryContainer = BlazeOrangeContainerDark,
    onPrimaryContainer = Color(0xFFFFD8C8),
    secondary = SummitTealDark,
    onSecondary = Color(0xFF04261E),
    secondaryContainer = SummitTealContainerDark,
    onSecondaryContainer = Color(0xFFB5F7E6),
    tertiary = PaceAmber,
    onTertiary = Color(0xFF281800),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    error = ErrorRedDark,
    onError = Color(0xFF3A0808)
)

private val LightColorScheme = lightColorScheme(
    primary = BlazeOrange,
    onPrimary = Color.White,
    primaryContainer = BlazeOrangeContainerLight,
    onPrimaryContainer = BlazeOrangeDeep,
    secondary = SummitTeal,
    onSecondary = Color.White,
    secondaryContainer = SummitTealContainerLight,
    onSecondaryContainer = Color(0xFF003B2E),
    tertiary = PaceAmber,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    error = ErrorRed,
    onError = Color.White
)

val PaceLineShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PaceLineTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = PaceLineTypography,
        shapes = PaceLineShapes,
        content = content
    )
}
