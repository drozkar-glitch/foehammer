package cz.mares.foehammer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CopperAccent = Color(0xFFD97736)
val GoldAccent = Color(0xFFF59E0B)
val SafeGreen = Color(0xFF10B981)
val WarnRed = Color(0xFFEF4444)

private val DarkColors = darkColorScheme(
    primary = GoldAccent,
    onPrimary = Color(0xFF1C1300),
    secondary = CopperAccent,
    onSecondary = Color.White,
    tertiary = SafeGreen,
    background = Color(0xFF0E131D),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF171F2E),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF222D42),
    onSurfaceVariant = Color(0xFF94A3B8)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFB45309),
    onPrimary = Color.White,
    secondary = CopperAccent,
    onSecondary = Color.White,
    tertiary = Color(0xFF059669),
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EDF5),
    onSurfaceVariant = Color(0xFF475569)
)

@Composable
fun FoeHammerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
