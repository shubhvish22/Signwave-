package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val SignVoiceColorScheme = darkColorScheme(
    primary = AuroraCyan,
    onPrimary = ObsidianBackdrop,
    primaryContainer = AuroraTeal,
    onPrimaryContainer = GlassTextPrimary,
    secondary = AuroraIndigo,
    onSecondary = ObsidianBackdrop,
    secondaryContainer = AuroraViolet,
    onSecondaryContainer = GlassTextPrimary,
    tertiary = AuroraMint,
    onTertiary = ObsidianBackdrop,
    background = ObsidianBackdrop,
    onBackground = GlassTextPrimary,
    surface = ObsidianBackdrop,
    onSurface = GlassTextPrimary,
    surfaceVariant = MutedSlateCore,
    onSurfaceVariant = GlassTextSecondary,
    outline = GlassCapsuleBorder
)

@Composable
fun SignVoiceTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SignVoiceColorScheme,
        typography = SignVoiceTypography,
        content = content
    )
}
