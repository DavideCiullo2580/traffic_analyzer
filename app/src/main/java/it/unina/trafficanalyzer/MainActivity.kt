package it.unina.trafficanalyzer

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import it.unina.trafficanalyzer.classifier.KnnClassifier
import it.unina.trafficanalyzer.classifier.KnnTuner
import it.unina.trafficanalyzer.data.DatasetLoader
import it.unina.trafficanalyzer.data.TrafficRecord
import it.unina.trafficanalyzer.pipeline.BenchmarkRunner
import it.unina.trafficanalyzer.ui.theme.TrafficAnalyzerTheme
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // PROVVISORIO: lancia il benchmark all'avvio e scrive i risultati in Logcat (tag "Benchmark").
        // Verrà sostituito dal servizio in background e dalla schermata di Francesco.
        // Thread({ runBenchmark() }, "benchmark").start()

        // Taratura k-NN:
        Thread({
            run()
        }, "Tuning").start()

        enableEdgeToEdge()
        setContent {
            TrafficAnalyzerTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Greeting(
                        name = "Android",
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }

    /**
     * Carica il dataset una sola volta e lancia in sequenza taratura e benchmark,
     * entrambi sullo stesso [train]/[stream] già in memoria. In precedenza ogni
     * funzione rileggeva da sé gli asset, raddoppiando inutilmente l'I/O prima
     * ancora di cominciare il calcolo.
     *
     * Cattura [Throwable] e non solo [Exception]: un [OutOfMemoryError] (plausibile
     * qui, dato che il training set intero resta in memoria per il k-NN) andrebbe
     * altrimenti perso in silenzio, senza nulla nel Logcat che lo segnali, e il
     * thread morirebbe senza lasciare traccia dell'accaduto.
     */
    private fun run() {
        try {
            val loader = DatasetLoader(this)
            val train = loader.loadTrain()
            val stream = loader.loadStream()

            runKnnTuning(train, stream)
            //runBenchmark(train, stream)
        } catch (t: Throwable) {
            Log.e(TAG, "Caricamento dataset fallito", t)
        }
    }

    private fun runKnnTuning(train: List<TrafficRecord>, stream: List<TrafficRecord>) {
        try {
            // Campione ridotto per iterare velocemente sul telefono
            val sample = stream.take(500)

            KnnTuner.tune(
                fullTrain = train,
                sampleStream = sample,
                logger = KnnTuner.ANDROID_LOGGER,
                kValues = listOf(1, 3, 5, 7, 9, 10, 12),
                trainSizes = listOf(1000, 2000, train.size)
            )
        } catch (t: Throwable) {
            Log.e(TUNING_TAG, "Taratura fallita", t)
        }
    }

    private fun runBenchmark(train: List<TrafficRecord>, stream: List<TrafficRecord>) {
        try {
            val classifier =
                KnnClassifier(train, k = /*Valore provvisorio: 3. Valore dopo la taratura:*/ 5)
            Log.d(
                TAG,
                "train=${train.size} stream=${stream.size} core=${
                    Runtime.getRuntime().availableProcessors()
                }"
            )

            val results = BenchmarkRunner(stream, classifier).run()
            val baseline = results.first()
            for (r in results) {
                Log.d(
                    TAG,
                    String.format(
                        Locale.US,
                        "%-10s %-6s worker=%d  mediana=%8.1f ms  throughput=%7.0f rec/s  speedup=%.2f  accuratezza=%.3f  per worker=%s",
                        r.config.mode,
                        r.config.counterMode,
                        r.config.workerCount,
                        r.medianMillis,
                        r.medianThroughput,
                        r.speedupOver(baseline),
                        r.runs.first().accuracy,
                        r.runs.last().recordsPerWorker
                    )
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Benchmark fallito", t)
        }
    }

    companion object {
        private const val TUNING_TAG = "KnnTuning"
        private const val TAG = "Benchmark"
    }
}

@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(
        text = "Hello $name!",
        modifier = modifier
    )
}

@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    TrafficAnalyzerTheme {
        Greeting("Android")
    }
}