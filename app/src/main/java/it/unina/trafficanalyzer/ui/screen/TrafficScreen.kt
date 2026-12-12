package it.unina.trafficanalyzer.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.unina.trafficanalyzer.monitor.ResourceSample
import it.unina.trafficanalyzer.pipeline.BenchmarkResult
import it.unina.trafficanalyzer.pipeline.CounterMode
import it.unina.trafficanalyzer.pipeline.ExecutionMode
import java.util.Locale
import kotlin.math.roundToInt

private const val MIN_RECORDS_PER_SECOND = 50f
private const val MAX_RECORDS_PER_SECOND = 2000f
private const val RECORDS_PER_SECOND_STEPS = 38

/**
 * Schermata principale in Compose per configurare l'esecuzione, avviare una prova
 * singola o il benchmark completo e visualizzare metriche e risorse del processo.
 */
@Composable
fun TrafficScreen(
    viewModel: TrafficViewModel,
    onStartClick: () -> Unit,
    onBenchmarkClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    val availableCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Mobile IoT Traffic Analyzer",
            style = MaterialTheme.typography.headlineSmall
        )

        Text(text = "Modalità di esecuzione", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.mode == ExecutionMode.SEQUENTIAL,
                enabled = !state.isRunning,
                onClick = { viewModel.setMode(ExecutionMode.SEQUENTIAL) },
                label = { Text("Sequenziale") }
            )
            FilterChip(
                selected = state.mode == ExecutionMode.PIPELINE,
                enabled = !state.isRunning,
                onClick = { viewModel.setMode(ExecutionMode.PIPELINE) },
                label = { Text("Pipeline") }
            )
        }

        if (state.mode == ExecutionMode.PIPELINE) {
            Text(text = "Numero di worker", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 4).forEach { count ->
                    FilterChip(
                        selected = state.workerCount == count,
                        enabled = !state.isRunning,
                        onClick = { viewModel.setWorkerCount(count) },
                        label = { Text("$count worker") }
                    )
                }
            }

            Text(text = "Contatori condivisi", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.counterMode == CounterMode.LOCAL,
                    enabled = !state.isRunning,
                    onClick = { viewModel.setCounterMode(CounterMode.LOCAL) },
                    label = { Text("LOCAL") }
                )
                FilterChip(
                    selected = state.counterMode == CounterMode.ATOMIC,
                    enabled = !state.isRunning,
                    onClick = { viewModel.setCounterMode(CounterMode.ATOMIC) },
                    label = { Text("ATOMIC") }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // weight(1f): il testo occupa lo spazio rimasto e va a capo, cosi'
                // su schermi stretti non spinge lo Switch fuori dalla riga.
                Text(
                    text = "Modalità Benchmark (senza limite di ritmo)",
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = state.recordsPerSecond == null,
                    enabled = !state.isRunning,
                    onCheckedChange = { viewModel.setBenchmarkMode(it) }
                )
            }

            val currentRate = state.recordsPerSecond
            if (currentRate != null) {

                // Posizione "provvisoria" dello slider mentre l'utente trascina: il
                // ViewModel viene aggiornato solo al rilascio (onValueChangeFinished).
                // remember(currentRate) ricrea lo stato quando il ritmo nel ViewModel
                // cambia, quindi non serve un LaunchedEffect per risincronizzarlo.
                var sliderPosition by remember(currentRate) {
                    mutableFloatStateOf(currentRate.toFloat())
                }

                Text(
                    text = "Ritmo simulazione: ${sliderPosition.roundToInt()} rec/s",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = sliderPosition,
                    onValueChange = { sliderPosition = it },
                    onValueChangeFinished = {
                        viewModel.setRecordsPerSecond(sliderPosition.roundToInt())
                    },
                    enabled = !state.isRunning,
                    valueRange = MIN_RECORDS_PER_SECOND..MAX_RECORDS_PER_SECOND,
                    steps = RECORDS_PER_SECOND_STEPS
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onStartClick,
            enabled = !state.isRunning,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (state.isRunning) "Elaborazione in corso..." else "Avvia prova")
        }

        // Separatore e titolo propri: il benchmark completo ignora le scelte qui
        // sopra e prova sempre tutte le configurazioni (sequenziale, 1/2/4 worker,
        // LOCAL e ATOMIC) senza ritmo. Senza separazione sembrerebbe usarle.
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Text(text = "Benchmark completo", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "Prova tutte le configurazioni, senza ritmo, e ignora le scelte qui sopra. " +
                    "Mediana di 5 ripetizioni: può durare qualche minuto.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedButton(
            onClick = onBenchmarkClick,
            enabled = !state.isRunning,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Avvia benchmark completo")
        }

        state.errorMessage?.let { err ->
            Text(
                text = "Errore: $err",
                color = MaterialTheme.colorScheme.error
            )
        }

        state.lastMetrics?.let { metrics ->
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text(text = "Risultati", style = MaterialTheme.typography.titleMedium)
            Text("Record elaborati: ${metrics.recordsProcessed}")
            Text("Anomalie rilevate: ${metrics.attacksDetected}")
            Text("Tempo totale: ${String.format(Locale.US, "%.1f", metrics.elapsedMillis)} ms")
            Text("Throughput: ${String.format(Locale.US, "%.1f", metrics.throughput)} rec/s")
            Text("Accuratezza: ${String.format(Locale.US, "%.1f", metrics.accuracy * 100)}%")
            Text("Carico worker: ${metrics.recordsPerWorker.joinToString(" - ")}")
        }

        if (state.benchmarkResults.isNotEmpty()) {
            BenchmarkResults(state.benchmarkResults)
        }

        if (state.resourceSamples.isNotEmpty()) {
            val avgCpu = computeAverageCpuPercent(state.resourceSamples, availableCores)
            val peakHeapMb = (state.resourceSamples.maxOf { it.usedMemoryBytes }) / (1024.0 * 1024.0)
            val maxThreads = state.resourceSamples.maxOf { it.threadCount }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text(text = "Risorse di processo", style = MaterialTheme.typography.titleMedium)
            Text("Campioni raccolti: ${state.resourceSamples.size}")
            Text("CPU media (su $availableCores core): ${String.format(Locale.US, "%.1f", avgCpu)}%")
            Text("Picco heap Java: ${String.format(Locale.US, "%.1f", peakHeapMb)} MB")
            Text("Thread massimi osservati: $maxThreads")
        }
    }
}

/**
 * Tabella del benchmark completo: una riga per configurazione con mediana del
 * tempo, throughput e speedup rispetto alla baseline sequenziale (il primo
 * risultato, come restituito da BenchmarkRunner).
 *
 * Mostra anche l'accuratezza: deve essere identica in tutte le configurazioni,
 * perché tutte classificano gli stessi record con lo stesso classificatore. Se
 * cambiasse, la versione concorrente starebbe facendo un lavoro diverso.
 */
@Composable
private fun BenchmarkResults(results: List<BenchmarkResult>) {
    val baseline = results.first()
    val accuracies = results.map { it.runs.first().accuracy }.distinct()

    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
    Text(text = "Risultati del benchmark", style = MaterialTheme.typography.titleMedium)
    Text(
        text = "Mediana di ${baseline.runs.size} ripetizioni per configurazione",
        style = MaterialTheme.typography.bodySmall
    )

    results.forEach { r ->
        val label = if (r.config.mode == ExecutionMode.SEQUENTIAL) {
            "Sequenziale"
        } else {
            "Pipeline ${r.config.workerCount}w ${r.config.counterMode}"
        }
        Text(
            String.format(
                Locale.US, "%s: %.1f ms, %.0f rec/s, speedup %.2f",
                label, r.medianMillis, r.medianThroughput, r.speedupOver(baseline)
            )
        )
    }

    if (accuracies.size == 1) {
        Text("Accuratezza (uguale in tutte le configurazioni): " +
                String.format(Locale.US, "%.1f", accuracies.first() * 100) + "%")
    } else {
        Text(
            text = "Attenzione: accuratezza diversa tra le configurazioni: $accuracies",
            color = MaterialTheme.colorScheme.error
        )
    }
}

/**
 * Calcola la percentuale media di CPU del processo tra primo e ultimo campione
 * tenendo conto del numero di core disponibili.
 *
 * Usa solo primo e ultimo campione, non la media delle percentuali istantanee
 * di ogni campione: [ResourceSample.cpuTimeMillis] è un contatore cumulativo
 * monotono crescente, quindi il delta tra i due estremi dà già la percentuale
 * media corretta sull'intero intervallo osservato, senza bisogno di pesare
 * per la durata di ciascun intervallo tra campioni consecutivi.
 */
private fun computeAverageCpuPercent(samples: List<ResourceSample>, cores: Int): Double {
    if (samples.size < 2 || cores <= 0) return 0.0
    val first = samples.first()
    val last = samples.last()
    val deltaWallMillis = (last.timeMillis - first.timeMillis).coerceAtLeast(1L)
    val deltaCpuMillis = (last.cpuTimeMillis - first.cpuTimeMillis).coerceAtLeast(0L)
    return (deltaCpuMillis.toDouble() / (deltaWallMillis.toDouble() * cores)) * 100.0
}
