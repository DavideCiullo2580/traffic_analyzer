package it.unina.trafficanalyzer.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import it.unina.trafficanalyzer.monitor.AndroidResourceMonitor
import it.unina.trafficanalyzer.monitor.ResourceMonitor
import it.unina.trafficanalyzer.monitor.ResourceSample
import it.unina.trafficanalyzer.pipeline.PipelineConfig
import it.unina.trafficanalyzer.pipeline.PipelineMetrics
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Callback disaccoppiata per comunicare l'esito dell'analisi.
 *
 * Le callback vengono consegnate sul Main Thread.
 */
interface AnalysisCallback {

    fun onSuccess(
        metrics: PipelineMetrics,
        samples: List<ResourceSample>
    )

    fun onError(error: Throwable)
}

/**
 * Foreground Service responsabile dell'esecuzione
 * della pipeline e del monitoraggio delle risorse.
 *
 * L'elaborazione avviene su un thread dedicato,
 * separato dal Main Thread Android.
 *
 * Nota sul Manifest: perché questo servizio parta correttamente, in particolare
 * da Android 14 (UPSIDE_DOWN_CAKE) in su, il progetto deve dichiarare:
 * - i permessi `FOREGROUND_SERVICE` e `FOREGROUND_SERVICE_DATA_SYNC`;
 * - il `<service>` con `android:foregroundServiceType="dataSync"`.
 * Senza queste dichiarazioni la build compila comunque, ma `startForeground`
 * lancia un'eccezione a runtime.
 */
class TrafficService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): TrafficService = this@TrafficService
    }

    private val binder = LocalBinder()

    private val resourceMonitor: ResourceMonitor =
        AndroidResourceMonitor()

    private val mainHandler =
        Handler(Looper.getMainLooper())

    /**
     * Impedisce l'avvio simultaneo di più elaborazioni.
     */
    private val running = AtomicBoolean(false)

    @Volatile
    private var runnerThread: Thread? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        promoteToForeground()

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    /**
     * Interrompe il runner quando il servizio viene distrutto.
     *
     * La pulizia del monitor viene lasciata al thread
     * di elaborazione, evitando stop concorrenti.
     */
    override fun onDestroy() {

        runnerThread?.interrupt()

        super.onDestroy()
    }

    /**
     * Avvia l'elaborazione su un thread dedicato.
     *
     * @param config configurazione della pipeline.
     * @param pipelineTask funzione che esegue il runner.
     * @param callback callback per comunicare il risultato.
     */
    fun executeAnalysis(
        config: PipelineConfig,
        pipelineTask: (PipelineConfig) -> PipelineMetrics,
        callback: AnalysisCallback
    ) {

        // Acquisizione atomica del diritto di esecuzione.
        if (!running.compareAndSet(false, true)) {

            mainHandler.post {
                callback.onError(
                    IllegalStateException(
                        "Un'elaborazione è già in corso."
                    )
                )
            }

            return
        }

        updateNotification(
            "Elaborazione (worker=${config.workerCount}) in corso..."
        )

        val thread = Thread({

            var metrics: PipelineMetrics? = null
            var failure: Throwable? = null

            try {

                resourceMonitor.start(SAMPLE_INTERVAL_MILLIS)

                // Il runner viene eseguito esclusivamente
                // sul thread dedicato.
                metrics = pipelineTask(config)

            } catch (e: InterruptedException) {

                Thread.currentThread().interrupt()
                failure = e

            } catch (t: Throwable) {

                // Throwable e non solo Exception: un Error (es. OutOfMemoryError)
                // non deve impedire il cleanup né lasciare la callback inevasa,
                // altrimenti la UI resta bloccata su "in corso" per sempre.
                failure = t

            } finally {

                // Il monitor viene arrestato una sola volta
                // dal thread proprietario dell'elaborazione.
                try {

                    resourceMonitor.stop()

                } catch (stopError: Exception) {

                    if (failure == null) {
                        failure = stopError
                    } else {
                        failure.addSuppressed(stopError)
                    }
                }

                runnerThread = null
                running.set(false)

                // Analisi terminata (con successo o errore): il servizio non deve
                // restare in primo piano né vivo in attesa di nulla.
                stopForegroundAndService()
            }

            // La callback viene consegnata dopo la pulizia
            // delle risorse e sul Main Thread.
            if (failure != null) {

                val error = failure

                mainHandler.post {
                    callback.onError(error)
                }

            } else {

                try {

                    val samples = resourceMonitor.samples().toList()
                    val result = requireNotNull(metrics)

                    mainHandler.post {
                        callback.onSuccess(result, samples)
                    }

                } catch (e: Exception) {

                    mainHandler.post {
                        callback.onError(e)
                    }
                }
            }

        }, "TrafficAnalysisRunnerThread")

        runnerThread = thread

        try {

            thread.start()

        } catch (e: Exception) {

            runnerThread = null
            running.set(false)

            mainHandler.post {
                callback.onError(e)
            }
        }
    }

    /**
     * Promuove il servizio a Foreground Service.
     */
    private fun promoteToForeground() {

        val notification =
            buildNotification("Servizio IoT attivo")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {

            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )

        } else {

            startForeground(
                NOTIFICATION_ID,
                notification
            )
        }
    }

    /**
     * Arresta il servizio a fine analisi: rimuove la notifica persistente
     * e ferma il servizio stesso. Senza questa chiamata, notifica e servizio
     * resterebbero attivi indefinitamente dopo che l'analisi è terminata,
     * consumando batteria senza motivo.
     *
     * Il progetto ha minSdk 26, quindi [STOP_FOREGROUND_REMOVE] (disponibile da
     * API 24) è sempre supportato: non serve un ramo per versioni precedenti.
     */
    private fun stopForegroundAndService() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Crea il canale di notifica.
     */
    private fun createNotificationChannel() {

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Analisi Traffico IoT",
            NotificationManager.IMPORTANCE_LOW
        )

        val manager =
            getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        manager.createNotificationChannel(channel)
    }

    /**
     * Costruisce la notifica persistente.
     */
    private fun buildNotification(text: String): Notification {

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Mobile IoT Analyzer")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setOngoing(true)
            .build()
    }

    /**
     * Aggiorna il contenuto della notifica.
     */
    private fun updateNotification(text: String) {

        val manager =
            getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        manager.notify(
            NOTIFICATION_ID,
            buildNotification(text)
        )
    }

    private companion object {

        const val CHANNEL_ID =
            "iot_traffic_analyzer_channel"

        const val NOTIFICATION_ID = 1001

        const val SAMPLE_INTERVAL_MILLIS = 100L
    }
}