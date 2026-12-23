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

class AssetsBootstrap(private val context: Context, private val db: QuiniLotoDatabase) {
    suspend fun ensureSeededFromAssets() = withContext(Dispatchers.IO) {
        val dao = db.sorteoDao()
        if (dao.countByJuego(JuegoLotto.QUINI6.id) < 100) {
            val qItems = parseQuini6Asset()
            if (qItems.isNotEmpty()) {
                qItems.chunked(500).forEach { dao.insertAllIgnore(it) }
            }
        }
        if (dao.countByJuego(JuegoLotto.LOTO.id) < 100) {
            val lItems = parseLotoAsset()
            if (lItems.isNotEmpty()) {
                lItems.chunked(500).forEach { dao.insertAllIgnore(it) }
            }
        }
    }

    private fun parseQuini6Asset(): List<SorteoLottoEntity> {
        val out = ArrayList<SorteoLottoEntity>(7000)
        runCatching {
            context.assets.open("quini6.csv").bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line ->
                    val p = line.split(",")
                    if (p.size < 9) return@forEach
                    val fecha = p[0].trim()
                    val conc = p[1].trim().toIntOrNull() ?: return@forEach
                    val mod = ModalidadLotto.fromRaw(p[2]) ?: return@forEach
                    val nums = (3..8).mapNotNull { p[it].trim().toIntOrNull() }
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
            }
        }
        return out
    }

    private fun parseLotoAsset(): List<SorteoLottoEntity> {
        val out = ArrayList<SorteoLottoEntity>(3000)
        runCatching {
            context.assets.open("loto.csv").bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line ->
                    val p = line.split(",")
                    if (p.size < 9) return@forEach
                    val fecha = p[0].trim()
                    val conc = p[1].trim().toIntOrNull() ?: return@forEach
                    val mod = ModalidadLotto.fromRaw(p[2]) ?: return@forEach
                    val pool = if (p.size >= 11) p[10].trim().toIntOrNull() ?: (if (conc >= 3511) 46 else 42) else (if (conc >= 3511) 46 else 42)
                    val nums = (3..8).mapNotNull { p[it].trim().toIntOrNull() }
                    if (nums.size != 6 || nums.toSet().size != 6 || nums.any { it !in 0 until pool }) return@forEach
                    val plusVal = if (p.size >= 10) p[9].trim().toIntOrNull()?.takeIf { it in 0..9 } else null
                    out.add(
                        SorteoLottoEntity(
                            juego = JuegoLotto.LOTO.id,
                            concurso = conc,
                            fechaIso = fecha,
                            modalidad = mod.dbValue,
                            numerosCsv = nums.sorted().joinToString(","),
                            numeroPlus = plusVal,
                            poolSize = pool,
                            fuente = "observatoriodesorteos"
                        )
                    )
                }
            }
        }
        return out
    }
}

class AppPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("quini_loto_prefs", Context.MODE_PRIVATE)

    fun loadConfig(): AppConfig {
        val auto = prefs.getBoolean("auto_update", true)
        val soloActual = prefs.getBoolean("solo_era_actual_loto", true)
        val btWin = prefs.getInt("backtest_window", 100).coerceIn(40, 200)
        val weights = MetodoScoring.entries.associateWith { m ->
            prefs.getFloat("w_${m.id}", m.defaultWeight.toFloat()).toDouble().coerceIn(0.0, 1.0)
        }
        return AppConfig(
            autoUpdateEnabled = auto,
            soloEraActualLoto = soloActual,
            backtestWindow = btWin,
            weights = weights
        )
    }

    fun saveConfig(cfg: AppConfig) {
        val ed = prefs.edit()
            .putBoolean("auto_update", cfg.autoUpdateEnabled)
            .putBoolean("solo_era_actual_loto", cfg.soloEraActualLoto)
            .putInt("backtest_window", cfg.backtestWindow)
        cfg.weights.forEach { (m, v) -> ed.putFloat("w_${m.id}", v.toFloat()) }
        ed.apply()
    }

    fun saveLastSyncText(text: String) {
        prefs.edit().putString("last_sync_text", text).apply()
    }

    fun loadLastSyncText(): String = prefs.getString("last_sync_text", "Datos locales verificados (dic. 2026)") ?: "Datos locales verificados"
}
