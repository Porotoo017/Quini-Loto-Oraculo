package com.quiniloto.oraculo.core.analytics

import com.quiniloto.oraculo.core.model.BacktestPoint
import com.quiniloto.oraculo.core.model.BacktestResult
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.MetodoScoring
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.SorteoLotto
import com.quiniloto.oraculo.core.model.binomial
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Validación temporal walk-forward honesta.
 * Entrena exclusivamente con sorteos estrictamente anteriores al sorteo evaluado (cero fuga de datos).
 * Demuestra que, bajo azar real (6 de 46 o 6 de 42), el promedio de aciertos converge al valor teórico.
 */
object BacktestEngine {

    /**
     * Probabilidad hipergeométrica exacta de acertar exactamente k de 6 números en un pool de N.
     */
    fun hypergeomProb(poolSize: Int, k: Int): Double {
        if (k < 0 || k > 6) return 0.0
        val num = binomial(6, k).toDouble() * binomial(poolSize - 6, 6 - k).toDouble()
        val den = binomial(poolSize, 6).toDouble()
        return if (den > 0.0) num / den else 0.0
    }

    /**
     * Esperanza teórica de aciertos eligiendo 6 números al azar: 6 * 6 / N.
     */
    fun expectedHits(poolSize: Int): Double = 36.0 / poolSize.toDouble()

    /**
     * Varianza hipergeométrica exacta de X ~ HG(N, K=6, n=6).
     */
    fun hypergeomVariance(poolSize: Int): Double {
        val n = poolSize.toDouble()
        return 6.0 * (6.0 / n) * ((n - 6.0) / n) * ((n - 6.0) / (n - 1.0))
    }

    private fun normalCdf(z: Double): Double = 0.5 * (1.0 + erfApprox(z / sqrt(2.0)))

    private fun erfApprox(x: Double): Double {
        // Aproximación de Abramowitz y Stegun (error < 1.5e-7)
        val sign = if (x < 0) -1.0 else 1.0
        val ax = abs(x)
        val t = 1.0 / (1.0 + 0.3275911 * ax)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-ax * ax)
        return sign * y
    }

    fun runWalkForward(
        allDrawsForGame: List<SorteoLotto>,
        juego: JuegoLotto,
        modalidad: ModalidadLotto,
        weights: Map<MetodoScoring, Double>,
        evalCount: Int = 100,
        soloEraActualLoto: Boolean = true
    ): BacktestResult {
        val poolSize = 46
        val draws = allDrawsForGame
            .filter { d ->
                d.juego == juego &&
                    d.modalidad == modalidad &&
                    (juego != JuegoLotto.LOTO || !soloEraActualLoto || d.concurso >= 3511) &&
                    d.numeros.size == 6 &&
                    d.numeros.all { it in 0 until poolSize }
            }
            .sortedBy { it.concurso }

        val theoryMean = expectedHits(poolSize)
        val theoryDistPct = DoubleArray(7) { k -> hypergeomProb(poolSize, k) * 100.0 }

        if (draws.size < 35) {
            return BacktestResult(
                juego = juego, modalidad = modalidad, poolSize = poolSize,
                sorteosEvaluados = 0,
                promedioAciertosOraculo = 0.0,
                promedioTeoricoAzar = theoryMean,
                diferenciaVsAzar = 0.0,
                maxAciertos = 0,
                distribucionObservada = IntArray(7),
                distribucionTeoricaPct = theoryDistPct,
                curvaAcumulada = emptyList(),
                pValorAproximado = 1.0,
                conclusionHonesta = "Historial insuficiente para ejecutar backtest temporal confiable."
            )
        }

        val countToEval = min(evalCount.coerceIn(20, 200), draws.size - 25)
        val startIdx = draws.size - countToEval

        val freq = IntArray(poolSize)
        val lastSeen = IntArray(poolSize) { -1 }
        val shortCnt = IntArray(poolSize)
        val wF = (weights[MetodoScoring.FRECUENCIA] ?: 0.1) + (weights[MetodoScoring.MONTE_CARLO] ?: 0.09)
        val wR = (weights[MetodoScoring.RECENCIA] ?: 0.09) + (weights[MetodoScoring.DISPERSION] ?: 0.08)
        val wM = (weights[MetodoScoring.MOMENTUM] ?: 0.08) + (weights[MetodoScoring.MLP] ?: 0.08)
        val wO = max(0.05, (weights[MetodoScoring.MARKOV] ?: 0.1) + (weights[MetodoScoring.PATRONES] ?: 0.09))
        val wTot = max(1e-6, wF + wR + wM + wO)

        val pairPrev = Array(poolSize) { IntArray(poolSize) }

        // Precalentar únicamente con pasado anterior a startIdx
        for (t in 0 until startIdx) {
            val ns = draws[t].numeros
            for (v in ns) {
                freq[v]++
                lastSeen[v] = t
                if (t >= startIdx - 30) shortCnt[v]++
            }
            if (t > 0) {
                val pns = draws[t - 1].numeros
                for (a in pns) for (b in ns) pairPrev[a][b]++
            }
        }

        val obsDist = IntArray(7)
        val points = ArrayList<BacktestPoint>(countToEval)
        var sumHits = 0
        var maxHit = 0
        val expectedGap = poolSize / 6.0

        for (step in 0 until countToEval) {
            val t = startIdx + step
            val lastDrawNums = draws[t - 1].numeros
            val scores = DoubleArray(poolSize) { v ->
                val pFreq = (freq[v] + 1.0) / (t + poolSize)
                val gap = if (lastSeen[v] >= 0) (t - 1 - lastSeen[v]) else t
                val pRec = 1.0 - exp(-(gap / expectedGap) * 0.85)
                val mom = (shortCnt[v] / 30.0) - (freq[v] / max(1.0, t.toDouble()))
                val pMom = 1.0 / (1.0 + exp(-mom * 8.0))
                var mk = 0.0
                for (a in lastDrawNums) mk += pairPrev[a][v]
                val pMk = mk / max(1.0, t * 0.4)
                (wF * pFreq * 6.0 + wR * pRec + wM * pMom + wO * pMk.coerceAtMost(1.0)) / wTot
            }
            val top6 = (0 until poolSize).sortedByDescending { scores[it] }.take(6).toSet()
            val actual = draws[t].numeros
            val hits = actual.count { it in top6 }
            obsDist[hits.coerceIn(0, 6)]++
            sumHits += hits
            if (hits > maxHit) maxHit = hits

            points.add(
                BacktestPoint(
                    concurso = draws[t].concurso,
                    fechaIso = draws[t].fechaIso,
                    aciertosOraculo = hits,
                    promedioAcumOraculo = sumHits.toDouble() / (step + 1),
                    promedioTeoricoAzar = theoryMean
                )
            )

            // Actualizar estado estrictamente DESPUÉS del sorteo
            for (v in actual) {
                freq[v]++
                lastSeen[v] = t
                shortCnt[v]++
            }
            if (t >= 30) {
                for (v in draws[t - 30].numeros) shortCnt[v]--
            }
            for (a in lastDrawNums) for (b in actual) pairPrev[a][b]++
        }

        val obsMean = sumHits.toDouble() / countToEval
        val se = sqrt(hypergeomVariance(poolSize) / countToEval)
        val z = if (se > 1e-9) (obsMean - theoryMean) / se else 0.0
        val pVal = (2.0 * (1.0 - normalCdf(abs(z)))).coerceIn(0.0, 1.0)
        val diff = obsMean - theoryMean

        val conclusion = when {
            pVal >= 0.05 ->
                "Consistente con el azar (p = ${String.format("%.2f", pVal)}): sin evidencia de ventaja ni de sobreajuste. El motor es honesto."
            diff > 0 ->
                "Variación muestral positiva temporal (p = ${String.format("%.3f", pVal)}). En muestras cortas de azar esto ocurre normalmente; no implica ventaja predictiva real."
            else ->
                "Variación muestral negativa temporal (p = ${String.format("%.3f", pVal)}), completamente compatible con ruido estadístico en $countToEval sorteos."
        }

        return BacktestResult(
            juego = juego,
            modalidad = modalidad,
            poolSize = poolSize,
            sorteosEvaluados = countToEval,
            promedioAciertosOraculo = obsMean,
            promedioTeoricoAzar = theoryMean,
            diferenciaVsAzar = diff,
            maxAciertos = maxHit,
            distribucionObservada = obsDist,
            distribucionTeoricaPct = theoryDistPct,
            curvaAcumulada = points,
            pValorAproximado = pVal,
            conclusionHonesta = conclusion
        )
    }
}
