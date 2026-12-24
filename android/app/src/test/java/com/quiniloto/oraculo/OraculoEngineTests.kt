package com.quiniloto.oraculo

import com.quiniloto.oraculo.core.analytics.BacktestEngine
import com.quiniloto.oraculo.core.analytics.ControlJugadasEngine
import com.quiniloto.oraculo.core.analytics.OraculoScoringEngine
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.JugadaUsuario
import com.quiniloto.oraculo.core.model.MetodoScoring
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.SorteoLotto
import com.quiniloto.oraculo.core.model.binomial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OraculoEngineTests {

    private fun makeSyntheticDraws(count: Int, juego: JuegoLotto = JuegoLotto.QUINI6): List<SorteoLotto> {
        val rng = Random(42)
        return (1..count).map { idx ->
            val nums = (0..45).shuffled(rng).take(6).sorted()
            SorteoLotto(
                id = idx.toLong(),
                juego = juego,
                concurso = 3200 + idx,
                fechaIso = "2025-01-01",
                modalidad = ModalidadLotto.TRADICIONAL,
                numeros = nums,
                numeroPlus = if (juego == JuegoLotto.LOTO) rng.nextInt(0, 10) else null,
                poolSize = 46,
                fuente = "test"
            )
        }
    }

    @Test
    fun hypergeometricOddsMatchOfficialMath() {
        assertEquals(9_366_819L, binomial(46, 6))
        assertEquals(5_245_786L, binomial(42, 6))
        val p46 = BacktestEngine.hypergeomProb(46, 6)
        assertEquals(1.0 / 9_366_819.0, p46, 1e-12)
        val pSum = (0..6).sumOf { BacktestEngine.hypergeomProb(46, it) }
        assertEquals(1.0, pSum, 1e-9)
        assertEquals(36.0 / 46.0, BacktestEngine.expectedHits(46), 1e-9)
    }

    @Test
    fun scoringEngineProduces12ValidScoresAndPlays() {
        val draws = makeSyntheticDraws(180, JuegoLotto.QUINI6)
        val res = OraculoScoringEngine.analyze(
            allDrawsForGame = draws,
            juego = JuegoLotto.QUINI6,
            modalidad = ModalidadLotto.TRADICIONAL,
            weightsInput = MetodoScoring.entries.associateWith { it.defaultWeight },
            monteCarloSamples = 10_000
        )
        assertEquals(46, res.ranking.size)
        for (ns in res.ranking) {
            assertTrue(ns.scoreEnsemble in 0.0..1.0)
            assertEquals(12, ns.scoresPorMetodo.size)
            for (v in ns.scoresPorMetodo.values) {
                assertTrue(v.isFinite() && v in 0.0..1.0)
            }
            assertTrue(ns.agreementCount in 0..12)
            assertTrue(ns.consensoFamilias in 0..4)
            assertTrue(ns.estabilidadVentanasPct in 0.0..100.0)
        }
        assertEquals(3, res.rueda3Boletas.size)
        val wheelNums = res.rueda3Boletas.flatMap { it.numeros }
        assertEquals(18, wheelNums.distinct().size)
        assertEquals(6, res.sugerenciaSimple.numeros.distinct().size)
        assertEquals(6, res.sugerenciaOptima.numeros.distinct().size)
        assertEquals(7, res.multiples.first().numeros.distinct().size)
        assertEquals(7, res.multiples.first().combinaciones6)
    }

    @Test
    fun walkForwardBacktestConvergesNearChance() {
        val draws = makeSyntheticDraws(240, JuegoLotto.QUINI6)
        val bt = BacktestEngine.runWalkForward(
            allDrawsForGame = draws,
            juego = JuegoLotto.QUINI6,
            modalidad = ModalidadLotto.TRADICIONAL,
            weights = MetodoScoring.entries.associateWith { it.defaultWeight },
            evalCount = 120
        )
        assertEquals(120, bt.sorteosEvaluados)
        assertEquals(120, bt.distribucionObservada.sum())
        assertTrue(kotlin.math.abs(bt.promedioAciertosOraculo - bt.promedioTeoricoAzar) < 0.35)
        assertTrue(bt.ci95Low <= bt.promedioAciertosOraculo && bt.promedioAciertosOraculo <= bt.ci95High)
        assertTrue(bt.hitRate2PlusPct in 0.0..100.0 && bt.hitRate3PlusPct in 0.0..100.0)
    }

    @Test
    fun controlJugadasVerifiesHitsAndPlus() {
        val draw = SorteoLotto(
            id = 1, juego = JuegoLotto.LOTO, concurso = 3945,
            fechaIso = "2026-12-19", modalidad = ModalidadLotto.TRADICIONAL,
            numeros = listOf(1, 5, 10, 20, 30, 45), numeroPlus = 7, poolSize = 46
        )
        val play = JugadaUsuario(
            id = 10, juego = JuegoLotto.LOTO, modalidad = ModalidadLotto.TRADICIONAL,
            concursoObjetivo = 3945, fechaIso = "2026-12-19",
            numeros = listOf(1, 5, 10, 20, 22, 33), numeroPlus = 7, costoArs = 2000.0
        )
        val (evals, summary) = ControlJugadasEngine.verificarTodas(listOf(play), listOf(draw))
        assertTrue(evals[0].verificada)
        assertEquals(4, evals[0].aciertos)
        assertTrue(evals[0].acertoPlus)
        assertEquals(4, summary.mejorAcierto)
        assertTrue(summary.premioTotalArs > 0.0)
    }
}
