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
 * Test sul computer (senza Android) di PipelineRunner: le metriche finali
 * sono esatte, la modalità sequenziale viene rifiutata e, se il thread
 * che esegue la pipeline viene interrotto, produttore e worker si fermano.
 */
class PipelineRunnerTest {

    private fun fakeRecords(n: Int) =
        List(n) { TrafficRecord("R$it", it % 3 == 0, DoubleArray(TrafficRecord.FEATURE_COUNT)) }

    private val perfectClassifier = object : Classifier {
        override fun classify(record: TrafficRecord) = Prediction(record.label, record.isAttack)
    }

    @Test
    fun leMetricheSonoEsatte() {
        val records = fakeRecords(10_000)
        val runner = PipelineRunner(records, perfectClassifier)

        val metrics = runner.run(PipelineConfig(ExecutionMode.PIPELINE, workerCount = 4, queueCapacity = 10))

        assertEquals(10_000L, metrics.recordsProcessed)
        assertEquals(records.count { it.isAttack }.toLong(), metrics.attacksDetected)
        assertEquals(10_000L, metrics.correctPredictions)
        assertEquals(4, metrics.recordsPerWorker.size)
        assertEquals(10_000L, metrics.recordsPerWorker.sum())
        assertTrue(metrics.elapsedNanos > 0)
    }

    @Test
    fun laModalitaSequenzialeVieneRifiutata() {
        val runner = PipelineRunner(fakeRecords(10), perfectClassifier)
        assertThrows(IllegalArgumentException::class.java) {
            runner.run(PipelineConfig(ExecutionMode.SEQUENTIAL))
        }
    }

    @Test
    fun lInterruzioneFermaTuttiIThread() {
        // Classificatore lento: 1 ms a record, così l'esecuzione dura abbastanza da interromperla.
        val slowClassifier = object : Classifier {
            override fun classify(record: TrafficRecord): Prediction {
                Thread.sleep(1)
                return Prediction(record.label, record.isAttack)
            }
        }
        val runner = PipelineRunner(fakeRecords(10_000), slowClassifier)
        val config = PipelineConfig(ExecutionMode.PIPELINE, workerCount = 2, queueCapacity = 10)

        val background = Thread { runCatching { runner.run(config) } }
        background.start()
        Thread.sleep(100)
        background.interrupt() // come il tasto "Stop"
        background.join(2_000)
        assertFalse("il thread della pipeline deve essere finito", background.isAlive)

        // Diamo ai thread interrotti fino a 2 secondi per uscire.
        val deadline = System.currentTimeMillis() + 2_000
        while (pipelineThreadsAlive() && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertFalse("producer e worker devono essere terminati", pipelineThreadsAlive())
    }

    private fun pipelineThreadsAlive() = Thread.getAllStackTraces().keys.any {
        it.isAlive && (it.name == "producer" || it.name.startsWith("worker-"))
    }
}