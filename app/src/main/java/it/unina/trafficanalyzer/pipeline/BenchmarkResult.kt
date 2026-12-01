package it.unina.trafficanalyzer.pipeline

/**
 * Le esecuzioni ripetute di una stessa configurazione nel benchmark.
 * Come valore rappresentativo usa la mediana dei tempi, che non si sposta
 * per un'esecuzione disturbata (garbage collector, altre app, CPU che rallenta).
 * Immutabile: creato dal thread del benchmark, letto da chi mostra i risultati.
 */
class BenchmarkResult(
    val config: PipelineConfig,
    val runs: List<PipelineMetrics>
) {
    init {
        require(runs.isNotEmpty()) { "Serve almeno un'esecuzione" }
    }

    val medianNanos: Long
        get() {
            val sorted = runs.map { it.elapsedNanos }.sorted()
            val middle = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
        }

    val medianMillis: Double
        get() = medianNanos / 1_000_000.0

    val medianThroughput: Double
        get() = runs.first().recordsProcessed * 1_000_000_000.0 / medianNanos

    fun speedupOver(baseline: BenchmarkResult): Double =
        baseline.medianNanos.toDouble() / medianNanos
}