package com.quiniloto.oraculo.core.analytics

import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.JugadaUsuario
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.ResumenControlJugadas
import com.quiniloto.oraculo.core.model.SorteoLotto

/**
 * Módulo aislado de Control de Jugadas y Valor Esperado / Premios estimativos.
 * Separado completamente del Oráculo estadístico.
 */
object ControlJugadasEngine {

    fun verificarTodas(
        jugadas: List<JugadaUsuario>,
        sorteos: List<SorteoLotto>
    ): Pair<List<JugadaUsuario>, ResumenControlJugadas> {
        val byKey = sorteos.associateBy { Triple(it.juego, it.concurso, it.modalidad) }
        val byGameModSorted = sorteos
            .groupBy { it.juego to it.modalidad }
            .mapValues { (_, list) -> list.sortedWith(compareBy<SorteoLotto> { it.fechaIso }.thenBy { it.concurso }) }

        val dist = IntArray(7)
        var verifCount = 0
        var bestHit = 0
        var sumHits = 0
        var costoTotal = 0.0
        var premioTotal = 0.0

        val evaluadas = jugadas.map { j ->
            costoTotal += j.costoArs
            val official: SorteoLotto? = if (j.concursoObjetivo != null) {
                byKey[Triple(j.juego, j.concursoObjetivo, j.modalidad)]
            } else {
                val modList = byGameModSorted[j.juego to j.modalidad].orEmpty()
                modList.firstOrNull { it.fechaIso == j.fechaIso }
                    ?: modList.firstOrNull { it.fechaIso > j.fechaIso }
            }

            if (official == null) {
                j.copy(verificada = false, estadoTexto = "Pendiente de sorteo oficial")
            } else {
                val hitsList = j.numeros.filter { it in official.numeros }.sorted()
                val hits = hitsList.size
                val hitPlus = j.juego == JuegoLotto.LOTO &&
                    j.numeroPlus != null &&
                    official.numeroPlus != null &&
                    j.numeroPlus == official.numeroPlus
                val premio = estimarPremioReferencia(j.juego, j.modalidad, hits, hitPlus, j.costoArs)

                verifCount++
                sumHits += hits
                if (hits > bestHit) bestHit = hits
                dist[hits.coerceIn(0, 6)]++
                premioTotal += premio

                val estado = when {
                    hits == 6 -> "¡PREMIO MAYOR! (6 aciertos${if (hitPlus) " + N° Plus" else ""})"
                    hits == 5 -> "5 aciertos (2° premio${if (hitPlus) " + Plus" else ""})"
                    hits == 4 -> "4 aciertos (3° premio${if (hitPlus) " + Plus" else ""})"
                    hits == 3 && j.juego == JuegoLotto.LOTO -> "3 aciertos${if (hitPlus) " + N° Plus" else ""}"
                    else -> "$hits acierto${if (hits == 1) "" else "s"} · Conc. ${official.concurso}"
                }

                j.copy(
                    verificada = true,
                    aciertos = hits,
                    acertoPlus = hitPlus,
                    numerosAcertados = hitsList,
                    premioEstimadoArs = premio,
                    estadoTexto = estado
                )
            }
        }

        val roi = if (costoTotal > 0.0) ((premioTotal - costoTotal) / costoTotal) * 100.0 else 0.0
        val resumen = ResumenControlJugadas(
            totalJugadas = jugadas.size,
            verificadas = verifCount,
            pendientes = jugadas.size - verifCount,
            mejorAcierto = bestHit,
            promedioAciertos = if (verifCount > 0) sumHits.toDouble() / verifCount else 0.0,
            costoTotalArs = costoTotal,
            premioTotalArs = premioTotal,
            roiPct = roi,
            distribucionAciertos = dist
        )
        return evaluadas to resumen
    }

    /**
     * Tabla de referencia orientativa (los pozos reales son pozo-compartido oficiales).
     */
    private fun estimarPremioReferencia(
        juego: JuegoLotto,
        modalidad: ModalidadLotto,
        hits: Int,
        hitPlus: Boolean,
        costo: Double
    ): Double {
        val base = when (juego) {
            JuegoLotto.QUINI6 -> when (hits) {
                6 -> 500_000_000.0
                5 -> if (modalidad == ModalidadLotto.TRADICIONAL || modalidad == ModalidadLotto.LA_SEGUNDA) 1_500_000.0 else 0.0
                4 -> if (modalidad == ModalidadLotto.TRADICIONAL || modalidad == ModalidadLotto.LA_SEGUNDA) 45_000.0 else 0.0
                else -> 0.0
            }
            JuegoLotto.LOTO -> when (hits) {
                6 -> 800_000_000.0
                5 -> 2_000_000.0
                4 -> 50_000.0
                3 -> if (modalidad == ModalidadLotto.TRADICIONAL) maxOf(costo, 2_000.0) else 0.0
                else -> 0.0
            }
        }
        return if (hitPlus && hits >= 3) base * 2.0 else base
    }
}
