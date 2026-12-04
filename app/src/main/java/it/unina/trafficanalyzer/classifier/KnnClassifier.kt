package it.unina.trafficanalyzer.classifier

import it.unina.trafficanalyzer.data.TrafficRecord
import java.util.PriorityQueue

/**
 * Classificatore k-Nearest Neighbors (k-NN).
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

        val labelVotes = HashMap<String, Int>()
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

            if (count > maxVotes || (count == maxVotes && minDist < bestMinDist)) {
                maxVotes = count
                bestMinDist = minDist
                bestLabel = label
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