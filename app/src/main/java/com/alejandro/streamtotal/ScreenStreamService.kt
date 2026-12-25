package com.alejandro.streamtotal

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.InternalAudioSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.generic.GenericStream
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ScreenStreamService : Service() {
    companion object {
        const val ACTION_START = "com.alejandro.streamtotal.START_SCREEN"
        const val ACTION_STOP = "com.alejandro.streamtotal.STOP_SCREEN"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"
        const val EXTRA_URL = "rtmp_url"
        const val EXTRA_INTERNAL_AUDIO = "internal_audio"
        const val EXTRA_MIC = "microphone"
        const val EXTRA_RECONNECT = "reconnect"
        const val EXTRA_QUALITY = "quality"
        private const val CHANNEL_ID = "streamtotal_gaming"
        private const val NOTIFICATION_ID = 4107
        private const val MAX_RETRIES = 3
        private const val TIMEOUT_MS = 20_000L
        private val current = MutableStateFlow(GamingState())
        internal val state = current.asStateFlow()
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var session: Session? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (session == null) {
                val attempt = Session(intent.getBooleanExtra(EXTRA_RECONNECT, true))
                session = attempt
                try {
                    attempt.start(intent)
                } catch (_: SecurityException) {
                    finish("Android bloqueó la captura. Vuelve a autorizar pantalla y audio")
                } catch (e: Exception) {
                    android.util.Log.e("StreamTotalRTMP", "Preparación: " + e.javaClass.simpleName)
                    finish("Falló la preparación de Gaming. Prueba 480p sin audio interno")
                }
            }
            ACTION_STOP -> finish("Gaming detenido")
            else -> if (session == null) stopSelf()
        }
        // Android requires fresh consent. Never replay the projection token.
        return START_NOT_STICKY
    }

    // A distinct checker per projection prevents delayed callbacks from reviving old sessions.
    private inner class Session(private val reconnect: Boolean) : ConnectChecker {
        var projection: MediaProjection? = null
        var stream: GenericStream? = null
        private var connected = false
        private var retryPending = false
        private var retries = 0
        @Volatile var closed = false
        private val timeout = Runnable {
            if (session === this) {
                finish(if (connected) "Conectado sin datos durante 20 s. Revisa la captura"
                    else "Sin respuesta RTMP en 20 s. Revisa la red y el servidor")
            }
        }

        private fun armTimeout() {
            main.removeCallbacks(timeout)
            main.postDelayed(timeout, TIMEOUT_MS)
        }

        private fun event(block: () -> Unit) {
            main.post { if (session === this) block() }
        }

        private fun show(message: String) = publish(GamingState(message, running = true))

        fun start(intent: Intent) {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(EXTRA_DATA)
            }
            if (!captureGranted(resultCode, data != null) || data == null) {
                finish("Android no autorizó la captura de pantalla")
                return
            }
            val url = intent.getStringExtra(EXTRA_URL).orEmpty()
            if (!url.startsWith("rtmp://", true) && !url.startsWith("rtmps://", true)) {
                finish("Destino RTMP inválido")
                return
            }
            val mic = intent.getBooleanExtra(EXTRA_MIC, true)
            val internal = intent.getBooleanExtra(EXTRA_INTERNAL_AUDIO, false)
            val preparing = GamingState("Preparando captura…", running = true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                if (mic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(NOTIFICATION_ID, notification(preparing.status), types)
            } else {
                startForeground(NOTIFICATION_ID, notification(preparing.status))
            }
            current.value = preparing
            acquireWakeLock()
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val capture = manager.getMediaProjection(resultCode, data)
            if (capture == null) {
                finish("Vuelve a autorizar la captura de pantalla")
                return
            }
            projection = capture
            val screen = ScreenSource(applicationContext, capture, object : MediaProjection.Callback() {
                override fun onStop() = event { finish("Android detuvo la captura de pantalla") }
            })
            val audio = when {
                internal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    if (mic) MixAudioSource(capture) else InternalAudioSource(capture)
                mic -> MicrophoneSource()
                else -> NoAudioSource()
            }
            val encoder = GenericStream(applicationContext, this, screen, audio)
            stream = encoder
            val video = gamingProfile(intent.getStringExtra(EXTRA_QUALITY))
            if (!encoder.prepareVideo(width = video.width, height = video.height,
                    bitrate = video.bitrate, fps = video.fps) ||
                !encoder.prepareAudio(44_100, true, 128_000, false, false)) {
                finish("No se pudo preparar el codificador. Prueba 480p")
                return
            }
            encoder.getGlInterface().setForceRender(true, 15)
            encoder.getGlInterface().setCameraOrientation(0)
            encoder.getStreamClient().apply {
                setSocketTimeout(12_000L)
                setReTries(if (reconnect) MAX_RETRIES else 0)
                setLogs(false)
                if (audio is NoAudioSource) setOnlyVideo(true)
            }
            show("Captura preparada · conectando RTMP…")
            if (Settings.canDrawOverlays(this@ScreenStreamService)) {
                runCatching { startService(Intent(this@ScreenStreamService, FloatingControlService::class.java)) }
            }
            armTimeout()
            worker.execute {
                try {
                    if (!closed) encoder.startStream(url)
                } catch (e: Exception) {
                    android.util.Log.e("StreamTotalRTMP", "Inicio: " + e.javaClass.simpleName)
                    event { finish("Error al iniciar captura o RTMP. Prueba 480p sin audio interno") }
                }
            }
        }

        override fun onConnectionStarted(url: String) = event {
            retryPending = false
            connected = false
            show(if (retries > 0) "Reconectando · $retries/$MAX_RETRIES" else "Conectando al servidor…")
        }

        override fun onConnectionSuccess() = event {
            retryPending = false
            connected = true
            show("Conectado · esperando datos")
            armTimeout()
        }

        override fun onNewBitrate(bitrate: Long) = event {
            if (connected) {
                if (bitrate > 0L) armTimeout()
                publish(current.value.traffic(bitrate, SystemClock.elapsedRealtime()))
            }
        }

        override fun onConnectionFailed(reason: String) = event {
            if (!retryPending) {
                connected = false
                val failure = classifyFailure(reason)
                val scheduled = reconnect && failure.retryable && retries < MAX_RETRIES &&
                    runCatching { stream?.getStreamClient()?.reTry(2_000L, reason, null) == true }
                        .getOrDefault(false)
                if (scheduled) {
                    retries++
                    retryPending = true
                    show("Reconectando · $retries/$MAX_RETRIES")
                    armTimeout()
                } else {
                    finish(failure.message)
                }
            }
        }

        override fun onDisconnect() = event {
            if (!retryPending) finish("Servidor desconectado")
        }

        override fun onAuthError() = event { finish("Clave incorrecta o sin autorización") }
        override fun onAuthSuccess() = event { if (!connected) show("Autenticado · conectando…") }

        fun close() {
            closed = true
            main.removeCallbacks(timeout)
            runCatching { projection?.stop() }
            worker.execute { runCatching { stream?.release() } }
        }
    }

    private fun publish(next: GamingState) {
        if (next == current.value) return
        current.value = next
        val text = if (next.live) "${next.status} · ${next.rateText}" else next.status
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .notify(NOTIFICATION_ID, notification(text))
    }

    private fun finish(message: String) {
        current.value = GamingState(message)
        cleanup()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanup() {
        val previous = session
        session = null
        previous?.close()
        runCatching { stopService(Intent(this, FloatingControlService::class.java)) }
        releaseWakeLock()
    }

    override fun onDestroy() {
        if (session != null) {
            current.value = GamingState("Gaming detenido")
            cleanup()
        }
        worker.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val manager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = manager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "StreamTotal:LiveStreaming"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
        wakeLock = null
    }

    private fun notification(text: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_media_play)
        .setContentTitle("StreamTotal · Gaming")
        .setContentText(text)
        .setOngoing(true)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setStyle(
            NotificationCompat.BigTextStyle()
                .bigText("Estado de StreamTotal Gaming.\n$text")
        )
        .addAction(
            android.R.drawable.ic_media_play,
            "🎮 IR AL JUEGO",
            PendingIntent.getActivity(
                this,
                4109,
                Intent().apply {
                    setPackage("com.dts.freefireth")
                    component = packageManager.getLaunchIntentForPackage("com.dts.freefireth")?.component
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        .addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            "DETENER",
            PendingIntent.getService(
                this,
                4108,
                Intent(this, ScreenStreamService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "StreamTotal Gaming",
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
        }
    }
}
