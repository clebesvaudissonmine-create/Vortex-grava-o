package com.vortex.gravador

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

object Ui {
    val bg = Color.rgb(14, 15, 17)
    val card = Color.rgb(23, 25, 29)
    val button = Color.rgb(35, 38, 44)
    val text = Color.rgb(232, 233, 235)
    val soft = Color.rgb(154, 158, 166)
    val red = Color.rgb(217, 45, 58)
    val line = Color.rgb(44, 47, 55)

    fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()

    fun round(context: Context, color: Int, radius: Int = 16, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(context, radius).toFloat()
        if (stroke != null) setStroke(dp(context, 1), stroke)
    }

    /** Ícone em cima e legenda embaixo, com área de toque confortável. */
    fun iconButton(context: Context, kind: Icon.Kind, value: String, color: Int = button, tint: Int = text, action: () -> Unit) =
        label(context, value, 12f, tint).apply {
            gravity = Gravity.CENTER
            minHeight = dp(context, 56)
            setPadding(dp(context, 4), dp(context, 9), dp(context, 4), dp(context, 8))
            compoundDrawablePadding = dp(context, 4)
            setCompoundDrawablesWithIntrinsicBounds(null, Icon(kind, tint, dp(context, 20)), null, null)
            background = round(context, color, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    fun label(context: Context, value: String, size: Float = 14f, color: Int = text) = TextView(context).apply {
        this.text = value
        textSize = size
        setTextColor(color)
    }

    fun button(context: Context, value: String, color: Int = button, textColor: Int = text, action: () -> Unit) =
        label(context, value, 15f, textColor).apply {
            gravity = Gravity.CENTER
            minHeight = dp(context, 52)
            setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8))
            background = round(context, color, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    fun column(context: Context, color: Int? = null) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        if (color != null) {
            background = round(context, color, 20, line)
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
        }
    }

    fun row(context: Context) = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }

    fun time(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
    }
}
