package com.alejandro.streamtotal

import android.app.Service
import android.content.Intent
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class FloatingControlService : Service() {
    private var windowManager: WindowManager? = null
    private var root: LinearLayout? = null
    private var bubble: TextView? = null
    private var panel: LinearLayout? = null
    private var statusText: TextView? = null
    private var bitrateText: TextView? = null
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false

    private val scope = MainScope()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this) || !ScreenStreamService.state.value.running) {
            stopSelf()
            return
        }
        showOverlay()
        scope.launch {
            ScreenStreamService.state.collect { state ->
                if (!state.running) {
                    stopSelf()
                } else {
                    statusText?.text = state.status
                    bitrateText?.text = state.rateText
                    bubble?.text = if (state.live) "🔴" else "⏳"
                }
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun showOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        statusText = TextView(this).apply {
            text = "⏳ INICIANDO"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        bitrateText = TextView(this).apply {
            text = "Conectando…"
            setTextColor(Color.LTGRAY)
            textSize = 11f
        }

        val gameButton = Button(this).apply {
            text = "🎮  IR AL JUEGO"
            textSize = 11f
            setTextColor(Color.WHITE)
            setOnClickListener {
                    launchFreeFire()
                }
        }

        val stopButton = Button(this).apply {
            text = "DETENER"
            textSize = 11f
            setTextColor(Color.WHITE)
            setOnClickListener {
                try {
                    val stopIntent = Intent(this@FloatingControlService, ScreenStreamService::class.java).apply {
                        action = ScreenStreamService.ACTION_STOP
                    }
                    startService(stopIntent)
                    stopSelf()
                } catch (_: Exception) {}
            }
        }

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(6))
            setBackgroundColor(Color.argb(235, 28, 23, 38))
            addView(statusText, LinearLayout.LayoutParams(-2, -2))
            addView(bitrateText, LinearLayout.LayoutParams(-2, -2))
            if (alertOptions(securePreferences(applicationContext)).enabled) {
                val pauseAlerts = Button(this@FloatingControlService).apply {
                    textSize = 10f
                    setOnClickListener { Audience.pause() }
                }
                scope.launch {
                    Audience.state.collect { state ->
                        pauseAlerts.text = if (state.paused) "REANUDAR AVISOS" else "PAUSAR AVISOS"
                    }
                }
                addView(pauseAlerts, LinearLayout.LayoutParams(-1, dp(44)))
                addView(Button(this@FloatingControlService).apply {
                    text = "SALTAR MENSAJE"
                    textSize = 10f
                    setOnClickListener { Audience.skip() }
                }, LinearLayout.LayoutParams(-1,dp(44)))
            }
            addView(gameButton, LinearLayout.LayoutParams(-1, dp(42)))
            addView(stopButton, LinearLayout.LayoutParams(dp(120), dp(40)))
            visibility = android.view.View.GONE
        }

        bubble = TextView(this).apply {
            text = "⏳"
            gravity = Gravity.CENTER
            textSize = 22f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(190, 35, 58))
                setStroke(dp(2), Color.argb(220, 255, 255, 255))
            }
            elevation = dp(8).toFloat()
        }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setBackgroundColor(Color.TRANSPARENT)
            addView(panel, LinearLayout.LayoutParams(dp(176), -2))
            addView(bubble, LinearLayout.LayoutParams(dp(58), dp(58)))
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(6)
            y = dp(140)
        }

        bubble?.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > dp(4) || kotlin.math.abs(dy) > dp(4)) moved = true
                    params.x = startX - dx
                    params.y = startY + dy
                    try { windowManager?.updateViewLayout(root, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) panel?.visibility =
                        if (panel?.visibility == android.view.View.VISIBLE) android.view.View.GONE else android.view.View.VISIBLE
                    true
                }
                else -> true
            }
        }

        try {
            windowManager?.addView(root, params)
        } catch (e: Exception) {
            android.util.Log.e("StreamTotalOverlay", "No se pudo mostrar la burbuja", e)
            stopSelf()
        }
    }

    private fun launchFreeFire() {
        // Prefer the regular Free Fire package. Do not hard-code an Activity:
        // Garena can change the launcher Activity between game releases.
        val packagesToTry = listOf("com.dts.freefireth", "com.dts.freefiremax")
        for (packageName in packagesToTry) {
            try {
                val launch = packageManager.getLaunchIntentForPackage(packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                    return
                }
            } catch (e: Exception) {
                android.util.Log.w("StreamTotalOverlay", "Could not launch $packageName", e)
            }
        }
        statusText?.text = "⚠️ Free Fire no está instalado o Android bloqueó su apertura"
    }

    override fun onDestroy() {
        scope.cancel()
        try { root?.let { windowManager?.removeView(it) } } catch (_: Exception) {}
        root = null
        panel = null
        bubble = null
        windowManager = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
