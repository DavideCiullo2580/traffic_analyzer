package it.unina.trafficanalyzer

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import it.unina.trafficanalyzer.monitor.ResourceSample
import it.unina.trafficanalyzer.pipeline.BenchmarkResult
import it.unina.trafficanalyzer.pipeline.PipelineMetrics
import it.unina.trafficanalyzer.service.AnalysisCallback
import it.unina.trafficanalyzer.service.BenchmarkCallback
import it.unina.trafficanalyzer.service.TrafficService
import it.unina.trafficanalyzer.ui.screen.TrafficScreen
import it.unina.trafficanalyzer.ui.screen.TrafficViewModel
import it.unina.trafficanalyzer.ui.theme.TrafficAnalyzerTheme
import java.util.Locale

/**
 * Unica Activity dell'app: mostra TrafficScreen e si collega (bind) a TrafficService.
 * Quando l'utente preme "Avvia prova" o "Benchmark completo" porta il servizio in
 * primo piano e gli fa eseguire il lavoro su un suo thread; l'esito torna al TrafficViewModel, che
 * sopravvive alla rotazione dello schermo. Non elabora nulla da sola.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: TrafficViewModel by viewModels()

    // Letto e scritto solo dal thread principale (callback del bind, onStop,
    // click sul pulsante), quindi non serve sincronizzazione.
    private var trafficService: TrafficService? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            trafficService = (binder as TrafficService.LocalBinder).getService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            trafficService = null
        }
    }

    // Va registrato come campo (prima che l'Activity sia avviata), non dentro un metodo.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Log.d(TAG, "Permesso notifiche concesso: $granted")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Lettura dei CSV su un thread a parte: il thread principale deve restare
        // libero di disegnare la schermata. Un'eccezione non gestita in un Thread
        // chiuderebbe l'app, quindi la catturiamo e la scriviamo in Logcat.
        val engine = (application as TrafficAnalyzerApp).engine
        Thread({
            try {
                engine.preload()
            } catch (e: Exception) {
                Log.e(TAG, "Caricamento dei dati fallito", e)
            }
        }, "preload").start()

        // Solo al primo avvio, non a ogni rotazione dello schermo.
        if (savedInstanceState == null) requestNotificationPermissionIfNeeded()

        enableEdgeToEdge()
        setContent {
            TrafficAnalyzerTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    TrafficScreen(
                        viewModel = viewModel,
                        onStartClick = ::startAnalysis,
                        onBenchmarkClick = ::startBenchmark,
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // BIND_AUTO_CREATE: crea il servizio se non esiste. Il bind da solo non lo
        // mette in primo piano: serve solo per avere il riferimento e chiamarlo.
        bindService(Intent(this, TrafficService::class.java), connection, BIND_AUTO_CREATE)
    }

    override fun onStop() {
        // Se un'analisi è in corso il servizio resta vivo anche senza bind,
        // perché è stato avviato con startForegroundService.
        unbindService(connection)
        trafficService = null
        super.onStop()
    }

    private fun startAnalysis() {
        val service = trafficService
        if (service == null) {
            viewModel.onExecutionFailed("Servizio non ancora collegato, riprova tra un attimo")
            return
        }

        val config = viewModel.buildConfig()
        viewModel.onExecutionStarted()

        // Va chiamato prima di OGNI analisi: il servizio, finita un'analisi, esce
        // dal primo piano e chiama stopSelf(). Così il processo ha di nuovo un
        // servizio in primo piano, con notifica, e Android non lo considera un
        // semplice processo in background da fermare se l'utente cambia app.
        startForegroundService(Intent(this, TrafficService::class.java))

        // engine::run gira sul thread del servizio, non qui.
        val engine = (application as TrafficAnalyzerApp).engine
        service.executeAnalysis(config, engine::run, ResultCallback(viewModel))
    }

    /**
     * Come [startAnalysis], ma per il benchmark completo: non legge le scelte della
     * schermata, perché BenchmarkRunner prova sempre tutte le configurazioni.
     */
    private fun startBenchmark() {
        val service = trafficService
        if (service == null) {
            viewModel.onExecutionFailed("Servizio non ancora collegato, riprova tra un attimo")
            return
        }

        viewModel.onExecutionStarted()

        // Il benchmark dura minuti: a maggior ragione serve il servizio in primo piano.
        startForegroundService(Intent(this, TrafficService::class.java))

        val engine = (application as TrafficAnalyzerApp).engine
        service.executeBenchmark(engine::runBenchmark, BenchmarkResultCallback(viewModel))
    }

    private fun requestNotificationPermissionIfNeeded() {
        // Da Android 13 (API 33) le notifiche richiedono il permesso a runtime.
        // Se l'utente lo nega, l'analisi funziona lo stesso: si perde solo la notifica.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * Riceve l'esito dal servizio (sul thread principale) e lo passa al ViewModel.
     * È una classe annidata e non un object anonimo creato dentro l'Activity: un object
     * anonimo terrebbe un riferimento all'Activity, e se lo schermo ruota durante
     * l'analisi il servizio tratterrebbe l'Activity vecchia (memory leak).
     * Questa tiene solo il ViewModel, che è lo stesso prima e dopo la rotazione.
     */
    private class ResultCallback(private val viewModel: TrafficViewModel) : AnalysisCallback {

        override fun onSuccess(metrics: PipelineMetrics, samples: List<ResourceSample>) {
            Log.d(TAG, String.format(Locale.US,
                "%-10s %-6s worker=%d  ritmo=%s  tempo=%8.1f ms  throughput=%7.0f rec/s  " +
                        "accuratezza=%.3f  per worker=%s  campioni=%d",
                metrics.config.mode, metrics.config.counterMode, metrics.config.workerCount,
                metrics.config.recordsPerSecond ?: "libero", metrics.elapsedMillis,
                metrics.throughput, metrics.accuracy, metrics.recordsPerWorker, samples.size))
            viewModel.onExecutionCompleted(metrics, samples)
        }

        override fun onError(error: Throwable) {
            Log.e(TAG, "Analisi fallita", error)
            viewModel.onExecutionFailed(error.message ?: error.javaClass.simpleName)
        }
    }

    /**
     * Riceve l'esito del benchmark completo (sul thread principale), lo scrive in
     * Logcat con tag "Benchmark", una riga per configurazione come faceva il vecchio
     * lancio provvisorio, e lo passa al ViewModel. Tiene solo il ViewModel per lo
     * stesso motivo di [ResultCallback].
     */
    private class BenchmarkResultCallback(
        private val viewModel: TrafficViewModel
    ) : BenchmarkCallback {

        override fun onSuccess(results: List<BenchmarkResult>, samples: List<ResourceSample>) {
            Log.d(BENCHMARK_TAG, "core=${Runtime.getRuntime().availableProcessors()}  campioni del monitor=${samples.size}")
            val baseline = results.first()
            for (r in results) {
                Log.d(BENCHMARK_TAG, String.format(Locale.US,
                    "%-10s %-6s worker=%d  mediana=%8.1f ms  throughput=%7.0f rec/s  speedup=%.2f  accuratezza=%.3f  per worker=%s",
                    r.config.mode, r.config.counterMode, r.config.workerCount, r.medianMillis,
                    r.medianThroughput, r.speedupOver(baseline), r.runs.first().accuracy,
                    r.runs.last().recordsPerWorker))
            }
            viewModel.onBenchmarkCompleted(results)
        }

        override fun onError(error: Throwable) {
            Log.e(BENCHMARK_TAG, "Benchmark fallito", error)
            viewModel.onExecutionFailed(error.message ?: error.javaClass.simpleName)
        }
    }

    private companion object {
        const val TAG = "Analisi"
        const val BENCHMARK_TAG = "Benchmark"
    }
}
