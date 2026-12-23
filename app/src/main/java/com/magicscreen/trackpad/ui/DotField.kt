package com.magicscreen.trackpad.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/**
 * The grid of dots under the pad. At rest it glows faintly at [base]; fingers
 * light the dots around them, taps send out rings, swipes a wave, and quick
 * keys show their icon. Lengths are in dp.
 */
class DotField(private val density: Float) {
    private companion object {
        const val FADE_MS = 170f
        const val BAND = 30f
        const val DARK = 0.03f
        const val LEVELS = 12
        val BASE = floatArrayOf(0f, .10f, .16f, .22f, .32f, .45f)
        const val STAMP_MS = 320f
    }

    /** A ring from (x, y), or with [dirX], [dirY] a straight front crossing the pad. */
    private class Wave(
        val x: Float, val y: Float, val dirX: Float, val dirY: Float,
        val from: Float, val to: Float, val ms: Float, val strength: Float, val red: Boolean,
    ) {
        var age = 0f
    }

    private var pitch = 20f
    private val glow get() = pitch * 4.2f

    /** Opacity of a resting dot. */
    var base = 0f
        private set
    /** Everything glows red while the button is held. */
    var held = false

    private var stamp: DotGrid? = null
    private var stampAge = 0f

    private var cols = 0
    private var rows = 0
    private var width = 0f
    private var height = 0f
    private var white = FloatArray(0)
    private var red = FloatArray(0)
    private val waves = ArrayList<Wave>()

    private var points = FloatArray(0)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    var isActive = false
        private set

    fun resize(widthPx: Float, heightPx: Float) {
        width = widthPx / density
        height = heightPx / density
        pitch = (height / 18).coerceIn(15f, 22f)
        val c = max(0, (width / pitch).toInt())
        val r = max(0, (height / pitch).toInt())
        if (c == cols && r == rows) return
        cols = c
        rows = r
        white = FloatArray(c * r)
        red = FloatArray(c * r)
        points = FloatArray(c * r * 2)
    }

    fun clear() {
        waves.clear()
        stamp = null
        white.fill(0f)
        red.fill(0f)
        isActive = false
    }

    private fun dotX(c: Int) = (width - (cols - 1) * pitch) / 2 + c * pitch
    private fun dotY(r: Int) = (height - (rows - 1) * pitch) / 2 + r * pitch

    fun finger(xPx: Float, yPx: Float) {
        val x = xPx / density
        val y = yPx / density
        each(x, y, glow) { i, d ->
            val near = 1 - d / glow
            white[i] = max(white[i], near.pow(1.4f))
        }
        isActive = true
    }

    fun ring(xPx: Float, yPx: Float, reach: Float, isRed: Boolean) =
        add(Wave(xPx / density, yPx / density, 0f, 0f, 0f, reach, 420f, 0.9f, isRed))

    /** Rings over the whole pad, outward or inward. */
    fun burst(outward: Boolean) {
        val r = hypot(width, height) / 2 + BAND
        add(Wave(width / 2, height / 2, 0f, 0f, if (outward) 0f else r, if (outward) r else 0f, 620f, 1f, false))
    }

    /** A front moving the way the fingers went: -1, 0 or 1 on each axis. */
    fun sweep(dirX: Int, dirY: Int) {
        val half = (if (dirX != 0) width else height) / 2 + BAND
        add(Wave(width / 2, height / 2, dirX.toFloat(), dirY.toFloat(), -half, half, 480f, 1f, false))
    }

    fun level(n: Int) { base = BASE[n.coerceIn(BASE.indices)] }

    /** Shows an icon, one grid dot per icon dot, in the middle of the pad. */
    fun stamp(icon: DotGrid) {
        stamp = icon
        stampAge = 0f
        isActive = true
    }

    private fun add(w: Wave) {
        if (waves.size >= 6) waves.removeAt(0)
        waves += w
        isActive = true
    }

    fun step(ms: Float) {
        if (!isActive) return
        val keep = exp(-ms / FADE_MS)
        var lit = false
        for (i in white.indices) {
            white[i] = if (white[i] < DARK) 0f else white[i] * keep
            red[i] = if (red[i] < DARK) 0f else red[i] * keep
            if (white[i] > 0 || red[i] > 0) lit = true
        }
        stamp?.let { icon ->
            stampAge += ms
            val c0 = (cols - icon.width) / 2
            val r0 = (rows - icon.height) / 2
            icon.each { x, y ->
                if (c0 + x in 0 until cols && r0 + y in 0 until rows) red[(r0 + y) * cols + c0 + x] = 1f
            }
            if (stampAge > STAMP_MS) stamp = null
        }
        val it = waves.iterator()
        while (it.hasNext()) {
            val w = it.next()
            w.age += ms
            val t = w.age / w.ms
            if (t >= 1) it.remove() else light(w, t)
        }
        isActive = lit || waves.isNotEmpty() || stamp != null
    }

    private fun light(w: Wave, t: Float) {
        val eased = 1 - (1 - t) * (1 - t)
        val front = w.from + (w.to - w.from) * eased
        val strength = w.strength * (1 - t * t)
        val target = if (w.red) red else white
        for (r in 0 until rows) for (c in 0 until cols) {
            val dx = dotX(c) - w.x
            val dy = dotY(r) - w.y
            val at = if (w.dirX == 0f && w.dirY == 0f) hypot(dx, dy) else dx * w.dirX + dy * w.dirY
            val off = abs(at - front)
            if (off < BAND) {
                val i = r * cols + c
                target[i] = max(target[i], (1 - off / BAND) * strength)
            }
        }
    }

    private inline fun each(x: Float, y: Float, radius: Float, action: (Int, Float) -> Unit) {
        val c0 = ceil((x - radius - dotX(0)) / pitch).toInt().coerceAtLeast(0)
        val c1 = ((x + radius - dotX(0)) / pitch).toInt().coerceAtMost(cols - 1)
        val r0 = ceil((y - radius - dotY(0)) / pitch).toInt().coerceAtLeast(0)
        val r1 = ((y + radius - dotY(0)) / pitch).toInt().coerceAtMost(rows - 1)
        for (r in r0..r1) for (c in c0..c1) {
            val d = hypot(dotX(c) - x, dotY(r) - y)
            if (d < radius) action(r * cols + c, d)
        }
    }

    /** Brighter dots are bigger too. Dots of one level go out in one call. [dim] fades the resting grid. */
    fun draw(canvas: Canvas, dim: Float) {
        for (level in 0..LEVELS) {
            val v = level / LEVELS.toFloat()
            val rest = base * dim
            val a = rest + v * (1 - rest)
            if (a <= 0f) continue
            paint.strokeWidth = 2 * (1f + v * pitch * 0.27f) * density
            paint.color = if (held && level > 0) tint(v, a) else Color.argb((255 * a).toInt(), 255, 255, 255)
            batch(canvas, level) { i -> if (red[i] > white[i]) -1f else white[i] }
            if (level == 0) continue
            paint.color = tint(max(v, 0.6f), a)
            batch(canvas, level) { i -> if (red[i] > white[i]) red[i] else -1f }
        }
    }

    private fun tint(v: Float, a: Float) =
        Color.argb((255 * a).toInt(), (255 - 40 * v).toInt(), (255 - 230 * v).toInt(), (255 - 222 * v).toInt())

    private inline fun batch(canvas: Canvas, level: Int, value: (Int) -> Float) {
        var n = 0
        for (i in white.indices) {
            val v = value(i)
            if (v >= 0 && (if (v < DARK) 0 else ceil(v * LEVELS).toInt().coerceAtMost(LEVELS)) == level) {
                points[n++] = dotX(i % cols) * density
                points[n++] = dotY(i / cols) * density
            }
        }
        if (n > 0) canvas.drawPoints(points, 0, n, paint)
    }
}
