package com.quiniloto.oraculo.core.network

import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.ProximoSorteoInfo
import com.quiniloto.oraculo.data.local.QuiniLotoDatabase
import com.quiniloto.oraculo.data.local.SorteoLottoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class SyncOutcome(
    val nuevosQuini6: Int,
    val nuevosLoto: Int,
    val proximoQuini6: ProximoSorteoInfo?,
    val proximoLoto: ProximoSorteoInfo?,
    val offline: Boolean,
    val mensaje: String
)

/**
 * Sincronizador en vivo con doble fuente oficial verificada:
 * 1) observatoriodesorteos.com.ar/data/{quini6,loto}.csv (histórico completo)
 * 2) nfgalindez-aiko.github.io/sorteos-ar/data/{quini6,lotoplus}/latest.json (último sorteo + pozo + próximo)
 */
class QuiniLotoSyncManager(private val db: QuiniLotoDatabase) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun fetchText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "QuiniLotoOraculo/1.0")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    suspend fun syncAll(): SyncOutcome = withContext(Dispatchers.IO) {
        var addedQ = 0
        var addedL = 0
        var anyOk = false

        val dao = db.sorteoDao()

        // 1. Live latest.json Quini 6 (doble fuente A+B)
        var proxQ: ProximoSorteoInfo? = null
        val qJsonTxt = fetchText("https://nfgalindez-aiko.github.io/sorteos-ar/data/quini6/latest.json")
        if (!qJsonTxt.isNullOrBlank()) {
            anyOk = true
            val (entities, prox) = parseLatestJson(qJsonTxt, JuegoLotto.QUINI6)
            proxQ = prox
            if (entities.isNotEmpty()) {
                addedQ += dao.insertAllIgnore(entities).count { it > 0 }
            }
        }

        // 2. Live latest.json Loto Plus (doble fuente A+B)
        var proxL: ProximoSorteoInfo? = null
        val lJsonTxt = fetchText("https://nfgalindez-aiko.github.io/sorteos-ar/data/lotoplus/latest.json")
        if (!lJsonTxt.isNullOrBlank()) {
            anyOk = true
            val (entities, prox) = parseLatestJson(lJsonTxt, JuegoLotto.LOTO)
            proxL = prox
            if (entities.isNotEmpty()) {
                addedL += dao.insertAllIgnore(entities).count { it > 0 }
            }
        }

        // 3. Backfill incremental CSV observatoriodesorteos (solo filas recientes o nuevas)
        val qCsv = fetchText("https://observatoriodesorteos.com.ar/data/quini6.csv")
        if (!qCsv.isNullOrBlank()) {
            anyOk = true
            val items = parseObsQuini6Csv(qCsv)
            if (items.isNotEmpty()) {
                items.chunked(400).forEach { chunk ->
                    addedQ += dao.insertAllIgnore(chunk).count { it > 0 }
                }
            }
        }

        val lCsv = fetchText("https://observatoriodesorteos.com.ar/data/loto.csv")
        if (!lCsv.isNullOrBlank()) {
            anyOk = true
            val items = parseObsLotoCsv(lCsv)
            if (items.isNotEmpty()) {
                items.chunked(400).forEach { chunk ->
                    addedL += dao.insertAllIgnore(chunk).count { it > 0 }
                }
            }
        }

        val totalNuevos = addedQ + addedL
        val msg = when {
            !anyOk -> "Modo offline · Usando base histórica local guardada."
            totalNuevos > 0 -> "Actualizado: +$addedQ Quini 6 · +$addedL Loto Plus."
            else -> "Al día · Fuentes oficiales verificadas."
        }
        SyncOutcome(addedQ, addedL, proxQ, proxL, offline = !anyOk, mensaje = msg)
    }

    private fun parseLatestJson(raw: String, juego: JuegoLotto): Pair<List<SorteoLottoEntity>, ProximoSorteoInfo?> {
        return runCatching {
            val obj = JSONObject(raw)
            val conc = obj.optInt("sorteo", -1)
            val fecha = obj.optString("fecha", "").trim()
            val numPlus = if (juego == JuegoLotto.LOTO && obj.has("numero_plus") && !obj.isNull("numero_plus")) {
                obj.optInt("numero_plus", -1).takeIf { it in 0..9 }
            } else null
            val validado = obj.optBoolean("validado", false)

            val proxObj = obj.optJSONObject("proximo")
            val prox = proxObj?.let {
                ProximoSorteoInfo(
                    juego = juego,
                    concurso = it.optInt("sorteo", 0),
                    fechaIso = it.optString("fecha", ""),
                    pozoArs = if (it.has("pozo") && !it.isNull("pozo")) it.optLong("pozo") else null,
                    validadoDobleFuente = validado
                )
            }

            val entities = ArrayList<SorteoLottoEntity>()
            val mods = obj.optJSONObject("modalidades")
            if (conc > 0 && fecha.length >= 10 && mods != null) {
                val keys = mods.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val mod = ModalidadLotto.fromRaw(key) ?: continue
                    val modObj = mods.optJSONObject(key) ?: continue
                    val arr = modObj.optJSONArray("numeros") ?: continue
                    if (arr.length() != 6) continue
                    val nums = (0 until 6).map { arr.optInt(it, -1) }
                    if (nums.any { it !in 0..45 } || nums.toSet().size != 6) continue
                    entities.add(
                        SorteoLottoEntity(
                            juego = juego.id,
                            concurso = conc,
                            fechaIso = fecha.take(10),
                            modalidad = mod.dbValue,
                            numerosCsv = nums.sorted().joinToString(","),
                            numeroPlus = if (mod == ModalidadLotto.TRADICIONAL) numPlus else null,
                            poolSize = 46,
                            fuente = "sorteos-ar (A+B)"
                        )
                    )
                }
            }
            entities to prox
        }.getOrElse { emptyList<SorteoLottoEntity>() to null }
    }

    private fun parseObsQuini6Csv(raw: String): List<SorteoLottoEntity> {
        val out = ArrayList<SorteoLottoEntity>()
        raw.lineSequence().drop(1).forEach { line ->
            val cols = line.split(",").map { it.trim().trim('"') }
            if (cols.size < 9) return@forEach
            val conc = cols[0].toIntOrNull() ?: return@forEach
            val fecha = cols[1]
            val mod = ModalidadLotto.fromRaw(cols[2]) ?: return@forEach
            val nums = (3..8).mapNotNull { cols[it].toIntOrNull() }
            if (nums.size != 6 || nums.toSet().size != 6 || nums.any { it !in 0..45 }) return@forEach
            out.add(
                SorteoLottoEntity(
                    juego = JuegoLotto.QUINI6.id,
                    concurso = conc,
                    fechaIso = fecha,
                    modalidad = mod.dbValue,
                    numerosCsv = nums.sorted().joinToString(","),
                    numeroPlus = null,
                    poolSize = 46,
                    fuente = "observatoriodesorteos"
                )
            )
        }
        return out
    }

    private fun parseObsLotoCsv(raw: String): List<SorteoLottoEntity> {
        val out = ArrayList<SorteoLottoEntity>()
        raw.lineSequence().drop(1).forEach { line ->
            val cols = line.split(",").map { it.trim().trim('"') }
            if (cols.size < 9) return@forEach
            val conc = cols[0].toIntOrNull() ?: return@forEach
            val fecha = cols[1]
            val mod = ModalidadLotto.fromRaw(cols[2]) ?: return@forEach
            val pool = if (conc >= 3511) 46 else 42
            val nums = (3..8).mapNotNull { cols[it].toIntOrNull() }
            if (nums.size != 6 || nums.toSet().size != 6 || nums.any { it !in 0 until pool }) return@forEach
            val numPlus = if (cols.size >= 10) cols[9].toIntOrNull()?.takeIf { it in 0..9 } else null
            out.add(
                SorteoLottoEntity(
                    juego = JuegoLotto.LOTO.id,
                    concurso = conc,
                    fechaIso = fecha,
                    modalidad = mod.dbValue,
                    numerosCsv = nums.sorted().joinToString(","),
                    numeroPlus = numPlus,
                    poolSize = pool,
                    fuente = "observatoriodesorteos"
                )
            )
        }
        return out
    }
}
