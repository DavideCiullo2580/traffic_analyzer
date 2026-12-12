package it.unina.trafficanalyzer

import android.content.Context
import android.util.Log
import it.unina.trafficanalyzer.classifier.Classifier
import it.unina.trafficanalyzer.classifier.KnnClassifier
import it.unina.trafficanalyzer.data.DatasetLoader
import it.unina.trafficanalyzer.data.TrafficRecord
import it.unina.trafficanalyzer.pipeline.BenchmarkResult
import it.unina.trafficanalyzer.pipeline.BenchmarkRunner
import it.unina.trafficanalyzer.pipeline.ExecutionMode
import it.unina.trafficanalyzer.pipeline.PipelineConfig
import it.unina.trafficanalyzer.pipeline.PipelineMetrics
import it.unina.trafficanalyzer.pipeline.PipelineRunner
import it.unina.trafficanalyzer.pipeline.SequentialRunner

/**
 * Collega i dati ai runner: carica train e stream una sola volta, crea il
 * classificatore k-NN e i due runner. run() esegue una volta la modalità scelta,
 * runBenchmark() il benchmark completo. Sono le funzioni che MainActivity passa a
 * TrafficService: girano sul thread del servizio e si bloccano fino alla fine.
 */
class AnalysisEngine(context: Context) {

    // Solo il Context dell'applicazione: tenere quello di un'Activity la
    // terrebbe in memoria anche dopo che Android l'ha distrutta.
    private val appContext = context.applicationContext

    // by lazy usa per default la modalità SYNCHRONIZED: il blocco viene eseguito
    // una sola volta, dal primo thread che legge runners. Se un secondo thread
    // arriva mentre il primo sta ancora caricando (il thread "preload" e il
    // thread del servizio, se si preme "Avvia prova" subito), si blocca sul lock
    // e poi trova i dati pronti: i file non vengono mai letti due volte.
    // Se il caricamento lancia un'eccezione, il valore non viene salvato e il
    // prossimo accesso ritenta.
    private val runners: Runners by lazy { createRunners() }

    /** Carica i dati in anticipo, così la prima prova non misura anche la lettura dei file. */
    fun preload() {
        runners
    }

    /** Esegue una volta la modalità indicata. Bloccante: mai dal thread principale. */
    fun run(config: PipelineConfig): PipelineMetrics = when (config.mode) {
        ExecutionMode.SEQUENTIAL -> runners.sequential.run(config)
        ExecutionMode.PIPELINE -> runners.pipeline.run(config)
    }

    /**
     * Esegue il benchmark completo con i valori predefiniti di BenchmarkRunner:
     * baseline e pipeline con 1, 2 e 4 worker, contatori LOCAL e ATOMIC, 1 giro di
     * riscaldamento e 5 ripetizioni. Bloccante e lungo: mai dal thread principale.
     */
    fun runBenchmark(): List<BenchmarkResult> =
        BenchmarkRunner(runners.stream, runners.classifier).run()

    private fun createRunners(): Runners {
        val loader = DatasetLoader(appContext)
        val train = loader.loadTrain()
        val stream = loader.loadStream()
        val classifier = KnnClassifier(train, k = K)
        Log.d(TAG, "Dati caricati: train=${train.size} stream=${stream.size} k=$K " +
                "core=${Runtime.getRuntime().availableProcessors()}")
        // I runner non tengono stato tra un'esecuzione e l'altra (coda e worker
        // nascono dentro run()), quindi si possono creare una volta e riusare.
        return Runners(stream, classifier)
    }

    // Tiene anche stream e classificatore perché il benchmark li riceve così
    // come sono e crea i suoi runner (vedi BenchmarkRunner).
    private class Runners(val stream: List<TrafficRecord>, val classifier: Classifier) {
        val sequential = SequentialRunner(stream, classifier)
        val pipeline = PipelineRunner(stream, classifier)
    }

    private companion object {
        const val TAG = "Analisi"

        /**
         * k scelto da Francesco con KnnTuner (docs/knn_tuning.md): con il training
         * completo (3625 record) k = 5 ha dato l'accuratezza più alta sul campione
         * di 500 record dello stream.
         */
        const val K = 5
    }
}
