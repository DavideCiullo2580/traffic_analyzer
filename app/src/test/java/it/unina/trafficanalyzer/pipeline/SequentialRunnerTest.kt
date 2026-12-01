package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import it.unina.trafficanalyzer.classifier.Prediction
import it.unina.trafficanalyzer.data.TrafficRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Test sul computer (senza Android) di SequentialRunner: i conteggi sono
 * uguali a quelli della pipeline concorrente, la modalità PIPELINE viene
 * rifiutata e l'interruzione ferma il ciclo.
 */
class SequentialRunnerTest {

    private fun fakeRecords(n: Int) =
        List(n) { TrafficRecord("R$it", it % 3 == 0, DoubleArray(TrafficRecord.FEATURE_COUNT)) }

    private val imperfectClassifier = object : Classifier {
        override fun classify(record: TrafficRecord) = Prediction(
            label = if (record.isAttack) record.label else "sbagliato",
            isAttack = record.label.last().digitToInt() % 2 == 0
        )
    }

    @Test
    fun stessiConteggiDellaPipeline() {
        val records = fakeRecords(10_000)

        val sequential = SequentialRunner(records, imperfectClassifier)
            .run(PipelineConfig(ExecutionMode.SEQUENTIAL))
        val pipeline = PipelineRunner(records, imperfectClassifier)
            .run(PipelineConfig(ExecutionMode.PIPELINE, workerCount = 4, queueCapacity = 10))

        assertEquals(10_000L, sequential.recordsProcessed)
        assertEquals(listOf(10_000L), sequential.recordsPerWorker)
        assertEquals(pipeline.recordsProcessed, sequential.recordsProcessed)
        assertEquals(pipeline.attacksDetected, sequential.attacksDetected)
        assertEquals(pipeline.correctPredictions, sequential.correctPredictions)
        assertTrue(sequential.elapsedNanos > 0)
    }

    @Test
    fun laModalitaPipelineVieneRifiutata() {
        val runner = SequentialRunner(fakeRecords(10), imperfectClassifier)
        assertThrows(IllegalArgumentException::class.java) {
            runner.run(PipelineConfig(ExecutionMode.PIPELINE, workerCount = 2))
        }
    }

    @Test
    fun lInterruzioneFermaIlCiclo() {
        val slowClassifier = object : Classifier {
            override fun classify(record: TrafficRecord): Prediction {

                val end = System.nanoTime() + 1_000_000
                while (System.nanoTime() < end) { }
                return Prediction(record.label, record.isAttack)
            }
        }
        val runner = SequentialRunner(fakeRecords(10_000), slowClassifier)

        var error: Throwable? = null
        val background = Thread {
            error = runCatching { runner.run(PipelineConfig(ExecutionMode.SEQUENTIAL)) }.exceptionOrNull()
        }
        background.start()
        Thread.sleep(100)
        background.interrupt() // come il tasto "Stop"
        background.join(2_000)

        assertFalse("il ciclo deve essersi fermato", background.isAlive)

        assertTrue("deve uscire con InterruptedException", error is InterruptedException)
    }
}