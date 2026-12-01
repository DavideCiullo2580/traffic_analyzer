package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import it.unina.trafficanalyzer.classifier.Prediction
import it.unina.trafficanalyzer.data.TrafficRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Test sul computer (senza Android) della variante con contatori atomici:
 * con 1, 2 e 4 worker dà esattamente gli stessi totali della variante con
 * contatori locali, e la baseline sequenziale non la accetta.
 */
class CounterModeTest {

    private fun fakeRecords(n: Int) =
        List(n) { TrafficRecord("R$it", it % 3 == 0, DoubleArray(TrafficRecord.FEATURE_COUNT)) }

    // Sbaglia in modo deterministico, così attacchi e previsioni giuste sono numeri diversi.
    private val imperfectClassifier = object : Classifier {
        override fun classify(record: TrafficRecord) = Prediction(
            label = if (record.isAttack) record.label else "sbagliato",
            isAttack = record.label.last().digitToInt() % 2 == 0
        )
    }

    @Test
    fun atomicoELocaleDannoGliStessiTotali() {
        val runner = PipelineRunner(fakeRecords(10_000), imperfectClassifier)

        for (workerCount in listOf(1, 2, 4)) {
            val local = runner.run(PipelineConfig(ExecutionMode.PIPELINE, workerCount, 10, counterMode = CounterMode.LOCAL))
            val atomic = runner.run(PipelineConfig(ExecutionMode.PIPELINE, workerCount, 10, counterMode = CounterMode.ATOMIC))

            assertEquals(10_000L, atomic.recordsProcessed)
            assertEquals(local.attacksDetected, atomic.attacksDetected)
            assertEquals(local.correctPredictions, atomic.correctPredictions)
            assertEquals(workerCount, atomic.recordsPerWorker.size)
            assertEquals(10_000L, atomic.recordsPerWorker.sum())
        }
    }

    @Test
    fun laBaselineNonAccettaIContatoriAtomici() {
        assertThrows(IllegalArgumentException::class.java) {
            PipelineConfig(ExecutionMode.SEQUENTIAL, counterMode = CounterMode.ATOMIC)
        }
    }
}