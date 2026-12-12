package it.unina.trafficanalyzer

import android.content.Context
import android.util.Log
import it.unina.trafficanalyzer.classifier.KnnClassifier
import it.unina.trafficanalyzer.data.DatasetLoader
import it.unina.trafficanalyzer.pipeline.ExecutionMode
import it.unina.trafficanalyzer.pipeline.PipelineConfig
import it.unina.trafficanalyzer.pipeline.PipelineMetrics
import it.unina.trafficanalyzer.pipeline.PipelineRunner
import it.unina.trafficanalyzer.pipeline.SequentialRunner

/**
 * Collega i dati ai runner: carica train e stream una sola volta, crea il
 * classificatore k-NN e i due runner, e con run() esegue la modalità scelta.
 * run() è la funzione che MainActivity passa a TrafficService come pipelineTask:
 * gira sul thread del servizio e si blocca fino alla fine dell'esecuzione.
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

    private fun createRunners(): Runners {
        val loader = DatasetLoader(appContext)
        val train = loader.loadTrain()
        val stream = loader.loadStream()
        val classifier = KnnClassifier(train, k = K)
        Log.d(TAG, "Dati caricati: train=${train.size} stream=${stream.size} k=$K " +
                "core=${Runtime.getRuntime().availableProcessors()}")
        // I runner non tengono stato tra un'esecuzione e l'altra (coda e worker
        // nascono dentro run()), quindi si possono creare una volta e riusare.
        return Runners(SequentialRunner(stream, classifier), PipelineRunner(stream, classifier))
    }

    private class Runners(val sequential: SequentialRunner, val pipeline: PipelineRunner)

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
