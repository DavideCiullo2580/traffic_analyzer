package it.unina.trafficanalyzer.pipeline
/**
 * I conteggi di un solo worker alla fine del suo lavoro.
 * Immutabile: il worker lo crea quando esce e il thread che lo raccoglie
 * lo legge tramite Future.get(), che garantisce di vedere i valori finali.
 */
class WorkerResult(
    val processed: Long,
    val attacksDetected: Long,
    val correctPredictions: Long
)