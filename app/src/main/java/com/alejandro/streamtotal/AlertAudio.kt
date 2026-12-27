package com.alejandro.streamtotal

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.CustomAudioEffect
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import kotlinx.coroutines.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal const val SAMPLE_RATE = 44100

// PCM16 WAV from the local speech engine or the bundled original chime.
internal fun samples(bytes: ByteArray): ShortArray {
    require(bytes.size in 44..4_000_000 && String(bytes,0,4,Charsets.US_ASCII) == "RIFF")
    val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var at = 12
    var rate = 0
    var channels = 0
    while (at <= bytes.size - 8) {
        val tag = String(bytes, at, 4, Charsets.US_ASCII)
        val length = b.getInt(at + 4)
        at += 8
        require(length in 0..(bytes.size-at))
        if (tag == "fmt ") {
            require(length >= 16 && b.getShort(at).toInt() == 1 && b.getShort(at+14).toInt() == 16)
            channels = b.getShort(at+2).toInt()
            rate = b.getInt(at+4)
        } else if (tag == "data") {
            require(rate in 8000..96000 && channels in 1..2)
            val frames = length / (2 * channels)
            val size = minOf(frames.toLong() * SAMPLE_RATE / rate, SAMPLE_RATE * 16L).toInt()
            return ShortArray(size) { i ->
                val pos = i.toLong() * rate
                val index = (pos / SAMPLE_RATE).toInt()
                val fraction = (pos % SAMPLE_RATE).toFloat() / SAMPLE_RATE
                val p = at + index * channels * 2
                val a = b.getShort(p).toInt()
                val end = if (index + 1 < frames) b.getShort(p + 2 * channels).toInt() else a
                (a + (end - a) * fraction).toInt().toShort()
            }
        }
        at += length + (length and 1)
    }
    error("Audio sin muestras")
}

internal fun soundtrack(music: ShortArray, voice: ShortArray, volume: Int, like: Boolean = false): ShortArray {
    if (volume <= 0) return shortArrayOf()
    val start = if (music.isEmpty()) 0 else if (like) SAMPLE_RATE * 35 / 100 else SAMPLE_RATE * 7 / 10
    val gain = volume.coerceIn(0,100) / 100f
    return ShortArray(maxOf(music.size, start + voice.size)) { i ->
        val spoken = if (i - start in voice.indices) voice[i - start].toInt() else 0
        val tone = if (i in music.indices) music[i] * (if (voice.isNotEmpty() && i >= start) .2f else .66f) else 0f
        ((spoken + tone) * gain).toInt().coerceIn(-32768,32767).toShort()
    }
}

// Mix once into encoder input. No dependence on speaker-to-microphone pickup.
internal class AlertMixer : CustomAudioEffect() {
    val cadence = AudioCadence()
    @Volatile private var peak = 0
    @Synchronized fun takePeak(): Int {
        val value = peak
        peak = 0
        return value
    }
    @Volatile var muteOutput = false
    @Volatile var muteOriginal = false
    @Volatile private var audio: ShortArray? = null
    private var offset = 0
    @Synchronized fun play(sound: ShortArray?) {
        offset = 0
        audio = sound?.takeIf { it.isNotEmpty() }
    }
    override fun process(pcmBuffer: ByteArray): ByteArray {
        if (muteOriginal) pcmBuffer.fill(0)
        return mix(pcmBuffer, 0, pcmBuffer.size)
    }

    fun mixOutput(buffer: ByteArray, start: Int, length: Int) {
        mix(buffer, start, length)
        if (muteOutput) buffer.fill(0, start, minOf(start + length, buffer.size))
        val level = peak16(buffer, start, length)
        synchronized(this) { peak = if (muteOutput) 0 else maxOf(peak,level) }
    }

    @Synchronized fun mix(buffer: ByteArray, start: Int, length: Int): ByteArray {
        val sound = audio ?: return buffer
        var index = start
        val end = minOf(start + length, buffer.size)
        while (index + 3 < end && offset < sound.size) {
            // Ease background audio down over 12 ms and back up over 80 ms.
            // Keep both stereo channels on the same gain curve.
            val ramp = minOf(1f, offset / 529f, (sound.lastIndex - offset) / 3528f)
            val bed = 1f - .48f * ramp
            val sample = sound[offset++].toInt()
            repeat(2) {
                val input = (buffer[index].toInt() and 255) or (buffer[index+1].toInt() shl 8)
                val out = (input * bed + sample).toInt().coerceIn(-32768,32767)
                buffer[index] = out.toByte()
                buffer[index+1] = (out shr 8).toByte()
                index += 2
            }
        }
        if (offset == sound.size) audio = null
        return buffer
    }
}

internal class WithAlerts(private val source: AudioSource, private val mixer: AlertMixer) : AudioSource() {
    override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean) =
        source.init(sampleRate, isStereo, echoCanceler, noiseSuppressor)
    override fun start(getMicrophoneData: GetMicrophoneData) {
        val sink = getMicrophoneData
        source.start(object : GetMicrophoneData {
            override fun inputPCMData(frame: Frame) {
                if (frame.size <= 0) return
                val silence = source is com.pedro.encoder.input.sources.audio.SilenceAudioSource
                if (!silence) mixer.cadence.record(frame.size, System.nanoTime() / 1000L)
                val pcm = if (silence)
                    Frame(frame.buffer.copyOf(), frame.offset, frame.size, frame.timeStamp) else frame
                mixer.mixOutput(pcm.buffer, pcm.offset, pcm.size)
                sendGamingPcm(pcm) { sink.inputPCMData(it) }
            }
        })
    }
    override fun stop() = source.stop()
    override fun isRunning() = source.isRunning()
    override fun release() = source.release()
}

internal class LocalNarrator(private val context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val engine = TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) }
    private var configured = false

    init {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) { pending[utteranceId]?.complete(true) }
            @Deprecated("Android legacy callback")
            override fun onError(utteranceId: String) { pending[utteranceId]?.complete(false) }
            override fun onError(utteranceId: String, errorCode: Int) { pending[utteranceId]?.complete(false) }
        })
    }

    suspend fun render(text: String): ShortArray {
        if (withTimeoutOrNull(4500L) { ready.await() } != true) return shortArrayOf()
        if (!configured) {
            val voice = engine.voices.orEmpty().filter { it.locale.language == "es" && !it.isNetworkConnectionRequired }
                .maxByOrNull { when(it.locale.country) { "SV" -> 3; "MX" -> 2; "US" -> 1; else -> 0 } }
                ?: return shortArrayOf()
            if (engine.setVoice(voice) != TextToSpeech.SUCCESS) return shortArrayOf()
            configured = true
        }
        val file = File.createTempFile("alert-", ".wav", context.cacheDir)
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Boolean>()
        pending[id] = done
        try {
            if (engine.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) return shortArrayOf()
            if (withTimeoutOrNull(6500L) { done.await() } != true) return shortArrayOf()
            return withContext(Dispatchers.IO) {
                if (file.length() in 44L..4_000_000L) samples(file.readBytes()) else shortArrayOf()
            }
        } finally {
            pending.remove(id)
            if (!done.isCompleted) runCatching { engine.stop() }
            file.delete()
        }
    }
    fun close() {
        runCatching { engine.stop() }
        runCatching { engine.shutdown() }
    }
}

internal class Monitor {
    private var track: AudioTrack? = null
    fun play(sound: ShortArray) {
        stop()
        if (sound.isEmpty()) return
        val player = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(sound.size * 2).build()
        track = player
        if (player.write(sound, 0, sound.size) > 0) player.play()
    }
    fun stop() {
        val old = track ?: return
        track = null
        runCatching { old.stop() }
        runCatching { old.release() }
    }
}
