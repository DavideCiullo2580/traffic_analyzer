package it.unina.trafficanalyzer.ui.screen

import androidx.lifecycle.ViewModel
import it.unina.trafficanalyzer.monitor.ResourceSample
import it.unina.trafficanalyzer.pipeline.BenchmarkResult
import it.unina.trafficanalyzer.pipeline.CounterMode
import it.unina.trafficanalyzer.pipeline.ExecutionMode
import it.unina.trafficanalyzer.pipeline.PipelineConfig
import it.unina.trafficanalyzer.pipeline.PipelineMetrics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private const val DEFAULT_STREAM_RATE = 500
private const val DEFAULT_PIPELINE_WORKER_COUNT = 2
private const val MIN_RECORDS_PER_SECOND = 50
private const val MAX_RECORDS_PER_SECOND = 2000

/**
 * Stato immutabile della schermata di analisi.
 *
 * [workerCount] e [recordsPerSecond] sono sempre coerenti con [mode]: in
 * [ExecutionMode.SEQUENTIAL] valgono rispettivamente 1 e null. La scelta
 * dell'utente in modalità pipeline è conservata a parte in
 * [preferredPipelineWorkerCount], cosi' non va persa quando si passa
 * temporaneamente a sequenziale e poi si torna a pipeline.
 *
 * [counterMode] ha senso solo in modalità pipeline e sceglie come i worker
 * contano i risultati: con [CounterMode.LOCAL] ogni worker usa contatori suoi,
 * non condivisi, che vengono sommati alla fine (nessuna sincronizzazione
 * durante il lavoro); con [CounterMode.ATOMIC] tutti i worker incrementano gli
 * stessi contatori condivisi di tipo [java.util.concurrent.atomic.AtomicLong].
 * La schermata mostra sempre l'ultima cosa eseguita: dopo una prova singola
 * [lastMetrics] e [resourceSamples], dopo un benchmark completo
 * [benchmarkResults]; il completamento di una svuota i campi dell'altra.
 *
 * In sequenziale c'è un solo thread e [PipelineConfig] accetta solo
 * [CounterMode.LOCAL]: [buildConfig] lo forza, ma conserva in [counterMode] la
 * scelta dell'utente, che torna valida passando di nuovo a pipeline.
 */
data class TrafficUiState(
    val mode: ExecutionMode = ExecutionMode.PIPELINE,
    val workerCount: Int = DEFAULT_PIPELINE_WORKER_COUNT,
    val preferredPipelineWorkerCount: Int = DEFAULT_PIPELINE_WORKER_COUNT,
    val counterMode: CounterMode = CounterMode.LOCAL,
    val queueCapacity: Int = 100,
    val recordsPerSecond: Int? = DEFAULT_STREAM_RATE,
    val isRunning: Boolean = false,
    val lastMetrics: PipelineMetrics? = null,
    val resourceSamples: List<ResourceSample> = emptyList(),
    val benchmarkResults: List<BenchmarkResult> = emptyList(),
    val errorMessage: String? = null
)

/**
 * ViewModel responsabile dello stato della UI
 * e della configurazione della pipeline.
 */
class TrafficViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(TrafficUiState())

    val uiState: StateFlow<TrafficUiState> = _uiState.asStateFlow()

    /**
     * Modifica la modalità di esecuzione.
     *
     * In modalità sequenziale l'invariante "1 worker, nessun limite di ritmo"
     * viene imposta subito nello stato osservabile, non solo in [buildConfig],
     * cosi' chi legge [uiState] (UI, test, altri consumatori) non vede mai uno
     * stato incoerente con la modalità corrente. Tornando a [ExecutionMode.PIPELINE]
     * si ripristina l'ultimo numero di worker scelto dall'utente in quella modalità
     * ([TrafficUiState.preferredPipelineWorkerCount]), che non viene mai perso.
     */
    fun setMode(mode: ExecutionMode) {
        _uiState.update { state ->
            if (state.isRunning) {
                state
            } else when (mode) {
                ExecutionMode.SEQUENTIAL -> state.copy(
                    mode = mode,
                    workerCount = 1,
                    recordsPerSecond = null
                )
                ExecutionMode.PIPELINE -> state.copy(
                    mode = mode,
                    workerCount = state.preferredPipelineWorkerCount,
                    recordsPerSecond = state.recordsPerSecond ?: DEFAULT_STREAM_RATE
                )
            }
        }
    }

    /**
     * Imposta il numero di worker consentito.
     * Ignorato in modalità sequenziale, dove il numero di worker è fissato a 1.
     */
    fun setWorkerCount(count: Int) {
        require(count in ALLOWED_WORKER_COUNTS) {
            "Numero di worker non supportato: $count"
        }

        _uiState.update { state ->
            if (state.isRunning || state.mode == ExecutionMode.SEQUENTIAL) {
                state
            } else {
                state.copy(workerCount = count, preferredPipelineWorkerCount = count)
            }
        }
    }

    /**
     * Imposta la modalità dei contatori condivisi (LOCAL/ATOMIC) usata dai worker
     * per aggiornare i risultati. Ignorato mentre un'analisi è in corso, per non
     * cambiare la configurazione sotto un'esecuzione già avviata.
     */
    fun setCounterMode(mode: CounterMode) {
        _uiState.update { state ->
            if (state.isRunning) state else state.copy(counterMode = mode)
        }
    }

    /**
     * Attiva o disattiva il limite di generazione dei record.
     * Null indica generazione senza limite di ritmo.
     * Ignorato in modalità sequenziale, dove non esiste un ritmo di generazione.
     */
    fun setBenchmarkMode(enabled: Boolean) {
        _uiState.update { state ->
            if (state.isRunning || state.mode == ExecutionMode.SEQUENTIAL) {
                state
            } else {
                state.copy(
                    recordsPerSecond = if (enabled) {
                        null
                    } else {
                        DEFAULT_STREAM_RATE
                    }
                )
            }
        }
    }

    /**
     * Imposta esplicitamente il ritmo di generazione dei record (record/s),
     * usato dallo slider nella UI. Ignorato in modalità sequenziale o mentre
     * la modalità benchmark è attiva (nessun limite di ritmo) o un'analisi
     * è in corso. Il valore viene vincolato all'intervallo accettato
     * dallo slider, cosi' un valore fuori range non può mai essere impostato.
     */
    fun setRecordsPerSecond(recordsPerSecond: Int) {
        _uiState.update { state ->
            val isBenchmarkMode = state.recordsPerSecond == null
            if (state.isRunning || state.mode == ExecutionMode.SEQUENTIAL || isBenchmarkMode) {
                state
            } else {
                state.copy(
                    recordsPerSecond = recordsPerSecond.coerceIn(
                        MIN_RECORDS_PER_SECOND,
                        MAX_RECORDS_PER_SECOND
                    )
                )
            }
        }
    }

    /**
     * Costruisce la configurazione da passare al runner.
     *
     * Le invarianti sulla modalità sequenziale sono già garantite dallo stato
     * (vedi [setMode]), quindi qui si legge direttamente lo stato corrente senza
     * doverle ricalcolare.
     */
    fun buildConfig(): PipelineConfig {
        val current = _uiState.value

        return PipelineConfig(
            mode = current.mode,
            workerCount = current.workerCount,
            queueCapacity = current.queueCapacity,
            recordsPerSecond = current.recordsPerSecond,
            // PipelineConfig rifiuta SEQUENTIAL + ATOMIC (un solo thread, niente da
            // condividere): senza questo controllo, scegliere ATOMIC e poi
            // Sequenziale faceva fallire la require() al click su "Avvia prova".
            counterMode = if (current.mode == ExecutionMode.SEQUENTIAL) {
                CounterMode.LOCAL
            } else {
                current.counterMode
            }
        )
    }

    /**
     * Segnala l'inizio dell'elaborazione.
     */
    fun onExecutionStarted() {
        _uiState.update {
            it.copy(
                isRunning = true, errorMessage = null
            )
        }
    }

    /**
     * Aggiorna i risultati al termine dell'elaborazione.
     */
    fun onExecutionCompleted(
        metrics: PipelineMetrics, samples: List<ResourceSample>
    ) {
        _uiState.update {
            it.copy(
                isRunning = false,
                lastMetrics = metrics,
                resourceSamples = samples.toList(),
                benchmarkResults = emptyList(),
                errorMessage = null
            )
        }
    }

    /**
     * Aggiorna i risultati al termine del benchmark completo.
     * L'inizio si segnala con lo stesso [onExecutionStarted] della prova
     * singola e un errore con [onExecutionFailed]: per la schermata, in tutti e
     * due i casi, "in corso" vuol dire solo che i controlli sono bloccati.
     */
    fun onBenchmarkCompleted(results: List<BenchmarkResult>) {
        _uiState.update {
            it.copy(
                isRunning = false,
                benchmarkResults = results.toList(),
                lastMetrics = null,
                resourceSamples = emptyList(),
                errorMessage = null
            )
        }
    }

    /**
     * Registra un errore e ripristina lo stato di esecuzione.
     */
    fun onExecutionFailed(message: String) {
        _uiState.update {
            it.copy(
                isRunning = false, errorMessage = message
            )
        }
    }

    private companion object {
        val ALLOWED_WORKER_COUNTS = setOf(1, 2, 4)
    }
}
