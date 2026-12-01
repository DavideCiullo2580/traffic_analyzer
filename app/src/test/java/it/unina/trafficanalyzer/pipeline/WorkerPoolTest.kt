package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import it.unina.trafficanalyzer.classifier.Prediction
import it.unina.trafficanalyzer.data.TrafficRecord
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Test sul computer (senza Android) di WorkerPool e Worker:
 * la somma dei conteggi locali dei worker coincide con i record inviati,
 * con 1, 2 e 4 worker, e ogni worker restituisce il suo risultato.
 */
class WorkerPoolTest {

    // Un record su tre è un attacco.
    private fun fakeRecords(n: Int) =
        List(n) { TrafficRecord("R$it", it % 3 == 0, DoubleArray(TrafficRecord.FEATURE_COUNT)) }

    // Classificatore finto che risponde sempre giusto: così i conteggi attesi sono noti.
    private val perfectClassifier = object : Classifier {
        override fun classify(record: TrafficRecord) = Prediction(record.label, record.isAttack)
    }

    private fun runPipeline(records: List<TrafficRecord>, workerCount: Int): List<WorkerResult> {
        val queue = ProcessingQueue(capacity = 10) // piccola, così scatta la backpressure
        val pool = WorkerPool(workerCount, queue, perfectClassifier)
        pool.start()
        val producer = Thread(StreamSimulator(records, queue, null, workerCount))
        producer.start()
        val results = pool.awaitResults()
        producer.join()
        return results
    }

    @Test
    fun iConteggiLocaliSommatiSonoEsatti() {
        val records = fakeRecords(10_000)
        val expectedAttacks = records.count { it.isAttack }.toLong()

        for (workerCount in listOf(1, 2, 4)) {
            val results = runPipeline(records, workerCount)

            assertEquals(workerCount, results.size)
            assertEquals(10_000L, results.sumOf { it.processed })
            assertEquals(expectedAttacks, results.sumOf { it.attacksDetected })
            assertEquals(10_000L, results.sumOf { it.correctPredictions })
        }
    }
}