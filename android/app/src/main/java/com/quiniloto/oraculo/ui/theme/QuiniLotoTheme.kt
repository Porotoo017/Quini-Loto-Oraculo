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

val GoldBright = Color(0xFFEAB308)
val GoldLight = Color(0xFFFEF08A)
val GoldDeep = Color(0xFFCA8A04)
val VerifiedGreen = Color(0xFF22C55E)
val PendingAmber = Color(0xFFF59E0B)
val AlertRed = Color(0xFFEF4444)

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

val Quini6Palette = GamePalette(
    bgTop = Color(0xFF04130D),
    bgBottom = Color(0xFF082016),
    cardBg = Color(0xD90A1713),
    cardBgAlt = Color(0xE610241D),
    cardBorder = Color(0x552E6D55),
    accent = Color(0xFF10B981),
    accentDeep = Color(0xFF065F46),
    ballTop = Color(0xFF17D493),
    ballBottom = Color(0xFF054E37),
    onAccent = Color(0xFF031710),
    subtleText = Color(0xFFBBD6C9)
)

val LotoPalette = GamePalette(
    bgTop = Color(0xFF040A18),
    bgBottom = Color(0xFF0A1B38),
    cardBg = Color(0xD9081326),
    cardBgAlt = Color(0xE60F2242),
    cardBorder = Color(0x553878C2),
    accent = Color(0xFF38BDF8),
    accentDeep = Color(0xFF0C4A6E),
    ballTop = Color(0xFF56CCF2),
    ballBottom = Color(0xFF0C3B78),
    onAccent = Color(0xFF041321),
    subtleText = Color(0xFFBCD4EE)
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
        onPrimary = Color(0xFF1A1400),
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
