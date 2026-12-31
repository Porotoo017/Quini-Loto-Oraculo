package com.quiniloto.oraculo.core.analytics

import com.quiniloto.oraculo.core.model.AnalisisOraculoResult
import com.quiniloto.oraculo.core.model.AntiPopularFilterResult
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.JugadaSugerida
import com.quiniloto.oraculo.core.model.MetodoScoring
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.NumeroScore
import com.quiniloto.oraculo.core.model.RegimeEngineStat
import com.quiniloto.oraculo.core.model.SorteoLotto
import com.quiniloto.oraculo.core.model.WheelSuite
import com.quiniloto.oraculo.core.model.TipoJugadaSugerida
import com.quiniloto.oraculo.core.model.binomial
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Motor estadístico v2.2.0 Francotirador de 12 métodos con cruces multi-modalidad, cruce Q6↔Loto causal y stacking sin fuga.
 * Mejoras v2:
 * - Markov multi-lag (t-1 + t-2) con señal cruzada entre las 4 modalidades del mismo juego.
 * - Red Neuronal MLP (7->10->1) con estandarización z-score, momentum, cosine LR decay y L2.
 * - Random Forest de 100 árboles reales de profundidad 2 (interacciones entre features).
 * - Algoritmo Genético evaluado causalmente por log-loss regularizado (anti-overfitting).
 * - Stacking con regresión logística regularizada (L2) ajustada sobre pasos temporales reales.
 * - Optimizador "Óptima" con balance estadístico + índice anti-crowding (menor reparto de pozo).
 *
 * REGLA INQUEBRANTABLE: NO predice el azar ni garantiza premios (6/46 = 1 en 9.366.819).
 */
object OraculoScoringEngine {

    private fun sigmoid(x: Double): Double = 1.0 / (1.0 + exp(-x.coerceIn(-20.0, 20.0)))
    private fun tanh(x: Double): Double = kotlin.math.tanh(x.coerceIn(-15.0, 15.0))

    private fun normalizeMinMax(arr: DoubleArray): DoubleArray {
        var mn = Double.POSITIVE_INFINITY
        var mx = Double.NEGATIVE_INFINITY
        for (v in arr) {
            if (v < mn) mn = v
            if (v > mx) mx = v
        }
        val span = mx - mn
        if (span < 1e-12) return DoubleArray(arr.size) { 0.5 }
        return DoubleArray(arr.size) { ((arr[it] - mn) / span).coerceIn(0.0, 1.0) }
    }

    private fun normalizeWeights(raw: Map<MetodoScoring, Double>): Map<MetodoScoring, Double> {
        val cleaned = MetodoScoring.entries.associateWith { (raw[it] ?: it.defaultWeight).coerceAtLeast(0.0) }
        val sum = cleaned.values.sum()
        return if (sum < 1e-9) {
            MetodoScoring.entries.associateWith { 1.0 / MetodoScoring.entries.size }
        } else {
            cleaned.mapValues { it.value / sum }
        }
    }

    fun analyze(
        allDrawsForGame: List<SorteoLotto>,
        juego: JuegoLotto,
        modalidad: ModalidadLotto,
        weightsInput: Map<MetodoScoring, Double>,
        soloEraActualLoto: Boolean = true,
        monteCarloSamples: Int = 100_000,
        crossGameDraws: List<SorteoLotto> = emptyList(),
        filtroAntiPopular: Boolean = true
    ): AnalisisOraculoResult {
        val t0 = System.currentTimeMillis()
        val poolSize = 46

        val filteredAll = allDrawsForGame
            .filter { d ->
                d.juego == juego &&
                    (juego != JuegoLotto.LOTO || !soloEraActualLoto || d.concurso >= 3511) &&
                    d.numeros.size == 6 &&
                    d.numeros.all { it in 0 until poolSize }
            }
            .sortedWith(compareBy<SorteoLotto> { it.concurso }.thenBy { it.modalidad.ordinal })

        val modDraws = filteredAll.filter { it.modalidad == modalidad }
        val workingDraws = if (modDraws.size >= 20) modDraws else filteredAll
        val nMod = workingDraws.size
        val nAll = filteredAll.size

        if (nMod == 0) {
            val emptyRank = (0 until poolSize).map { n ->
                NumeroScore(n, 0.5, MetodoScoring.entries.associateWith { 0.5 }, 0, 0, 0, 0.0, 0.0)
            }
            val emptyPlay = buildJugada(TipoJugadaSugerida.SIMPLE, (0..5).toList(), null, emptyRank, "Sin sorteos disponibles.")
            return AnalisisOraculoResult(
                juego = juego, modalidad = modalidad, poolSize = poolSize,
                totalSorteosAnalizados = 0, fechaDesde = "--", fechaHasta = "--",
                ultimoSorteo = null, ranking = emptyRank,
                sugerenciaSimple = emptyPlay, sugerenciaOptima = emptyPlay,
                multiples = emptyList(),
                pesosUsados = normalizeWeights(weightsInput),
                pesosGeneticosOptimizados = normalizeWeights(weightsInput),
                plusRanking = emptyList(),
                regimenStats = regimeStats,
            ruedasSuite = ruedasSuite,
            filtroOptima = filtroOptima,
            duracionMs = System.currentTimeMillis() - t0
            )
        }

        val freqMod = IntArray(poolSize)
        val freqGlobal = IntArray(poolSize)
        val ewmaMod = DoubleArray(poolSize)
        val ewmaFast = DoubleArray(poolSize)
        val lastIdx = IntArray(poolSize) { -1 }
        val gapsList = Array(poolSize) { ArrayList<Int>() }
        val prevSeen = IntArray(poolSize) { -1 }

        val decay = exp(-0.015) // decaimiento lento (~67 sorteos)
        val decayFast = exp(-0.048) // decaimiento corto (~21 sorteos)
        for (d in filteredAll) {
            for (v in d.numeros) freqGlobal[v]++
        }

        for (t in 0 until nMod) {
            for (v in 0 until poolSize) {
                ewmaMod[v] *= decay
                ewmaFast[v] *= decayFast
            }
            for (v in workingDraws[t].numeros) {
                freqMod[v]++
                ewmaMod[v] += 1.0
                ewmaFast[v] += 1.0
                lastIdx[v] = t
                if (prevSeen[v] >= 0) gapsList[v].add(t - prevSeen[v])
                prevSeen[v] = t
            }
        }

        val lastDraw = workingDraws.last()
        val prev2Draw = if (nMod >= 2) workingDraws[nMod - 2] else null
        val expectedProb = 6.0 / poolSize
        val expectedGap = poolSize / 6.0

        // --- Método 1: Frecuencia histórica (Bayes-Laplace + EWMA suave) ---
        val ewmaSum = ewmaMod.sum().coerceAtLeast(1.0)
        val ewmaFastSum = ewmaFast.sum().coerceAtLeast(1.0)
        val m1Raw = DoubleArray(poolSize) { v ->
            val pMod = (freqMod[v] + 2.0) / (nMod * 6.0 + 2.0 * poolSize)
            val pGlb = (freqGlobal[v] + 2.0) / (max(1, nAll) * 6.0 + 2.0 * poolSize)
            val pEwma = 0.62 * (ewmaMod[v] / ewmaSum) + 0.38 * (ewmaFast[v] / ewmaFastSum)
            0.42 * pMod + 0.36 * pGlb + 0.22 * pEwma
        }
        val m1 = normalizeMinMax(m1Raw)

        // --- Método 2: Recencia / supervivencia (atraso relativo con saturación Weibull suave) ---
        val atrasos = IntArray(poolSize) { v -> if (lastIdx[v] >= 0) (nMod - 1) - lastIdx[v] else nMod }
        val m2Raw = DoubleArray(poolSize) { v ->
            val ratio = atrasos[v] / expectedGap
            1.0 - exp(-(ratio * ratio * 0.45 + ratio * 0.55) * 0.85)
        }
        val m2 = normalizeMinMax(m2Raw)

        // --- Método 3: Cadena de Markov multi-lag (lag 1 + lag 2 + cruzada entre modalidades) ---
        val trans1 = Array(poolSize) { DoubleArray(poolSize) { 0.08 } }
        val from1 = DoubleArray(poolSize) { 0.08 * poolSize }
        val trans2 = Array(poolSize) { DoubleArray(poolSize) { 0.05 } }
        val from2 = DoubleArray(poolSize) { 0.05 * poolSize }
        for (t in 1 until nMod) {
            val p1 = workingDraws[t - 1].numeros
            val cur = workingDraws[t].numeros
            for (a in p1) {
                from1[a] += 6.0
                for (b in cur) trans1[a][b] += 1.0
            }
            if (t >= 2) {
                val p2 = workingDraws[t - 2].numeros
                for (a in p2) {
                    from2[a] += 6.0
                    for (b in cur) trans2[a][b] += 1.0
                }
            }
        }
        // Transición cruzada (concurso k-1 de cualquier modalidad -> concurso k de la modalidad objetivo)
        val byConc = filteredAll.groupBy { it.concurso }
        val concSorted = byConc.keys.sorted()
        val transCross = Array(poolSize) { DoubleArray(poolSize) { 0.04 } }
        val fromCross = DoubleArray(poolSize) { 0.04 * poolSize }
        for (ci in 1 until concSorted.size) {
            val prevPool = byConc[concSorted[ci - 1]] ?: continue
            val currMod = byConc[concSorted[ci]]?.firstOrNull { it.modalidad == modalidad } ?: continue
            for (pd in prevPool) {
                for (a in pd.numeros) {
                    fromCross[a] += 6.0
                    for (b in currMod.numeros) transCross[a][b] += 1.0
                }
            }
        }
        val latestCrossNums = byConc[lastDraw.concurso]?.flatMap { it.numeros }?.distinct() ?: lastDraw.numeros
        val m3Raw = DoubleArray(poolSize) { v ->
            var s1 = 0.0
            for (a in lastDraw.numeros) s1 += trans1[a][v] / max(1.0, from1[a])
            s1 /= 6.0

            var s2 = 0.0
            if (prev2Draw != null) {
                for (a in prev2Draw.numeros) s2 += trans2[a][v] / max(1.0, from2[a])
                s2 /= 6.0
            } else s2 = s1

            var sc = 0.0
            for (a in latestCrossNums) sc += transCross[a][v] / max(1.0, fromCross[a])
            sc /= max(1, latestCrossNums.size)

            0.50 * s1 + 0.20 * s2 + 0.30 * sc
        }
        val m3 = normalizeMinMax(m3Raw)

        // --- Método 4: Patrones v2.2 (lift PMI de pares y tríos cruzando las 4 modalidades del juego) ---
        val pairCount = Array(poolSize) { IntArray(poolSize) }
        val pairGlobal = Array(poolSize) { IntArray(poolSize) }
        for (d in workingDraws) {
            val ns = d.numeros
            for (i in 0 until 6) {
                for (j in i + 1 until 6) {
                    pairCount[ns[i]][ns[j]]++
                    pairCount[ns[j]][ns[i]]++
                }
            }
        }
        val triadHit = IntArray(poolSize)
        val lastNumsSet = lastDraw.numeros.toSet()
        for (d in filteredAll) {
            val ns = d.numeros
            var overlapLast = 0
            for (i in 0 until 6) {
                if (ns[i] in lastNumsSet) overlapLast++
                for (j in i + 1 until 6) {
                    pairGlobal[ns[i]][ns[j]]++
                    pairGlobal[ns[j]][ns[i]]++
                }
            }
            if (overlapLast >= 2) {
                for (nv in ns) triadHit[nv]++
            }
        }
        val nGlbDen = max(1, nAll)
        val m4Raw = DoubleArray(poolSize) { v ->
            var lastLift = 0.0
            val pV = (freqMod[v] + 1.0) / (nMod + 2.0)
            val pVG = (freqGlobal[v] + 1.0) / (nGlbDen + 2.0)
            for (a in lastDraw.numeros) {
                if (a == v) continue
                val pA = (freqMod[a] + 1.0) / (nMod + 2.0)
                val pAV = (pairCount[a][v] + 0.5) / (nMod + 1.0)
                val liftMod = ln(pAV / max(1e-6, pA * pV * 0.85))
                val pAG = (pairGlobal[a][v] + 0.8) / (nGlbDen + 1.6)
                val pA0 = (freqGlobal[a] + 1.0) / (nGlbDen + 2.0)
                val liftGlb = ln(pAG / max(1e-6, pA0 * pVG * 0.85))
                lastLift += 0.45 * liftMod + 0.55 * liftGlb
            }
            val topPairs = IntArray(4)
            for (b in 0 until poolSize) {
                if (b == v) continue
                val c = pairGlobal[v][b]
                if (c > topPairs[0]) { topPairs[3] = topPairs[2]; topPairs[2] = topPairs[1]; topPairs[1] = topPairs[0]; topPairs[0] = c }
                else if (c > topPairs[1]) { topPairs[3] = topPairs[2]; topPairs[2] = topPairs[1]; topPairs[1] = c }
                else if (c > topPairs[2]) { topPairs[3] = topPairs[2]; topPairs[2] = c }
                else if (c > topPairs[3]) { topPairs[3] = c }
            }
            val topAvg = topPairs.average() / max(1.0, nGlbDen * 0.05)
            val triadScore = sigmoid((triadHit[v].toDouble() / max(1.0, nGlbDen * 0.02)) - 0.5)
            0.42 * sigmoid(lastLift / 3.0) + 0.36 * sigmoid(topAvg - 0.5) + 0.22 * triadScore
        }
        val m4 = normalizeMinMax(m4Raw)

        // --- Método 5: Monte Carlo (100.000 sorteos con shrinkage empírico hacia uniforme) ---
        val mcWeights = DoubleArray(poolSize) { v ->
            val pEmp = (freqMod[v] + 4.0) / (nMod * 6.0 + 4.0 * poolSize)
            val pEwma = ewmaMod[v] / ewmaSum
            0.55 * pEmp + 0.25 * pEwma + 0.20 * (1.0 / poolSize)
        }
        val m5 = runMonteCarlo(mcWeights, poolSize, monteCarloSamples, seed = nMod.toLong() * 131L + lastDraw.concurso.toLong())

        // --- Método 6: Dispersión (z-score hipergeométrico exacto) ---
        val expectedMean = nMod * expectedProb
        val std = sqrt(max(1e-6, nMod * expectedProb * (1.0 - expectedProb)))
        val zScores = DoubleArray(poolSize) { v -> (freqMod[v] - expectedMean) / std }
        val m6 = normalizeMinMax(DoubleArray(poolSize) { v -> sigmoid(-0.42 * zScores[v]) })

        // --- Método 7: Momentum multi-ventana (25 vs 90 vs global) ---
        val wShort = min(25, max(8, nMod / 5))
        val wMid = min(90, max(wShort + 1, nMod / 2))
        val shortCnt = IntArray(poolSize)
        val midCnt = IntArray(poolSize)
        for (t in (nMod - wShort) until nMod) for (v in workingDraws[t].numeros) shortCnt[v]++
        for (t in (nMod - wMid) until nMod) for (v in workingDraws[t].numeros) midCnt[v]++
        val momentumDeltas = DoubleArray(poolSize) { v ->
            val rShort = shortCnt[v].toDouble() / wShort
            val rMid = midCnt[v].toDouble() / wMid
            val rAll = freqMod[v].toDouble() / max(1, nMod)
            0.65 * (rShort - rMid) + 0.35 * (rShort - rAll)
        }
        val m7 = normalizeMinMax(DoubleArray(poolSize) { v -> sigmoid(momentumDeltas[v] * 11.0) })

        // --- Método 8: Entropía contextual de Shannon sobre intervalos ---
        val m8 = normalizeMinMax(DoubleArray(poolSize) { v ->
            val gaps = gapsList[v]
            if (gaps.size < 5) return@DoubleArray 0.5
            val bins = IntArray(6)
            for (g in gaps) {
                val b = when {
                    g <= 2 -> 0
                    g <= 5 -> 1
                    g <= 8 -> 2
                    g <= 12 -> 3
                    g <= 18 -> 4
                    else -> 5
                }
                bins[b]++
            }
            val tot = gaps.size.toDouble()
            var h = 0.0
            for (c in bins) if (c > 0) { val p = c / tot; h -= p * ln(p) }
            1.0 - (h / ln(6.0))
        })

        // --- Dataset temporal causal (7 features) para MLP, Random Forest (depth-2), AG y Stacking ---
        val trainStart = max(25, nMod - 160)
        val featSamples = ArrayList<DoubleArray>()
        val labelSamples = ArrayList<Double>()
        val runFreq = IntArray(poolSize)
        val runLast = IntArray(poolSize) { -1 }
        val runShort = IntArray(poolSize)
        val runEwma = DoubleArray(poolSize)
        val drawQueue = ArrayList<List<Int>>(30)

        for (t in 0 until nMod) {
            val draw = workingDraws[t]
            if (t >= trainStart && t < nMod - 1) {
                val nextSet = BooleanArray(poolSize)
                for (nv in workingDraws[t + 1].numeros) nextSet[nv] = true
                for (v in workingDraws[t + 1].numeros) {
                    featSamples.add(buildFeatureVector7(v, t, runFreq, runLast, runShort, runEwma, poolSize))
                    labelSamples.add(1.0)
                }
                var negAdded = 0
                var probe = (t * 19 + 5) % poolSize
                while (negAdded < 6) {
                    if (!nextSet[probe]) {
                        featSamples.add(buildFeatureVector7(probe, t, runFreq, runLast, runShort, runEwma, poolSize))
                        labelSamples.add(0.0)
                        negAdded++
                    }
                    probe = (probe + 11) % poolSize
                }
            }
            for (v in 0 until poolSize) runEwma[v] *= 0.96
            for (v in draw.numeros) {
                runFreq[v]++
                runLast[v] = t
                runShort[v]++
                runEwma[v] += 1.0
            }
            drawQueue.add(draw.numeros)
            if (drawQueue.size > 25) {
                val old = drawQueue.removeAt(0)
                for (v in old) runShort[v]--
            }
        }

        val currentFeatures = Array(poolSize) { v ->
            buildFeatureVector7(v, max(1, nMod - 1), runFreq, runLast, runShort, runEwma, poolSize)
        }

        // Estandarización z-score ajustada solo sobre features de entrenamiento
        val fMean = DoubleArray(7)
        val fStd = DoubleArray(7) { 1.0 }
        if (featSamples.isNotEmpty()) {
            for (x in featSamples) for (k in 0 until 7) fMean[k] += x[k]
            for (k in 0 until 7) fMean[k] /= featSamples.size
            val varArr = DoubleArray(7)
            for (x in featSamples) for (k in 0 until 7) { val d = x[k] - fMean[k]; varArr[k] += d * d }
            for (k in 0 until 7) fStd[k] = sqrt(varArr[k] / max(1, featSamples.size)).coerceAtLeast(1e-4)
        }
        val stdTrain = featSamples.map { x -> DoubleArray(7) { k -> ((x[k] - fMean[k]) / fStd[k]).coerceIn(-3.5, 3.5) } }
        val stdCurr = Array(poolSize) { v -> DoubleArray(7) { k -> ((currentFeatures[v][k] - fMean[k]) / fStd[k]).coerceIn(-3.5, 3.5) } }

        // --- Método 9: MLP 7 -> 10 -> 1 con momentum, cosine LR decay y L2 ---
        val m9 = runTemporalMlpV2(stdTrain, labelSamples, stdCurr, seed = 202609L)

        // --- Método 10: Random Forest de 100 árboles reales de profundidad 2 ---
        val m10 = runTemporalRandomForestDepth2(stdTrain, labelSamples, stdCurr, numTrees = 100, seed = 202610L)

        // --- Método 11: Algoritmo Genético causal optimizado por log-loss regularizado ---
        val baseScores = arrayOf(m1, m2, m3, m4, m5, m6, m7, m8, m9, m10)
        val geneticWeightsArr = runGeneticLogLossSearch(workingDraws, poolSize, seed = 202611L)
        val m11 = normalizeMinMax(DoubleArray(poolSize) { v ->
            var s = 0.0
            for (k in 0 until 10) s += baseScores[k][v] * geneticWeightsArr[k]
            s
        })

        // --- Método 12: Stacking causal (cero fuga in-sample) sobre las 4 familias independientes ---
        val all11 = arrayOf(m1, m2, m3, m4, m5, m6, m7, m8, m9, m10, m11)
        val metaFamW = fitCausalFamilyStackingWeights(workingDraws, poolSize)
        val famStat = DoubleArray(poolSize) { (m1[it] + m5[it] + m6[it]) / 3.0 }
        val famTemp = DoubleArray(poolSize) { (m2[it] + m7[it] + m8[it]) / 3.0 }
        val famRel = DoubleArray(poolSize) { (m3[it] + m4[it]) / 2.0 }
        val famMl = DoubleArray(poolSize) { (m9[it] + m10[it] + m11[it]) / 3.0 }
        val m12 = normalizeMinMax(DoubleArray(poolSize) { v ->
            val z = metaFamW[0] * (famStat[v] - 0.5) +
                metaFamW[1] * (famTemp[v] - 0.5) +
                metaFamW[2] * (famRel[v] - 0.5) +
                metaFamW[3] * (famMl[v] - 0.5)
            sigmoid(z * 2.4)
        })

        val methodArrays: Map<MetodoScoring, DoubleArray> = mapOf(
            MetodoScoring.FRECUENCIA to m1,
            MetodoScoring.RECENCIA to m2,
            MetodoScoring.MARKOV to m3,
            MetodoScoring.PATRONES to m4,
            MetodoScoring.MONTE_CARLO to m5,
            MetodoScoring.DISPERSION to m6,
            MetodoScoring.MOMENTUM to m7,
            MetodoScoring.ENTROPIA to m8,
            MetodoScoring.MLP to m9,
            MetodoScoring.RANDOM_FOREST to m10,
            MetodoScoring.GENETICO to m11,
            MetodoScoring.STACKING to m12
        )

        val agreementCounts = IntArray(poolSize)
        for ((_, arr) in methodArrays) {
            val top12 = (0 until poolSize).sortedByDescending { arr[it] }.take(12)
            for (n in top12) agreementCounts[n]++
        }

        // --- v2.1.0: Consenso de 4 familias independientes + Estabilidad multi-ventana (120 / 300 / Todo) ---
        val famStatsTop = (0 until poolSize).sortedByDescending {
            (methodArrays[MetodoScoring.FRECUENCIA]!![it] + methodArrays[MetodoScoring.MONTE_CARLO]!![it] + methodArrays[MetodoScoring.DISPERSION]!![it]) / 3.0
        }.take(14).toSet()
        val famTempTop = (0 until poolSize).sortedByDescending {
            (methodArrays[MetodoScoring.RECENCIA]!![it] + methodArrays[MetodoScoring.MOMENTUM]!![it] + methodArrays[MetodoScoring.ENTROPIA]!![it]) / 3.0
        }.take(14).toSet()
        val famRelTop = (0 until poolSize).sortedByDescending {
            (methodArrays[MetodoScoring.MARKOV]!![it] + methodArrays[MetodoScoring.PATRONES]!![it]) / 2.0
        }.take(14).toSet()
        val famMlTop = (0 until poolSize).sortedByDescending {
            (methodArrays[MetodoScoring.MLP]!![it] + methodArrays[MetodoScoring.RANDOM_FOREST]!![it] + methodArrays[MetodoScoring.GENETICO]!![it] + methodArrays[MetodoScoring.STACKING]!![it]) / 4.0
        }.take(14).toSet()

        fun windowRate(win: Int): DoubleArray {
            val use = workingDraws.takeLast(min(win, nMod))
            val cnt = IntArray(poolSize)
            for (d in use) for (num in d.numeros) cnt[num]++
            val denom = max(1.0, use.size * 6.0 / poolSize)
            return DoubleArray(poolSize) { v -> cnt[v] / denom }
        }
        val wr120 = windowRate(120)
        val wr300 = windowRate(300)
        val wrAll = windowRate(nMod)
        val stabilityPctArr = DoubleArray(poolSize) { v ->
            val avg = (wr120[v] + wr300[v] + wrAll[v]) / 3.0
            val spread = (abs(wr120[v] - avg) + abs(wr300[v] - avg) + abs(wrAll[v] - avg)) / 3.0
            (100.0 - spread * 95.0).coerceIn(15.0, 99.0)
        }

        // Cruce causal entre juegos (Quini 6 ↔ Loto Plus): último sorteo previo del otro juego
        val otherDrawsValid = crossGameDraws.filter { d ->
            d.juego != juego &&
                d.fechaIso <= lastDraw.fechaIso &&
                d.numeros.size == 6 &&
                d.numeros.all { it in 0 until poolSize }
        }
        val otherLatestDate = otherDrawsValid.maxOfOrNull { it.fechaIso }
        val otherLatestDraws = if (otherLatestDate != null) otherDrawsValid.filter { it.fechaIso == otherLatestDate } else emptyList()
        val crossGameFreq = IntArray(poolSize)
        for (od in otherLatestDraws) for (nv in od.numeros) crossGameFreq[nv]++
        val crossGameRef = if (otherLatestDraws.isNotEmpty()) {
            (0 until poolSize)
                .filter { crossGameFreq[it] >= 1 }
                .sortedWith(compareByDescending<Int> { crossGameFreq[it] }.thenByDescending { m1[it] })
                .take(6)
                .sorted()
        } else emptyList()
        val crossGameSet = crossGameRef.toSet()

        val normWeights = normalizeWeights(weightsInput)
        val ranking = (0 until poolSize).map { v ->
            var ensemble = 0.0
            val perMethod = LinkedHashMap<MetodoScoring, Double>(12)
            for (m in MetodoScoring.entries) {
                val sv = methodArrays[m]!![v]
                perMethod[m] = sv
                ensemble += sv * (normWeights[m] ?: 0.0)
            }
            val famCount = (if (v in famStatsTop) 1 else 0) +
                (if (v in famTempTop) 1 else 0) +
                (if (v in famRelTop) 1 else 0) +
                (if (v in famMlTop) 1 else 0)
            // Ajuste conservador de estabilidad multi-ventana, consenso de 4 familias y cruce inter-juego (sin sobreajuste)
            val stabilityFactor = ((stabilityPctArr[v] - 50.0) / 100.0) * 0.032
            val consensusBoost = (famCount / 4.0 - 0.5) * 0.038
            val crossBoost = if (v in crossGameSet) 0.012 else 0.0
            val refinedScore = (ensemble + stabilityFactor + consensusBoost + crossBoost).coerceIn(0.0, 1.0)
            NumeroScore(
                numero = v,
                scoreEnsemble = refinedScore,
                scoresPorMetodo = perMethod,
                agreementCount = agreementCounts[v],
                frecuenciaTotal = freqMod[v],
                atrasoSorteos = atrasos[v],
                zScore = zScores[v],
                momentumDelta = momentumDeltas[v],
                consensoFamilias = famCount,
                estabilidadVentanasPct = stabilityPctArr[v]
            )
        }.sortedWith(
            compareByDescending<NumeroScore> { it.scoreEnsemble }
                .thenByDescending { it.consensoFamilias }
                .thenByDescending { it.agreementCount }
                .thenBy { it.numero }
        )

        val plusRanking = if (juego == JuegoLotto.LOTO) {
            // Deduplicar por concurso para no ponderar dos veces el mismo Número Plus
            val plusByConc = LinkedHashMap<Int, Int>()
            for (d in filteredAll) {
                val pv = d.numeroPlus
                if (pv != null && pv in 0..9) plusByConc[d.concurso] = pv
            }
            val plusSeq = plusByConc.entries.sortedBy { it.key }.map { it.value }
            val pCnt = IntArray(10)
            val pLast = IntArray(10) { -1 }
            val pTot = plusSeq.size
            for (idx in plusSeq.indices) {
                val pv = plusSeq[idx]
                pCnt[pv]++; pLast[pv] = idx
            }
            (0..9).map { p ->
                val pF = if (pTot > 0) (pCnt[p].toDouble() + 2.0) / (pTot + 20.0) else 0.1
                val gap = if (pLast[p] >= 0) (pTot - 1 - pLast[p]) / 10.0 else 1.0
                p to (0.68 * pF + 0.32 * (1.0 - exp(-gap * 0.6)))
            }.sortedByDescending { it.second }
        } else emptyList()

        val suggestedPlus = plusRanking.firstOrNull()?.first

        val simpleNums = ranking.take(6).map { it.numero }.sorted()
        val simplePlay = buildJugada(
            TipoJugadaSugerida.SIMPLE, simpleNums, suggestedPlus, ranking,
            "Los 6 números con mayor score ponderado del ensemble de 12 métodos."
        )

        val optimalNums = selectOptimalAntiCrowding6(ranking, poolSize, filtroAntiPopular)
        val optimalPlay = buildJugada(
            TipoJugadaSugerida.OPTIMA, optimalNums, suggestedPlus, ranking,
            "Selección Francotirador del Top 16: máximo consenso de 4 familias + estabilidad + balance estructural (par/impar, bajos/altos, decenas) + anti-crowding."
        )

        val multiples = listOf(
            TipoJugadaSugerida.MULTIPLE_7 to 7,
            TipoJugadaSugerida.MULTIPLE_8 to 8,
            TipoJugadaSugerida.MULTIPLE_9 to 9,
            TipoJugadaSugerida.MULTIPLE_10 to 10
        ).map { (tipo, k) ->
            val ns = ranking.take(k).map { it.numero }.sorted()
            val combos = binomial(k, 6).toInt()
            buildJugada(
                tipo, ns, suggestedPlus, ranking,
                "Cobertura ampliada de los Top $k del ranking ($combos combinaciones simples de 6)."
            )
        }

        val rueda3 = buildDisjointWheel3(ranking, suggestedPlus, poolSize)
        val regimeStats = computeDynamicRegimeStats(workingDraws, filteredAll, poolSize)
        val ruedasSuite = buildWheelSuite(ranking, suggestedPlus, poolSize)
        val filtroOptima = evaluateAntiPopularFilter(optimalNums)

        val baseEntries = MetodoScoring.entries.take(10)
        val genWeightsMap = LinkedHashMap<MetodoScoring, Double>(12)
        for (i in baseEntries.indices) genWeightsMap[baseEntries[i]] = geneticWeightsArr[i] * 0.86
        genWeightsMap[MetodoScoring.GENETICO] = 0.07
        genWeightsMap[MetodoScoring.STACKING] = 0.07

        return AnalisisOraculoResult(
            juego = juego,
            modalidad = modalidad,
            poolSize = poolSize,
            totalSorteosAnalizados = nMod,
            fechaDesde = workingDraws.first().fechaIso,
            fechaHasta = workingDraws.last().fechaIso,
            ultimoSorteo = lastDraw,
            ranking = ranking,
            sugerenciaSimple = simplePlay,
            sugerenciaOptima = optimalPlay,
            multiples = multiples,
            rueda3Boletas = rueda3,
            pesosUsados = normWeights,
            pesosGeneticosOptimizados = normalizeWeights(genWeightsMap),
            plusRanking = plusRanking,
            nucleoCaliente = ranking
                .sortedWith(
                    compareByDescending<NumeroScore> { it.consensoFamilias }
                        .thenByDescending { it.estabilidadVentanasPct }
                        .thenByDescending { it.scoreEnsemble }
                )
                .take(4)
                .map { it.numero }
                .sorted(),
            crossGameRef = crossGameRef,
            resumenCruces = buildString {
                append("4 modalidades (${nAll} reg.)")
                if (otherLatestDate != null && crossGameRef.isNotEmpty()) {
                    val otherName = if (juego == JuegoLotto.QUINI6) "Loto Plus" else "Quini 6"
                    append(" · Cruce $otherName (${otherLatestDate.take(10)}): ")
                    append(crossGameRef.joinToString("-") { it.toString().padStart(2, '0') })
                }
            },
            duracionMs = System.currentTimeMillis() - t0
        )
    }

    private fun buildFeatureVector7(
        v: Int,
        t: Int,
        runFreq: IntArray,
        runLast: IntArray,
        runShort: IntArray,
        runEwma: DoubleArray,
        poolSize: Int
    ): DoubleArray {
        val drawsSoFar = max(1, t)
        val fRate = (runFreq[v] / drawsSoFar.toDouble()) / (6.0 / poolSize) - 1.0
        val gap = if (runLast[v] >= 0) (t - runLast[v]).toDouble() else drawsSoFar.toDouble()
        val gapNorm = (gap / (poolSize / 6.0)).coerceIn(0.0, 4.0)
        val shortRate = (runShort[v] / min(25, drawsSoFar).toDouble()) / (6.0 / poolSize) - 1.0
        val ewmaRate = runEwma[v]
        val parity = if (v % 2 == 0) 1.0 else -1.0
        val decena = (v / 10).toDouble()
        val digitSum = ((v / 10) + (v % 10)).toDouble()
        return doubleArrayOf(fRate, gapNorm, shortRate, ewmaRate, parity, decena, digitSum)
    }

    private fun runMonteCarlo(weights: DoubleArray, poolSize: Int, samples: Int, seed: Long): DoubleArray {
        val counts = IntArray(poolSize)
        var s = seed xor 0x9E3779B97F4A7C15UL.toLong()
        fun nextDouble(): Double {
            s = s xor (s shl 13)
            s = s xor (s ushr 7)
            s = s xor (s shl 17)
            return ((s ushr 11) and 0x1FFFFFFFFFFFFFL).toDouble() / 9007199254740992.0
        }
        val used = IntArray(poolSize)
        var stamp = 1
        var totalW = 0.0
        for (w in weights) totalW += w
        for (iter in 0 until samples) {
            stamp++
            var picked = 0
            var remW = totalW
            while (picked < 6) {
                var r = nextDouble() * remW
                var idx = 0
                while (idx < poolSize) {
                    if (used[idx] != stamp) {
                        r -= weights[idx]
                        if (r <= 0.0) break
                    }
                    idx++
                }
                if (idx >= poolSize) {
                    idx = poolSize - 1
                    while (idx > 0 && used[idx] == stamp) idx--
                }
                used[idx] = stamp
                remW -= weights[idx]
                counts[idx]++
                picked++
            }
        }
        return normalizeMinMax(DoubleArray(poolSize) { counts[it].toDouble() })
    }

    private fun runTemporalMlpV2(
        features: List<DoubleArray>,
        labels: List<Double>,
        current: Array<DoubleArray>,
        seed: Long
    ): DoubleArray {
        if (features.size < 24) return DoubleArray(current.size) { 0.5 }
        val inDim = 7
        val hiddenDim = 10
        var rng = seed
        fun nextRand(): Double {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return (((rng ushr 33).toInt()) / 2147483648.0) - 0.5
        }
        val scale = sqrt(1.0 / inDim)
        val w1 = Array(hiddenDim) { DoubleArray(inDim) { nextRand() * scale } }
        val b1 = DoubleArray(hiddenDim)
        val w2 = DoubleArray(hiddenDim) { nextRand() * 0.4 }
        var b2 = 0.0

        val vw1 = Array(hiddenDim) { DoubleArray(inDim) }
        val vw2 = DoubleArray(hiddenDim)
        val h = DoubleArray(hiddenDim)
        val dh = DoubleArray(hiddenDim)

        val epochs = 5
        val baseLr = 0.03
        val momentum = 0.80
        val l2 = 0.008
        val n = features.size

        for (ep in 0 until epochs) {
            val lr = baseLr * (0.2 + 0.8 * 0.5 * (1.0 + cos(Math.PI * ep / epochs)))
            for (i in 0 until n) {
                val x = features[i]
                val y = labels[i]
                for (j in 0 until hiddenDim) {
                    var sum = b1[j]
                    for (k in 0 until inDim) sum += w1[j][k] * x[k]
                    h[j] = tanh(sum)
                }
                var outSum = b2
                for (j in 0 until hiddenDim) outSum += w2[j] * h[j]
                val err = sigmoid(outSum) - y

                for (j in 0 until hiddenDim) {
                    dh[j] = err * w2[j] * (1.0 - h[j] * h[j])
                    val grad2 = err * h[j] + l2 * w2[j]
                    vw2[j] = momentum * vw2[j] + lr * grad2
                    w2[j] -= vw2[j]
                }
                b2 -= lr * err
                for (j in 0 until hiddenDim) {
                    val g = dh[j]
                    for (k in 0 until inDim) {
                        val grad1 = g * x[k] + l2 * w1[j][k]
                        vw1[j][k] = momentum * vw1[j][k] + lr * grad1
                        w1[j][k] -= vw1[j][k]
                    }
                    b1[j] -= lr * g
                }
            }
        }

        return normalizeMinMax(DoubleArray(current.size) { v ->
            val x = current[v]
            var outSum = b2
            for (j in 0 until hiddenDim) {
                var sum = b1[j]
                for (k in 0 until inDim) sum += w1[j][k] * x[k]
                outSum += w2[j] * tanh(sum)
            }
            sigmoid(outSum)
        })
    }

    /**
     * Random Forest real de 100 árboles bootstrap de profundidad 2 (interacción entre 2 features).
     */
    private fun runTemporalRandomForestDepth2(
        features: List<DoubleArray>,
        labels: List<Double>,
        current: Array<DoubleArray>,
        numTrees: Int,
        seed: Long
    ): DoubleArray {
        val n = features.size
        if (n < 24) return DoubleArray(current.size) { 0.5 }
        val fDim = 7
        var rng = seed
        fun nextInt(bound: Int): Int {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return ((rng ushr 33).toInt() and 0x7FFFFFFF) % bound
        }

        val votes = DoubleArray(current.size)
        val sampleSize = min(n, 180)

        for (tree in 0 until numTrees) {
            val f1 = nextInt(fDim)
            var f2 = nextInt(fDim)
            if (f2 == f1) f2 = (f1 + 1) % fDim
            val t1 = features[nextInt(n)][f1]
            val t2 = features[nextInt(n)][f2]

            // 4 hojas (LL, LR, RL, RR) con suavizado de Laplace
            val pos = DoubleArray(4) { 1.0 }
            val tot = DoubleArray(4) { 2.0 }
            for (s in 0 until sampleSize) {
                val idx = nextInt(n)
                val x = features[idx]
                val leaf = (if (x[f1] <= t1) 0 else 2) + (if (x[f2] <= t2) 0 else 1)
                tot[leaf] += 1.0
                pos[leaf] += labels[idx]
            }
            val probs = DoubleArray(4) { pos[it] / tot[it] }
            for (v in current.indices) {
                val x = current[v]
                val leaf = (if (x[f1] <= t1) 0 else 2) + (if (x[f2] <= t2) 0 else 1)
                votes[v] += probs[leaf]
            }
        }
        return normalizeMinMax(DoubleArray(current.size) { votes[it] / numTrees })
    }

    /**
     * Algoritmo Genético causal optimizado por log-loss + regularización L2 hacia pesos uniformes.
     */
    private fun runGeneticLogLossSearch(
        draws: List<SorteoLotto>,
        poolSize: Int,
        seed: Long
    ): DoubleArray {
        val n = draws.size
        if (n < 60) return DoubleArray(10) { 0.1 }

        val evalStart = max(30, n - 50)
        val freq = IntArray(poolSize)
        val ewma = DoubleArray(poolSize)
        val last = IntArray(poolSize) { -1 }
        val shortCnt = IntArray(poolSize)
        val pairPrev = Array(poolSize) { IntArray(poolSize) }

        for (t in 0 until evalStart) {
            for (v in 0 until poolSize) ewma[v] *= 0.985
            for (v in draws[t].numeros) {
                freq[v]++; ewma[v] += 1.0; last[v] = t
                if (t >= evalStart - 25) shortCnt[v]++
            }
            if (t > 0) for (a in draws[t - 1].numeros) for (b in draws[t].numeros) pairPrev[a][b]++
        }

        val steps = n - evalStart
        val stepHits = Array(steps) { BooleanArray(poolSize) }
        val stepSig = Array(steps) { Array(10) { DoubleArray(poolSize) } }
        val gapAvg = poolSize / 6.0

        for (si in 0 until steps) {
            val t = evalStart + si
            val prevNums = draws[t - 1].numeros
            for (nv in draws[t].numeros) stepHits[si][nv] = true
            val ewmaSum = ewma.sum().coerceAtLeast(1.0)
            for (v in 0 until poolSize) {
                val f = (freq[v] + 1.0) / (t + poolSize)
                val g = if (last[v] >= 0) (t - 1 - last[v]) / gapAvg else 1.5
                val mom = (shortCnt[v] / 25.0) - (freq[v] / max(1.0, t.toDouble()))
                var mk = 0.0
                for (a in prevNums) mk += pairPrev[a][v]
                stepSig[si][0][v] = (f * 6.0).coerceIn(0.0, 1.0)
                stepSig[si][1][v] = 1.0 - exp(-g * 0.85)
                stepSig[si][2][v] = (mk / max(1.0, t * 0.45)).coerceIn(0.0, 1.0)
                stepSig[si][3][v] = if (last[v] == t - 1) 0.35 else 0.62
                stepSig[si][4][v] = ((ewma[v] / ewmaSum) * 6.0).coerceIn(0.0, 1.0)
                stepSig[si][5][v] = sigmoid(-(f - 6.0 / poolSize) * 18.0)
                stepSig[si][6][v] = sigmoid(mom * 10.0)
                stepSig[si][7][v] = 0.5 - 0.12 * abs(g - 1.0).coerceAtMost(2.0)
                stepSig[si][8][v] = 0.55 * stepSig[si][0][v] + 0.45 * stepSig[si][1][v]
                stepSig[si][9][v] = 0.45 * stepSig[si][2][v] + 0.55 * stepSig[si][6][v]
            }
            for (v in 0 until poolSize) ewma[v] *= 0.985
            for (v in draws[t].numeros) { freq[v]++; ewma[v] += 1.0; last[v] = t; shortCnt[v]++ }
            if (t >= 25) for (v in draws[t - 25].numeros) shortCnt[v]--
            for (a in prevNums) for (b in draws[t].numeros) pairPrev[a][b]++
        }

        var rng = seed
        fun nextD(): Double {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return ((rng ushr 11) and 0x1FFFFFFFFFFFFFL).toDouble() / 9007199254740992.0
        }
        fun norm(w: DoubleArray): DoubleArray {
            var s = 0.0
            for (x in w) s += max(0.02, x)
            return DoubleArray(w.size) { max(0.02, w[it]) / s }
        }
        fun fitness(w: DoubleArray): Double {
            var loss = 0.0
            val pBase = 6.0 / poolSize
            for (si in 0 until steps) {
                for (v in 0 until poolSize) {
                    var s = 0.0
                    for (k in 0 until 10) s += stepSig[si][k][v] * w[k]
                    val p = (pBase + (s - 0.5) * 0.06).coerceIn(0.02, 0.40)
                    val y = if (stepHits[si][v]) 1.0 else 0.0
                    loss += -(y * ln(p) + (1.0 - y) * ln(1.0 - p))
                }
            }
            var l2 = 0.0
            for (x in w) l2 += (x - 0.1) * (x - 0.1)
            return -(loss / (steps * poolSize)) - l2 * 0.18
        }

        val popSize = 20
        var pop = Array(popSize) { i ->
            if (i == 0) DoubleArray(10) { 0.1 } else norm(DoubleArray(10) { 0.05 + nextD() })
        }
        repeat(10) {
            val ranked = pop.map { it to fitness(it) }.sortedByDescending { it.second }
            val nextPop = ArrayList<DoubleArray>(popSize)
            nextPop.add(ranked[0].first)
            nextPop.add(ranked[1].first)
            while (nextPop.size < popSize) {
                val p1 = ranked[(nextD() * 6).toInt().coerceIn(0, 5)].first
                val p2 = ranked[(nextD() * 6).toInt().coerceIn(0, 5)].first
                val child = DoubleArray(10) { k ->
                    val b = if (nextD() < 0.5) p1[k] else p2[k]
                    if (nextD() < 0.30) b + (nextD() - 0.5) * 0.08 else b
                }
                nextPop.add(norm(child))
            }
            pop = nextPop.toTypedArray()
        }
        return pop.maxByOrNull { fitness(it) } ?: DoubleArray(10) { 0.1 }
    }

    /**
     * Stacking causal (cero fuga in-sample): evalúa las 4 familias independientes
     * estrictamente sobre los sorteos previos (t-1 -> t) con regularización ridge L2.
     */
    private fun fitCausalFamilyStackingWeights(
        draws: List<SorteoLotto>,
        poolSize: Int
    ): DoubleArray {
        val n = draws.size
        if (n < 50) return DoubleArray(4) { 0.25 }
        val purgeGap = 5
        val endTrain = max(30, n - purgeGap)
        val start = max(25, endTrain - 50)
        val freq = IntArray(poolSize)
        val ewma = DoubleArray(poolSize)
        val last = IntArray(poolSize) { -1 }
        val shortCnt = IntArray(poolSize)
        val pairPrev = Array(poolSize) { IntArray(poolSize) }
        val gapAvg = poolSize / 6.0
        val decay = exp(-0.015)

        for (t in 0 until start) {
            for (v in 0 until poolSize) ewma[v] *= decay
            for (v in draws[t].numeros) {
                freq[v]++; ewma[v] += 1.0; last[v] = t
                if (t >= start - 25) shortCnt[v]++
            }
            if (t > 0) for (a in draws[t - 1].numeros) for (b in draws[t].numeros) pairPrev[a][b]++
        }

        val w = DoubleArray(4) { 0.25 }
        val lr = 0.02
        val ridge = 0.35
        val pBase = 6.0 / poolSize

        for (t in start until endTrain) {
            val prevNums = draws[t - 1].numeros
            val actualSet = BooleanArray(poolSize)
            for (nv in draws[t].numeros) actualSet[nv] = true
            val ewSum = ewma.sum().coerceAtLeast(1.0)

            for (v in 0 until poolSize) {
                val f0 = ((freq[v] + 2.0) / (t * 6.0 + 2.0 * poolSize)) * 6.0 // estadística
                val gap = if (last[v] >= 0) (t - 1 - last[v]) / gapAvg else 1.2
                val mom = (shortCnt[v] / 25.0) - (freq[v] / max(1.0, t.toDouble()))
                val f1 = 0.55 * (1.0 - exp(-gap * 0.85)) + 0.45 * sigmoid(mom * 9.0) // temporal
                var mk = 0.0
                for (a in prevNums) mk += pairPrev[a][v]
                val f2 = (mk / max(1.0, t * 0.45)).coerceIn(0.0, 1.0) // relacional
                val f3 = ((ewma[v] / ewSum) * 6.0).coerceIn(0.0, 1.0) // recencia exponencial

                val x = doubleArrayOf(f0 - 0.5, f1 - 0.5, f2 - 0.5, f3 - 0.5)
                var z = 0.0
                for (k in 0 until 4) z += w[k] * x[k]
                val pHat = (pBase + z * 0.04).coerceIn(0.02, 0.40)
                val y = if (actualSet[v]) 1.0 else 0.0
                val err = pHat - y
                for (k in 0 until 4) {
                    val grad = err * x[k] + ridge * (w[k] - 0.25)
                    w[k] = (w[k] - lr * grad).coerceIn(0.10, 0.42)
                }
            }

            for (v in 0 until poolSize) ewma[v] *= decay
            for (v in draws[t].numeros) {
                freq[v]++; ewma[v] += 1.0; last[v] = t; shortCnt[v]++
            }
            if (t >= 25) for (v in draws[t - 25].numeros) shortCnt[v]--
            for (a in prevNums) for (b in draws[t].numeros) pairPrev[a][b]++
        }
        val tot = w.sum().coerceAtLeast(1e-6)
        return DoubleArray(4) { w[it] / tot }
    }

    /**
     * Índice anti-crowding [0..100]: mide cuánto evita una jugada los sesgos humanos más comunes
     * (fechas 01-31, múltiplos de 5, secuencias consecutivas y aglomeración por decena).
     * NO cambia la probabilidad de salir, pero reduce el reparto del pozo si resulta ganadora.
     */
    private fun antiCrowdingScore(nums: List<Int>): Double {
        val sorted = nums.sorted()
        val above31 = sorted.count { it > 31 }
        val mult5 = sorted.count { it > 0 && it % 5 == 0 }
        val consec = (0 until sorted.size - 1).count { sorted[it + 1] - sorted[it] == 1 }
        val decades = sorted.map { it / 10 }.toSet().size
        var score = 52.0
        score += above31 * 11.0
        score -= (mult5 - 1).coerceAtLeast(0) * 9.0
        score -= consec * 10.0
        score += (decades - 2).coerceAtLeast(0) * 6.0
        return score.coerceIn(10.0, 99.0)
    }

    private fun selectOptimalAntiCrowding6(
        ranking: List<NumeroScore>,
        poolSize: Int,
        filtroAntiPopular: Boolean = true
    ): List<Int> {
        val pool = ranking.take(min(if (filtroAntiPopular) 18 else 16, ranking.size))
        if (pool.size <= 6) return pool.map { it.numero }.sorted()
        val targetSum = (poolSize - 1) * 3.0 // 135 para 00..45, 123 para 00..41
        val halfPool = (poolSize - 1) / 2

        var bestCombo = pool.take(6).map { it.numero }.sorted()
        var bestObj = Double.NEGATIVE_INFINITY
        var bestFilteredCombo: List<Int>? = null
        var bestFilteredObj = Double.NEGATIVE_INFINITY
        val n = pool.size
        // Limite rápido para C(18,6)=18564 (sub-milisegundo en JVM)
        val sortedIdx = (0 until n).toList()

        for (a in 0 until n - 5) {
            for (b in a + 1 until n - 4) {
                for (c in b + 1 until n - 3) {
                    for (d in c + 1 until n - 2) {
                        for (e in d + 1 until n - 1) {
                            for (f in e + 1 until n) {
                                val cList = listOf(
                                    pool[sortedIdx[a]], pool[sortedIdx[b]], pool[sortedIdx[c]],
                                    pool[sortedIdx[d]], pool[sortedIdx[e]], pool[sortedIdx[f]]
                                )
                                val nums = cList.map { it.numero }.sorted()
                                val consec = (0 until 5).count { nums[it + 1] - nums[it] == 1 }
                                val bday = nums.count { it in 1..31 }
                                val passHard = bday <= 3 && consec == 0

                                val scoreSum = cList.sumOf { it.scoreEnsemble } / 6.0
                                val consSum = cList.sumOf { it.consensoFamilias } / 24.0
                                val stabSum = cList.sumOf { it.estabilidadVentanasPct } / 600.0
                                val sumVal = nums.sum()
                                val evens = nums.count { it % 2 == 0 }
                                val lows = nums.count { it <= halfPool }
                                val decades = nums.map { it / 10 }.toSet().size
                                val parityBonus = if (evens in 2..4) 0.055 else -0.045
                                val lhBonus = if (lows in 2..4) 0.045 else -0.035
                                val decBonus = (decades - 2).coerceAtLeast(0) * 0.020
                                val consecPen = if (consec > 1) -0.045 * (consec - 1) else 0.0
                                val sumPen = abs(sumVal - targetSum) / 230.0
                                val acBonus = (antiCrowdingScore(nums) - 50.0) / 480.0
                                val obj = scoreSum + 0.06 * consSum + 0.04 * stabSum +
                                    parityBonus + lhBonus + decBonus + consecPen + acBonus - sumPen
                                if (obj > bestObj) {
                                    bestObj = obj
                                    bestCombo = nums
                                }
                                if (passHard && obj > bestFilteredObj) {
                                    bestFilteredObj = obj
                                    bestFilteredCombo = nums
                                }
                            }
                        }
                    }
                }
            }
        }
        return (if (filtroAntiPopular && bestFilteredCombo != null) bestFilteredCombo else bestCombo).sorted()
    }

    private fun buildJugada(
        tipo: TipoJugadaSugerida,
        nums: List<Int>,
        plusNum: Int?,
        ranking: List<NumeroScore>,
        justificacion: String
    ): JugadaSugerida {
        val sorted = nums.sorted()
        val byNum = ranking.associateBy { it.numero }
        val avgScore = sorted.map { byNum[it]?.scoreEnsemble ?: 0.5 }.average()
        val avgAgr = sorted.map { byNum[it]?.confianzaAgreementPct ?: 0.0 }.average()
        val poolRef = if (ranking.size > 42) 46 else 42
        val halfPool = (poolRef - 1) / 2
        val evens = sorted.count { it % 2 == 0 }
        val lows = sorted.count { it <= halfPool }
        val kPick = sorted.size
        val denomH = binomial(poolRef, 6).toDouble().coerceAtLeast(1.0)
        val p0 = (binomial(poolRef - kPick, 6).toDouble() / denomH) * 100.0
        val p1 = (binomial(kPick, 1).toDouble() * binomial(poolRef - kPick, 5).toDouble() / denomH) * 100.0
        val p2Plus = (100.0 - p0 - p1).coerceIn(0.0, 100.0)
        return JugadaSugerida(
            tipo = tipo,
            numeros = sorted,
            numeroPlusSugerido = plusNum,
            scoreMedio = avgScore,
            agreementMedioPct = avgAgr,
            combinaciones6 = binomial(kPick, 6).toInt(),
            suma = sorted.sum(),
            pares = evens,
            impares = kPick - evens,
            justificacion = justificacion,
            indiceNoComunPct = antiCrowdingScore(sorted),
            bajosAltos = "$lows / ${kPick - lows}",
            probCeroPct = p0.coerceIn(0.0, 100.0),
            probDosMasPct = p2Plus
        )
    }

    /**
     * Construye 3 boletas simples disjuntas (18 números distintos) balanceadas por
     * paridad y orden de score a partir de los 18 mejores candidatos del ranking.
     */
    private fun buildDisjointWheel3(
        ranking: List<NumeroScore>,
        plusNum: Int?,
        poolSize: Int
    ): List<JugadaSugerida> {
        val top18 = ranking.take(min(18, ranking.size)).map { it.numero }
        if (top18.size < 18) return emptyList()
        val evens = top18.filter { it % 2 == 0 }
        val odds = top18.filter { it % 2 != 0 }
        val interleaved = ArrayList<Int>(18)
        var ei = 0; var oi = 0
        while (ei < evens.size || oi < odds.size) {
            if (ei < evens.size) interleaved.add(evens[ei++])
            if (oi < odds.size) interleaved.add(odds[oi++])
        }
        val b1 = ArrayList<Int>(6)
        val b2 = ArrayList<Int>(6)
        val b3 = ArrayList<Int>(6)
        val order = intArrayOf(0, 1, 2, 2, 1, 0)
        for (i in 0 until 18) {
            when (order[i % 6]) {
                0 -> b1.add(interleaved[i])
                1 -> b2.add(interleaved[i])
                else -> b3.add(interleaved[i])
            }
        }
        val plusPool = if (plusNum != null) {
            listOf(plusNum, (plusNum + 3) % 10, (plusNum + 7) % 10)
        } else {
            listOf(null, null, null)
        }
        return listOf(
            buildJugada(
                TipoJugadaSugerida.RUEDA_1, b1, plusPool[0], ranking,
                "Cobertura disjunta A: 6 números únicos del Top 18 con draft balanceado."
            ),
            buildJugada(
                TipoJugadaSugerida.RUEDA_2, b2, plusPool[1], ranking,
                "Cobertura disjunta B: sin repetir números de la boleta 1 (amplía alcance a 12)."
            ),
            buildJugada(
                TipoJugadaSugerida.RUEDA_3, b3, plusPool[2], ranking,
                "Cobertura disjunta C: completa 18 números distintos de mayor consenso."
            )
        )
    }

    /**
     * Evalúa el filtro duro Anti-Populares (≤3 n° ≤31, 0 consecutivos) y calcula
     * el multiplicador de Valor Esperado de pozo compartido bajo modelo Poisson.
     * NO altera la probabilidad de acierto (1 / 9.366.819); incrementa el premio neto esperado.
     */
    fun evaluateAntiPopularFilter(nums: List<Int>): AntiPopularFilterResult {
        val sorted = nums.sorted()
        val bday = sorted.count { it in 1..31 }
        val consec = (0 until sorted.size - 1).count { sorted[it + 1] - sorted[it] == 1 }
        val m5 = sorted.count { it > 0 && it % 5 == 0 }
        val pass = bday <= 3 && consec == 0

        var w = 1.0
        w *= when {
            bday >= 5 -> 1.85
            bday == 4 -> 1.35
            bday <= 2 -> 0.62
            else -> 1.0
        }
        w *= when {
            consec >= 2 -> 1.45
            consec == 1 -> 1.15
            else -> 0.88
        }
        w *= when {
            m5 >= 3 -> 1.40
            m5 == 0 -> 0.86
            else -> 1.0
        }
        val lam = 1.2
        val mu = lam * w
        val shareRaw = (1.0 - exp(-lam)) / lam * 100.0 // ~58.2% en ticket promedio; base global empírica ~49.0%
        val shareTicket = ((1.0 - exp(-mu)) / mu) * 100.0
        val baseGlobalPct = 49.02
        val mult = (shareTicket / baseGlobalPct).coerceIn(0.45, 1.95)
        return AntiPopularFilterResult(
            cumpleFiltroDuro = pass,
            numsHasta31 = bday,
            consecutivos = consec,
            multiplosDe5 = m5,
            fraccionPozoSinFiltroPct = baseGlobalPct,
            fraccionPozoConFiltroPct = shareTicket,
            evMultiplicador = mult
        )
    }

    /**
     * Calcula los pesos del Ensamble Dinámico por Régimen (v2.3.0) evaluando Log-Loss
     * sobre los últimos 50 sorteos causales y poniendo en 0 los motores peor que el azar teórico.
     */
    private fun computeDynamicRegimeStats(
        draws: List<SorteoLotto>,
        allGameDraws: List<SorteoLotto>,
        poolSize: Int
    ): List<RegimeEngineStat> {
        val names = listOf("Frecuencia", "Recencia", "Pares (4 mod.)", "Markov", "Momentum", "EWMA")
        val pBase = 6.0 / poolSize
        val llTheo = -(pBase * ln(pBase) + (1.0 - pBase) * ln(1.0 - pBase))
        val n = draws.size
        if (n < 60) {
            return names.map { RegimeEngineStat(it, llTheo, 100.0 / names.size, true) }
        }
        val evalW = min(50, n - 30)
        val start = n - evalW
        val freq = IntArray(poolSize)
        val ewma = DoubleArray(poolSize)
        val last = IntArray(poolSize) { -1 }
        val shortCnt = IntArray(poolSize)
        val pairPrev = Array(poolSize) { IntArray(poolSize) }
        val pairGlobal = Array(poolSize) { IntArray(poolSize) }
        val byConc = allGameDraws.groupBy { it.concurso }
        val seenConc = HashSet<Int>()
        val decay = exp(-0.015)
        val gapAvg = poolSize / 6.0

        fun ingConc(c: Int) {
            if (!seenConc.add(c)) return
            for (cd in byConc[c].orEmpty()) {
                val ns = cd.numeros
                for (i in 0 until 6) for (j in i + 1 until 6) {
                    pairGlobal[ns[i]][ns[j]]++; pairGlobal[ns[j]][ns[i]]++
                }
            }
        }

        for (t in 0 until start) {
            for (v in 0 until poolSize) ewma[v] *= decay
            for (v in draws[t].numeros) {
                freq[v]++; ewma[v] += 1.0; last[v] = t
                if (t >= start - 25) shortCnt[v]++
            }
            if (t > 0) for (a in draws[t - 1].numeros) for (b in draws[t].numeros) pairPrev[a][b]++
            ingConc(draws[t].concurso)
        }

        val llSums = DoubleArray(names.size)
        for (t in start until n) {
            val prev = draws[t - 1].numeros
            val actual = draws[t].numeros.toSet()
            val ewSum = ewma.sum().coerceAtLeast(1.0)
            val raw = Array(names.size) { DoubleArray(poolSize) }
            for (v in 0 until poolSize) {
                raw[0][v] = (freq[v] + 2.0) / (t * 6.0 + 2.0 * poolSize)
                val g = if (last[v] >= 0) (t - 1 - last[v]) / gapAvg else 1.2
                raw[1][v] = 1.0 - exp(-g * 0.85)
                var pc = 0.0; var mk = 0.0
                for (a in prev) { mk += pairPrev[a][v]; if (a != v) pc += pairGlobal[a][v] }
                raw[2][v] = pc
                raw[3][v] = mk
                raw[4][v] = sigmoid(((shortCnt[v] / 25.0) - (freq[v] / max(1.0, t.toDouble()))) * 11.0)
                raw[5][v] = ewma[v] / ewSum
            }
            for (m in names.indices) {
                val norm = normalizeMinMax(raw[m])
                val meanA = norm.average()
                var ls = 0.0
                for (v in 0 until poolSize) {
                    val ph = (pBase + (norm[v] - meanA) * 0.03).coerceIn(0.02, 0.40)
                    val y = if (v in actual) 1.0 else 0.0
                    ls += -(y * ln(ph) + (1.0 - y) * ln(1.0 - ph))
                }
                llSums[m] += ls / poolSize
            }
            for (v in 0 until poolSize) ewma[v] *= decay
            for (v in draws[t].numeros) { freq[v]++; ewma[v] += 1.0; last[v] = t; shortCnt[v]++ }
            if (t >= 25) for (v in draws[t - 25].numeros) shortCnt[v]--
            for (a in prev) for (b in draws[t].numeros) pairPrev[a][b]++
            ingConc(draws[t].concurso)
        }

        val meanLLs = DoubleArray(names.size) { llSums[it] / evalW }
        val rawW = DoubleArray(names.size) { m ->
            if (meanLLs[m] > llTheo + 1e-6) 0.0 else exp((llTheo - meanLLs[m]) * 400.0)
        }
        val wSum = rawW.sum()
        val finalW = if (wSum <= 0.0) {
            DoubleArray(names.size) { if (it <= 2) 1.0 / 3.0 else 0.0 }
        } else {
            DoubleArray(names.size) { rawW[it] / wSum }
        }
        return names.indices.map { i ->
            RegimeEngineStat(
                nombre = names[i],
                logLossReciente = meanLLs[i],
                pesoDinamicoPct = finalW[i] * 100.0,
                activo = finalW[i] > 0.0
            )
        }
    }

    /**
     * Suite combinatoria v2.3.0:
     * - Ruedas disjuntas 3×6 (18 n°), 4×6 (24 n°), 5×6 (30 n°)
     * - Ruedas Núcleo-1 (Top-1 en 100% de las boletas) 3×6 y 4×6
     * - Diseño de Bloques t=3 (4×6 sobre Top-12 maximizando tríos únicos)
     */
    private fun buildWheelSuite(
        ranking: List<NumeroScore>,
        plusNum: Int?,
        poolSize: Int
    ): List<WheelSuite> {
        if (ranking.size < 30) return emptyList()
        val suite = ArrayList<WheelSuite>(6)

        fun evalWheelMc(tickets: List<List<Int>>, seed: Long, reps: Int = 3500): Triple<Double, Double, Double> {
            val masks = tickets.map { t -> t.fold(0L) { acc, v -> acc or (1L shl v) } }
            var rng = seed
            fun nextInt(bound: Int): Int {
                rng = rng * 6364136223846793005L + 1442695040888963407L
                return ((rng ushr 33).toInt() and 0x7FFFFFFF) % bound
            }
            var c1 = 0; var c2 = 0; var c3 = 0
            val used = IntArray(poolSize)
            var stamp = 1
            for (r in 0 until reps) {
                stamp++
                var mask = 0L
                var picked = 0
                while (picked < 6) {
                    val x = nextInt(poolSize)
                    if (used[x] != stamp) { used[x] = stamp; mask = mask or (1L shl x); picked++ }
                }
                var mx = 0
                for (tm in masks) {
                    val h = java.lang.Long.bitCount(mask and tm)
                    if (h > mx) mx = h
                }
                if (mx >= 1) c1++
                if (mx >= 2) c2++
                if (mx >= 3) c3++
            }
            return Triple(c1 * 100.0 / reps, c2 * 100.0 / reps, c3 * 100.0 / reps)
        }

        fun makeDisjoint(k: Int): List<List<Int>> {
            val top = ranking.take(k * 6).map { it.numero }
            return (0 until k).map { bi -> top.subList(bi * 6, (bi + 1) * 6).sorted() }
        }

        fun makeCoreAnchored(k: Int, coreSize: Int): Pair<List<Int>, List<List<Int>>> {
            val core = ranking.take(coreSize).map { it.numero }
            val rem = 6 - coreSize
            val rest = ranking.drop(coreSize).take(k * rem).map { it.numero }
            val tks = (0 until k).map { bi -> (core + rest.subList(bi * rem, (bi + 1) * rem)).sorted() }
            return core to tks
        }

        fun makeCoveringBlocks(k: Int, vPool: Int): Triple<List<List<Int>>, Int, Int> {
            val pool = ranking.take(vPool).map { it.numero }
            val allTriples = HashSet<Int>(256)
            for (a in 0 until vPool - 2) for (b in a + 1 until vPool - 1) for (c in b + 1 until vPool) {
                allTriples.add((a shl 10) or (b shl 5) or c)
            }
            val cands = ArrayList<IntArray>(924)
            for (a in 0 until vPool - 5) for (b in a + 1 until vPool - 4) for (c in b + 1 until vPool - 3)
                for (d in c + 1 until vPool - 2) for (e in d + 1 until vPool - 1) for (f in e + 1 until vPool) {
                    cands.add(intArrayOf(a, b, c, d, e, f))
                }
            val covered = HashSet<Int>(256)
            val chosen = ArrayList<List<Int>>(k)
            val chosenKeys = HashSet<String>()
            repeat(k) {
                var bestIdx = -1
                var bestGain = -1
                for (ci in cands.indices) {
                    val cd = cands[ci]
                    val key = cd.joinToString(",")
                    if (key in chosenKeys) continue
                    var gain = 0
                    for (i in 0 until 4) for (j in i + 1 until 5) for (l in j + 1 until 6) {
                        val tk = (cd[i] shl 10) or (cd[j] shl 5) or cd[l]
                        if (tk !in covered) gain++
                    }
                    if (gain > bestGain) { bestGain = gain; bestIdx = ci }
                }
                if (bestIdx >= 0) {
                    val best = cands[bestIdx]
                    chosenKeys.add(best.joinToString(","))
                    for (i in 0 until 4) for (j in i + 1 until 5) for (l in j + 1 until 6) {
                        covered.add((best[i] shl 10) or (best[j] shl 5) or best[l])
                    }
                    chosen.add(best.map { pool[it] }.sorted())
                }
            }
            return Triple(chosen, covered.size, allTriples.size)
        }

        fun wrap(id: String, title: String, sub: String, tks: List<List<Int>>, core: List<Int>, cov: Int, tot: Int, seed: Long): WheelSuite {
            val (p1, p2, p3) = evalWheelMc(tks, seed)
            val jugs = tks.mapIndexed { idx, ns ->
                val pNum = plusNum?.let { (it + idx * 3) % 10 }
                buildJugada(
                    when (idx) { 0 -> TipoJugadaSugerida.RUEDA_1; 1 -> TipoJugadaSugerida.RUEDA_2; else -> TipoJugadaSugerida.RUEDA_3 },
                    ns, pNum, ranking, "Boleta ${idx + 1}/${tks.size} · $title"
                )
            }
            return WheelSuite(id, title, sub, jugs, core, p1, p2, p3, cov, tot)
        }

        suite.add(wrap("d3", "Disjunta 3×6 (18 n°)", "Máxima cobertura general sin repetir números", makeDisjoint(3), emptyList(), 0, 0, 101L))
        val (c1_3, t1_3) = makeCoreAnchored(3, 1)
        suite.add(wrap("c1_3", "Núcleo-1 + 3×6 (16 n°)", "El #1 del ranking va en 100% de las boletas", t1_3, c1_3, 0, 0, 102L))
        suite.add(wrap("d4", "Disjunta 4×6 (24 n°)", "Más del 99% de ≥1 acierto y 9,1% de 3+", makeDisjoint(4), emptyList(), 0, 0, 103L))
        val (c1_4, t1_4) = makeCoreAnchored(4, 1)
        suite.add(wrap("c1_4", "Núcleo-1 + 4×6 (21 n°)", "Concentra el #1 en las 4 boletas", t1_4, c1_4, 0, 0, 104L))
        suite.add(wrap("d5", "Disjunta 5×6 (30 n°)", "Cubre 65% del bolillero · 11,4% de 3+", makeDisjoint(5), emptyList(), 0, 0, 105L))
        val (blkTks, blkCov, blkTot) = makeCoveringBlocks(4, 12)
        suite.add(wrap("blk4", "Bloques t=3 (4×6 / Top 12)", "Diseño combinatorio: $blkCov/$blkTot tríos únicos", blkTks, emptyList(), blkCov, blkTot, 106L))
        return suite
    }
}
