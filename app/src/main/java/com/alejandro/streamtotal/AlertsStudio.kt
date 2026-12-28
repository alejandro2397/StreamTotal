package com.alejandro.streamtotal

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val night = Color(0xFF191134)
private val purple = Color(0xFF6941DD)
private val grey = Color(0xFF59536B)

@Composable
private fun AlertSection(title: String, body: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = Color.White, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = night)
            body()
        }
    }
}

@Composable
private fun Field(title: String, value: String, secret: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.trim().take(4096)) }, label = { Text(title) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp))
}

@Composable
private fun HelpLink(label: String, link: String) {
    val handler = LocalUriHandler.current
    TextButton(onClick = { runCatching { handler.openUri(link) } }) { Text(label) }
}

@Composable
internal fun AlertsStudio(prefs: SharedPreferences, trial: ChatTrial, back: () -> Unit) {
    val context = LocalContext.current
    var o by remember { mutableStateOf(alertOptions(prefs)) }
    var demo by remember { mutableStateOf(AudienceStatus()) }
    var checking by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var checkingVideo by remember { mutableStateOf(false) }
    var videoResult by remember { mutableStateOf<VideoSnapshot?>(null) }
    LaunchedEffect(checkingVideo) {
        if (!checkingVideo || trial.disposed) return@LaunchedEffect
        try {
            val result = checkOnce(context,o)
            if (!trial.disposed) videoResult = result
        } finally {
            if (!trial.disposed) checkingVideo = false
        }
    }
    var details by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    val fingerprint = remember { signingFingerprint(context)?.chunked(2)?.joinToString(":") }
    val validYoutube = youtubeTarget(o.youtube) != null && o.googleKey.isNotBlank()
    var diagnostics by remember { mutableStateOf(emptyMap<String,String>()) }
    val sources = remember(o) { listOfNotNull(
        if (validYoutube) "YouTube" else null,
        if (o.facebook.matches(Regex("[0-9]{4,32}")) && o.pageToken.isNotBlank()) "Facebook" else null,
        if (o.elements.isNotBlank()) "StreamElements" else null
    ) }
    fun save(value: AlertOptions) {
        if (listening) trial.stop()
        o = value
        checkingVideo = false
        videoResult = null
        value.save(prefs)
        checking = false
        listening = false
        diagnostics = emptyMap()
    }
    DisposableEffect(trial) { onDispose { trial.dispose() } }
    LaunchedEffect(checking) {
        if (!checking || trial.disposed) return@LaunchedEffect
        val feed = AudienceFeeds(context.applicationContext, o, {}, {}, { name, msg -> if (!trial.disposed) diagnostics = diagnostics + (name to msg) })
        try {
            feed.start()
            delay(14_000)
        } finally {
            feed.close()
            if (!trial.disposed) checking = false
        }
    }
    LaunchedEffect(listening) {
        if (!listening || trial.disposed) return@LaunchedEffect
        trial.stop()
        demo = AudienceStatus()
        val local = o.copy(elements = "", facebook = "", pageToken = "", commandOnly = true, readChat = true, showChat = true)
        val player = AlertDirector(context, local, AlertMixer(), null) { if (!trial.disposed) demo = it }
        val feed = AudienceFeeds(context.applicationContext, local, player::receive, player::retract) { name, msg ->
            if (!trial.disposed) diagnostics = diagnostics + (name to msg)
        }
        val finishTrial = trial.attach(feed::close, player::close)
        try {
            seconds = 90
            feed.start()
            while (seconds > 0 && !trial.disposed) {
                delay(1000L)
                if (!trial.disposed) seconds--
            }
        } finally {
            finishTrial()
            if (!trial.disposed) {
                listening = false
                demo = AudienceStatus()
            }
        }
    }
    fun test(paid: Boolean, gift: Boolean = false, like: Boolean = false) {
        if (trial.disposed) return
        trial.stop()
        demo = AudienceStatus()
        val sample = if (like) AudienceEvent("yt:example","YouTube","Carlos","!like",chatAuthorId = "example")
            else if (gift) AudienceEvent("demo", "Regalo de YouTube", "Luis", "Flor de prueba", "10 joyas", true)
            else if (paid) AudienceEvent("demo", "PRUEBA · SUPER CHAT", "Andrea", "¡Vamos, Ale! Saludos desde Izalco.", "2 USD", true)
            else AudienceEvent("demo", "PRUEBA · CHAT", "Mario", "!voz ¡Qué buen partido, Ale!")
        val player = AlertDirector(context, o.copy(readChat = true, commandOnly = false, blocked = "", thankNamed = true),
            AlertMixer(), null) { if (!trial.disposed) demo = it }
        trial.attach({}, player::close)
        player.receive(sample)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(Modifier.fillMaxWidth(), color = night, shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.background(Brush.linearGradient(listOf(night, Color(0xFF3D2176)))).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Alertas y voz", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                val art = remember { BannerArt() }
                val idle = remember { Cue(AudienceEvent("0","VISTA PREVIA","Tu comunidad","Prueba la animación y la voz",support = true),0L,6000L) }
                val cue = demo.cue
                var now by remember { mutableLongStateOf(0L) }
                LaunchedEffect(cue) {
                    while (cue != null) { now = SystemClock.elapsedRealtime(); delay(45L) }
                }
                Canvas(Modifier.fillMaxWidth().aspectRatio(800f/180f)) {
                    art.draw(drawContext.canvas.nativeCanvas, cue ?: idle, if (cue == null) 900L else now, size.width, size.height)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { test(true) }, enabled = !listening, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFCAFAED),contentColor = night)) { Text("Super Chat") }
                    Button(onClick = { test(false) }, enabled = !listening, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE5DFFF),contentColor = night)) { Text("Chat") }
                }
                Button(onClick = { test(true, true) }, enabled = !listening, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = purple)) { Text("Probar regalo de YouTube") }
                OutlinedButton(onClick = { test(false, like = true) }, enabled = !listening, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text("♥   Probar agradecimiento por like") }
                Text(if (listening) "Prueba con el chat real. Solo se escucha en este teléfono."
                    else "Estos ejemplos no envían dinero ni inician un directo.",
                    color = Color(0xFFE4DDF7), style = MaterialTheme.typography.bodySmall)
                if (demo.voiceHint.isNotEmpty()) Text(demo.voiceHint, color = Color(0xFFFFD6AB))
            }
        }
        AlertSection("YouTube · conectar el chat") {
            StudioToggle("Activar alertas", o.enabled, true) { save(o.copy(enabled=it)) }
            Text("1  ·  Usa el enlace del video o escribe tu @canal para buscar el directo público automáticamente.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            Field("Enlace del video o @canal", o.youtube) { save(o.copy(youtube=it)) }
            if (o.youtube.isNotBlank() && youtubeTarget(o.youtube) == null)
                Text("Revisa el enlace o escribe el usuario con @.", color = Color(0xFFA62349))
            if (youtubeTarget(o.youtube)?.let { it.video == null } == true)
                Text("Busca hasta 6 veces al iniciar. Si hay varios directos usa el enlace exacto.", color = grey, style = MaterialTheme.typography.bodySmall)
            Text("2  ·  Pega tu clave de YouTube Data API v3. La clave de emisión se usa solo en Gaming o Cámara.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            Field("Clave API de Google",o.googleKey,true) { save(o.copy(googleKey=it)) }
            TextButton(onClick = { details = !details }) { Text(if (details) "Ocultar instrucciones" else "Cómo conseguir mi clave") }
            if (details) {
                Text("Elige un proyecto de Google Cloud o crea uno. Habilita la API y luego entra en Credenciales → Crear credenciales → Clave de API.",
                    style = MaterialTheme.typography.bodySmall, color = grey)
                HelpLink("1. Activar YouTube Data API v3", "https://console.cloud.google.com/apis/library/youtube.googleapis.com")
                HelpLink("2. Crear o restringir clave", "https://console.cloud.google.com/apis/credentials")
                Text("Restringe la clave a YouTube Data API v3. Para limitarla a esta app de Android, copia estos datos. Guarda tu clave en privado.",
                    style = MaterialTheme.typography.bodySmall, color = grey)
                SelectionContainer {
                    Column {
                        Text(context.packageName, style = MaterialTheme.typography.bodySmall)
                        if (fingerprint != null) Text("SHA-1  ·  $fingerprint", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            HorizontalDivider()
            StudioToggle("Verificar video al transmitir",o.checkVideo,true) { save(o.copy(checkVideo=it)) }
            Text("Muestra espectadores y Me gusta en Gaming, Cámara y el panel flotante. Se actualizan aproximadamente cada 20 s. Una raya indica que YouTube no facilitó la cifra.",
                color = night, style = MaterialTheme.typography.bodySmall)
            Text("Con @canal se busca un único directo público. Si hay varios o no está listado, pega el enlace del video. La consulta consume cuota. Nunca pegues aquí tu clave de transmisión.",
                color = grey, style = MaterialTheme.typography.bodySmall)
            if (o.checkVideo && checkSetup(o) != VideoCheck.CHECKING)
                Text(checkSetup(o).hint, color = Color(0xFFA62349))
            if (youtubeTarget(o.youtube) != null) {
                Button(onClick = { videoResult = null; checkingVideo = true }, enabled = !checkingVideo && o.googleKey.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()) {
                    Text(if (checkingVideo) "Consultando…" else "Consultar estado del video")
                }
                videoResult?.let {
                    Text(it.check.label + " · " + it.detail, color = if (it.check == VideoCheck.PUBLIC) Color(0xFF086348) else grey)
                    it.counts?.let { numbers -> YouTubeScore(numbers) }
                }
                (videoId(o.youtube) ?: videoResult?.video)?.let { id ->
                    HelpLink("Abrir video en YouTube","https://www.youtube.com/watch?v=$id")
                }
            }
            Text("Se verifica el video elegido. Comprueba en Studio que la señal de la vista previa corresponde a tu partida.", color = grey,
                style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Text("3  ·  Con un directo público activo, inicia la prueba. Cuando diga «Chat conectado», envía !voz Hola Ale desde YouTube. Se leerá aquí con los filtros activos.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            Button(onClick = {
                if (!listening) diagnostics = emptyMap() else trial.stop()
                listening = !listening
            }, enabled = validYoutube && !checking, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = if (listening) Color(0xFFA62349) else purple)) {
                Text(if (listening) "Detener prueba · $seconds s" else "Probar chat real · 90 s")
            }
            diagnostics["YouTube"]?.let { Text(it, color = grey) }
            if (listening) Text("La prueba se detiene al salir de Alertas. Al transmitir se usará tu configuración guardada.", color = grey, style = MaterialTheme.typography.bodySmall)
            if (validYoutube && (!o.enabled || !o.readChat))
                Text("Para escuchar el chat al transmitir, activa las alertas y la lectura de chat.", style = MaterialTheme.typography.bodySmall, color = grey)
            StudioToggle("Leer el chat en voz alta", o.readChat, true) { save(o.copy(readChat=it)) }
            Text("YouTube envía los Super Chats, stickers, membresías y regalos disponibles en tu directo. No necesitas StreamElements para estos avisos.",
                color = grey, style = MaterialTheme.typography.bodySmall)
        }
        AlertSection("Me gusta de YouTube") {
            StudioToggle("Agradecer por nombre con !like", o.thankNamed, true) { save(o.copy(thankNamed=it)) }
            Text("Si Carlos escribe !like en el chat, se oye «Carlos, gracias por tu like». YouTube no revela quién pulsó Me gusta. El saludo responde al mensaje y se limita a uno por cuenta durante la sesión.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            StudioToggle("Agradecer si suben los likes", o.thankTotals, true) { save(o.copy(thankTotals=it)) }
            Text("Cuando aumenta el total, se oye un agradecimiento sin nombre. Varios likes entre consultas se agrupan.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            StudioToggle("Melodía para los likes", o.likeMusic, true) { save(o.copy(likeMusic=it)) }
            if (o.thankNamed || o.thankTotals) {
                if (!o.enabled) Text("Activa las alertas en la sección de YouTube.",color = Color(0xFFA62349))
                if (!validYoutube) Text("Configura el video y la clave API de Google.",color = Color(0xFFA62349))
                if (o.thankTotals && checkSetup(o) != VideoCheck.CHECKING)
                    Text("Activa Verificar video al transmitir y configura el canal o el enlace del directo.",color = Color(0xFFA62349))
                if (o.volume == 0) Text("Sube el volumen de alertas para escuchar los saludos.",color = Color(0xFFA62349))
            }
            Text("Usa el volumen de alertas. La lectura general del chat puede quedar apagada.", style = MaterialTheme.typography.bodySmall, color = grey)
        }
        AlertSection("Durante el directo") {
            Text(if (sources.isEmpty()) "Configura al menos una fuente abajo. La clave de transmisión no incluye el chat."
                else "Fuentes configuradas · " + sources.joinToString(), color = grey, style = MaterialTheme.typography.bodySmall)
            StudioToggle("Música de agradecimiento", o.music, true) { save(o.copy(music=it)) }
            StudioToggle("Leer nombre, importe y mensaje", o.readSupport, true) { save(o.copy(readSupport=it)) }
            StudioToggle("Mostrar alertas abajo", o.bottom, true) { save(o.copy(bottom=it)) }
            StudioToggle("Escuchar también en el teléfono", o.headphones, true) { save(o.copy(headphones=it)) }
            Text("Usa audífonos para evitar eco. La voz y la música también se mezclan en el directo.", color = grey,
                style = MaterialTheme.typography.bodySmall)
            Text("Volumen de alertas · ${o.volume} %")
            Slider(o.volume.toFloat(), { o = o.copy(volume=it.toInt()) }, valueRange = 0f..100f,
                onValueChangeFinished = { o.save(prefs) })
        }
        AlertSection("Chat y moderación") {
            StudioToggle("Ver comentarios al jugar", o.gameChat, true) { save(o.copy(gameChat=it)) }
            StudioToggle("Incluir comentarios en el video", o.showChat, true) { save(o.copy(showChat=it)) }
            if (o.gameChat) Text("Activa la burbuja en Gaming. Si compartes toda la pantalla, YouTube puede ver los comentarios del teléfono. Para evitar duplicados elige una sola vista.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            if (o.gameChat || o.showChat) {
                Text("Esquina del chat", style = MaterialTheme.typography.titleSmall)
                val corners = listOf("Arriba izq.","Arriba der.","Abajo izq.","Abajo der.")
                repeat(2) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(2) { col ->
                            val index = row * 2 + col
                            FilterChip(selected = o.corner == index, modifier = Modifier.weight(1f),
                                onClick = { save(o.copy(corner = index)) }, label = { Text(corners[index]) })
                        }
                    }
                }
                Text("Desaparecer después de", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3,5,8).forEach { seconds ->
                        FilterChip(selected = o.chatSeconds == seconds, onClick = { save(o.copy(chatSeconds=seconds)) },
                            label = { Text("$seconds s") })
                    }
                }
                var sample by remember { mutableStateOf<Cue?>(null) }
                val art = remember { BannerArt() }
                var time by remember { mutableLongStateOf(0L) }
                LaunchedEffect(sample) {
                    val cue = sample ?: return@LaunchedEffect
                    while (SystemClock.elapsedRealtime() - cue.start < cue.duration) {
                        time = SystemClock.elapsedRealtime()
                        delay(45L)
                    }
                    sample = null
                }
                Button(onClick = {
                    time = SystemClock.elapsedRealtime()
                    sample = Cue(AudienceEvent("sample","YouTube","Andrea","¡Vamos, Ale!"),time,o.chatSeconds*1000L)
                },modifier=Modifier.fillMaxWidth()) { Text("Probar comentario en la esquina") }
                sample?.let { cue ->
                    Box(Modifier.fillMaxWidth().aspectRatio(16f/9f).background(night,RoundedCornerShape(14.dp)).padding(6.dp)) {
                        Text("Vista previa", color = Color(0xffaea3d6), modifier = Modifier.align(Alignment.Center))
                        val position = listOf(Alignment.TopStart,Alignment.TopEnd,Alignment.BottomStart,Alignment.BottomEnd)[o.corner]
                        Canvas(Modifier.align(position).fillMaxWidth(.54f).aspectRatio(800f/180f)) {
                            art.draw(drawContext.canvas.nativeCanvas,cue,time,size.width,size.height)
                        }
                    }
                }
                if (!o.enabled) Text("Activa las alertas para usar los comentarios.", color = Color(0xFFA62349))
            }
            StudioToggle("Filtrar por !voz", o.commandOnly, o.gameChat || o.showChat || o.readChat) { save(o.copy(commandOnly=it)) }
            if (o.commandOnly && (o.gameChat || o.showChat)) {
                StudioToggle("Mostrar también el resto sin voz", o.silentChat, true) { save(o.copy(silentChat=it)) }
            }
            Text(when {
                !o.commandOnly -> "Entran todos los mensajes permitidos. Si activas la lectura, también se oirán en el directo."
                o.silentChat && (o.gameChat || o.showChat) -> "Los comentarios normales aparecen sin sonido. Con la lectura activa, solo se leen los que empiezan por !voz."
                else -> "Solo entran mensajes como «!voz Saludos desde Sonsonate». Las aportaciones se gestionan por separado."
            },
                style = MaterialTheme.typography.bodySmall, color = grey)
            OutlinedTextField(o.blocked, { save(o.copy(blocked=it.take(400))) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Palabras bloqueadas, separadas por comas") }, shape = RoundedCornerShape(14.dp))
            Text("Se filtran enlaces, repeticiones y números largos. Revisa tus filtros antes de activar la lectura pública.",
                style = MaterialTheme.typography.bodySmall, color = grey)
        }
        AlertSection("Aportes · StreamElements") {
            Text("Conecta tu canal y configura tu página de aportes en StreamElements. Copia el JWT de ese canal. Solo se anuncian aportes aprobados y completados.",
                color = grey, style = MaterialTheme.typography.bodySmall)
            Field("JWT del canal",o.elements,true) { save(o.copy(elements=it)) }
            HelpLink("Abrir StreamElements", "https://streamelements.com/dashboard")
        }
        AlertSection("Facebook Live · comentarios") {
            Text("Para páginas con acceso a Graph API. Usa el ID numérico del directo y un token de página autorizado para leer sus comentarios.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            Field("ID del video en vivo",o.facebook) { save(o.copy(facebook=it)) }
            Field("Token de la página",o.pageToken,true) { save(o.copy(pageToken=it)) }
            HelpLink("Permisos de Facebook Live", "https://developers.facebook.com/docs/graph-api/reference/live-video/comments/")
        }
        AlertSection("Comprobar conexiones") {
            Text("Los cambios se guardan cifrados en este teléfono. Cada consulta va al proveedor correspondiente. No compartas tokens ni claves.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            Button(onClick = { diagnostics = emptyMap(); checking = true }, enabled = !checking && !listening && sources.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()) { Text(if (checking) "Comprobando…" else "Probar conexiones sin transmitir") }
            diagnostics.forEach { (source, detail) -> Text("$source · $detail", color = grey) }
            TextButton(onClick = { save(o.copy(youtube="",googleKey="",facebook="",pageToken="",elements="",enabled=false,checkVideo=false)) }) {
                Text("Desconectar todas las fuentes")
            }
        }
        Button(onClick = back, modifier = Modifier.fillMaxWidth().heightIn(min=54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = purple)) { Text("Volver a Gaming") }
    }
}

@Composable
internal fun LiveAlerts() {
    val state by Audience.state.collectAsState()
    if (state.sources.isEmpty() && state.cue == null) return
    AlertSection("Comunidad  ·  ${state.supports} apoyos") {
        state.sources.forEach { (source, detail) ->
            Text("$source · $detail", style = MaterialTheme.typography.bodySmall, color = grey)
        }
        if (state.voiceHint.isNotEmpty()) Text(state.voiceHint, color = Color(0xFF8D2344))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { Audience.skip() }) { Text("Saltar") }
            Button(onClick = { Audience.pause() }) { Text(if (state.paused) "Reanudar" else "Pausar alertas") }
        }
        state.recent.take(3).forEach {
            Text("${it.kind} · ${it.author}  ${it.amount}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun YouTubeScore(values: YouTubeCounts) {
    Row(Modifier.fillMaxWidth().background(night, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Espectadores", style = MaterialTheme.typography.labelMedium, color = Color(0xFFC6BDF0))
            Text(values.viewers?.toString() ?: "—", style = MaterialTheme.typography.titleLarge, color = Color(0xFF69F6CD))
            if (values.viewers == null) Text("Sin cifra de YouTube", style = MaterialTheme.typography.bodySmall, color = Color.White)
        }
        Column(Modifier.weight(1f)) {
            Text("♥  Me gusta", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFFBACC))
            Text(values.likes?.toString() ?: "—", style = MaterialTheme.typography.titleLarge, color = Color.White)
        }
    }
}

internal fun AlertOptions.withLiveTools() = copy(
    enabled = true, checkVideo = true, gameChat = true, silentChat = true
)

@Composable
internal fun YouTubeSetup(prefs: SharedPreferences, safe: Boolean, edit: () -> Unit) {
    var saved by remember(prefs) { mutableStateOf(alertOptions(prefs)) }
    val target = youtubeTarget(saved.youtube)
    val context = LocalContext.current
    val overlay = android.provider.Settings.canDrawOverlays(context)
    val ready = saved.enabled && saved.checkVideo && saved.gameChat && (!saved.commandOnly || saved.silentChat)
    Surface(Modifier.fillMaxWidth(), color = Color.White, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("YouTube · espectadores y avisos", color = night, style = MaterialTheme.typography.titleMedium)
            when {
                safe -> Text("Desactiva Inicio seguro para usar el chat, el contador y la burbuja.", color = Color(0xFF92213D))
                target == null || saved.googleKey.isBlank() -> {
                    Text(if (target == null) "Falta el @canal o el enlace del directo." else "Falta la clave API de Google.", color = grey)
                    OutlinedButton(onClick = edit) { Text("Configurar en Alertas") }
                }
                else -> {
                    Text(if (target.video == null) "Se buscará un único directo público del canal." else
                        "Se usará el video guardado. Si es de otro día, cambia el enlace o usa tu @canal.", color = grey)
                    if (!ready) {
                        Text("Activa los contadores, las alertas y los comentarios en la esquina. Al compartir toda la pantalla, los comentarios pueden salir en el video. Se conservan los ajustes de voz y los filtros de seguridad.",
                            color = grey, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            saved = saved.withLiveTools()
                            saved.save(prefs)
                        }, modifier = Modifier.fillMaxWidth()) { Text("Activar contador y avisos") }
                    } else {
                        Text("Contador y avisos activados", color = Color(0xFF086348))
                        Text(when {
                            !saved.readChat -> "Lectura del chat apagada. Puedes activarla en Alertas."
                            saved.commandOnly -> "La voz solo lee mensajes que empiezan por !voz."
                            else -> "Lectura del chat activada."
                        }, color = grey, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!overlay) Text("Para verlos al jugar, activa la burbuja flotante en Calidad y sonido.", color = Color(0xFF92213D))
                    TextButton(onClick = edit) { Text("Revisar canal y alertas") }
                }
            }
        }
    }
}
