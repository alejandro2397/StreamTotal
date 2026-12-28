package com.alejandro.streamtotal

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal data class BroadcastPage(val id: String, val data: JSONObject)

// One resolver per encoder session. Chat and statistics share the first
// response and the search budget. No credentials or results are persisted.
internal class YouTubeLookup(
    target: YouTubeTarget,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val gate = Mutex()
    private val handle = target.handle
    private var channel = target.channel
    private var video = target.video
    private var cached: BroadcastPage? = null
    private var freshUntil: Long? = null
    private var nextSearch: Long? = null
    private var stopped: String? = null
    var searches = 0
        private set
    val waitMs get() = ((nextSearch ?: clock()) - clock()).coerceIn(1000L, 60_000L)

    // Called on the main dispatcher when RTMP loses its signal. Keep the
    // pinned ID and search budget, but do not reuse previously displayed counts.
    fun clearSnapshot() {
        cached = null
        freshUntil = null
    }

    private fun stop(message: String): Nothing {
        stopped = message
        throw YouTubeStop(message)
    }

    suspend fun fetch(get: suspend (String, Map<String,String>) -> JSONObject): BroadcastPage? = gate.withLock {
        stopped?.let { throw YouTubeStop(it) }
        if (freshUntil?.let { clock() < it } == true) return@withLock cached
        if (video == null) {
            if (nextSearch?.let { clock() < it } == true) return@withLock null
            if (channel == null) {
                val result = get("channels", mapOf("part" to "id", "forHandle" to requireNotNull(handle)))
                channel = result.optJSONArray("items")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
                    ?: stop("No se encontró el canal. Revisa tu @usuario en Alertas.")
            }
            val result = get("search", mapOf("part" to "snippet", "channelId" to requireNotNull(channel),
                "eventType" to "live", "type" to "video", "maxResults" to "2"))
            val rows = result.optJSONArray("items")
            if ((rows?.length() ?: 0) > 1 || result.optString("nextPageToken").isNotBlank())
                stop("Hay varios directos. Usa el enlace exacto del video en Alertas.")
            video = rows?.optJSONObject(0)?.optJSONObject("id")?.optString("videoId")?.takeIf { it.isNotBlank() }
            if (video == null) {
                if (++searches >= 6) stop("No aparece un directo público. Revisa Studio o pega el enlace exacto del video.")
                nextSearch = clock() + if (searches <= 2) 20_000L else 60_000L
                return@withLock null
            }
        }
        val id = requireNotNull(video)
        val data = get("videos", videoQuery(id))
        val item = data.optJSONArray("items")?.optJSONObject(0)
        if (item != null) {
            if (item.optString("id") != id) stop("YouTube devolvió otro video. Revisa el enlace del directo.")
            if (channel != null && item.optJSONObject("snippet")?.optString("channelId") != channel)
                stop("El video no coincide con el canal.")
        }
        BroadcastPage(id, data).also {
            cached = it
            freshUntil = clock() + 10_000L
        }
    }
}
