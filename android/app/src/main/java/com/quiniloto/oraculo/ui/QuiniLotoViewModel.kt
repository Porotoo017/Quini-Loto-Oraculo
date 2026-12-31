package com.quiniloto.oraculo.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quiniloto.oraculo.core.analytics.BacktestEngine
import com.quiniloto.oraculo.core.analytics.ControlJugadasEngine
import com.quiniloto.oraculo.core.analytics.OraculoScoringEngine
import com.quiniloto.oraculo.core.model.AnalisisOraculoResult
import com.quiniloto.oraculo.core.model.AppConfig
import com.quiniloto.oraculo.core.model.BacktestResult
import com.quiniloto.oraculo.core.model.ConcursoResumen
import com.quiniloto.oraculo.core.model.JuegoLotto
import com.quiniloto.oraculo.core.model.JugadaSugerida
import com.quiniloto.oraculo.core.model.JugadaUsuario
import com.quiniloto.oraculo.core.model.MetodoScoring
import com.quiniloto.oraculo.core.model.ModalidadLotto
import com.quiniloto.oraculo.core.model.ProximoSorteoInfo
import com.quiniloto.oraculo.core.model.ResumenControlJugadas
import com.quiniloto.oraculo.core.model.SorteoLotto
import com.quiniloto.oraculo.core.model.fechaHoyAr
import com.quiniloto.oraculo.core.network.QuiniLotoSyncManager
import com.quiniloto.oraculo.data.local.AppPrefsStore
import com.quiniloto.oraculo.data.local.AssetsBootstrap
import com.quiniloto.oraculo.data.local.JugadaUsuarioEntity
import com.quiniloto.oraculo.data.local.QuiniLotoDatabase
import com.quiniloto.oraculo.workers.AutoSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val activeJuego: JuegoLotto = JuegoLotto.QUINI6,
    val activeModalidad: ModalidadLotto = ModalidadLotto.TRADICIONAL,
    val isBootstrapping: Boolean = true,
    val isSyncing: Boolean = false,
    val isComputing: Boolean = false,
    val syncMessage: String = "Preparando histórico...",
    val proximoQuini6: ProximoSorteoInfo? = null,
    val proximoLoto: ProximoSorteoInfo? = null,
    val totalQuini6Draws: Int = 0,
    val totalLotoDraws: Int = 0,
    val recentQuini6: List<ConcursoResumen> = emptyList(),
    val recentLoto: List<ConcursoResumen> = emptyList(),
    val analisis: AnalisisOraculoResult? = null,
    val backtest: BacktestResult? = null,
    val jugadasEvaluadas: List<JugadaUsuario> = emptyList(),
    val resumenJugadas: ResumenControlJugadas = ResumenControlJugadas(0, 0, 0, 0, 0.0, 0.0, 0.0, 0.0, IntArray(7)),
    val config: AppConfig = AppConfig(),
    val toast: String? = null
)

class QuiniLotoViewModel(application: Application) : AndroidViewModel(application) {
    private val db = QuiniLotoDatabase.getInstance(application)
    private val prefs = AppPrefsStore(application)
    private val syncManager = QuiniLotoSyncManager(db)

    private val activeJuegoState = MutableStateFlow(JuegoLotto.QUINI6)
    private val activeModState = MutableStateFlow(ModalidadLotto.TRADICIONAL)
    private val configState = MutableStateFlow(prefs.loadConfig())
    private val isBootstrapping = MutableStateFlow(true)
    private val isSyncing = MutableStateFlow(false)
    private val isComputing = MutableStateFlow(false)
    private val syncMessage = MutableStateFlow(prefs.loadLastSyncText())
    private val proximoQuini6State = MutableStateFlow<ProximoSorteoInfo?>(null)
    private val proximoLotoState = MutableStateFlow<ProximoSorteoInfo?>(null)
    private val analisisState = MutableStateFlow<AnalisisOraculoResult?>(null)
    private val backtestState = MutableStateFlow<BacktestResult?>(null)
    private val toastState = MutableStateFlow<String?>(null)
    private var lastSyncEpochMs: Long = 0L

    private val allDrawsFlow = db.sorteoDao().observeAll()
        .map { list -> list.mapNotNull { it.toDomain() } }
        .flowOn(Dispatchers.Default)

    private val rawJugadasFlow = db.jugadaDao().observeAll()
        .map { list -> list.mapNotNull { it.toDomain() } }
        .flowOn(Dispatchers.Default)

    private val verifiedJugadasFlow = combine(rawJugadasFlow, allDrawsFlow) { jugs, draws ->
        ControlJugadasEngine.verificarTodas(jugs, draws)
    }.conflate().flowOn(Dispatchers.Default)

    private val metaFlow = combine(
        activeJuegoState, activeModState, isBootstrapping, isSyncing, isComputing
    ) { j, m, boot, sync, comp -> arrayOf<Any>(j, m, boot, sync, comp) }

    private val extraFlow = combine(
        syncMessage, proximoQuini6State, proximoLotoState, configState, toastState
    ) { sm, pq, pl, cfg, tst -> arrayOf<Any?>(sm, pq, pl, cfg, tst) }

    val uiState: StateFlow<MainUiState> = combine(
        metaFlow,
        extraFlow,
        allDrawsFlow,
        analisisState,
        backtestState,
        verifiedJugadasFlow
    ) { values ->
        val meta = values[0] as Array<*>
        val extra = values[1] as Array<*>
        @Suppress("UNCHECKED_CAST")
        val draws = values[2] as List<SorteoLotto>
        val an = values[3] as AnalisisOraculoResult?
        val bt = values[4] as BacktestResult?
        @Suppress("UNCHECKED_CAST")
        val verif = values[5] as Pair<List<JugadaUsuario>, ResumenControlJugadas>

        MainUiState(
            activeJuego = meta[0] as JuegoLotto,
            activeModalidad = meta[1] as ModalidadLotto,
            isBootstrapping = meta[2] as Boolean,
            isSyncing = meta[3] as Boolean,
            isComputing = meta[4] as Boolean,
            syncMessage = extra[0] as String,
            proximoQuini6 = extra[1] as ProximoSorteoInfo?,
            proximoLoto = extra[2] as ProximoSorteoInfo?,
            totalQuini6Draws = draws.count { it.juego == JuegoLotto.QUINI6 },
            totalLotoDraws = draws.count { it.juego == JuegoLotto.LOTO },
            recentQuini6 = buildRecentConcursos(draws, JuegoLotto.QUINI6, 12),
            recentLoto = buildRecentConcursos(draws, JuegoLotto.LOTO, 12),
            analisis = an,
            backtest = bt,
            jugadasEvaluadas = verif.first,
            resumenJugadas = verif.second,
            config = extra[3] as AppConfig,
            toast = extra[4] as String?
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, MainUiState())

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { AssetsBootstrap(getApplication(), db).ensureSeededFromAssets() }
            }
            isBootstrapping.value = false
            AutoSyncWorker.schedule(getApplication(), configState.value.autoUpdateEnabled)
            refreshNow()
        }

        viewModelScope.launch {
            combine(allDrawsFlow, activeJuegoState, activeModState, configState) { draws, juego, mod, cfg ->
                arrayOf<Any>(draws, juego, mod, cfg)
            }.conflate().collectLatest { arr ->
                @Suppress("UNCHECKED_CAST")
                val draws = arr[0] as List<SorteoLotto>
                val juego = arr[1] as JuegoLotto
                val mod = arr[2] as ModalidadLotto
                val cfg = arr[3] as AppConfig
                if (draws.isEmpty()) return@collectLatest

                isComputing.value = true
                // Paso 1: calcular primero los 12 métodos y emitir instantáneamente
                val computed = withContext(Dispatchers.Default) {
                    runCatching {
                        OraculoScoringEngine.analyze(
                            allDrawsForGame = draws,
                            juego = juego,
                            modalidad = mod,
                            weightsInput = cfg.weights,
                            soloEraActualLoto = cfg.soloEraActualLoto,
                            crossGameDraws = draws.filter { it.juego != juego },
                            filtroAntiPopular = cfg.filtroAntiPopularActivo
                        )
                    }.getOrNull()
                }
                if (computed != null) {
                    analisisState.value = computed
                }
                isComputing.value = false

                // Paso 2: backtest walk-forward honesto en segundo plano sin bloquear UI
                val bt = withContext(Dispatchers.Default) {
                    runCatching {
                        BacktestEngine.runWalkForward(
                            allDrawsForGame = draws,
                            juego = juego,
                            modalidad = mod,
                            weights = cfg.weights,
                            evalCount = cfg.backtestWindow,
                            soloEraActualLoto = cfg.soloEraActualLoto,
                            crossGameDraws = draws.filter { it.juego != juego }
                        )
                    }.getOrNull()
                }
                if (bt != null) {
                    backtestState.value = bt
                }
            }
        }
    }

    fun selectJuego(juego: JuegoLotto) {
        if (activeJuegoState.value == juego) return
        activeJuegoState.value = juego
        if (activeModState.value !in juego.modalidades) {
            activeModState.value = ModalidadLotto.TRADICIONAL
        }
    }

    fun selectModalidad(mod: ModalidadLotto) {
        activeModState.value = mod
    }

    fun refreshIfStale(maxAgeMs: Long = 15L * 60L * 1000L) {
        if (!configState.value.autoUpdateEnabled) return
        val now = System.currentTimeMillis()
        if (now - lastSyncEpochMs >= maxAgeMs) {
            refreshNow(silent = true)
        }
    }

    fun refreshNow(silent: Boolean = false) {
        if (isSyncing.value) return
        lastSyncEpochMs = System.currentTimeMillis()
        viewModelScope.launch {
            isSyncing.value = true
            val res = runCatching { syncManager.syncAll() }
            val out = res.getOrNull()
            if (out != null) {
                syncMessage.value = out.mensaje
                prefs.saveLastSyncText(out.mensaje)
                if (out.proximoQuini6 != null) proximoQuini6State.value = out.proximoQuini6
                if (out.proximoLoto != null) proximoLotoState.value = out.proximoLoto
                if (!silent || out.mensaje.contains("+") || out.mensaje.contains("nuevo", ignoreCase = true)) {
                    toastState.value = out.mensaje
                }
            } else {
                val errMsg = "Sin conexión o error al sincronizar · Usando base local guardada."
                syncMessage.value = errMsg
                if (!silent) toastState.value = errMsg
            }
            isSyncing.value = false
        }
    }

    fun updateWeight(metodo: MetodoScoring, value: Double) {
        val cur = configState.value
        val updated = cur.weights.toMutableMap()
        updated[metodo] = value.coerceIn(0.0, 1.0)
        val next = cur.copy(weights = updated)
        configState.value = next
        prefs.saveConfig(next)
    }

    fun resetDefaultWeights() {
        val next = configState.value.copy(
            weights = MetodoScoring.entries.associateWith { it.defaultWeight }
        )
        configState.value = next
        prefs.saveConfig(next)
        toastState.value = "Pesos restablecidos al equilibrio base."
    }

    fun applyEqualWeights() {
        val eq = 1.0 / MetodoScoring.entries.size
        val next = configState.value.copy(
            weights = MetodoScoring.entries.associateWith { eq }
        )
        configState.value = next
        prefs.saveConfig(next)
        toastState.value = "Pesos iguales aplicados a los 12 métodos."
    }

    fun applyGeneticWeights() {
        val gen = analisisState.value?.pesosGeneticosOptimizados ?: return
        val next = configState.value.copy(weights = gen)
        configState.value = next
        prefs.saveConfig(next)
        toastState.value = "Pesos optimizados por Algoritmo Genético aplicados."
    }

    fun toggleAutoUpdate(enabled: Boolean) {
        val next = configState.value.copy(autoUpdateEnabled = enabled)
        configState.value = next
        prefs.saveConfig(next)
        AutoSyncWorker.schedule(getApplication(), enabled)
    }

    fun toggleSoloEraActualLoto(enabled: Boolean) {
        val next = configState.value.copy(soloEraActualLoto = enabled)
        configState.value = next
        prefs.saveConfig(next)
    }

    fun setBacktestWindow(win: Int) {
        val next = configState.value.copy(backtestWindow = win.coerceIn(40, 2000))
        configState.value = next
        prefs.saveConfig(next)
    }

    fun toggleFiltroAntiPopular(enabled: Boolean) {
        val next = configState.value.copy(filtroAntiPopularActivo = enabled)
        configState.value = next
        prefs.saveConfig(next)
        toastState.value = if (enabled) {
            "Filtro Anti-Populares activado (≤3 n° ≤31, 0 consecutivos)."
        } else {
            "Filtro Anti-Populares desactivado."
        }
    }

    fun guardarJugadaSugerida(sug: JugadaSugerida, costoArs: Double = 0.0) {
        val juego = activeJuegoState.value
        val mod = activeModState.value
        val proxConc = if (juego == JuegoLotto.QUINI6) proximoQuini6State.value?.concurso else proximoLotoState.value?.concurso
        val proxFecha = (if (juego == JuegoLotto.QUINI6) proximoQuini6State.value?.fechaIso else proximoLotoState.value?.fechaIso)
            ?.takeIf { it.length >= 10 } ?: fechaHoyAr()

        val nums6 = sug.numeros.take(6).sorted()
        guardarJugadaManual(
            juego = juego,
            modalidad = mod,
            concursoObjetivo = proxConc,
            fechaIso = proxFecha,
            numeros = nums6,
            numeroPlus = sug.numeroPlusSugerido,
            costoArs = costoArs
        )
    }

    fun guardarJugadaManual(
        juego: JuegoLotto,
        modalidad: ModalidadLotto,
        concursoObjetivo: Int?,
        fechaIso: String,
        numeros: List<Int>,
        numeroPlus: Int?,
        costoArs: Double
    ) {
        if (numeros.size != 6 || numeros.toSet().size != 6) {
            toastState.value = "Elegí exactamente 6 números distintos."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            db.jugadaDao().insert(
                JugadaUsuarioEntity(
                    juego = juego.id,
                    modalidad = modalidad.dbValue,
                    concursoObjetivo = concursoObjetivo,
                    fechaIso = fechaIso.take(10),
                    numerosCsv = numeros.sorted().joinToString(","),
                    numeroPlus = if (juego == JuegoLotto.LOTO) numeroPlus else null,
                    costoArs = costoArs.coerceAtLeast(0.0)
                )
            )
            toastState.value = "Jugada guardada en Control · Se verificará automáticamente."
        }
    }

    fun eliminarJugada(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.jugadaDao().deleteById(id)
            toastState.value = "Jugada eliminada."
        }
    }

    fun guardarRuedaCompleta(rueda: List<JugadaSugerida>) {
        val juego = activeJuegoState.value
        val mod = activeModState.value
        val proxConc = if (juego == JuegoLotto.QUINI6) proximoQuini6State.value?.concurso else proximoLotoState.value?.concurso
        val proxFecha = (if (juego == JuegoLotto.QUINI6) proximoQuini6State.value?.fechaIso else proximoLotoState.value?.fechaIso)
            ?.takeIf { it.length >= 10 } ?: fechaHoyAr()
        viewModelScope.launch(Dispatchers.IO) {
            rueda.forEach { sug ->
                val nums = sug.numeros.take(6).sorted()
                if (nums.size == 6 && nums.toSet().size == 6) {
                    db.jugadaDao().insert(
                        JugadaUsuarioEntity(
                            juego = juego.id,
                            modalidad = mod.dbValue,
                            concursoObjetivo = proxConc,
                            fechaIso = proxFecha,
                            numerosCsv = nums.joinToString(","),
                            numeroPlus = if (juego == JuegoLotto.LOTO) sug.numeroPlusSugerido else null,
                            costoArs = 0.0
                        )
                    )
                }
            }
            toastState.value = "Rueda de ${rueda.size} boletas guardada en Control automático."
        }
    }

    private fun buildRecentConcursos(
        draws: List<SorteoLotto>,
        juego: JuegoLotto,
        limit: Int
    ): List<ConcursoResumen> {
        return draws
            .asSequence()
            .filter { it.juego == juego }
            .groupBy { it.concurso }
            .entries
            .sortedByDescending { it.key }
            .take(limit)
            .map { (conc, list) ->
                val mods = list.associateBy { it.modalidad }
                val plus = list.firstNotNullOfOrNull { it.numeroPlus }
                val fecha = list.maxOfOrNull { it.fechaIso } ?: ""
                ConcursoResumen(
                    juego = juego,
                    concurso = conc,
                    fechaIso = fecha,
                    modalidades = mods,
                    numeroPlus = plus
                )
            }
    }

    fun clearToast() {
        toastState.value = null
    }
}
