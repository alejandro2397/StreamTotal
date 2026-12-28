package com.alejandro.streamtotal

import android.app.Activity
import java.net.URI
import java.util.Locale

internal fun captureGranted(code: Int, hasData: Boolean) =
    code == Activity.RESULT_OK && hasData

internal data class VideoProfile(val width: Int, val height: Int, val bitrate: Int, val fps: Int = 30)

internal fun gamingProfile(quality: String?) = when (quality) {
    "360p" -> VideoProfile(640, 360, 1_050_000, 24)
    "480p" -> VideoProfile(854, 480, 1_500_000)
    "1080p" -> VideoProfile(1920, 1080, 5_500_000)
    else -> VideoProfile(1280, 720, 3_500_000)
}

internal data class GamingState(
    val status: String = "Listo para gaming",
    val running: Boolean = false,
    val bitrate: Long = 0L,
    val startedAt: Long = 0L,
    val outputs: List<OutputState> = emptyList(),
    val publication: VideoCheck? = null,
    val retries: Int = 0,
    val droppedFrames: Long = 0L,
    val backpressure: Boolean = false,
    val audioDrops: Long = 0L,
    val pressureSamples: Int = 0,
    val encodedFps: Int? = null,
    val counts: YouTubeCounts? = null,
    val publicationHint: String? = null,
    val safeMode: Boolean = false
) {
    val sending get() = running && bitrate > 0L
    val youtubeSending get() = sending && outputs.count { it.label == "YouTube" } == 1 &&
        outputs.any { it.label == "YouTube" && it.rate > 0 && !it.ended }
    val partial get() = sending && outputs.any { it.ended || it.rate <= 0 }
    val confirmed get() = youtubeSending && !partial && publication == VideoCheck.PUBLIC
    val headline get() = when {
        !sending -> if (outputs.any { it.detail == "sin datos" }) "SIN DATOS" else "CONECTANDO"
        partial -> "PARCIAL"
        confirmed -> "YT PÚBLICO"
        else -> "ENVIANDO"
    }
    val stats get() = "Reintentos $retries · Cuadros descartados $droppedFrames · Audio descartado $audioDrops · Congestión $pressureSamples s aprox."
    fun stopped(message: String): GamingState {
        if (outputs.isEmpty()) return GamingState(message)
        return GamingState("$message · $stats")
    }
    val rateText get() = if (sending) {
        if (bitrate < 100_000L) "${maxOf(1L, bitrate / 1000)} kbps"
        else String.format(Locale.US, "%.1f Mbps", bitrate / 1_000_000.0)
    } else "—"

}

internal fun buildRtmpEndpoint(server: String, key: String): String {
    val base = server.trim().trimEnd('/')
    val secret = key.trim().trim('/')
    if (secret.isEmpty() || secret.any { it.isWhitespace() || it.isISOControl() }) return ""
    val uri = runCatching { URI(base) }.getOrNull() ?: return ""
    val host = uri.host?.lowercase(Locale.ROOT) ?: return ""
    if (uri.scheme?.lowercase(Locale.ROOT) !in listOf("rtmp", "rtmps")) return ""
    if (host == "a.rtmp.youtube.com" || host == "a.rtmps.youtube.com") {
        // Older installs can contain the non-TLS host with a TLS scheme, or a key in both fields.
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
            uri.port !in listOf(-1, 443, 1935) || secret.any { it in "/?#" }) return ""
        if (uri.rawPath != "/live2" && uri.rawPath != "/live2/$secret") return ""
        return "rtmps://a.rtmps.youtube.com:443/live2/$secret"
    }
    if (uri.rawUserInfo != null || uri.rawFragment != null || uri.rawQuery != null ||
        secret.contains("://") || secret.contains('#')) return ""
    return if (base.endsWith("/$secret")) base else "$base/$secret"
}

internal enum class RtmpFailure(val message: String, val retryable: Boolean = false) {
    DESTINATION("Revisa el servidor RTMP y la clave por separado"),
    REJECTED("Publicación rechazada. Revisa la clave y la emisión en Studio"),
    TLS("Error TLS. Revisa el servidor RTMPS, el puerto y la fecha del teléfono"),
    NETWORK("Falló la conexión RTMP. Revisa tu red y el servidor", true)
}

// Never echo a provider error: it can contain the stream key or the full URL.
internal fun classifyFailure(reason: String): RtmpFailure {
    val detail = reason.lowercase(Locale.ROOT)
    return when {
        listOf("malformed", "unsupported protocol", "invalid url").any { it in detail } -> RtmpFailure.DESTINATION
        listOf("badname", "rejected", "publish.failed", "unauthorized", "auth", "forbidden", "invalid key", "invalid stream").any { it in detail } -> RtmpFailure.REJECTED
        listOf("ssl", "tls", "certificate").any { it in detail } -> RtmpFailure.TLS
        else -> RtmpFailure.NETWORK
    }
}

internal fun streamTargets(first: String, second: String, dual: Boolean): List<String> = when {
    first.isBlank() -> emptyList()
    !dual -> listOf(first)
    second.isBlank() || first == second -> emptyList()
    else -> listOf(first, second)
}

internal fun destinationLabel(url: String, index: Int): String {
    val host = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
    return when {
        host.endsWith(".youtube.com") -> "YouTube"
        host.endsWith(".tiktok.com") || host.endsWith(".tiktokcdn.com") -> "TikTok"
        else -> "Destino ${index + 1}"
    }
}

internal fun initialRate(limit: Int, dual: Boolean) = if (dual) limit * 3 / 4 else limit

// One encoder feeds both sockets. Back off promptly but probe upward only after 20 quiet seconds.
internal class UploadRate(private val limit: Int, dual: Boolean) {
    var target = initialRate(limit, dual)
        private set
    private val floor = maxOf(if (limit <= 1_100_000) 480_000 else 700_000, limit / 3).coerceAtMost(target)
    private var quiet = 0
    fun sample(backlog: Boolean, allSending: Boolean): Int {
        if (backlog) {
            quiet = 0
            target = maxOf(floor, target * 3 / 4)
        } else if (!allSending) {
            quiet = 0
        } else if (++quiet >= 20) {
            quiet = 0
            target = minOf(limit, target + maxOf(75_000, target / 10))
        }
        return target
    }
}

internal fun retryDelayMs(failures: Int): Long? = when (failures) {
    0 -> 1_000L
    1 -> 2_000L
    2 -> 4_000L
    3, 4, 5 -> 8_000L
    else -> null
}

internal data class OutputState(val label: String, val detail: String = "conectando", val rate: Long = 0, val ended: Boolean = false)

internal fun OutputState.expireRate(sinceLastSample: Long) =
    if (rate > 0 && !ended && sinceLastSample >= 8000L) copy(detail = "sin datos", rate = 0L) else this

internal fun combineOutputs(outputs: List<OutputState>, previous: GamingState, now: Long): GamingState {
    val total = outputs.filterNot { it.ended }.sumOf { it.rate.coerceAtLeast(0L) }
    val text = outputs.joinToString(" · ") { "${it.label}: ${it.detail}" }
    val since = if (total <= 0L) 0L else if (previous.sending) previous.startedAt else now
    return GamingState(text, outputs.any { !it.ended }, total, since, outputs)
}

// Window coordinates relative to the usable screen area. Keep the center height when
// expanding; only a drag updates the stored vertical fraction.
internal data class DockPosition(val right: Boolean = true, val fraction: Float = 0.38f) {
    fun place(width: Int, height: Int, w: Int, h: Int, margin: Int): Pair<Int,Int> {
        val maxX = (width - w).coerceAtLeast(0)
        val maxY = (height - h).coerceAtLeast(0)
        val x = minOf(maxX/2, margin)
        val y = minOf(maxY/2, margin)
        return (if (right) maxX - x else x) to
            ((height * fraction).toInt() - h/2).coerceIn(y, maxY - y)
    }
    companion object {
        fun released(width: Int, height: Int, centerX: Int, centerY: Int) =
            DockPosition(centerX >= width/2, (centerY / height.coerceAtLeast(1).toFloat()).coerceIn(0f,1f))
    }
}

// Sample every second. Ignore a single short burst (for example a large I-frame),
// but act on dropped media, a large queue or two consecutive moderate samples.
internal class UploadPressure {
    private var buffering = false
    fun sample(bytes: Long, rate: Int, dropped: Boolean, congested: Boolean): Boolean {
        val high = bytes > rate / 16L
        val moderate = bytes > rate / 32L
        val result = dropped || congested || high || (moderate && buffering)
        buffering = moderate
        return result
    }
}

internal fun viewerBadge(state: GamingState): String {
    val n = state.counts?.viewers
    return when {
        !state.youtubeSending -> "…"
        n != null -> "◉ $n"
        state.publication == VideoCheck.PUBLIC || state.publication == VideoCheck.UNLISTED -> "◉ —"
        state.publication == null || state.publication == VideoCheck.CHECKING || state.publication == VideoCheck.SEARCHING -> "…"
        else -> "YT !"
    }
}
