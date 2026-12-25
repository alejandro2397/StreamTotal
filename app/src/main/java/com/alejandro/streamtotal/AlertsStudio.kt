package com.alejandro.streamtotal

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
internal fun AlertsStudio(prefs: SharedPreferences, back: () -> Unit) {
    val context = LocalContext.current
    var o by remember { mutableStateOf(alertOptions(prefs)) }
    var preview by remember { mutableStateOf<AlertDirector?>(null) }
    var demo by remember { mutableStateOf(AudienceStatus()) }
    var checking by remember { mutableStateOf(false) }
    var diagnostics by remember { mutableStateOf(emptyMap<String,String>()) }
    val sources = remember(o) { listOfNotNull(
        if (videoId(o.youtube) != null && o.googleKey.isNotBlank()) "YouTube" else null,
        if (o.facebook.matches(Regex("[0-9]{4,32}")) && o.pageToken.isNotBlank()) "Facebook" else null,
        if (o.elements.isNotBlank()) "StreamElements" else null
    ) }
    fun save(value: AlertOptions) {
        o = value
        value.save(prefs)
        checking = false
        diagnostics = emptyMap()
    }
    DisposableEffect(Unit) { onDispose { preview?.close() } }
    LaunchedEffect(checking) {
        if (!checking) return@LaunchedEffect
        val feed = AudienceFeeds(o, {}, {}, { name, msg -> diagnostics = diagnostics + (name to msg) })
        try {
            feed.start()
            delay(14_000)
        } finally {
            feed.close()
            checking = false
        }
    }
    fun test(paid: Boolean) {
        preview?.close()
        demo = AudienceStatus()
        val sample = if (paid) AudienceEvent("demo", "PRUEBA · APORTE", "Andrea", "¡Vamos, Ale! Saludos desde Izalco.", "2 USD", true)
            else AudienceEvent("demo", "PRUEBA · CHAT", "Mario", "!voz ¡Qué buen partido, Ale!")
        preview = AlertDirector(context, o.copy(readChat = true, commandOnly = false, blocked = ""),
            AlertMixer(), null) { demo = it }.also { it.receive(sample) }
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
                    Button(onClick = { test(true) }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFCAFAED),contentColor = night)) { Text("Probar aporte") }
                    Button(onClick = { test(false) }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE5DFFF),contentColor = night)) { Text("Probar chat") }
                }
                Text("Pruebas locales con mensajes de ejemplo. No envían dinero ni inician un directo.",
                    color = Color(0xFFE4DDF7), style = MaterialTheme.typography.bodySmall)
                if (demo.voiceHint.isNotEmpty()) Text(demo.voiceHint, color = Color(0xFFFFD6AB))
            }
        }
        AlertSection("Durante el directo") {
            StudioToggle("Activar alertas", o.enabled, true) { save(o.copy(enabled=it)) }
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
            StudioToggle("Leer el chat en voz alta", o.readChat, true) { save(o.copy(readChat=it)) }
            StudioToggle("Mostrar mensajes en el video", o.showChat, true) { save(o.copy(showChat=it)) }
            StudioToggle("Solo mensajes con !voz", o.commandOnly, o.showChat || o.readChat) { save(o.copy(commandOnly=it)) }
            Text("Ejemplo  ·  !voz Saludos desde Sonsonate. El contenido se comparte con todos los destinos. Las aportaciones tienen prioridad.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            OutlinedTextField(o.blocked, { save(o.copy(blocked=it.take(400))) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Palabras bloqueadas, separadas por comas") }, shape = RoundedCornerShape(14.dp))
            Text("Se filtran enlaces, repeticiones y números largos. Revisa tus filtros antes de activar la lectura pública.",
                style = MaterialTheme.typography.bodySmall, color = grey)
        }
        AlertSection("YouTube · chat y Super Chat") {
            Text("Programa tu directo y pega su enlace público. Cambia el enlace en cada emisión. Se necesita una clave de YouTube Data API v3.",
                style = MaterialTheme.typography.bodySmall, color = grey)
            Field("Enlace o ID del video", o.youtube) { save(o.copy(youtube=it)) }
            if (o.youtube.isNotBlank() && videoId(o.youtube) == null) Text("Usa el enlace del video, no el del canal.", color = Color(0xFFA62349))
            Field("Clave API de Google",o.googleKey,true) { save(o.copy(googleKey=it)) }
            HelpLink("Abrir YouTube Data API v3", "https://console.cloud.google.com/apis/library/youtube.googleapis.com")
            HelpLink("Gestionar credenciales de Google", "https://console.cloud.google.com/apis/credentials")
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
            Button(onClick = { diagnostics = emptyMap(); checking = true }, enabled = !checking && sources.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()) { Text(if (checking) "Comprobando…" else "Probar conexiones sin transmitir") }
            diagnostics.forEach { (source, detail) -> Text("$source · $detail", color = grey) }
            TextButton(onClick = { save(o.copy(youtube="",googleKey="",facebook="",pageToken="",elements="",enabled=false)) }) {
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
