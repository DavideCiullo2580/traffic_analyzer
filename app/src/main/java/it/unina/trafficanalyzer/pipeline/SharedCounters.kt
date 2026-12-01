package it.unina.trafficanalyzer.pipeline

import java.util.concurrent.atomic.AtomicLong

/**
 * I contatori condivisi da tutti i worker nella variante ATOMIC.
 * Ogni incremento è un'operazione atomica: nessun incremento va perso anche
 * se più worker incrementano insieme, ma i worker si contendono le stesse variabili.
 * Si possono leggere mentre la pipeline lavora (per esempio per mostrare il progresso).
 */
class SharedCounters {
    val processed = AtomicLong(0)
    val attacksDetected = AtomicLong(0)
    val correctPredictions = AtomicLong(0)
}