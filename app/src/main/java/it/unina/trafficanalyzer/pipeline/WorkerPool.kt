package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger

/**
 * Avvia workerCount thread consumatori sulla stessa coda e, alla fine,
 * raccoglie i conteggi di ognuno. Un pool serve per una sola esecuzione:
 * così il numero di thread vivi durante la misura è esattamente workerCount.
 * * Con shared != null i worker contano nei contatori atomici condivisi (variante ATOMIC).
 * start(), awaitResults() e cancel() vanno chiamati dallo stesso thread.
 */
class WorkerPool(
    private val workerCount: Int,
    private val queue: ProcessingQueue,
    private val classifier: Classifier,
    private val shared: SharedCounters? = null // null = variante LOCAL
) {
    private val nextThreadNumber = AtomicInteger(1)

    private val executor: ExecutorService = Executors.newFixedThreadPool(workerCount) { task ->
        Thread(task, "worker-${nextThreadNumber.getAndIncrement()}")
    }

    private var futures: List<Future<WorkerResult>> = emptyList()

    fun start() {
        check(futures.isEmpty()) { "Il pool è già stato avviato" }
        futures = List(workerCount) { executor.submit(Worker(queue, classifier, shared)) }
        // Nessun nuovo compito: i thread del pool terminano appena i worker finiscono.
        executor.shutdown()
    }

    /** Si blocca finché tutti i worker non hanno ricevuto la poison pill. */
    fun awaitResults(): List<WorkerResult> = futures.map { it.get() }

    /** Interrompe i worker anche se sono bloccati su take(). */
    fun cancel() {
        executor.shutdownNow()
    }
}