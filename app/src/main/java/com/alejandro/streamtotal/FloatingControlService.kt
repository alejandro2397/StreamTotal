package com.alejandro.streamtotal

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.*
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlin.math.abs
import kotlin.math.roundToInt

class FloatingControlService : Service() {
    private val scope = MainScope() + CoroutineExceptionHandler { _, _ -> stopSelf() }
    private val wm by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }
    private val prefs by lazy { getSharedPreferences("floating_controls",MODE_PRIVATE) }
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var root: FrameLayout
    private lateinit var bubble: LiveBubble
    private lateinit var audienceCount: TextView
    private val showViewers get() = options.checkVideo &&
        ScreenStreamService.state.value.outputs.any { it.label == "YouTube" }
    private lateinit var panel: FloatingPanel
    private lateinit var options: AlertOptions
    private var dock = DockPosition()
    private var open = false
    private var dragging = false
    private var attached = false
    private var chat: View? = null
    private var lastCue: Cue? = null
    private var screenW = 0
    private var screenH = 0
    private var timeout: Job? = null
    private val positionKey get() = if (screenW > screenH) "wide" else "tall"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY
    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    private fun window(flags: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or flags,
        PixelFormat.TRANSLUCENT
    )

    override fun onCreate() {
        super.onCreate()
        try {
            installControls()
        } catch (_: RuntimeException) {
            // The foreground notification still offers Stop without the overlay.
            stopSelf()
        }
    }

    private fun installControls() {
        if (!Settings.canDrawOverlays(this) || !ScreenStreamService.state.value.running) {
            stopSelf()
            return
        }
        options = alertOptions(securePreferences(applicationContext))
        params = window(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        params.gravity = Gravity.TOP or Gravity.LEFT
        panel = FloatingPanel(this, options.enabled, options.checkVideo, ::action)
        bubble = LiveBubble(this)
        root = object : FrameLayout(this) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    if (open) expand(false)
                    return false
                }
                if (open && ev.actionMasked == MotionEvent.ACTION_DOWN) restartTimeout()
                return super.dispatchTouchEvent(ev)
            }
        }
        root.addView(bubble,FrameLayout.LayoutParams(px(48),px(48)))
        audienceCount = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(mint)
            textSize = 12f
            maxLines = 1
            includeFontPadding = false
            background = pill(0xff191134.toInt(), 10, 0xff514377.toInt())
            if (Build.VERSION.SDK_INT >= 26)
                setAutoSizeTextTypeUniformWithConfiguration(8,12,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            setOnClickListener { expand(true) }
        }
        root.addView(audienceCount,FrameLayout.LayoutParams(px(48),px(21),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        root.addView(android.widget.ScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(panel,FrameLayout.LayoutParams(-1,-2))
        })
        installDrag()
        measureScreen()
        expand(false)
        try {
            wm.addView(root,params)
            attached = true
        } catch (_: RuntimeException) {
            stopSelf()
            return
        }
        scope.launch {
            combine(ScreenStreamService.state, ScreenStreamService.muted, Audience.state) { s, mute, audience ->
                Triple(s,mute,audience)
            }.collect { (state,_,audience) ->
                if (!state.running) stopSelf() else {
                    refresh()
                    val cue = audience.cue?.takeIf { options.gameChat && options.enabled }
                    if (cue !== lastCue) {
                        lastCue = cue
                        showComment(cue)
                    }
                }
            }
        }
        scope.launch {
            while (isActive) {
                delay(1000L)
                if (open) refresh()
            }
        }
    }

    private fun refresh() {
        val s = ScreenStreamService.state.value
        val muted = ScreenStreamService.muted.value
        bubble.signal(s.sending, muted == true, s.confirmed)
        val show = !open && showViewers
        audienceCount.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            val value = s.counts?.viewers
            val label = viewerBadge(s)
            if (audienceCount.text != label) {
                audienceCount.text = label
                audienceCount.contentDescription = value?.let { "$it espectadores en YouTube" }
                    ?: (s.publicationHint ?: "Esperando espectadores de YouTube")
            }
        }
        if (!open) {
            val height = minOf(screenH,px(if (show) 71 else 48))
            if (attached && params.height != height) {
                params.height = height
                snap()
            }
            return
        }
        val elapsed = if (s.sending) (SystemClock.elapsedRealtime() - s.startedAt).coerceAtLeast(0L) / 1000L else 0L
        panel.render(s, elapsed, muted, Audience.state.value.paused)
    }

    private fun measureScreen() {
        val metrics = resources.displayMetrics
        screenW = metrics.widthPixels
        screenH = metrics.heightPixels
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = wm.currentWindowMetrics
            val bars = bounds.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            screenW = bounds.bounds.width() - bars.left - bars.right
            screenH = bounds.bounds.height() - bars.top - bars.bottom
        }
        screenW = screenW.coerceAtLeast(px(48))
        screenH = screenH.coerceAtLeast(px(48))
        dock = DockPosition(prefs.getBoolean(positionKey+"Right",true), prefs.getFloat(positionKey+"Y",.38f))
    }

    private fun update() {
        if (attached) runCatching { wm.updateViewLayout(root,params) }.onFailure { stopSelf() }
    }

    private fun snap() {
        val (x,y) = dock.place(screenW,screenH,params.width,params.height,px(6))
        params.x = x
        params.y = y
        update()
    }

    private fun restartTimeout() {
        timeout?.cancel()
        if (open) timeout = scope.launch { delay(12_000L); expand(false) }
    }

    private fun expand(value: Boolean) {
        open = value
        panel.ask(false)
        bubble.visibility = if (value) View.GONE else View.VISIBLE
        val scroll = panel.parent as android.widget.ScrollView
        scroll.visibility = if (value) View.VISIBLE else View.GONE
        if (value) scroll.scrollTo(0,0)
        refresh()
        params.width = if (value) minOf(screenW,px(242)) else px(48)
        panel.measure(View.MeasureSpec.makeMeasureSpec(params.width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        params.height = if (value) minOf(screenH,panel.measuredHeight) else minOf(screenH,px(if (showViewers) 71 else 48))
        snap()
        restartTimeout()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installDrag() {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        bubble.setOnClickListener { expand(true) }
        bubble.setOnTouchListener { view, e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    startX = params.x
                    startY = params.y
                    downX = e.rawX
                    downY = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX-downX).roundToInt()
                    val dy = (e.rawY-downY).roundToInt()
                    if (abs(dx)>slop || abs(dy)>slop) dragging = true
                    if (dragging) {
                        params.x = (startX + dx).coerceIn(0,screenW-params.width)
                        params.y = (startY + dy).coerceIn(0,screenH-params.height)
                        update()
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) view.performClick() else {
                    dragging = false
                    dock = DockPosition.released(screenW,screenH,params.x+params.width/2,params.y+params.height/2)
                    prefs.edit().putBoolean(positionKey+"Right",dock.right).putFloat(positionKey+"Y",dock.fraction).apply()
                    snap()
                }
                MotionEvent.ACTION_CANCEL -> { dragging = false; snap() }
            }
            true
        }
    }

    private fun action(tap: PadAction) {
        when (tap) {
            PadAction.HIDE -> expand(false)
            PadAction.MARK -> panel.notice(ScreenStreamService.markPlay())
            PadAction.SOUND -> {
                ScreenStreamService.toggleSound()
                panel.notice(if (ScreenStreamService.muted.value == true) "Directo sin audio" else "Audio activado")
            }
            PadAction.ALERTS -> Audience.pause()
            PadAction.SKIP -> { Audience.skip(); expand(false) }
            PadAction.GAME -> {
                for (pkg in listOf("com.dts.freefireth","com.dts.freefiremax")) {
                    val launch = packageManager.getLaunchIntentForPackage(pkg) ?: continue
                    if (runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) {
                        expand(false)
                        return
                    }
                }
                panel.notice("Abre el juego desde Inicio")
            }
            PadAction.END -> {
                val intent = Intent(this,ScreenStreamService::class.java).setAction(ScreenStreamService.ACTION_STOP)
                runCatching { startService(intent) }.onFailure { panel.notice("Usa la notificación") }
                panel.ask(false)
            }
        }
    }

    // A separate non-touchable window keeps even the space between the two controls playable.
    private fun showComment(cue: Cue?) {
        chat?.let { old ->
            old.animate().cancel()
            runCatching { wm.removeView(old) }
        }
        chat = null
        if (cue == null || !attached) return
        val left = cue.duration - (SystemClock.elapsedRealtime() - cue.start)
        if (left <= 0L) return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pill(0xff120f26.toInt(),14,0xff564b7f.toInt())
            setPadding(px(12),px(7),px(12),px(8))
            fun row(value: String, color: Int, lines: Int) {
                addView(TextView(context).apply {
                    text = value
                    textSize = if (lines == 1) 12f else 14f
                    setTextColor(color)
                    maxLines = lines
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            row(listOf(cue.event.author, cue.event.amount).filter { it.isNotBlank() }.joinToString(" · "),mint,1)
            row(cue.event.message,Color.WHITE,2)
        }
        val p = window(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            gravity = (if (options.corner < 2) Gravity.TOP else Gravity.BOTTOM) or
                (if (options.corner % 2 == 0) Gravity.LEFT else Gravity.RIGHT)
            width = minOf(px(222),screenW-px(20))
            x = px(10)
            y = px(12)
            alpha = .78f
        }
        if (runCatching { wm.addView(card,p) }.isSuccess) {
            chat = card
            card.animate().alpha(0f).setStartDelay((left-350L).coerceAtLeast(0L)).setDuration(350L).start()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!attached) return
        dragging = false
        measureScreen()
        expand(false)
        showComment(lastCue)
    }

    override fun onDestroy() {
        scope.cancel()
        showComment(null)
        if (attached) runCatching { wm.removeView(root) }
        attached = false
        super.onDestroy()
    }
}
