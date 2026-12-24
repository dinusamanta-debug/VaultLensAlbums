package com.vaultlens.albums.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.vaultlens.albums.data.model.ThemeMode

val AccentTeal = Color(0xFF2DD4BF)
val AccentTealDark = Color(0xFF0D9488)
val TrashAmber = Color(0xFFF59E0B)
val TrashAmberBg = Color(0x33F59E0B)
val HiddenViolet = Color(0xFFA78BFA)
val HiddenVioletBg = Color(0x33A78BFA)
val NoMediaCyan = Color(0xFF38BDF8)
val NoMediaCyanBg = Color(0x3338BDF8)
val DangerRed = Color(0xFFEF4444)

private val DarkColors = darkColorScheme(
    primary = AccentTeal,
    onPrimary = Color(0xFF052E2B),
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = TrashAmber,
    onSecondary = Color(0xFF2B1800),
    secondaryContainer = Color(0xFF452800),
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = HiddenViolet,
    background = Color(0xFF0B0D12),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF11151E),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF19202C),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF283244),
    error = DangerRed
)

private val LightColors = lightColorScheme(
    primary = AccentTealDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF115E59),
    secondary = Color(0xFFD97706),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFEF3C7),
    onSecondaryContainer = Color(0xFF78350F),
    tertiary = Color(0xFF7C3AED),
    background = Color(0xFFF5F7FA),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE9EEF5),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626)
)

@Composable
fun VaultLensTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        content = content
    )
}
