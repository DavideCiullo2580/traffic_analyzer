package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import it.unina.trafficanalyzer.classifier.Prediction
import it.unina.trafficanalyzer.data.TrafficRecord
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/**
 * Test sul computer (senza Android) di BenchmarkRunner e BenchmarkResult:
 * quante esecuzioni vengono fatte, in che ordine sono i risultati, la mediana
 * e lo speedup. I tempi misurati qui non hanno valore: contano solo sul telefono.
 */
class BenchmarkRunnerTest {

    private fun fakeRecords(n: Int) =
        List(n) { TrafficRecord("R$it", it % 3 == 0, DoubleArray(TrafficRecord.FEATURE_COUNT)) }

    @Test
    fun eseguePerOgniConfigurazioneRiscaldamentoERipetizioni() {
        // AtomicLong: classify() viene chiamato da più worker insieme.
        val calls = AtomicLong(0)
        val countingClassifier = object : Classifier {
            override fun classify(record: TrafficRecord): Prediction {
                calls.incrementAndGet()
                return Prediction(record.label, record.isAttack)
            }
        }
        val runner = BenchmarkRunner(fakeRecords(1_000), countingClassifier, repetitions = 3, warmupRounds = 1)

        val results = runner.run(workerCounts = listOf(1, 2, 4), queueCapacity = 10)

        // Baseline, poi 1, 2, 4 worker con contatori locali, poi 1, 2, 4 con contatori atomici.
        assertEquals(listOf(ExecutionMode.SEQUENTIAL) + List(6) { ExecutionMode.PIPELINE },
            results.map { it.config.mode })
        assertEquals(listOf(1, 1, 2, 4, 1, 2, 4), results.map { it.config.workerCount })
        assertEquals(List(4) { CounterMode.LOCAL } + List(3) { CounterMode.ATOMIC },
            results.map { it.config.counterMode })
        results.forEach { result ->
            assertEquals(3, result.runs.size)
            result.runs.forEach { assertEquals(1_000L, it.recordsProcessed) }
        }
        // 7 configurazioni × (1 riscaldamento + 3 ripetizioni) × 1.000 record
        assertEquals(28_000L, calls.get())
        assertEquals(1.0, results.first().speedupOver(results.first()), 0.0)
    }

    private fun metricsWithTime(nanos: Long) = PipelineMetrics(
        PipelineConfig(ExecutionMode.SEQUENTIAL), 1_000, 0, 0, listOf(1_000L), nanos
    )

    @Test
    fun medianaESpeedup() {
        val odd = BenchmarkResult(PipelineConfig(ExecutionMode.SEQUENTIAL), listOf(30L, 10L, 20L).map(::metricsWithTime))
        val even = BenchmarkResult(PipelineConfig(ExecutionMode.SEQUENTIAL), listOf(40L, 10L, 30L, 20L).map(::metricsWithTime))
        val faster = BenchmarkResult(PipelineConfig(ExecutionMode.SEQUENTIAL), listOf(5L, 5L, 5L).map(::metricsWithTime))

        assertEquals(20L, odd.medianNanos)
        assertEquals(25L, even.medianNanos)
        assertEquals(4.0, faster.speedupOver(odd), 0.0)
    }
}