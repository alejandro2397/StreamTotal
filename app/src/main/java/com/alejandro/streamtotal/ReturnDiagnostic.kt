package com.alejandro.streamtotal

import android.content.Context
import android.os.SystemClock

// Keep a single local code only during the return from Alerts. Do not log
// exception messages, URLs, credentials, chat contents or full stack traces.
internal object ReturnDiagnostic {
    private const val KEY = "return_code"
    @Volatile private var until = 0L
    private var installed = false

    fun begin() { until = SystemClock.elapsedRealtime() + 3000L }
    fun finish() { until = 0L }

    fun code(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.take(8).toList()
        val source = chain.asReversed().flatMap { it.stackTrace.asList() }
            .firstOrNull { it.className.startsWith("com.alejandro.streamtotal.") }
        val kind = chain.last().javaClass.simpleName.filter { it.isLetterOrDigit() }.take(36)
        val file = source?.fileName?.substringBefore('.')?.filter { it.isLetterOrDigit() }?.take(24) ?: "Android"
        return "G54-$kind-$file-${source?.lineNumber ?: 0}"
    }

    @Synchronized fun install(app: Context) {
        if (installed) return
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (until > SystemClock.elapsedRealtime()) runCatching {
                    app.getSharedPreferences("gaming_health", Context.MODE_PRIVATE)
                        .edit().putString(KEY, code(error)).commit()
                }
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
        installed = true
    }

    fun consume(context: Context): String? {
        val prefs = context.getSharedPreferences("gaming_health", Context.MODE_PRIVATE)
        val code = prefs.getString(KEY, null) ?: return null
        prefs.edit().remove(KEY).apply()
        return code
    }
}
