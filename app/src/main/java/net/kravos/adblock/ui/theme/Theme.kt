package net.kravos.adblock.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import net.kravos.adblock.data.ThemeMode

object K {
    val Accent = Color(0xFF2EE59D)
    val Danger = Color(0xFFFF453A)
    val Warn = Color(0xFFFF9F0A)
    val Blue = Color(0xFF3D8BFF)
}

private val Dark = darkColorScheme(
    primary = K.Accent,
    onPrimary = Color(0xFF00281A),
    primaryContainer = Color(0xFF0F3D2C),
    onPrimaryContainer = Color(0xFFB7F5DA),
    secondary = Color(0xFFB9C1CC),
    secondaryContainer = Color(0xFF262B33),
    onSecondaryContainer = Color(0xFFE6E9EE),
    tertiary = K.Warn,
    background = Color(0xFF000000),
    onBackground = Color(0xFFF2F3F5),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFF2F3F5),
    surfaceVariant = Color(0xFF1C1F24),
    onSurfaceVariant = Color(0xFF9EA4AD),
    surfaceContainerLow = Color(0xFF0D0F12),
    surfaceContainer = Color(0xFF15181D),
    surfaceContainerHigh = Color(0xFF1C1F24),
    surfaceContainerHighest = Color(0xFF262A30),
    outline = Color(0xFF5A6069),
    outlineVariant = Color(0xFF23272E),
    error = K.Danger,
)

private val Light = lightColorScheme(
    primary = Color(0xFF00875A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9F4E2),
    onPrimaryContainer = Color(0xFF002114),
    secondary = Color(0xFF545C66),
    secondaryContainer = Color(0xFFE4E7EB),
    tertiary = Color(0xFFC46A00),
    background = Color(0xFFF2F2F7),
    surface = Color(0xFFF2F2F7),
    surfaceVariant = Color(0xFFE5E5EA),
    surfaceContainerLow = Color(0xFFF7F7FA),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF0F0F4),
    surfaceContainerHighest = Color(0xFFE6E6EB),
    outlineVariant = Color(0xFFE0E0E5),
)

private val Type = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.5).sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun StitTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
}
