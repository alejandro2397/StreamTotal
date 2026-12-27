package com.alejandro.streamtotal

import com.pedro.encoder.Frame

// RootEncoder 2.8.1 BaseEncoder consumes at most one codec input buffer per Frame.
// MicrophoneManager may deliver max(AudioRecord.getMinBufferSize(), 8192) bytes.
// Keep each write within 1024 PCM16 stereo samples, including the last short tail.
// Mic, internal and mixed inputs own a fresh array per read. It is immutable after mixing.
internal const val PCM_BYTES = 4
internal const val AAC_BLOCK = 1024 * PCM_BYTES

internal inline fun sendGamingPcm(frame: Frame, send: (Frame) -> Unit) {
    val size = frame.size
    val offset = frame.offset
    if (size <= 0 || offset < 0 || offset > frame.buffer.size - size || size % PCM_BYTES != 0) return
    if (size <= AAC_BLOCK) {
        send(frame)
        return
    }
    var sent = 0
    while (sent < size) {
        val bytes = minOf(AAC_BLOCK, size - sent)
        val deltaUs = (sent / PCM_BYTES) * 1_000_000L / SAMPLE_RATE
        send(Frame(frame.buffer, offset + sent, bytes, frame.timeStamp + deltaUs))
        sent += bytes
    }
}

// Capture callback spacing only. Scheduling delays can recover, so do not
// label them as lost audio or generate synthetic silence to fill them.
internal class AudioCadence {
    private var previous: Long? = null
    private var maxBytes = 0
    private var pauses = 0
    private var longestMs = 0L
    @Synchronized fun record(bytes: Int, nowUs: Long) {
        if (bytes <= 0) return
        val last = previous
        previous = nowUs
        maxBytes = maxOf(bytes, maxBytes)
        if (last == null || nowUs <= last) return
        val expectedUs = (bytes / PCM_BYTES) * 1_000_000L / SAMPLE_RATE
        val extraUs = nowUs - last - expectedUs
        if (extraUs >= 100_000L) {
            pauses++
            longestMs = maxOf(longestMs, extraUs / 1000L)
        }
    }
    @Synchronized fun includeIn(review: BroadcastReview): BroadcastReview =
        review.copy(capturePauses = pauses, longestDelayMs = longestMs, largestRead = maxBytes)
}
