package it.unina.trafficanalyzer.classifier

import it.unina.trafficanalyzer.data.TrafficRecord
import java.util.PriorityQueue

/**
 * Classificatore k-Nearest Neighbors (k-NN).
 *
 * Criterio di decisione, in ordine di priorità a parità del criterio precedente:
 * 1. Maggioranza dei voti tra le etichette dei k vicini più prossimi.
 * 2. A parità di voti, l'etichetta con la distanza minima locale più piccola.
 * 3. A parità di voti e distanza minima, ordine alfabetico dell'etichetta.
 *
 * Il terzo criterio è necessario per avere un risultato deterministico: senza
 * di esso, un pareggio sui primi due criteri verrebbe risolto dall'ordine di
 * iterazione di una HashMap, che non è specificato e può variare.
 *
 * @param trainSet Dataset di addestramento immutabile.
 * @param k Numero di vicini da considerare per la votazione.
 */
class KnnClassifier(
    private val trainSet: List<TrafficRecord>, private val k: Int
) : Classifier {
    init {
        require(k > 0) { "k deve essere maggiore di 0" }
        require(trainSet.isNotEmpty()) { "Il dataset di training non può essere vuoto" }
        require(k <= trainSet.size) { "k non può superare la dimensione del training set" }
    }

    private data class Neighbor(val record: TrafficRecord, val distanceSquared: Double)

    override fun classify(record: TrafficRecord): Prediction {
        val maxHeap = PriorityQueue<Neighbor>(k) { a, b ->
            b.distanceSquared.compareTo(a.distanceSquared)
        }

        val targetFeature = record.features

        for (candidate in trainSet) {
            val distSquared = euclideanDistanceSquared(targetFeature, candidate.features)

            if (maxHeap.size < k) {
                maxHeap.offer(Neighbor(candidate, distSquared))
            } else {
                val worst = maxHeap.peek()!!

                if (distSquared < worst.distanceSquared) {
                    maxHeap.poll()
                    maxHeap.offer(Neighbor(candidate, distSquared))
                }
            }
        }

        val labelVotes = HashMap<String, Int>(k)
        val labelMinDistance = HashMap<String, Double>()
        val labelIsAttack = HashMap<String, Boolean>()

        while (maxHeap.isNotEmpty()) {
            val neighbor = maxHeap.poll()!!
            val label = neighbor.record.label

            labelVotes[label] = (labelVotes[label] ?: 0) + 1
            labelIsAttack[label] = neighbor.record.isAttack

            val currentMin = labelMinDistance[label] ?: Double.MAX_VALUE
            if (neighbor.distanceSquared < currentMin) {
                labelMinDistance[label] = neighbor.distanceSquared
            }
        }

        var bestLabel = ""
        var maxVotes = -1
        var bestMinDist = Double.MAX_VALUE

        for ((label, count) in labelVotes) {
            val minDist = labelMinDistance[label]!!

            when {
                count > maxVotes -> {
                    // Criterio 1: più voti vince, a prescindere dal resto.
                    maxVotes = count
                    bestLabel = label
                    bestMinDist = minDist
                }
                count == maxVotes && minDist < bestMinDist -> {
                    // Criterio 2: a parità di voti, vince la distanza minima più piccola.
                    // bestMinDist va aggiornato qui: altrimenti un confronto successivo
                    // nello stesso ciclo userebbe ancora il vecchio valore, rompendo
                    // la transitività del confronto a tre o più label in pareggio.
                    bestLabel = label
                    bestMinDist = minDist
                }
                count == maxVotes && minDist == bestMinDist -> {
                    // Criterio 3: a parità di voti e distanza, ordine alfabetico.
                    if (bestLabel.isEmpty() || label < bestLabel) {
                        bestLabel = label
                    }
                }
            }
        }

        val predictedIsAttack = labelIsAttack[bestLabel] ?: false

        return Prediction(label = bestLabel, isAttack = predictedIsAttack)
    }

    private fun euclideanDistanceSquared(a: DoubleArray, b: DoubleArray): Double {
        var sum = 0.0
        val size = a.size

        for (i in 0 until size) {
            val diff = a[i] - b[i]
            sum += diff * diff
        }

        return sum
    }
}