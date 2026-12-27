package com.alejandro.streamtotal

import org.json.JSONArray
import org.json.JSONObject

internal const val LAST_REVIEW = "gaming.review.v1"
internal const val MAX_MARKS = 30
internal const val GAME_LEVEL = "gaming.mix.game"
internal const val VOICE_LEVEL = "gaming.mix.voice"
internal fun gain(percent: Int) = percent.coerceIn(0, 100) / 100f

// Only aggregates and offsets are retained. No channel, stream key, audio or chat.
internal data class BroadcastReview(
    val seconds: Long, val height: Int, val target: Int, val samples: Int, val slow: Int,
    val retries: Int, val congestion: Int, val frames: Long, val audio: Long, val marks: List<Long>,
    val capturePauses: Int = 0, val longestDelayMs: Long = 0, val largestRead: Int = 0
) {
    val strained get() = congestion >= 3 || frames > 0 || audio > 0 || retries > 0
    val lowFps get() = slow >= 5 && slow * 4L >= samples
    val advice get() = when {
        capturePauses > 0 && strained -> "Hubo retrasos de captura y problemas de envío. Prueba solo el audio del juego con un destino y revisa la conexión."
        capturePauses > 0 -> "La captura de audio llegó tarde. Si oyes cortes, baja los gráficos del juego y prueba una sola fuente de audio."
        audio > 0 -> "Se descartó audio en el envío. Prueba un solo destino y revisa la subida y el estado en YouTube Studio."
        strained && lowFps -> "Hubo incidencias de envío y bajones de fps. Prueba un solo destino, Wi-Fi estable y gráficos bajos."
        strained -> "Hubo incidencias de envío. Prueba un solo destino y revisa la subida y el estado en YouTube Studio."
        lowFps -> "Los fps bajaron con frecuencia. Es normal en pantallas quietas. Si pasaba al jugar, baja los gráficos del juego."
        samples < 5 -> "Faltan muestras para evaluar los fps. Prueba un minuto con movimiento."
        else -> "Sin pérdidas registradas ni bajones frecuentes. Comprueba también el audio y la imagen en YouTube Studio."
    }
    fun timestamps() = marks.mapIndexed { index, at -> formatTime(at) + "  Jugada " + (index + 1) }.joinToString("\n")

    fun encode() = JSONObject().put("seconds", seconds).put("height", height).put("target", target)
        .put("samples",samples).put("slow",slow).put("retries",retries).put("congestion",congestion)
        .put("frames",frames).put("audio",audio).put("marks",JSONArray(marks))
        .put("capturePauses",capturePauses).put("longestDelayMs",longestDelayMs).put("largestRead",largestRead).toString()

    companion object {
        fun decode(raw: String?): BroadcastReview? = runCatching {
            val o = JSONObject(raw ?: return null)
            val times = o.getJSONArray("marks")
            val duration = o.getLong("seconds")
            require(duration >= 0 && times.length() <= MAX_MARKS)
            BroadcastReview(duration,o.getInt("height"),o.getInt("target"),o.getInt("samples"),
                o.getInt("slow"),o.getInt("retries"),o.getInt("congestion"),o.getLong("frames"),
                o.getLong("audio"),List(times.length()) { times.getLong(it).also { t -> require(t in 0..duration) } },
                o.optInt("capturePauses",0),o.optLong("longestDelayMs",0L),o.optInt("largestRead",0))
        }.getOrNull()
    }
}

// Main-thread only. RTMP callbacks may come multiple times per second and per destination.
// FPS samples come from the encoder once, never from each network callback.
internal class BroadcastLog(private val profile: VideoProfile) {
    private var first: Long? = null
    private var last = GamingState()
    private var samples = 0
    private var slow = 0
    private val marks = mutableListOf<Long>()
    fun update(state: GamingState, now: Long) {
        if (state.sending && first == null) first = now
        last = state
    }
    fun fps(value: Int) {
        if (!last.sending || value < 0) return
        samples++
        if (value < profile.fps * .75f) slow++
    }
    fun mark(now: Long): String {
        val origin = first ?: return "Espera a que haya señal"
        if (!last.sending) return "Espera a que haya señal"
        val at = (now - origin).coerceAtLeast(0L) / 1000
        if (marks.size >= MAX_MARKS) return "Límite de 30 jugadas"
        if (at - (marks.lastOrNull() ?: -3L) < 3) return "Jugada ya marcada"
        marks.add(at)
        return "Jugada " + marks.size + " · " + formatTime(at)
    }
    fun finish(now: Long): BroadcastReview? {
        val origin = first ?: return null
        return BroadcastReview((now - origin).coerceAtLeast(0L) / 1000, profile.height, profile.fps,
            samples, slow, last.retries, last.pressureSamples, last.droppedFrames, last.audioDrops, marks.toList())
    }
}

// Stereo PCM16LE, after mixing and mute. Sample both channels every eighth pair.
// This measures local peaks before AAC encoding, not what YouTube received.
internal fun peak16(data: ByteArray, start: Int, size: Int): Int {
    if (start !in data.indices || size <= 0) return 0
    val end = start + minOf(size, data.size - start)
    var peak = 0
    var i = start
    while (i + 1 < end) {
        val sample = (data[i].toInt() and 255) or (data[i+1].toInt() shl 8)
        peak = maxOf(peak, kotlin.math.abs(sample))
        i += if ((i - start) % 32 == 0) 2 else 30
    }
    return peak
}
