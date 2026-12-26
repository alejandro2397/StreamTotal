package com.alejandro.streamtotal

import android.graphics.*
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import com.pedro.encoder.input.gl.render.filters.`object`.SurfaceFilterRender
import com.pedro.library.view.GlInterface
import kotlin.math.*

internal data class Cue(val event: AudienceEvent, val start: Long, val duration: Long)

internal class BannerArt {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val title = Typeface.create("sans-serif-medium", Typeface.BOLD)
    private val base = Typeface.create("sans-serif", Typeface.NORMAL)
    private val bg = LinearGradient(18f,15f,760f,170f,0xff151235.toInt(),0xff321b61.toInt(),Shader.TileMode.CLAMP)
    private fun line(canvas: Canvas, value: String, x: Float, y: Float, size: Float, width: Float, color: Int, bold: Boolean) {
        paint.typeface = if (bold) title else base
        paint.textSize = size
        paint.color = color
        canvas.drawText(TextUtils.ellipsize(value,paint,width,TextUtils.TruncateAt.END).toString(), x,y,paint)
    }
    fun draw(canvas: Canvas, cue: Cue, now: Long, width: Float, height: Float) {
        val ms = (now - cue.start).coerceAtLeast(0L)
        if (ms >= cue.duration) return
        val enter = min(1f, ms / 350f)
        val exit = ((ms - cue.duration + 380) / 380f).coerceIn(0f,1f)
        val event = cue.event
        val accent = if (event.support) 0xffffdb70.toInt() else 0xff63edff.toInt()
        canvas.save()
        canvas.scale(width/800f,height/180f)
        if (!event.support) {
            val opacity = (enter * (1f - exit) * 255f).toInt()
            canvas.translate(0f, 10f * (1f - enter))
            canvas.saveLayerAlpha(0f,0f,800f,180f,opacity)
            paint.color = 0xe8151330.toInt()
            canvas.drawRoundRect(6f,6f,794f,174f,28f,28f,paint)
            paint.color = 0xff62eadc.toInt()
            canvas.drawRoundRect(22f,34f,30f,146f,4f,4f,paint)
            line(canvas,event.author,50f,54f,38f,700f,accent,true)
            paint.typeface = base
            paint.textSize = 42f
            val take = paint.breakText(event.message,true,712f,null)
            val split = if (take >= event.message.length) take else
                event.message.lastIndexOf(' ',take).takeIf { it >= take/2 } ?: take
            val cut = if (split > 0 && event.message[split-1].isHighSurrogate()) split-1 else split
            val rest = event.message.drop(cut).trimStart()
            line(canvas,event.message.take(cut),50f,if (rest.isEmpty()) 124f else 106f,42f,716f,Color.WHITE,false)
            if (rest.isNotEmpty()) line(canvas,rest,50f,153f,42f,716f,Color.WHITE,false)
            canvas.restore()
            canvas.restore()
            return
        }
        canvas.translate(-810f * (1f - enter).pow(3) + 815f * exit * exit,0f)
        paint.shader = bg
        paint.alpha = 250
        canvas.drawRoundRect(14f,10f,786f,170f,32f,32f,paint)
        paint.shader = null
        paint.color = accent
        canvas.drawRoundRect(27f,47f,34f,133f,4f,4f,paint)
        val pulse = sin(ms / 220.0).toFloat()
        paint.color = 0xff503397.toInt()
        canvas.drawCircle(106f,90f,52f + pulse*3f,paint)
        line(canvas,if (event.support) "★" else "✦",76f,112f,62f,76f,accent,true)
        if (event.support) {
            for (i in 0 until 12) {
                val a = i * PI / 6 + ms * .0009
                val r = 57 + ((ms/26+i*3)%18)
                paint.color = if (i%2 == 0) accent else 0xff6dfbea.toInt()
                canvas.drawCircle(106f+cos(a).toFloat()*r,90f+sin(a).toFloat()*r,3.2f,paint)
            }
        }
        line(canvas,event.kind.uppercase(),192f,50f,25f,342f,accent,true)
        if (event.amount.isNotEmpty()) line(canvas,event.amount,544f,52f,30f,225f,accent,true)
        line(canvas,event.author,192f,99f,40f,562f,Color.WHITE,true)
        line(canvas,event.message.ifBlank { "¡Gracias por tu apoyo!" },192f,140f,29f,565f,0xffe9e6ff.toInt(),false)
        paint.color = accent
        canvas.drawRoundRect(50f,162f,50f+700f*(1f-ms.toFloat()/cue.duration),166f,2f,2f,paint)
        canvas.restore()
    }
}

// Canvas is uploaded only during a cue. Its texture is composed into both RTMP outputs.
internal class BannerLayer(private val gl: GlInterface, private val bottom: Boolean, private val corner: Int) {
    private var closed = false
    private val art = BannerArt()
    private val filter = SurfaceFilterRender { texture ->
        if (!closed) runCatching { texture.setDefaultBufferSize(800,180) }
    }
    init {
        filter.alpha = 0f
        filter.setScale(62f, 24.8f)
        filter.setPosition(19f, if (bottom) 71f else 4f)
        gl.addFilter(filter)
    }
    private var showingSupport = true
    fun show(cue: Cue) {
        if (closed) return
        val target = filter.surface ?: return
        runCatching {
            if (showingSupport != cue.event.support) {
                if (cue.event.support) {
                    filter.setScale(62f,24.8f)
                    filter.setPosition(19f,if (bottom) 71f else 4f)
                } else {
                    filter.setScale(39f,15.6f)
                    filter.setPosition(if (corner % 2 == 0) 2f else 59f, if (corner < 2) 4f else 80f)
                }
                showingSupport = cue.event.support
            }
            val canvas = target.lockCanvas(null)
            try {
                canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR)
                art.draw(canvas,cue,SystemClock.elapsedRealtime(),canvas.width.toFloat(),canvas.height.toFloat())
            } finally { target.unlockCanvasAndPost(canvas) }
            filter.alpha = 1f
        }
    }
    fun hide() { filter.alpha = 0f }
    fun close() {
        closed = true
        hide()
        runCatching { gl.removeFilter(filter) }
    }
}
