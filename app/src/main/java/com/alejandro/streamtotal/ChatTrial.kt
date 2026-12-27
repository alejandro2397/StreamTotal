package com.alejandro.streamtotal

// Owned by the Alerts screen. Both composition disposal and the 90 s timer
// may stop the same trial. Invalidate it before any teardown callbacks run.
internal class ChatTrial {
    private var cleanup: (() -> Unit)? = null

    fun attach(stopFeed: () -> Unit, stopPlayer: () -> Unit): () -> Unit {
        stop()
        val release = {
            runCatching { stopFeed() }
            runCatching { stopPlayer() }
            Unit
        }
        cleanup = release
        return { if (cleanup === release) stop() }
    }

    fun stop() {
        val release = cleanup ?: return
        cleanup = null
        release()
    }
}

internal fun gamingAlerts(saved: AlertOptions, safeStart: Boolean): AlertOptions =
    if (safeStart) AlertOptions() else saved
