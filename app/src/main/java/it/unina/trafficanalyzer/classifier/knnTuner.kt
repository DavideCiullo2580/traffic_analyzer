package it.unina.trafficanalyzer.classifier

import android.util.Log
import it.unina.trafficanalyzer.data.TrafficRecord
import java.util.Locale

/**
 * Esito della taratura per una singola combinazione di dimensione del training e k.
 */
data class TuningResult(
    val trainSize: Int,
    val k: Int,
    val avgMicrosPerRecord: Double,
    val accuracyPercent: Double
)

/**
 * Esegue una griglia di taratura per [KnnClassifier] variando k e la dimensione
 * del training set, misurando accuratezza e tempo medio per record.
 *
 * Il logging è iniettato tramite [tune]'s `logger`, non chiamato direttamente
 * su [android.util.Log]: un default che richiama Log.d fallirebbe comunque in
 * un test unitario JVM puro (src/test) se il chiamante dimenticasse di
 * sovrascriverlo, perché le classi android.* non sono implementate li' a meno
 * che il modulo non configuri `testOptions { unitTests { isReturnDefaultValues
 * = true } }`. Per questo `logger` non ha un valore di default generico: va
 * sempre passato esplicitamente, usando [ANDROID_LOGGER] sul dispositivo/
 * emulatore, o un logger a piacere (es. `{ }`, o `println`) nei test.
 */
object KnnTuner {

    private const val TAG = "KnnTuning"

    /** Logger pronto per l'uso reale su Android, tramite [android.util.Log]. */
    val ANDROID_LOGGER: (String) -> Unit = { message -> Log.d(TAG, message) }

    /**
     * Esegue la taratura sulle combinazioni richieste e restituisce i risultati in ordine.
     */
    fun tune(
        fullTrain: List<TrafficRecord>,
        sampleStream: List<TrafficRecord>,
        logger: (String) -> Unit,
        kValues: List<Int> = listOf(1, 3, 5, 7),
        trainSizes: List<Int> = listOf(1000, 2000, fullTrain.size).distinct().sorted()
    ): List<TuningResult> {
        require(fullTrain.isNotEmpty()) { "Il training set non può essere vuoto" }
        require(sampleStream.isNotEmpty()) { "Lo stream di valutazione non può essere vuoto" }
        require(kValues.all { it > 0 }) { "Tutti i valori di k devono essere > 0" }

        val validTrainSizes = trainSizes.filter { it > 0 }.distinct().sorted()
        val results = ArrayList<TuningResult>(validTrainSizes.size * kValues.size)

        for (trainSize in validTrainSizes) {
            val subTrain = fullTrain.take(trainSize)
            for (k in kValues) {
                if (k > subTrain.size) continue

                val classifier = KnnClassifier(trainSet = subTrain, k = k)
                var correct = 0L

                val startNanos = System.nanoTime()
                for (record in sampleStream) {
                    val prediction = classifier.classify(record)
                    if (prediction.label == record.label) {
                        correct++
                    }
                }
                val elapsedNanos = System.nanoTime() - startNanos

                val avgMicrosPerRecord = (elapsedNanos / 1_000.0) / sampleStream.size
                val accuracyPercent = (correct.toDouble() / sampleStream.size) * 100.0

                val result = TuningResult(
                    trainSize = trainSize,
                    k = k,
                    avgMicrosPerRecord = avgMicrosPerRecord,
                    accuracyPercent = accuracyPercent
                )
                results.add(result)

                logger(
                    String.format(
                        Locale.US,
                        "train=%d k=%d -> avg=%.1f us/rec | acc=%.2f%%",
                        trainSize,
                        k,
                        avgMicrosPerRecord,
                        accuracyPercent
                    )
                )
            }
        }

        return results
    }
}