package com.magicscreen.trackpad.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import kotlin.math.abs
import kotlin.math.roundToInt

/** A row of dots from 0 to 100, lit up to the knob. It holds on to [MIDDLE], the normal value. */
@SuppressLint("ViewConstructor")
class Slider(c: Context, value: Int, private val onChange: (Int) -> Unit) : View(c) {
    private companion object {
        const val DOTS = 21
        const val MIDDLE = 50
        const val STICKY = 3
        const val STEP = 5
    }

    private var value = value
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val edge get() = dp(14).toFloat()

    init { isFocusable = true }

    private fun at(percent: Int) = edge + (width - 2 * edge) * percent / 100

    override fun onDraw(canvas: Canvas) {
        val y = height / 2f
        for (i in 0 until DOTS) {
            val percent = i * 100 / (DOTS - 1)
            paint.color = if (percent <= value) WHITE else Color.rgb(0x44, 0x44, 0x44)
            canvas.drawCircle(at(percent), y, dp(1) * if (percent == MIDDLE) 2.4f else 1.4f, paint)
        }
        paint.color = WHITE
        canvas.drawCircle(at(value), y, dp(9).toFloat(), paint)
    }

    /** Up and down still scrolls the settings: only a sideways move or a tap counts. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > slop && abs(e.x - downX) > abs(e.y - downY)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) moveTo(e.x)
            }
            MotionEvent.ACTION_UP -> moveTo(e.x)
        }
        return true
    }

    private fun moveTo(x: Float) {
        val p = ((x - edge) / (width - 2 * edge) * 100).roundToInt().coerceIn(0, 100)
        set(if (abs(p - MIDDLE) <= STICKY) MIDDLE else p)
    }

    private fun set(v: Int) {
        if (v == value) return
        value = v
        if (v == MIDDLE) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        invalidate()
        onChange(v)
    }

    override fun getAccessibilityClassName(): CharSequence = SeekBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, value.toFloat())
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, args: android.os.Bundle?): Boolean {
        val step = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> STEP
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -STEP
            else -> return super.performAccessibilityAction(action, args)
        }
        set((value + step).coerceIn(0, 100))
        return true
    }
}
