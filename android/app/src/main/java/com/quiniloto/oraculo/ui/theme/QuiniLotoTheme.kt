package com.quiniloto.oraculo.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.quiniloto.oraculo.R
import com.quiniloto.oraculo.core.model.JuegoLotto

val GoldBright = Color(0xFFF5C542)
val GoldLight = Color(0xFFFFEBA8)
val GoldDeep = Color(0xFFB8860B)
val VerifiedColor = Color(0xFF38BDF8)
val PendingAmber = Color(0xFFF59E0B)
val AlertRed = Color(0xFFF43F5E)

val SpaceGroteskFamily = FontFamily(
    Font(R.font.space_grotesk_regular, FontWeight.Normal),
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
    Font(R.font.space_grotesk_bold, FontWeight.Bold)
)

val JetBrainsMonoFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold)
)

data class GamePalette(
    val bgTop: Color,
    val bgBottom: Color,
    val cardBg: Color,
    val cardBgAlt: Color,
    val cardBorder: Color,
    val accent: Color,
    val accentDeep: Color,
    val ballTop: Color,
    val ballBottom: Color,
    val onAccent: Color,
    val subtleText: Color
)

// Quini 6: Carbon Obsidian-Bordeaux + Royal Crimson + Brushed Champagne Gold (sin verde)
val Quini6Palette = GamePalette(
    bgTop = Color(0xFF0E0609),
    bgBottom = Color(0xFF210912),
    cardBg = Color(0xD6160A0F),
    cardBgAlt = Color(0xE8241118),
    cardBorder = Color(0x669F1239),
    accent = Color(0xFFFB415B),
    accentDeep = Color(0xFF881337),
    ballTop = Color(0xFF60C6FF),
    ballBottom = Color(0xFF0B4D8C),
    onAccent = Color(0xFFFFFFFF),
    subtleText = Color(0xFFE4C9D2)
)

// Loto Plus: Midnight Obsidian-Navy + Imperial Sapphire/Steel Blue + Scarlet & Champagne Gold
val LotoPalette = GamePalette(
    bgTop = Color(0xFF060914),
    bgBottom = Color(0xFF121A36),
    cardBg = Color(0xD60B1022),
    cardBgAlt = Color(0xE8131B38),
    cardBorder = Color(0x663B6EC2),
    accent = Color(0xFF60A5FA),
    accentDeep = Color(0xFF1E3A8A),
    ballTop = Color(0xFFFF6B6B),
    ballBottom = Color(0xFF8B0E1D),
    onAccent = Color(0xFF050D1E),
    subtleText = Color(0xFFC8D5EB)
)

val LocalGamePalette = staticCompositionLocalOf { Quini6Palette }

val QuiniLotoTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 23.sp,
        lineHeight = 29.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun QuiniLotoTheme(
    juego: JuegoLotto,
    content: @Composable () -> Unit
) {
    val palette = if (juego == JuegoLotto.QUINI6) Quini6Palette else LotoPalette
    val scheme = darkColorScheme(
        primary = GoldBright,
        onPrimary = Color(0xFF1A1200),
        secondary = palette.accent,
        onSecondary = palette.onAccent,
        background = palette.bgTop,
        onBackground = Color.White,
        surface = palette.cardBg,
        onSurface = Color.White,
        surfaceVariant = palette.cardBgAlt,
        onSurfaceVariant = palette.subtleText,
        outline = palette.cardBorder
    )
    CompositionLocalProvider(LocalGamePalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = QuiniLotoTypography,
            content = content
        )
    }
}
