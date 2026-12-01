package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import it.unina.trafficanalyzer.data.TrafficRecord

/**
 * Esegue una volta la pipeline concorrente: crea coda, produttore e worker,
 * misura il tempo dal primo thread avviato all'ultimo worker finito
 * e restituisce le metriche. run() si blocca fino alla fine: va chiamato
 * da un thread in background, mai dal thread principale.
 */
class PipelineRunner(
    private val stream: List<TrafficRecord>,
    private val classifier: Classifier
) {

    fun run(config: PipelineConfig): PipelineMetrics {
        require(config.mode == ExecutionMode.PIPELINE) { "PipelineRunner esegue solo la modalità PIPELINE" }

        val shared = if (config.counterMode == CounterMode.ATOMIC) SharedCounters() else null
        val queue = ProcessingQueue(config.queueCapacity)
        val pool = WorkerPool(config.workerCount, queue, classifier, shared)
        val simulator = StreamSimulator(stream, queue, config.recordsPerSecond, config.workerCount)
        val producer = Thread(simulator, "producer")

        val startNanos = System.nanoTime()
        try {
            pool.start()
            producer.start()

            val results = pool.awaitResults()
            producer.join()
            val elapsedNanos = System.nanoTime() - startNanos

            return if (shared == null) {
                // LOCAL: unione dei contatori locali, una volta sola, a lavoro finito.
                PipelineMetrics(
                    config = config,
                    recordsProcessed = results.sumOf { it.processed },
                    attacksDetected = results.sumOf { it.attacksDetected },
                    correctPredictions = results.sumOf { it.correctPredictions },
                    recordsPerWorker = results.map { it.processed },
                    elapsedNanos = elapsedNanos
                )
            } else {
                // ATOMIC: i totali sono già nei contatori condivisi, niente da sommare.
                PipelineMetrics(
                    config = config,
                    recordsProcessed = shared.processed.get(),
                    attacksDetected = shared.attacksDetected.get(),
                    correctPredictions = shared.correctPredictions.get(),
                    recordsPerWorker = results.map { it.processed },
                    elapsedNanos = elapsedNanos
                )
            }
        } catch (e: Exception) {
            producer.interrupt()
            pool.cancel()
            throw e
        }
    }
}