package com.hosungna.guitartuner

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Sleek dark studio palette:
 *  #111718 background, #1A2224 card surfaces, #A6F0A8 mint-green needle/CTA/lock-in accent,
 *  #E6ECEB crisp text, warm spruce/rosewood accents for the acoustic guitar art.
 */
data class Palette(
    val bg: Color,
    val card: Color,
    val cardDeep: Color,
    val mint: Color,
    val mintDim: Color,
    val onMint: Color,
    val text: Color,
    val muted: Color,
    val border: Color,
    val amber: Color,
    val sky: Color,
    val danger: Color,
    val spruceHi: Color,
    val spruceLo: Color,
    val rosewood: Color,
    val rosewoodDark: Color,
    val cream: Color,
)

val TunerPalette = Palette(
    bg = Color(0xFF111718),
    card = Color(0xFF1A2224),
    cardDeep = Color(0xFF0E1415),
    mint = Color(0xFFA6F0A8),
    mintDim = Color(0x33A6F0A8),
    onMint = Color(0xFF0B1A0D),
    text = Color(0xFFE6ECEB),
    muted = Color(0xFF8C9C99),
    border = Color(0xFF2A383A),
    amber = Color(0xFFF2B35C),
    sky = Color(0xFF7CC8FF),
    danger = Color(0xFFFF6B6B),
    spruceHi = Color(0xFFE2B26F),
    spruceLo = Color(0xFFB6783E),
    rosewood = Color(0xFF5A3A2A),
    rosewoodDark = Color(0xFF35231B),
    cream = Color(0xFFEADFC8),
)

val LocalPalette = staticCompositionLocalOf { TunerPalette }

@Composable
fun GuitarTunerTheme(content: @Composable () -> Unit) {
    val p = TunerPalette
    val scheme = darkColorScheme(
        primary = p.mint, onPrimary = p.onMint,
        secondary = p.mint, onSecondary = p.onMint,
        background = p.bg, onBackground = p.text,
        surface = p.card, onSurface = p.text,
        surfaceVariant = p.cardDeep, onSurfaceVariant = p.muted,
        outline = p.border, error = p.danger,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
