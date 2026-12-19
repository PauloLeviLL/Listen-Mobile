package com.paulolevill.listen.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ListenDarkColorScheme = darkColorScheme(
    primary = ListenPrimary,
    onPrimary = ListenOnPrimary,

    secondary = ListenOnSurfaceVariant,
    onSecondary = ListenOnPrimary,

    tertiary = ListenPlayerCrimson,
    onTertiary = ListenOnPlayerCrimson,

    background = ListenBackground,
    onBackground = ListenOnSurface,

    surface = ListenSurface,
    onSurface = ListenOnSurface,

    surfaceVariant = ListenSurfaceContainer,
    onSurfaceVariant = ListenOnSurfaceVariant,

    outline = ListenOutline,
    outlineVariant = ListenOutlineVariant,

    error = Color(0xFFCF6679),
    onError = Color(0xFF000000)
)

@Composable
fun ListenTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ListenDarkColorScheme,
        typography = ListenTypography,
        content = content
    )
}