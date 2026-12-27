package com.alejandro.streamtotal

import android.content.Context
import kotlinx.coroutines.*
import org.json.JSONObject

// This checks the video the creator selected. Public metadata cannot bind an RTMP
// socket to a channel or establish that frames reached a particular viewer.
internal enum class VideoCheck(val label: String, val hint: String) {
    OFF("Sin verificar", "Comprueba la vista previa en YouTube Studio o activa la verificación en Alertas."),
    NEED_LINK("Falta el enlace", "En Alertas pega el enlace del video de hoy, no el @canal."),
    NEED_KEY("Falta la clave API", "Añade tu clave de YouTube Data API v3 en Alertas."),
    CHECKING("Consultando", "Esperando respuesta de YouTube."),
    PUBLIC("Video en vivo · público", "YouTube confirma que el video elegido está en directo y es público."),
    UNLISTED("En vivo · no listado", "El video se puede abrir con su enlace. Revisa Visibilidad en Studio."),
    PRIVATE("Privado", "Revisa la visibilidad en Studio."),
    UPCOMING("Programado", "Revisa la vista previa y el botón Transmitir en vivo en Studio."),
    ENDED("Finalizado", "Ese enlace es de una transmisión anterior. Usa el del nuevo directo."),
    ORDINARY("Sin directo activo", "Revisa el video elegido en YouTube Studio."),
    MISSING("Video no visible", "Comprueba el enlace y la privacidad. No se pudo consultar el video."),
    UNKNOWN("Sin confirmar", "Comprueba el estado en YouTube Studio."),
    API("Error de API", "Revisa tu clave API, los permisos y la cuota de Google Cloud."),
    NETWORK("Consulta interrumpida", "Se volverá a consultar el video sin reiniciar el envío.")
}

internal fun videoCheck(response: JSONObject, id: String): VideoCheck {
    val item = response.optJSONArray("items")?.optJSONObject(0) ?: return VideoCheck.MISSING
    if (item.optString("id") != id) return VideoCheck.UNKNOWN
    val details = item.optJSONObject("liveStreamingDetails")
    val mode = item.optJSONObject("snippet")?.optString("liveBroadcastContent")
    val privacy = item.optJSONObject("status")?.optString("privacyStatus")
    if (details != null && !details.isNull("actualEndTime")) return VideoCheck.ENDED
    if (privacy == "private") return VideoCheck.PRIVATE
    if (mode == "upcoming") return VideoCheck.UPCOMING
    if (mode == "none") return VideoCheck.ORDINARY
    if (mode != "live" || details == null || details.isNull("actualStartTime") ||
        details.optString("actualStartTime").isBlank()) return VideoCheck.UNKNOWN
    return when (privacy) {
        "public" -> VideoCheck.PUBLIC
        "unlisted" -> VideoCheck.UNLISTED
        else -> VideoCheck.UNKNOWN
    }
}

internal fun checkSetup(o: AlertOptions): VideoCheck = when {
    !o.checkVideo -> VideoCheck.OFF
    videoId(o.youtube) == null -> VideoCheck.NEED_LINK
    o.googleKey.isBlank() -> VideoCheck.NEED_KEY
    else -> VideoCheck.CHECKING
}

internal data class YouTubeCounts(val viewers: Long?, val likes: Long?)
internal data class VideoSnapshot(val check: VideoCheck, val counts: YouTubeCounts? = null)

// An omitted counter is not a confirmed zero. Only use the selected, active broadcast.
internal fun videoSnapshot(response: JSONObject, id: String): VideoSnapshot {
    val check = videoCheck(response,id)
    if (check != VideoCheck.PUBLIC && check != VideoCheck.UNLISTED) return VideoSnapshot(check)
    val item = response.getJSONArray("items").getJSONObject(0)
    fun count(group: String, key: String) = item.optJSONObject(group)?.optString(key)
        ?.toLongOrNull()?.takeIf { it >= 0 }
    return VideoSnapshot(check, YouTubeCounts(
        count("liveStreamingDetails","concurrentViewers"), count("statistics","likeCount")))
}

internal fun videoQuery(id: String) = mapOf(
    "id" to id, "part" to "snippet,status,liveStreamingDetails,statistics",
    "fields" to "items(id,snippet/liveBroadcastContent,status/privacyStatus,liveStreamingDetails(actualStartTime,actualEndTime,concurrentViewers),statistics/likeCount)"
)

internal suspend fun checkOnce(context: Context, options: AlertOptions): VideoSnapshot {
    val id = videoId(options.youtube) ?: return VideoSnapshot(VideoCheck.NEED_LINK)
    if (options.googleKey.isBlank()) return VideoSnapshot(VideoCheck.NEED_KEY)
    val api = AudienceFeeds(context.applicationContext,options,{}, {}, { _,_ -> })
    return try {
        videoSnapshot(api.google("videos", videoQuery(id)),id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiError) {
        VideoSnapshot(if (e.code in listOf(400,401,403)) VideoCheck.API else VideoCheck.NETWORK)
    } catch (_: YouTubeStop) {
        VideoSnapshot(VideoCheck.API)
    } catch (_: Exception) {
        VideoSnapshot(VideoCheck.NETWORK)
    } finally {
        api.close()
    }
}

internal class PublicationMonitor(
    private val context: Context, private val options: AlertOptions,
    private val changed: () -> Unit
) {
    private var task: Job? = null
    var result = VideoSnapshot(checkSetup(options))
        private set
    fun start() {
        if (task != null || result.check != VideoCheck.CHECKING) return
        task = CoroutineScope(Dispatchers.Main).launch {
            // Wait for the first stable samples, and never reuse a result after reconnect.
            delay(2500L)
            while (isActive) {
                val next = checkOnce(context,options)
                ensureActive()
                result = next
                changed()
                if (next.check == VideoCheck.ENDED || next.check == VideoCheck.API) break
                delay(20_000L)
            }
        }
    }
    fun reset() {
        task?.cancel()
        task = null
        result = VideoSnapshot(checkSetup(options))
    }
}
