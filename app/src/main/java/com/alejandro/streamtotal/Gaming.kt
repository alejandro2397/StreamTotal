package com.alejandro.streamtotal

import android.app.Activity
import java.net.URI
import java.util.Locale

internal fun captureGranted(code: Int, hasData: Boolean) =
    code == Activity.RESULT_OK && hasData

internal data class VideoProfile(val width: Int, val height: Int, val bitrate: Int, val fps: Int = 30)

internal fun gamingProfile(quality: String?) = when (quality) {
    "480p" -> VideoProfile(854, 480, 2_000_000)
    "1080p" -> VideoProfile(1920, 1080, 5_500_000)
    else -> VideoProfile(1280, 720, 3_500_000)
}

internal data class GamingState(
    val status: String = "Listo para gaming",
    val running: Boolean = false,
    val bitrate: Long = 0L,
    val startedAt: Long = 0L
) {
    val live get() = running && bitrate > 0L
    val rateText get() = if (live) {
        if (bitrate < 100_000L) "${maxOf(1L, bitrate / 1000)} kbps"
        else String.format(Locale.US, "%.1f Mbps", bitrate / 1_000_000.0)
    } else "—"

    fun traffic(rate: Long, now: Long): GamingState {
        if (!running) return this
        if (rate <= 0L) return GamingState("Conectado · sin datos", running = true)
        return GamingState("🔴 EN VIVO", true, rate, if (live) startedAt else now)
    }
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
    return "$base/$secret"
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
