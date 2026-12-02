package it.unina.trafficanalyzer.monitor

import android.os.Process
import android.os.SystemClock

/**
 * Un monitor delle risorse: campiona tempo CPU cumulativo, heap usata e numero di thread
 * del processo isolando il lavoro su un [Thread] esplicito.
 */
class AndroidResourceMonitor : ResourceMonitor {

    private val lock = Any()
    private val recordedSamples = ArrayList<ResourceSample>()

    @Volatile
    private var running = false

    private var monitorThread: Thread? = null

    /** Numero di errori consecutivi di campionamento oltre il quale il monitor si ferma da solo. */
    private val maxConsecutiveFailures = 5

    override fun start(intervalMillis: Long) {
        require(intervalMillis > 0L) { "intervalMillis deve essere > 0" }

        synchronized(lock) {
            if (running) return
            recordedSamples.clear()
            running = true
        }

        val thread = Thread(Runnable sampling@{
            var consecutiveFailures = 0
            try {
                while (true) {
                    synchronized(lock) {
                        if (!running) return@sampling
                    }

                    val sample = try {
                        captureSample()
                    } catch (t: Throwable) {
                        consecutiveFailures++
                        System.err.println(
                            "Campionamento risorse fallito ($consecutiveFailures/$maxConsecutiveFailures): ${t.message}"
                        )
                        if (consecutiveFailures >= maxConsecutiveFailures) {
                            System.err.println("Troppi errori consecutivi: monitor interrotto.")
                            return@sampling
                        }
                        null
                    }

                    if (sample != null) {
                        consecutiveFailures = 0
                        synchronized(lock) {
                            if (!running) return@sampling
                            recordedSamples.add(sample)
                        }
                    }

                    if (!running) return@sampling

                    try {
                        Thread.sleep(intervalMillis)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@sampling
                    }

                    if (!running) return@sampling
                }
            } finally {
                synchronized(lock) {
                    running = false
                    if (monitorThread === Thread.currentThread()) {
                        monitorThread = null
                    }
                }
            }
        }, "ResourceMonitorThread")

        thread.isDaemon = true

        synchronized(lock) {
            if (!running) return
            monitorThread = thread
        }

        thread.start()
    }

    override fun stop() {
        val threadToJoin: Thread?
        synchronized(lock) {
            running = false
            threadToJoin = monitorThread
            monitorThread = null
        }

        threadToJoin?.interrupt()
        if (threadToJoin != null && threadToJoin !== Thread.currentThread()) {
            try {
                threadToJoin.join()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    override fun samples(): List<ResourceSample> {
        synchronized(lock) {
            return recordedSamples.toList()
        }
    }

    private fun captureSample(): ResourceSample {
        val runtime = Runtime.getRuntime()
        val usedMemory = runtime.totalMemory() - runtime.freeMemory()

        return ResourceSample(
            timeMillis = SystemClock.elapsedRealtime(),
            cpuTimeMillis = Process.getElapsedCpuTime(),
            usedMemoryBytes = usedMemory,
            threadCount = countProcessThreads()
        )
    }

    /**
     * Numero di thread attivi nel processo.
     *
     * Non usa [Thread.activeCount], che conta solo il thread group corrente ed è
     * documentato come stima approssimata. Si risale invece al thread group radice
     * (antenato di ogni gruppo nella JVM) e si enumera da lì: questo copre tutti i
     * thread del processo, non solo quelli creati nello stesso gruppo del chiamante.
     */
    private fun countProcessThreads(): Int {
        var root = Thread.currentThread().threadGroup ?: return Thread.activeCount()
        while (true) {
            val parent = root.parent ?: break
            root = parent
        }

        var estimate = root.activeCount()
        while (true) {
            val buffer = arrayOfNulls<Thread>(estimate + 16)
            val actual = root.enumerate(buffer, true)
            if (actual < buffer.size) {
                return actual
            }
            estimate = actual * 2
        }
    }
}