package com.vortex.gravador

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** Barra flutuante: pequena; um toque abre os controles. Não recebe foco, então não captura o controle. */
class Overlay(
    private val context: Context,
    private val scale: Float,
    private val onPause: () -> Unit,
    private val onStop: () -> Unit
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private fun dp(v: Int) = (v * scale * context.resources.displayMetrics.density).toInt()
    private fun round(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(40).toFloat() }

    private fun item(text: String, color: Int, action: (() -> Unit)?) = TextView(context).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 13f * scale
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        background = round(color)
        if (action != null) setOnClickListener { action() }
    }

    private val time = item("● 00:00", Color.TRANSPARENT, null)
    private val pause = item("Pausar", Color.rgb(42, 45, 52)) { onPause() }
    private val stop = item("Finalizar", Color.rgb(217, 45, 58)) { onStop() }
    private val close = item("–", Color.rgb(42, 45, 52)) { setOpen(false) }
    private val bar = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = round(Color.argb(225, 8, 9, 10))
        addView(time, LinearLayout.LayoutParams(-2, dp(32)))
        for (b in listOf(pause, stop, close)) {
            addView(b, LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(6) })
        }
    }
    private val params = WindowManager.LayoutParams(
        -2, -2,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; x = 40; y = 20 }

    private fun setOpen(open: Boolean) {
        for (b in listOf(pause, stop, close)) b.visibility = if (open) View.VISIBLE else View.GONE
    }

    fun show() {
        setOpen(false)
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        time.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) {
                        params.x = (startX + dx).toInt().coerceAtLeast(0)
                        params.y = (startY + dy).toInt().coerceAtLeast(0)
                        windows.updateViewLayout(bar, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) setOpen(pause.visibility != View.VISIBLE)
            }
            true
        }
        windows.addView(bar, params)
    }

    fun update(ms: Long, paused: Boolean) {
        val s = ms / 1000
        time.text = (if (paused) "II " else "● ") + "%02d:%02d".format(s / 60, s % 60)
        pause.text = if (paused) "Continuar" else "Pausar"
    }

    fun hide() {
        if (bar.isAttachedToWindow) windows.removeView(bar)
    }
}
