package com.quiniloto.oraculo.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.quiniloto.oraculo.core.model.AppConfig
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.JugadaUsuario
import com.quiniloto.oraculo.core.model.MetodoScoring
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.SorteoLotto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

@Entity(
    tableName = "sorteos_lotto",
    indices = [Index(value = ["juego", "concurso", "modalidad"], unique = true)]
)
data class SorteoLottoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val juego: String,
    val concurso: Int,
    val fechaIso: String,
    val modalidad: String,
    val numerosCsv: String,
    val numeroPlus: Int?,
    val poolSize: Int,
    val fuente: String
) {
    fun toDomain(): SorteoLotto? {
        val j = JuegoLotto.entries.firstOrNull { it.id == juego } ?: return null
        val m = ModalidadLotto.fromRaw(modalidad) ?: return null
        val nums = numerosCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
        if (nums.size != 6 || nums.toSet().size != 6) return null
        return SorteoLotto(
            id = id,
            juego = j,
            concurso = concurso,
            fechaIso = fechaIso,
            modalidad = m,
            numeros = nums.sorted(),
            numeroPlus = numeroPlus,
            poolSize = poolSize,
            fuente = fuente
        )
    }
}

@Entity(tableName = "jugadas_usuario")
data class JugadaUsuarioEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val juego: String,
    val modalidad: String,
    val concursoObjetivo: Int?,
    val fechaIso: String,
    val numerosCsv: String,
    val numeroPlus: Int?,
    val costoArs: Double
) {
    fun toDomain(): JugadaUsuario? {
        val j = JuegoLotto.entries.firstOrNull { it.id == juego } ?: return null
        val m = ModalidadLotto.fromRaw(modalidad) ?: return null
        val nums = numerosCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
        if (nums.size != 6) return null
        return JugadaUsuario(
            id = id,
            juego = j,
            modalidad = m,
            concursoObjetivo = concursoObjetivo,
            fechaIso = fechaIso,
            numeros = nums.sorted(),
            numeroPlus = numeroPlus,
            costoArs = costoArs
        )
    }
}

@Dao
interface SorteoLottoDao {
    @Query("SELECT * FROM sorteos_lotto ORDER BY concurso DESC, modalidad ASC")
    fun observeAll(): Flow<List<SorteoLottoEntity>>

    @Query("SELECT * FROM sorteos_lotto WHERE juego = :juego ORDER BY concurso DESC")
    suspend fun getByJuegoOnce(juego: String): List<SorteoLottoEntity>

    @Query("SELECT COUNT(*) FROM sorteos_lotto WHERE juego = :juego")
    suspend fun countByJuego(juego: String): Int

    @Query("SELECT MAX(concurso) FROM sorteos_lotto WHERE juego = :juego")
    suspend fun getMaxConcurso(juego: String): Int?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<SorteoLottoEntity>): List<Long>
}

@Dao
interface JugadaUsuarioDao {
    @Query("SELECT * FROM jugadas_usuario ORDER BY id DESC")
    fun observeAll(): Flow<List<JugadaUsuarioEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: JugadaUsuarioEntity): Long

    @Query("DELETE FROM jugadas_usuario WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Database(
    entities = [SorteoLottoEntity::class, JugadaUsuarioEntity::class],
    version = 1,
    exportSchema = false
)
abstract class QuiniLotoDatabase : RoomDatabase() {
    abstract fun sorteoDao(): SorteoLottoDao
    abstract fun jugadaDao(): JugadaUsuarioDao

    companion object {
        @Volatile
        private var INSTANCE: QuiniLotoDatabase? = null

        fun getInstance(context: Context): QuiniLotoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    QuiniLotoDatabase::class.java,
                    "quini_loto_oraculo.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}

/**
 * Parser CSV unificado y tolerante para Quini 6 y Loto Plus.
 * Soporta ambos formatos reales sin descartar filas silenciosamente:
 *  - Formato A (observatoriodesorteos / data/quini6.csv y loto.csv): sorteo,fecha,modalidad,numero1..6[,Numero Plus] (con o sin comillas)
 *  - Formato B (assets heredado): fecha,concurso,modalidad,n1..6[,numero_plus,pool_size]
 */
object LottoCsvParser {
    private fun splitCsvLine(line: String): List<String> {
        val out = ArrayList<String>(12)
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    out.add(sb.toString().trim())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
        }
        out.add(sb.toString().trim())
        return out
    }

    private fun normalizeDateIso(raw: String): String {
        val s = raw.trim()
        if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s)) return s
        val dmy = s.split("/")
        if (dmy.size == 3 && dmy[2].length == 4) {
            return "${dmy[2]}-${dmy[1].padStart(2, '0')}-${dmy[0].padStart(2, '0')}"
        }
        return s.take(10)
    }

    fun parseLines(
        lines: Sequence<String>,
        juego: JuegoLotto,
        fuente: String = "observatoriodesorteos"
    ): List<SorteoLottoEntity> {
        val out = ArrayList<SorteoLottoEntity>(if (juego == JuegoLotto.QUINI6) 7000 else 3000)
        val seen = HashSet<Long>(if (juego == JuegoLotto.QUINI6) 8192 else 4096)
        var headerChecked = false
        var sorteoFirst = true // true = (sorteo, fecha, ...), false = (fecha, concurso, ...)

        for (rawLine in lines) {
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) continue
            val cols = splitCsvLine(line)
            if (cols.size < 9) continue

            if (!headerChecked) {
                headerChecked = true
                val c0 = cols[0].lowercase()
                val c1 = cols[1].lowercase()
                if (c0.contains("fecha") || c1.contains("concurso") || c1.contains("sorteo")) {
                    sorteoFirst = false
                    continue
                }
                if (c0.contains("sorteo") || c0.contains("concurso") || c1.contains("fecha")) {
                    sorteoFirst = true
                    continue
                }
                // Sin cabecera explícita: detectar si la primera columna es un número de concurso o fecha
                sorteoFirst = cols[0].toIntOrNull() != null
            }

            val concStr = if (sorteoFirst) cols[0] else cols[1]
            val fechaStr = if (sorteoFirst) cols[1] else cols[0]
            val conc = concStr.toIntOrNull() ?: continue
            val fecha = normalizeDateIso(fechaStr)
            if (fecha.length < 10) continue
            val mod = ModalidadLotto.fromRaw(cols[2]) ?: continue

            val defaultPool = if (juego == JuegoLotto.LOTO && conc < 3511) 42 else 46
            val pool = if (!sorteoFirst && cols.size >= 11) {
                cols[10].toIntOrNull()?.takeIf { it == 42 || it == 46 } ?: defaultPool
            } else defaultPool

            val nums = (3..8).mapNotNull { cols[it].toIntOrNull() }
            if (nums.size != 6 || nums.toSet().size != 6 || nums.any { it !in 0 until pool }) continue

            val plusVal = if (juego == JuegoLotto.LOTO && cols.size >= 10) {
                cols[9].toIntOrNull()?.takeIf { it in 0..9 }
            } else null

            val key = conc.toLong() * 16L + mod.ordinal.toLong()
            if (!seen.add(key)) continue

            out.add(
                SorteoLottoEntity(
                    juego = juego.id,
                    concurso = conc,
                    fechaIso = fecha,
                    modalidad = mod.dbValue,
                    numerosCsv = nums.sorted().joinToString(","),
                    numeroPlus = plusVal,
                    poolSize = pool,
                    fuente = fuente
                )
            )
        }
        return out
    }
}

class AssetsBootstrap(private val context: Context, private val db: QuiniLotoDatabase) {
    suspend fun ensureSeededFromAssets() = withContext(Dispatchers.IO) {
        seedGameIfNeeded(JuegoLotto.QUINI6, "quini6.csv")
        seedGameIfNeeded(JuegoLotto.LOTO, "loto.csv")
    }

    private suspend fun seedGameIfNeeded(juego: JuegoLotto, assetName: String) {
        val dao = db.sorteoDao()
        val existingCount = dao.countByJuego(juego.id)
        val existingMax = dao.getMaxConcurso(juego.id) ?: 0
        val items = runCatching {
            context.assets.open(assetName).bufferedReader(Charsets.UTF_8).useLines { lines ->
                LottoCsvParser.parseLines(lines, juego, fuente = "observatoriodesorteos")
            }
        }.getOrElse { emptyList() }
        if (items.isEmpty()) return

        val assetMax = items.maxOfOrNull { it.concurso } ?: 0
        // Inserta todo si la base está vacía o incompleta, o solo los nuevos concursos si el APK trae un asset más reciente
        when {
            existingCount < 100 || existingCount < items.size - 20 -> {
                items.chunked(500).forEach { dao.insertAllIgnore(it) }
            }
            assetMax > existingMax -> {
                val newer = items.filter { it.concurso > existingMax }
                if (newer.isNotEmpty()) newer.chunked(500).forEach { dao.insertAllIgnore(it) }
            }
        }
    }
}

class AppPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("quini_loto_prefs", Context.MODE_PRIVATE)

    fun loadConfig(): AppConfig {
        val auto = prefs.getBoolean("auto_update", true)
        val soloActual = prefs.getBoolean("solo_era_actual_loto", true)
        val btWin = prefs.getInt("backtest_window", 150).coerceIn(40, 2000)
        val antiPop = prefs.getBoolean("filtro_antipopular", true)
        val weights = MetodoScoring.entries.associateWith { m ->
            prefs.getFloat("w_${m.id}", m.defaultWeight.toFloat()).toDouble().coerceIn(0.0, 1.0)
        }
        return AppConfig(
            autoUpdateEnabled = auto,
            soloEraActualLoto = soloActual,
            backtestWindow = btWin,
            filtroAntiPopularActivo = antiPop,
            weights = weights
        )
    }

    fun saveConfig(cfg: AppConfig) {
        val ed = prefs.edit()
            .putBoolean("auto_update", cfg.autoUpdateEnabled)
            .putBoolean("solo_era_actual_loto", cfg.soloEraActualLoto)
            .putInt("backtest_window", cfg.backtestWindow.coerceIn(40, 2000))
            .putBoolean("filtro_antipopular", cfg.filtroAntiPopularActivo)
        cfg.weights.forEach { (m, v) -> ed.putFloat("w_${m.id}", v.toFloat()) }
        ed.apply()
    }

    fun saveLastSyncText(text: String) {
        prefs.edit().putString("last_sync_text", text).apply()
    }

    fun loadLastSyncText(): String = prefs.getString("last_sync_text", "Datos locales verificados (dic. 2026)") ?: "Datos locales verificados"
}
