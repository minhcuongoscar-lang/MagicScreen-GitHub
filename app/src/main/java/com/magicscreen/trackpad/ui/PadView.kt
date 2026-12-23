package com.magicscreen.trackpad.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.magicscreen.trackpad.Prefs
import com.magicscreen.trackpad.R
import com.magicscreen.trackpad.gesture.Click
import com.magicscreen.trackpad.gesture.GestureEngine
import com.magicscreen.trackpad.gesture.Shortcut
import com.magicscreen.trackpad.gesture.Touch
import com.magicscreen.trackpad.hid.HostSystem
import com.magicscreen.trackpad.hid.QuickKey
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The trackpad: a faint grid of dots on black, the round button that holds the
 * click, a word saying what is happening, and a sidebar of quick keys. Slide up
 * from the button to lock it. Nothing is redrawn while nobody touches it, and
 * after two minutes all but the button goes black.
 */
class PadView(
    context: Context,
    private val prefs: Prefs,
    private val output: GestureEngine.Output,
    private val onKey: (QuickKey) -> Unit,
    private val onMenu: () -> Unit,
) : View(context) {

    private companion object {
        const val EDGE = 20f
        const val HIT_EXTRA = 18f
        const val LOCK_SLIDE = 40f
        const val MENU_ZONE = 56f
        const val BAR = 72f
        const val ICON = 25f
        const val KEY_SLIP = 10f
        const val RING_DOTS = 36
        const val TURN_MS = 6000f
        const val SAY_MS = 650L
        const val FADE_MS = 400f
        const val IDLE_MS = 6000L
        const val IDLE_DIM = 0.45f
        const val DARK_MS = 120_000L
        /** The button never gets dimmer than this: it shows that the app is alive. */
        const val BUTTON_DIM = 0.7f
        const val DRIFT_MS = 60_000L
    }

    private val density = resources.displayMetrics.density
    private val mmPerPxX = 25.4f / dpi(resources.displayMetrics.xdpi)
    private val mmPerPxY = 25.4f / dpi(resources.displayMetrics.ydpi)
    private val vibrator = context.getSystemService(Vibrator::class.java)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val hostText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.regular(context)
        textSize = 14 * density
    }
    private val sayText = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.dotted(context) }
    private val ringPath = Path()
    private var ringDots: DashPathEffect? = null
    private val field = DotField(density)

    var hostName = ""
        set(v) { field = v; invalidate() }
    /** A tap on the name. */
    var onHost: () -> Unit = {}

    // Touch state. The button is down while its finger is, or while it is locked.
    private var buttonFinger = -1
    private var buttonStartY = 0f
    private var locked = false
    private val held get() = buttonFinger != -1 || locked
    private var menuFinger = -1
    private var keyFinger = -1
    private var keyDown: QuickKey? = null
    /** [keyFinger] is on the device's name, not on a key. */
    private var nameDown = false
    private var keyX = 0f
    private var keyY = 0f
    private val fingersX = FloatArray(10)
    private val fingersY = FloatArray(10)
    private var fingerCount = 0
    private var blindTouch = false
    private var swipeY = 0f
    private var lastX = 0f
    private var lastY = 0f

    // Animation state
    private var animating = false
    private var frameTime = 0L
    private var press = 0f        // 0 released, 1 held
    private var turn = 0f         // degrees
    private var dim = 1f
    private var idle = false
    private var dark = false
    private val restingDim get() = if (held) 1f else if (dark) 0f else if (idle) IDLE_DIM else 1f
    private var word = ""
    private var wordAlpha = 0f
    private var wordUntil = 0L    // Long.MAX_VALUE: until something else is said
    private var drift = 0

    /** Passes everything on, and shows it on the pad. */
    private val shown = object : GestureEngine.Output by output {
        override fun move(dx: Int, dy: Int) {
            output.move(dx, dy)
            if (held && !locked && word != "Drag") say("Drag", stay = true)
        }

        override fun scroll(wheel: Int, pan: Int) {
            output.scroll(wheel, pan)
            if (fingerCount == 0) return // momentum
            val sign = if (prefs.naturalScroll) 1 else -1
            say(
                if (abs(wheel) >= abs(pan)) if (wheel * sign > 0) "Scroll ↑" else "Scroll ↓"
                else if (pan * sign < 0) "Scroll ←" else "Scroll →"
            )
        }

        override fun fingers(now: List<Touch>, pinch: Boolean) {
            output.fingers(now, pinch)
            if (now.isEmpty()) return
            val y = now.sumOf { it.y.toDouble() }.toFloat() / now.size
            if (pinch) say("Zoom") else if (now.size > 2) say("Swipe") else if (abs(y - swipeY) > 0.2f) say(if (y < swipeY) "Scroll ↑" else "Scroll ↓")
            if (abs(y - swipeY) > 0.2f) swipeY = y
        }

        override fun click(click: Click) {
            output.click(click)
            say(if (click == Click.LEFT) "Click" else "Right click")
            effect { ring(lastX, lastY, if (click == Click.LEFT) 90f else 150f, isRed = false) }
        }

        override fun pinch(counts: Int) {
            output.pinch(counts)
            say(if (counts > 0) "Zoom +" else "Zoom −")
        }

        override fun shortcut(shortcut: Shortcut) {
            output.shortcut(shortcut)
            fun name(mac: String, windows: String, android: String) = say(when (prefs.system) {
                HostSystem.MAC -> mac
                HostSystem.WINDOWS -> windows
                HostSystem.ANDROID -> android
            })
            when (shortcut) {
                Shortcut.NEXT_SPACE -> { name("Space →", "Desktop →", "Last app"); effect { sweep(-1, 0) } }
                Shortcut.PREVIOUS_SPACE -> { name("← Space", "← Desktop", "Last app"); effect { sweep(1, 0) } }
                Shortcut.MISSION_CONTROL -> { name("Mission", "Task view", "Recents"); effect { sweep(0, -1) } }
                Shortcut.APP_EXPOSE -> { name("Exposé", "Desktop", "Home"); effect { sweep(0, 1) } }
                Shortcut.APPS -> { name("Apps", "Start", "Home"); effect { burst(outward = false) } }
                Shortcut.SHOW_DESKTOP -> { name("Desktop", "Desktop", "Home"); effect { burst(outward = true) } }
                Shortcut.LOOK_UP -> {
                    name("Look up", "Search", "Search")
                    effect { ring(lastX, lastY, 150f, isRed = false) }
                }
                Shortcut.ZOOM_IN -> say("Zoom +")
                Shortcut.ZOOM_OUT -> say("Zoom −")
                Shortcut.BACK -> { say("← Back"); effect { sweep(1, 0) } }
                Shortcut.FORWARD -> { say("Forward →"); effect { sweep(-1, 0) } }
            }
        }
    }

    val engine = GestureEngine(shown, prefs)

    init {
        setBackgroundColor(Color.BLACK)
        contentDescription = context.getString(R.string.pad_label)
        isHapticFeedbackEnabled = false
    }

    /** Some phones report a wrong physical dpi: then use the nominal one. */
    private fun dpi(reported: Float): Float {
        val nominal = resources.displayMetrics.densityDpi.toFloat()
        return if (reported in nominal * 0.6f..nominal * 1.6f) reported else nominal
    }

    // ---- layout, in px ----

    private val cutout get() = rootWindowInsets?.displayCutout
    private val leftEdge get() = (cutout?.safeInsetLeft ?: 0).toFloat()

    /** Left edge of the sidebar, or of the camera cutout when there is no sidebar. */
    private val barLeft get() =
        width - (cutout?.safeInsetRight ?: 0) - if (keys.isEmpty()) 0f else BAR * density

    private val radius get() = (height * 0.31f).coerceIn(64 * density, 128 * density) / 2
    private val buttonX get() =
        if (prefs.buttonOnRight) barLeft - EDGE * density - radius else leftEdge + EDGE * density + radius
    private val buttonY get() = height - EDGE * density - radius
    private val menuX get() = barLeft - 38 * density
    private val menuY get() = 30 * density

    private val keys get() = prefs.shownKeys

    private fun keyAt(x: Float, y: Float): QuickKey? {
        val all = keys
        if (all.isEmpty() || x < barLeft) return null
        return all[(y / height * all.size).toInt().coerceIn(all.indices)]
    }

    private fun inMenu(x: Float, y: Float) =
        x < barLeft && x > barLeft - (MENU_ZONE + 12) * density && y < MENU_ZONE * density

    private val nameX get() = leftEdge + (EDGE + 23) * density
    private val nameEnd get() = nameX + hostText.measureText(hostName)

    private fun inName(x: Float, y: Float) =
        hostName.isNotEmpty() && x < nameEnd + 34 * density && y < MENU_ZONE * density

    // ---- touch ----

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        val id = e.getPointerId(i)
        var slipped = false
        var lifted = -1
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER) // every sample, not one per frame
                output.move(0, 0) // wakes the sleeping Bluetooth link before the finger moves
                press(e, i, id)
            }
            MotionEvent.ACTION_POINTER_DOWN -> press(e, i, id)
            MotionEvent.ACTION_MOVE -> {
                val b = e.findPointerIndex(buttonFinger)
                if (b >= 0 && !locked && buttonStartY - e.getY(b) > LOCK_SLIDE * density) lock()
                // A finger that slides away from its key meant to move the pointer.
                val k = e.findPointerIndex(keyFinger)
                if (k >= 0 && hypot(e.getX(k) - keyX, e.getY(k) - keyY) > KEY_SLIP * density) {
                    releaseKey()
                    slipped = true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                lifted = id
                if (e.flags and MotionEvent.FLAG_CANCELED != 0) engine.forbidTap()
                if (id == buttonFinger) {
                    buttonFinger = -1
                    if (!locked) hold(false)
                } else if (id == menuFinger) {
                    menuFinger = -1
                    if (inMenu(e.getX(i), e.getY(i))) onMenu()
                } else if (id == keyFinger) {
                    val key = keyDown
                    val name = nameDown
                    releaseKey()
                    if (name) {
                        if (e.flags and MotionEvent.FLAG_CANCELED == 0) onHost()
                    } else if (key != null && e.flags and MotionEvent.FLAG_CANCELED == 0) fire(key)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                reset()
                return true
            }
        }
        lastX = e.getX(i)
        lastY = e.getY(i)
        engine.touch(e.eventTime, (0 until e.pointerCount).mapNotNull { p ->
            val pid = e.getPointerId(p)
            if (pid == lifted || isControl(pid)) null
            else Touch(pid, e.getX(p) * mmPerPxX, e.getY(p) * mmPerPxY)
        })
        if (slipped || blindTouch) engine.forbidTap()
        blindTouch = false

        // Drawing comes after the engine has sent its reports, so it cannot delay them.
        val before = fingerCount
        fingerCount = 0
        for (p in 0 until min(e.pointerCount, fingersX.size)) {
            if (e.getPointerId(p) == lifted || isControl(e.getPointerId(p))) continue
            fingersX[fingerCount] = e.getX(p)
            fingersY[fingerCount++] = e.getY(p)
        }
        if (before > 0 && fingerCount == 0 && held && !locked) say("Hold", stay = true)
        wake()
        return true
    }

    private fun isControl(id: Int) = id == buttonFinger || id == menuFinger || id == keyFinger

    private fun press(e: MotionEvent, i: Int, id: Int) {
        val x = e.getX(i)
        val y = e.getY(i)
        // With two fingers already down this is one more finger of a swipe, not a press.
        if (buttonFinger == -1 && e.pointerCount <= 2 && hypot(x - buttonX, y - buttonY) <= radius + HIT_EXTRA * density) {
            buttonFinger = id
            buttonStartY = y
            if (locked) { // a tap on a locked button lets go
                locked = false
                hold(false)
            } else {
                hold(true)
            }
        } else if (dark) {
            // The keys and the menu are invisible: this touch only brings them back.
            blindTouch = x >= barLeft || inMenu(x, y) || inName(x, y)
        } else if (e.pointerCount == 1 && inMenu(x, y)) {
            menuFinger = id
        } else if (e.pointerCount == 1) { // with other fingers down it belongs to their gesture
            nameDown = inName(x, y)
            if (!nameDown) keyDown = keyAt(x, y) ?: return
            engine.stopCoast()
            keyFinger = id
            keyX = x
            keyY = y
            buzz(VibrationEffect.EFFECT_CLICK)
        }
    }

    private fun fire(key: QuickKey) {
        onKey(key)
        say(context.getString(key.label(prefs.system)))
        effect {
            stamp(Icons.of(key))
            ring(lastX, lastY, 130f, isRed = true)
        }
    }

    private fun releaseKey() {
        keyFinger = -1
        keyDown = null
        nameDown = false
    }

    private fun hold(down: Boolean) {
        engine.hold(down)
        field.held = down
        buzz(if (down) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK)
        say(if (down) "Hold" else "Drop", stay = down)
        effect { ring(buttonX, buttonY, if (down) 210f else 130f, isRed = down) }
    }

    private fun lock() {
        locked = true
        buzz(VibrationEffect.EFFECT_DOUBLE_CLICK)
        say("Locked", stay = true)
    }

    private fun buzz(effect: Int) {
        if (prefs.haptics) vibrator?.vibrate(VibrationEffect.createPredefined(effect))
    }

    /** Lets go of everything, for when the pad goes away mid-gesture. */
    fun reset() {
        buttonFinger = -1
        menuFinger = -1
        locked = false
        releaseKey()
        engine.cancel()
        fingerCount = 0
        field.held = false
        field.clear()
        word = ""
        wordAlpha = 0f
        startFrames() // lets the button fade back even when nothing was moving
    }

    // ---- animation ----

    private fun say(text: String, stay: Boolean = false) {
        word = text
        wordAlpha = 1f
        wordUntil = if (stay) Long.MAX_VALUE else SystemClock.uptimeMillis() + SAY_MS
        startFrames()
    }

    private inline fun effect(show: DotField.() -> Unit) {
        if (!prefs.dotEffects) return
        prepareField()
        field.show()
        startFrames()
    }

    private fun prepareField() {
        field.resize(barLeft, height.toFloat())
        field.level(prefs.dots)
    }

    private val goIdle = Runnable {
        idle = true
        startFrames()
    }

    private val goDark = Runnable {
        dark = true
        startFrames()
    }

    private fun wake() {
        idle = false
        dark = false
        removeCallbacks(goIdle)
        removeCallbacks(goDark)
        postDelayed(goIdle, IDLE_MS)
        postDelayed(goDark, DARK_MS)
        startFrames()
    }

    private fun startFrames() {
        if (animating) return
        animating = true
        frameTime = SystemClock.uptimeMillis()
        postOnAnimation(frame)
    }

    private val frame = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val ms = (now - frameTime).coerceIn(1, 50).toFloat()
            frameTime = now

            engine.tick(now)
            field.step(ms)
            if (prefs.dotEffects) for (n in 0 until fingerCount) field.finger(fingersX[n], fingersY[n])
            press = toward(press, if (held) 1f else 0f, ms / 110)
            dim = toward(dim, restingDim, ms / if (restingDim > dim) 200 else 800)
            if (held && !locked) turn = (turn + 360 * ms / TURN_MS) % 360
            if (now > wordUntil) wordAlpha = toward(wordAlpha, 0f, ms / FADE_MS)

            animating = isAttachedToWindow && (engine.isCoasting || field.isActive || fingerCount > 0 ||
                (held && !locked) || press != (if (held) 1f else 0f) ||
                dim != restingDim || (wordAlpha > 0 && wordUntil != Long.MAX_VALUE))
            if (animating) postOnAnimation(this)
            invalidate()
        }

        private fun toward(from: Float, to: Float, step: Float) =
            if (from < to) min(to, from + step) else max(to, from - step)
    }

    /** Moves everything a little every minute, so nothing burns in. */
    private val driftTask = object : Runnable {
        override fun run() {
            if (!held) drift = (drift + 1) % 8
            invalidate()
            postDelayed(this, DRIFT_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postDelayed(driftTask, DRIFT_MS)
        wake()
        post {
            say("Connected")
            effect { burst(outward = true) }
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(driftTask)
        removeCallbacks(goIdle)
        removeCallbacks(goDark)
        removeCallbacks(frame)
        animating = false
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
        ringPath.rewind()
        val ringRadius = radius * 0.96f
        ringPath.addCircle(0f, 0f, ringRadius, Path.Direction.CW)
        ringDots = DashPathEffect(floatArrayOf(0.01f, (2 * Math.PI * ringRadius / RING_DOTS).toFloat() - 0.01f), 0f)
        sayText.textSize = (height * 0.11f).coerceIn(24 * density, 46 * density)
    }

    // ---- drawing ----

    override fun onDraw(canvas: Canvas) {
        prepareField()
        val shift = (if (drift < 4) drift else 8 - drift) * density
        canvas.translate(-shift, -shift)
        field.draw(canvas, dim)
        drawTop(canvas)
        drawKeys(canvas)
        drawButton(canvas)
        if (wordAlpha > 0) drawWord(canvas)
    }

    private fun grey(level: Int, alpha: Float = dim) = Color.argb((255 * alpha).toInt(), level, level, level)

    private fun drawTop(canvas: Canvas) {
        val x = leftEdge + (EDGE + 8) * density
        fill.color = grey(255)
        canvas.drawCircle(x + 3 * density, menuY, 3 * density, fill)
        hostText.color = grey(if (nameDown) 255 else 0xA0)
        canvas.drawText(hostName, nameX, menuY - (hostText.ascent() + hostText.descent()) / 2, hostText)
        if (hostName.isNotEmpty()) { // an arrow: there is more here
            val a = nameEnd + 14 * density
            line.strokeWidth = 1.5f * density
            line.color = hostText.color
            canvas.drawLine(a - 4 * density, menuY - 2 * density, a, menuY + 2 * density, line)
            canvas.drawLine(a, menuY + 2 * density, a + 4 * density, menuY - 2 * density, line)
        }
        fill.color = grey(0xA0)
        for (n in -1..1) canvas.drawCircle(menuX + n * 7 * density, menuY, 2 * density, fill)
    }

    private fun drawKeys(canvas: Canvas) {
        val all = keys
        val rowHeight = height.toFloat() / max(1, all.size)
        val size = min(ICON * density, rowHeight * 0.68f)
        all.forEachIndexed { n, key ->
            fill.color = if (key == keyDown) RED else grey(0xA0)
            Icons.of(key).draw(canvas, barLeft + (BAR * density - size) / 2,
                rowHeight * (n + 0.5f) - size / 2, size / 11, fill)
        }
    }

    private fun drawButton(canvas: Canvas) {
        val unit = radius / 50 // the prototype draws it in a 100 x 100 box
        val alpha = max(max(dim, BUTTON_DIM), press)
        canvas.save()
        canvas.translate(buttonX, buttonY)

        // Black behind it, so the grid does not show through.
        fill.color = Color.BLACK
        canvas.drawCircle(0f, 0f, 52 * unit, fill)

        line.strokeWidth = 2.4f * unit
        line.color = if (held) RED else grey(0x8A, alpha)
        line.pathEffect = if (locked) null else ringDots
        canvas.save()
        canvas.rotate(turn)
        canvas.drawPath(ringPath, line)
        canvas.restore()
        line.pathEffect = null

        val cap = 40 * unit * (1 - 0.07f * press)
        fill.color = if (held) RED else grey(0x0D)
        canvas.drawCircle(0f, 0f, cap, fill)
        if (!held) {
            line.strokeWidth = unit
            line.color = grey(0x3A, alpha)
            canvas.drawCircle(0f, 0f, cap, line)
        }
        fill.color = grey(255, alpha)
        canvas.drawCircle(0f, 0f, 4 * unit * (1 + 0.7f * press), fill)
        if (press > 0) drawLock(canvas)
        canvas.restore()
    }

    /** Above the button while it is held: where to slide to lock it. */
    private fun drawLock(canvas: Canvas) {
        canvas.translate(0f, -radius - (34 - 10 * (1 - press)) * density)
        fill.color = if (locked) grey(255, press) else grey(0, press)
        canvas.drawCircle(0f, 0f, 20 * density, fill)
        line.strokeWidth = density
        line.color = grey(if (locked) 255 else 0x55, press)
        canvas.drawCircle(0f, 0f, 20 * density, line)
        line.strokeWidth = 1.6f * density
        line.color = grey(if (locked) 0 else 255, press)
        val d = density
        canvas.drawRoundRect(-6 * d, -1 * d, 6 * d, 7 * d, 1.5f * d, 1.5f * d, line)
        canvas.drawArc(-3 * d, -7 * d, 3 * d, -1 * d, 180f, 180f, false, line)
        canvas.drawLine(-3 * d, -4 * d, -3 * d, -1 * d, line)
        canvas.drawLine(3 * d, -4 * d, 3 * d, -1 * d, line)
    }

    private fun drawWord(canvas: Canvas) {
        sayText.color = grey(255, wordAlpha)
        val y = height - EDGE * density - sayText.descent() / 2
        if (prefs.buttonOnRight) {
            sayText.textAlign = Paint.Align.LEFT
            canvas.drawText(word, leftEdge + (EDGE + 8) * density, y, sayText)
        } else {
            sayText.textAlign = Paint.Align.RIGHT
            canvas.drawText(word, barLeft - (EDGE + 8) * density, y, sayText)
        }
    }
}
