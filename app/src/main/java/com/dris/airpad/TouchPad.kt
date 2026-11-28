package com.dris.airpad

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Big touchpad area.
 *  - 1 finger drag  : move cursor
 *  - 1 finger tap   : left click
 *  - 2 finger tap   : right click
 *  - 2 finger drag  : scroll
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class TouchPad(ctx: Context, private val hid: WifiLink) : View(ctx) {

    private var lastX = 0f
    private var lastY = 0f
    private var downTime = 0L
    private var travel = 0f
    private var maxPtr = 0
    private var scrollAcc = 0f

    var speed = 1.3f

    private val d = resources.displayMetrics.density
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF37474F.toInt() }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF607D8B.toInt()
        textSize = 11 * d
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val gap = 24 * d
        var y = gap
        while (y < height - gap / 2) {
            var x = gap
            while (x < width - gap / 2) {
                c.drawCircle(x, y, 1.5f * d, dot)
                x += gap
            }
            y += gap
        }
        c.drawText("1 finger: move  •  tap: click", 16 * d, height - 36 * d, hint)
        c.drawText("2 fingers: scroll  •  2-tap: right click", 16 * d, height - 18 * d, hint)
    }

    init {
        background = GradientDrawable().apply {
            setColor(0xFF1E272E.toInt())
            cornerRadius = 24f
            setStroke(3, 0xFF546E7A.toInt())
        }
    }

    private fun cx(e: MotionEvent, skip: Int = -1): Float {
        var s = 0f
        var n = 0
        for (i in 0 until e.pointerCount) if (i != skip) { s += e.getX(i); n++ }
        return if (n > 0) s / n else 0f
    }

    private fun cy(e: MotionEvent, skip: Int = -1): Float {
        var s = 0f
        var n = 0
        for (i in 0 until e.pointerCount) if (i != skip) { s += e.getY(i); n++ }
        return if (n > 0) s / n else 0f
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = cx(e); lastY = cy(e)
                downTime = e.eventTime
                travel = 0f; maxPtr = 1; scrollAcc = 0f
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPtr = maxOf(maxPtr, e.pointerCount)
                lastX = cx(e); lastY = cy(e)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                lastX = cx(e, e.actionIndex); lastY = cy(e, e.actionIndex)
            }
            MotionEvent.ACTION_MOVE -> {
                val x = cx(e); val y = cy(e)
                val dx = x - lastX; val dy = y - lastY
                lastX = x; lastY = y
                travel += abs(dx) + abs(dy)
                if (e.pointerCount >= 2) {
                    scrollAcc += dy
                    val steps = (scrollAcc / 20f).toInt()
                    if (steps != 0) {
                        hid.wheel(-steps)
                        scrollAcc -= steps * 20f
                    }
                } else {
                    hid.move(dx * speed, dy * speed)
                }
            }
            MotionEvent.ACTION_UP -> {
                if (travel < 15f && e.eventTime - downTime < 250) {
                    if (maxPtr >= 2) hid.click(2) else hid.click(1)
                }
            }
        }
        return true
    }
}
