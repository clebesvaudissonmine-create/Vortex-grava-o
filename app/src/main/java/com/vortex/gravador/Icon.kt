package com.vortex.gravador

import android.graphics.*
import android.graphics.drawable.Drawable

/** Ícones vetoriais próprios, desenhados numa grade de 24x24. */
class Icon(private val kind: Kind, private val color: Int, private val size: Int = 0) : Drawable() {
    enum class Kind { RECORD, HISTORY, SLIDERS, BACK, PLAY, PAUSE, STOP, SCISSORS, SHARE, EDIT, TRASH, GALLERY, SOUND, GAMEPAD, CLOSE }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.8f
    }

    override fun getIntrinsicWidth() = if (size > 0) size else -1
    override fun getIntrinsicHeight() = if (size > 0) size else -1

    override fun draw(canvas: Canvas) {
        val side = minOf(bounds.width(), bounds.height()).toFloat()
        canvas.save()
        canvas.translate(bounds.exactCenterX() - side / 2, bounds.exactCenterY() - side / 2)
        canvas.scale(side / 24f, side / 24f)
        paint.color = color
        paint.style = Paint.Style.STROKE
        fun line(vararg p: Float) {
            val path = Path().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]) }
            canvas.drawPath(path, paint)
        }
        fun circle(x: Float, y: Float, r: Float) = canvas.drawCircle(x, y, r, paint)
        fun box(l: Float, t: Float, r: Float, b: Float, radius: Float) = canvas.drawRoundRect(l, t, r, b, radius, radius, paint)
        fun fill() { paint.style = Paint.Style.FILL }
        when (kind) {
            Kind.RECORD -> { circle(12f, 12f, 9f); fill(); circle(12f, 12f, 4.5f) }
            Kind.HISTORY -> { box(3f, 5f, 21f, 19f, 3f); fill(); canvas.drawPath(Path().apply { moveTo(10f, 9f); lineTo(15f, 12f); lineTo(10f, 15f); close() }, paint) }
            Kind.SLIDERS -> { line(4f, 7f, 13f, 7f); line(19f, 7f, 20f, 7f); line(4f, 17f, 5f, 17f); line(11f, 17f, 20f, 17f); circle(16f, 7f, 2.6f); circle(8f, 17f, 2.6f) }
            Kind.BACK -> line(14.5f, 5f, 7.5f, 12f, 14.5f, 19f)
            Kind.PLAY -> { fill(); canvas.drawPath(Path().apply { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }, paint) }
            Kind.PAUSE -> { fill(); box(6.5f, 5f, 10f, 19f, 1f); box(14f, 5f, 17.5f, 19f, 1f) }
            Kind.STOP -> { fill(); box(6.5f, 6.5f, 17.5f, 17.5f, 2.5f) }
            Kind.SCISSORS -> { circle(6f, 7f, 2.6f); circle(6f, 17f, 2.6f); line(8.3f, 8.4f, 20f, 17f); line(8.3f, 15.6f, 20f, 7f) }
            Kind.SHARE -> { circle(6f, 12f, 2.5f); circle(17f, 6f, 2.5f); circle(17f, 18f, 2.5f); line(8.3f, 10.8f, 14.7f, 7.2f); line(8.3f, 13.2f, 14.7f, 16.8f) }
            Kind.EDIT -> { line(4f, 20f, 5f, 16f, 16f, 5f, 19f, 8f, 8f, 19f, 4f, 20f); line(14f, 7f, 17f, 10f) }
            Kind.TRASH -> { line(4f, 7f, 20f, 7f); line(9f, 7f, 9f, 4f, 15f, 4f, 15f, 7f); line(6f, 7f, 7f, 20f, 17f, 20f, 18f, 7f) }
            Kind.GALLERY -> { box(3f, 4f, 21f, 20f, 3f); circle(9f, 9.5f, 1.6f); line(4f, 18f, 10f, 13f, 13f, 15.5f, 16f, 12f, 21f, 17f) }
            Kind.SOUND -> { line(4f, 9f, 8f, 9f, 13f, 5f, 13f, 19f, 8f, 15f, 4f, 15f, 4f, 9f); canvas.drawArc(10f, 7f, 19f, 17f, -50f, 100f, false, paint) }
            Kind.GAMEPAD -> { box(2f, 7f, 22f, 18f, 5.5f); line(6.5f, 12.5f, 10.5f, 12.5f); line(8.5f, 10.5f, 8.5f, 14.5f); fill(); circle(15.5f, 11.5f, 1.1f); circle(18f, 13.8f, 1.1f) }
            Kind.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
