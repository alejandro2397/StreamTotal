package com.alejandro.streamtotal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val plum = Color(0xFF392567)
private val lavender = Color(0xFFF0EBFF)
private val inkText = Color(0xFF281F45)

private data class Readiness(val network: String, val warning: String)

private fun readiness(context: Context): Readiness {
    val net = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java)!!
        manager.getNetworkCapabilities(manager.activeNetwork)
    }.getOrNull()
    val network = when {
        net == null -> "Sin red detectada"
        net.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        net.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Datos móviles"
        else -> "Otra red"
    }
    val power = context.getSystemService(PowerManager::class.java)
    val warnings = buildList {
        if (net?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true)
            add("Android no confirma acceso a Internet. Revisa tu conexión.")
        if (Build.VERSION.SDK_INT >= 29 && runCatching { power?.currentThermalStatus ?: 0 }.getOrDefault(0) >= PowerManager.THERMAL_STATUS_MODERATE)
            add("El teléfono se está calentando. Deja que se enfríe antes de jugar.")
        if (power?.isPowerSaveMode == true) add("El ahorro de batería puede limitar el rendimiento.")
    }
    return Readiness(network, warnings.joinToString(" "))
}

@Composable
internal fun Preflight(light: Boolean, dual: Boolean, hasAudio: Boolean, chooseLight: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var ready by remember { mutableStateOf(readiness(context)) }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                ready = readiness(context)
                delay(6000)
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Antes de iniciar  ·  " + ready.network, color = Color.White, style = MaterialTheme.typography.titleSmall)
        val note = listOf(ready.warning, if (!hasAudio) "Juego y micrófono apagados." else "",
            if (dual) "Dos destinos consumen más subida." else "").filter { it.isNotBlank() }.joinToString(" ")
        if (note.isNotEmpty()) Text(note, color = Color(0xFFFFD797), style = MaterialTheme.typography.bodySmall)
        if (!light && !dual) {
            FilledTonalButton(onClick = chooseLight,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFBDF7E8),contentColor = Color(0xFF133331))) {
                Text("Usar modo ligero · 360p y 24 fps")
            }
        }
    }
}

@Composable
internal fun AudioBalance(prefs: SharedPreferences, running: Boolean) {
    var game by remember { mutableIntStateOf(prefs.getInt(GAME_LEVEL,100).coerceIn(0,100)) }
    var voice by remember { mutableIntStateOf(prefs.getInt(VOICE_LEVEL,100).coerceIn(0,100)) }
    fun save() { prefs.edit().putInt(GAME_LEVEL,game).putInt(VOICE_LEVEL,voice).apply() }
    if (running) {
        Text("Juego $game%   ·   Voz $voice%", color = plum)
        return
    }
    Surface(shape = RoundedCornerShape(18.dp), color = lavender) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("Mezcla para el público", style = MaterialTheme.typography.titleSmall, color = inkText)
            Text("Usa audífonos para evitar eco.", style = MaterialTheme.typography.bodySmall, color = plum)
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = voice == 100 && game == 35, onClick = { game = 35; voice = 100; save() },
                    label = { Text("Destacar voz") })
                FilterChip(selected = voice == 100 && game == 100, onClick = { game = 100; voice = 100; save() },
                    label = { Text("Original") })
            }
            Text("Juego   $game%", style = MaterialTheme.typography.labelLarge)
            Slider(value = game.toFloat(), onValueChange = { game = it.roundToInt() }, onValueChangeFinished = { save() },
                valueRange = 0f..100f, steps = 19)
            Text("Micrófono   $voice%", style = MaterialTheme.typography.labelLarge)
            Slider(value = voice.toFloat(), onValueChange = { voice = it.roundToInt() }, onValueChangeFinished = { save() },
                valueRange = 0f..100f, steps = 19)
            if (voice + game == 0) Text("Ambas pistas están en silencio.", color = Color(0xFF932640))
        }
    }
}

@Composable
internal fun LiveTools(enabled: Boolean, sound: Boolean) {
    val owner = LocalLifecycleOwner.current
    var level by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf("") }
    if (sound) {
        LaunchedEffect(owner) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                ScreenStreamService.takePeak()
                while (isActive) {
                    delay(250)
                    level = ScreenStreamService.takePeak()
                }
            }
        }
        val color = if (level >= 32000) Color(0xFFFFAA96) else Color(0xFF66F0CC)
        Text(when {
            level >= 32000 -> "Pico alto · posible saturación"
            level < 32 -> "Salida local · sin señal apreciable"
            else -> "Audio de salida · nivel local"
        }, color = Color.White, style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val lit = (kotlin.math.sqrt(level / 32768f) * 22).roundToInt()
            repeat(22) { i ->
                Spacer(Modifier.weight(1f).height(7.dp).background(if (i < lit) color else Color(0xFF554A79), RoundedCornerShape(2.dp)))
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(enabled = enabled, onClick = { hint = ScreenStreamService.markPlay() }) {
            Text("☆  Marcar jugada")
        }
        Text(hint, Modifier.padding(start = 10.dp), color = Color.White, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun LastBroadcast(prefs: SharedPreferences) {
    val report = remember(prefs) { BroadcastReview.decode(prefs.getString(LAST_REVIEW,null)) } ?: return
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Color.White) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Última sesión de Gaming", color = inkText, style = MaterialTheme.typography.titleMedium)
            Text(formatTime(report.seconds) + "   ·   " + report.height + "p   ·   " + report.marks.size + " jugadas",
                color = plum, fontWeight = FontWeight.Medium)
            Text(report.advice, color = inkText, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Ocultar detalles" else "Ver rendimiento y jugadas")
            }
            if (expanded) {
                HorizontalDivider()
                Text("Reintentos ${report.retries}   ·   Congestión ≈ ${report.congestion} s")
                Text("Descartes en el envío   ·   Video ${report.frames}   ·   Audio ${report.audio}")
                if (report.largestRead > 0) {
                    Surface(shape = RoundedCornerShape(14.dp),color = lavender) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Continuidad de audio", style = MaterialTheme.typography.titleSmall, color = plum)
                            Text("Retrasos de captura ≥ 100 ms   ·   ${report.capturePauses}",color = inkText)
                            if (report.capturePauses > 0) Text("Mayor retraso   ·   ${report.longestDelayMs} ms",color = inkText)
                            Text("Bloque recibido más grande   ·   ${report.largestRead} bytes",style = MaterialTheme.typography.bodySmall,color = plum)
                            Text("Un retraso puede recuperarse. Compara con los descartes del envío y escucha la repetición.",style = MaterialTheme.typography.bodySmall,color = plum)
                        }
                    }
                }
                Text("FPS por debajo del 75% del objetivo (${report.target} fps) en ${report.slow} de ${report.samples} mediciones.")
                Text("Datos locales de todos los destinos. El tiempo incluye reconexiones.", color = plum, style = MaterialTheme.typography.bodySmall)
                if (report.marks.isNotEmpty()) {
                    Text("Jugadas marcadas", style = MaterialTheme.typography.titleSmall)
                    Text(report.timestamps(), Modifier.fillMaxWidth().background(lavender,RoundedCornerShape(12.dp)).padding(12.dp), color = plum)
                    Text("Tiempos aproximados desde el primer envío. Revisa el desfase en la repetición de YouTube antes de recortar.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Jugadas",report.timestamps()))
                        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context,"Tiempos copiados",Toast.LENGTH_SHORT).show()
                    }) { Text("Copiar tiempos") }
                }
            }
        }
    }
}
