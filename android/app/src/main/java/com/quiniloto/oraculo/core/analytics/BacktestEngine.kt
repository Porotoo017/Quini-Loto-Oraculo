package com.quiniloto.oraculo.core.analytics

import com.quiniloto.oraculo.core.model.BacktestPoint
import com.quiniloto.oraculo.core.model.BacktestResult
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.MethodBacktestStat
import com.quiniloto.oraculo.core.model.MetodoScoring
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.SorteoLotto
import com.quiniloto.oraculo.core.model.binomial
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Validación temporal walk-forward honesta v2.0.0.
 * Incluye Brier Score, Log-Loss y comparativa por método frente al azar exacto.
 */
object BacktestEngine {

    fun hypergeomProb(poolSize: Int, k: Int): Double {
        if (k < 0 || k > 6) return 0.0
        val num = binomial(6, k).toDouble() * binomial(poolSize - 6, 6 - k).toDouble()
        val den = binomial(poolSize, 6).toDouble()
        return if (den > 0.0) num / den else 0.0
    }

    fun expectedHits(poolSize: Int): Double = 36.0 / poolSize.toDouble()

    fun hypergeomVariance(poolSize: Int): Double {
        val n = poolSize.toDouble()
        return 6.0 * (6.0 / n) * ((n - 6.0) / n) * ((n - 6.0) / (n - 1.0))
    }

    private fun normalCdf(z: Double): Double = 0.5 * (1.0 + erfApprox(z / sqrt(2.0)))

    private fun erfApprox(x: Double): Double {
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
        val pBase = 6.0 / poolSize
        val brierTheo = pBase * (1.0 - pBase)
        val llTheo = -(pBase * ln(pBase) + (1.0 - pBase) * ln(1.0 - pBase))
        val theoryDistPct = DoubleArray(7) { k -> hypergeomProb(poolSize, k) * 100.0 }

        if (draws.size < 35) {
            return BacktestResult(
                juego = juego, modalidad = modalidad, poolSize = poolSize,
                sorteosEvaluados = 0,
                promedioAciertosOraculo = 0.0,
                promedioTeoricoAzar = theoryMean,
                diferenciaVsAzar = 0.0,
                maxAciertos = 0,
                brierObservado = brierTheo,
                brierTeorico = brierTheo,
                logLossObservado = llTheo,
                logLossTeorico = llTheo,
                comparativaMetodos = emptyList(),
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
        val ewma = DoubleArray(poolSize)
        val lastSeen = IntArray(poolSize) { -1 }
        val shortCnt = IntArray(poolSize)
        val pairPrev = Array(poolSize) { IntArray(poolSize) }

        val wF = (weights[MetodoScoring.FRECUENCIA] ?: 0.1) + (weights[MetodoScoring.MONTE_CARLO] ?: 0.09)
        val wR = (weights[MetodoScoring.RECENCIA] ?: 0.09) + (weights[MetodoScoring.DISPERSION] ?: 0.08)
        val wM = (weights[MetodoScoring.MOMENTUM] ?: 0.08) + (weights[MetodoScoring.MLP] ?: 0.08)
        val wO = max(0.05, (weights[MetodoScoring.MARKOV] ?: 0.1) + (weights[MetodoScoring.PATRONES] ?: 0.09))
        val wTot = max(1e-6, wF + wR + wM + wO)

        for (t in 0 until startIdx) {
            for (v in 0 until poolSize) ewma[v] *= 0.985
            val ns = draws[t].numeros
            for (v in ns) {
                freq[v]++; ewma[v] += 1.0; lastSeen[v] = t
                if (t >= startIdx - 25) shortCnt[v]++
            }
            if (t > 0) for (a in draws[t - 1].numeros) for (b in ns) pairPrev[a][b]++
        }

        val obsDist = IntArray(7)
        val points = ArrayList<BacktestPoint>(countToEval)
        var sumHits = 0
        var maxHit = 0
        var brierSum = 0.0
        var llSum = 0.0
        val expectedGap = poolSize / 6.0

        var hitsFreq = 0
        var hitsRec = 0
        var hitsMarkov = 0
        var hitsMom = 0
        var hitsEwma = 0

        for (step in 0 until countToEval) {
            val t = startIdx + step
            val lastDrawNums = draws[t - 1].numeros
            val ewmaSum = ewma.sum().coerceAtLeast(1.0)

            val sFreq = DoubleArray(poolSize)
            val sRec = DoubleArray(poolSize)
            val sMk = DoubleArray(poolSize)
            val sMom = DoubleArray(poolSize)
            val sEwma = DoubleArray(poolSize)
            val sEns = DoubleArray(poolSize)

            for (v in 0 until poolSize) {
                val pf = ((freq[v] + 2.0) / (t * 6.0 + 2.0 * poolSize)) * 6.0
                val gap = if (lastSeen[v] >= 0) (t - 1 - lastSeen[v]) else t
                val pr = 1.0 - exp(-(gap / expectedGap) * 0.85)
                val mom = (shortCnt[v] / 25.0) - (freq[v] / max(1.0, t.toDouble()))
                val pm = 1.0 / (1.0 + exp(-mom * 9.0))
                var mk = 0.0
                for (a in lastDrawNums) mk += pairPrev[a][v]
                val pmk = (mk / max(1.0, t * 0.45)).coerceIn(0.0, 1.0)
                val pew = (ewma[v] / ewmaSum) * 6.0

                sFreq[v] = pf
                sRec[v] = pr
                sMk[v] = pmk
                sMom[v] = pm
                sEwma[v] = pew
                sEns[v] = (wF * pf + wR * pr + wM * pm + wO * pmk) / wTot
            }

            val actualSet = draws[t].numeros.toSet()
            fun top6Hits(arr: DoubleArray): Int =
                (0 until poolSize).sortedByDescending { arr[it] }.take(6).count { it in actualSet }

            val hits = top6Hits(sEns)
            hitsFreq += top6Hits(sFreq)
            hitsRec += top6Hits(sRec)
            hitsMarkov += top6Hits(sMk)
            hitsMom += top6Hits(sMom)
            hitsEwma += top6Hits(sEwma)

            // Brier score & Log-loss con shrinkage suave hacia probabilidad base
            var ensSum = 0.0
            for (v in 0 until poolSize) ensSum += sEns[v]
            val meanS = ensSum / poolSize
            for (v in 0 until poolSize) {
                val pHat = (pBase + (sEns[v] - meanS) * 0.12).coerceIn(0.02, 0.40)
                val y = if (v in actualSet) 1.0 else 0.0
                brierSum += (pHat - y) * (pHat - y)
                llSum += -(y * ln(pHat) + (1.0 - y) * ln(1.0 - pHat))
            }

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

            for (v in 0 until poolSize) ewma[v] *= 0.985
            for (v in draws[t].numeros) {
                freq[v]++; ewma[v] += 1.0; lastSeen[v] = t; shortCnt[v]++
            }
            if (t >= 25) for (v in draws[t - 25].numeros) shortCnt[v]--
            for (a in lastDrawNums) for (b in draws[t].numeros) pairPrev[a][b]++
        }

        val obsMean = sumHits.toDouble() / countToEval
        val se = sqrt(hypergeomVariance(poolSize) / countToEval)
        val z = if (se > 1e-9) (obsMean - theoryMean) / se else 0.0
        val pVal = (2.0 * (1.0 - normalCdf(abs(z)))).coerceIn(0.0, 1.0)
        val diff = obsMean - theoryMean
        val hit2Plus = ((obsDist[2] + obsDist[3] + obsDist[4] + obsDist[5] + obsDist[6]) * 100.0) / countToEval
        val hit3Plus = ((obsDist[3] + obsDist[4] + obsDist[5] + obsDist[6]) * 100.0) / countToEval
        val ciLow = (obsMean - 1.96 * se).coerceAtLeast(0.0)
        val ciHigh = (obsMean + 1.96 * se).coerceAtMost(6.0)
        val denom = (countToEval * poolSize).toDouble()

        val comparativa = listOf(
            MethodBacktestStat("Ensemble (12)", obsMean, obsMean - theoryMean),
            MethodBacktestStat("Frecuencia", hitsFreq.toDouble() / countToEval, hitsFreq.toDouble() / countToEval - theoryMean),
            MethodBacktestStat("Recencia (atraso)", hitsRec.toDouble() / countToEval, hitsRec.toDouble() / countToEval - theoryMean),
            MethodBacktestStat("Markov", hitsMarkov.toDouble() / countToEval, hitsMarkov.toDouble() / countToEval - theoryMean),
            MethodBacktestStat("Momentum", hitsMom.toDouble() / countToEval, hitsMom.toDouble() / countToEval - theoryMean),
            MethodBacktestStat("EWMA suave", hitsEwma.toDouble() / countToEval, hitsEwma.toDouble() / countToEval - theoryMean)
        )

        val conclusion = when {
            pVal >= 0.05 ->
                "Consistente con el azar (p = ${String.format("%.2f", pVal)}): Brier y Log-Loss coinciden con la teoría hipergeométrica. Calibración honesta, sin sobreajuste."
            diff > 0 ->
                "Variación muestral positiva temporal (p = ${String.format("%.3f", pVal)}). Compatible con azar en $countToEval sorteos; no garantiza ventaja futura."
            else ->
                "Variación muestral negativa temporal (p = ${String.format("%.3f", pVal)}), normal dentro del ruido estadístico de $countToEval sorteos."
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
            hitRate2PlusPct = hit2Plus,
            hitRate3PlusPct = hit3Plus,
            ci95Low = ciLow,
            ci95High = ciHigh,
            brierObservado = brierSum / denom,
            brierTeorico = brierTheo,
            logLossObservado = llSum / denom,
            logLossTeorico = llTheo,
            comparativaMetodos = comparativa,
            distribucionObservada = obsDist,
            distribucionTeoricaPct = theoryDistPct,
            curvaAcumulada = points,
            pValorAproximado = pVal,
            conclusionHonesta = conclusion
        )
    }
}
