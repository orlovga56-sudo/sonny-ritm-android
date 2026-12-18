package ru.sonnyritm.app.core.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Neutral graphite ramp (warm-tinted, dark).
val DeepNavy = Color(0xFF111314)
val NightBlue = Color(0xFF16181A)
val CardNavy = Color(0xFF1C1F22)
val CardNavyLight = Color(0xFF24282C)

// Single warm accent ("lamp light"). Use AccentText for text on dark surfaces.
val Accent = Color(0xFFD8A46A)
val AccentSoft = Color(0xFFE6C79A)
val AccentText = Color(0xFFE2B883)
val AccentContainer = Color(0xFF3A2E22)

// Legacy names kept as aliases to reduce churn across screens.
val Violet = Accent
val VioletSoft = AccentSoft
val Sky = Color(0xFF9CA8A3)
val Orange = AccentText
val OrangeDeep = Color(0xFFC98F58)

val TextPrimary = Color(0xFFF2EFEB)
val TextSecondary = Color(0xFFB8B3AB)
val TextMuted = Color(0xFF7F7B75)
val Outline = Color(0xFF34383C)

val Success = Color(0xFF8FB79A)
val Danger = Color(0xFFD48A84)

private val SleepColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF1A1714),
    primaryContainer = AccentContainer,
    onPrimaryContainer = AccentSoft,
    secondary = AccentSoft,
    onSecondary = Color(0xFF1A1714),
    secondaryContainer = Color(0xFF2A2D30),
    onSecondaryContainer = TextPrimary,
    tertiary = AccentText,
    onTertiary = Color(0xFF1A1714),
    background = DeepNavy,
    onBackground = TextPrimary,
    surface = CardNavy,
    onSurface = TextPrimary,
    surfaceVariant = CardNavyLight,
    onSurfaceVariant = TextSecondary,
    outline = Outline,
    outlineVariant = Color(0xFF2A2E32),
    error = Danger,
)

@Composable
fun SleepRhythmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SleepColors,
        typography = SleepTypography,
        content = content,
    )
}
