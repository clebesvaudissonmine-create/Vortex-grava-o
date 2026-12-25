package com.vortex.gravador

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** Botão principal. Gravando: mostra o quadrado de parar e um anel que "respira". */
class RecordButton(context: Context, private val recording: Boolean, private val animate: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var animator: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
        contentDescription = if (recording) "Finalizar" else "Iniciar gravação"
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!recording || !animate) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        alpha = if (isPressed) 0.75f else 1f
    }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val u = width / 200f
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((20 + 30 * phase).toInt(), 255, 77, 90)
        canvas.drawCircle(c, c, (90 + 9 * phase) * u, paint)
        paint.color = Ui.card
        canvas.drawCircle(c, c, 86 * u, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * u
        paint.color = Ui.line
        canvas.drawCircle(c, c, 86 * u, paint)
        canvas.drawCircle(c, c, 70 * u, paint)
        paint.style = Paint.Style.FILL
        paint.color = Ui.red
        if (recording) canvas.drawRoundRect(c - 28 * u, c - 28 * u, c + 28 * u, c + 28 * u, 10 * u, 10 * u, paint)
        else canvas.drawCircle(c, c, 56 * u, paint)
    }
}

/** Histórico recente do nível de áudio em barras. */
class LevelView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val values = FloatArray(32)

    fun push(level: Float) {
        System.arraycopy(values, 1, values, 0, values.size - 1)
        values[values.size - 1] = level.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val step = width / values.size.toFloat()
        values.forEachIndexed { i, v ->
            val h = maxOf(height * Math.sqrt(v.toDouble()).toFloat(), step * 0.5f)
            paint.color = if (v > 0.001f) Ui.text else Ui.line
            canvas.drawRoundRect(i * step + step * 0.2f, (height - h) / 2, (i + 1) * step - step * 0.2f, (height + h) / 2, step, step, paint)
        }
    }
}
