package com.quiniloto.oraculo.core.model

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

enum class JuegoLotto(
    val id: String,
    val label: String,
    val shortLabel: String,
    val diasSorteo: String,
    val poolSizeActual: Int
) {
    QUINI6("quini6", "Quini 6", "Quini 6", "Miércoles y Domingos", 46),
    LOTO("loto", "Loto Plus", "Loto Plus", "Miércoles y Sábados", 46);

    val modalidades: List<ModalidadLotto>
        get() = when (this) {
            QUINI6 -> listOf(
                ModalidadLotto.TRADICIONAL,
                ModalidadLotto.LA_SEGUNDA,
                ModalidadLotto.REVANCHA,
                ModalidadLotto.SIEMPRE_SALE
            )
            LOTO -> listOf(
                ModalidadLotto.TRADICIONAL,
                ModalidadLotto.MATCH,
                ModalidadLotto.DESQUITE,
                ModalidadLotto.SALE_O_SALE
            )
        }
}

enum class ModalidadLotto(val dbValue: String, val label: String, val shortLabel: String) {
    TRADICIONAL("Tradicional", "Tradicional", "Tradicional"),
    LA_SEGUNDA("La Segunda", "La Segunda", "La Segunda"),
    REVANCHA("Revancha", "Revancha", "Revancha"),
    SIEMPRE_SALE("Siempre Sale", "Siempre Sale", "Siempre Sale"),
    MATCH("Match", "Match", "Match"),
    DESQUITE("Desquite", "Desquite", "Desquite"),
    SALE_O_SALE("Sale o Sale", "Sale o Sale", "Sale o Sale");

    companion object {
        fun fromRaw(raw: String): ModalidadLotto? {
            val s = raw.trim().lowercase()
            return when {
                s.contains("segunda") -> LA_SEGUNDA
                s.contains("revancha") -> REVANCHA
                s.contains("siempre") -> SIEMPRE_SALE
                s.contains("match") -> MATCH
                s.contains("desquite") -> DESQUITE
                s.contains("sale o sale") || s.contains("sale_o_sale") -> SALE_O_SALE
                s.contains("tradicional") -> TRADICIONAL
                else -> null
            }
        }
    }
}

/**
 * Un sorteo oficial de una modalidad específica (6 números distintos).
 */
data class SorteoLotto(
    val id: Long = 0,
    val juego: JuegoLotto,
    val concurso: Int,
    val fechaIso: String,
    val modalidad: ModalidadLotto,
    val numeros: List<Int>,
    val numeroPlus: Int? = null,
    val poolSize: Int = 46,
    val fuente: String = "observatoriodesorteos"
) {
    val numerosFormateados: List<String> get() = numeros.sorted().map { it.toString().padStart(2, '0') }
}

/**
 * Info del próximo sorteo (extraída en vivo de sorteos-ar latest.json).
 */
data class ProximoSorteoInfo(
    val juego: JuegoLotto,
    val concurso: Int,
    val fechaIso: String,
    val pozoArs: Long?,
    val validadoDobleFuente: Boolean
)

/**
 * Los 12 métodos oficiales del motor de scoring (scores normalizados en [0, 1]).
 */
enum class MetodoScoring(
    val id: String,
    val nombre: String,
    val corto: String,
    val descripcion: String,
    val defaultWeight: Double
) {
    FRECUENCIA(
        "frecuencia", "Frecuencia histórica", "Frec.",
        "Proporción de apariciones globales y en la modalidad seleccionada con suavizado de Laplace.",
        0.10
    ),
    RECENCIA(
        "recencia", "Recencia (atraso)", "Atraso",
        "Cantidad de sorteos desde la última aparición respecto al intervalo medio esperado (N/6).",
        0.09
    ),
    MARKOV(
        "markov", "Cadena de Markov", "Markov",
        "Probabilidad de transición de 1° orden P(n_t | último sorteo) suavizada con Dirichlet.",
        0.10
    ),
    PATRONES(
        "patrones", "Patrones (pares/tríos)", "Pares",
        "Afinidad PMI de pares y tríos cruzando las 4 modalidades del juego con el último extracto oficial.",
        0.09
    ),
    MONTE_CARLO(
        "montecarlo", "Monte Carlo (100k)", "MC 100k",
        "Simulación determinística de 100.000 sorteos ponderados por distribución empírica.",
        0.09
    ),
    DISPERSION(
        "dispersion", "Dispersión (z-score)", "Z-score",
        "Desvío estandarizado entre frecuencia observada y esperada bajo distribución hipergeométrica.",
        0.08
    ),
    MOMENTUM(
        "momentum", "Momentum reciente", "Moment.",
        "Diferencia de tasa entre la ventana reciente (30 sorteos) y la ventana media (120 sorteos).",
        0.08
    ),
    ENTROPIA(
        "entropia", "Entropía contextual", "Entrop.",
        "Índice de regularidad basado en la entropía de Shannon de los intervalos entre apariciones.",
        0.07
    ),
    MLP(
        "mlp", "Red Neuronal (MLP)", "MLP",
        "Perceptrón multicapa (6→8→1, tanh/sigmoid) entrenado con validación temporal estricta.",
        0.08
    ),
    RANDOM_FOREST(
        "rf", "Random Forest (100 árb.)", "RF 100",
        "Ensamble bootstrap de 100 árboles de decisión superficiales con split temporal causal.",
        0.08
    ),
    GENETICO(
        "genetico", "Algoritmo Genético", "AG",
        "Optimización evolutiva de ponderaciones sobre el segmento temporal previo (sin fuga).",
        0.07
    ),
    STACKING(
        "stacking", "Stacking (meta-modelo)", "Stack.",
        "Meta-regresión logística ridge calibrada causalmente sobre 4 familias temporales (cero fuga in-sample).",
        0.07
    );
}

/**
 * Score detallado para un número (00..45 o 00..41).
 */
data class NumeroScore(
    val numero: Int,
    val scoreEnsemble: Double,
    val scoresPorMetodo: Map<MetodoScoring, Double>,
    val agreementCount: Int, // cuántos de los 12 métodos lo ubican en su Top 12
    val frecuenciaTotal: Int,
    val atrasoSorteos: Int,
    val zScore: Double,
    val momentumDelta: Double,
    val consensoFamilias: Int = 0, // 0..4 familias independientes (Estadística, Temporal, Relacional, ML)
    val estabilidadVentanasPct: Double = 50.0 // estabilidad entre ventanas 120 / 300 / todo
) {
    val label: String get() = numero.toString().padStart(2, '0')
    val confianzaAgreementPct: Double get() = (agreementCount / 12.0) * 100.0
}

enum class TipoJugadaSugerida(val label: String) {
    SIMPLE("Simple (6)"),
    MULTIPLE_7("Múltiple (7)"),
    MULTIPLE_8("Múltiple (8)"),
    MULTIPLE_9("Múltiple (9)"),
    MULTIPLE_10("Múltiple (10)"),
    OPTIMA("Francotirador (6)"),
    RUEDA_1("Rueda 1/3 (6)"),
    RUEDA_2("Rueda 2/3 (6)"),
    RUEDA_3("Rueda 3/3 (6)")
}

/**
 * Resumen agrupado de un concurso con todas sus modalidades (para pestaña Últimos y control dual).
 */
data class ConcursoResumen(
    val juego: JuegoLotto,
    val concurso: Int,
    val fechaIso: String,
    val modalidades: Map<ModalidadLotto, SorteoLotto>,
    val numeroPlus: Int? = null
)

data class JugadaSugerida(
    val tipo: TipoJugadaSugerida,
    val numeros: List<Int>,
    val numeroPlusSugerido: Int? = null,
    val scoreMedio: Double,
    val agreementMedioPct: Double,
    val combinaciones6: Int,
    val suma: Int,
    val pares: Int,
    val impares: Int,
    val justificacion: String,
    val indiceNoComunPct: Double = 50.0, // >50% = menos elegida por humanos (menos reparto si sale)
    val bajosAltos: String = "3 / 3",
    val probCeroPct: Double = 40.98,
    val probDosMasPct: Double = 16.87
)

data class AnalisisOraculoResult(
    val juego: JuegoLotto,
    val modalidad: ModalidadLotto,
    val poolSize: Int,
    val totalSorteosAnalizados: Int,
    val fechaDesde: String,
    val fechaHasta: String,
    val ultimoSorteo: SorteoLotto?,
    val ranking: List<NumeroScore>,
    val sugerenciaSimple: JugadaSugerida,
    val sugerenciaOptima: JugadaSugerida,
    val multiples: List<JugadaSugerida>,
    val rueda3Boletas: List<JugadaSugerida> = emptyList(),
    val pesosUsados: Map<MetodoScoring, Double>,
    val pesosGeneticosOptimizados: Map<MetodoScoring, Double>,
    val plusRanking: List<Pair<Int, Double>> = emptyList(),
    val nucleoCaliente: List<Int> = emptyList(),
    val crossGameRef: List<Int> = emptyList(),
    val resumenCruces: String = "",
    val regimenStats: List<RegimeEngineStat> = emptyList(),
    val ruedasSuite: List<WheelSuite> = emptyList(),
    val filtroOptima: AntiPopularFilterResult? = null,
    val duracionMs: Long = 0
)

/**
 * Resultados del backtest walk-forward honesto (causal, cero fuga de datos).
 */
data class MethodBacktestStat(
    val nombre: String,
    val promedioAciertos: Double,
    val diferenciaVsAzar: Double
)

data class BacktestPoint(
    val concurso: Int,
    val fechaIso: String,
    val aciertosOraculo: Int,
    val promedioAcumOraculo: Double,
    val promedioTeoricoAzar: Double
)

data class BacktestResult(
    val juego: JuegoLotto,
    val modalidad: ModalidadLotto,
    val poolSize: Int,
    val sorteosEvaluados: Int,
    val promedioAciertosOraculo: Double,
    val promedioTeoricoAzar: Double,
    val diferenciaVsAzar: Double,
    val maxAciertos: Int,
    val hitRate2PlusPct: Double = 0.0,
    val hitRate3PlusPct: Double = 0.0,
    val ci95Low: Double = 0.0,
    val ci95High: Double = 0.0,
    val brierObservado: Double = 0.0,
    val brierTeorico: Double = 0.0,
    val logLossObservado: Double = 0.0,
    val logLossTeorico: Double = 0.0,
    val comparativaMetodos: List<MethodBacktestStat> = emptyList(),
    val distribucionObservada: IntArray, // índices 0..6
    val distribucionTeoricaPct: DoubleArray, // índices 0..6 (%)
    val curvaAcumulada: List<BacktestPoint>,
    val pValorAproximado: Double,
    val conclusionHonesta: String,
    val ceroAciertosPct: Double = 40.98,
    val cruzadosEvaluados: Boolean = false,
    val horizontes: List<BacktestHorizonStat> = emptyList(),
    val monteCarloBench: MonteCarloBenchmark? = null
)

/**
 * Jugada registrada por el usuario para control y verificación automática.
 */
data class JugadaUsuario(
    val id: Long = 0,
    val juego: JuegoLotto,
    val modalidad: ModalidadLotto,
    val concursoObjetivo: Int?,
    val fechaIso: String,
    val numeros: List<Int>,
    val numeroPlus: Int? = null,
    val costoArs: Double = 0.0,
    val verificada: Boolean = false,
    val aciertos: Int = 0,
    val acertoPlus: Boolean = false,
    val numerosAcertados: List<Int> = emptyList(),
    val premioEstimadoArs: Double = 0.0,
    val estadoTexto: String = "Pendiente de sorteo"
)

data class ResumenControlJugadas(
    val totalJugadas: Int,
    val verificadas: Int,
    val pendientes: Int,
    val mejorAcierto: Int,
    val promedioAciertos: Double,
    val costoTotalArs: Double,
    val premioTotalArs: Double,
    val roiPct: Double,
    val distribucionAciertos: IntArray
)

/**
 * Estado del Ensamble Dinámico por Régimen (v2.3.0): Log-Loss y gating causal.
 */
data class RegimeEngineStat(
    val nombre: String,
    val logLossReciente: Double,
    val pesoDinamicoPct: Double,
    val activo: Boolean
)

/**
 * Suite de Ruedas Combinatorias y Diseño de Bloques (3×6, 4×6, 5×6, Núcleo-k, t=3).
 */
data class WheelSuite(
    val id: String,
    val titulo: String,
    val subtitulo: String,
    val boletas: List<JugadaSugerida>,
    val coreNumbers: List<Int> = emptyList(),
    val probUnoMasPct: Double = 0.0,
    val probDosMasPct: Double = 0.0,
    val probTresMasPct: Double = 0.0,
    val triplesCubiertos: Int = 0,
    val triplesTotales: Int = 0
)

/**
 * Auditoría del filtro duro Anti-Populares y su multiplicador de Valor Esperado (pozo compartido).
 */
data class AntiPopularFilterResult(
    val cumpleFiltroDuro: Boolean,
    val numsHasta31: Int,
    val consecutivos: Int,
    val multiplosDe5: Int,
    val fraccionPozoSinFiltroPct: Double,
    val fraccionPozoConFiltroPct: Double,
    val evMultiplicador: Double
)

/**
 * Tramo de Walk-Forward expandido (150 / 500 / 1000 / 2000) con veredicto anti-overfitting.
 */
data class BacktestHorizonStat(
    val ventanaSolicitada: Int,
    val sorteosEvaluados: Int,
    val promedioObs: Double,
    val diffVsAzar: Double,
    val ci95Low: Double,
    val ci95High: Double,
    val pValor: Double,
    val brierObs: Double,
    val logLossObs: Double,
    val veredicto: String
)

/**
 * Simulación Monte Carlo (10.000 réplicas) sobre rendimiento real 3+ aciertos.
 */
data class MonteCarloBenchmark(
    val replicas: Int,
    val aciertos3PlusObs: Int,
    val totalSorteos: Int,
    val tasa3PlusObsPct: Double,
    val tasa3PlusAzarPct: Double,
    val percentilMc: Double,
    val superaP95: Boolean
)

/**
 * Punto de curva de Convergencia según cantidad de boletas (N = 1..10).
 */
data class ConvergencePoint(
    val boletas: Int,
    val probUnoMasPct: Double,
    val probDosMasPct: Double,
    val probTresMasPct: Double,
    val expectedTotal: Double
)

data class AppConfig(
    val autoUpdateEnabled: Boolean = true,
    val soloEraActualLoto: Boolean = true,
    val backtestWindow: Int = 150,
    val filtroAntiPopularActivo: Boolean = true,
    val weights: Map<MetodoScoring, Double> = MetodoScoring.entries.associateWith { it.defaultWeight }
)

fun formatFechaAr(iso: String): String {
    val parts = iso.take(10).split("-")
    return if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else iso
}

fun formatArs(value: Double): String {
    val rounded = value.toLong()
    val sign = if (rounded < 0) "-" else ""
    val s = abs(rounded).toString()
    val grouped = s.reversed().chunked(3).joinToString(".").reversed()
    return "$sign$$grouped"
}

fun formatPozoCorto(value: Long?): String {
    if (value == null || value <= 0L) return "Consultar oficial"
    return when {
        value >= 1_000_000_000L -> String.format("$%.1f mil mill.", value / 1_000_000_000.0)
        value >= 1_000_000L -> String.format("$%.0f mill.", value / 1_000_000.0)
        else -> formatArs(value.toDouble())
    }
}

fun binomial(n: Int, k: Int): Long {
    if (k < 0 || k > n) return 0L
    val kk = if (k > n - k) n - k else k
    var res = 1L
    for (i in 1..kk) {
        res = res * (n - kk + i) / i
    }
    return res
}

private val AR_ZONE: ZoneId = ZoneId.of("America/Argentina/Buenos_Aires")

fun fechaHoyAr(): String = LocalDate.now(AR_ZONE).toString()
