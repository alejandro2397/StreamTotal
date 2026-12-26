package com.alejandro.streamtotal

import java.io.IOException
import java.net.URI
import java.util.Locale
import org.json.JSONObject

internal data class YouTubeTarget(val video: String? = null, val handle: String? = null, val channel: String? = null)

internal fun youtubeTarget(input: String): YouTubeTarget? {
    val raw = input.trim()
    videoId(raw)?.let { return YouTubeTarget(video = it) }
    val channelId = Regex("UC[A-Za-z0-9_-]{22}")
    if (channelId.matches(raw)) return YouTubeTarget(channel = raw)
    val handle = if (raw.startsWith("@")) raw else {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (uri.scheme !in listOf("http","https") || (host != "youtube.com" && !host.endsWith(".youtube.com"))) return null
        val path = uri.path.orEmpty().trim('/').removeSuffix("/live")
        if (path.startsWith("channel/") && channelId.matches(path.drop(8))) return YouTubeTarget(channel = path.drop(8))
        path
    }
    return if (Regex("""@[\p{L}\p{M}\p{N}._·-]{1,60}""").matches(handle)) YouTubeTarget(handle = handle) else null
}

internal class ApiError(val code: Int, val reason: String = "") : IOException()
internal fun apiError(code: Int, body: String): ApiError {
    val error = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
    fun reason(key: String) = error?.optJSONArray(key)?.optJSONObject(0)?.optString("reason").orEmpty()
    return ApiError(code, reason("details").ifBlank { reason("errors") }.ifBlank { error?.optString("status").orEmpty() })
}

internal class YouTubeStop(val hint: String) : IOException()

// Each instance follows just one broadcast. Never switch to a different stream mid-session.
internal class YouTubeChat(
    private val target: YouTubeTarget,
    private val get: suspend (String, Map<String,String>) -> JSONObject,
    private val receive: (AudienceEvent) -> Unit,
    private val remove: (String) -> Unit,
    private val report: (String) -> Unit
) {
    private var channel = target.channel
    private var video = target.video
    private var chat: String? = null
    private var cursor: String? = null
    private var searches = 0
    private var resets = 0
    private var received = 0
    private var backoff = 15_000L

    suspend fun step(): Long {
        try {
            val interval = advance()
            backoff = 15_000L
            return interval
        } catch (error: ApiError) {
            val reason = error.reason.lowercase(Locale.ROOT).replace("_","")
            when (reason) {
                "livechatended" -> throw YouTubeStop("El chat terminó.")
                "livechatdisabled" -> throw YouTubeStop("Chat desactivado. Revisa YouTube Studio.")
                "livechatnotfound" -> throw YouTubeStop("Chat no disponible. Comprueba el video.")
                "invalidpagetoken", "pagetokeninvalid" -> if (cursor != null && resets++ < 2) {
                    cursor = null
                    report("Recuperando el chat sin repetir mensajes…")
                    return 10_000L
                }
                "apikeyinvalid","keyinvalid","apikeyexpired" -> throw YouTubeStop("Clave API inválida. Revisa Google Cloud.")
                "accessnotconfigured","servicedisabled" -> throw YouTubeStop("Activa YouTube Data API v3 en Google Cloud.")
                "apikeyserviceblocked","apikeyandroidappblocked","apikeyhttprefererblocked","iprefererblocked" ->
                    throw YouTubeStop("Revisa las restricciones de la clave para Android y YouTube Data API v3.")
                "quotaexceeded","dailylimitexceeded" -> throw YouTubeStop("Cuota de YouTube agotada. Revisa Google Cloud.")
            }
            if (error.code == 429 || reason in listOf("ratelimitexceeded","userratelimitexceeded","resourceexhausted")) {
                val wait = backoff
                backoff = minOf(120_000L, wait * 2)
                report("Límite temporal. Reintento en ${wait / 1000} s.")
                return wait
            }
            if (error.code == 403 || error.code == 401) throw YouTubeStop("Acceso denegado. Verifica la clave y que el chat sea público.")
            if (error.code == 400 || error.code == 404) throw YouTubeStop("Revisa el enlace del directo y la clave API.")
            throw error
        }
    }

    private suspend fun advance(): Long {
        if (video == null) {
            if (channel == null) {
                val result = get("channels", mapOf("part" to "id", "forHandle" to requireNotNull(target.handle)))
                channel = result.optJSONArray("items")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
                    ?: throw YouTubeStop("No se encontró el canal. Revisa el @usuario.")
            }
            val result = get("search", mapOf("part" to "snippet", "channelId" to requireNotNull(channel),
                "eventType" to "live", "type" to "video", "maxResults" to "2"))
            val rows = result.optJSONArray("items")
            if ((rows?.length() ?: 0) > 1) throw YouTubeStop("Hay varios directos. Pega el enlace del que vas a usar.")
            video = rows?.optJSONObject(0)?.optJSONObject("id")?.optString("videoId")?.takeIf { it.isNotBlank() }
            if (video == null) {
                searches++
                if (searches >= 6) throw YouTubeStop("Sin directo público tras 6 búsquedas. Usa el enlace del video en Alertas.")
                report("Canal encontrado. Esperando un directo público ($searches/6).")
                return if (searches <= 2) 20_000L else 60_000L
            }
        }
        if (chat == null) {
            val result = get("videos", mapOf("part" to "liveStreamingDetails,snippet", "id" to requireNotNull(video)))
            val row = result.optJSONArray("items")?.optJSONObject(0)
                ?: throw YouTubeStop("Video no visible. Revisa el enlace y la privacidad.")
            if (channel != null && row.optJSONObject("snippet")?.optString("channelId") != channel)
                throw YouTubeStop("El video no coincide con el canal.")
            val details = row.optJSONObject("liveStreamingDetails")
                ?: throw YouTubeStop("Este video no figura como directo.")
            if (!details.isNull("actualEndTime")) throw YouTubeStop("El directo terminó. Actualiza el enlace.")
            chat = details.optString("activeLiveChatId").takeIf { it.isNotBlank() }
            if (chat == null) {
                report("Video encontrado. Esperando chat público. Verifica que esté habilitado.")
                return 30_000L
            }
        }
        val args = mutableMapOf("liveChatId" to requireNotNull(chat), "part" to "id,snippet,authorDetails",
            "maxResults" to "200", "hl" to "es")
        cursor?.let { args["pageToken"] = it }
        val page = get("liveChat/messages", args)
        if (!page.isNull("offlineAt")) throw YouTubeStop("El directo se desconectó o terminó.")
        val next = page.optString("nextPageToken").takeIf { it.isNotBlank() }
            ?: throw YouTubeStop("Falta la continuación del chat. Vuelve a conectar.")
        val items = page.optJSONArray("items")
        // First page after connecting or resetting is history, not a batch of new tips.
        if (cursor != null && items != null) {
            val batch = linkedMapOf<String,AudienceEvent>()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val snippet = item.optJSONObject("snippet") ?: continue
                val deleted = when (snippet.optString("type")) {
                    "tombstone" -> item.optString("id")
                    "messageDeletedEvent" -> snippet.optJSONObject("messageDeletedDetails")?.optString("deletedMessageId")
                    "messageRetractedEvent" -> snippet.optJSONObject("messageRetractedDetails")?.optString("retractedMessageId")
                    else -> null
                }
                if (!deleted.isNullOrBlank()) {
                    batch.remove("yt:$deleted")
                    remove("yt:$deleted")
                } else youtubeEvent(item)?.let { batch[it.id] = it }
            }
            batch.values.forEach { receive(it) }
            received += batch.size
        }
        cursor = next
        report("Chat conectado · $video · $received eventos nuevos")
        return maxOf(7_000L, page.optLong("pollingIntervalMillis", 7_000L))
    }
}
