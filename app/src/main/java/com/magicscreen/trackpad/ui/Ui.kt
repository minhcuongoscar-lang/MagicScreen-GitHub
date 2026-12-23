package com.magicscreen.trackpad.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

val WHITE = Color.WHITE
val GREY = Color.rgb(0x9A, 0x9A, 0x9A)
val PANEL = Color.rgb(0x1B, 0x1B, 0x1B)
val LINE = Color.rgb(0x1C, 0x1C, 0x1C)
val RED = Color.rgb(0xD7, 0x19, 0x21)

fun View.dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

fun column(c: Context, build: LinearLayout.() -> Unit) = LinearLayout(c).apply {
    orientation = LinearLayout.VERTICAL
    build()
}

fun row(c: Context, build: LinearLayout.() -> Unit) = LinearLayout(c).apply {
    gravity = Gravity.CENTER_VERTICAL
    build()
}

fun text(c: Context, s: CharSequence, size: Float = 15f, color: Int = WHITE, bold: Boolean = false) =
    TextView(c).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = if (bold) Fonts.medium(c) else Fonts.regular(c)
    }

fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
}

private fun ripple(shape: GradientDrawable) =
    RippleDrawable(ColorStateList.valueOf(0x33888888), shape, rounded(WHITE, shape.cornerRadius))

fun pill(c: Context, s: CharSequence, primary: Boolean = true, onClick: () -> Unit) =
    text(c, s, 15f, if (primary) Color.BLACK else WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(24), 0, dp(24), 0)
        background = ripple(rounded(if (primary) WHITE else PANEL, dp(24).toFloat()))
        setOnClickListener { onClick() }
    }

/** Taps on and off. */
fun chip(c: Context, s: CharSequence, icon: DotGrid, value: Boolean, onChange: (Boolean) -> Unit) =
    text(c, s, 12f).apply {
        gravity = Gravity.CENTER
        compoundDrawablePadding = dp(8)
        setPadding(dp(4), dp(14), dp(4), dp(10))
        fun show(on: Boolean) {
            isSelected = on
            setTextColor(if (on) Color.BLACK else GREY)
            background = rounded(if (on) WHITE else PANEL, dp(20).toFloat())
            setCompoundDrawablesWithIntrinsicBounds(
                null, DotDrawable(icon, dp(24), if (on) Color.BLACK else GREY), null, null)
        }
        show(value)
        setOnClickListener { show(!isSelected); onChange(isSelected) }
    }

fun toggle(c: Context, label: CharSequence, value: Boolean, onChange: (Boolean) -> Unit): View {
    @Suppress("UseSwitchCompatOrMaterialCode")
    return Switch(c).apply {
        text = label
        textSize = 15f
        typeface = Fonts.regular(c)
        setTextColor(WHITE)
        minHeight = dp(46)
        isChecked = value
        val on = intArrayOf(android.R.attr.state_checked)
        thumbDrawable = StateListDrawable().apply {
            fun thumb(color: Int) = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setSize(dp(22), dp(22))
                setStroke(dp(4), Color.TRANSPARENT)
            }
            addState(on, thumb(Color.BLACK))
            addState(intArrayOf(), thumb(Color.rgb(0x88, 0x88, 0x88)))
        }
        trackDrawable = StateListDrawable().apply {
            fun track(color: Int, edge: Int) = rounded(color, dp(12).toFloat()).apply {
                setSize(dp(42), dp(24))
                setStroke(dp(1), edge)
            }
            addState(on, track(WHITE, WHITE))
            addState(intArrayOf(), track(Color.BLACK, Color.rgb(0x66, 0x66, 0x66)))
        }
        refreshDrawableState() // the new drawables do not know yet that it is on
        setOnCheckedChangeListener { _, v -> onChange(v) }
    }
}

/** A label with a value; tapping runs [next], which returns the new value or null to keep it. */
fun value(c: Context, label: CharSequence, value: CharSequence, next: () -> CharSequence?) = row(c) {
    minimumHeight = dp(46)
    addView(text(c, label), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    val shown = text(c, value, color = GREY)
    addView(shown)
    setOnClickListener { next()?.let { shown.text = it } }
}

/** Five dots, lit up to [value]. */
fun levels(c: Context, label: CharSequence, value: Int, canBeZero: Boolean = false, onChange: (Int) -> Unit) = row(c) {
    minimumHeight = dp(46)
    addView(text(c, label), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    var level = value
    val dots = List(5) { View(c) }
    fun show() = dots.forEachIndexed { i, d ->
        d.background = InsetDrawable(GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (i < level) WHITE else Color.rgb(0x33, 0x33, 0x33))
        }, dp(11), dp(18), dp(11), dp(18))
        d.isSelected = i < level
    }
    dots.forEachIndexed { i, d ->
        d.contentDescription = "$label ${i + 1}"
        d.setOnClickListener {
            level = if (canBeZero && level == 1 && i == 0) 0 else i + 1
            show()
            onChange(level)
        }
        addView(d, LinearLayout.LayoutParams(dp(32), dp(46)))
    }
    show()
}

/** Speeds from 1/[MOST] to [MOST], as percent; the middle is 1. */
private const val MOST = 3.0
fun percentToSpeed(p: Int) = Math.pow(MOST, p / 50.0 - 1).toFloat()
fun speedToPercent(v: Float) = (50 + 50 * Math.log(v.toDouble()) / Math.log(MOST)).roundToInt().coerceIn(0, 100)

/** A label, a slider for a speed and the speed itself. */
fun speed(c: Context, label: CharSequence, value: Float, onChange: (Float) -> Unit) = row(c) {
    minimumHeight = dp(54)
    fun shown(v: Float) = String.format(java.util.Locale.ROOT, "%.1f×", v)
    // As wide as the longer one, so that the sliders line up, also with large text.
    val scale = resources.configuration.fontScale.coerceAtLeast(1f)
    addView(text(c, label), LinearLayout.LayoutParams((dp(108) * scale).toInt(), WRAP_CONTENT))
    val number = text(c, shown(value), color = GREY).apply { gravity = Gravity.END }
    addView(Slider(c, speedToPercent(value)) { val v = percentToSpeed(it); number.text = shown(v); onChange(v) }
        .apply { contentDescription = label }, LinearLayout.LayoutParams(0, dp(54), 1f))
    addView(number, LinearLayout.LayoutParams((dp(42) * scale).toInt(), WRAP_CONTENT))
}

fun LinearLayout.gap(h: Int) = addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, dp(h)))
