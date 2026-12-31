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
import com.quiniloto.oraculo.data.local.LottoCsvParser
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

    @Test
    fun csvParserSupportsBothQuotedDataAndLegacyAssetFormats() {
        val quotedQuini = sequenceOf(
            "sorteo,fecha,modalidad,numero1,numero2,numero3,numero4,numero5,numero6",
            "\"3438\",\"2026-12-27\",\"Tradicional\",\"2\",\"20\",\"24\",\"28\",\"32\",\"39\"",
            "\"3438\",\"2026-12-27\",\"La Segunda\",\"1\",\"9\",\"17\",\"31\",\"32\",\"37\""
        )
        val qParsed = LottoCsvParser.parseLines(quotedQuini, JuegoLotto.QUINI6)
        assertEquals(2, qParsed.size)
        assertEquals(3438, qParsed[0].concurso)
        assertEquals("2026-12-27", qParsed[0].fechaIso)
        assertEquals("2,20,24,28,32,39", qParsed[0].numerosCsv)

        val legacyQuini = sequenceOf(
            "fecha,concurso,modalidad,n1,n2,n3,n4,n5,n6",
            "2010-07-11,1748,La Segunda,00,05,09,19,20,42"
        )
        val qLegacy = LottoCsvParser.parseLines(legacyQuini, JuegoLotto.QUINI6)
        assertEquals(1, qLegacy.size)
        assertEquals(1748, qLegacy[0].concurso)
        assertEquals("0,5,9,19,20,42", qLegacy[0].numerosCsv)

        val quotedLoto = sequenceOf(
            "sorteo,fecha,modalidad,numero1,numero2,numero3,numero4,numero5,numero6,Numero Plus",
            "\"3947\",\"2026-12-26\",\"Tradicional\",\"14\",\"19\",\"25\",\"33\",\"37\",\"40\",\"4\"",
            "\"3510\",\"2022-10-19\",\"Tradicional\",\"0\",\"5\",\"10\",\"20\",\"30\",\"41\",\"\""
        )
        val lParsed = LottoCsvParser.parseLines(quotedLoto, JuegoLotto.LOTO)
        assertEquals(2, lParsed.size)
        assertEquals(46, lParsed[0].poolSize)
        assertEquals(4, lParsed[0].numeroPlus)
        assertEquals(42, lParsed[1].poolSize)
        assertEquals(null, lParsed[1].numeroPlus)
    }

    @Test
    fun crossGameAndSniperCoreProduceCalibratedOutputs() {
        val qDraws = makeSyntheticDraws(160, JuegoLotto.QUINI6)
        val lDraws = makeSyntheticDraws(160, JuegoLotto.LOTO)
        val res = OraculoScoringEngine.analyze(
            allDrawsForGame = qDraws,
            juego = JuegoLotto.QUINI6,
            modalidad = ModalidadLotto.TRADICIONAL,
            weightsInput = MetodoScoring.entries.associateWith { it.defaultWeight },
            monteCarloSamples = 10_000,
            crossGameDraws = lDraws
        )
        assertEquals(4, res.nucleoCaliente.size)
        assertEquals(4, res.nucleoCaliente.distinct().size)
        assertTrue(res.resumenCruces.contains("4 modalidades"))
        assertTrue(res.sugerenciaOptima.probCeroPct in 35.0..48.0)

        val bt = BacktestEngine.runWalkForward(
            allDrawsForGame = qDraws,
            juego = JuegoLotto.QUINI6,
            modalidad = ModalidadLotto.TRADICIONAL,
            weights = MetodoScoring.entries.associateWith { it.defaultWeight },
            evalCount = 80,
            crossGameDraws = lDraws
        )
        assertTrue(bt.cruzadosEvaluados)
        assertTrue(bt.ceroAciertosPct in 0.0..100.0)
        assertTrue(kotlin.math.abs(bt.brierObservado - bt.brierTeorico) < 0.005)
        assertTrue(bt.comparativaMetodos.any { it.nombre.contains("Cruce") })
    }

    @Test
    fun regimeDynamicEnsembleAndWheelSuiteAreValid() {
        val draws = makeSyntheticDraws(220, JuegoLotto.QUINI6)
        val res = OraculoScoringEngine.analyze(
            allDrawsForGame = draws,
            juego = JuegoLotto.QUINI6,
            modalidad = ModalidadLotto.TRADICIONAL,
            weightsInput = MetodoScoring.entries.associateWith { it.defaultWeight },
            monteCarloSamples = 10_000,
            filtroAntiPopular = true
        )
        assertEquals(6, res.regimenStats.size)
        val wSum = res.regimenStats.sumOf { it.pesoDinamicoPct }
        assertTrue(kotlin.math.abs(wSum - 100.0) < 0.5)

        assertTrue(res.ruedasSuite.size >= 6)
        val coreWheel = res.ruedasSuite.first { it.id == "c1_3" }
        assertEquals(1, coreWheel.coreNumbers.size)
        val topCore = coreWheel.coreNumbers.first()
        assertTrue(coreWheel.boletas.all { topCore in it.numeros })

        val blockWheel = res.ruedasSuite.first { it.id == "blk4" }
        assertTrue(blockWheel.triplesCubiertos >= 60)
        assertEquals(220, blockWheel.triplesTotales)
    }

    @Test
    fun antiPopularFilterComputesExactEvAndRejectsDates() {
        val bad = OraculoScoringEngine.evaluateAntiPopularFilter(listOf(1, 2, 3, 10, 20, 25))
        assertTrue(!bad.cumpleFiltroDuro)
        assertTrue(bad.numsHasta31 == 6)
        assertTrue(bad.consecutivos >= 2)

        val good = OraculoScoringEngine.evaluateAntiPopularFilter(listOf(7, 18, 29, 34, 39, 44))
        assertTrue(good.cumpleFiltroDuro)
        assertTrue(good.evMultiplicador > 1.15)
    }

    @Test
    fun backtestHorizonsMonteCarlo10kAndConvergenceWork() {
        val draws = makeSyntheticDraws(600, JuegoLotto.QUINI6)
        val bt = BacktestEngine.runWalkForward(
            allDrawsForGame = draws,
            juego = JuegoLotto.QUINI6,
            modalidad = ModalidadLotto.TRADICIONAL,
            weights = MetodoScoring.entries.associateWith { it.defaultWeight },
            evalCount = 500
        )
        assertEquals(500, bt.sorteosEvaluados)
        assertTrue(bt.horizontes.isNotEmpty())
        val mc = bt.monteCarloBench
        assertTrue(mc != null && mc.replicas == 10_000 && mc.percentilMc in 0.0..100.0)
        assertTrue(bt.comparativaMetodos.any { it.nombre.contains("DynReg") })

        val curve = BacktestEngine.computeConvergenceCurve(maxTickets = 5, poolSize = 46, coreAnchored = false, samples = 2000)
        assertEquals(5, curve.size)
        assertTrue(curve[4].probUnoMasPct > curve[0].probUnoMasPct)
        assertTrue(curve[4].expectedTotal > curve[0].expectedTotal)
    }
}
