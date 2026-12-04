package it.unina.trafficanalyzer.ui.screen

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.unina.trafficanalyzer.pipeline.ExecutionMode
import java.util.Locale

/**
 * Schermata principale dell'applicazione.
 * Osserva lo stato del ViewModel rispettando il lifecycle
 * e delega l'avvio dell'analisi alla Activity.
 */
@Composable
fun TrafficScreen(
    viewModel: TrafficViewModel, onStartClick: () -> Unit, modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val verticalScrollState = rememberScrollState()
    val horizontalScrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(verticalScrollState),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {

        Text(
            text = "Mobile IoT Traffic Analyzer", style = MaterialTheme.typography.headlineSmall
        )

        Text(
            text = "Modalità di esecuzione", style = MaterialTheme.typography.titleMedium
        )

        Row(
            modifier = Modifier.horizontalScroll(horizontalScrollState),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = state.mode == ExecutionMode.SEQUENTIAL,
                enabled = !state.isRunning,
                onClick = {
                    viewModel.setMode(ExecutionMode.SEQUENTIAL)
                },
                label = {
                    Text("Sequenziale")
                })

            FilterChip(
                selected = state.mode == ExecutionMode.PIPELINE,
                enabled = !state.isRunning,
                onClick = {
                    viewModel.setMode(ExecutionMode.PIPELINE)
                },
                label = {
                    Text("Pipeline")
                })
        }

        if (state.mode == ExecutionMode.PIPELINE) {

            Text(
                text = "Numero di worker", style = MaterialTheme.typography.titleMedium
            )

            Row(
                modifier = Modifier.horizontalScroll(
                    rememberScrollState()
                ), horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1, 2, 4).forEach { count ->

                    FilterChip(
                        selected = state.workerCount == count,
                        enabled = !state.isRunning,
                        onClick = {
                            viewModel.setWorkerCount(count)
                        },
                        label = {
                            Text("$count worker")
                        })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Modalità Benchmark")

                    Text(
                        text = "Generazione senza limite di ritmo",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = state.recordsPerSecond == null,
                    enabled = !state.isRunning,
                    onCheckedChange = {
                        viewModel.setBenchmarkMode(it)
                    })
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onStartClick, enabled = !state.isRunning, modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (state.isRunning) {
                    "Elaborazione in corso..."
                } else {
                    "Avvia prova"
                }
            )
        }

        state.errorMessage?.let { error ->

            Text(
                text = "Errore: $error",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        state.lastMetrics?.let { metrics ->

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Text(
                text = "Risultati", style = MaterialTheme.typography.titleMedium
            )

            Text("Record elaborati: ${metrics.recordsProcessed}")

            Text("Anomalie rilevate: ${metrics.attacksDetected}")

            Text(
                "Tempo totale: ${
                    String.format(
                        Locale.US, "%.1f", metrics.elapsedMillis
                    )
                } ms"
            )

            Text(
                "Throughput: ${
                    String.format(
                        Locale.US, "%.1f", metrics.throughput
                    )
                } rec/s"
            )

            Text(
                "Accuratezza: ${
                    String.format(
                        Locale.US, "%.1f", metrics.accuracy * 100
                    )
                }%"
            )

            Text(
                "Campioni monitor raccolti: ${state.resourceSamples.size}"
            )

            Text(
                "Carico worker: ${
                    metrics.recordsPerWorker.joinToString(" - ")
                }"
            )
        }
    }
}
