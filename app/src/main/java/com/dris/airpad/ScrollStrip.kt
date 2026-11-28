package com.dris.airpad

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Vertical scroll wheel next to the touchpad.
 * Drag up/down = mouse wheel. Tap the arrows at the top to reverse the direction.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class ScrollStrip(
    ctx: Context,
    private val link: WifiLink,
    private val prefs: SharedPreferences
) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val step = 16 * d        // pixels of dragging per wheel notch
    private val spacing = 26 * d     // distance between the drawn ticks
    private val topArea = 56 * d

    private var lastY = 0f
    private var acc = 0f
    private var phase = 0f
    private var onIcon = false
    private var invert = prefs.getBoolean("scroll_invert", false)

    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF607D8B.toInt()
        strokeWidth = 2 * d
        strokeCap = Paint.Cap.ROUND
    }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 16 * d
        textAlign = Paint.Align.CENTER
    }

    init {
        background = GradientDrawable().apply {
            setColor(0xFF1E272E.toInt())
            cornerRadius = 24f
            setStroke(3, 0xFF546E7A.toInt())
        }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2

        icon.color = if (invert) 0xFFFFAB00.toInt() else 0xFF90A4AE.toInt()
        c.drawText("↑↓", cx, 34 * d, icon)

        val center = (topArea + h) / 2
        val half = (h - topArea) / 2
        var y = topArea + (((phase % spacing) + spacing) % spacing)
        while (y < h - 12 * d) {
            val dist = (abs(y - center) / half).coerceIn(0f, 1f)
            val len = w * (0.62f - 0.34f * dist)
            c.drawLine(cx - len / 2, y, cx + len / 2, y, tick)
            y += spacing
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastY = e.y
                acc = 0f
                onIcon = e.y < topArea
            }
            MotionEvent.ACTION_MOVE -> {
                if (!onIcon) {
                    val dy = e.y - lastY
                    lastY = e.y
                    phase += dy
                    acc += dy
                    val n = (acc / step).toInt()
                    if (n != 0) {
                        acc -= n * step
                        link.wheel(if (invert) n else -n)
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (onIcon && e.y < topArea) {
                    invert = !invert
                    prefs.edit().putBoolean("scroll_invert", invert).apply()
                    invalidate()
                }
            }
        }
        return true
    }
}
