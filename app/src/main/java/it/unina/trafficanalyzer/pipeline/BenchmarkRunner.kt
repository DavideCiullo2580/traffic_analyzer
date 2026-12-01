package it.unina.trafficanalyzer.pipeline

import it.unina.trafficanalyzer.classifier.Classifier
import it.unina.trafficanalyzer.data.TrafficRecord

/**
 * Il benchmark: esegue la baseline sequenziale e la pipeline con 1, 2 e 4 worker,
 * con contatori locali e con contatori atomici, più volte ciascuna, senza ritmo,
 * e restituisce un BenchmarkResult per configurazione.
 * Le esecuzioni sono una dopo l'altra, mai sovrapposte.
 * run() dura a lungo e si blocca: va chiamato da un thread in background.
 */
class BenchmarkRunner(
    stream: List<TrafficRecord>,
    classifier: Classifier,
    private val repetitions: Int = 5,
    private val warmupRounds: Int = 1
) {
    private val sequential = SequentialRunner(stream, classifier)
    private val pipeline = PipelineRunner(stream, classifier)

    init {
        require(repetitions >= 1) { "Serve almeno una ripetizione" }
        require(warmupRounds >= 0) { "Il riscaldamento non può essere negativo" }
    }

    fun run(
        workerCounts: List<Int> = listOf(1, 2, 4),
        queueCapacity: Int = 100,
        counterModes: List<CounterMode> = listOf(CounterMode.LOCAL, CounterMode.ATOMIC)
    ): List<BenchmarkResult> {

        val configs = listOf(PipelineConfig(ExecutionMode.SEQUENTIAL)) +
                counterModes.flatMap { counterMode ->
                    workerCounts.map {
                        PipelineConfig(ExecutionMode.PIPELINE, workerCount = it,
                            queueCapacity = queueCapacity, counterMode = counterMode)
                    }
                }

        repeat(warmupRounds) {
            for (config in configs) runOnce(config)
        }

        val runs = configs.map { mutableListOf<PipelineMetrics>() }
        repeat(repetitions) {
            configs.forEachIndexed { i, config -> runs[i].add(runOnce(config)) }
        }

        return configs.mapIndexed { i, config -> BenchmarkResult(config, runs[i]) }
    }

    private fun runOnce(config: PipelineConfig): PipelineMetrics = when (config.mode) {
        ExecutionMode.SEQUENTIAL -> sequential.run(config)
        ExecutionMode.PIPELINE -> pipeline.run(config)
    }
}