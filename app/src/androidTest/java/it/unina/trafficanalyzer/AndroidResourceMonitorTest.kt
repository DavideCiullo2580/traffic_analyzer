package it.unina.trafficanalyzer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import it.unina.trafficanalyzer.monitor.AndroidResourceMonitor

/**
 * Suite di test strumentati per [AndroidResourceMonitor].
 * Richiede un dispositivo fisico o emulatore per accedere alle API android.os.*.
 */
class AndroidResourceMonitorTest {

    /** Attende finché [monitor] ha almeno [minSamples] campioni, con timeout. */
    private fun waitForSamples(monitor: AndroidResourceMonitor, minSamples: Int, timeoutMillis: Long = 5000L) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (monitor.samples().size < minSamples) {
            assertTrue(
                "Timeout in attesa di $minSamples campioni (raccolti: ${monitor.samples().size})",
                System.currentTimeMillis() < deadline
            )
            Thread.sleep(5)
        }
    }

    @Test
    fun testMonitorLifecycleAndSampling() {
        val monitor = AndroidResourceMonitor()
        val interval = 50L

        monitor.start(interval)
        waitForSamples(monitor, 4)
        monitor.stop()

        val samples = monitor.samples()

        assertTrue("Il monitor deve aver raccolto dei campioni", samples.isNotEmpty())
        assertTrue("Dovrebbero esserci almeno 4 campioni", samples.size >= 4)

        // Il primo campione è immediato (t=0); da lì in poi l'intervallo deve valere almeno
        // quanto richiesto (lo scheduler può solo ritardare, mai anticipare).
        for (i in 2 until samples.size) {
            val timeDiff = samples[i].timeMillis - samples[i - 1].timeMillis
            assertTrue("L'intervallo tra campioni deve essere >= all'intervallo richiesto", timeDiff >= interval)
        }
    }

    @Test
    fun testFirstSampleIsImmediate() {
        val monitor = AndroidResourceMonitor()

        monitor.start(1000L) // intervallo lungo: se il primo campione non fosse immediato, il test farebbe timeout
        waitForSamples(monitor, 1, timeoutMillis = 500L)
        monitor.stop()

        assertEquals("Il primo campione deve essere raccolto subito, senza aspettare l'intervallo", 1, monitor.samples().size)
    }

    @Test
    fun testRestartClearsPreviousSamples() {
        val monitor = AndroidResourceMonitor()

        monitor.start(50L)
        waitForSamples(monitor, 3)
        monitor.stop()

        val firstRunCount = monitor.samples().size
        assertTrue("Deve aver raccolto campioni nel primo avvio", firstRunCount > 0)

        monitor.start(1000L)
        waitForSamples(monitor, 1, timeoutMillis = 500L)
        monitor.stop()

        val secondRunCount = monitor.samples().size
        assertTrue("I campioni del primo avvio devono essere stati cancellati", secondRunCount < firstRunCount)
        assertEquals("Deve aver raccolto solo il campione immediato del secondo avvio", 1, secondRunCount)
    }

    @Test
    fun testStopWithoutStartDoesNotCrash() {
        val monitor = AndroidResourceMonitor()
        monitor.stop()

        val samples = monitor.samples()
        assertTrue("La lista dei campioni deve essere vuota", samples.isEmpty())
    }

    @Test
    fun testInvalidIntervalThrowsException() {
        val monitor = AndroidResourceMonitor()

        assertThrows(IllegalArgumentException::class.java) {
            monitor.start(0L)
        }

        assertThrows(IllegalArgumentException::class.java) {
            monitor.start(-10L)
        }
    }

    @Test
    fun testThreadCountReflectsExtraThreads() {
        val monitor = AndroidResourceMonitor()
        monitor.start(30L)
        waitForSamples(monitor, 1)

        val baselineCount = monitor.samples().last().threadCount

        val latch = CountDownLatch(1)
        val extraThreads = List(3) {
            Thread { latch.await() }.apply { isDaemon = true; start() }
        }

        try {
            assertTrue("I thread extra devono essere avviati e vivi", extraThreads.all { it.isAlive })

            // Non basta aspettare "un campione in più": potrebbe essere stato catturato
            // prima che i thread extra fossero completamente avviati. Si attende invece
            // che un campione mostri davvero l'incremento atteso, con un timeout.
            val deadline = System.currentTimeMillis() + 5000L
            var afterCount: Int
            do {
                waitForSamples(monitor, monitor.samples().size + 1, timeoutMillis = 2000L)
                afterCount = monitor.samples().last().threadCount
                assertTrue(
                    "Timeout in attesa che il conteggio rifletta i thread extra (ultimo valore=$afterCount, baseline=$baselineCount)",
                    System.currentTimeMillis() < deadline
                )
            } while (afterCount < baselineCount + 3)

            assertTrue(
                "Il conteggio dei thread deve riflettere i thread aggiuntivi del processo (prima=$baselineCount, dopo=$afterCount)",
                afterCount >= baselineCount + 3
            )
        } finally {
            latch.countDown()
            monitor.stop()
        }
    }

    @Test
    fun testConcurrentReadsWhileRunning() {
        val monitor = AndroidResourceMonitor()
        val readerCount = 4
        val executor = Executors.newFixedThreadPool(readerCount)
        val errorCount = AtomicInteger(0)
        val startLatch = CountDownLatch(1)
        val readDurationMillis = 1000L

        monitor.start(10L)

        repeat(readerCount) {
            executor.submit {
                try {
                    startLatch.await()
                    val endTime = System.currentTimeMillis() + readDurationMillis

                    while (System.currentTimeMillis() < endTime) {
                        val samples = monitor.samples()
                        var lastTime = 0L
                        for (sample in samples) {
                            assertTrue(sample.timeMillis >= lastTime)
                            lastTime = sample.timeMillis
                        }
                    }
                } catch (_: Throwable) {
                    errorCount.incrementAndGet()
                }
            }
        }

        startLatch.countDown()

        executor.shutdown()
        executor.awaitTermination(2, TimeUnit.SECONDS)
        assertTrue("I thread non sono terminati in tempo", executor.awaitTermination(2, TimeUnit.SECONDS))

        monitor.stop()

        assertEquals("Non ci devono essere eccezioni concorrenti durante la lettura", 0, errorCount.get())
        assertTrue("Il monitor deve aver raccolto numerosi campioni", monitor.samples().size > 50)
    }
}