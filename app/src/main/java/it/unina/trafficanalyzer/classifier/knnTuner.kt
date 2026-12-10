package it.unina.trafficanalyzer.classifier

import android.util.Log
import it.unina.trafficanalyzer.data.TrafficRecord
import java.util.Locale
import kotlin.random.Random

/**
 * Esegue una griglia di taratura per [KnnClassifier] variando k e la dimensione
 * del training set, misurando accuratezza e tempo medio per record.
 *
 * Il logging è iniettato tramite il parametro `logger` di [tune], non chiamato
 * direttamente su [android.util.Log]: in un test unitario JVM puro (src/test)
 * le classi android.* non sono implementate, quindi un default che richiama
 * Log.d farebbe fallire il test. Per questo `logger` va sempre passato:
 * [ANDROID_LOGGER] sul dispositivo/emulatore, `{ }` o `::println` nei test.
 */
object KnnTuner {

    private const val TAG = "KnnTuning"

    /**
     * Seme fisso per il sottocampionamento: la stessa taratura ripetuta usa
     * sempre gli stessi record, quindi i risultati sono confrontabili.
     */
    private const val SAMPLE_SEED = 42L

    /** Record classificati prima di ogni misura e scartati (riscaldamento). */
    private const val WARMUP_RECORDS = 200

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

        // train.csv è ordinato per classe (prima le normali, poi gli attacchi):
        // take(n) sul file così com'è darebbe un training con solo le prime
        // classi. Mescolando una volta con seme fisso, ogni prefisso contiene
        // tutte le classi in proporzione simile a quella del training completo.
        val shuffledTrain = fullTrain.shuffled(Random(SAMPLE_SEED))

        val validTrainSizes = trainSizes.filter { it in 1..fullTrain.size }.distinct().sorted()
        val results = ArrayList<TuningResult>(validTrainSizes.size * kValues.size)

        for (trainSize in validTrainSizes) {
            val subTrain = shuffledTrain.take(trainSize)
            for (k in kValues) {
                if (k > subTrain.size) continue

                val classifier = KnnClassifier(trainSet = subTrain, k = k)

                // Riscaldamento: le prime chiamate sono più lente (codice non
                // ancora compilato dal JIT di ART, cache fredde). Senza questo
                // passo la prima combinazione della griglia risulterebbe più
                // lenta per un motivo che non dipende da k né dal training.
                for (record in sampleStream.take(WARMUP_RECORDS)) {
                    classifier.classify(record)
                }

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

/**
 * Esito della taratura per una singola combinazione di dimensione del training e k.
 */
data class TuningResult(
    val trainSize: Int,
    val k: Int,
    val avgMicrosPerRecord: Double,
    val accuracyPercent: Double
)
