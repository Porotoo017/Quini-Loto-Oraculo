package com.quiniloto.oraculo.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import com.quiniloto.oraculo.core.model.WheelSuite
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quiniloto.oraculo.R
import com.quiniloto.oraculo.core.analytics.BacktestEngine
import com.quiniloto.oraculo.core.model.ConcursoResumen
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.JugadaSugerida
import com.quiniloto.oraculo.core.model.MetodoScoring
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.NumeroScore
import com.quiniloto.oraculo.core.model.fechaHoyAr
import com.quiniloto.oraculo.core.model.formatArs
import com.quiniloto.oraculo.core.model.formatFechaAr
import com.quiniloto.oraculo.core.model.formatPozoCorto
import com.quiniloto.oraculo.ui.MainUiState
import com.quiniloto.oraculo.ui.QuiniLotoViewModel
import com.quiniloto.oraculo.ui.components.CumulativeBacktestChart
import com.quiniloto.oraculo.ui.components.GameWordmarkLogo
import com.quiniloto.oraculo.ui.components.GameSwitcherRow
import com.quiniloto.oraculo.ui.components.GlassCard
import com.quiniloto.oraculo.ui.components.HitDistributionChart
import com.quiniloto.oraculo.ui.components.LottoBall
import com.quiniloto.oraculo.ui.theme.AlertRed
import com.quiniloto.oraculo.ui.theme.GoldBright
import com.quiniloto.oraculo.ui.theme.GoldLight
import com.quiniloto.oraculo.ui.theme.JetBrainsMonoFamily
import com.quiniloto.oraculo.ui.theme.LocalGamePalette
import com.quiniloto.oraculo.ui.theme.QuiniLotoTheme
import com.quiniloto.oraculo.ui.theme.SpaceGroteskFamily
import com.quiniloto.oraculo.ui.theme.VerifiedColor
import kotlin.math.roundToInt

private enum class AppTab(val label: String, val icon: ImageVector, val showInBar: Boolean = true) {
    INICIO("Inicio", Icons.Default.AutoAwesome),
    ULTIMOS("Últimos", Icons.Default.History),
    ORACULO("Oráculo", Icons.Default.Explore),
    JUGADAS("Jugadas", Icons.Default.ConfirmationNumber),
    BACKTEST("Backtest", Icons.Default.BarChart),
    METODO("Método", Icons.Default.MenuBook, showInBar = false)
}

@Composable
fun QuiniLotoRootScreen(vm: QuiniLotoViewModel) {
    val state by vm.uiState.collectAsState()
    var activeTab by remember { mutableStateOf(AppTab.INICIO) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.toast) {
        val msg = state.toast
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            vm.clearToast()
        }
    }

    QuiniLotoTheme(juego = state.activeJuego) {
        val palette = LocalGamePalette.current
        Box(modifier = Modifier.fillMaxSize()) {
            // Fondo dinámico con mascota temática (Quini 6 / Loto Plus)
            Crossfade(targetState = state.activeJuego, label = "bg_fade") { juego ->
                val bgRes = if (juego == JuegoLotto.QUINI6) R.drawable.quini6_bg else R.drawable.loto_bg
                Image(
                    painter = painterResource(bgRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Velo oscuro sutil para máxima legibilidad estilo Quiniela-Zero
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                palette.bgTop.copy(alpha = 0.60f),
                                palette.bgTop.copy(alpha = 0.36f),
                                palette.bgBottom.copy(alpha = 0.50f)
                            )
                        )
                    )
            )

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0),
                snackbarHost = {
                    SnackbarHost(snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = Color(0xFF1B1018),
                            contentColor = Color.White,
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                },
                topBar = {
                    TopHeaderBar(
                        state = state,
                        onSync = { vm.refreshNow() },
                        onOpenMetodo = { activeTab = AppTab.METODO },
                        activeMetodo = activeTab == AppTab.METODO
                    )
                },
                bottomBar = {
                    BottomNavBar(
                        activeTab = activeTab,
                        onSelect = { activeTab = it }
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (state.isBootstrapping && state.analisis == null) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = GoldBright)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Cargando histórico verificado...",
                                fontFamily = SpaceGroteskFamily,
                                color = Color.White,
                                fontSize = 15.sp
                            )
                        }
                    } else {
                        when (activeTab) {
                            AppTab.INICIO -> InicioTab(
                                state = state,
                                onSelectJuego = vm::selectJuego,
                                onSelectMod = vm::selectModalidad,
                                onGoOraculo = { activeTab = AppTab.ORACULO },
                                onGoBacktest = { activeTab = AppTab.BACKTEST },
                                onSavePlay = { vm.guardarJugadaSugerida(it) }
                            )
                            AppTab.ULTIMOS -> UltimosTab(
                                state = state,
                                onSync = { vm.refreshNow() },
                                onSaveManual = vm::guardarJugadaManual
                            )
                            AppTab.ORACULO -> OraculoTab(
                                state = state,
                                onSelectJuego = vm::selectJuego,
                                onSelectMod = vm::selectModalidad,
                                onSavePlay = { vm.guardarJugadaSugerida(it) },
                                onUpdateWeight = vm::updateWeight,
                                onResetWeights = vm::resetDefaultWeights,
                                onEqualWeights = vm::applyEqualWeights,
                                onGeneticWeights = vm::applyGeneticWeights,
                                onSaveWheel = vm::guardarRuedaCompleta,
                                onToggleAntiPop = vm::toggleFiltroAntiPopular
                            )
                            AppTab.JUGADAS -> JugadasTab(
                                state = state,
                                onAddManual = vm::guardarJugadaManual,
                                onDelete = vm::eliminarJugada
                            )
                            AppTab.BACKTEST -> BacktestTab(
                                state = state,
                                onSelectJuego = vm::selectJuego,
                                onSelectMod = vm::selectModalidad,
                                onSetWindow = vm::setBacktestWindow
                            )
                            AppTab.METODO -> MetodoTab(
                                state = state,
                                onSync = vm::refreshNow,
                                onToggleAuto = vm::toggleAutoUpdate,
                                onToggleEraLoto = vm::toggleSoloEraActualLoto
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopHeaderBar(
    state: MainUiState,
    onSync: () -> Unit,
    onOpenMetodo: () -> Unit,
    activeMetodo: Boolean = false
) {
    val palette = LocalGamePalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.bgTop.copy(alpha = 0.85f))
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GameWordmarkLogo(juego = state.activeJuego, height = 38.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Oráculo v2.3",
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = GoldBright
                )
                Text(
                    text = state.activeModalidad.label,
                    fontFamily = SpaceGroteskFamily,
                    fontSize = 11.sp,
                    color = palette.subtleText
                )
            }
            IconButton(onClick = onSync) {
                if (state.isSyncing) {
                    CircularProgressIndicator(
                        color = GoldBright,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = "Actualizar sorteos", tint = GoldBright)
                }
            }
            IconButton(onClick = onOpenMetodo) {
                Icon(Icons.Default.Tune, contentDescription = "Metodología y ajustes", tint = if (activeMetodo) GoldBright else Color.White.copy(alpha = 0.85f))
            }
        }
        if (state.isSyncing || state.isComputing) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.5.dp),
                color = palette.accent,
                trackColor = Color.Transparent
            )
        }
    }
}

@Composable
private fun BottomNavBar(
    activeTab: AppTab,
    onSelect: (AppTab) -> Unit
) {
    val palette = LocalGamePalette.current
    Surface(
        color = Color(0xF00B080D),
        border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            AppTab.entries.filter { it.showInBar }.forEach { tab ->
                val selected = tab == activeTab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onSelect(tab) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) GoldBright else palette.subtleText.copy(alpha = 0.72f),
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 10.sp,
                        color = if (selected) GoldBright else palette.subtleText.copy(alpha = 0.72f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModalidadChipsRow(
    juego: JuegoLotto,
    activeMod: ModalidadLotto,
    onSelectMod: (ModalidadLotto) -> Unit
) {
    val palette = LocalGamePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        juego.modalidades.forEach { mod ->
            val selected = mod == activeMod
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) GoldBright.copy(alpha = 0.22f) else palette.cardBg,
                border = BorderStroke(1.dp, if (selected) GoldBright else palette.cardBorder),
                modifier = Modifier.clickable { onSelectMod(mod) }
            ) {
                Text(
                    text = mod.label,
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp,
                    color = if (selected) GoldLight else Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
    }
}

// =========================================================================
// TAB 1: INICIO
// =========================================================================
@Composable
private fun InicioTab(
    state: MainUiState,
    onSelectJuego: (JuegoLotto) -> Unit,
    onSelectMod: (ModalidadLotto) -> Unit,
    onGoOraculo: () -> Unit,
    onGoBacktest: () -> Unit,
    onSavePlay: (JugadaSugerida) -> Unit
) {
    val palette = LocalGamePalette.current
    val an = state.analisis
    val prox = if (state.activeJuego == JuegoLotto.QUINI6) state.proximoQuini6 else state.proximoLoto

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GameSwitcherRow(activeJuego = state.activeJuego, onSelect = onSelectJuego)

        // Hero Card: Último sorteo oficial + próximo pozo
        GlassCard(borderColor = GoldBright.copy(alpha = 0.35f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    GameWordmarkLogo(juego = state.activeJuego, height = 42.dp)
                    Spacer(modifier = Modifier.height(4.dp))
                    val last = an?.ultimoSorteo
                    Text(
                        text = if (last != null) {
                            "Último: ${formatFechaAr(last.fechaIso)} · Conc. ${last.concurso}"
                        } else "Sincronizando sorteo...",
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 12.sp,
                        color = palette.subtleText
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.cardBgAlt,
                    border = BorderStroke(1.dp, GoldBright.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = state.activeModalidad.shortLabel.uppercase(),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = palette.subtleText
                        )
                        Text(
                            text = if (prox?.pozoArs != null) formatPozoCorto(prox.pozoArs) else "Oficial",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = GoldBright
                        )
                    }
                }
            }

            if (an?.ultimoSorteo != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    an.ultimoSorteo.numeros.forEach { n ->
                        LottoBall(numero = n, size = 38.dp, goldStyle = false)
                    }
                    if (state.activeJuego == JuegoLotto.LOTO && an.ultimoSorteo.numeroPlus != null) {
                        LottoBall(numero = an.ultimoSorteo.numeroPlus, size = 36.dp, plusStyle = true)
                    }
                }
            }

            if (prox != null && prox.fechaIso.length >= 10) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Próximo sorteo: ${formatFechaAr(prox.fechaIso)} (Conc. ${prox.concurso}) · Fuente doble validada",
                    fontFamily = SpaceGroteskFamily,
                    fontSize = 11.sp,
                    color = VerifiedColor
                )
            }
        }

        ModalidadChipsRow(
            juego = state.activeJuego,
            activeMod = state.activeModalidad,
            onSelectMod = onSelectMod
        )

        // Sugerencia principal del ensemble (12 métodos)
        GlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sugerencia Ensemble (12 métodos)",
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color.White
                    )
                    Text(
                        text = "Ranking estadístico · no es predicción del azar",
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 11.sp,
                        color = palette.subtleText
                    )
                }
                Text(
                    text = "Ver todo",
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = GoldBright,
                    modifier = Modifier.clickable { onGoOraculo() }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (an != null) {
                val sug = an.sugerenciaOptima
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    sug.numeros.forEach { n ->
                        LottoBall(numero = n, size = 44.dp, goldStyle = true, highlighted = true)
                    }
                }
                if (state.activeJuego == JuegoLotto.LOTO && sug.numeroPlusSugerido != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LottoBall(numero = sug.numeroPlusSugerido, size = 34.dp, plusStyle = true)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Número Plus sugerido (0–9 por frecuencia/recencia)",
                            fontFamily = SpaceGroteskFamily,
                            fontSize = 12.sp,
                            color = GoldLight
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricChip("Score medio", String.format("%.3f", sug.scoreMedio))
                    MetricChip("Agreement", "${sug.agreementMedioPct.roundToInt()}%")
                    MetricChip("No común", "${sug.indiceNoComunPct.roundToInt()}%")
                    MetricChip("B/A · Sum", "${sug.bajosAltos} · ${sug.suma}")
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = sug.justificacion,
                    fontFamily = SpaceGroteskFamily,
                    fontSize = 12.sp,
                    color = palette.subtleText
                )

                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onGoOraculo,
                        colors = ButtonDefaults.buttonColors(containerColor = GoldBright, contentColor = Color(0xFF1A1400)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Generar jugadas", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = { onSavePlay(sug) },
                        border = BorderStroke(1.dp, palette.accent),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Guardar", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold, color = palette.accent, fontSize = 13.sp)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Ejecutando los 12 métodos...", color = palette.subtleText, fontSize = 13.sp)
                }
            }
        }

        // Resumen honesto de backtest y base de datos
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassCard(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onGoBacktest() }
            ) {
                Text("Histórico cargado", fontSize = 11.sp, color = palette.subtleText)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (state.activeJuego == JuegoLotto.QUINI6) "${state.totalQuini6Draws} reg." else "${state.totalLotoDraws} reg.",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = Color.White
                )
                Text(
                    text = "${an?.totalSorteosAnalizados ?: 0} en ${state.activeModalidad.shortLabel}",
                    fontSize = 10.sp,
                    color = palette.accent
                )
            }
            GlassCard(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onGoBacktest() }
            ) {
                Text("Backtest vs Azar", fontSize = 11.sp, color = palette.subtleText)
                Spacer(modifier = Modifier.height(4.dp))
                val bt = state.backtest
                Text(
                    text = if (bt != null) String.format("%.2f / %.2f", bt.promedioAciertosOraculo, bt.promedioTeoricoAzar) else "--",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = GoldBright
                )
                Text(
                    text = if (bt != null) "p = ${String.format("%.2f", bt.pValorAproximado)} · honesto" else "Calculando...",
                    fontSize = 10.sp,
                    color = VerifiedColor
                )
            }
        }

        GlassCard(borderColor = palette.cardBorder.copy(alpha = 0.45f)) {
            Text(
                text = "Transparencia estadística: los sorteos de Quini 6 y Loto Plus son eventos de azar independiente (probabilidad de 6 aciertos en 6/46 = 1 en 9.366.819). El Oráculo no predice resultados futuros ni garantiza premios. Jugá responsablemente (+18) · LOTBA: 0800-666-6006.",
                fontFamily = SpaceGroteskFamily,
                fontSize = 11.sp,
                color = palette.subtleText.copy(alpha = 0.85f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun MetricChip(label: String, value: String) {
    val palette = LocalGamePalette.current
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.cardBgAlt)
            .border(1.dp, palette.cardBorder.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = label, fontSize = 9.sp, color = palette.subtleText)
        Text(text = value, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
    }
}

// =========================================================================
// TAB 2: ORÁCULO (Jugadas / Ranking 46 / Pesos 12)
// =========================================================================
@Composable
private fun OraculoTab(
    state: MainUiState,
    onSelectJuego: (JuegoLotto) -> Unit,
    onSelectMod: (ModalidadLotto) -> Unit,
    onSavePlay: (JugadaSugerida) -> Unit,
    onUpdateWeight: (MetodoScoring, Double) -> Unit,
    onResetWeights: () -> Unit,
    onEqualWeights: () -> Unit,
    onGeneticWeights: () -> Unit,
    onSaveWheel: (List<JugadaSugerida>) -> Unit,
    onToggleAntiPop: (Boolean) -> Unit
) {
    val palette = LocalGamePalette.current
    var subTab by remember { mutableIntStateOf(0) }
    val an = state.analisis

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GameSwitcherRow(activeJuego = state.activeJuego, onSelect = onSelectJuego)
        }
        item {
            ModalidadChipsRow(juego = state.activeJuego, activeMod = state.activeModalidad, onSelectMod = onSelectMod)
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.cardBg)
                    .border(1.dp, palette.cardBorder, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Jugadas", "Ruedas Pro", "Ranking", "Régimen").forEachIndexed { idx, lbl ->
                    val sel = subTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) GoldBright else Color.Transparent)
                            .clickable { subTab = idx }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lbl,
                            fontFamily = SpaceGroteskFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = if (sel) Color(0xFF1A1400) else palette.subtleText
                        )
                    }
                }
            }
        }

        if (an == null) {
            item {
                GlassCard {
                    Text("Calculando 12 métodos + Monte Carlo 100.000...", color = palette.subtleText)
                }
            }
        } else {
            when (subTab) {
                0 -> {
                    item {
                        GlassCard(borderColor = palette.accent.copy(alpha = 0.5f)) {
                            Text(
                                text = "Modo Francotirador · Cruces reales",
                                fontFamily = SpaceGroteskFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = GoldBright
                            )
                            if (an.resumenCruces.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = an.resumenCruces,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    color = palette.subtleText
                                )
                            }
                            if (an.nucleoCaliente.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Núcleo 4F:",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    an.nucleoCaliente.forEach { n ->
                                        LottoBall(numero = n, size = 30.dp, goldStyle = true)
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Matemática honesta (6/46): 1 boleta simple da 0 aciertos ~41% de las veces (E = 0,783). La Rueda 3×6 (18 distintos) baja el cero total a ~4%.",
                                fontSize = 11.sp,
                                color = palette.subtleText
                            )
                        }
                    }
                    item {
                        val fOpt = an.filtroOptima
                        GlassCard(borderColor = if (state.config.filtroAntiPopularActivo) VerifiedColor.copy(alpha = 0.45f) else palette.cardBorder) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Filtro Anti-Populares (EV pozo)",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = Color.White
                                    )
                                    val desc = if (fOpt != null) {
                                        "≤3 n° ≤31 (${fOpt.numsHasta31}) · 0 consec. (${fOpt.consecutivos}) · EV ×${String.format("%.2f", fOpt.evMultiplicador)}"
                                    } else {
                                        "Excluye fechas y secuencias consecutivas"
                                    }
                                    Text(
                                        text = desc,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        color = if (fOpt?.cumpleFiltroDuro == true) VerifiedColor else palette.subtleText
                                    )
                                }
                                Switch(
                                    checked = state.config.filtroAntiPopularActivo,
                                    onCheckedChange = onToggleAntiPop,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color(0xFF1A1400),
                                        checkedTrackColor = GoldBright
                                    )
                                )
                            }
                        }
                    }
                    item { PlaySuggestionCard(an.sugerenciaOptima, state.activeJuego, isHero = true, onSave = { onSavePlay(an.sugerenciaOptima) }) }
                    item { PlaySuggestionCard(an.sugerenciaSimple, state.activeJuego, isHero = false, onSave = { onSavePlay(an.sugerenciaSimple) }) }
                    if (an.rueda3Boletas.size == 3) {
                        item {
                            Rueda3BoletasCard(
                                boletas = an.rueda3Boletas,
                                juego = state.activeJuego,
                                onSaveAll = { onSaveWheel(an.rueda3Boletas) }
                            )
                        }
                    }
                    items(an.multiples) { m ->
                        PlaySuggestionCard(m, state.activeJuego, isHero = false, onSave = { onSavePlay(m) })
                    }
                    item {
                        GlassCard {
                            Text(
                                text = "Motor ejecutado en ${an.duracionMs} ms · ${an.totalSorteosAnalizados} sorteos (${formatFechaAr(an.fechaDesde)} al ${formatFechaAr(an.fechaHasta)})",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = palette.subtleText
                            )
                        }
                    }
                }
                1 -> {
                    if (an.ruedasSuite.isEmpty()) {
                        item { GlassCard { Text("Generando suite combinatoria 3×6 / 4×6 / 5×6 / Bloques t=3...", color = palette.subtleText) } }
                    } else {
                        items(an.ruedasSuite, key = { it.id }) { ws ->
                            WheelSuiteCard(ws = ws, juego = state.activeJuego, onSaveAll = { onSaveWheel(ws.boletas) })
                        }
                    }
                }
                2 -> {
                    items(an.ranking, key = { it.numero }) { item ->
                        RankingNumberRow(item)
                    }
                }
                3 -> {
                    if (an.regimenStats.isNotEmpty()) {
                        item {
                            GlassCard(borderColor = GoldBright.copy(alpha = 0.5f)) {
                                Text("Ensamble Dinámico por Régimen (ventana 50)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GoldBright)
                                Text("Zero-gating causal: pone en 0% todo motor con Log-Loss peor que el azar teórico (0,3872).", fontSize = 11.sp, color = palette.subtleText)
                                Spacer(modifier = Modifier.height(8.dp))
                                an.regimenStats.forEach { st ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(st.nombre, fontSize = 12.sp, color = Color.White, modifier = Modifier.weight(1.2f))
                                        Text(
                                            text = "LL ${String.format("%.4f", st.logLossReciente)}",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.sp,
                                            color = palette.subtleText,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (st.activo) VerifiedColor.copy(alpha = 0.18f) else AlertRed.copy(alpha = 0.18f),
                                            border = BorderStroke(1.dp, if (st.activo) VerifiedColor else AlertRed)
                                        ) {
                                            Text(
                                                text = if (st.activo) "${String.format("%.0f%%", st.pesoDinamicoPct)}" else "EN 0",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                                color = if (st.activo) VerifiedColor else AlertRed,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        GlassCard {
                            Text("Ensemble ponderado configurable", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "Ajustá el peso de cada uno de los 12 métodos. Los pesos se normalizan automáticamente a 100%.",
                                fontSize = 12.sp,
                                color = palette.subtleText
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onResetWeights, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, palette.cardBorder)) {
                                    Text("Base", fontSize = 11.sp, color = Color.White)
                                }
                                OutlinedButton(onClick = onEqualWeights, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, palette.cardBorder)) {
                                    Text("Iguales", fontSize = 11.sp, color = Color.White)
                                }
                                Button(
                                    onClick = onGeneticWeights,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = GoldBright, contentColor = Color(0xFF1A1400))
                                ) {
                                    Text("Genético", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    items(MetodoScoring.entries) { m ->
                        val normPct = ((an.pesosUsados[m] ?: m.defaultWeight) * 100.0)
                        val rawW = state.config.weights[m] ?: m.defaultWeight
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(m.nombre, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                                Text("${String.format("%.1f", normPct)}%", fontFamily = JetBrainsMonoFamily, fontSize = 13.sp, color = GoldBright)
                            }
                            Text(m.descripcion, fontSize = 11.sp, color = palette.subtleText)
                            Slider(
                                value = rawW.toFloat(),
                                onValueChange = { onUpdateWeight(m, it.toDouble()) },
                                valueRange = 0f..0.40f,
                                colors = SliderDefaults.colors(
                                    thumbColor = GoldBright,
                                    activeTrackColor = palette.accent,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaySuggestionCard(
    sug: JugadaSugerida,
    juego: JuegoLotto,
    isHero: Boolean,
    onSave: () -> Unit
) {
    val palette = LocalGamePalette.current
    GlassCard(borderColor = if (isHero) GoldBright.copy(alpha = 0.6f) else null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = sug.tipo.label,
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = if (isHero) GoldBright else Color.White
                )
                Text(
                    text = "${sug.combinaciones6} comb. · Agr. ${sug.agreementMedioPct.roundToInt()}% · No común ${sug.indiceNoComunPct.roundToInt()}% · 0 ac. ${String.format("%.1f%%", sug.probCeroPct)}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = palette.subtleText
                )
            }
            if (sug.numeros.size == 6) {
                OutlinedButton(
                    onClick = onSave,
                    border = BorderStroke(1.dp, palette.accent),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Guardar", fontSize = 11.sp, color = palette.accent, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            sug.numeros.forEach { n ->
                LottoBall(numero = n, size = if (sug.numeros.size <= 6) 40.dp else 34.dp, goldStyle = isHero)
            }
            if (juego == JuegoLotto.LOTO && sug.numeroPlusSugerido != null && sug.numeros.size == 6) {
                LottoBall(numero = sug.numeroPlusSugerido, size = 34.dp, plusStyle = true)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = sug.justificacion,
            fontSize = 11.sp,
            color = palette.subtleText
        )
    }
}

@Composable
private fun RankingNumberRow(item: NumeroScore) {
    val palette = LocalGamePalette.current
    var expanded by remember { mutableStateOf(false) }

    GlassCard(modifier = Modifier.clickable { expanded = !expanded }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LottoBall(
                numero = item.numero,
                size = 38.dp,
                goldStyle = item.agreementCount >= 6
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Score ${String.format("%.3f", item.scoreEnsemble)}",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color.White
                    )
                    Text(
                        text = "Agreement ${item.agreementCount}/12",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = if (item.agreementCount >= 6) GoldBright else palette.accent
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                LinearProgressIndicator(
                    progress = { item.scoreEnsemble.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                    color = if (item.agreementCount >= 6) GoldBright else palette.accent,
                    trackColor = Color.White.copy(alpha = 0.12f)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Familias: ${item.consensoFamilias}/4 · Estab.: ${item.estabilidadVentanasPct.roundToInt()}% · Atraso: ${item.atrasoSorteos} · z: ${String.format("%+.2f", item.zScore)}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = palette.subtleText
                )
            }
        }
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MetodoScoring.entries.forEach { m ->
                    val sv = item.scoresPorMetodo[m] ?: 0.5
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.corto, modifier = Modifier.width(64.dp), fontSize = 10.sp, color = palette.subtleText)
                        LinearProgressIndicator(
                            progress = { sv.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = palette.accent,
                            trackColor = Color.White.copy(alpha = 0.10f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(String.format("%.2f", sv), fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = Color.White)
                    }
                }
            }
        }
    }
}

// =========================================================================
// TAB 3: CONTROL DE JUGADAS
// =========================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JugadasTab(
    state: MainUiState,
    onAddManual: (JuegoLotto, ModalidadLotto, Int?, String, List<Int>, Int?, Double) -> Unit,
    onDelete: (Long) -> Unit
) {
    val palette = LocalGamePalette.current
    val res = state.resumenJugadas
    var showAddDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard(borderColor = GoldBright.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Control de Jugadas", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
                        Text("Verificación automática al descargar sorteos", fontSize = 12.sp, color = palette.subtleText)
                    }
                    Button(
                        onClick = { showAddDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldBright, contentColor = Color(0xFF1A1400)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Registrar", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricChip("Total", "${res.totalJugadas}")
                    MetricChip("Verif.", "${res.verificadas}")
                    MetricChip("Mejor", "${res.mejorAcierto}/6")
                    MetricChip("Prom.", String.format("%.2f", res.promedioAciertos))
                }
                if (res.costoTotalArs > 0.0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Módulo aislado · Costo: ${formatArs(res.costoTotalArs)} · Premios ref.: ${formatArs(res.premioTotalArs)} · ROI: ${String.format("%+.1f%%", res.roiPct)}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = if (res.roiPct >= 0) VerifiedColor else palette.subtleText
                    )
                }
            }
        }

        if (state.jugadasEvaluadas.isEmpty()) {
            item {
                GlassCard {
                    Text(
                        text = "Todavía no registraste jugadas. Guardá una sugerencia desde Inicio/Oráculo o tocá Registrar para cargar tu boleta.",
                        fontSize = 13.sp,
                        color = palette.subtleText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                    )
                }
            }
        } else {
            items(state.jugadasEvaluadas, key = { it.id }) { j ->
                GlassCard(
                    borderColor = when {
                        j.verificada && j.aciertos >= 4 -> GoldBright
                        j.verificada -> palette.accent.copy(alpha = 0.55f)
                        else -> null
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${j.juego.label} · ${j.modalidad.label}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                            Text(
                                text = "${formatFechaAr(j.fechaIso)}${if (j.concursoObjetivo != null) " · Conc. ${j.concursoObjetivo}" else ""}",
                                fontSize = 11.sp,
                                color = palette.subtleText
                            )
                        }
                        IconButton(onClick = { onDelete(j.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = AlertRed.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        j.numeros.forEach { n ->
                            val hit = n in j.numerosAcertados
                            LottoBall(numero = n, size = 36.dp, goldStyle = hit, highlighted = hit)
                        }
                        if (j.juego == JuegoLotto.LOTO && j.numeroPlus != null) {
                            LottoBall(numero = j.numeroPlus, size = 34.dp, plusStyle = true, highlighted = j.acertoPlus)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = j.estadoTexto,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            j.verificada && j.aciertos >= 4 -> GoldBright
                            j.verificada -> VerifiedColor
                            else -> palette.subtleText
                        }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddJugadaDialog(
            defaultJuego = state.activeJuego,
            defaultMod = state.activeModalidad,
            onDismiss = { showAddDialog = false },
            onSave = { j, m, conc, fecha, nums, plus, costo ->
                onAddManual(j, m, conc, fecha, nums, plus, costo)
                showAddDialog = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddJugadaDialog(
    defaultJuego: JuegoLotto,
    defaultMod: ModalidadLotto,
    onDismiss: () -> Unit,
    onSave: (JuegoLotto, ModalidadLotto, Int?, String, List<Int>, Int?, Double) -> Unit
) {
    var juego by remember { mutableStateOf(defaultJuego) }
    var mod by remember { mutableStateOf(defaultMod) }
    val picked = remember { mutableStateListOf<Int>() }
    var plusPicked by remember { mutableStateOf<Int?>(null) }
    var concText by remember { mutableStateOf("") }
    var costText by remember { mutableStateOf("") }
    var fechaText by remember { mutableStateOf(fechaHoyAr()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF140D15),
        title = { Text("Registrar Jugada", color = GoldBright, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    JuegoLotto.entries.forEach { g ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (g == juego) GoldBright.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, if (g == juego) GoldBright else Color.White.copy(alpha = 0.2f)),
                            modifier = Modifier.weight(1f).clickable {
                                juego = g
                                if (mod !in g.modalidades) mod = ModalidadLotto.TRADICIONAL
                            }
                        ) {
                            Text(g.label, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    juego.modalidades.forEach { m ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (m == mod) Color(0xFF6B1830) else Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.clickable { mod = m }
                        ) {
                            Text(m.shortLabel, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                        }
                    }
                }
                Text("Elegí 6 números (${picked.size}/6):", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (n in 0..45) {
                        val isSel = n in picked
                        Box(
                            modifier = Modifier
                                .size(31.dp)
                                .clip(CircleShape)
                                .background(if (isSel) GoldBright else Color.White.copy(alpha = 0.12f))
                                .clickable {
                                    if (isSel) picked.remove(n)
                                    else if (picked.size < 6) picked.add(n)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = n.toString().padStart(2, '0'),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSel) Color(0xFF1A1400) else Color.White
                            )
                        }
                    }
                }
                if (juego == JuegoLotto.LOTO) {
                    Text("Número Plus (opcional 0–9):", color = Color.White, fontSize = 12.sp)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (p in 0..9) {
                            val sel = plusPicked == p
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) Color(0xFFF59E0B) else Color.White.copy(alpha = 0.12f))
                                    .clickable { plusPicked = if (sel) null else p },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("+$p", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (sel) Color.Black else Color.White)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = concText,
                        onValueChange = { concText = it.filter(Char::isDigit) },
                        label = { Text("Concurso", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Costo ARS", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = picked.size == 6,
                colors = ButtonDefaults.buttonColors(containerColor = GoldBright, contentColor = Color(0xFF1A1400)),
                onClick = {
                    onSave(
                        juego,
                        mod,
                        concText.toIntOrNull(),
                        fechaText,
                        picked.toList(),
                        plusPicked,
                        costText.toDoubleOrNull() ?: 0.0
                    )
                }
            ) { Text("Guardar", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = Color.White) }
        }
    )
}

// =========================================================================
// TAB 4: BACKTEST HONESTO + VALOR ESPERADO PURO
// =========================================================================
@Composable
private fun BacktestTab(
    state: MainUiState,
    onSelectJuego: (JuegoLotto) -> Unit,
    onSelectMod: (ModalidadLotto) -> Unit,
    onSetWindow: (Int) -> Unit
) {
    val palette = LocalGamePalette.current
    val bt = state.backtest
    var btSubTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GameSwitcherRow(activeJuego = state.activeJuego, onSelect = onSelectJuego)
        ModalidadChipsRow(juego = state.activeJuego, activeMod = state.activeModalidad, onSelectMod = onSelectMod)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.cardBg)
                .border(1.dp, palette.cardBorder, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Walk-Forward", "Convergencia").forEachIndexed { idx, lbl ->
                val sel = btSubTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) GoldBright else Color.Transparent)
                        .clickable { btSubTab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = lbl,
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = if (sel) Color(0xFF1A1400) else palette.subtleText
                    )
                }
            }
        }

        if (btSubTab == 1) {
            ConvergencePanel(state = state)
            Spacer(modifier = Modifier.height(8.dp))
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(150, 500, 1000, 1500).forEach { w ->
                val sel = state.config.backtestWindow == w
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (sel) GoldBright.copy(alpha = 0.25f) else palette.cardBg,
                    border = BorderStroke(1.dp, if (sel) GoldBright else palette.cardBorder),
                    modifier = Modifier.weight(1f).clickable { onSetWindow(w) }
                ) {
                    Text(
                        text = "$w sort.",
                        textAlign = TextAlign.Center,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = if (sel) GoldLight else Color.White,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }

        if (bt == null || bt.sorteosEvaluados == 0) {
            GlassCard { Text("Ejecutando validación temporal walk-forward...", color = palette.subtleText) }
        } else {
            GlassCard(borderColor = GoldBright.copy(alpha = 0.45f)) {
                Text("Backtest Walk-Forward Honesto", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Color.White)
                Text("Entrenado solo con datos pasados · cero fuga de información", fontSize = 11.sp, color = palette.subtleText)
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricChip("Oráculo", String.format("%.3f", bt.promedioAciertosOraculo))
                    MetricChip("Azar teor.", String.format("%.3f", bt.promedioTeoricoAzar))
                    MetricChip("Dif.", String.format("%+.3f", bt.diferenciaVsAzar))
                    MetricChip("Máx.", "${bt.maxAciertos}/6")
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricChip("IC 95%", "${String.format("%.2f", bt.ci95Low)}–${String.format("%.2f", bt.ci95High)}")
                    MetricChip("0 ac.", String.format("%.1f%%", bt.ceroAciertosPct))
                    MetricChip("2+ ac.", String.format("%.1f%%", bt.hitRate2PlusPct))
                    MetricChip("3+ ac.", String.format("%.1f%%", bt.hitRate3PlusPct))
                }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (bt.pValorAproximado >= 0.05) VerifiedColor.copy(alpha = 0.14f) else GoldBright.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, if (bt.pValorAproximado >= 0.05) VerifiedColor else GoldBright)
                ) {
                    Text(
                        text = bt.conclusionHonesta,
                        fontSize = 12.sp,
                        color = Color.White,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (bt.horizontes.isNotEmpty()) {
                GlassCard(borderColor = palette.accent.copy(alpha = 0.55f)) {
                    Text("Expansión de muestra (anti-overfitting)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GoldBright)
                    Text("Evalúa si una ventaja sobrevive al crecer N (150 → 500 → 1000 → máx.)", fontSize = 10.sp, color = palette.subtleText)
                    Spacer(modifier = Modifier.height(6.dp))
                    bt.horizontes.forEach { h ->
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("N=${h.sorteosEvaluados}", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                                Text(
                                    "${String.format("%.3f", h.promedioObs)} (${String.format("%+.3f", h.diffVsAzar)}) · p=${String.format("%.2f", h.pValor)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = if (h.pValor < 0.05) GoldBright else palette.subtleText
                                )
                            }
                            Text(
                                "IC95 [${String.format("%.2f", h.ci95Low)}–${String.format("%.2f", h.ci95High)}] · LL ${String.format("%.4f", h.logLossObs)} · ${h.veredicto}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.sp,
                                color = palette.subtleText
                            )
                        }
                    }
                }
            }

            bt.monteCarloBench?.let { mc ->
                GlassCard(borderColor = if (mc.superaP95) GoldBright else palette.cardBorder) {
                    Text("Simulación Monte Carlo (${formatArs(mc.replicas.toDouble()).drop(1)} réplicas)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                    Text("Rueda 3×6: aciertos 3+ observados vs azar hipergeométrico exacto", fontSize = 10.sp, color = palette.subtleText)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricChip("3+ obs.", "${mc.aciertos3PlusObs}/${mc.totalSorteos}")
                        MetricChip("Tasa obs.", String.format("%.2f%%", mc.tasa3PlusObsPct))
                        MetricChip("Azar 3+", String.format("%.2f%%", mc.tasa3PlusAzarPct))
                        MetricChip("Percentil", "${String.format("%.1f", mc.percentilMc)}°")
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (mc.superaP95) "✓ Supera el percentil 95 (señal rara, validar en N≥1000)." else "Bajo el percentil 95: rendimiento 3+ compatible con fluctuación natural.",
                        fontSize = 11.sp,
                        color = if (mc.superaP95) VerifiedColor else palette.subtleText
                    )
                }
            }

            GlassCard {
                Text("Promedio acumulado de aciertos vs Azar teórico", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                Text("Línea de color: Oráculo · Línea dorada punteada: 0,783 (6×6/46)", fontSize = 10.sp, color = palette.subtleText)
                CumulativeBacktestChart(points = bt.curvaAcumulada, theoryMean = bt.promedioTeoricoAzar)
            }

            GlassCard {
                Text("Calibración exacta (Brier y Log-Loss)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = GoldBright)
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricChip("Brier obs.", String.format("%.4f", bt.brierObservado))
                    MetricChip("Brier teor.", String.format("%.4f", bt.brierTeorico))
                    MetricChip("LogL obs.", String.format("%.4f", bt.logLossObservado))
                    MetricChip("LogL teor.", String.format("%.4f", bt.logLossTeorico))
                }
                if (bt.comparativaMetodos.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Comparativa por familia de método (${bt.sorteosEvaluados} sort.)", fontSize = 11.sp, color = palette.subtleText)
                    Spacer(modifier = Modifier.height(4.dp))
                    bt.comparativaMetodos.forEach { st ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(st.nombre, fontSize = 12.sp, color = Color.White)
                            Text(
                                text = "${String.format("%.3f", st.promedioAciertos)} (${String.format("%+.3f", st.diferenciaVsAzar)})",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = if (st.diferenciaVsAzar >= 0) GoldBright else palette.subtleText
                            )
                        }
                    }
                }
            }

            GlassCard {
                Text("Distribución de aciertos (0–6)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                Text("Barra izquierda: observado · Barra derecha dorada: hipergeométrica exacta", fontSize = 10.sp, color = palette.subtleText)
                Spacer(modifier = Modifier.height(8.dp))
                HitDistributionChart(
                    observada = bt.distribucionObservada,
                    teoricaPct = bt.distribucionTeoricaPct,
                    totalEval = bt.sorteosEvaluados
                )
            }
        }

        // Módulo estadístico puro de Valor Esperado / Probabilidades exactas
        GlassCard {
            Text("Probabilidades exactas (Valor Esperado puro)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GoldBright)
            Text("Cero cálculos de dinero en el motor · solo combinatoria exacta", fontSize = 11.sp, color = palette.subtleText)
            Spacer(modifier = Modifier.height(8.dp))
            listOf(6, 5, 4, 3).forEach { k ->
                val p46 = BacktestEngine.hypergeomProb(46, k)
                val oneIn46 = if (p46 > 0) (1.0 / p46).toLong() else 0L
                val p42 = BacktestEngine.hypergeomProb(42, k)
                val oneIn42 = if (p42 > 0) (1.0 / p42).toLong() else 0L
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("$k aciertos:", fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    Text("6/46 → 1 en ${formatArs(oneIn46.toDouble()).drop(1)}", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = palette.accent)
                    Text("6/42 → 1 en ${formatArs(oneIn42.toDouble()).drop(1)}", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = palette.subtleText)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

// =========================================================================
// TAB 5: METODOLOGÍA & CONFIGURACIÓN
// =========================================================================
@Composable
private fun MetodoTab(
    state: MainUiState,
    onSync: () -> Unit,
    onToggleAuto: (Boolean) -> Unit,
    onToggleEraLoto: (Boolean) -> Unit
) {
    val palette = LocalGamePalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassCard(borderColor = GoldBright.copy(alpha = 0.45f)) {
            Text("Configuración & Auto-Actualización", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Color.White)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-guardado cada 6h y al abrir", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Agranda automáticamente el historial de Quini 6 y Loto Plus en este dispositivo", color = palette.subtleText, fontSize = 11.sp)
                }
                Switch(
                    checked = state.config.autoUpdateEnabled,
                    onCheckedChange = onToggleAuto,
                    colors = SwitchDefaults.colors(checkedThumbColor = GoldBright, checkedTrackColor = palette.accentDeep)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Loto Plus: solo era actual 00–45", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Evita mezclar concursos previos al cambio #3511 (22/10/2022)", color = palette.subtleText, fontSize = 11.sp)
                }
                Switch(
                    checked = state.config.soloEraActualLoto,
                    onCheckedChange = onToggleEraLoto,
                    colors = SwitchDefaults.colors(checkedThumbColor = GoldBright, checkedTrackColor = palette.accentDeep)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(state.syncMessage, fontSize = 11.sp, color = VerifiedColor)
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onSync,
                colors = ButtonDefaults.buttonColors(containerColor = GoldBright, contentColor = Color(0xFF1A1400)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Sincronizar ahora (doble fuente)", fontWeight = FontWeight.Bold)
            }
        }

        GlassCard {
            Text("Fuentes Reales Verificadas (0% sintético)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GoldBright)
            Spacer(modifier = Modifier.height(6.dp))
            Text("• Quini 6 (6.764 reg., conc. 1748–3438): observatoriodesorteos.com.ar/data/quini6.csv + respaldo gustavopaine/quini6_lab + live sorteos-ar/data/quini6/latest.json.", fontSize = 12.sp, color = palette.subtleText)
            Spacer(modifier = Modifier.height(4.dp))
            Text("• Loto Plus (2.854 reg., conc. 3142–3947): observatoriodesorteos.com.ar/data/loto.csv + live sorteos-ar/data/lotoplus/latest.json (doble fuente A+B).", fontSize = 12.sp, color = palette.subtleText)
            Spacer(modifier = Modifier.height(4.dp))
            Text("• Cambio de reglamento detectado: desde el sorteo 3511 (22/10/2022), Loto Plus cambió su pool de 00–41 a 00–45, agregó Match y Número Plus (0–9).", fontSize = 12.sp, color = Color.White)
        }

        GlassCard {
            Text("Los 12 Métodos del Motor de Scoring", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
            Spacer(modifier = Modifier.height(8.dp))
            MetodoScoring.entries.forEachIndexed { idx, m ->
                Column(modifier = Modifier.padding(vertical = 5.dp)) {
                    Text("${idx + 1}. ${m.nombre}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.accent)
                    Text(m.descripcion, fontSize = 11.sp, color = palette.subtleText)
                }
            }
        }

        GlassCard(borderColor = GoldBright.copy(alpha = 0.35f)) {
            Text("Por qué el backtest converge al azar", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = GoldBright)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "Cada extracción de Quini 6 y Loto Plus es físicamente independiente y equiprobable (1 en 9.366.819 para 6 de 46). El motor organiza, pondera y audita datos históricos reales con validación temporal estricta — no promete ganar ni predecir el azar.",
                fontSize = 12.sp,
                color = palette.subtleText
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Juego responsable (+18) · LOTBA: 0800-666-6006 · PBA: 0800-444-4000",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.78f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}


// =========================================================================
// COMPONENTE v2.2.0: RUEDA DE 3 BOLETAS DISJUNTAS (18 NÚMEROS ÚNICOS)
// =========================================================================

@Composable
private fun Rueda3BoletasCard(
    boletas: List<JugadaSugerida>,
    juego: JuegoLotto,
    onSaveAll: () -> Unit
) {
    val palette = LocalGamePalette.current
    GlassCard(borderColor = palette.accent.copy(alpha = 0.65f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Rueda 3 Boletas (18 números)",
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = GoldBright
                )
                Text(
                    text = "3 boletas disjuntas · 96% ≥1 ac. · solo 4% cero total",
                    fontSize = 11.sp,
                    color = palette.subtleText
                )
            }
            Button(
                onClick = onSaveAll,
                colors = ButtonDefaults.buttonColors(containerColor = GoldBright, contentColor = Color(0xFF1A1400)),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("Guardar 3", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        boletas.forEachIndexed { idx, b ->
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Boleta ${idx + 1} · Suma ${b.suma} · ${b.pares}P/${b.impares}I",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Consenso ${b.agreementMedioPct.roundToInt()}%",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = palette.accent
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    b.numeros.forEach { n ->
                        LottoBall(numero = n, size = 36.dp, goldStyle = idx == 0)
                    }
                    if (juego == JuegoLotto.LOTO && b.numeroPlusSugerido != null) {
                        LottoBall(numero = b.numeroPlusSugerido, size = 30.dp, plusStyle = true)
                    }
                }
            }
        }
    }
}

// =========================================================================
// TAB v2.2.0: ÚLTIMOS SORTEOS + CONTROL AUTOMÁTICO DUAL (8 TABLEROS)
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UltimosTab(
    state: MainUiState,
    onSync: () -> Unit,
    onSaveManual: (JuegoLotto, ModalidadLotto, Int?, String, List<Int>, Int?, Double) -> Unit
) {
    val palette = LocalGamePalette.current
    var q6Idx by remember { mutableIntStateOf(0) }
    var ltIdx by remember { mutableIntStateOf(0) }
    val selectedNums = remember { mutableStateListOf<Int>() }
    var selectedPlus by remember { mutableStateOf<Int?>(null) }

    val q6Conc = state.recentQuini6.getOrNull(q6Idx.coerceIn(0, (state.recentQuini6.size - 1).coerceAtLeast(0)))
    val ltConc = state.recentLoto.getOrNull(ltIdx.coerceIn(0, (state.recentLoto.size - 1).coerceAtLeast(0)))
    val pickedSet = selectedNums.toSet()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Estado de auto-guardado continuo
        GlassCard(borderColor = VerifiedColor.copy(alpha = 0.50f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Últimos Resultados & Control Dual",
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Auto-guardado activo: ${state.totalQuini6Draws} reg. Quini 6 · ${state.totalLotoDraws} reg. Loto Plus",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = VerifiedColor
                    )
                    Text(
                        text = "Actualiza automáticamente cada 6h y al abrir la app.",
                        fontSize = 10.sp,
                        color = palette.subtleText
                    )
                }
                IconButton(onClick = onSync) {
                    Icon(Icons.Default.Refresh, contentDescription = "Buscar nuevos resultados", tint = GoldBright)
                }
            }
        }

        // Control Automático Dual (verifica 1 jugada contra LAS 8 MODALIDADES a la vez)
        GlassCard(borderColor = GoldBright.copy(alpha = 0.55f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Control automático (ambas loterías)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = GoldBright
                    )
                    Text(
                        text = "Elegí tus 6 números (${selectedNums.size}/6) y mirá aciertos en vivo",
                        fontSize = 11.sp,
                        color = palette.subtleText
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val optNums = state.analisis?.sugerenciaOptima?.numeros
                    if (optNums != null && optNums.size == 6) {
                        TextButton(
                            onClick = {
                                selectedNums.clear()
                                selectedNums.addAll(optNums.sorted())
                                selectedPlus = state.analisis.sugerenciaOptima.numeroPlusSugerido
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("Óptima", fontSize = 11.sp, color = GoldBright, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (selectedNums.isNotEmpty() || selectedPlus != null) {
                        TextButton(
                            onClick = { selectedNums.clear(); selectedPlus = null },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("Limpiar", fontSize = 11.sp, color = AlertRed)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Grilla compacta 00..45
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (n in 0..45) {
                    val isSel = n in pickedSet
                    Box(
                        modifier = Modifier
                            .size(31.dp)
                            .clip(CircleShape)
                            .background(if (isSel) GoldBright else Color.White.copy(alpha = 0.08f))
                            .border(
                                width = 1.dp,
                                color = if (isSel) GoldLight else Color.White.copy(alpha = 0.16f),
                                shape = CircleShape
                            )
                            .clickable {
                                if (isSel) {
                                    selectedNums.remove(n)
                                } else if (selectedNums.size < 6) {
                                    selectedNums.add(n)
                                    selectedNums.sort()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = n.toString().padStart(2, '0'),
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = if (isSel) Color(0xFF1A1400) else Color.White.copy(alpha = 0.88f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text("N° Plus opcional (solo Loto Plus 0–9):", fontSize = 10.sp, color = palette.subtleText)
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (p in 0..9) {
                    val selP = selectedPlus == p
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selP) Color(0xFFF59E0B) else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (selP) GoldLight else Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                            .clickable { selectedPlus = if (selP) null else p },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$p",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = if (selP) Color(0xFF1A1400) else Color.White
                        )
                    }
                }
            }

            // Resumen de aciertos instantáneo en los 8 tableros
            if (selectedNums.size == 6) {
                Spacer(modifier = Modifier.height(10.dp))
                val q6Best = q6Conc?.modalidades?.values?.maxOfOrNull { s -> s.numeros.count { it in pickedSet } } ?: 0
                val ltBest = ltConc?.modalidades?.values?.maxOfOrNull { s -> s.numeros.count { it in pickedSet } } ?: 0
                val ltHitPlus = selectedPlus != null && ltConc?.numeroPlus != null && selectedPlus == ltConc.numeroPlus
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, GoldBright.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = GoldBright, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Mejor acierto — Quini 6: $q6Best/6 · Loto Plus: $ltBest/6${if (ltHitPlus) " + N° Plus ✓" else ""}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = GoldLight
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onSaveManual(
                                        JuegoLotto.QUINI6, ModalidadLotto.TRADICIONAL,
                                        q6Conc?.concurso?.plus(1), fechaHoyAr(),
                                        selectedNums.toList(), null, 0.0
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, Color(0xFFFB415B)),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                Text("Guardar Q6", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    onSaveManual(
                                        JuegoLotto.LOTO, ModalidadLotto.TRADICIONAL,
                                        ltConc?.concurso?.plus(1), fechaHoyAr(),
                                        selectedNums.toList(), selectedPlus, 0.0
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, Color(0xFF60A5FA)),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                Text("Guardar Loto", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Tarjeta completa de QUINI 6 (las 4 modalidades)
        if (q6Conc != null) {
            ConcursoCompletoCard(
                juego = JuegoLotto.QUINI6,
                resumen = q6Conc,
                opciones = state.recentQuini6,
                selectedIdx = q6Idx,
                onSelectIdx = { q6Idx = it },
                pickedNums = pickedSet,
                pickedPlus = null
            )
        }

        // Tarjeta completa de LOTO PLUS (las 4 modalidades + N° Plus)
        if (ltConc != null) {
            ConcursoCompletoCard(
                juego = JuegoLotto.LOTO,
                resumen = ltConc,
                opciones = state.recentLoto,
                selectedIdx = ltIdx,
                onSelectIdx = { ltIdx = it },
                pickedNums = pickedSet,
                pickedPlus = selectedPlus
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun ConcursoCompletoCard(
    juego: JuegoLotto,
    resumen: ConcursoResumen,
    opciones: List<ConcursoResumen>,
    selectedIdx: Int,
    onSelectIdx: (Int) -> Unit,
    pickedNums: Set<Int>,
    pickedPlus: Int?
) {
    val accentCol = if (juego == JuegoLotto.QUINI6) Color(0xFFFB415B) else Color(0xFF60A5FA)
    val cardBg = if (juego == JuegoLotto.QUINI6) Color(0xCC1E0910) else Color(0xCC0A132B)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardBg,
        border = BorderStroke(1.2.dp, accentCol.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GameWordmarkLogo(juego = juego, height = 34.dp)
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Concurso #${resumen.concurso}",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = GoldBright
                    )
                    Text(
                        text = formatFechaAr(resumen.fechaIso),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }

            // Selector rápido de últimos concursos
            if (opciones.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    opciones.forEachIndexed { idx, opt ->
                        val sel = idx == selectedIdx
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) GoldBright else Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.clickable { onSelectIdx(idx) }
                        ) {
                            Text(
                                text = "#${opt.concurso}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = if (sel) Color(0xFF1A1400) else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            // N° Plus destacado en Loto Plus
            if (juego == JuegoLotto.LOTO && resumen.numeroPlus != null) {
                val hitP = pickedPlus != null && pickedPlus == resumen.numeroPlus
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LottoBall(numero = resumen.numeroPlus, size = 32.dp, plusStyle = true, highlighted = hitP)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (hitP) "Número Plus oficial · ¡ACERTADO!" else "Número Plus oficial",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hitP) GoldLight else Color.White.copy(alpha = 0.85f)
                    )
                }
            }

            // Las 4 modalidades con resaltado dorado en aciertos
            juego.modalidades.forEach { mod ->
                val draw = resumen.modalidades[mod]
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = mod.label,
                            fontFamily = SpaceGroteskFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = Color.White
                        )
                        if (draw != null && pickedNums.isNotEmpty()) {
                            val hits = draw.numeros.count { it in pickedNums }
                            Text(
                                text = "$hits / 6 acierto${if (hits == 1) "" else "s"}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = if (hits >= 3) GoldBright else if (hits > 0) accentCol else Color.White.copy(alpha = 0.55f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    if (draw == null) {
                        Text("Sin registro para esta modalidad en este concurso.", fontSize = 11.sp, color = Color.White.copy(alpha = 0.55f))
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            draw.numeros.sorted().forEach { n ->
                                val hit = n in pickedNums
                                LottoBall(numero = n, size = 38.dp, goldStyle = hit, highlighted = hit)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// COMPONENTES v2.3.0: WHEEL SUITE + CONVERGENCIA DE PUNTERÍA
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WheelSuiteCard(
    ws: WheelSuite,
    juego: JuegoLotto,
    onSaveAll: () -> Unit
) {
    val palette = LocalGamePalette.current
    GlassCard(borderColor = if (ws.id == "d5" || ws.id == "blk4") GoldBright.copy(alpha = 0.6f) else palette.accent.copy(alpha = 0.45f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(ws.titulo, fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GoldBright)
                Text(ws.subtitulo, fontSize = 11.sp, color = palette.subtleText)
            }
            Button(
                onClick = onSaveAll,
                colors = ButtonDefaults.buttonColors(containerColor = GoldBright, contentColor = Color(0xFF1A1400)),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("Guardar ${ws.boletas.size}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricChip("≥1 ac.", String.format("%.1f%%", ws.probUnoMasPct))
            MetricChip("≥2 ac.", String.format("%.1f%%", ws.probDosMasPct))
            MetricChip("≥3 ac.", String.format("%.1f%%", ws.probTresMasPct))
            if (ws.triplesTotales > 0) {
                MetricChip("Tríos", "${ws.triplesCubiertos}/${ws.triplesTotales}")
            } else {
                MetricChip("Boletas", "${ws.boletas.size}×6")
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        val coreSet = ws.coreNumbers.toSet()
        ws.boletas.forEachIndexed { idx, b ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("#${idx + 1}", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = palette.subtleText)
                b.numeros.forEach { n ->
                    LottoBall(numero = n, size = 32.dp, goldStyle = n in coreSet)
                }
                if (juego == JuegoLotto.LOTO && b.numeroPlusSugerido != null) {
                    LottoBall(numero = b.numeroPlusSugerido, size = 26.dp, plusStyle = true)
                }
            }
        }
    }
}

@Composable
private fun ConvergencePanel(state: MainUiState) {
    val palette = LocalGamePalette.current
    var coreAnchored by remember { mutableStateOf(false) }
    val poolSize = if (state.activeJuego == JuegoLotto.LOTO && !state.config.soloEraActualLoto) 42 else 46
    val curve = remember(poolSize, coreAnchored) {
        BacktestEngine.computeConvergenceCurve(maxTickets = 7, poolSize = poolSize, coreAnchored = coreAnchored, samples = 5000)
    }

    GlassCard(borderColor = GoldBright.copy(alpha = 0.55f)) {
        Text("Curva de Convergencia (1 a 7 boletas)", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = GoldBright)
        Text("Probabilidad acumulada de ≥1, ≥2 y ≥3 aciertos en alguna boleta (6/$poolSize)", fontSize = 11.sp, color = palette.subtleText)
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to "Disjunta (sin repetir)", true to "Núcleo-1 (#1 en todas)").forEach { (isCore, lbl) ->
                val sel = coreAnchored == isCore
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (sel) GoldBright.copy(alpha = 0.25f) else palette.cardBgAlt,
                    border = BorderStroke(1.dp, if (sel) GoldBright else palette.cardBorder),
                    modifier = Modifier.weight(1f).clickable { coreAnchored = isCore }
                ) {
                    Text(
                        text = lbl,
                        textAlign = TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (sel) GoldLight else Color.White,
                        modifier = Modifier.padding(vertical = 7.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Canvas(modifier = Modifier.fillMaxWidth().height(170.dp)) {
            val w = size.width
            val h = size.height
            val padL = 16f
            val padR = 16f
            val padT = 14f
            val padB = 20f
            val uw = w - padL - padR
            val uh = h - padT - padB
            val n = curve.size.coerceAtLeast(2)

            // Grid lines (25%, 50%, 75%, 100%)
            listOf(0.25f, 0.5f, 0.75f, 1.0f).forEach { frac ->
                val y = padT + uh * (1f - frac)
                drawLine(Color.White.copy(alpha = 0.10f), Offset(padL, y), Offset(w - padR, y), strokeWidth = 1f)
            }

            fun plotLine(values: List<Double>, color: Color) {
                val path = Path()
                values.forEachIndexed { i, pct ->
                    val x = padL + (i.toFloat() / (n - 1)) * uw
                    val y = padT + uh * (1f - (pct / 100.0).toFloat().coerceIn(0f, 1f))
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    drawCircle(color, radius = 5f, center = Offset(x, y))
                }
                drawPath(path, color = color, style = Stroke(width = 3.5f))
            }

            plotLine(curve.map { it.probUnoMasPct }, VerifiedColor)
            plotLine(curve.map { it.probDosMasPct }, GoldBright)
            plotLine(curve.map { it.probTresMasPct }, palette.accent)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Text("● ≥1 ac.", fontSize = 10.sp, color = VerifiedColor, fontWeight = FontWeight.Bold)
            Text("● ≥2 ac.", fontSize = 10.sp, color = GoldBright, fontWeight = FontWeight.Bold)
            Text("● ≥3 ac.", fontSize = 10.sp, color = palette.accent, fontWeight = FontWeight.Bold)
        }
    }

    GlassCard {
        Text("Tabla exacta de Convergencia", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Bol.", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = GoldBright, fontWeight = FontWeight.Bold)
            Text("≥1 ac.", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = GoldBright, fontWeight = FontWeight.Bold)
            Text("≥2 ac.", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = GoldBright, fontWeight = FontWeight.Bold)
            Text("≥3 ac.", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = GoldBright, fontWeight = FontWeight.Bold)
            Text("E total", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = GoldBright, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(4.dp))
        curve.forEach { pt ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${pt.boletas}×6", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                Text(String.format("%.1f%%", pt.probUnoMasPct), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = VerifiedColor)
                Text(String.format("%.1f%%", pt.probDosMasPct), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = GoldLight)
                Text(String.format("%.1f%%", pt.probTresMasPct), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = palette.accent)
                Text(String.format("%.2f", pt.expectedTotal), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = palette.subtleText)
            }
        }
    }

    GlassCard(borderColor = VerifiedColor.copy(alpha = 0.45f)) {
        Text("Impacto del Filtro Anti-Populares", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = VerifiedColor)
        Text("Estado actual: ${if (state.config.filtroAntiPopularActivo) "ACTIVO" else "INACTIVO"} · misma prob. de acierto (1/9.366.819)", fontSize = 11.sp, color = palette.subtleText)
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricChip("Sin filtro", "49,0% pozo")
            MetricChip("Con filtro", "64,2% pozo")
            MetricChip("EV neto", "×1,31 (+31%)")
            MetricChip("Sobreviven", "13,7%")
        }
    }
}
