package com.alejandro.streamtotal

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.pedro.common.ConnectChecker
import com.pedro.library.util.streamclient.StreamBaseClient

// All mutable connection state is confined to the main thread. Each destination has
// its own timeout and retry budget. Only the encoder and the rate limit are shared.
internal class RtmpOutputs {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var links = emptyList<Link>()
    private var previous = GamingState()
    private var monitor: PublicationMonitor? = null
    val lookup get() = monitor?.lookup
    private var retries = 0
    private var droppedFrames = 0L
    private var lostAudio = 0L
    private var pressureSamples = 0
    private var backpressure = false
    private lateinit var rate: UploadRate
    private lateinit var applyRate: (Int) -> Unit
    private lateinit var retire: (Int) -> Unit
    private lateinit var update: (GamingState) -> Unit
    private lateinit var keyframe: () -> Unit

    fun checker(index: Int): ConnectChecker = object : ConnectChecker {
        private fun event(action: Link.() -> Unit) {
            val link = links.getOrNull(index) ?: return
            main.post {
                if (links.getOrNull(index) === link && !link.state.ended) link.action()
            }
        }
        override fun onConnectionStarted(url: String) = event { started() }
        override fun onConnectionSuccess() = event { success() }
        override fun onNewBitrate(bitrate: Long) = event { traffic(bitrate) }
        override fun onConnectionFailed(reason: String) = event { failed(classifyFailure(reason)) }
        override fun onDisconnect() = event { failed(RtmpFailure.NETWORK) }
        override fun onAuthError() = event { failed(RtmpFailure.REJECTED) }
        override fun onAuthSuccess() = Unit
    }

    fun begin(
        context: Context, options: AlertOptions,
        urls: List<String>, limit: Int, reconnect: Boolean, videoOnly: Boolean,
        client: (Int) -> StreamBaseClient, setRate: (Int) -> Unit,
        requestFrame: () -> Unit, stopOne: (Int) -> Unit, report: (GamingState) -> Unit
    ) {
        require(urls.size in 1..2)
        clear()
        rate = UploadRate(limit, urls.size == 2)
        applyRate = setRate
        keyframe = requestFrame
        retire = stopOne
        update = report
        previous = GamingState()
        links = urls.mapIndexed { index, url ->
            val socket = client(index)
            socket.setSocketTimeout(12_000L)
            socket.setReTries(if (reconnect) 6 else 0)
            socket.setLogs(false)
            socket.setOnlyVideo(videoOnly)
            Link(index, destinationLabel(url, index), socket, reconnect)
        }
        retries = 0
        droppedFrames = 0L
        lostAudio = 0L
        pressureSamples = 0
        backpressure = false
        if (links.count { it.label == "YouTube" } == 1) {
            monitor = PublicationMonitor(context.applicationContext, options) { render() }
        }
        links.forEach { it.watch() }
        render()
        main.postDelayed(checkRate, 1_000L)
    }

    fun clear() {
        monitor?.reset()
        monitor = null
        main.removeCallbacks(checkRate)
        links.forEach { it.cancel() }
        links = emptyList()
    }

    private fun render() {
        previous = combineOutputs(links.map { it.state }, previous, SystemClock.elapsedRealtime())
        if (previous.youtubeSending) monitor?.start() else monitor?.reset()
        val snapshot = monitor?.result?.takeIf { previous.youtubeSending }
        val check = snapshot?.check
        val extra = if (check == null) "" else " · " + check.label
        previous = previous.copy(status = previous.status + extra, publication = check, counts = snapshot?.counts, publicationHint = snapshot?.detail, retries = retries,
            audioDrops = lostAudio, pressureSamples = pressureSamples, droppedFrames = droppedFrames, backpressure = backpressure && previous.sending)
        update(previous)
    }

    private val checkRate = object : Runnable {
        override fun run() {
            val active = links.filterNot { it.state.ended }
            if (active.isEmpty()) return
            val now = SystemClock.elapsedRealtime()
            val stale = active.map { it.expire(now) }.any { it }
            val congested = active.map { it.backlog() }.any { it }
            if (congested) pressureSamples++
            val changed = stale || congested || backpressure != congested || droppedFrames != previous.droppedFrames || lostAudio != previous.audioDrops
            backpressure = congested
            if (changed) render()
            val before = rate.target
            val next = rate.sample(congested, active.all { it.state.rate > 0L })
            if (before != next) runCatching { applyRate(next) }
            main.postDelayed(this, 1_000L)
        }
    }

    private inner class Link(
        val index: Int, val label: String, val client: StreamBaseClient, val reconnect: Boolean
    ) {
        var state = OutputState(label)
        private var connected = false
        private var pending = false
        private var failures = 0
        private var healthySince = 0L
        private var dropped = 0L
        private var droppedAudio = 0L
        private var pressure = UploadPressure()
        private var lastSample = 0L
        private val timeout = Runnable {
            if (links.getOrNull(index) === this && !state.ended) {
                pending = false
                failed(RtmpFailure.NETWORK)
            }
        }

        fun cancel() = main.removeCallbacks(timeout)
        fun watch(delay: Long = 0L) {
            cancel()
            main.postDelayed(timeout, 20_000L + delay)
        }

        fun started() {
            pending = false
            connected = false
            watch()
        }

        fun success() {
            if (pending) return
            connected = true
            pressure = UploadPressure()
            dropped = 0L
            droppedAudio = 0L
            state = OutputState(label, "esperando datos")
            runCatching { keyframe() }
            watch()
            render()
        }

        fun traffic(value: Long) {
            if (!connected || pending) return
            val now = SystemClock.elapsedRealtime()
            lastSample = now
            if (value > 0L) {
                if (healthySince == 0L) healthySince = now
                if (failures > 0 && now - healthySince >= 30_000L) {
                    failures = 0
                    client.setReTries(6)
                }
                watch()
                state = OutputState(label, "enviando", value)
            } else {
                healthySince = 0L
                state = OutputState(label, "sin datos")
            }
            render()
        }

        fun expire(now: Long): Boolean {
            val next = state.expireRate(now - lastSample)
            if (next == state) return false
            state = next
            healthySince = 0L
            return true
        }

        fun backlog(): Boolean {
            if (!connected || pending) return false
            return runCatching {
                val current = client.getDroppedVideoFrames()
                val audio = client.getDroppedAudioFrames()
                val lost = current > dropped || audio > droppedAudio
                if (current > dropped) droppedFrames += current - dropped
                if (audio > droppedAudio) lostAudio += audio - droppedAudio
                dropped = current
                droppedAudio = audio
                pressure.sample(client.getQueueBytesOut(),rate.target,lost,client.hasCongestion(10f))
            }.getOrDefault(false)
        }

        fun failed(problem: RtmpFailure) {
            if (pending && problem.retryable) return
            connected = false
            healthySince = 0L
            cancel()
            val delay = if (reconnect && problem.retryable) retryDelayMs(failures) else null
            if (delay != null && runCatching { client.reTry(delay, "Network interruption", null) }.getOrDefault(false)) {
                pending = true
                failures++
                retries++
                state = OutputState(label, "reintento $failures/6")
                watch(delay)
            } else {
                state = OutputState(label, when (problem) {
                    RtmpFailure.REJECTED -> "revisa la clave"
                    RtmpFailure.TLS -> "error TLS"
                    RtmpFailure.DESTINATION -> "servidor inválido"
                    RtmpFailure.NETWORK -> "sin conexión"
                }, ended = true)
                if (links.any { !it.state.ended }) retire(index)
            }
            render()
        }
    }
}
