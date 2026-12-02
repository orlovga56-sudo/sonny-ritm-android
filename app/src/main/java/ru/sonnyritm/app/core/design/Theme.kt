package ru.sonnyritm.app.core.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val DeepNavy = Color(0xFF070B1A)
val NightBlue = Color(0xFF0E1530)
val CardNavy = Color(0xFF141C38)
val CardNavyLight = Color(0xFF1B2548)
val Violet = Color(0xFFA78BFA)
val VioletSoft = Color(0xFFC4B5FD)
val Sky = Color(0xFF7DD3FC)
val Orange = Color(0xFFFDBA74)
val OrangeDeep = Color(0xFFF59E7B)
val TextPrimary = Color(0xFFF3F2FF)
val TextSecondary = Color(0xFFAAB2D0)
val Success = Color(0xFF86EFAC)
val Danger = Color(0xFFFCA5A5)

private val SleepColors = darkColorScheme(
    primary = Violet,
    onPrimary = DeepNavy,
    primaryContainer = Color(0xFF3B2D68),
    onPrimaryContainer = VioletSoft,
    secondary = Sky,
    onSecondary = DeepNavy,
    secondaryContainer = Color(0xFF173A4A),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Orange,
    onTertiary = DeepNavy,
    background = DeepNavy,
    onBackground = TextPrimary,
    surface = CardNavy,
    onSurface = TextPrimary,
    surfaceVariant = CardNavyLight,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF333D63),
    error = Danger,
    onError = DeepNavy,
)

@Composable
fun SleepRhythmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) SleepColors else SleepColors,
        typography = SleepTypography,
        content = content,
    )
}
