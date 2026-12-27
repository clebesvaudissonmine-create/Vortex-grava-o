package com.vortex.gravador

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.animation.AccelerateInterpolator
import android.widget.TextView
import kotlin.math.abs

/**
 * Botão flutuante. Não recebe foco, então não captura o controle.
 * Ilha: pílula que abre ao toque. Bolinha: ponto que abre ao toque.
 * Clipes: toque salva o clipe, segurar abre os controles.
 */
class Overlay(
    private val context: Context,
    private val scale: Float,
    private val bubble: Boolean,
    private val clips: Boolean,
    private val onPause: () -> Unit,
    private val onClip: () -> Unit,
    private val onStop: () -> Unit
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private fun dp(v: Int) = Ui.dp(context, (v * scale).toInt())
    private var open = false
    private var flashUntil = 0L
    private var halo: View? = null

    private fun item(value: String, color: Int, action: (() -> Unit)?) = TextView(context).apply {
        text = value
        setTextColor(Color.WHITE)
        textSize = 13f * scale
        gravity = Gravity.CENTER
        setPadding(dp(10), 0, dp(10), 0)
        background = Ui.round(context, color, 40)
        if (action != null) setOnClickListener { action() }
    }

    private fun control(kind: Icon.Kind, color: Int, name: String, action: () -> Unit) =
        android.widget.ImageView(context).apply {
            setImageDrawable(Icon(kind, Color.WHITE))
            setPadding(dp(11), dp(11), dp(11), dp(11))
            background = Ui.round(context, color, 40)
            contentDescription = name
            setOnClickListener { action() }
        }

    private val main = item("●", Color.argb(225, 8, 9, 10), null).apply {
        background = Ui.round(context, Color.argb(225, 8, 9, 10), 40, Ui.line)
    }
    private val pause = control(Icon.Kind.PAUSE, Ui.button, "Pausar") { onPause() }
    private var showsPlay = false
    private val controls = mutableListOf<View>().apply {
        if (!clips) add(pause)
        add(control(Icon.Kind.STOP, Ui.red, "Finalizar") { onStop() })
        add(control(Icon.Kind.CLOSE, Ui.button, "Recolher") { setOpen(false) })
    }
    private val bar = android.widget.LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        val small = bubble || clips
        addView(main, android.widget.LinearLayout.LayoutParams(if (small) dp(52) else -2, if (small) dp(52) else dp(36)))
        for (c in controls) addView(c, android.widget.LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(6) })
    }
    private val params = WindowManager.LayoutParams(
        -2, -2,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; x = 40; y = 20 }

    private fun setOpen(value: Boolean) {
        open = value
        controls.forEach { it.visibility = if (value) View.VISIBLE else View.GONE }
    }

    fun show() {
        setOpen(false)
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var held = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        val hold = Runnable { held = true; setOpen(true) }
        main.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y
                    moved = false; held = false
                    if (clips) v.postDelayed(hold, 500)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) { moved = true; v.removeCallbacks(hold) }
                    if (moved) {
                        params.x = (startX + dx).toInt().coerceAtLeast(0)
                        params.y = (startY + dy).toInt().coerceAtLeast(0)
                        windows.updateViewLayout(bar, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(hold)
                    if (!moved && !held) {
                        if (clips && !open) onClip() else setOpen(!open)
                    }
                }
                MotionEvent.ACTION_CANCEL -> v.removeCallbacks(hold)
            }
            true
        }
        windows.addView(bar, params)
    }

    fun flash(value: String) {
        flashUntil = System.currentTimeMillis() + 1500
        main.text = value
    }

    fun update(ms: Long, paused: Boolean, silent: Boolean, clipSeconds: Int) {
        if (showsPlay != paused) {
            showsPlay = paused
            pause.setImageDrawable(Icon(if (paused) Icon.Kind.PLAY else Icon.Kind.PAUSE, Color.WHITE))
            pause.contentDescription = if (paused) "Continuar" else "Pausar"
        }
        if (System.currentTimeMillis() < flashUntil) return
        val warn = if (silent) " sem som" else ""
        main.text = when {
            clips -> "✂\n${clipSeconds}s"
            bubble -> if (paused) "II" else "●"
            else -> (if (paused) "II " else "● ") + Ui.time(ms) + warn
        }
        main.setTextColor(if (paused) Ui.soft else if (clips) Color.WHITE else Color.rgb(255, 77, 90))
    }

    /** Brilho em volta do botão: verde quando o clipe salvou, vermelho quando falhou. */
    fun glow(ok: Boolean) {
        if (!bar.isAttachedToWindow) return
        removeHalo()
        val size = dp(170)
        val tint = if (ok) Color.rgb(90, 255, 160) else Color.rgb(255, 70, 80)
        val view = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = size / 2f
                colors = intArrayOf(Color.WHITE, tint, tint and 0x00FFFFFF)
            }
        }
        val at = IntArray(2)
        main.getLocationOnScreen(at)
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = at[0] + main.width / 2 - size / 2
            y = at[1] + main.height / 2 - size / 2
            // Acima de 0.8 o Android bloquearia os toques no jogo por baixo do brilho.
            alpha = 0.8f
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (runCatching { windows.addView(view, lp) }.isFailure) return
        halo = view
        if (ValueAnimator.areAnimatorsEnabled()) {
            view.scaleX = 0.3f
            view.scaleY = 0.3f
            view.animate().scaleX(1f).scaleY(1f).alpha(0f).setDuration(900)
                .setInterpolator(AccelerateInterpolator())
        }
        // Remove por tempo, mesmo com as animações do sistema desligadas.
        view.postDelayed({ if (halo === view) removeHalo() }, 950)
    }

    private fun removeHalo() {
        halo?.let { runCatching { windows.removeView(it) } }
        halo = null
    }

    fun hide() {
        removeHalo()
        if (bar.isAttachedToWindow) windows.removeView(bar)
    }
}
