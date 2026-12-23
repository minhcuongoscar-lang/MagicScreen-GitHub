package com.magicscreen.trackpad

import android.app.Activity
import android.graphics.*
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.MotionEvent.*
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.magicscreen.trackpad.gesture.*
import com.magicscreen.trackpad.hid.*
import com.magicscreen.trackpad.ui.*
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.time.Duration
import java.util.Locale

/** Draws the pictures in the README from the real screens. They go to app/build/demo. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w832dp-h384dp-land-450dpi")
class DemoTest {
    private companion object {
        const val W = 2340
        const val H = 1080
        const val RED = 0xFFD71921.toInt()
        const val GREY = 0xFFA0A0A0.toInt()
    }

    private lateinit var activity: Activity
    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var pad: PadView
    private val d get() = activity.resources.displayMetrics.density
    private val button get() = PointF(80 * d, H - 80 * d)

    private val output = object : GestureEngine.Output {
        override fun move(dx: Int, dy: Int) {}
        override fun scroll(wheel: Int, pan: Int) {}
        override fun click(click: Click) {}
        override fun hold(down: Boolean) {}
        override fun pinch(counts: Int) {}
        override fun pinchEnd() {}
        override fun sideways(state: Sideways) {}
        override fun shortcut(shortcut: Shortcut) {}
    }

    @Before fun setUp() {
        // Frames follow the clock; otherwise the endless ring animation runs forever.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        prefs = Prefs(activity)
        newPad()
    }

    private fun newPad() {
        pad = PadView(activity, prefs, output, {}) {}
        pad.hostName = "MacBook Pro"
        root = FrameLayout(activity).apply { addView(pad) }
        activity.setContentView(root)
        lay(root)
        pass(3000)
    }

    /** In steps of a frame: one long step would draw only a single frame. */
    private fun pass(ms: Long) {
        for (n in 0 until (ms + 15) / 16) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
    }

    private fun lay(v: View) {
        v.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, W, H)
    }

    private fun shoot(v: View = root): Bitmap {
        lay(v)
        return Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    private fun send(action: Int, fingers: List<PointF>) {
        val props = fingers.mapIndexed { n, _ -> PointerProperties().apply { id = n; toolType = TOOL_TYPE_FINGER } }
        val coords = fingers.map { PointerCoords().apply { x = it.x; y = it.y; pressure = 1f } }
        pad.dispatchTouchEvent(MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, fingers.size,
            props.toTypedArray(), coords.toTypedArray(), 0, 0, 1f, 1f, 0, 0, 0x1002, 0))
    }

    private fun down(fingers: List<PointF>) = fingers.indices.forEach { n ->
        send(if (n == 0) ACTION_DOWN else ACTION_POINTER_DOWN or (n shl ACTION_POINTER_INDEX_SHIFT), fingers.take(n + 1))
    }

    /** Moves the fingers along [at], one step per frame. */
    private fun swipe(steps: Int, at: (Int) -> List<PointF>) {
        down(at(0))
        for (n in 1..steps) {
            pass(16)
            send(ACTION_MOVE, at(n))
        }
        pass(16)
    }

    private fun drag(): Bitmap {
        send(ACTION_DOWN, listOf(button))
        pass(900)
        fun at(n: Int) = listOf(button, PointF(900f + n * 22, 760f - n * 14))
        send(ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), at(0))
        for (n in 1..30) {
            pass(16)
            send(ACTION_MOVE, at(n))
        }
        pass(16)
        return shoot()
    }

    // ---- composing ----

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun page(name: String, w: Int, h: Int, draw: (Canvas) -> Unit) {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF0B0B0B.toInt())
        draw(c)
        File("build/demo").mkdirs()
        File("build/demo/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun Canvas.phone(shot: Bitmap, x: Float, y: Float, w: Float) {
        val h = w * H / W
        val r = h * 0.09f
        val bezel = h * 0.03f
        val at = RectF(x, y, x + w, y + h)
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        val outer = RectF(at).apply { inset(-bezel, -bezel) }
        drawRoundRect(outer, r + bezel, r + bezel, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = 0xFF4A4A4A.toInt()
        drawRoundRect(outer, r + bezel, r + bezel, paint)
        paint.style = Paint.Style.FILL
        save()
        clipPath(Path().apply { addRoundRect(at, r, r, Path.Direction.CW) })
        // Halved first when it gets small, so that the little dots survive.
        val small = if (w < W / 2) Bitmap.createScaledBitmap(shot, W / 2, H / 2, true) else shot
        paint.color = Color.WHITE
        drawBitmap(small, null, at, paint)
        restore()
    }

    private fun Canvas.text(s: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE,
                            face: Typeface = Fonts.regular(activity), align: Paint.Align = Paint.Align.LEFT) {
        paint.style = Paint.Style.FILL
        paint.typeface = face
        paint.textSize = size
        paint.textAlign = align
        paint.color = color
        drawText(s, x, y, paint)
    }

    private fun Canvas.title(s: String, x: Float, y: Float, size: Float) = text(s, x, y, size, face = Fonts.dotted(activity))

    // ---- pictures ----

    @Test fun hero() {
        val shot = drag()
        page("hero", 2400, 1480) { c ->
            c.title("Magic Screen", 120f, 230f, 190f)
            c.text("Your Android phone is now a trackpad for your Mac.", 128f, 350f, 52f, GREY)
            c.phone(shot, 250f, 480f, 1900f)
        }
    }

    @Test fun gestures() {
        val shots = ArrayList<Triple<Bitmap, String, String>>()
        swipe(22) { n -> listOf(PointF(950f, 820f - n * 20), PointF(1190f, 790f - n * 20)) }
        shots += Triple(shoot(), "Scroll", "two fingers, with momentum")
        newPad()
        swipe(26) { n -> listOf(PointF(860f + n * 16, 560f), PointF(1080f + n * 16, 500f), PointF(1300f + n * 16, 540f)) }
        shots += Triple(shoot(), "Switch Spaces", "three fingers sideways")
        newPad()
        swipe(24) { n ->
            val k = 0.45f + n * 0.03f
            listOf(-420f to 120f, -210f to -190f, 120f to -230f, 400f to 40f).map { (x, y) -> PointF(1080f + x * k, 560f + y * k) }
        }
        shots += Triple(shoot(), "Show desktop", "spread four fingers")
        newPad()
        send(ACTION_DOWN, listOf(button))
        for (n in 1..20) {
            pass(16)
            send(ACTION_MOVE, listOf(PointF(button.x, button.y - n * 8)))
        }
        pass(200)
        send(ACTION_UP, listOf(button))
        pass(1200)
        shots += Triple(shoot(), "Lock a drag", "hold the button, slide up")
        page("gestures", 2400, 1430) { c ->
            shots.forEachIndexed { n, (shot, name, how) ->
                val x = 100f + n % 2 * 1140
                val y = 70f + n / 2 * 690
                c.phone(shot, x, y, 1060f)
                c.text(name, x, y + 575, 46f, face = Fonts.medium(activity))
                c.text(how, x + 1060, y + 575, 40f, GREY, align = Paint.Align.RIGHT)
            }
        }
    }

    @Test fun oled() {
        fun black(b: Bitmap): Double {
            val px = IntArray(W * H).also { b.getPixels(it, 0, W, 0, 0, W, H) }
            return px.count { it and 0xFFFFFF == 0 } * 100.0 / px.size
        }
        val active = shoot()
        pass(8000)
        val idle = shoot()
        pass(125_000)
        val dark = shoot()
        val stages = listOf(Triple(active, "Ready", "faint dots on true black"),
            Triple(idle, "6 seconds idle", "everything dims"),
            Triple(dark, "2 minutes idle", "only the button stays lit"))
        assertTrue("${stages.map { black(it.first) }}", black(active) > 90 && black(dark) > black(active))
        page("oled", 2400, 1230) { c ->
            c.title("Black pixels are off", 100f, 190f, 130f)
            c.text("An OLED screen lights only the dots you see.", 106f, 270f, 46f, GREY)
            stages.forEachIndexed { n, (shot, name, what) ->
                val x = 100f + n * 760
                c.phone(shot, x, 400f, 680f)
                c.title(String.format(Locale.US, "%.1f%%", black(shot)), x, 890f, 120f)
                c.text("of the screen is off", x + 4, 950f, 38f, GREY)
                c.text(name, x + 4, 1060f, 46f, face = Fonts.medium(activity))
                c.text(what, x + 4, 1118f, 38f, GREY)
            }
        }
    }

    @Test fun quickKeys() {
        val key = PointF(2300f, H * 5.5f / 9) // the sixth of the nine default keys
        send(ACTION_DOWN, listOf(key))
        pass(60)
        send(ACTION_UP, listOf(key))
        pass(280)
        val shot = shoot()
        pass(1500)
        val panel = settingsPanel(activity, prefs, Host("MacBook Pro", ""), 0, {}, {}, {}) as ViewGroup
        root.addView(panel)
        lay(root)
        val heading = ArrayList<View>()
        panel.findViewsWithText(heading, "Quick keys", View.FIND_VIEWS_WITH_TEXT)
        (panel.getChildAt(0) as ViewGroup).getChildAt(1).scrollTo(0, heading.single().top)
        val chooser = shoot()
        page("quick-keys", 2400, 1680) { c ->
            c.title("Quick keys", 100f, 190f, 130f)
            c.text("One tap at the edge of the pad. Choose which ones to show.", 106f, 270f, 46f, GREY)
            c.phone(shot, 116f, 414f, 1080f)
            c.text("Tap a key and the grid draws its icon.", 116f, 980f, 38f, GREY)
            c.phone(chooser, 116f, 1045f, 1080f)
            c.text("Pick your keys in Settings.", 116f, 1611f, 38f, GREY)
            val all = QuickKey.entries.filter { it.on(HostSystem.MAC) != null }
            assertTrue(all.size == 12)
            all.forEachIndexed { n, k ->
                val x = 1460f + n % 2 * 440
                val y = 400f + n / 2 * 180
                paint.color = 0xFF1B1B1B.toInt()
                c.drawRoundRect(x, y, x + 420, y + 160, 44f, 44f, paint)
                paint.color = if (k == QuickKey.SHOT_AREA) RED else Color.WHITE
                Icons.of(k).draw(c, x + 34, y + 42, 76f / 11, paint)
                c.text(activity.getString(k.label(HostSystem.MAC)), x + 146, y + 72, 38f, face = Fonts.medium(activity))
                c.text(shortcut(k), x + 146, y + 122, 36f, GREY)
            }
        }
    }

    private fun shortcut(k: QuickKey) = listOf(1 to "⌃", 2 to "⇧", 8 to "⌘")
        .filter { k.on(HostSystem.MAC)!!.modifiers and it.first != 0 }.joinToString("") { it.second } + when (val key = k.on(HostSystem.MAC)!!.key) {
            in 0x04..0x1D -> ('A' + (key - 0x04)).toString()
            in 0x1E..0x26 -> ('1' + (key - 0x1E)).toString()
            0x29 -> "esc"
            0x2B -> "Tab"
            0x2C -> "Space"
            else -> error("no name for $key")
        }

    @Test fun settings() {
        root.addView(settingsPanel(activity, prefs, Host("MacBook Pro", ""), 0, {}, {}, {}))
        val panel = shoot()
        val home = shoot(homeScreen(activity, LinkState.Ready, listOf(Host("MacBook Pro", "00")), object : HomeActions {
            override fun pair() {}
            override fun retry() {}
            override fun turnOn() {}
            override fun askPermission() {}
            override fun connect(host: Host) {}
            override fun openSettings() {}
        }))
        root.removeViewAt(1)
        val mac = Host("MacBook Pro", "00")
        root.addView(devicesPanel(activity, listOf(mac, Host("Office PC", "01"), Host("Galaxy Tab", "02")), mac, 0, {}, {}, {}))
        val devices = shoot()
        page("switch", 2400, 1100) { c ->
            c.title("Switch devices", 100f, 190f, 130f)
            c.text("Tap the name,", 106f, 520f, 60f)
            c.text("pick another one.", 106f, 600f, 60f)
            c.text("Mac, Windows or Android", 106f, 730f, 44f, GREY)
            c.text("is remembered for each.", 106f, 790f, 44f, GREY)
            c.phone(devices, 760f, 300f, 1530f)
        }
        page("screens", 2400, 720) { c ->
            c.phone(home, 100f, 70f, 1060f)
            c.phone(panel, 1240f, 70f, 1060f)
            c.text("Connect", 100f, 645f, 46f, face = Fonts.medium(activity))
            c.text("Settings", 1240f, 645f, 46f, face = Fonts.medium(activity))
        }
    }
}
