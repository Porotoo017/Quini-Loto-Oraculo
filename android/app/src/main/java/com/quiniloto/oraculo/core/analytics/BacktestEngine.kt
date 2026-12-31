package com.quiniloto.oraculo.core.analytics

import com.quiniloto.oraculo.core.model.BacktestHorizonStat
import com.quiniloto.oraculo.core.model.BacktestPoint
import com.quiniloto.oraculo.core.model.ConvergencePoint
import com.quiniloto.oraculo.core.model.MonteCarloBenchmark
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
            val horizontes = computeHorizons(draws, byConc, poolSize)
        val mcBench = runMonteCarloBenchmark3Plus(
            obs3Count = wheel3Any3,
            totalDraws = countToEval,
            poolSize = poolSize,
            replicas = 10_000,
            seed = 202607L + countToEval.toLong()
        )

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

        val countToEval = min(evalCount.coerceIn(20, 2000), draws.size - 25)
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
        var wheel3Any3 = 0
        var hitsDynReg = 0
        var hitsGated3 = 0
        val regNames = 6
        val llHist = Array(regNames) { ArrayDeque<Double>() }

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

            // Ensamble Dinámico por Régimen (ventana 50, zero-gate si LogLoss > teórico)
            val regArr = arrayOf(sFreq, sRec, sPair, sMk, sMom, sEwma)
            val regW = DoubleArray(regNames)
            if (llHist[0].size >= 15) {
                for (mi in 0 until regNames) {
                    val ml = llHist[mi].average()
                    regW[mi] = if (ml > llTheo + 1e-6) 0.0 else exp((llTheo - ml) * 400.0)
                }
            }
            val rwSum = regW.sum()
            if (rwSum <= 0.0) {
                regW[0] = 1.0 / 3.0; regW[1] = 1.0 / 3.0; regW[2] = 1.0 / 3.0
            } else {
                for (mi in 0 until regNames) regW[mi] /= rwSum
            }
            val sDyn = DoubleArray(poolSize) { v ->
                var acc = 0.0
                for (mi in 0 until regNames) acc += regW[mi] * regArr[mi][v]
                acc
            }
            val sGated = DoubleArray(poolSize) { v -> (sFreq[v] + sRec[v] + sPair[v]) / 3.0 }
            hitsDynReg += top6Hits(sDyn)
            hitsGated3 += top6Hits(sGated)

            // Actualizar historial rolling de Log-Loss (después de predecir -> cero fuga)
            for (mi in 0 until regNames) {
                val arr = regArr[mi]
                val mA = arr.average()
                var ls = 0.0
                for (v in 0 until poolSize) {
                    val ph = (pBase + (arr[v] - mA) * 0.03).coerceIn(0.02, 0.40)
                    val y = if (v in actualSet) 1.0 else 0.0
                    ls += -(y * ln(ph) + (1.0 - y) * ln(1.0 - ph))
                }
                val dq = llHist[mi]
                dq.addLast(ls / poolSize)
                if (dq.size > 50) dq.removeFirst()
            }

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
            if (maxWb >= 3) wheel3Any3++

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
            add(MethodBacktestStat("DynReg(50) L2", hitsDynReg.toDouble() / countToEval, hitsDynReg.toDouble() / countToEval - theoryMean))
            add(MethodBacktestStat("Gated3 (sin sub-azar)", hitsGated3.toDouble() / countToEval, hitsGated3.toDouble() / countToEval - theoryMean))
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
            cruzadosEvaluados = hasCrossGame,
            horizontes = horizontes,
            monteCarloBench = mcBench
        )
    }

    private fun computeHorizons(
        draws: List<SorteoLotto>,
        byConc: Map<Int, List<SorteoLotto>>,
        poolSize: Int
    ): List<BacktestHorizonStat> {
        val candidates = listOf(150, 500, 1000, 2000)
        val pBase = 6.0 / poolSize
        val theoryMean = expectedHits(poolSize)
        val maxAvail = draws.size - 30
        if (maxAvail < 40) return emptyList()

        val targets = candidates.filter { it <= maxAvail }.toMutableList()
        if (maxAvail > 150 && (targets.isEmpty() || targets.last() < maxAvail - 80)) {
            targets.add(maxAvail)
        }
        val out = ArrayList<BacktestHorizonStat>(targets.size)
        for (reqW in targets) {
            val startIdx = draws.size - reqW
            val freq = IntArray(poolSize)
            val lastSeen = IntArray(poolSize) { -1 }
            val pairG = Array(poolSize) { IntArray(poolSize) }
            val seenC = HashSet<Int>()
            val gapAvg = poolSize / 6.0

            fun ing(c: Int) {
                if (!seenC.add(c)) return
                for (cd in byConc[c].orEmpty()) {
                    val ns = cd.numeros
                    for (i in 0 until 6) for (j in i + 1 until 6) {
                        pairG[ns[i]][ns[j]]++; pairG[ns[j]][ns[i]]++
                    }
                }
            }
            for (t in 0 until startIdx) {
                for (v in draws[t].numeros) { freq[v]++; lastSeen[v] = t }
                ing(draws[t].concurso)
            }
            var sumH = 0
            var brSum = 0.0
            var llSum = 0.0
            for (t in startIdx until draws.size) {
                val prev = draws[t - 1].numeros
                val act = draws[t].numeros.toSet()
                val s = DoubleArray(poolSize) { v ->
                    val f = ((freq[v] + 2.0) / (t * 6.0 + 2.0 * poolSize)) * 6.0
                    val g = if (lastSeen[v] >= 0) (t - 1 - lastSeen[v]) / gapAvg else 1.2
                    val r = 1.0 - exp(-g * 0.85)
                    var pc = 0.0
                    for (a in prev) if (a != v) pc += pairG[a][v]
                    val pp = (pc / max(1.0, t * 4.0)).coerceIn(0.0, 1.0)
                    (f + r + pp) / 3.0
                }
                sumH += (0 until poolSize).sortedByDescending { s[it] }.take(6).count { it in act }
                val mA = s.average()
                for (v in 0 until poolSize) {
                    val ph = (pBase + (s[v] - mA) * 0.03).coerceIn(0.02, 0.40)
                    val y = if (v in act) 1.0 else 0.0
                    brSum += (ph - y) * (ph - y)
                    llSum += -(y * ln(ph) + (1.0 - y) * ln(1.0 - ph))
                }
                for (v in draws[t].numeros) { freq[v]++; lastSeen[v] = t }
                ing(draws[t].concurso)
            }
            val avg = sumH.toDouble() / reqW
            val se = sqrt(hypergeomVariance(poolSize) / reqW)
            val z = (avg - theoryMean) / se
            val pVal = (2.0 * (1.0 - normalCdf(abs(z)))).coerceIn(0.0, 1.0)
            val denom = (reqW * poolSize).toDouble()
            val verdict = when {
                pVal < 0.05 && reqW < 500 -> "Posible overfit (validar N≥1000)"
                pVal < 0.05 -> "Señal p<0.05 (auditar)"
                else -> "Consistente con azar"
            }
            out.add(
                BacktestHorizonStat(
                    ventanaSolicitada = reqW,
                    sorteosEvaluados = reqW,
                    promedioObs = avg,
                    diffVsAzar = avg - theoryMean,
                    ci95Low = (avg - 1.96 * se).coerceAtLeast(0.0),
                    ci95High = (avg + 1.96 * se).coerceAtMost(6.0),
                    pValor = pVal,
                    brierObs = brSum / denom,
                    logLossObs = llSum / denom,
                    veredicto = verdict
                )
            )
        }
        return out
    }

    /**
     * Simulación Monte Carlo de 10.000 réplicas comparando la tasa observada de 3+ aciertos
     * en la Rueda 3×6 frente a 10.000 muestras aleatorias hipergeométricas exactas.
     */
    fun runMonteCarloBenchmark3Plus(
        obs3Count: Int,
        totalDraws: Int,
        poolSize: Int,
        replicas: Int = 10_000,
        seed: Long = 202607L
    ): MonteCarloBenchmark {
        var rng = seed
        fun nextDouble(): Double {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return ((rng ushr 11) and 0x1FFFFFFFFFFFFFL).toDouble() / 9007199254740992.0
        }
        fun nextInt(bound: Int): Int {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return ((rng ushr 33).toInt() and 0x7FFFFFFF) % bound
        }
        // Estimar probabilidad exacta de max>=3 en 3 boletas disjuntas de 6 (6/46 -> ~6.7%)
        val m0 = (0 until 6).fold(0L) { a, v -> a or (1L shl v) }
        val m1 = (6 until 12).fold(0L) { a, v -> a or (1L shl v) }
        val m2 = (12 until 18).fold(0L) { a, v -> a or (1L shl v) }
        val estSamples = 8000
        val used = IntArray(poolSize)
        var stamp = 1
        var hit3Est = 0
        for (i in 0 until estSamples) {
            stamp++
            var mask = 0L; var p = 0
            while (p < 6) {
                val x = nextInt(poolSize)
                if (used[x] != stamp) { used[x] = stamp; mask = mask or (1L shl x); p++ }
            }
            val mx = max(
                java.lang.Long.bitCount(mask and m0),
                max(java.lang.Long.bitCount(mask and m1), java.lang.Long.bitCount(mask and m2))
            )
            if (mx >= 3) hit3Est++
        }
        val p3 = (hit3Est.toDouble() / estSamples).coerceIn(0.01, 0.25)

        // 10.000 réplicas binomiales exactas usando CDF Poisson-Normal/exacta vía suma de Bernoullis?
        // Usamos CDF binomial exacta precomputada (O(1) por réplica con búsqueda binaria)
        val n = max(1, totalDraws)
        val mean = n * p3
        val sd = sqrt(max(1e-6, n * p3 * (1.0 - p3)))
        val maxK = min(n, (mean + 6.0 * sd).toInt() + 4)
        val cdf = DoubleArray(maxK + 1)
        var logPmf = n * ln(1.0 - p3)
        var acc = exp(logPmf)
        cdf[0] = acc
        val ratio = p3 / (1.0 - p3)
        for (k in 1..maxK) {
            logPmf += ln((n - k + 1).toDouble() / k.toDouble()) + ln(ratio)
            acc += exp(logPmf)
            cdf[k] = acc.coerceAtMost(1.0)
        }
        var leCount = 0
        for (r in 0 until replicas) {
            val u = nextDouble()
            var lo = 0; var hi = maxK
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (cdf[mid] < u) lo = mid + 1 else hi = mid
            }
            if (lo <= obs3Count) leCount++
        }
        val pct = (leCount * 100.0) / replicas
        return MonteCarloBenchmark(
            replicas = replicas,
            aciertos3PlusObs = obs3Count,
            totalSorteos = n,
            tasa3PlusObsPct = (obs3Count * 100.0) / n,
            tasa3PlusAzarPct = p3 * 100.0,
            percentilMc = pct,
            superaP95 = pct >= 95.0
        )
    }

    /**
     * Curva de Convergencia (N = 1..maxTickets boletas) para UI/UX de puntería.
     * Soporta modo Disjunta (cero repetición) y Núcleo-1 (Top-1 en 100% de las boletas).
     */
    fun computeConvergenceCurve(
        maxTickets: Int = 7,
        poolSize: Int = 46,
        coreAnchored: Boolean = false,
        samples: Int = 6000,
        seed: Long = 202612L
    ): List<ConvergencePoint> {
        val out = ArrayList<ConvergencePoint>(maxTickets)
        var rng = seed
        fun nextInt(bound: Int): Int {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return ((rng ushr 33).toInt() and 0x7FFFFFFF) % bound
        }
        // Pre-generar sorteos aleatorios determinísticos
        val draws = LongArray(samples)
        val used = IntArray(poolSize)
        var stamp = 1
        for (i in 0 until samples) {
            stamp++
            var mask = 0L; var p = 0
            while (p < 6) {
                val x = nextInt(poolSize)
                if (used[x] != stamp) { used[x] = stamp; mask = mask or (1L shl x); p++ }
            }
            draws[i] = mask
        }

        for (k in 1..maxTickets) {
            val tMasks = LongArray(k) { bi ->
                if (!coreAnchored) {
                    var m = 0L
                    for (j in 0 until 6) m = m or (1L shl ((bi * 6 + j) % poolSize))
                    m
                } else {
                    var m = 1L // #0 en 100% de las boletas
                    for (j in 0 until 5) m = m or (1L shl ((1 + bi * 5 + j) % poolSize))
                    m
                }
            }
            var c1 = 0; var c2 = 0; var c3 = 0
            var tot = 0
            for (d in draws) {
                var mx = 0
                for (tm in tMasks) {
                    val h = java.lang.Long.bitCount(d and tm)
                    tot += h
                    if (h > mx) mx = h
                }
                if (mx >= 1) c1++
                if (mx >= 2) c2++
                if (mx >= 3) c3++
            }
            out.add(
                ConvergencePoint(
                    boletas = k,
                    probUnoMasPct = c1 * 100.0 / samples,
                    probDosMasPct = c2 * 100.0 / samples,
                    probTresMasPct = c3 * 100.0 / samples,
                    expectedTotal = tot.toDouble() / samples
                )
            )
        }
        return out
    }
}
