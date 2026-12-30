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
 * Validación temporal walk-forward honesta v2.2.0.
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
        soloEraActualLoto: Boolean = true,
        crossGameDraws: List<SorteoLotto> = emptyList()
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
        val pairGlobal = Array(poolSize) { IntArray(poolSize) }
        val ewmaFast = DoubleArray(poolSize)
        val decayS = exp(-0.015)
        val decayF = exp(-0.048)

        // Índice causal de cruces entre modalidades del mismo concurso y del otro juego (sin fuga)
        val gameAllValid = allDrawsForGame.filter { d ->
            d.juego == juego &&
                (juego != JuegoLotto.LOTO || !soloEraActualLoto || d.concurso >= 3511) &&
                d.numeros.size == 6 &&
                d.numeros.all { it in 0 until poolSize }
        }
        val byConc = gameAllValid.groupBy { it.concurso }
        val otherByDate = crossGameDraws
            .filter { d -> d.juego != juego && d.numeros.size == 6 && d.numeros.all { it in 0 until poolSize } }
            .groupBy { it.fechaIso }
        val otherDatesSorted = otherByDate.keys.sorted()
        val hasCrossGame = otherDatesSorted.isNotEmpty()

        val wF = (weights[MetodoScoring.FRECUENCIA] ?: 0.1) + (weights[MetodoScoring.MONTE_CARLO] ?: 0.09)
        val wR = (weights[MetodoScoring.RECENCIA] ?: 0.09) + (weights[MetodoScoring.DISPERSION] ?: 0.08)
        val wM = (weights[MetodoScoring.MOMENTUM] ?: 0.08) + (weights[MetodoScoring.MLP] ?: 0.08)
        val wO = max(0.05, (weights[MetodoScoring.MARKOV] ?: 0.1) + (weights[MetodoScoring.PATRONES] ?: 0.09))
        val wTot = max(1e-6, wF + wR + wM + wO)

        for (t in 0 until startIdx) {
            for (v in 0 until poolSize) { ewma[v] *= decayS; ewmaFast[v] *= decayF }
            val ns = draws[t].numeros
            for (v in ns) {
                freq[v]++; ewma[v] += 1.0; ewmaFast[v] += 1.0; lastSeen[v] = t
                if (t >= startIdx - 25) shortCnt[v]++
            }
            if (t > 0) for (a in draws[t - 1].numeros) for (b in ns) pairPrev[a][b]++
            val concDraws = byConc[draws[t].concurso].orEmpty()
            for (cd in concDraws) {
                val cns = cd.numeros
                for (i in 0 until 6) for (j in i + 1 until 6) {
                    pairGlobal[cns[i]][cns[j]]++; pairGlobal[cns[j]][cns[i]]++
                }
            }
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
        var hitsPairs = 0
        var hitsMom = 0
        var hitsEwma = 0
        var hitsCross = 0
        var wheel3Total = 0
        var wheel3Any1 = 0
        var wheel3Any2 = 0

        for (step in 0 until countToEval) {
            val t = startIdx + step
            val lastDrawNums = draws[t - 1].numeros
            val ewmaSum = ewma.sum().coerceAtLeast(1.0)
            val ewmaFastSum = ewmaFast.sum().coerceAtLeast(1.0)

            // Cruce inter-juego causal: fecha más reciente del otro juego estrictamente anterior
            val targetDate = draws[t].fechaIso
            val oIdx = otherDatesSorted.indexOfLast { it < targetDate }
            val crossCnt = IntArray(poolSize)
            if (oIdx >= 0) {
                for (od in otherByDate[otherDatesSorted[oIdx]].orEmpty()) {
                    for (nv in od.numeros) crossCnt[nv]++
                }
            }

            val sFreq = DoubleArray(poolSize)
            val sRec = DoubleArray(poolSize)
            val sMk = DoubleArray(poolSize)
            val sPair = DoubleArray(poolSize)
            val sMom = DoubleArray(poolSize)
            val sEwma = DoubleArray(poolSize)
            val sCross = DoubleArray(poolSize)
            val sEns = DoubleArray(poolSize)

            for (v in 0 until poolSize) {
                val pf = ((freq[v] + 2.0) / (t * 6.0 + 2.0 * poolSize)) * 6.0
                val gap = if (lastSeen[v] >= 0) (t - 1 - lastSeen[v]) else t
                val pr = 1.0 - exp(-(gap / expectedGap) * 0.85)
                val mom = (shortCnt[v] / 25.0) - (freq[v] / max(1.0, t.toDouble()))
                val pm = 1.0 / (1.0 + exp(-mom * 9.0))
                var mk = 0.0
                var pc = 0.0
                for (a in lastDrawNums) {
                    mk += pairPrev[a][v]
                    if (a != v) pc += pairGlobal[a][v]
                }
                val pmk = (mk / max(1.0, t * 0.45)).coerceIn(0.0, 1.0)
                val pp = (pc / max(1.0, t * 4.0)).coerceIn(0.0, 1.0)
                val pew = (0.62 * (ewma[v] / ewmaSum) + 0.38 * (ewmaFast[v] / ewmaFastSum)) * 6.0
                val pcg = (crossCnt[v] / 4.0).coerceIn(0.0, 1.0)

                sFreq[v] = pf
                sRec[v] = pr
                sMk[v] = pmk
                sPair[v] = pp
                sMom[v] = pm
                sEwma[v] = pew
                sCross[v] = pcg
                val baseEns = (wF * pf + wR * pr + wM * pm + wO * (0.58 * pmk + 0.42 * pp)) / wTot
                sEns[v] = if (hasCrossGame) (0.96 * baseEns + 0.04 * pcg) else baseEns
            }

            val actualSet = draws[t].numeros.toSet()
            fun top6Hits(arr: DoubleArray): Int =
                (0 until poolSize).sortedByDescending { arr[it] }.take(6).count { it in actualSet }

            val hits = top6Hits(sEns)
            hitsFreq += top6Hits(sFreq)
            hitsRec += top6Hits(sRec)
            hitsMarkov += top6Hits(sMk)
            hitsPairs += top6Hits(sPair)
            hitsMom += top6Hits(sMom)
            hitsEwma += top6Hits(sEwma)
            if (hasCrossGame) hitsCross += top6Hits(sCross)

            // Evaluar cobertura real de la Rueda 3×6 (18 distintos)
            val top18 = (0 until poolSize).sortedByDescending { sEns[it] }.take(18)
            val ev18 = top18.filter { it % 2 == 0 }
            val od18 = top18.filter { it % 2 != 0 }
            val inter = ArrayList<Int>(18)
            var ei = 0; var oi = 0
            while (ei < ev18.size || oi < od18.size) {
                if (ei < ev18.size) inter.add(ev18[ei++])
                if (oi < od18.size) inter.add(od18[oi++])
            }
            val wb = arrayOf(ArrayList<Int>(6), ArrayList<Int>(6), ArrayList<Int>(6))
            val ord = intArrayOf(0, 1, 2, 2, 1, 0)
            for (k in inter.indices) wb[ord[k % 6]].add(inter[k])
            val maxWb = wb.maxOf { bk -> bk.count { it in actualSet } }
            wheel3Total += wb.sumOf { bk -> bk.count { it in actualSet } }
            if (maxWb >= 1) wheel3Any1++
            if (maxWb >= 2) wheel3Any2++

            // Brier score & Log-loss con shrinkage calibrado v2.2 (evita sobreconfianza peor que uniforme)
            var ensSum = 0.0
            for (v in 0 until poolSize) ensSum += sEns[v]
            val meanS = ensSum / poolSize
            for (v in 0 until poolSize) {
                val pHat = (pBase + (sEns[v] - meanS) * 0.03).coerceIn(0.02, 0.40)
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

            for (v in 0 until poolSize) { ewma[v] *= decayS; ewmaFast[v] *= decayF }
            for (v in draws[t].numeros) {
                freq[v]++; ewma[v] += 1.0; ewmaFast[v] += 1.0; lastSeen[v] = t; shortCnt[v]++
            }
            if (t >= 25) for (v in draws[t - 25].numeros) shortCnt[v]--
            for (a in lastDrawNums) for (b in draws[t].numeros) pairPrev[a][b]++
            val concDrawsNow = byConc[draws[t].concurso].orEmpty()
            for (cd in concDrawsNow) {
                val cns = cd.numeros
                for (i in 0 until 6) for (j in i + 1 until 6) {
                    pairGlobal[cns[i]][cns[j]]++; pairGlobal[cns[j]][cns[i]]++
                }
            }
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

        val zeroHitPct = (obsDist[0] * 100.0) / countToEval
        val w3Avg = wheel3Total.toDouble() / countToEval
        val w3Any1Pct = (wheel3Any1 * 100.0) / countToEval
        val w3Any2Pct = (wheel3Any2 * 100.0) / countToEval

        val comparativa = buildList {
            add(MethodBacktestStat("Ensemble (12)", obsMean, obsMean - theoryMean))
            add(MethodBacktestStat("Frecuencia", hitsFreq.toDouble() / countToEval, hitsFreq.toDouble() / countToEval - theoryMean))
            add(MethodBacktestStat("Recencia (atraso)", hitsRec.toDouble() / countToEval, hitsRec.toDouble() / countToEval - theoryMean))
            add(MethodBacktestStat("Markov multi-lag", hitsMarkov.toDouble() / countToEval, hitsMarkov.toDouble() / countToEval - theoryMean))
            add(MethodBacktestStat("Pares cruzados (4m)", hitsPairs.toDouble() / countToEval, hitsPairs.toDouble() / countToEval - theoryMean))
            add(MethodBacktestStat("Momentum", hitsMom.toDouble() / countToEval, hitsMom.toDouble() / countToEval - theoryMean))
            add(MethodBacktestStat("EWMA multi-escala", hitsEwma.toDouble() / countToEval, hitsEwma.toDouble() / countToEval - theoryMean))
            if (hasCrossGame) {
                val otherName = if (juego == JuegoLotto.QUINI6) "Loto→Q6" else "Q6→Loto"
                add(MethodBacktestStat("Cruce $otherName", hitsCross.toDouble() / countToEval, hitsCross.toDouble() / countToEval - theoryMean))
            }
        }

        val ruedaLine = "Rueda 3×6: ${String.format("%.2f", w3Avg)} ac. totales · ${String.format("%.1f%%", w3Any1Pct)} con ≥1 y ${String.format("%.1f%%", w3Any2Pct)} con ≥2 en alguna boleta."
        val conclusion = when {
            pVal >= 0.05 ->
                "Consistente con el azar (p = ${String.format("%.2f", pVal)}): en 1 boleta es normal 0 aciertos (~41% teórico, ${String.format("%.1f%%", zeroHitPct)} obs.). $ruedaLine"
            diff > 0 ->
                "Variación muestral positiva temporal (p = ${String.format("%.3f", pVal)}). No garantiza ventaja futura (0 ac.: ${String.format("%.1f%%", zeroHitPct)}). $ruedaLine"
            else ->
                "Variación muestral negativa temporal (p = ${String.format("%.3f", pVal)}): normal dentro del ruido estadístico (0 ac.: ${String.format("%.1f%%", zeroHitPct)}). $ruedaLine"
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
            conclusionHonesta = conclusion,
            ceroAciertosPct = zeroHitPct,
            cruzadosEvaluados = hasCrossGame
        )
    }
}
