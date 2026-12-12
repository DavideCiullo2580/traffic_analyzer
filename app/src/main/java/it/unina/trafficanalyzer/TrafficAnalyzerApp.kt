package it.unina.trafficanalyzer

import android.app.Application

/**
 * Application dell'app. Android ne crea una sola istanza per processo, prima di
 * qualsiasi Activity o Service, e la tiene viva finché vive il processo.
 * Tiene l'AnalysisEngine: così i dati caricati sopravvivono alla ricreazione
 * dell'Activity (per esempio quando si ruota lo schermo) e non si ricaricano.
 */
class TrafficAnalyzerApp : Application() {

    val engine: AnalysisEngine by lazy { AnalysisEngine(this) }
}
