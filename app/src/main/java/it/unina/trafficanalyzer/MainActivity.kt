package it.unina.trafficanalyzer

import android.os.Bundle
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
import it.unina.trafficanalyzer.ui.theme.TrafficAnalyzerTheme
import android.util.Log
import it.unina.trafficanalyzer.classifier.KnnClassifier
import it.unina.trafficanalyzer.data.DatasetLoader
import it.unina.trafficanalyzer.pipeline.BenchmarkRunner
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // PROVVISORIO: lancia il benchmark all'avvio e scrive i risultati in Logcat (tag "Benchmark").
        // Verrà sostituito dal servizio in background e dalla schermata di Francesco.
        Thread({ runBenchmark() }, "benchmark").start()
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

    private fun runBenchmark() {
        try {
            val loader = DatasetLoader(this)
            val train = loader.loadTrain()
            val stream = loader.loadStream()
            val classifier = KnnClassifier(train, k = 3)
            Log.d(TAG, "train=${train.size} stream=${stream.size} core=${Runtime.getRuntime().availableProcessors()}")

            val results = BenchmarkRunner(stream, classifier).run()
            val baseline = results.first()
            for (r in results) {
                Log.d(TAG, String.format(Locale.US,
                    "%-10s %-6s worker=%d  mediana=%8.1f ms  throughput=%7.0f rec/s  speedup=%.2f  accuratezza=%.3f  per worker=%s",
                    r.config.mode, r.config.counterMode, r.config.workerCount, r.medianMillis, r.medianThroughput,
                    r.speedupOver(baseline), r.runs.first().accuracy, r.runs.last().recordsPerWorker))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Benchmark fallito", e)
        }
    }

    companion object {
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