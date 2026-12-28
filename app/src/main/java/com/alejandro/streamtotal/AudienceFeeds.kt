package com.alejandro.streamtotal

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

@Suppress("DEPRECATION")
internal fun signingFingerprint(context: Context): String? = runCatching {
    val pm = context.packageManager
    val signatures = if (Build.VERSION.SDK_INT >= 28) {
        pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
    } else pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
    val cert = requireNotNull(signatures?.firstOrNull())
    MessageDigest.getInstance("SHA-1").digest(cert.toByteArray()).joinToString("") { "%02X".format(it) }
}.getOrNull()

internal class AudienceFeeds(
    private val context: Context,
    private val config: AlertOptions,
    private val event: (AudienceEvent) -> Unit,
    private val remove: (String) -> Unit,
    private val status: (String, String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS).connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var reconnect = 0
    private var closed = false

    companion object {
        // Socket cancellation and TLS shutdown can perform network I/O.
        private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    fun start(lookup: YouTubeLookup? = null) {
        if (closed) return
        val target = youtubeTarget(config.youtube)
        val yt = "YouTube"
        if (target != null && config.googleKey.isNotBlank()) {
            val session = YouTubeChat(target, ::google, event, remove, { status(yt, it) }, lookup ?: YouTubeLookup(target))
            poll(yt) { session.step() }
        } else if (config.googleKey.isNotEmpty() || config.youtube.isNotEmpty()) {
            status(yt, "Falta el video, el @canal o la clave API")
        }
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

    private val certificate by lazy { signingFingerprint(context) }
    internal suspend fun google(method: String, query: Map<String, String>): JSONObject {
        val url = "https://youtube.googleapis.com/youtube/v3/$method".toHttpUrl().newBuilder()
        query.forEach { (key, value) -> url.addQueryParameter(key, value) }
        if (config.googleKey.any { it.code !in 33..126 }) throw YouTubeStop("Revisa el formato de la clave API.")
        val request = Request.Builder().url(url.build()).header("X-Goog-Api-Key", config.googleKey)
            .header("X-Android-Package", context.packageName)
        certificate?.let { request.header("X-Android-Cert", it) }
        return read(request.build())
    }

    private suspend fun read(request: Request) = withContext(Dispatchers.IO) {
        val call = http.newCall(request)
        // Also cancel an in-flight video check when its caller leaves the screen.
        suspendCancellableCoroutine<JSONObject> { continuation ->
            continuation.invokeOnCancellation { cleanup.launch { runCatching { call.cancel() } } }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    continuation.resumeWith(Result.failure(e))
                }
                override fun onResponse(call: okhttp3.Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            if (!it.isSuccessful) throw apiError(it.code, it.peekBody(16_384L).string())
                            JSONObject(it.body?.string() ?: throw IOException())
                        }
                    })
                }
            })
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
                } catch (e: YouTubeStop) {
                    status(source, e.hint)
                    break
                } catch (e: Exception) {
                    ensureActive()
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
        if (closed) return
        closed = true
        val oldSocket = socket
        socket = null
        scope.cancel()
        // Each feed owns its own client. Never close the live client's sockets
        // when a preview is disposed, and never evict a TLS pool on Main.
        cleanup.launch {
            runCatching { oldSocket?.cancel() }
            runCatching { http.dispatcher.cancelAll() }
            runCatching { http.connectionPool.evictAll() }
        }
    }
}
