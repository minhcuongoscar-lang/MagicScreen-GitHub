package com.magicscreen.trackpad.gesture

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/** One finger on the glass, in millimetres. */
data class Touch(val id: Int, val x: Float, val y: Float)

enum class Shortcut {
    MISSION_CONTROL, APP_EXPOSE, NEXT_SPACE, PREVIOUS_SPACE,
    APPS, SHOW_DESKTOP, ZOOM_IN, ZOOM_OUT, LOOK_UP, BACK, FORWARD,
}

/** Swiping between pages needs to know when fingers scroll sideways and when it is momentum. */
enum class Sideways { NONE, FINGERS, COAST }

enum class Click { LEFT, RIGHT }

/**
 * Turns finger positions into what a Mac trackpad would do. Pure Kotlin: times
 * are in ms, distances in mm, so it feels the same on every screen density.
 */
class GestureEngine(private val out: Output, private val settings: Settings) {

    interface Output {
        fun move(dx: Int, dy: Int)
        /** HID wheel / pan counts. */
        fun scroll(wheel: Int, pan: Int)
        fun click(click: Click)
        fun hold(down: Boolean)
        fun shortcut(shortcut: Shortcut)
        /** Zoom by e^([counts] / [PINCH_COUNTS_PER_E]), for the helper app on the Mac. */
        fun pinch(counts: Int)
        fun pinchEnd()
        /** For a device that sees a touchpad: these fingers swipe or pinch. Empty when they lift. */
        fun fingers(now: List<Touch>, pinch: Boolean) {}
        /** What the sideways scrolling that follows is, for the helper app on the Mac. */
        fun sideways(state: Sideways)
    }

    interface Settings {
        /** Content follows the fingers (assuming the Mac's own natural scrolling is on, its default). */
        val naturalScroll: Boolean
        val pointerSpeed: Float
        val scrollSpeed: Float
        val tapToClick: Boolean
        val momentum: Boolean
        /** The helper app runs on the Mac: real zoom instead of ⌘+ / ⌘−, and swiping between pages. */
        val macApp: Boolean
        /** Otherwise [macApp] does not count, and [pageSwipe] does. */
        val isMac: Boolean get() = true
        /** Two fingers sideways go back or forward instead of scrolling. */
        val pageSwipe: Boolean get() = false
        /** The other device sees a touchpad, and scrolls and zooms by itself. */
        val touchpad: Boolean get() = false
        /** A tap with three fingers is Back, as on Samsung's own touchpads, and no swipe closes what another one opened. */
        val androidSwipes: Boolean get() = false
    }

    private enum class Mode { UNDECIDED, MOVE, SCROLL, PAGE, PINCH, RAW, DONE }

    companion object {
        const val POINTER_COUNTS_PER_MM = 400f / 25.4f
        const val PINCH_COUNTS_PER_E = 1000f
        const val SCROLL_COUNTS_PER_MM = 199f / 25.4f

        private const val MOVE_SLOP = 0.3f
        private const val TAP_SLOP = 1.5f
        private const val TAP_MS = 250L
        /** After a finger lifts, the rest is probably lifting too: ignore it this long. */
        private const val LIFT_SETTLE_MS = 100L
        private const val SCROLL_START = 0.6f
        private const val PINCH_START = 3f
        private const val ZOOM_STEP = 1.2f
        private const val SWIPE_START = 8f
        private const val PAGE_START = 10f
        /** Early, so that a touchpad gets a swipe and not a jump. */
        private const val RAW_START = 2f
        /** By then two fingers that move unevenly are a swipe after all. */
        private const val APART_MAX = 5f
        private const val SPREAD_START = 5f
        /** Lets a late 4th finger land before a 3-finger swipe is decided. */
        private const val SWIPE_MIN_MS = 40L

        private const val VELOCITY_WINDOW_MS = 80L
        private const val COAST_TAU_MS = 400f
        private const val COAST_START = 0.04f // mm per ms
        private const val COAST_STOP = 0.008f
    }

    private var mode = Mode.UNDECIDED
    private var prev = emptyList<Touch>()
    private var prevTime = 0L
    private val starts = HashMap<Int, Touch>()
    private var startTime = 0L
    private var groupTime = 0L
    private var settleUntil = 0L
    private var maxFingers = 0
    private var tapPossible = false

    // Where the current set of fingers began, for deciding what they are doing.
    private var refX = 0f
    private var refY = 0f
    private var refSpread = 0f
    private var ref = emptyList<Touch>()
    private var rawPinch = false

    private var speed = 0f
    private var moveX = 0f
    private var moveY = 0f
    private var wheel = 0f
    private var pan = 0f
    private var lockX = false
    private var lockY = false

    private data class Step(val t: Long, val dx: Float, val dy: Float)
    private val steps = ArrayDeque<Step>()
    private var coastX = 0f
    private var coastY = 0f
    private var coastTime = 0L

    private var side = Sideways.NONE

    private val smoothPinch get() = !settings.isMac || settings.macApp
    private val macApp get() = settings.macApp && settings.isMac

    private var held = false
    /** The overlay our last gesture opened, so that the opposite gesture closes it like on a Mac. */
    private var overlay: Shortcut? = null

    val isCoasting get() = coastX != 0f || coastY != 0f

    /** The round on-screen button. Its finger must not be part of [touch]. */
    fun hold(down: Boolean) {
        if (down == held) return
        held = down
        tapPossible = false
        overlay = null
        stopCoast()
        out.hold(down)
    }

    /** All fingers currently down, after every change. */
    fun touch(t: Long, now: List<Touch>) {
        if (prev.isEmpty() && now.isEmpty()) return
        if (prev.isEmpty()) {
            mode = Mode.UNDECIDED
            starts.clear()
            startTime = t
            settleUntil = 0
            maxFingers = 0
            tapPossible = !held && !isCoasting // the tap that stops a coasting page is not a click
            moveX = 0f; moveY = 0f
        }
        val grew = now.any { n -> prev.none { it.id == n.id } }
        val shrank = prev.any { p -> now.none { it.id == p.id } }
        for (f in now) {
            val s = starts.getOrPut(f.id) { f }
            if (hypot(f.x - s.x, f.y - s.y) > TAP_SLOP) tapPossible = false
        }

        if (grew || shrank) {
            if (grew) stopCoast()
            if (mode == Mode.SCROLL && now.size < 2) startCoast(t)
            if (mode == Mode.SCROLL) {
                side(if (side != Sideways.NONE && isCoasting) Sideways.COAST else Sideways.NONE)
            }
            if (mode == Mode.PINCH) endPinch()
            if (mode == Mode.RAW) {
                out.fingers(emptyList(), rawPinch)
                if (shrank && prev.size > 2) mode = Mode.DONE // the fingers that lift last are no scroll
            }
            maxFingers = max(maxFingers, now.size)
            if (now.isEmpty()) {
                if (tapPossible && t - startTime <= TAP_MS) tap()
            } else {
                if (mode != Mode.DONE) mode = Mode.UNDECIDED
                if (shrank) settleUntil = t + LIFT_SETTLE_MS
                rebase(t, now)
            }
        } else if (mode != Mode.DONE) {
            if (t < settleUntil) {
                rebase(t, now)
            } else when (now.size) {
                1 -> one(t, now[0])
                2 -> two(t, now)
                else -> many(t, now)
            }
        }
        prev = now
        prevTime = t
    }

    /** The system took the touch away: forget it without clicking. */
    fun cancel() {
        if (mode == Mode.PINCH) endPinch()
        if (mode == Mode.RAW) out.fingers(emptyList(), rawPinch)
        prev = emptyList()
        tapPossible = false
        mode = Mode.UNDECIDED
        stopCoast()
        side(Sideways.NONE)
        hold(false)
    }

    fun forbidTap() { tapPossible = false }

    private fun tap() {
        when (maxFingers) {
            1 -> if (settings.tapToClick) click(Click.LEFT)
            2 -> click(Click.RIGHT)
            3 -> out.shortcut(if (settings.androidSwipes) Shortcut.BACK else Shortcut.LOOK_UP)
        }
    }

    private fun click(c: Click) {
        overlay = null
        out.click(c)
    }

    private fun rebase(t: Long, now: List<Touch>) {
        groupTime = t
        ref = now
        refX = centerX(now)
        refY = centerY(now)
        refSpread = spread(now)
        speed = 0f
        steps.clear()
    }

    private fun one(t: Long, f: Touch) {
        if (mode == Mode.UNDECIDED) {
            if (hypot(f.x - refX, f.y - refY) < MOVE_SLOP) return
            mode = Mode.MOVE
            stopCoast()
        }
        val p = prev[0]
        val dx = f.x - p.x
        val dy = f.y - p.y
        val dt = max(1L, t - prevTime).toFloat()
        speed += (hypot(dx, dy) / dt * 1000f - speed) * 0.6f
        val k = POINTER_COUNTS_PER_MM * settings.pointerSpeed * gain(speed)
        moveX += dx * k
        moveY += dy * k
        val ix = moveX.toInt()
        val iy = moveY.toInt()
        moveX -= ix
        moveY -= iy
        if (ix != 0 || iy != 0) out.move(ix, iy)
    }

    /**
     * Precise when slow, far when fast. [v] in mm/s. Fingers mostly move at 10 to 60 mm/s
     * (measured on an A34): a gain below 1 there feels like lag, not like precision.
     */
    private fun gain(v: Float): Float = 1.2f + (v / 195f).coerceAtMost(2f)

    private fun two(t: Long, now: List<Touch>) {
        val cx = centerX(now)
        val cy = centerY(now)
        val s = spread(now)
        if (mode == Mode.UNDECIDED) {
            val dx = cx - refX
            val dy = cy - refY
            val travel = hypot(dx, dy)
            // spread() is the mean distance to the centre: twice that is the gap between two fingers
            val gap = abs(s - refSpread) * 2
            val apart = settings.touchpad && !held && apart(now)
            if (gap > PINCH_START && gap > travel * (if (apart) 0.8f else 1.5f) && !held) {
                mode = Mode.PINCH
                if (smoothPinch) refSpread = s // zoom starts from here, without a jump
            } else if (travel > (if (apart) APART_MAX else SCROLL_START) && travel > gap * 0.7f) {
                mode = Mode.SCROLL
                lockX = abs(dx) < abs(dy) * 0.5f
                lockY = abs(dy) < abs(dx) * 0.5f
                wheel = 0f; pan = 0f
                if (macApp && lockY) side(Sideways.FINGERS)
                if (!settings.isMac && settings.pageSwipe && lockY && !held) mode = Mode.PAGE
            } else return
            if (settings.touchpad && !held && mode != Mode.PAGE) startRaw()
        }
        if (mode == Mode.PAGE) {
            val dx = cx - refX
            val dy = cy - refY
            if (abs(dy) > SCROLL_START * 3 && abs(dy) > abs(dx)) { // it was the start of a scroll
                mode = Mode.SCROLL
                lockX = true
                lockY = false
                if (settings.touchpad) startRaw()
            } else if (abs(dx) > PAGE_START) {
                out.shortcut(if (dx > 0) Shortcut.BACK else Shortcut.FORWARD)
                mode = Mode.DONE
            }
        }
        if (mode == Mode.RAW) {
            // Scroll speed and direction move the pair as a whole, so the gap stays what it is.
            val k = if (rawPinch) 0f else settings.scrollSpeed * (if (settings.naturalScroll) 1 else -1) - 1
            val dx = (cx - refX) * k
            val dy = (cy - refY) * k
            out.fingers(if (rawPinch) level(now) else now.map { it.copy(x = it.x + dx, y = it.y + dy) }, rawPinch)
        } else if (mode == Mode.SCROLL) {
            val dx = if (lockX) 0f else cx - centerX(prev)
            val dy = if (lockY) 0f else cy - centerY(prev)
            steps.addLast(Step(t, dx, dy))
            while (steps.first().t < t - VELOCITY_WINDOW_MS) steps.removeFirst()
            scroll(dx, dy)
        } else if (mode == Mode.PINCH && s > 0 && refSpread > 0 && smoothPinch) {
            val counts = (ln(s / refSpread) * PINCH_COUNTS_PER_E).toInt()
            if (counts != 0) {
                out.pinch(counts)
                refSpread *= exp(counts / PINCH_COUNTS_PER_E)
            }
        } else if (mode == Mode.PINCH && s > 0 && refSpread > 0) {
            val n = (ln(s / refSpread) / ln(ZOOM_STEP)).toInt()
            repeat(abs(n)) { out.shortcut(if (n > 0) Shortcut.ZOOM_IN else Shortcut.ZOOM_OUT) }
            refSpread *= ZOOM_STEP.pow(n)
        }
    }

    /** From where the fingers landed: the way so far tells the other side it is not a tap. */
    private fun startRaw() {
        rawPinch = mode == Mode.PINCH
        mode = Mode.RAW
        out.fingers(if (rawPinch) level(ref) else ref, rawPinch)
    }

    /**
     * The same gap, but opening evenly to both sides. Android takes a thumb that rests while
     * the other finger moves for a single finger, and then nothing zooms (measured on an A34).
     */
    private fun level(now: List<Touch>): List<Touch> {
        val half = spread(now)
        return listOf(Touch(now[0].id, refX - half, refY), Touch(now[1].id, refX + half, refY))
    }

    /** One of two fingers rests, or they part: this may become a pinch, so it is no swipe yet. */
    private fun apart(now: List<Touch>): Boolean {
        val (a, b) = now.mapIndexed { i, f -> f.x - ref[i].x to f.y - ref[i].y }
        val la = hypot(a.first, a.second)
        val lb = hypot(b.first, b.second)
        return minOf(la, lb) < max(la, lb) * 0.35f || a.first * b.first + a.second * b.second < 0
    }

    private fun endPinch() {
        if (smoothPinch) out.pinchEnd()
    }

    private fun scroll(dx: Float, dy: Float) {
        val k = SCROLL_COUNTS_PER_MM * settings.scrollSpeed * (if (settings.naturalScroll) 1 else -1)
        wheel -= dy * k
        pan += dx * k
        val iw = wheel.toInt()
        val ip = pan.toInt()
        wheel -= iw
        pan -= ip
        if (iw != 0 || ip != 0) out.scroll(iw, ip)
    }

    private fun many(t: Long, now: List<Touch>) {
        if (mode == Mode.RAW) return out.fingers(now, false)
        if (t - groupTime < SWIPE_MIN_MS) return
        val dx = centerX(now) - refX
        val dy = centerY(now) - refY
        val travel = hypot(dx, dy)
        val spread = spread(now) - refSpread
        val three = settings.androidSwipes && now.size == 3
        if (now.size >= 4 && abs(spread) > SPREAD_START && abs(spread) > travel) {
            if (spread > 0) toggle(Shortcut.SHOW_DESKTOP, closes = Shortcut.APPS)
            else toggle(Shortcut.APPS, closes = Shortcut.SHOW_DESKTOP)
        } else if (settings.touchpad && !held && travel > RAW_START && travel > abs(spread) * 1.5f &&
            (!three || abs(dy) > abs(dx) * 1.5f)) {
            startRaw() // it has its own gestures for these, but One UI has none for three sideways
            return out.fingers(now, false)
        } else if (travel > SWIPE_START && abs(dy) > abs(dx) * 1.5f) {
            if (settings.androidSwipes) out.shortcut(if (dy < 0) Shortcut.MISSION_CONTROL else Shortcut.APP_EXPOSE)
            else if (dy < 0) toggle(Shortcut.MISSION_CONTROL, closes = Shortcut.APP_EXPOSE)
            else toggle(Shortcut.APP_EXPOSE, closes = Shortcut.MISSION_CONTROL)
        } else if (travel > SWIPE_START && abs(dx) > abs(dy) * 1.5f) {
            out.shortcut(if (dx < 0) Shortcut.NEXT_SPACE else Shortcut.PREVIOUS_SPACE)
        } else return
        mode = Mode.DONE
    }

    /** These shortcuts close what they opened, so closing [closes] means sending it again. */
    private fun toggle(open: Shortcut, closes: Shortcut) {
        if (overlay == closes) {
            out.shortcut(closes)
            overlay = null
        } else {
            out.shortcut(open)
            overlay = if (overlay == open) null else open
        }
    }

    // ---- momentum ----

    private fun startCoast(t: Long) {
        if (!settings.momentum) return
        while (steps.isNotEmpty() && steps.first().t < t - VELOCITY_WINDOW_MS) steps.removeFirst()
        if (steps.size < 2) return
        val time = max(20L, t - steps.removeFirst().t) // the first step only marks the start
        val vx = steps.sumOf { it.dx.toDouble() }.toFloat() / time
        val vy = steps.sumOf { it.dy.toDouble() }.toFloat() / time
        if (hypot(vx, vy) < COAST_START) return
        coastX = vx
        coastY = vy
        coastTime = t
    }

    fun stopCoast() {
        coastX = 0f
        coastY = 0f
        if (side == Sideways.COAST) side(Sideways.NONE)
    }

    private fun side(state: Sideways) {
        if (state == side) return
        side = state
        out.sideways(state)
    }

    /** Call every frame while [isCoasting]. */
    fun tick(t: Long) {
        if (!isCoasting) return
        val dt = (t - coastTime).coerceIn(0, 50)
        coastTime = t
        val keep = exp(-dt / COAST_TAU_MS)
        val distance = COAST_TAU_MS * (1 - keep)
        scroll(coastX * distance, coastY * distance)
        coastX *= keep
        coastY *= keep
        if (hypot(coastX, coastY) < COAST_STOP) stopCoast()
    }

    private fun centerX(l: List<Touch>) = l.sumOf { it.x.toDouble() }.toFloat() / l.size
    private fun centerY(l: List<Touch>) = l.sumOf { it.y.toDouble() }.toFloat() / l.size
    private fun spread(l: List<Touch>): Float {
        val cx = centerX(l)
        val cy = centerY(l)
        return l.sumOf { hypot(it.x - cx, it.y - cy).toDouble() }.toFloat() / l.size
    }
}
