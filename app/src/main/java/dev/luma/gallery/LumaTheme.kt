package dev.luma.gallery

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat

// Shared with the launch gradient and wordmark.
internal val Emerald = Color(0xFF00653F)
internal val Mint = Color(0xFF66EBAA)
internal val PaleMint = Color(0xFFB9FFDA)
internal val Pine = Color(0xFF072921)
internal val Night = Color(0xFF031310)

private fun ColorScheme.withFixedColors() = copy(
    primaryFixed = PaleMint, primaryFixedDim = Mint,
    onPrimaryFixed = Pine, onPrimaryFixedVariant = Color(0xFF005234),
    secondaryFixed = Color(0xFFC9F3DF), secondaryFixedDim = Color(0xFF9ED6BB),
    onSecondaryFixed = Color(0xFF052D20), onSecondaryFixedVariant = Color(0xFF24533E),
    tertiaryFixed = Color(0xFFE0F9AC), tertiaryFixedDim = Color(0xFFB6DC78),
    onTertiaryFixed = Color(0xFF172800), onTertiaryFixedVariant = Color(0xFF375500)
)

internal val LumaLight = lightColorScheme(
    primary = Emerald, onPrimary = Color.White,
    primaryContainer = PaleMint, onPrimaryContainer = Color(0xFF00432A),
    inversePrimary = Mint,
    secondary = Color(0xFF28664C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3F4E3), onSecondaryContainer = Color(0xFF06492E),
    tertiary = Color(0xFF426300), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0F9AC), onTertiaryContainer = Color(0xFF253F00),
    background = Color(0xFFF3FAF6), onBackground = Color(0xFF10251C),
    surface = Color(0xFFF3FAF6), onSurface = Color(0xFF10251C),
    surfaceVariant = Color(0xFFE0EEE6), onSurfaceVariant = Color(0xFF435B50),
    surfaceBright = Color.White, surfaceDim = Color(0xFFD3E3DB),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEDF7F1),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFE8F4EC),
    surfaceContainerHighest = Color(0xFFDCECE3),
    inverseSurface = Pine, inverseOnSurface = Color(0xFFF1FFF6),
    outline = Color(0xFF667F72), outlineVariant = Color(0xFFBDD2C6)
).withFixedColors()

internal val LumaDark = darkColorScheme(
    primary = Mint, onPrimary = Color(0xFF003821),
    primaryContainer = Color(0xFF005535), onPrimaryContainer = PaleMint,
    inversePrimary = Emerald,
    secondary = Color(0xFF9ED6BB), onSecondary = Color(0xFF073824),
    secondaryContainer = Color(0xFF124633), onSecondaryContainer = Color(0xFFC6F9DF),
    tertiary = Color(0xFFB6DC78), onTertiary = Color(0xFF213600),
    tertiaryContainer = Color(0xFF324F0B), onTertiaryContainer = Color(0xFFE0F9AC),
    background = Night, onBackground = Color(0xFFE8F8F0),
    surface = Night, onSurface = Color(0xFFE8F8F0),
    surfaceVariant = Color(0xFF253F35), onSurfaceVariant = Color(0xFFB0C9BD),
    surfaceBright = Color(0xFF304D42), surfaceDim = Color(0xFF020D0A),
    surfaceContainerLowest = Color(0xFF020908), surfaceContainerLow = Color(0xFF091E18),
    surfaceContainer = Color(0xFF0F2820), surfaceContainerHigh = Color(0xFF18342B),
    surfaceContainerHighest = Color(0xFF223F34),
    inverseSurface = Color(0xFFE0F2E9), inverseOnSurface = Pine,
    outline = Color(0xFF88A799), outlineVariant = Color(0xFF365449)
).withFixedColors()

internal val ColorScheme.warning: Color
    get() = if (surface.luminance() < .5f) Color(0xFFFFCD91) else Color(0xFF814400)

internal fun lumaColors(appearance: Int, systemDark: Boolean) =
    if (appearance == 2 || appearance == 0 && systemDark) LumaDark else LumaLight

@Composable
internal fun LumaTheme(appearance: Int, launching: Boolean = false, content: @Composable () -> Unit) {
    val colors = lumaColors(appearance,isSystemInDarkTheme())
    val window = LocalActivity.current?.window
    val lightBars = !launching && colors == LumaLight
    SideEffect {
        if (window != null) WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
    MaterialTheme(colorScheme = colors,content = content)
}
