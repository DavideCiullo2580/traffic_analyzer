package it.unina.trafficanalyzer.ui

import it.unina.trafficanalyzer.pipeline.BenchmarkResult
import it.unina.trafficanalyzer.pipeline.CounterMode
import it.unina.trafficanalyzer.pipeline.ExecutionMode
import it.unina.trafficanalyzer.pipeline.PipelineConfig
import it.unina.trafficanalyzer.pipeline.PipelineMetrics
import it.unina.trafficanalyzer.ui.screen.TrafficViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Suite di test unitari per [TrafficViewModel].
 * Verifica l'applicazione delle regole di business (es. la modalità SEQUENTIAL
 * forza 1 worker e nessun limite di ritmo) e la corretta propagazione dello
 * stato UI osservabile tramite [TrafficViewModel.uiState].
 */
class TrafficViewModelTest {

    @Test
    fun test_setModeSequential_updatesConfigCorrectly() {
        val viewModel = TrafficViewModel()

        // Imposta stato di partenza
        viewModel.setMode(ExecutionMode.PIPELINE)
        viewModel.setWorkerCount(4)
        viewModel.setBenchmarkMode(false)

        // Passaggio a Sequenziale
        viewModel.setMode(ExecutionMode.SEQUENTIAL)

        // Verifica sulla configurazione generata
        val config = viewModel.buildConfig()
        assertEquals(ExecutionMode.SEQUENTIAL, config.mode)
        assertEquals(1, config.workerCount)
        assertNull(config.recordsPerSecond)
    }

    @Test
    fun test_setModeSequential_updatesObservableStateNotOnlyConfig() {
        // Lo stato osservabile (uiState) deve riflettere l'invariante "1 worker,
        // nessun ritmo" non appena si passa a SEQUENTIAL, non solo al momento in
        // cui si costruisce la PipelineConfig: altrimenti la UI (o qualunque altro
        // consumatore di uiState) vedrebbe per un momento uno stato incoerente.
        val viewModel = TrafficViewModel()

        viewModel.setMode(ExecutionMode.PIPELINE)
        viewModel.setWorkerCount(4)
        viewModel.setBenchmarkMode(false)

        viewModel.setMode(ExecutionMode.SEQUENTIAL)

        val state = viewModel.uiState.value
        assertEquals(ExecutionMode.SEQUENTIAL, state.mode)
        assertEquals(1, state.workerCount)
        assertNull(state.recordsPerSecond)
    }

    @Test
    fun test_setWorkerCount_isIgnoredInSequentialMode() {
        val viewModel = TrafficViewModel()
        viewModel.setMode(ExecutionMode.SEQUENTIAL)

        viewModel.setWorkerCount(4)

        assertEquals(1, viewModel.uiState.value.workerCount)
    }

    @Test
    fun test_setBenchmarkMode_isIgnoredInSequentialMode() {
        val viewModel = TrafficViewModel()
        viewModel.setMode(ExecutionMode.SEQUENTIAL)

        viewModel.setBenchmarkMode(true)

        assertNull(viewModel.uiState.value.recordsPerSecond)
    }

    @Test
    fun test_returnToPipeline_restoresPreviousWorkerCount() {
        val viewModel = TrafficViewModel()
        viewModel.setMode(ExecutionMode.PIPELINE)
        viewModel.setWorkerCount(4)

        viewModel.setMode(ExecutionMode.SEQUENTIAL)
        viewModel.setMode(ExecutionMode.PIPELINE)

        assertEquals(4, viewModel.uiState.value.workerCount)
    }

    @Test
    fun test_buildConfig_generatesCorrectConfigFromState() {
        val viewModel = TrafficViewModel()
        viewModel.setMode(ExecutionMode.PIPELINE)
        viewModel.setWorkerCount(2)

        val config = viewModel.buildConfig()

        assertEquals(ExecutionMode.PIPELINE, config.mode)
        assertEquals(2, config.workerCount)
    }

    @Test
    fun test_onExecutionStarted_updatesIsRunningAndClearsErrors() {
        val viewModel = TrafficViewModel()
        viewModel.onExecutionFailed("Errore precedente")

        viewModel.onExecutionStarted()

        val state = viewModel.uiState.value
        assertTrue(state.isRunning)
        assertNull(state.errorMessage)
    }

    @Test
    fun test_setMode_isIgnoredWhileRunning() {
        val viewModel = TrafficViewModel()
        viewModel.setMode(ExecutionMode.PIPELINE)
        viewModel.setWorkerCount(2)
        viewModel.onExecutionStarted()

        viewModel.setMode(ExecutionMode.SEQUENTIAL)

        assertEquals(ExecutionMode.PIPELINE, viewModel.uiState.value.mode)
    }

    @Test
    fun test_buildConfig_sequentialAfterAtomic_usesLocalCounters() {
        // Scegliere ATOMIC in pipeline e poi passare a Sequenziale non deve
        // produrre una PipelineConfig non valida (la require() lancerebbe
        // IllegalArgumentException). La scelta ATOMIC resta nello stato e
        // torna a valere quando si rientra in pipeline.
        val viewModel = TrafficViewModel()
        viewModel.setMode(ExecutionMode.PIPELINE)
        viewModel.setCounterMode(CounterMode.ATOMIC)

        viewModel.setMode(ExecutionMode.SEQUENTIAL)
        assertEquals(CounterMode.LOCAL, viewModel.buildConfig().counterMode)

        viewModel.setMode(ExecutionMode.PIPELINE)
        assertEquals(CounterMode.ATOMIC, viewModel.buildConfig().counterMode)
    }

    @Test
    fun test_benchmarkAndSingleRun_replaceEachOthersResults() {
        // La schermata mostra solo l'ultima cosa eseguita: un benchmark
        // completato toglie i risultati della prova singola, e viceversa.
        val viewModel = TrafficViewModel()
        val config = PipelineConfig(ExecutionMode.SEQUENTIAL)
        val metrics = PipelineMetrics(config, 10, 9, 10, listOf(10L), 1_000_000)

        viewModel.onExecutionStarted()
        viewModel.onExecutionCompleted(metrics, emptyList())
        viewModel.onExecutionStarted()
        viewModel.onBenchmarkCompleted(listOf(BenchmarkResult(config, listOf(metrics))))

        var state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertEquals(1, state.benchmarkResults.size)
        assertNull(state.lastMetrics)

        viewModel.onExecutionStarted()
        viewModel.onExecutionCompleted(metrics, emptyList())

        state = viewModel.uiState.value
        assertEquals(metrics, state.lastMetrics)
        assertTrue(state.benchmarkResults.isEmpty())
    }
}
