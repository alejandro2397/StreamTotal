package com.alejandro.streamtotal

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.view.SurfaceHolder
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pedro.library.multiple.MultiCamera2
import com.pedro.library.multiple.MultiType
import com.pedro.library.view.OpenGlView
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class MainActivity : ComponentActivity() {
    private var permissionsGranted by mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permissionsGranted = hasPermissions()
        }

    private fun hasPermissions() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReturnDiagnostic.install(applicationContext)
        permissionsGranted = hasPermissions()
        setContent {
            StreamTotalTheme {
                if (permissionsGranted) StudioScreen()
                else PermissionScreen {
                    permissionLauncher.launch(
                        buildList {
                            add(Manifest.permission.CAMERA)
                            add(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }.toTypedArray()
                    )
                }
            }
        }
    }
}

internal fun securePreferences(context: Context): android.content.SharedPreferences =
    EncryptedSharedPreferences.create(
        context,
        "streamtotal_secure",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFFF7F7FA)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StudioBrand(82)
            Spacer(Modifier.height(20.dp))
            Text("StreamTotal", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF19171F))
            Spacer(Modifier.height(6.dp))
            Text(
                "Tu cámara. Tu juego. Tu transmisión.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFF77727F)
            )
            Spacer(Modifier.height(26.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                tonalElevation = 1.dp
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Listo para comenzar", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Necesitamos acceso a la cámara y al micrófono para preparar tus transmisiones.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF77727F)
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onRequest,
                colors = ButtonDefaults.buttonColors(containerColor = StreamPurple),
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(17.dp)
            ) { Text("PERMITIR Y CONTINUAR", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

private data class QualityPreset(
    val name: String,
    val width: Int,
    val height: Int,
    val bitrate: Int
)

private val presets = listOf(
    QualityPreset("480p", 854, 480, 1_500_000),
    QualityPreset("720p", 1280, 720, 3_000_000),
    QualityPreset("1080p", 1920, 1080, 5_000_000)
)

private data class SocialPreset(val name: String, val server: String, val hint: String)

private val socialPresets = listOf(
    SocialPreset("YouTube", "rtmps://a.rtmps.youtube.com:443/live2/", "Clave de emisión de YouTube"),
    SocialPreset("Facebook", "rtmps://live-api-s.facebook.com:443/rtmp/", "Clave de transmisión de Facebook"),
    SocialPreset("TikTok", "", "Servidor y clave proporcionados por TikTok"),
    SocialPreset("Twitch", "rtmp://live.twitch.tv/app/", "Clave de transmisión de Twitch"),
    SocialPreset("Kick", "", "Servidor y clave de transmisión de Kick"),
    SocialPreset("Instagram", "", "Disponible según la cuenta y las funciones de Live habilitadas"),
    SocialPreset("X / Twitter", "", "Servidor RTMP y clave de transmisión de X"),
    SocialPreset("LinkedIn", "", "Servidor y clave de LinkedIn Live, si están habilitados"),
    SocialPreset("Rumble", "", "Servidor RTMP + clave de Rumble"),
    SocialPreset("Trovo", "", "Servidor RTMP + clave de Trovo"),
    SocialPreset("DLive", "", "Servidor RTMP + clave de DLive"),
    SocialPreset("VK", "", "Servidor RTMP + clave de VK Live"),
    SocialPreset("Custom RTMP", "", "Cualquier servidor RTMP compatible")
)

@Composable
internal fun StudioScreen(settings: android.content.SharedPreferences? = null) {
    val context = LocalContext.current
    val prefs = remember(settings) { settings ?: securePreferences(context) }

    var destination1 by remember { mutableStateOf(prefs.getString("rtmp1", "") ?: "") }
    var destination2 by remember { mutableStateOf(prefs.getString("rtmp2", "") ?: "") }
    var streamKey1 by remember { mutableStateOf(prefs.getString("streamKey1", "") ?: "") }
    var streamKey2 by remember { mutableStateOf(prefs.getString("streamKey2", "") ?: "") }
    var title by remember { mutableStateOf(prefs.getString("title", "Mi transmisión") ?: "Mi transmisión") }
    var quality by remember { mutableStateOf(prefs.getString("quality", "720p") ?: "720p") }
    var tab by remember { mutableStateOf("🎮 GAMING") }
    val trial = remember(tab) { ChatTrial() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun selectTab(next: String) {
        if (tab == next) return
        if (tab == "ALERTAS") {
            if (next == "🎮 GAMING") ReturnDiagnostic.begin()
            trial.dispose()
        }
        focus.clearFocus(force = true)
        keyboard?.hide()
        tab = next
    }
    BackHandler(enabled = tab == "ALERTAS") { selectTab("🎮 GAMING") }
    LaunchedEffect(tab) {
        if (tab == "🎮 GAMING") {
            delay(3000L)
            ReturnDiagnostic.finish()
        } else ReturnDiagnostic.finish()
    }
    var socialSlot by remember { mutableIntStateOf(1) }
    var socialNetwork by remember { mutableStateOf(prefs.getString("socialNetwork1", "YouTube") ?: "YouTube") }
    var status by remember { mutableStateOf("Listo para transmitir") }
    var isStreaming by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var bitrateText by remember { mutableStateOf("—") }
    var gamingServer by remember { mutableStateOf(prefs.getString("gamingServer", socialPresets.first().server).orEmpty()) }
    var gamingKey by remember { mutableStateOf(prefs.getString("gamingKey", "").orEmpty()) }
    var secondServer by remember { mutableStateOf(prefs.getString("gamingSecondServer", "").orEmpty()) }
    var secondKey by remember { mutableStateOf(prefs.getString("gamingSecondKey", "").orEmpty()) }
    val gaming by ScreenStreamService.state.collectAsState()
    var gamingNotice by remember {
        val health = context.getSharedPreferences("gaming_health", Context.MODE_PRIVATE)
        val interrupted = if (gaming.running) null else health.getString(ScreenStreamService.STARTUP_STAGE, null)
        val code = ReturnDiagnostic.consume(context)
        mutableStateOf(code?.let { "Fallo al volver a Gaming · $it" }
            ?: interrupted?.let { "Se interrumpió el inicio durante $it. Prueba Inicio seguro." })
    }
    var safeStart by rememberSaveable { mutableStateOf(false) }
    var pendingCapture by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(gaming.running) {
        if (gaming.running) safeStart = false
    }
    var gamingElapsed by remember(gaming.startedAt) { mutableLongStateOf(0L) }
    var gamingQuality by remember { mutableStateOf(prefs.getString("gamingQuality", "480p") ?: "480p") }
    var gamingAudio by remember { mutableStateOf(prefs.getBoolean("gamingAudio", true)) }
    var gamingMic by remember { mutableStateOf(prefs.getBoolean("gamingMic", true)) }
    var gamingAutoReconnect by remember { mutableStateOf(prefs.getBoolean("gamingAutoReconnect", true)) }
    // Only enable dual publishing after an explicit choice in the functional two-output UI.
    var multiDestinations by remember { mutableStateOf(prefs.getBoolean("gamingDual", false)) }
    fun targets() = streamTargets(buildRtmpEndpoint(gamingServer, gamingKey),
        if (multiDestinations) buildRtmpEndpoint(secondServer, secondKey) else "", multiDestinations)
    var requestGamingProjection by rememberSaveable { mutableStateOf(false) }

    val gamingProjectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pendingCapture = false
        val urls = targets()
        if (!captureGranted(result.resultCode, result.data != null)) {
            gamingNotice = "Captura cancelada. Autoriza compartir la pantalla para transmitir."
        } else if (urls.isEmpty()) {
            gamingNotice = "Revisa el servidor y escribe la clave en su campo separado"
        } else {
            val intent = Intent(context, ScreenStreamService::class.java).apply {
                action = ScreenStreamService.ACTION_START
                putExtra(ScreenStreamService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenStreamService.EXTRA_DATA, result.data)
                putExtra(ScreenStreamService.EXTRA_SAFE, safeStart)
                putExtra(ScreenStreamService.EXTRA_URL, urls.first())
                urls.getOrNull(1)?.let { putExtra(ScreenStreamService.EXTRA_SECOND, it) }
                putExtra(ScreenStreamService.EXTRA_INTERNAL_AUDIO, gamingAudio)
                putExtra(ScreenStreamService.EXTRA_QUALITY, gamingQuality)
                putExtra(ScreenStreamService.EXTRA_MIC, gamingMic)
                putExtra(ScreenStreamService.EXTRA_RECONNECT, gamingAutoReconnect)
            }
            gamingNotice = null
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                gamingNotice = "Android no permitió iniciar Gaming. Vuelve a intentarlo desde la app."
            }
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requestGamingProjection = true
    }

    LaunchedEffect(requestGamingProjection) {
        if (requestGamingProjection) {
            requestGamingProjection = false
            try {
                gamingProjectionLauncher.launch(
                    (context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager)
                        .createScreenCaptureIntent()
                )
            } catch (_: RuntimeException) {
                pendingCapture = false
                gamingNotice = "Android no pudo abrir el permiso de pantalla. Vuelve a intentarlo."
            }
        }
    }

    var camera: MultiCamera2? by remember { mutableStateOf(null) }

    LaunchedEffect(gaming.startedAt) {
        while (gaming.sending && gaming.startedAt > 0L) {
            gamingElapsed = (SystemClock.elapsedRealtime() - gaming.startedAt) / 1000L
            delay(1000)
        }
    }

    LaunchedEffect(startedAt) {
        elapsed = 0L
        while (startedAt > 0L) {
            elapsed = (SystemClock.elapsedRealtime() - startedAt) / 1000L
            delay(1000)
        }
    }

    fun saveSettings() {
        prefs.edit()
            .putString("rtmp1", destination1)
            .putString("rtmp2", destination2)
            .putString("streamKey1", streamKey1)
            .putString("streamKey2", streamKey2)
            .putString("title", title)
            .putString("quality", quality)
            .apply()
    }

    val cameraOutputs = remember { RtmpOutputs() }
    val cameraMixer = remember { AlertMixer() }
    var cameraCounts by remember { mutableStateOf<YouTubeCounts?>(null) }
    var cameraAlerts by remember { mutableStateOf<AlertDirector?>(null) }
    fun endCamera(message: String) {
        cameraOutputs.clear()
        Audience.end(cameraAlerts)
        cameraAlerts = null
        cameraCounts = null
        camera?.let { cam ->
            if (cam.isRecording) runCatching { cam.stopRecord() }
            if (cam.isStreaming) {
                repeat(2) { i -> runCatching { cam.stopStream(MultiType.RTMP, i) } }
                if (cam.isStreaming) runCatching { cam.stopStream() }
            }
        }
        isStreaming = false
        isRecording = false
        startedAt = 0L
        bitrateText = "—"
        status = message
    }
    DisposableEffect(Unit) {
        onDispose {
            endCamera("Transmisión detenida")
            camera?.stopPreview()
        }
    }


    Column(Modifier.fillMaxSize().background(Color(0xFFF4F5FA)).safeDrawingPadding().imePadding()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            shadowElevation = 2.dp
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compactUi()) 10.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioBrand(44)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("StreamTotal", style = MaterialTheme.typography.titleLarge, color = Color(0xFF19171F))
                    Text(
                        if (gaming.running) "Pantalla compartida" else if (isStreaming) status else if (tab == "ALERTAS") "Comunidad" else if (tab == "🎮 GAMING") "Estudio de pantalla" else "Estudio de cámara",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (startedAt > 0L || gaming.sending) StreamDanger else Color(0xFF77727F)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (startedAt > 0L || gaming.sending) Color(0xFFFFE8EC) else Color(0xFFF0EDF5)
                ) {
                    Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (startedAt > 0L || gaming.sending) "●" else "○", color = if (startedAt > 0L || gaming.sending) StreamDanger else Color(0xFF8B8594))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (gaming.running) formatTime(gamingElapsed) else if (isStreaming) formatTime(elapsed) else "LISTO",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (startedAt > 0L || gaming.sending) StreamDanger else Color(0xFF66616E)
                        )
                    }
                }
            }
        }

        if ((tab != "🎮 GAMING" && tab != "ALERTAS" && !gaming.running) || isStreaming || isRecording) Box(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                .heightIn(min = if (compactUi()) 165.dp else 190.dp, max = if (compactUi()) 210.dp else 270.dp)
                .aspectRatio(16f / 9f, matchHeightConstraintsFirst = false)
                .background(Color(0xFF111014), RoundedCornerShape(22.dp))
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    OpenGlView(ctx).also { view ->
                        val multi = MultiCamera2(
                            view,
                            arrayOf(cameraOutputs.checker(0), cameraOutputs.checker(1)),
                            null, null, null
                        )
                        camera = multi
                        view.holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {
                                val selected = presets.first { it.name == quality }
                                multi.prepareVideo(selected.width, selected.height, selected.bitrate)
                                multi.prepareAudio(128_000, 44_100, true)
                                multi.startPreview()
                            }
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                if (camera === multi) endCamera("Cámara detenida")
                                multi.stopPreview()
                            }
                        })
                    }
                }
            )
            SurfaceOverlay(title, status, bitrateText, Modifier.align(Alignment.TopStart))
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 1.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "🎮 GAMING" to "Gaming",
                "ALERTAS" to "Alertas",
                "EN VIVO" to "Cámara",
                "🌐 REDES" to "Redes",
                "ESCENAS" to "Escenas",
                "AJUSTES" to "Ajustes"
            ).forEach { item ->
                FilterChip(
                    selected = tab == item.first,
                    onClick = { selectTab(item.first) },
                    enabled = (!gaming.running || item.first == "🎮 GAMING") && (!isStreaming || item.first != "ALERTAS"),
                    shape = RoundedCornerShape(14.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = StreamPurple,
                        selectedLabelColor = Color.White,
                        containerColor = Color.White
                    ),
                    label = { Text(item.second) }
                )
            }
        }

        Box(Modifier.fillMaxWidth().weight(1f)) {
        if (tab == "🎮 GAMING" || tab == "ALERTAS") {
            GamingHost(visible = tab == "🎮 GAMING") {
                GamingPanel(
                    prefs = prefs,
                    visible = tab == "🎮 GAMING",
                    editAlerts = { selectTab("ALERTAS") },
                    running = gaming.running,
                    transport = gaming,
                    pendingCapture = pendingCapture,
                    safeStart = safeStart,
                    onSafeStart = { safeStart = it },
                    status = if (gaming.running) gaming.status else gamingNotice ?: gaming.status,
                    bitrate = gaming.rateText,
                    elapsed = gamingElapsed,
                    outputs = gaming.outputs,
                    server = gamingServer,
                    onServer = { gamingNotice = "Listo para gaming"; gamingServer = it; prefs.edit().putString("gamingServer", it).apply() },
                    streamKey = gamingKey,
                    onStreamKey = { gamingNotice = "Listo para gaming"; gamingKey = it; prefs.edit().putString("gamingKey", it).apply() },
                    quality = gamingQuality,
                    audioEnabled = gamingAudio,
                    onQuality = { gamingQuality = it; prefs.edit().putString("gamingQuality", it).apply() },
                    onAudio = { gamingAudio = it; prefs.edit().putBoolean("gamingAudio", it).apply() },
                    micEnabled = gamingMic,
                    onMic = { gamingMic = it; prefs.edit().putBoolean("gamingMic", it).apply() },
                    autoReconnect = gamingAutoReconnect,
                    onAutoReconnect = { gamingAutoReconnect = it; prefs.edit().putBoolean("gamingAutoReconnect", it).apply() },
                    multiDestinations = multiDestinations,
                    onMultiDestinations = { enabled ->
                        multiDestinations = enabled
                        gamingNotice = null
                        prefs.edit().putBoolean("gamingDual", enabled).apply()
                        if (enabled) {
                            if (gamingQuality != "360p") gamingQuality = "480p"
                            gamingAutoReconnect = true
                            prefs.edit().putString("gamingQuality", gamingQuality)
                                .putBoolean("gamingAutoReconnect", true).apply()
                        }
                    },
                    secondServer = secondServer,
                    secondKey = secondKey,
                    onSecondServer = { gamingNotice = "Listo para gaming"; secondServer = it; prefs.edit().putString("gamingSecondServer", it).apply() },
                    onSecondKey = { gamingNotice = "Listo para gaming"; secondKey = it; prefs.edit().putString("gamingSecondKey", it).apply() },
                    onStart = start@{
                        if (pendingCapture || gaming.running) return@start
                        if (isStreaming || isRecording) {
                            gamingNotice = "Primero detén la transmisión o grabación de cámara"
                        } else if (targets().isEmpty()) {
                            gamingNotice = if (multiDestinations) "Revisa las dos URL y claves. Usa destinos distintos."
                                else "Revisa el servidor RTMP y la clave por separado"
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            gamingNotice = "Permite las notificaciones para ver el estado de Gaming"
                            pendingCapture = true
                            try {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } catch (_: RuntimeException) {
                                pendingCapture = false
                                gamingNotice = "No se pudo abrir el permiso de notificaciones."
                            }
                        } else {
                            pendingCapture = true
                            requestGamingProjection = true
                        }
                    },
                    onStop = {
                        context.startService(Intent(context, ScreenStreamService::class.java).setAction(ScreenStreamService.ACTION_STOP))
                    }
                )
            }
        }
        if (tab != "🎮 GAMING") key(tab) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        when (tab) {
            "ALERTAS" -> AlertsStudio(prefs, trial) { selectTab("🎮 GAMING") }
            "EN VIVO" -> LivePanel(
                destination1, { destination1 = it },
                destination2, { destination2 = it },
                title, { title = it },
                isStreaming, isRecording, muted, cameraCounts,
                onStart = {
                    if (gaming.running) {
                        android.widget.Toast.makeText(context, "Primero detén Gaming", android.widget.Toast.LENGTH_SHORT).show()
                        return@LivePanel
                    }
                    val urls = streamTargets(buildRtmpEndpoint(destination1, streamKey1),
                        buildRtmpEndpoint(destination2, streamKey2), destination2.isNotBlank())
                    val multi = camera
                    if (urls.isEmpty() || multi == null) {
                        status = "Revisa servidores y claves en Redes"
                        return@LivePanel
                    }
                    saveSettings()
                    val selected = presets.first { it.name == quality }
                    try {
                        val initial = initialRate(selected.bitrate, urls.size == 2)
                        if (!multi.prepareVideo(selected.width, selected.height, initial) || !multi.prepareAudio(128_000, 44_100, true)) {
                            status = "No se pudo preparar la cámara"
                            return@LivePanel
                        }
                        val options = alertOptions(prefs)
                        multi.setCustomAudioEffect(cameraMixer)
                        cameraMixer.muteOriginal = muted
                        multi.enableAudio()
                        cameraAlerts = Audience.begin(context, options, cameraMixer, multi.getGlInterface())
                        cameraOutputs.begin(context, options, urls, selected.bitrate, true, false,
                            client = { multi.getStreamClient(MultiType.RTMP, it) },
                            setRate = { multi.setVideoBitrateOnFly(it) },
                            requestFrame = { multi.requestKeyFrame() },
                            stopOne = { index -> runCatching { multi.stopStream(MultiType.RTMP, index) } },
                            report = { state ->
                                cameraCounts = state.counts
                                cameraAlerts?.connection(state.sending, state.counts, cameraOutputs.lookup)
                                if (!state.running) endCamera(state.status)
                                else {
                                    status = state.status
                                    isStreaming = true
                                    startedAt = state.startedAt
                                    bitrateText = state.rateText
                                }
                            })
                        urls.forEachIndexed { i, url -> multi.startStream(MultiType.RTMP, i, url) }
                    } catch (_: Exception) {
                        endCamera("No se pudo iniciar la cámara. Prueba 480p")
                    }
                },
                onStop = {
                    endCamera("Transmisión detenida")
                },
                onMute = {
                    muted = !muted
                    cameraMixer.muteOriginal = muted
                },
                onSwitch = { camera?.switchCamera() },
                onRecord = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val dir = context.getExternalFilesDir("Recordings")
                        val file = File(dir, "StreamTotal_\${System.currentTimeMillis()}.mp4")
                        dir?.mkdirs()
                        if (camera?.isRecording == true) {
                            camera?.stopRecord()
                            isRecording = false
                        } else {
                            camera?.startRecord(file.absolutePath)
                            isRecording = true
                        }
                    } else {
                        status = "La grabación requiere Android 8 o superior"
                    }
                }
            )
            "🌐 REDES" -> SocialNetworksPanel(
                destination1 = destination1,
                destination2 = destination2,
                socialSlot = socialSlot,
                selectedNetwork = socialNetwork,
                streamKey = if (socialSlot == 1) streamKey1 else streamKey2,
                onSlot = {
                    socialSlot = it
                    socialNetwork = prefs.getString("socialNetwork$it", if (it == 1) "YouTube" else "TikTok").orEmpty()
                },
                onNetwork = { network ->
                    socialNetwork = network
                    prefs.edit().putString("socialNetwork$socialSlot", network).apply()
                    val preset = socialPresets.first { it.name == network }
                    if (socialSlot == 1) {
                        if (destination1 != preset.server) streamKey1 = ""
                        destination1 = preset.server
                    } else {
                        if (destination2 != preset.server) streamKey2 = ""
                        destination2 = preset.server
                    }
                    saveSettings()
                },
                onServer = { value ->
                    if (socialSlot == 1) destination1 = value else destination2 = value
                    saveSettings()
                },
                onKey = { value ->
                    if (socialSlot == 1) {
                        streamKey1 = value
                        prefs.edit().putString("streamKey1", value).apply()
                    } else {
                        streamKey2 = value
                        prefs.edit().putString("streamKey2", value).apply()
                    }
                },
                onApply = {
                    saveSettings()
                    tab = "EN VIVO"
                }
            )
            "ESCENAS" -> ScenesPanel(title, { title = it }, quality, { quality = it; saveSettings() })
            "AJUSTES" -> SettingsPanel(
                quality,
                onQuality = { quality = it; saveSettings() },
                bitrate = bitrateText,
                onBitrateDown = { camera?.setVideoBitrateOnFly(1_500_000) },
                onBitrateUp = { camera?.setVideoBitrateOnFly(5_000_000) }
            )
        }
        }
        }
        }
    }
}

// Retain the editor and its scroll state across a chat test. The inactive
// editor is neither placed nor exposed to accessibility or touch input.
@Composable
private fun GamingHost(visible: Boolean, content: @Composable () -> Unit) {
    val modifier = if (visible) Modifier else Modifier.clearAndSetSemantics {}
    Layout(content = { Box(Modifier.fillMaxSize()) { content() } }, modifier = modifier.fillMaxSize()) { children, constraints ->
        val panel = if (visible) children.single().measure(constraints) else null
        layout(constraints.maxWidth, constraints.maxHeight) {
            panel?.placeRelative(0, 0)
        }
    }
}

@Composable
private fun SurfaceOverlay(title: String, status: String, bitrate: String, modifier: Modifier) {
    Column(modifier.padding(14.dp)) {
        Surface(color = Color.Black.copy(alpha = .55f), shape = RoundedCornerShape(12.dp)) {
            Text(title.ifBlank { "Mi transmisión" }, color = Color.White, modifier = Modifier.padding(12.dp, 7.dp))
        }
        Spacer(Modifier.height(8.dp))
        Surface(color = Color(0xFF9C1B35), shape = RoundedCornerShape(20.dp)) {
            Text(status, color = Color.White, modifier = Modifier.padding(12.dp, 6.dp))
        }
        if (bitrate != "—") Text(bitrate, color = Color.White, modifier = Modifier.padding(top = 6.dp))
    }
}


@Composable
private fun SocialNetworksPanel(
    destination1: String,
    destination2: String,
    socialSlot: Int,
    selectedNetwork: String,
    streamKey: String,
    onSlot: (Int) -> Unit,
    onNetwork: (String) -> Unit,
    onServer: (String) -> Unit,
    onKey: (String) -> Unit,
    onApply: () -> Unit
) {
    val currentUrl = if (socialSlot == 1) destination1 else destination2
    val preset = socialPresets.firstOrNull { it.name == selectedNetwork } ?: socialPresets.last()

    Column(Modifier.fillMaxWidth().padding(14.dp)) {
        Text("Redes sociales", style = MaterialTheme.typography.titleLarge)
        Text("Destinos para la cámara. Para compartir pantalla, configura los destinos en Gaming.", color = Color.Gray)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(socialSlot == 1, { onSlot(1) }, label = { Text("Destino 1") })
            FilterChip(socialSlot == 2, { onSlot(2) }, label = { Text("Destino 2") })
        }
        Spacer(Modifier.height(12.dp))
        Text("Plataforma", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            socialPresets.forEach { item ->
                FilterChip(selectedNetwork == item.name, { onNetwork(item.name) }, label = { Text(item.name) })
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(preset.hint, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = currentUrl,
            onValueChange = onServer,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Servidor RTMP") }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = streamKey,
            onValueChange = onKey,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            label = { Text("Clave de transmisión") }
        )
        Spacer(Modifier.height(12.dp))
        Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), color = Color(0xFFEDE9F4)) {
            Column(Modifier.padding(14.dp)) {
                Text("🔒 Seguridad", style = MaterialTheme.typography.titleMedium)
                Text("La clave se guarda localmente en el teléfono y no se muestra en pantalla.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = onApply, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = StreamPurple)) {
            Text("✓ GUARDAR DESTINO")
        }
        Spacer(Modifier.height(8.dp))
        Text("StreamTotal usa RTMP/RTMPS. Cada plataforma debe proporcionarte su servidor y clave.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    }
}

@Composable
private fun LivePanel(
    destination1: String, onDestination1: (String) -> Unit,
    destination2: String, onDestination2: (String) -> Unit,
    title: String, onTitle: (String) -> Unit,
    isStreaming: Boolean, isRecording: Boolean, muted: Boolean, cameraCounts: YouTubeCounts?,
    onStart: () -> Unit, onStop: () -> Unit, onMute: () -> Unit,
    onSwitch: () -> Unit, onRecord: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (isStreaming) {
            cameraCounts?.let { YouTubeScore(it) }
            LiveAlerts()
        }
        Text("Transmisión", style = MaterialTheme.typography.headlineSmall, color = Color(0xFF1D1A22))
        Text(
            if (isStreaming) "Mantén esta pantalla abierta mientras transmites con la cámara."
            else "Configura tu destino y empieza en un toque.",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF77727F)
        )
        Spacer(Modifier.height(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = Color.White,
            tonalElevation = 1.dp
        ) {
            Column(Modifier.padding(14.dp)) {
                OutlinedTextField(destination1, onDestination1, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Servidor RTMP") })
        Spacer(Modifier.height(7.dp))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(destination2, onDestination2, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Segundo destino · opcional") })
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(title, onTitle, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Título de la transmisión") })
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onSwitch, enabled = !isStreaming, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("↔ Cámara") }
            OutlinedButton(onClick = onMute, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text(if (muted) "🎙 Activar" else "🔇 Silenciar") }
            OutlinedButton(onClick = onRecord, enabled = isStreaming, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                Text(if (isRecording) "⏹ Rec" else "⏺ Rec")
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = if (isStreaming) onStop else onStart,
            modifier = Modifier.fillMaxWidth().height(62.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (isStreaming) StreamDanger else StreamPurple)
        ) {
            Text(if (isStreaming) "⏹  DETENER TRANSMISIÓN" else "🔴  INICIAR LIVE", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        Text("Diseñado para transmitir rápido, sin menús complicados.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8591))
    }
}

@Composable
private fun GamingPanel(
    prefs: android.content.SharedPreferences,
    visible: Boolean,
    editAlerts: () -> Unit,
    running: Boolean,
    transport: GamingState,
    pendingCapture: Boolean,
    safeStart: Boolean,
    onSafeStart: (Boolean) -> Unit,
    status: String,
    bitrate: String,
    elapsed: Long,
    outputs: List<OutputState>,
    server: String,
    onServer: (String) -> Unit,
    streamKey: String,
    onStreamKey: (String) -> Unit,
    quality: String,
    audioEnabled: Boolean,
    micEnabled: Boolean,
    onMic: (Boolean) -> Unit,
    autoReconnect: Boolean,
    onAutoReconnect: (Boolean) -> Unit,
    multiDestinations: Boolean,
    onMultiDestinations: (Boolean) -> Unit,
    secondServer: String,
    secondKey: String,
    onSecondServer: (String) -> Unit,
    onSecondKey: (String) -> Unit,
    onQuality: (String) -> Unit,
    onAudio: (Boolean) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val context = LocalContext.current
    val dual = multiDestinations
    val firstValid = buildRtmpEndpoint(server, streamKey).isNotBlank()
    val secondValid = buildRtmpEndpoint(secondServer, secondKey).isNotBlank()
    val duplicate = dual && firstValid && buildRtmpEndpoint(server, streamKey) == buildRtmpEndpoint(secondServer, secondKey)
    val ready = firstValid && (!dual || secondValid) && !duplicate
    val scroll = rememberScrollState()
    var confirmStop by remember { mutableStateOf(false) }
    LaunchedEffect(running, status.takeIf { !running }) {
        if (running || status.startsWith("Revisa")) scroll.scrollTo(0)
        if (!running) confirmStop = false
    }
    if (confirmStop && running) {
        AlertDialog(onDismissRequest = { confirmStop = false },
            title = { Text("¿Terminar la transmisión?") },
            text = { Text(if (dual) "Se detendrán los dos destinos." else "Se detendrá la captura de pantalla.") },
            confirmButton = { TextButton(onClick = { confirmStop = false; onStop() }) { Text("Terminar", color = StreamDanger) } },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Continuar") } })
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = RoundedCornerShape(24.dp), color = Color(0xFF140E36)) {
                Column(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color(0xFF140E36), Color(0xFF332064), Color(0xFF19244B)))).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (running) "●  " + transport.headline else "CAPTURA DE PANTALLA",
                            color = if (transport.confirmed) Color(0xFF5FF0C3) else Color(0xFFBCBCFF),
                            style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        Text(formatTime(elapsed), color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                    if (running && outputs.isNotEmpty()) {
                        outputs.forEach { out ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(out.label, style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.weight(1f))
                                Text(out.detail, color = when {
                                    out.ended -> Color(0xFFFFBDAB)
                                    out.rate > 0 -> Color(0xFFD8CEFF)
                                    else -> Color(0xFFFFDF98)
                                }, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    } else {
                        val hint = when {
                            running -> status
                            status != "Listo para gaming" -> status
                            !firstValid -> "Agrega la clave del primer destino"
                            dual && !secondValid -> "Completa el segundo destino"
                            duplicate -> "Usa dos destinos diferentes"
                            dual -> "Dos destinos configurados"
                            else -> "Destino configurado"
                        }
                        Text(hint, style = MaterialTheme.typography.titleMedium, color = Color.White)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = .18f))
                    if (running) {
                        if (transport.safeMode) {
                            Text("Inicio seguro · sin contador, chat ni burbuja durante esta sesión.", color = Color(0xFFFFDF98))
                        } else transport.publication?.let { value ->
                            Text(value.label, color = if (transport.confirmed) Color(0xFF63F4CD) else Color(0xFFFFDF98),
                                style = MaterialTheme.typography.titleSmall)
                            Text(transport.publicationHint ?: value.hint, color = Color.White, style = MaterialTheme.typography.bodySmall)
                        }
                        transport.counts?.let { YouTubeScore(it) }
                        if (transport.backpressure) Text("Subida saturada · ajustando calidad", color = Color(0xFFFFDF98))
                        Text(transport.stats, color = Color(0xFFDED5FF),style = MaterialTheme.typography.bodySmall)
                    }
                    val targetFps = gamingProfile(quality).fps
                    val speed = if (running && transport.encodedFps != null)
                        "${transport.encodedFps}/$targetFps fps" else "Objetivo $targetFps fps"
                    Text("$quality  ·  $speed  ·  " + if (running) "Subida total $bitrate" else "Video adaptable",
                        color = Color(0xFFE7E4FF), style = MaterialTheme.typography.bodyMedium)
                    if (running) {
                        val muted by ScreenStreamService.muted.collectAsState()
                        LiveTools(transport.sending, muted == false)
                    } else Preflight(quality == "360p",dual,micEnabled || (audioEnabled && Build.VERSION.SDK_INT >= 29)) {
                        onQuality("360p")
                    }
                }
            }
            if (!running) {
                Surface(Modifier.fillMaxWidth(), color = Color.White, shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        StudioToggle("Inicio seguro", safeStart, !pendingCapture, onSafeStart)
                        Text("Solo para esta transmisión. Conserva el audio del juego y el micrófono según tus ajustes. Omite el chat, los avisos, los contadores y la burbuja. Detén desde la app o la notificación.",
                            style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
                    }
                }
                if (visible && (destinationLabel(server,0) == "YouTube" || (dual && destinationLabel(secondServer,1) == "YouTube"))) {
                    YouTubeSetup(prefs, safeStart, editAlerts)
                }
                LastBroadcast(prefs)
            }
            if (running) {
                val muted by ScreenStreamService.muted.collectAsState()
                if (muted == true) Button(onClick = { ScreenStreamService.toggleSound() },
                    modifier = Modifier.fillMaxWidth()) { Text("Directo silenciado · Activar audio") }
                LiveAlerts()
            }
            if (!running) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false, true).forEach { two ->
                        val selected = dual == two
                        Surface(onClick = { if (!selected) onMultiDestinations(two) },
                            modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp),
                            color = if (selected) StreamPurple else Color.White) {
                            Column(Modifier.padding(14.dp)) {
                                Text(if (two) "Dos destinos" else "Un destino",
                                    color = if (selected) Color.White else Color(0xFF211934), style = MaterialTheme.typography.titleSmall)
                                Text(if (two) "YouTube + TikTok" else "Menor consumo",
                                    style = MaterialTheme.typography.bodySmall, color = if (selected) Color(0xFFECE6FF) else Color.DarkGray)
                            }
                        }
                    }
                }
                DestinationEditor(0, server, streamKey, onServer, onStreamKey)
                if (dual) DestinationEditor(1, secondServer, secondKey, onSecondServer, onSecondKey)
                if (destinationLabel(server,0) == "YouTube" || (dual && destinationLabel(secondServer,1) == "YouTube")) {
                    Text("Enviando indica tráfico desde el teléfono. Para comprobar si tu video es público, ve a Alertas → YouTube y activa Verificar video para ver espectadores y Me gusta.",
                        color = StreamPurpleDark,style = MaterialTheme.typography.bodySmall)
                }
            }
            Surface(Modifier.fillMaxWidth(), color = Color.White, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Calidad y sonido", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("360p", "480p", "720p", "1080p").forEach { q ->
                            FilterChip(selected = quality == q, enabled = !running,
                                onClick = { onQuality(q) }, label = { Text(if (q == "360p") "360p ligero" else q) })
                        }
                    }
                    Text(when {
                        dual -> "Cada destino usa tu subida. Si hay cortes, prueba primero con uno."
                        quality == "360p" -> "Modo ligero · 24 fps. Menos detalle para reducir el trabajo del teléfono y el consumo de subida."
                        else -> "Si el juego o el audio se traban, prueba 360p ligero con un solo destino."
                    }, style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
                    StudioToggle("Micrófono", micEnabled, !running, onMic)
                    if (Build.VERSION.SDK_INT >= 29) StudioToggle("Audio del juego", audioEnabled, !running, onAudio)
                    if (Build.VERSION.SDK_INT >= 29 && micEnabled && audioEnabled) AudioBalance(prefs,running)
                    StudioToggle("Reconexión automática", autoReconnect, !running, onAutoReconnect)
                    if (!running) BubblePreview()
                    if (!running && !Settings.canDrawOverlays(context)) {
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + context.packageName)))
                            }.onFailure { android.widget.Toast.makeText(context, "Busca Mostrar sobre otras apps en Ajustes", android.widget.Toast.LENGTH_LONG).show() }
                        }) { Text("Activar burbuja flotante (opcional)") }
                    }
                    if (!running) Text("Si compartes toda la pantalla, activa No molestar para ocultar notificaciones.",
                        style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
                }
            }
        }
        Surface(shadowElevation = 6.dp, color = Color.White) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!running && status != "Listo para gaming" && !status.startsWith("Gaming detenido")) {
                    Text(status, color = Color(0xFF8B2942), style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 6.dp))
                }
                Button(onClick = { if (running) confirmStop = true else onStart() },
                    enabled = running || (ready && !pendingCapture),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (running) StreamDanger else StreamPurple)) {
                    Text(when {
                        running -> "Detener transmisión"
                        pendingCapture -> "Esperando permiso de Android…"
                        !ready -> "Completa los datos para iniciar"
                        safeStart -> if (dual) "Inicio seguro · dos destinos" else "Iniciar en modo seguro"
                        dual -> "Transmitir a dos destinos"
                        else -> "Iniciar transmisión"
                    }, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
internal fun StudioToggle(title: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = change, enabled = enabled)
    }
}

@Composable
private fun DestinationEditor(
    index: Int, server: String, secret: String, changeServer: (String) -> Unit, changeKey: (String) -> Unit
) {
    val valid = buildRtmpEndpoint(server, secret).isNotBlank()
    var editing by remember(index) { mutableStateOf(!valid) }
    val name = destinationLabel(server, index)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Color.White) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.size(32.dp), shape = RoundedCornerShape(10.dp),
                    color = if (index == 0) Color(0xFFEEE9FF) else Color(0xFFDAF8FF)) {
                    Box(contentAlignment = Alignment.Center) { Text("${index + 1}", color = Color(0xFF292149)) }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Text(if (valid) "Datos guardados" else "Faltan datos válidos",
                        style = MaterialTheme.typography.bodySmall, color = if (valid) Color(0xFF086348) else Color(0xFF7D5433))
                }
                if (valid) TextButton(onClick = { editing = !editing }) { Text(if (editing) "Listo" else "Editar") }
            }
            if (editing || !valid) {
                if (index == 1) Text("Para TikTok, usa el servidor y la clave que te da TikTok LIVE para software externo.",
                    style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
                if (index == 0 && server.isBlank()) TextButton(onClick = { changeServer(socialPresets.first().server) }) {
                    Text("Usar servidor de YouTube")
                }
                OutlinedTextField(value = server, onValueChange = changeServer,
                    modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Servidor RTMP o RTMPS") },
                    shape = RoundedCornerShape(14.dp))
                OutlinedTextField(value = secret, onValueChange = changeKey,
                    modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Clave de transmisión") },
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            }
        }
    }
}

@Composable
private fun ScenesPanel(title: String, onTitle: (String) -> Unit, quality: String, onQuality: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
        Text("Escenas", style = MaterialTheme.typography.titleLarge)
        Text("Prepara el flujo del directo con Inicio, Gameplay, Pausa y Final.", color = Color.Gray)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("🎬 Inicio", "🎮 Gameplay", "⏸ Pausa", "🏁 Final").forEach { scene ->
                OutlinedButton(onClick = {
                    onTitle(
                        when (scene) {
                            "🎬 Inicio" -> "Bienvenidos al directo"
                            "🎮 Gameplay" -> "Gameplay en vivo"
                            "⏸ Pausa" -> "Volvemos enseguida"
                            else -> "Gracias por ver"
                        }
                    )
                }) { Text(scene) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Calidad", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { preset ->
                FilterChip(quality == preset.name, { onQuality(preset.name) }, label = { Text(preset.name) })
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Título actual: $title")
        Spacer(Modifier.height(8.dp))
        Text("Los overlays gráficos codificados en el vídeo serán la siguiente capa.", color = Color.Gray)
    }
}

@Composable
private fun SettingsPanel(
    quality: String,
    onQuality: (String) -> Unit,
    bitrate: String,
    onBitrateDown: () -> Unit,
    onBitrateUp: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
        Text("Ajustes de emisión", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Text("Calidad")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { preset ->
                FilterChip(quality == preset.name, { onQuality(preset.name) }, label = { Text(preset.name) })
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Bitrate actual: $bitrate")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = onBitrateDown) { Text("1.5 Mbps") }
            OutlinedButton(onClick = onBitrateUp) { Text("5 Mbps") }
        }
        Spacer(Modifier.height(12.dp))
        Text("El bitrate puede ajustarse durante la transmisión.", color = Color.Gray)
    }
}

@Composable
private fun StudioBrand(size: Int) {
    Surface(modifier = Modifier.size(size.dp), shape = RoundedCornerShape((size / 3).dp), color = Color(0xFF100931)) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(R.drawable.streamtotal_brand),
            contentDescription = null,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun AccountConnectRow(
    icon: String,
    name: String,
    connected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (connected) Color(0xFFE8F7EF) else Color.White,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(icon, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(if (connected) "Cuenta conectada" else "No conectada", style = MaterialTheme.typography.bodySmall, color = if (connected) StreamSuccess else Color.Gray)
            }
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (connected) StreamSuccess else StreamPurple
                )
            ) {
                Text(if (connected) "✓ Conectada" else "Conectar")
            }
        }
    }
}


internal fun formatTime(seconds: Long): String =
    String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)

private val StreamPurple = Color(0xFF6C3BFF)
private val StreamPurpleDark = Color(0xFF4D25C7)
private val StreamCyan = Color(0xFF00A8D6)
private val StreamDanger = Color(0xFFE63B5B)
private val StreamSuccess = Color(0xFF19A974)
private val StreamBackground = Color(0xFFF5F3F9)

// Responsive sizing: keeps controls reachable on compact phones such as ZTE Blade A56.
@Composable
private fun compactUi(): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 760

@Composable
private fun StreamTotalTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = StreamPurple,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE9E1FF),
        onPrimaryContainer = StreamPurpleDark,
        secondary = StreamCyan,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDDF7FF),
        onSecondaryContainer = Color(0xFF004E63),
        tertiary = StreamSuccess,
        error = StreamDanger,
        background = StreamBackground,
        surface = Color.White
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun BubblePreview() {
    var expanded by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = { expanded = !expanded }, modifier = Modifier.size(48.dp),
            color = if (muted) StreamDanger else StreamPurple, shape = RoundedCornerShape(50)) {
            Box(contentAlignment = Alignment.Center) { StudioBrand(40) }
        }
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "Cerrar prueba" else "Probar botón flotante")
        }
    }
    if (expanded) {
        val example = remember {
            GamingState("YouTube",true,1_600_000L,1L,listOf(OutputState("YouTube","enviando",1_600_000L)), counts = YouTubeCounts(23, 12))
        }
        Text("Prueba sin emitir con cifras de ejemplo. Morado indica envío y verde indica que el video elegido figura en vivo y público. Arrastra la burbuja al borde que prefieras. Silenciar corta todo el audio enviado, incluido el juego, el micrófono y los avisos.",
            style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
        Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
            AndroidView(modifier = Modifier.width(242.dp), factory = { ctx ->
                FloatingPanel(ctx, true, true) { action ->
                    hint = when (action) {
                        PadAction.SOUND -> { muted = !muted; if (muted) "Audio silenciado" else "Audio activo" }
                        PadAction.ALERTS -> { paused = !paused; if (paused) "Avisos en pausa" else "Avisos activos" }
                        PadAction.GAME -> "Durante el directo abrirá Free Fire si está instalado."
                        PadAction.SKIP -> "Se omitiría el aviso actual."
                        PadAction.MARK -> "Guardará el tiempo de la jugada en el resumen al terminar."
                        PadAction.HIDE, PadAction.END -> { expanded = false; "" }
                    }
                }
            }, update = { it.render(example,435L,muted,paused,true) })
        }
        if (hint.isNotEmpty()) Text(hint, color = StreamPurpleDark, style = MaterialTheme.typography.bodySmall)
        Text("Los controles de avisos aparecen al activar Alertas. En Chat y moderación puedes elegir la esquina de los comentarios.",
            style = MaterialTheme.typography.bodySmall,color = Color.DarkGray)
    }
}
