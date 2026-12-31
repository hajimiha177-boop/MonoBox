package com.monobox.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class MonoPalette(
    val bg: Color,
    val surface: Color,
    val card: Color,
    val border: Color,
    val borderStrong: Color,
    val ink: Color,
    val inkMuted: Color,
    val invertedBg: Color,
    val invertedInk: Color,
    val trackBg: Color,
)

val MonoDarkPalette = MonoPalette(
    bg = Color(0xFF000000),
    surface = Color(0xFF0D0D0D),
    card = Color(0xFF141414),
    border = Color(0xFF2B2B2B),
    borderStrong = Color(0xFFFFFFFF),
    ink = Color(0xFFFFFFFF),
    inkMuted = Color(0xFF999999),
    invertedBg = Color(0xFFFFFFFF),
    invertedInk = Color(0xFF000000),
    trackBg = Color(0xFF262626),
)

val MonoLightPalette = MonoPalette(
    bg = Color(0xFFFFFFFF),
    surface = Color(0xFFF5F5F5),
    card = Color(0xFFF0F0F0),
    border = Color(0xFFD0D0D0),
    borderStrong = Color(0xFF000000),
    ink = Color(0xFF000000),
    inkMuted = Color(0xFF555555),
    invertedBg = Color(0xFF000000),
    invertedInk = Color(0xFFFFFFFF),
    trackBg = Color(0xFFE0E0E0),
)

val LocalMonoPalette = staticCompositionLocalOf { MonoDarkPalette }

@Composable
fun MonoBoxTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) MonoDarkPalette else MonoLightPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = Color.White,
            onPrimary = Color.Black,
            background = Color.Black,
            onBackground = Color.White,
            surface = Color(0xFF0D0D0D),
            onSurface = Color.White,
            outline = Color(0xFF333333),
        )
    } else {
        lightColorScheme(
            primary = Color.Black,
            onPrimary = Color.White,
            background = Color.White,
            onBackground = Color.Black,
            surface = Color(0xFFF5F5F5),
            onSurface = Color.Black,
            outline = Color(0xFFCCCCCC),
        )
    }
    CompositionLocalProvider(LocalMonoPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
