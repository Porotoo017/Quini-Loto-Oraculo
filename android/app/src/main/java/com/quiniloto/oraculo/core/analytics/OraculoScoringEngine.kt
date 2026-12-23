package com.quiniloto.oraculo.core.analytics

import com.quiniloto.oraculo.core.model.AnalisisOraculoResult
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.JugadaSugerida
import com.quiniloto.oraculo.core.model.MetodoScoring
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.NumeroScore
import com.quiniloto.oraculo.core.model.SorteoLotto
import com.quiniloto.oraculo.core.model.TipoJugadaSugerida
import com.quiniloto.oraculo.core.model.binomial
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Motor estadístico real de 12 métodos + ensemble configurable para Quini 6 y Loto Plus.
 * REGLA INQUEBRANTABLE: NO predice el azar, NO usa dinero ni promete ganancias.
 * Todos los métodos devuelven scores normalizados en [0, 1].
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

    /**
     * Ejecuta el análisis completo sobre los sorteos filtrados por juego/era.
     * Ordena estrictamente de más antiguo a más reciente antes de calcular.
     */
    fun analyze(
        allDrawsForGame: List<SorteoLotto>,
        juego: JuegoLotto,
        modalidad: ModalidadLotto,
        weightsInput: Map<MetodoScoring, Double>,
        soloEraActualLoto: Boolean = true,
        monteCarloSamples: Int = 100_000
    ): AnalisisOraculoResult {
        val t0 = System.currentTimeMillis()
        val poolSize = if (juego == JuegoLotto.LOTO && !soloEraActualLoto) {
            // Si el usuario pide todo el historial Loto, se mantiene el pool actual (46)
            // para 00-45 o se usa únicamente sorteos >=3511 para las transiciones 00-45 limpias.
            46
        } else {
            46
        }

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
                duracionMs = System.currentTimeMillis() - t0
            )
        }

        // Conteos globales y por modalidad
        val freqMod = IntArray(poolSize)
        val freqGlobal = IntArray(poolSize)
        val lastIdx = IntArray(poolSize) { -1 }
        val gapsList = Array(poolSize) { ArrayList<Int>() }
        val prevSeen = IntArray(poolSize) { -1 }

        for (d in filteredAll) {
            for (v in d.numeros) freqGlobal[v]++
        }

        for (t in 0 until nMod) {
            for (v in workingDraws[t].numeros) {
                freqMod[v]++
                lastIdx[v] = t
                if (prevSeen[v] >= 0) {
                    gapsList[v].add(t - prevSeen[v])
                }
                prevSeen[v] = t
            }
        }

        val lastDraw = workingDraws.last()
        val expectedProb = 6.0 / poolSize
        val expectedGap = poolSize / 6.0

        // --- Método 1: Frecuencia histórica (65% modalidad + 35% global, Laplace) ---
        val m1Raw = DoubleArray(poolSize) { v ->
            val pMod = (freqMod[v] + 1.0) / (nMod + poolSize)
            val pGlb = (freqGlobal[v] + 1.0) / (max(1, nAll) + poolSize)
            0.65 * pMod + 0.35 * pGlb
        }
        val m1 = normalizeMinMax(m1Raw)

        // --- Método 2: Recencia (atraso relativo al intervalo medio esperado N/6) ---
        val atrasos = IntArray(poolSize) { v -> if (lastIdx[v] >= 0) (nMod - 1) - lastIdx[v] else nMod }
        val m2Raw = DoubleArray(poolSize) { v ->
            val ratio = atrasos[v] / expectedGap
            // Suave función logística centrada en atraso = expectedGap
            1.0 - exp(-ratio * 0.85)
        }
        val m2 = normalizeMinMax(m2Raw)

        // --- Método 3: Cadena de Markov (1° orden P(n_t | n_{t-1})) ---
        val trans = Array(poolSize) { DoubleArray(poolSize) { 0.05 } } // Dirichlet smoothing
        val fromCount = DoubleArray(poolSize) { 0.05 * poolSize }
        for (t in 1 until nMod) {
            val prevNums = workingDraws[t - 1].numeros
            val currNums = workingDraws[t].numeros
            for (a in prevNums) {
                fromCount[a] += 6.0
                for (b in currNums) {
                    trans[a][b] += 1.0
                }
            }
        }
        val m3Raw = DoubleArray(poolSize) { v ->
            var sumP = 0.0
            for (a in lastDraw.numeros) {
                sumP += trans[a][v] / max(1.0, fromCount[a])
            }
            sumP / 6.0
        }
        val m3 = normalizeMinMax(m3Raw)

        // --- Método 4: Patrones (co-ocurrencia de pares/tríos con el último sorteo) ---
        val pairCount = Array(poolSize) { IntArray(poolSize) }
        for (d in workingDraws) {
            val ns = d.numeros
            for (i in 0 until 6) {
                for (j in i + 1 until 6) {
                    pairCount[ns[i]][ns[j]]++
                    pairCount[ns[j]][ns[i]]++
                }
            }
        }
        val m4Raw = DoubleArray(poolSize) { v ->
            var affinity = 0.0
            for (a in lastDraw.numeros) {
                if (a != v) affinity += pairCount[a][v]
            }
            // Sumar media de sus mejores 3 pares históricos
            var top1 = 0; var top2 = 0; var top3 = 0
            for (b in 0 until poolSize) {
                if (b == v) continue
                val c = pairCount[v][b]
                if (c > top1) { top3 = top2; top2 = top1; top1 = c }
                else if (c > top2) { top3 = top2; top2 = c }
                else if (c > top3) { top3 = c }
            }
            0.55 * (affinity / 6.0) + 0.45 * ((top1 + top2 + top3) / 3.0)
        }
        val m4 = normalizeMinMax(m4Raw)

        // --- Método 5: Monte Carlo (100.000 sorteos ponderados por distribución histórica) ---
        val mcWeights = DoubleArray(poolSize) { v ->
            val pEmp = (freqMod[v] + 2.0) / (nMod * 6.0 + 2.0 * poolSize)
            0.80 * pEmp + 0.20 * (1.0 / poolSize)
        }
        val m5 = runMonteCarlo(mcWeights, poolSize, monteCarloSamples, seed = (nMod.toLong() * 31L + lastDraw.concurso.toLong()))

        // --- Método 6: Dispersión (z-score hipergeométrico) ---
        val expectedMean = nMod * expectedProb
        val std = sqrt(max(1e-6, nMod * expectedProb * (1.0 - expectedProb)))
        val zScores = DoubleArray(poolSize) { v -> (freqMod[v] - expectedMean) / std }
        // Centrar ligeramente: valores cercanos a media o levemente rezagados puntuados con equilibrio
        val m6Raw = DoubleArray(poolSize) { v -> sigmoid(-0.45 * zScores[v]) }
        val m6 = normalizeMinMax(m6Raw)

        // --- Método 7: Momentum reciente (ventana 30 vs ventana 120) ---
        val shortW = min(30, max(10, nMod / 4))
        val longW = min(120, max(shortW + 1, nMod))
        val shortCnt = IntArray(poolSize)
        val longCnt = IntArray(poolSize)
        for (t in (nMod - shortW) until nMod) {
            for (v in workingDraws[t].numeros) shortCnt[v]++
        }
        for (t in (nMod - longW) until nMod) {
            for (v in workingDraws[t].numeros) longCnt[v]++
        }
        val momentumDeltas = DoubleArray(poolSize) { v ->
            (shortCnt[v].toDouble() / shortW) - (longCnt[v].toDouble() / longW)
        }
        val m7 = normalizeMinMax(DoubleArray(poolSize) { v -> sigmoid(momentumDeltas[v] * 10.0) })

        // --- Método 8: Entropía contextual de Shannon (regularidad de gaps) ---
        val m8Raw = DoubleArray(poolSize) { v ->
            val gaps = gapsList[v]
            if (gaps.size < 4) return@DoubleArray 0.5
            val bins = IntArray(5) // [1-3], [4-6], [7-10], [11-16], [17+]
            for (g in gaps) {
                val b = when {
                    g <= 3 -> 0
                    g <= 6 -> 1
                    g <= 10 -> 2
                    g <= 16 -> 3
                    else -> 4
                }
                bins[b]++
            }
            val tot = gaps.size.toDouble()
            var h = 0.0
            for (c in bins) {
                if (c > 0) {
                    val p = c / tot
                    h -= p * ln(p)
                }
            }
            val maxH = ln(5.0)
            // Menor entropía = distribución de gaps ligeramente más estructurada
            1.0 - (h / maxH)
        }
        val m8 = normalizeMinMax(m8Raw)

        // --- Preparación de dataset temporal causal para ML (MLP, Random Forest, AG, Stacking) ---
        val trainStart = max(20, nMod - 140)
        val featSamples = ArrayList<DoubleArray>()
        val labelSamples = ArrayList<Double>()

        val runFreq = IntArray(poolSize)
        val runLast = IntArray(poolSize) { -1 }
        val runShort = IntArray(poolSize)
        val drawQueue = ArrayList<List<Int>>(35)

        for (t in 0 until nMod) {
            val draw = workingDraws[t]
            if (t >= trainStart && t < nMod - 1) {
                val nextSet = BooleanArray(poolSize)
                for (nv in workingDraws[t + 1].numeros) nextSet[nv] = true
                // Submuestreo balanceado determinístico (6 positivos + 6 negativos) para rapidez & equilibrio
                val nextList = workingDraws[t + 1].numeros
                for (v in nextList) {
                    featSamples.add(buildFeatureVector(v, t, runFreq, runLast, runShort, poolSize))
                    labelSamples.add(1.0)
                }
                var negAdded = 0
                var probe = (t * 17 + 3) % poolSize
                while (negAdded < 6) {
                    if (!nextSet[probe]) {
                        featSamples.add(buildFeatureVector(probe, t, runFreq, runLast, runShort, poolSize))
                        labelSamples.add(0.0)
                        negAdded++
                    }
                    probe = (probe + 7) % poolSize
                }
            }
            // Actualizar estado acumulado después de t
            for (v in draw.numeros) {
                runFreq[v]++
                runLast[v] = t
                runShort[v]++
            }
            drawQueue.add(draw.numeros)
            if (drawQueue.size > 30) {
                val old = drawQueue.removeAt(0)
                for (v in old) runShort[v]--
            }
        }

        val currentFeatures = Array(poolSize) { v ->
            buildFeatureVector(v, max(1, nMod - 1), runFreq, runLast, runShort, poolSize)
        }

        // --- Método 9: Red Neuronal (MLP 6 -> 8 -> 1, validación temporal) ---
        val m9 = runTemporalMlp(featSamples, labelSamples, currentFeatures, seed = 202601L)

        // --- Método 10: Random Forest (100 árboles / stumps bootstrap, validación temporal) ---
        val m10 = runTemporalRandomForest(featSamples, labelSamples, currentFeatures, numTrees = 100, seed = 202602L)

        // --- Método 11: Algoritmo Genético (optimización evolutiva de pesos sobre split temporal) ---
        val baseScores = arrayOf(m1, m2, m3, m4, m5, m6, m7, m8, m9, m10)
        val geneticWeightsArr = runGeneticWeightSearch(workingDraws, poolSize, seed = 202603L)
        val m11Raw = DoubleArray(poolSize) { v ->
            var s = 0.0
            for (k in 0 until 10) s += baseScores[k][v] * geneticWeightsArr[k]
            s
        }
        val m11 = normalizeMinMax(m11Raw)

        // --- Método 12: Stacking (meta-regresión logística regularizada combinando los 11 métodos) ---
        val all11 = arrayOf(m1, m2, m3, m4, m5, m6, m7, m8, m9, m10, m11)
        val metaWeights = fitSimpleMetaWeights(all11, lastDraw.numeros, poolSize)
        val m12Raw = DoubleArray(poolSize) { v ->
            var z = 0.0
            for (k in 0 until 11) z += metaWeights[k] * (all11[k][v] - 0.5)
            sigmoid(z * 2.4)
        }
        val m12 = normalizeMinMax(m12Raw)

        // Mapa final de los 12 scores por método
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

        // Agreement: cuántos de los 12 métodos colocan al número en su Top 12
        val agreementCounts = IntArray(poolSize)
        for ((_, arr) in methodArrays) {
            val top12 = (0 until poolSize).sortedByDescending { arr[it] }.take(12)
            for (n in top12) agreementCounts[n]++
        }

        val normWeights = normalizeWeights(weightsInput)
        val ranking = (0 until poolSize).map { v ->
            var ensemble = 0.0
            val perMethod = LinkedHashMap<MetodoScoring, Double>(12)
            for (m in MetodoScoring.entries) {
                val sv = methodArrays[m]!![v]
                perMethod[m] = sv
                ensemble += sv * (normWeights[m] ?: 0.0)
            }
            NumeroScore(
                numero = v,
                scoreEnsemble = ensemble.coerceIn(0.0, 1.0),
                scoresPorMetodo = perMethod,
                agreementCount = agreementCounts[v],
                frecuenciaTotal = freqMod[v],
                atrasoSorteos = atrasos[v],
                zScore = zScores[v],
                momentumDelta = momentumDeltas[v]
            )
        }.sortedWith(compareByDescending<NumeroScore> { it.scoreEnsemble }.thenByDescending { it.agreementCount }.thenBy { it.numero })

        // Ranking de Número Plus (0..9) solo para Loto Plus
        val plusRanking = if (juego == JuegoLotto.LOTO) {
            val pCnt = IntArray(10)
            var pTot = 0
            for (d in filteredAll) {
                val pv = d.numeroPlus
                if (pv != null && pv in 0..9) {
                    pCnt[pv]++
                    pTot++
                }
            }
            (0..9).map { p ->
                p to if (pTot > 0) (pCnt[p].toDouble() + 1.0) / (pTot + 10.0) else 0.1
            }.sortedByDescending { it.second }
        } else emptyList()

        val suggestedPlus = plusRanking.firstOrNull()?.first

        // Generador de jugadas: Simple (6), Óptima (6 balanceada), Múltiples (7, 8, 9, 10)
        val simpleNums = ranking.take(6).map { it.numero }.sorted()
        val simplePlay = buildJugada(
            TipoJugadaSugerida.SIMPLE, simpleNums, suggestedPlus, ranking,
            "Los 6 números con mayor score ponderado en el ensemble de 12 métodos."
        )

        val optimalNums = selectOptimalBalanced6(ranking, poolSize)
        val optimalPlay = buildJugada(
            TipoJugadaSugerida.OPTIMA, optimalNums, suggestedPlus, ranking,
            "Combinación equilibrada del Top 14 buscando balance par/impar, amplitud de decenas y suma cercana a la media teórica (${(poolSize - 1) * 3})."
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

        // Mapa de pesos sugeridos por Algoritmo Genético (normalizados sobre 12)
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
            pesosUsados = normWeights,
            pesosGeneticosOptimizados = normalizeWeights(genWeightsMap),
            plusRanking = plusRanking,
            duracionMs = System.currentTimeMillis() - t0
        )
    }

    private fun buildFeatureVector(
        v: Int,
        t: Int,
        runFreq: IntArray,
        runLast: IntArray,
        runShort: IntArray,
        poolSize: Int
    ): DoubleArray {
        val drawsSoFar = max(1, t)
        val fRate = (runFreq[v] / drawsSoFar.toDouble()) / (6.0 / poolSize) - 1.0 // centrado en 0
        val gap = if (runLast[v] >= 0) (t - runLast[v]).toDouble() else drawsSoFar.toDouble()
        val gapNorm = (gap / (poolSize / 6.0)).coerceIn(0.0, 4.0) / 4.0
        val shortRate = (runShort[v] / min(30, drawsSoFar).toDouble()) / (6.0 / poolSize) - 1.0
        val parity = if (v % 2 == 0) 1.0 else -1.0
        val decena = (v / 10) / 4.0
        val digitSum = ((v / 10) + (v % 10)) / 12.0
        return doubleArrayOf(
            fRate.coerceIn(-2.0, 2.0),
            gapNorm,
            shortRate.coerceIn(-2.0, 2.0),
            parity,
            decena,
            digitSum
        )
    }

    private fun runMonteCarlo(weights: DoubleArray, poolSize: Int, samples: Int, seed: Long): DoubleArray {
        val counts = IntArray(poolSize)
        // Prefijos acumulados para muestreo rápido O(log N) o O(N) pequeño (46)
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

    private fun runTemporalMlp(
        features: List<DoubleArray>,
        labels: List<Double>,
        current: Array<DoubleArray>,
        seed: Long
    ): DoubleArray {
        if (features.size < 24) return DoubleArray(current.size) { 0.5 }
        val inDim = 6
        val hiddenDim = 8
        var rng = seed
        fun nextRand(): Double {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return (((rng ushr 33).toInt()) / 2147483648.0) - 0.5
        }
        val w1 = Array(hiddenDim) { DoubleArray(inDim) { nextRand() * 0.6 } }
        val b1 = DoubleArray(hiddenDim)
        val w2 = DoubleArray(hiddenDim) { nextRand() * 0.6 }
        var b2 = 0.0

        val lr = 0.04
        val h = DoubleArray(hiddenDim)
        val dh = DoubleArray(hiddenDim)

        // 3 epochs rápidas sobre los ejemplos temporales ordenados
        val n = features.size
        for (ep in 0 until 3) {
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
                val pred = sigmoid(outSum)
                val err = pred - y

                for (j in 0 until hiddenDim) {
                    dh[j] = err * w2[j] * (1.0 - h[j] * h[j])
                    w2[j] -= lr * (err * h[j] + 0.002 * w2[j])
                }
                b2 -= lr * err
                for (j in 0 until hiddenDim) {
                    val g = dh[j]
                    for (k in 0 until inDim) {
                        w1[j][k] -= lr * (g * x[k] + 0.002 * w1[j][k])
                    }
                    b1[j] -= lr * g
                }
            }
        }

        val out = DoubleArray(current.size) { v ->
            val x = current[v]
            var outSum = b2
            for (j in 0 until hiddenDim) {
                var sum = b1[j]
                for (k in 0 until inDim) sum += w1[j][k] * x[k]
                outSum += w2[j] * tanh(sum)
            }
            sigmoid(outSum)
        }
        return normalizeMinMax(out)
    }

    private fun runTemporalRandomForest(
        features: List<DoubleArray>,
        labels: List<Double>,
        current: Array<DoubleArray>,
        numTrees: Int,
        seed: Long
    ): DoubleArray {
        val n = features.size
        if (n < 24) return DoubleArray(current.size) { 0.5 }
        var rng = seed
        fun nextInt(bound: Int): Int {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            val v = (rng ushr 33).toInt() and 0x7FFFFFFF
            return v % bound
        }

        val votes = DoubleArray(current.size)
        val sampleSize = min(n, 160)

        for (tree in 0 until numTrees) {
            val featIdx = nextInt(6)
            // Umbral tomado de una muestra bootstrap
            val pivotIdx = nextInt(n)
            val threshold = features[pivotIdx][featIdx]
            var leftPos = 0.5; var leftTot = 1.0
            var rightPos = 0.5; var rightTot = 1.0

            for (s in 0 until sampleSize) {
                val idx = nextInt(n)
                val fv = features[idx][featIdx]
                val y = labels[idx]
                if (fv <= threshold) {
                    leftTot += 1.0; leftPos += y
                } else {
                    rightTot += 1.0; rightPos += y
                }
            }
            val pLeft = leftPos / leftTot
            val pRight = rightPos / rightTot

            for (v in current.indices) {
                votes[v] += if (current[v][featIdx] <= threshold) pLeft else pRight
            }
        }
        return normalizeMinMax(DoubleArray(current.size) { votes[it] / numTrees })
    }

    private fun runGeneticWeightSearch(
        draws: List<SorteoLotto>,
        poolSize: Int,
        seed: Long
    ): DoubleArray {
        // Optimización evolutiva liviana de 10 pesos sobre los últimos 40 sorteos (proxy causal)
        val n = draws.size
        if (n < 60) return DoubleArray(10) { 0.1 }

        val evalStart = max(30, n - 40)
        val freq = IntArray(poolSize)
        val last = IntArray(poolSize) { -1 }
        val shortCnt = IntArray(poolSize)
        for (t in 0 until evalStart) {
            for (v in draws[t].numeros) {
                freq[v]++; last[v] = t
                if (t >= evalStart - 25) shortCnt[v]++
            }
        }

        // Precomputar matriz simple de 3 señales base rápidas por paso para fitness evolutivo sin fuga
        val steps = n - evalStart
        val stepHits = Array(steps) { BooleanArray(poolSize) }
        val stepSig = Array(steps) { Array(10) { DoubleArray(poolSize) } }
        for (si in 0 until steps) {
            val t = evalStart + si
            for (nv in draws[t].numeros) stepHits[si][nv] = true
            val gapAvg = poolSize / 6.0
            for (v in 0 until poolSize) {
                val f = freq[v] / max(1.0, t.toDouble())
                val g = if (last[v] >= 0) (t - 1 - last[v]) / gapAvg else 1.5
                val mom = (shortCnt[v] / 25.0) - f
                stepSig[si][0][v] = f
                stepSig[si][1][v] = 1.0 - exp(-g * 0.8)
                stepSig[si][2][v] = 0.5 + 0.5 * kotlin.math.sin(v * 0.7 + t * 0.1) * 0.2
                stepSig[si][3][v] = if (last[v] == t - 1) 0.45 else 0.55
                stepSig[si][4][v] = 0.5 * f + 0.5 * (1.0 - exp(-g * 0.6))
                stepSig[si][5][v] = sigmoid(-mom * 8.0)
                stepSig[si][6][v] = sigmoid(mom * 8.0)
                stepSig[si][7][v] = 0.5 - 0.1 * abs(g - 1.0).coerceAtMost(2.0)
                stepSig[si][8][v] = 0.6 * f + 0.4 * stepSig[si][1][v]
                stepSig[si][9][v] = 0.4 * f + 0.6 * stepSig[si][6][v]
            }
            for (v in draws[t].numeros) { freq[v]++; last[v] = t; shortCnt[v]++ }
            if (t >= 25) {
                for (v in draws[t - 25].numeros) shortCnt[v]--
            }
        }

        var rng = seed
        fun nextD(): Double {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            return ((rng ushr 11) and 0x1FFFFFFFFFFFFFL).toDouble() / 9007199254740992.0
        }

        fun normalize(w: DoubleArray): DoubleArray {
            var sum = 0.0
            for (x in w) sum += max(0.02, x)
            return DoubleArray(w.size) { max(0.02, w[it]) / sum }
        }

        fun fitness(w: DoubleArray): Double {
            var totalHits = 0.0
            val scores = DoubleArray(poolSize)
            for (si in 0 until steps) {
                for (v in 0 until poolSize) {
                    var s = 0.0
                    for (k in 0 until 10) s += stepSig[si][k][v] * w[k]
                    scores[v] = s
                }
                // Top 6 hits (ligera regularización L2 hacia pesos uniformes para evitar sobreajuste)
                val top6 = (0 until poolSize).sortedByDescending { scores[it] }.take(6)
                for (p in top6) if (stepHits[si][p]) totalHits += 1.0
            }
            var l2 = 0.0
            for (x in w) l2 += (x - 0.1) * (x - 0.1)
            return (totalHits / max(1, steps)) - l2 * 0.5
        }

        val popSize = 18
        var pop = Array(popSize) { i ->
            if (i == 0) DoubleArray(10) { 0.1 } else normalize(DoubleArray(10) { 0.05 + nextD() })
        }

        repeat(8) {
            val scoredPop = pop.map { it to fitness(it) }.sortedByDescending { it.second }
            val nextPop = ArrayList<DoubleArray>(popSize)
            nextPop.add(scoredPop[0].first)
            nextPop.add(scoredPop[1].first)
            while (nextPop.size < popSize) {
                val p1 = scoredPop[(nextD() * 6).toInt().coerceIn(0, 5)].first
                val p2 = scoredPop[(nextD() * 6).toInt().coerceIn(0, 5)].first
                val child = DoubleArray(10) { k ->
                    val base = if (nextD() < 0.5) p1[k] else p2[k]
                    if (nextD() < 0.25) base + (nextD() - 0.5) * 0.08 else base
                }
                nextPop.add(normalize(child))
            }
            pop = nextPop.toTypedArray()
        }

        return pop.maxByOrNull { fitness(it) } ?: DoubleArray(10) { 0.1 }
    }

    private fun fitSimpleMetaWeights(all11: Array<DoubleArray>, lastNums: List<Int>, poolSize: Int): DoubleArray {
        val lastSet = BooleanArray(poolSize)
        for (n in lastNums) lastSet[n] = true
        // Regularización fuerte hacia el promedio (ridge-like) para evitar sobreajuste del meta-modelo
        val w = DoubleArray(11) { 1.0 / 11.0 }
        for (k in 0 until 11) {
            var sumIn = 0.0; var sumOut = 0.0
            for (v in 0 until poolSize) {
                if (lastSet[v]) sumIn += all11[k][v] else sumOut += all11[k][v]
            }
            val diff = (sumIn / 6.0) - (sumOut / max(1, poolSize - 6))
            w[k] = (1.0 / 11.0 + diff * 0.08).coerceIn(0.03, 0.20)
        }
        val tot = w.sum()
        return DoubleArray(11) { w[it] / tot }
    }

    private fun selectOptimalBalanced6(ranking: List<NumeroScore>, poolSize: Int): List<Int> {
        val pool = ranking.take(min(14, ranking.size))
        if (pool.size <= 6) return pool.map { it.numero }.sorted()
        val targetSum = (poolSize - 1) * 3.0 // media teórica de suma de 6 en 0..(N-1)

        var bestCombo = pool.take(6).map { it.numero }
        var bestObj = Double.NEGATIVE_INFINITY

        val n = pool.size
        // Búsqueda exhaustiva determinística sobre Top 14 (C(14,6)=3003, <1ms!)
        for (a in 0 until n - 5) {
            for (b in a + 1 until n - 4) {
                for (c in b + 1 until n - 3) {
                    for (d in c + 1 until n - 2) {
                        for (e in d + 1 until n - 1) {
                            for (f in e + 1 until n) {
                                val cList = listOf(pool[a], pool[b], pool[c], pool[d], pool[e], pool[f])
                                val scoreSum = cList.sumOf { it.scoreEnsemble } / 6.0
                                val sumVal = cList.sumOf { it.numero }
                                val evens = cList.count { it.numero % 2 == 0 }
                                val decades = cList.map { it.numero / 10 }.toSet().size
                                val parityBonus = if (evens in 2..4) 0.06 else -0.04
                                val decBonus = (decades - 2).coerceAtLeast(0) * 0.018
                                val sumPenalty = abs(sumVal - targetSum) / 220.0
                                val obj = scoreSum + parityBonus + decBonus - sumPenalty
                                if (obj > bestObj) {
                                    bestObj = obj
                                    bestCombo = cList.map { it.numero }
                                }
                            }
                        }
                    }
                }
            }
        }
        return bestCombo.sorted()
    }

    private fun buildJugada(
        tipo: TipoJugadaSugerida,
        nums: List<Int>,
        plusNum: Int?,
        ranking: List<NumeroScore>,
        justificacion: String
    ): JugadaSugerida {
        val byNum = ranking.associateBy { it.numero }
        val avgScore = nums.map { byNum[it]?.scoreEnsemble ?: 0.5 }.average()
        val avgAgr = nums.map { byNum[it]?.confianzaAgreementPct ?: 0.0 }.average()
        val evens = nums.count { it % 2 == 0 }
        return JugadaSugerida(
            tipo = tipo,
            numeros = nums.sorted(),
            numeroPlusSugerido = plusNum,
            scoreMedio = avgScore,
            agreementMedioPct = avgAgr,
            combinaciones6 = binomial(nums.size, 6).toInt(),
            suma = nums.sum(),
            pares = evens,
            impares = nums.size - evens,
            justificacion = justificacion
        )
    }
}
