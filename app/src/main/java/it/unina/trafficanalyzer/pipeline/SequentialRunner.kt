package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import it.unina.trafficanalyzer.data.TrafficRecord

/**
 * La baseline sequenziale: classifica tutti i record in un semplice ciclo,
 * sul thread che chiama run(), senza coda, senza produttore e senza worker.
 * Serve come riferimento: la differenza con la pipeline a 1 worker è il costo
 * di coda e thread, la differenza con 2 e 4 worker è il guadagno del parallelismo.
 */
class SequentialRunner(
    private val stream: List<TrafficRecord>,
    private val classifier: Classifier
) {

    fun run(config: PipelineConfig): PipelineMetrics {
        require(config.mode == ExecutionMode.SEQUENTIAL) { "SequentialRunner esegue solo la modalità SEQUENTIAL" }

        var processed = 0L
        var attacks = 0L
        var correct = 0L

        val startNanos = System.nanoTime()
        for (record in stream) {

            if (Thread.interrupted()) throw InterruptedException("Esecuzione sequenziale annullata")

            val prediction = classifier.classify(record)
            processed++
            if (prediction.isAttack) attacks++
            if (prediction.label == record.label) correct++
        }
        val elapsedNanos = System.nanoTime() - startNanos

        return PipelineMetrics(
            config = config,
            recordsProcessed = processed,
            attacksDetected = attacks,
            correctPredictions = correct,
            recordsPerWorker = listOf(processed),
            elapsedNanos = elapsedNanos
        )
    }
}