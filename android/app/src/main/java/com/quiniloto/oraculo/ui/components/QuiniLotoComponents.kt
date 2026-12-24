package com.quiniloto.oraculo.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quiniloto.oraculo.R
import com.quiniloto.oraculo.core.model.BacktestPoint
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.ui.theme.GoldBright
import com.quiniloto.oraculo.ui.theme.GoldDeep
import com.quiniloto.oraculo.ui.theme.GoldLight
import com.quiniloto.oraculo.ui.theme.JetBrainsMonoFamily
import com.quiniloto.oraculo.ui.theme.LocalGamePalette
import kotlin.math.max

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalGamePalette.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, borderColor ?: palette.cardBorder),
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun LottoBall(
    numero: Int,
    size: Dp = 42.dp,
    goldStyle: Boolean = false,
    highlighted: Boolean = false,
    plusStyle: Boolean = false
) {
    val palette = LocalGamePalette.current
    val topColor = when {
        plusStyle -> Color(0xFFFFE57F)
        goldStyle -> GoldLight
        else -> palette.ballTop
    }
    val midColor = when {
        plusStyle -> Color(0xFFF59E0B)
        goldStyle -> GoldBright
        else -> if (palette.ballTop.red > palette.ballTop.blue) Color(0xFFE11D48) else Color(0xFF0EA5E9)
    }
    val botColor = when {
        plusStyle -> Color(0xFF9A3412)
        goldStyle -> GoldDeep
        else -> palette.ballBottom
    }
    val textColor = if (goldStyle || plusStyle) Color(0xFF1A1200) else Color.White
    val borderCol = when {
        highlighted -> GoldLight
        plusStyle -> GoldLight.copy(alpha = 0.9f)
        goldStyle -> GoldLight.copy(alpha = 0.72f)
        else -> Color.White.copy(alpha = 0.35f)
    }
    val label = if (plusStyle) "+$numero" else numero.toString().padStart(2, '0')
    val fontSize = when {
        size >= 46.dp -> 17.sp
        size >= 38.dp -> 15.sp
        else -> 12.sp
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(topColor, midColor, botColor),
                    center = Offset(size.value * 0.65f, size.value * 0.55f),
                    radius = size.value * 2.0f
                )
            )
            .border(if (highlighted) 2.dp else 1.2.dp, borderCol, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize,
            color = textColor
        )
    }
}

/**
 * Logo oficial/emblemático en PNG transparente sin recuadro ni círculo blanco.
 */
@Composable
fun GameWordmarkLogo(
    juego: JuegoLotto,
    height: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val resId = if (juego == JuegoLotto.QUINI6) R.drawable.quini6_logo else R.drawable.loto_logo
    Image(
        painter = painterResource(resId),
        contentDescription = juego.label,
        contentScale = ContentScale.Fit,
        modifier = modifier.height(height)
    )
}

@Composable
fun GameSwitcherRow(
    activeJuego: JuegoLotto,
    onSelect: (JuegoLotto) -> Unit
) {
    val palette = LocalGamePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.cardBg)
            .border(1.dp, palette.cardBorder, RoundedCornerShape(18.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        JuegoLotto.entries.forEach { game ->
            val selected = game == activeJuego
            val selBg = if (game == JuegoLotto.QUINI6) Color(0xFF3E0A18) else Color(0xFF102047)
            val selBorder = if (game == JuegoLotto.QUINI6) Color(0xFFFB415B) else GoldBright
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (selected) selBg else Color.Transparent)
                    .border(
                        width = if (selected) 1.3.dp else 0.dp,
                        color = if (selected) selBorder else Color.Transparent,
                        shape = RoundedCornerShape(13.dp)
                    )
                    .clickable { onSelect(game) }
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                GameWordmarkLogo(juego = game, height = 30.dp)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (game == JuegoLotto.QUINI6) "00–45 · Mié / Dom" else "00–45 · Mié / Sáb",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.sp,
                    color = if (selected) GoldLight else palette.subtleText.copy(alpha = 0.65f)
                )
            }
        }
    }
}

@Composable
fun CumulativeBacktestChart(
    points: List<BacktestPoint>,
    theoryMean: Double,
    modifier: Modifier = Modifier
) {
    val palette = LocalGamePalette.current
    if (points.size < 2) return

    val maxVal = max(1.6, (points.maxOf { it.promedioAcumOraculo } * 1.15))
    val minVal = 0.0

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(170.dp)
            .padding(top = 8.dp, bottom = 4.dp)
    ) {
        val w = size.width
        val h = size.height
        fun mapY(v: Double): Float = h - (((v - minVal) / (maxVal - minVal)).toFloat().coerceIn(0f, 1f) * h)
        fun mapX(i: Int): Float = (i.toFloat() / (points.size - 1).coerceAtLeast(1)) * w

        listOf(0.5, 1.0, 1.5).forEach { grid ->
            if (grid <= maxVal) {
                drawLine(
                    color = Color.White.copy(alpha = 0.09f),
                    start = Offset(0f, mapY(grid)),
                    end = Offset(w, mapY(grid)),
                    strokeWidth = 1f
                )
            }
        }

        val ty = mapY(theoryMean)
        drawLine(
            color = GoldBright,
            start = Offset(0f, ty),
            end = Offset(w, ty),
            strokeWidth = 2.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
        )

        val path = Path()
        points.forEachIndexed { idx, pt ->
            val x = mapX(idx)
            val y = mapY(pt.promedioAcumOraculo)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = palette.accent,
            style = Stroke(width = 4f, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun HitDistributionChart(
    observada: IntArray,
    teoricaPct: DoubleArray,
    totalEval: Int,
    modifier: Modifier = Modifier
) {
    val palette = LocalGamePalette.current
    if (totalEval <= 0) return

    val obsPct = DoubleArray(7) { i -> (observada[i].toDouble() / totalEval) * 100.0 }
    val maxPct = max(45.0, max(obsPct.maxOrNull() ?: 40.0, teoricaPct.maxOrNull() ?: 40.0) * 1.12)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(145.dp)
        ) {
            val groupW = size.width / 7f
            val barW = groupW * 0.30f
            for (k in 0..6) {
                val baseX = k * groupW + groupW * 0.16f
                val obsH = ((obsPct[k] / maxPct) * size.height).toFloat().coerceAtLeast(if (observada[k] > 0) 4f else 1f)
                val theoH = ((teoricaPct[k] / maxPct) * size.height).toFloat().coerceAtLeast(1f)

                drawRect(
                    color = palette.accent,
                    topLeft = Offset(baseX, size.height - obsH),
                    size = Size(barW, obsH)
                )
                drawRect(
                    color = GoldBright.copy(alpha = 0.85f),
                    topLeft = Offset(baseX + barW + 4f, size.height - theoH),
                    size = Size(barW, theoH)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            for (k in 0..6) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = "$k ac.",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = palette.subtleText
                    )
                }
            }
        }
    }
}
