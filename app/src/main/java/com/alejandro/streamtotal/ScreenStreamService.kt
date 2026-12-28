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
import com.pedro.encoder.TimestampMode
import com.pedro.encoder.input.sources.audio.InternalAudioSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.encoder.input.sources.audio.SilenceAudioSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.multiple.MultiStream
import com.pedro.library.multiple.MultiType
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ScreenStreamService : Service() {
    companion object {
        const val ACTION_START = "com.alejandro.streamtotal.START_SCREEN"
        const val ACTION_STOP = "com.alejandro.streamtotal.STOP_SCREEN"
        const val EXTRA_SAFE = "safe_start"
        internal const val STARTUP_STAGE = "gaming_startup_stage"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"
        const val EXTRA_URL = "rtmp_url"
        const val EXTRA_SECOND = "rtmp_second"
        const val EXTRA_INTERNAL_AUDIO = "internal_audio"
        const val EXTRA_MIC = "microphone"
        const val EXTRA_RECONNECT = "reconnect"
        const val EXTRA_QUALITY = "quality"
        private const val CHANNEL_ID = "streamtotal_gaming"
        private const val NOTIFICATION_ID = 4107
        private val current = MutableStateFlow(GamingState())
        internal val state = current.asStateFlow()
        // Only the active gaming session can expose a mute control.
        private var output: AlertMixer? = null
        private var logbook: BroadcastLog? = null
        internal fun markPlay() = logbook?.mark(SystemClock.elapsedRealtime()) ?: "Sin sesión"
        internal fun takePeak() = output?.takePeak() ?: 0
        private val silent = MutableStateFlow<Boolean?>(null)
        internal val muted = silent.asStateFlow()
        internal fun toggleSound() {
            val audio = output ?: return
            audio.muteOutput = !audio.muteOutput
            silent.value = audio.muteOutput
        }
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

    private inner class Session(private val reconnect: Boolean) {
        var projection: MediaProjection? = null
        private var stream: MultiStream? = null
        private var fps: Int? = null
        private var fpsAt = 0L
        private var alerts: AlertDirector? = null
        private var alertsStarted = false
        private var startupDone = false
        private var lastStage: String? = null

        // Keep only a fixed stage label, never exception messages, URLs or keys.
        private fun stage(label: String?) {
            if (lastStage == label) return
            lastStage = label
            getSharedPreferences("gaming_health", MODE_PRIVATE)
                .edit().putString(STARTUP_STAGE, label).apply()
        }
        private val outputs = RtmpOutputs()
        private var count = 0
        @Volatile private var closed = false

        private fun event(block: () -> Unit) {
            main.post { if (session === this) block() }
        }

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
            val second = intent.getStringExtra(EXTRA_SECOND).orEmpty()
            val urls = streamTargets(intent.getStringExtra(EXTRA_URL).orEmpty(), second, second.isNotEmpty())
            if (urls.isEmpty() || urls.any { !it.startsWith("rtmp://", true) && !it.startsWith("rtmps://", true) }) {
                finish("Revisa los destinos RTMP")
                return
            }
            count = urls.size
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
            stage("captura de pantalla")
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
            val prefs = securePreferences(applicationContext)
            val safe = intent.getBooleanExtra(EXTRA_SAFE, false)
            val options = gamingAlerts(alertOptions(prefs), safe)
            stage("audio y video")
            val mixer = AlertMixer()
            val input = when {
                internal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    if (mic) MixAudioSource(capture).apply {
                        internalVolume = gain(prefs.getInt(GAME_LEVEL, 100))
                        microphoneVolume = gain(prefs.getInt(VOICE_LEVEL, 100))
                    } else InternalAudioSource(capture)
                mic -> MicrophoneSource()
                options.enabled -> SilenceAudioSource()
                else -> NoAudioSource()
            }
            val audio = if (input is NoAudioSource) input else WithAlerts(input, mixer).also {
                output = mixer
                silent.value = false
            }
            val checkers = Array<ConnectChecker>(count) { outputs.checker(it) }
            val encoder = MultiStream(applicationContext, checkers, null, null, null, screen, audio)
            stream = encoder
            val video = gamingProfile(intent.getStringExtra(EXTRA_QUALITY))
            val journal = BroadcastLog(video)
            logbook = journal
            val light = video.height == 360
            if (!encoder.prepareVideo(width = video.width, height = video.height,
                    bitrate = initialRate(video.bitrate, count == 2), fps = video.fps, iFrameInterval = 2) ||
                !encoder.prepareAudio(44_100, true, if (light) 96_000 else 128_000, false, false)) {
                finish("No se pudo preparar el codificador. Prueba 480p")
                return
            }
            // Match audio timestamps to captured sample counts, not scheduler jitter.
            // Keep video on the normal monotonic clock for variable screen updates.
            encoder.setTimestampMode(TimestampMode.CLOCK, TimestampMode.BUFFER)
            encoder.setFpsListener { count ->
                event {
                    journal.fps(count)
                    fps = count.coerceAtLeast(0)
                    fpsAt = SystemClock.elapsedRealtime()
                }
            }
            encoder.getGlInterface().setRenderErrorCallback(object : com.pedro.library.view.RenderErrorCallback {
                private val reported = java.util.concurrent.atomic.AtomicBoolean(false)
                override fun onRenderError(error: RuntimeException) {
                    if (reported.compareAndSet(false, true)) event {
                        finish("Falló el video. Prueba Inicio seguro en 360p.")
                    }
                }
            })
            encoder.getGlInterface().setForceRender(true, if (light) 8 else 15)
            encoder.getGlInterface().setCameraOrientation(0)
            stage("conexión al servidor")
            outputs.begin(applicationContext, options, urls, video.bitrate, reconnect, audio is NoAudioSource,
                client = { encoder.getStreamClient(MultiType.RTMP, it) },
                setRate = { encoder.setVideoBitrateOnFly(it) },
                requestFrame = { encoder.requestKeyframe() },
                stopOne = { index -> worker.execute { runCatching { encoder.stopStream(MultiType.RTMP, index) } } },
                report = { next ->
                    if (session === this) {
                        journal.update(next, SystemClock.elapsedRealtime())
                        if (next.sending && !startupDone) {
                            startupDone = true
                            stage(if (options.enabled || options.checkVideo) "alertas y verificación" else "primeros segundos")
                            main.postDelayed({ if (session === this) stage(null) }, 10_000L)
                        }
                        if (next.sending && options.enabled && !alertsStarted) {
                            alertsStarted = true
                            alerts = runCatching {
                                Audience.begin(applicationContext, options, mixer, encoder.getGlInterface())
                            }.getOrNull()
                            if (alerts == null) Audience.failed()
                        }
                        try {
                            alerts?.connection(next.sending, next.counts, outputs.lookup)
                        } catch (_: Exception) {
                            Audience.end(alerts)
                            alerts = null
                            Audience.failed()
                        }
                        if (next.running) {
                            val recent = fps?.takeIf { SystemClock.elapsedRealtime() - fpsAt < 3000L && next.sending }
                            publish(next.copy(encodedFps = recent, safeMode = safe))
                        } else {
                            current.value = next
                            finish(next.status)
                        }
                    }
                })
            if (!safe && Settings.canDrawOverlays(this@ScreenStreamService)) {
                runCatching { startService(Intent(this@ScreenStreamService, FloatingControlService::class.java)) }
            }
            worker.execute {
                try {
                    urls.forEachIndexed { index, endpoint ->
                        if (!closed) encoder.startStream(MultiType.RTMP, index, endpoint)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("StreamTotalRTMP", "Inicio: " + e.javaClass.simpleName)
                    event { finish("Error al iniciar captura o RTMP. Prueba 480p sin audio interno") }
                }
            }
        }

        fun close() {
            closed = true
            stage(null)
            outputs.clear()
            Audience.end(alerts)
            alerts = null
            runCatching { projection?.stop() }
            worker.execute {
                repeat(count) { index -> runCatching { stream?.stopStream(MultiType.RTMP, index) } }
                runCatching { stream?.release() }
            }
        }
    }

    private var notifiedAt = 0L
    private fun publish(next: GamingState) {
        if (next == current.value) return
        val previous = current.value
        current.value = next
        val now = SystemClock.elapsedRealtime()
        if (previous.status == next.status && now - notifiedAt < 5_000L) return
        notifiedAt = now
        val text = if (next.sending) "${next.status} · ${next.rateText}" else next.status
        runCatching {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIFICATION_ID, notification(text))
        }
    }

    private fun finish(message: String) {
        current.value = current.value.stopped(message)
        cleanup()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanup() {
        val review = logbook?.finish(SystemClock.elapsedRealtime())?.let {
            output?.cadence?.includeIn(it) ?: it
        }
        logbook = null
        if (review != null) runCatching {
            securePreferences(applicationContext).edit().putString(LAST_REVIEW, review.encode()).apply()
        }
        output = null
        silent.value = null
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
