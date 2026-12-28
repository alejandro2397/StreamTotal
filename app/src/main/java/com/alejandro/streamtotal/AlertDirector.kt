package com.alejandro.streamtotal

import android.content.Context
import android.os.SystemClock
import com.pedro.library.view.GlInterface
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class AudienceStatus(
    val sources: Map<String,String> = emptyMap(),
    val supports: Int = 0,
    val paused: Boolean = false,
    val cue: Cue? = null,
    val voiceHint: String = "",
    val recent: List<AudienceEvent> = emptyList()
)

internal object Audience {
    private val current = MutableStateFlow(AudienceStatus())
    val state = current.asStateFlow()
    private var live: AlertDirector? = null
    fun begin(context: Context, options: AlertOptions, mixer: AlertMixer, gl: GlInterface): AlertDirector? {
        if (!options.enabled) return null
        live?.close()
        current.value = AudienceStatus()
        val instance = AlertDirector(context.applicationContext,options,mixer,gl) { current.value = it }
        live = instance
        return instance
    }
    fun end(instance: AlertDirector?) {
        if (live !== instance) return
        live = null
        instance?.close()
        current.value = AudienceStatus()
    }
    fun failed() {
        current.value = AudienceStatus(sources = mapOf("Alertas" to "No se pudieron iniciar. Revisa la configuración en Alertas."))
    }
    fun skip() { live?.skip() }
    fun pause() { live?.pause() }
}

internal class AlertDirector(
    context: Context, private val options: AlertOptions, private val mixer: AlertMixer,
    private val gl: GlInterface?, private val report: (AudienceStatus) -> Unit
) {
    private val app = context.applicationContext
    private val preview = gl == null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = AlertQueue(options)
    private val likes = LikeProgress()
    private var feeds: AudienceFeeds? = null
    private var layer: BannerLayer? = null
    private val monitor = Monitor()
    private var narrator: LocalNarrator? = null
    private val music = scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
        runCatching { app.resources.openRawResource(R.raw.st_alert).use { samples(it.readBytes()) } }.getOrDefault(shortArrayOf())
    }
    private val likeMusic = scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
        runCatching { app.resources.openRawResource(R.raw.st_like).use { samples(it.readBytes()) } }.getOrDefault(shortArrayOf())
    }
    private var status = AudienceStatus()
    private var active: Job? = null
    private var selected: String? = null
    private var streaming = preview
    private var closed = false

    private fun change(next: AudienceStatus) {
        if (!closed) {
            status = next
            report(next)
        }
    }

    fun connection(sending: Boolean, counts: YouTubeCounts? = null, lookup: YouTubeLookup? = null) {
        if (preview || closed) return
        if (options.thankTotals) {
            val activeLikes = counts?.likes?.takeIf { sending && !status.paused }
            likes.sample(activeLikes)?.let(::receive)
        }
        if (sending == streaming) return
        streaming = sending
        if (!sending) {
            skip()
            return
        }
        if (feeds == null) {
            feeds = AudienceFeeds(app, options, ::receive, ::retract) { name, detail ->
                change(status.copy(sources = status.sources + (name to detail)))
            }
            feeds?.start(lookup)
            if (status.sources.isEmpty()) change(status.copy(sources = mapOf("Alertas" to "Sin fuentes. Configúralas antes de transmitir.")))
        }
        pump()
    }

    fun retract(id: String) {
        queue.remove(id)
        if (selected == id) skip()
        change(status.copy(recent = status.recent.filterNot { it.id == id }))
    }

    fun receive(event: AudienceEvent) {
        if (closed || status.paused || !queue.add(event)) return
        if (event.support && !preview) change(status.copy(supports = status.supports + 1))
        pump()
    }

    private fun pump() {
        if (closed || status.paused || !streaming || active != null) return
        val event = queue.next() ?: return
        selected = event.id
        active = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (!preview) delay(if (event.support) 700L else 2000L)
                val read = when {
                    event.support -> options.readSupport
                    event.thanks != null -> true
                    else -> options.readChat && event.allowSpeech
                }
                val speech = if (read && options.volume > 0) {
                    val voice = narrator ?: LocalNarrator(app).also { narrator = it }
                    voice.render(event.words())
                } else shortArrayOf()
                val tone = when {
                    options.volume <= 0 -> shortArrayOf()
                    event.thanks != null && options.likeMusic -> likeMusic.await()
                    event.support && options.music -> music.await()
                    else -> shortArrayOf()
                }
                val sound = withContext(Dispatchers.Default) { soundtrack(tone, speech, options.volume, like = event.thanks != null) }
                val soundTime = 400L + sound.size * 1000L / SAMPLE_RATE
                val duration = if (event.support) maxOf(5400L,soundTime) else options.chatSeconds * 1000L
                val cue = Cue(event, SystemClock.elapsedRealtime(), duration)
                val visible = preview || event.support || options.showChat
                // Only allocate a GL surface for a real, visible cue, after RTMP starts.
                if (visible && !preview && layer == null) {
                    layer = gl?.let { runCatching { BannerLayer(it,options.bottom,options.corner) }.getOrNull() }
                }
                val hint = when {
                    read && options.volume > 0 && speech.isEmpty() -> "Instala una voz sin conexión en español en los ajustes de Android."
                    !preview && visible && layer == null -> "No se pudo cargar la animación."
                    else -> ""
                }
                change(status.copy(cue = if (visible || options.gameChat) cue else null, voiceHint = hint,
                    recent = (listOf(event) + status.recent).take(6)))
                if (!preview) mixer.play(sound)
                if (preview || options.headphones) runCatching { monitor.play(sound) }
                if (visible || options.gameChat) {
                    while (SystemClock.elapsedRealtime() - cue.start < cue.duration) {
                        if (visible) layer?.show(cue)
                        delay(55L)
                    }
                    layer?.hide()
                    change(status.copy(cue = null))
                }
                // A long spoken message can finish after its card has faded away.
                delay((soundTime - (SystemClock.elapsedRealtime() - cue.start)).coerceAtLeast(0L))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                change(status.copy(voiceHint = "No se pudo reproducir la alerta. Revisa la voz de Android."))
            } finally {
                layer?.hide()
                mixer.play(null)
                monitor.stop()
                change(status.copy(cue = null))
                active = null
                selected = null
                if (!closed) scope.launch { delay(350); pump() }
            }
        }
        active?.start()
    }

    fun skip() { active?.cancel() }
    fun pause() {
        change(status.copy(paused = !status.paused))
        if (status.paused) {
            likes.sample(null)
            queue.clear()
            skip()
        } else pump()
    }
    fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        feeds?.close()
        narrator?.close()
        mixer.play(null)
        monitor.stop()
        layer?.close()
        layer = null
    }
}
