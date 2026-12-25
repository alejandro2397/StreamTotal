package com.alejandro.streamtotal

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

internal class AudienceFeeds(
    private val config: AlertOptions,
    private val event: (AudienceEvent) -> Unit,
    private val remove: (String) -> Unit,
    private val status: (String, String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var reconnect = 0

    fun start() {
        val video = videoId(config.youtube)
        val yt = "YouTube"
        if (video != null && config.googleKey.isNotBlank()) {
            var chat: String? = null
            var cursor: String? = null
            poll(yt) {
                if (chat == null) {
                    val response = google("videos", mapOf("part" to "liveStreamingDetails", "id" to video))
                    chat = response.optJSONArray("items")?.optJSONObject(0)
                        ?.optJSONObject("liveStreamingDetails")?.optString("activeLiveChatId")?.takeIf { it.isNotBlank() }
                }
                if (chat == null) {
                    status(yt, "Esperando chat público. Revisa el enlace.")
                    return@poll 30_000L
                }
                val args = mutableMapOf("liveChatId" to chat.orEmpty(), "part" to "id,snippet,authorDetails",
                    "maxResults" to "200", "hl" to "es")
                cursor?.let { args["pageToken"] = it }
                val page = google("liveChat/messages", args)
                val items = page.optJSONArray("items") ?: JSONArray()
                // The first response is history. Never read it as new contributions.
                if (cursor != null) for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val deleted = item.optJSONObject("snippet")?.optJSONObject("messageDeletedDetails")
                        ?.optString("deletedMessageId").orEmpty()
                    if (deleted.isNotBlank()) remove("yt:$deleted") else youtubeEvent(item)?.let(event)
                }
                cursor = page.optString("nextPageToken").takeIf { it.isNotEmpty() }
                status(yt, "Chat conectado")
                maxOf(7_000L, page.optLong("pollingIntervalMillis", 7_000L))
            }
        } else if (config.googleKey.isNotEmpty() || config.youtube.isNotEmpty()) status(yt, "Falta el video o la clave API")
        if (config.pageToken.isNotEmpty() && config.facebook.matches(Regex("[0-9]{4,32}"))) {
            val seen = linkedSetOf<String>()
            var first = true
            poll("Facebook") {
                val url = "https://graph.facebook.com/v27.0/${config.facebook}/comments".toHttpUrl().newBuilder()
                    .addQueryParameter("fields", "id,from,message").addQueryParameter("limit","100")
                    .addQueryParameter("order","reverse_chronological").addQueryParameter("filter","stream").build()
                val rows = read(Request.Builder().url(url).header("Authorization","Bearer ${config.pageToken}").build())
                    .getJSONArray("data")
                for (i in rows.length() - 1 downTo 0) {
                    val item = facebookEvent(rows.optJSONObject(i) ?: continue) ?: continue
                    if (seen.add(item.id) && !first) event(item)
                    if (seen.size > 600) seen.remove(seen.first())
                }
                first = false
                status("Facebook", "Comentarios conectados")
                10_000L
            }
        } else if (config.pageToken.isNotEmpty() || config.facebook.isNotEmpty()) status("Facebook","Revisa ID y token de página")
        if (config.elements.isNotBlank()) connectTips()
    }

    private suspend fun google(method: String, query: Map<String, String>): JSONObject {
        val url = "https://youtube.googleapis.com/youtube/v3/$method".toHttpUrl().newBuilder()
        query.forEach { (key, value) -> url.addQueryParameter(key, value) }
        return read(Request.Builder().url(url.build()).header("X-Goog-Api-Key", config.googleKey).build())
    }

    private class ApiError(val code: Int) : IOException()
    private suspend fun read(request: Request) = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ApiError(response.code)
            JSONObject(response.body?.string() ?: throw IOException())
        }
    }

    private fun poll(source: String, query: suspend () -> Long) {
        status(source,"Conectando…")
        scope.launch {
            var wait = 10_000L
            while (isActive) {
                try {
                    val interval = query()
                    wait = 10_000L
                    delay(interval)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is ApiError && e.code in listOf(400,401,403,404,410)) {
                        status(source, "Error ${e.code}. Revisa el directo, los permisos y la cuota.")
                        break
                    }
                    status(source, "Sin conexión. Reintentando…")
                    delay(wait)
                    wait = minOf(120_000L, wait * 2)
                }
            }
        }
    }

    private fun connectTips() {
        val source = "StreamElements"
        status(source, "Conectando…")
        val request = Request.Builder().url("wss://astro.streamelements.com/").build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.length > 65536) return
                val row = runCatching { JSONObject(text) }.getOrNull() ?: return
                scope.launch {
                    if (socket !== webSocket) return@launch
                    when (row.optString("type")) {
                        "welcome" -> {
                            val data = JSONObject().put("topic","channel.tips")
                                .put("token_type","jwt").put("token",config.elements)
                            webSocket.send(JSONObject().put("type","subscribe").put("nonce","tips")
                                .put("data", data).toString())
                        }
                        "response" -> if (row.has("error") && !row.isNull("error")) {
                            status(source, "Revisa el JWT y el permiso tips:read")
                            socket = null
                            webSocket.close(1000, null)
                        } else if (row.optString("nonce") == "tips") {
                            reconnect = 0
                            status(source, "Aportes conectados")
                        }
                        "message" -> elementsEvent(row)?.let(event)
                    }
                }
            }
            private fun retry(ws: WebSocket) {
                scope.launch {
                    if (socket !== ws) return@launch
                    socket = null
                    status(source, "Reconectando…")
                    delay(2000L shl minOf(reconnect++, 5))
                    connectTips()
                }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                retry(webSocket)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = retry(webSocket)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = retry(webSocket)
        })
    }

    fun close() {
        scope.cancel()
        socket?.cancel()
        socket = null
        http.dispatcher.cancelAll()
        http.connectionPool.evictAll()
    }
}
