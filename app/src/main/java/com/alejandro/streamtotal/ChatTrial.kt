package com.alejandro.streamtotal

// Owned by the Alerts screen. Both composition disposal and the 90 s timer
// may stop the same trial. Invalidate it before any teardown callbacks run.
internal class ChatTrial {
    private var cleanup: (() -> Unit)? = null
    var disposed = false
        private set

    // Called before switching tabs as well as on Activity disposal.
    fun dispose() {
        disposed = true
        stop()
    }

    fun attach(stopFeed: () -> Unit, stopPlayer: () -> Unit): () -> Unit {
        stop()
        val release = {
            runCatching { stopFeed() }
            runCatching { stopPlayer() }
            Unit
        }
        if (disposed) {
            release()
            return {}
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
