package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import java.util.concurrent.Callable

/**
 * Un consumatore: prende i record dalla coda, li classifica e li conta
 * finché non riceve la poison pill, poi restituisce i suoi conteggi.
 * Senza SharedCounters (variante LOCAL) conta in variabili locali del thread,
 * senza lock né atomici; con SharedCounters (variante ATOMIC) incrementa i
 * contatori atomici condivisi con gli altri worker.
 */
class Worker(
    private val queue: ProcessingQueue,
    private val classifier: Classifier,
    private val shared: SharedCounters? = null
) : Callable<WorkerResult> {

    override fun call(): WorkerResult {
        var processed = 0L
        var attacks = 0L
        var correct = 0L

        while (true) {
            val record = queue.take()
            if (ProcessingQueue.isPoisonPill(record)) break

            val prediction = classifier.classify(record)
            val isAttack = prediction.isAttack
            val isCorrect = prediction.label == record.label
            processed++

            if (shared == null) {
                if (isAttack) attacks++
                if (isCorrect) correct++
            } else {

                shared.processed.incrementAndGet()
                if (isAttack) shared.attacksDetected.incrementAndGet()
                if (isCorrect) shared.correctPredictions.incrementAndGet()
            }
        }

        return WorkerResult(processed, attacks, correct)
    }
}