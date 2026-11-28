package app.perde.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val PerdeDarkColorScheme = darkColorScheme(
    primary = PerdeColors.EmeraldPrimary,
    onPrimary = PerdeColors.ObsidianCanvas,
    primaryContainer = PerdeColors.EmeraldGlow,
    onPrimaryContainer = PerdeColors.EmeraldBright,
    secondary = PerdeColors.EmeraldBright,
    onSecondary = PerdeColors.ObsidianCanvas,
    background = PerdeColors.ObsidianCanvas,
    onBackground = PerdeColors.TextPrimary,
    surface = PerdeColors.SurfaceCard,
    onSurface = PerdeColors.TextPrimary,
    surfaceVariant = PerdeColors.SurfaceElevated,
    onSurfaceVariant = PerdeColors.TextSecondary,
    outline = PerdeColors.HairlineBorder,
    error = PerdeColors.CrimsonError,
    onError = PerdeColors.TextPrimary,
)

@Composable
fun PerdeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PerdeDarkColorScheme,
        typography = PerdeTypography,
        content = content,
    )
}
