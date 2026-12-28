package com.alejandro.streamtotal

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import kotlin.math.roundToInt

internal fun Context.px(n: Int) = (resources.displayMetrics.density * n).roundToInt()
internal val mint = 0xff63f4cd.toInt()
internal val amber = 0xffffc877.toInt()
private val violet = 0xffc4acff.toInt()
private val rose = 0xffffabbc.toInt()
private val ink = 0xff141127.toInt()
private val tile = 0xff302950.toInt()

internal fun Context.pill(fill: Int, radius: Int, border: Int = 0) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = px(radius).toFloat()
    if (border != 0) setStroke(px(1),border)
}

internal class LiveBubble(context: Context) : FrameLayout(context) {
    private val badge = View(context)
    private var lastColor = 0
    init {
        val logo = ImageView(context).apply {
            setImageResource(R.drawable.streamtotal_brand)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = context.pill(ink,30)
            clipToOutline = true
        }
        addView(logo, LayoutParams(context.px(40),context.px(40),Gravity.CENTER))
        addView(badge, LayoutParams(context.px(13),context.px(13),Gravity.BOTTOM or Gravity.END))
        isClickable = true
        isFocusable = true
        signal(false,false)
    }
    fun signal(sending: Boolean, muted: Boolean, confirmed: Boolean = false) {
        val color = if (!sending) amber else if (muted) rose else if (confirmed) mint else violet
        if (color == lastColor) return
        lastColor = color
        contentDescription = "Abrir controles. " + when {
            !sending -> "Esperando datos"
            muted -> "Enviando, audio silenciado"
            confirmed -> "Video público en vivo en YouTube"
            else -> "Enviando, publicación sin confirmar"
        }
        background = context.pill(ink,32,color)
        badge.background = context.pill(color,10,ink)
    }
}

private const val COLLAPSE = "M5 9 L12 16 L19 9"
private const val VOLUME = "M3 9 H7 L12 5 V19 L7 15 H3 Z M16 9 Q19 12 16 15 M19 6 Q25 12 19 18"
private const val QUIET = "M3 9 H7 L12 5 V19 L7 15 H3 Z M16 10 L21 15 M21 10 L16 15"
private const val GAME = "M8 6 H16 Q20 6 21 12 L22 17 Q22 21 18 18 L15 15 H9 L6 18 Q2 21 2 17 L3 12 Q4 6 8 6 Z M6 11 H10 M8 9 V13 M15 12 h.1 M18 10 h.1"
private const val PAUSE = "M5 5 H9 V19 H5 Z M15 5 H19 V19 H15 Z"
private const val RUN = "M6 4 L20 12 L6 20 Z"
private const val SKIP = "M4 5 L15 12 L4 19 Z M19 5 V19"
private const val MARK = "M12 2 L15 8.5 L22 9.5 L17 14.5 L18 22 L12 18 L6 22 L7 14.5 L2 9.5 L9 8.5 Z"
private const val STOP = "M7 5 H17 Q19 5 19 7 V17 Q19 19 17 19 H7 Q5 19 5 17 V7 Q5 5 7 5"

private class Symbol(context: Context) : View(context) {
    private var path = Path()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.9f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    fun set(data: String, tint: Int) {
        path = PathParser.createPathFromPathData(data)
        pen.color = tint
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.scale(width / 24f,height / 24f)
        canvas.drawPath(path,pen)
        canvas.restore()
    }
}

private fun Context.label(size: Float, bold: Boolean = true) = TextView(this).apply {
    setTextColor(Color.WHITE)
    textSize = size
    typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    includeFontPadding = false
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

private class Key(context: Context, onTap: () -> Unit) : LinearLayout(context) {
    private val glyph = Symbol(context)
    private val caption = context.label(12f).apply {
        gravity = Gravity.CENTER
        if (android.os.Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP)
    }
    private var last = ""
    init {
        gravity = Gravity.CENTER
        setPadding(context.px(4),0,context.px(4),0)
        addView(glyph,LayoutParams(context.px(18),context.px(18)))
        addView(caption,LayoutParams(-2,-1).apply { leftMargin = context.px(5) })
        isFocusable = true
        setOnClickListener { onTap() }
    }
    fun style(name: String, icon: String, accent: Int = violet, fill: Int = tile, enabled: Boolean = true) {
        val id = "$name/$accent/$enabled"
        if (id == last) return
        last = id
        contentDescription = name
        caption.text = name
        caption.setTextColor(if (accent == rose) rose else Color.WHITE)
        glyph.set(icon,accent)
        background = RippleDrawable(ColorStateList.valueOf(0x44ffffff),context.pill(fill,13),null)
        isEnabled = enabled
        alpha = if (enabled) 1f else .66f
    }
}

internal enum class PadAction { HIDE, SOUND, GAME, ALERTS, SKIP, MARK, END }

internal class FloatingPanel(context: Context, alerts: Boolean, private val showCounts: Boolean, private val send: (PadAction) -> Unit) :
    LinearLayout(context) {
    private val clock = context.label(13f)
    private val detail = context.label(12f,false)
    private val totals = context.label(12f).apply {
        gravity = Gravity.CENTER
        background = context.pill(0xff342e55.toInt(),11)
        setTextColor(mint)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        if (android.os.Build.VERSION.SDK_INT >= 26)
            setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP)
    }
    private val sound = Key(context) { send(PadAction.SOUND) }
    private val pause = Key(context) { send(PadAction.ALERTS) }
    private val skip = Key(context) { send(PadAction.SKIP) }
    private var readyAt = 0L
    private val actions = LinearLayout(context)
    private val confirm = LinearLayout(context)
    private val gap = context.px(6)
    private val unit = context.px(48)
    private var transientText: String? = null
    private var subtitle = ""
    private val restore = Runnable { transientText = null; detail.text = subtitle }

    init {
        orientation = VERTICAL
        setPadding(context.px(9),context.px(5),context.px(9),context.px(9))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xff241943.toInt(), ink)).apply {
            cornerRadius = context.px(21).toFloat()
            setStroke(context.px(1),0xff514377.toInt())
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val info = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(gap,0,0,0)
            addView(clock)
            detail.setTextColor(0xffd3cbea.toInt())
            addView(detail,LayoutParams(-1,-2).apply { topMargin = context.px(2) })
        }
        header.addView(info,LayoutParams(0,-1,1f))
        val hide = FrameLayout(context).apply {
            contentDescription = "Minimizar controles"
            isFocusable = true
            addView(Symbol(context).apply {
                set(COLLAPSE,Color.WHITE)
                setPadding(gap,gap,gap,gap)
                background = context.pill(tile,18)
            },FrameLayout.LayoutParams(context.px(32),context.px(32),Gravity.CENTER))
            setOnClickListener { send(PadAction.HIDE) }
        }
        header.addView(hide,LayoutParams(unit,unit))
        addView(header,LayoutParams(-1,unit))
        if (showCounts) addView(totals,LayoutParams(-1,context.px(30)))
        fun pair(parent: LinearLayout, left: Key, right: Key) {
            val row = LinearLayout(context)
            row.addView(left,LayoutParams(0,-1,1f))
            row.addView(right,LayoutParams(0,-1,1f).apply { leftMargin = gap })
            parent.addView(row,LayoutParams(-1,unit).apply { topMargin = gap })
        }
        actions.orientation = VERTICAL
        val game = Key(context) { send(PadAction.GAME) }.apply { style("Free Fire",GAME,mint) }
        pair(actions,sound,game)
        if (alerts) pair(actions,pause,skip)
        val end = Key(context) { ask(true) }.apply {
            style("Finalizar", STOP,rose,0xff422139.toInt())
        }
        val mark = Key(context) { send(PadAction.MARK) }.apply { style("Marcar",MARK,amber) }
        pair(actions,mark,end)
        addView(actions,LayoutParams(-1,-2))
        confirm.orientation = VERTICAL
        confirm.visibility = GONE
        val question = context.label(15f).apply {
            text = "¿Terminar el directo?"
            gravity = Gravity.CENTER
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        confirm.addView(question,LayoutParams(-1, if (alerts) unit * 2 + gap * 2 else unit + gap))
        val back = Key(context) { ask(false) }.apply { style("Seguir",RUN,mint) }
        val stop = Key(context) { if (android.os.SystemClock.elapsedRealtime() >= readyAt) send(PadAction.END) }.apply {
            style("Terminar",STOP,Color.WHITE,0xffbc254e.toInt())
        }
        pair(confirm,back,stop)
        addView(confirm,LayoutParams(-1,-2))
    }

    fun ask(open: Boolean) {
        if (open) readyAt = android.os.SystemClock.elapsedRealtime() + 450L
        actions.visibility = if (open) GONE else VISIBLE
        confirm.visibility = if (open) VISIBLE else GONE
    }

    fun notice(value: String) {
        transientText = value
        detail.text = value
        removeCallbacks(restore)
        postDelayed(restore,2500)
    }

    fun render(state: GamingState, elapsed: Long, muted: Boolean?, paused: Boolean, demo: Boolean = false) {
        if (showCounts) {
            val counts = state.counts
            val label = if (counts == null) "YouTube  ·  ${state.publication?.label ?: "Sin datos"}"
                else "${counts.viewers ?: "—"} viendo     ♥  ${counts.likes ?: "—"} Me gusta"
            if (totals.text != label) totals.text = label
        }
        val mode = if (demo) "PRUEBA" else state.headline
        clock.text = if (state.sending) "●  $mode   " + formatTime(elapsed) else "●  $mode"
        clock.setTextColor(if (state.confirmed) mint else if (state.sending && !state.partial) violet else amber)
        val names = state.outputs.filter { it.rate > 0 && !it.ended }.joinToString(" + ") { it.label }
        val chatStatus = if (demo) null else Audience.state.value.sources["YouTube"]
        subtitle = when {
            !state.sending -> state.status
            paused -> "Avisos en pausa"
            chatStatus != null && !chatStatus.startsWith("Chat conectado") -> chatStatus
            state.backpressure -> "Red saturada · ${state.rateText}"
            state.partial -> "$names · ${state.rateText}"
            else -> "${state.publication?.label ?: names.ifEmpty { "Gaming" }}  ·  ${state.rateText}"
        }
        if (transientText == null) detail.text = subtitle
        (clock.parent as View).contentDescription = "${clock.text}, ${detail.text}"
        when (muted) {
            null -> sound.style("Sin audio",QUIET,enabled=false)
            true -> sound.style("Activar audio", QUIET,amber,0xff513b25.toInt())
            false -> sound.style("Silenciar",VOLUME)
        }
        if (paused) pause.style("Reanudar",RUN,mint) else pause.style("Pausar avisos",PAUSE)
        skip.style("Saltar",SKIP,enabled = !paused)
    }
}
