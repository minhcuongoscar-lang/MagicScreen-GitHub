package com.magicscreen.trackpad

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.MotionEvent.*
import android.view.View
import com.magicscreen.trackpad.gesture.*
import com.magicscreen.trackpad.hid.*
import com.magicscreen.trackpad.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Galaxy A34 in landscape (2340 x 1080). Screenshots go to app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w832dp-h384dp-land-450dpi")
class ScreenTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).get()
        .apply { setTheme(R.style.Theme_MagicScreen) }
    private val prefs = Prefs(activity)
    private val log = mutableListOf<Any>()
    private var moved = 0
    private val output = object : GestureEngine.Output {
        override fun move(dx: Int, dy: Int) { moved += dx }
        override fun scroll(wheel: Int, pan: Int) { log += "scroll" }
        override fun click(click: Click) { log += click }
        override fun hold(down: Boolean) { log += if (down) "down" else "up" }
        override fun pinch(counts: Int) { log += "pinch" }
        override fun pinchEnd() {}
        override fun sideways(state: Sideways) {}
        override fun shortcut(shortcut: Shortcut) { log += shortcut }
    }

    private fun shoot(v: View, name: String): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 2340, 1080)
        val b = Bitmap.createBitmap(2340, 1080, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/screens").mkdirs()
        File("build/screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }

    private val actions = object : HomeActions {
        override fun pair() {}
        override fun retry() {}
        override fun turnOn() {}
        override fun askPermission() {}
        override fun connect(host: Host) { log += host }
        override fun openSettings() {}
    }

    @Test fun screens() {
        val mac = Host("MacBook Pro", "00")
        shoot(homeScreen(activity, LinkState.Ready, listOf(mac, Host("Galaxy Buds", "01")), actions), "home")
        shoot(homeScreen(activity, null, emptyList(), actions), "permission")
        prefs.momentum = false // to see a switch that is off
        fun panel() = settingsPanel(activity, prefs, mac, 0, {}, {}, {}) as android.view.ViewGroup
        shoot(panel(), "settings")
        val panel = panel()
        shoot(panel, "settings-keys")
        ((panel.getChildAt(0) as android.view.ViewGroup).getChildAt(1)).scrollTo(0, 1500)
        shoot(panel, "settings-keys")
    }

    @Test fun padIsBlack() {
        val pad = PadView(activity, prefs, output, { log += it }) {}
        pad.hostName = "MacBook Pro"
        shoot(pad, "pad")
        prefs.dots = 0
        val b = shoot(pad, "pad-dark")
        val px = IntArray(2340 * 1080).also { b.getPixels(it, 0, 2340, 0, 0, 2340, 1080) }
        val black = px.count { it == Color.BLACK } * 100.0 / px.size
        assertTrue("$black% black", black > 95)
    }

    private fun event(time: Long, action: Int, vararg p: Triple<Int, Float, Float>): MotionEvent {
        val props = p.map { PointerProperties().apply { id = it.first; toolType = TOOL_TYPE_FINGER } }
        val coords = p.map { PointerCoords().apply { x = it.second; y = it.third; pressure = 1f } }
        return obtain(0, time, action, p.size, props.toTypedArray(), coords.toTypedArray(), 0, 0, 1f, 1f, 0, 0, 0x1002, 0)
    }

    @Test fun holdingTheButtonAndMovingAnotherFingerDrags() {
        val pad = PadView(activity, prefs, output, { log += it }) { log += "menu" }
        shoot(pad, "pad")
        val d = activity.resources.displayMetrics.density
        val button = Triple(0, 80 * d, 1080 - 80 * d)
        val second = 1 shl ACTION_POINTER_INDEX_SHIFT
        pad.dispatchTouchEvent(event(0, ACTION_DOWN, button))
        shoot(pad, "pad-pressed")
        pad.dispatchTouchEvent(event(50, ACTION_POINTER_DOWN or second, button, Triple(1, 800f, 500f)))
        for (i in 1..20) pad.dispatchTouchEvent(event(50 + i * 8L, ACTION_MOVE, button, Triple(1, 800f + i * 15, 500f)))
        pad.dispatchTouchEvent(event(300, ACTION_POINTER_UP or second, button, Triple(1, 1100f, 500f)))
        assertEquals(listOf<Any>("down"), log)
        pad.dispatchTouchEvent(event(350, ACTION_UP, button))
        assertEquals(listOf<Any>("down", "up"), log)
        assertTrue("$moved", moved > 200)
        // the dots open the settings, and do not click
        val dots = Triple(0, 2340 - (72 + 38) * d, 30 * d)
        pad.dispatchTouchEvent(event(1000, ACTION_DOWN, dots))
        pad.dispatchTouchEvent(event(1050, ACTION_UP, dots))
        assertEquals("menu", log.last())
        assertEquals(3, log.size)
    }

    @Test fun iconsAreElevenByEleven() {
        for (k in QuickKey.entries) assertEquals("$k", 11 to 11, Icons.of(k).run { width to height })
    }

    @Test fun sidebarKeys() {
        val pad = PadView(activity, prefs, output, { log += it }) {}
        shoot(pad, "pad")
        val top = Triple(0, 2300f, 40f)
        pad.dispatchTouchEvent(event(0, ACTION_DOWN, top))
        pad.dispatchTouchEvent(event(60, ACTION_UP, top))
        val bottom = Triple(0, 2300f, 1050f)
        pad.dispatchTouchEvent(event(500, ACTION_DOWN, bottom))
        pad.dispatchTouchEvent(event(560, ACTION_UP, bottom))
        assertEquals(listOf<Any>(QuickKey.COPY, QuickKey.ESC), log)
        // sliding off a key moves the pointer instead, without a click
        log.clear()
        pad.dispatchTouchEvent(event(1000, ACTION_DOWN, top))
        for (n in 1..20) pad.dispatchTouchEvent(event(1000 + n * 8L, ACTION_MOVE, Triple(0, 2300f - n * 20, 40f)))
        pad.dispatchTouchEvent(event(1170, ACTION_UP, Triple(0, 1900f, 40f)))
        assertTrue("$log", log.isEmpty()); assertTrue(moved < -100)
        prefs.quickKeys = emptySet()
        pad.dispatchTouchEvent(event(2000, ACTION_DOWN, Triple(0, 2300f, 500f)))
        pad.dispatchTouchEvent(event(2060, ACTION_UP, Triple(0, 2300f, 500f)))
        assertEquals(listOf<Any>(Click.LEFT), log)
    }

    @Test fun dotsLightUpAndGoDarkAgain() {
        val d = activity.resources.displayMetrics.density
        val b = Bitmap.createBitmap(2340, 1080, Bitmap.Config.ARGB_8888)
        val c = Canvas(b).apply { drawColor(Color.BLACK) }
        val f = DotField(d)
        f.resize(2340f, 1080f)
        assertFalse(f.isActive)
        f.sweep(-1, 0); f.ring(1900f, 800f, 190f, isRed = true)
        repeat(18) { f.step(8f); f.finger(500f + it * 18, 700f - it * 12) }
        f.level(3)
        f.stamp(Icons.of(QuickKey.CUT)); f.step(8f)
        f.draw(c, 1f)
        File("build/screens/dots.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(b.getPixel(0, 0) == Color.BLACK)
        repeat(200) { f.step(8f) }
        assertFalse(f.isActive)
    }

    @Test fun slidingUpLocksTheButtonAndATapLetsGo() {
        val pad = PadView(activity, prefs, output, { log += it }) {}
        shoot(pad, "pad")
        val d = activity.resources.displayMetrics.density
        fun button(up: Float) = Triple(0, 80 * d, 1080 - (80 + up) * d)
        pad.dispatchTouchEvent(event(0, ACTION_DOWN, button(0f)))
        pad.dispatchTouchEvent(event(50, ACTION_MOVE, button(60f)))
        pad.dispatchTouchEvent(event(90, ACTION_UP, button(60f)))
        assertEquals(listOf<Any>("down"), log)
        shoot(pad, "pad-locked")
        pad.dispatchTouchEvent(event(500, ACTION_DOWN, Triple(0, 900f, 500f)))
        for (n in 1..20) pad.dispatchTouchEvent(event(500 + n * 8L, ACTION_MOVE, Triple(0, 900f + n * 15, 500f)))
        pad.dispatchTouchEvent(event(670, ACTION_UP, Triple(0, 1200f, 500f)))
        assertTrue(moved > 200)
        assertEquals(listOf<Any>("down"), log)
        pad.dispatchTouchEvent(event(1000, ACTION_DOWN, button(0f)))
        pad.dispatchTouchEvent(event(1050, ACTION_UP, button(0f)))
        assertEquals(listOf<Any>("down", "up"), log)
    }

    @Test fun goesBlackAfterTwoMinutesAndTheFirstTouchPressesNothingHidden() {
        val pad = PadView(activity, prefs, output, { log += it }) { log += "menu" }
        org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get().setContentView(pad)
        assertTrue(pad.isAttachedToWindow)
        fun pass(seconds: Long) = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofSeconds(seconds))
        val d = activity.resources.displayMetrics.density
        fun lit(b: Bitmap, fromX: Int) = (fromX until 2340 step 2).sumOf { x ->
            (0 until 1080 step 2).count { y -> b.getPixel(x, y) and 0xFFFFFF != 0 }
        }
        pass(100)
        assertTrue(lit(shoot(pad, "pad-idle"), 1000) > 0)
        pass(30)
        val black = shoot(pad, "pad-black")
        assertEquals(0, lit(black, (180 * d).toInt()))
        assertTrue(lit(black, 0) > 100) // the button

        for (at in listOf(Triple(0, 2300f, 40f), Triple(0, 2340 - (72 + 38) * d, 30 * d))) {
            val t = android.os.SystemClock.uptimeMillis()
            pad.dispatchTouchEvent(event(t, ACTION_DOWN, at))
            pad.dispatchTouchEvent(event(t + 60, ACTION_UP, at))
            assertTrue("$log", log.isEmpty())
            pass(1)
            assertTrue(lit(shoot(pad, "pad-back"), 1000) > 0)
            pass(130)
        }
        pass(1)
        val t = android.os.SystemClock.uptimeMillis()
        val key = Triple(0, 2300f, 40f)
        for (n in 0..1) { // the second tap is a normal one
            pad.dispatchTouchEvent(event(t + n * 500, ACTION_DOWN, key))
            pad.dispatchTouchEvent(event(t + n * 500 + 60, ACTION_UP, key))
        }
        assertEquals(listOf<Any>(QuickKey.COPY), log)
    }

    @Test fun theSystemIsRememberedForEachDevice() {
        prefs.chooseSystem(HostSystem.WINDOWS) // nothing connected yet: nothing to remember it for
        assertTrue(prefs.isMac)
        prefs.lastHost = "PC"
        prefs.chooseSystem(HostSystem.WINDOWS)
        prefs.lastHost = "TAB"
        assertTrue(prefs.isMac && !prefs.hasChosenSystem())
        prefs.chooseSystem(HostSystem.ANDROID)
        assertFalse(QuickKey.SHOT_AREA in prefs.shownKeys)
        assertTrue(QuickKey.SHOT_AREA in prefs.quickKeys)
        prefs.lastHost = "PC"
        assertTrue(QuickKey.SHOT_AREA in prefs.shownKeys)
        assertEquals(HostSystem.WINDOWS, Prefs(activity).system)
        prefs.lastHost = "TAB"
        val panel = settingsPanel(activity, prefs, Host("Tab S11", "TAB"), 0, {}, {}, {}) as android.view.ViewGroup
        shoot(panel, "settings-android")
        ((panel.getChildAt(0) as android.view.ViewGroup).getChildAt(1)).scrollTo(0, 1100)
        shoot(panel, "settings-android-keys")
    }

    @Test fun tappingTheNameOpensTheDevicesButSlidingFromItMoves() {
        val pad = PadView(activity, prefs, output, { log += it }) { log += "menu" }
        pad.hostName = "MacBook Pro"
        pad.onHost = { log += "devices" }
        shoot(pad, "pad")
        val d = activity.resources.displayMetrics.density
        fun at(dx: Float) = Triple(0, 80 * d + dx, 30 * d)
        pad.dispatchTouchEvent(event(0, ACTION_DOWN, at(0f)))
        pad.dispatchTouchEvent(event(60, ACTION_UP, at(0f)))
        assertEquals(listOf<Any>("devices"), log)
        log.clear()
        pad.dispatchTouchEvent(event(1000, ACTION_DOWN, at(0f)))
        for (n in 1..20) pad.dispatchTouchEvent(event(1000 + n * 8L, ACTION_MOVE, at(n * 15f)))
        pad.dispatchTouchEvent(event(1200, ACTION_UP, at(300f)))
        assertTrue("$log", log.isEmpty())
        assertTrue("$moved", moved > 100)
    }

    @Test fun devicesPanelPicksAnotherDevice() {
        val mac = Host("MacBook Pro", "1")
        val pc = Host("Office PC", "2")
        val panel = devicesPanel(activity, listOf(mac, pc), mac, 0, { log += it }, { log += "pair" }, { log += "done" })
        shoot(panel, "devices")
        fun tap(name: String) {
            val found = ArrayList<View>()
            panel.findViewsWithText(found, name, View.FIND_VIEWS_WITH_TEXT)
            (found.single().parent as View).performClick()
        }
        tap("Office PC"); tap("MacBook Pro"); tap(activity.getString(R.string.pair))
        assertEquals(listOf(pc, mac, "pair"), log)
    }

    @Test fun thePhoneIsATouchpadOnceThereIsAnAndroidDevice() {
        val p = Prefs(activity)
        assertEquals(false, p.wantsTouchpad())
        p.chooseSystem("MAC", HostSystem.MAC)
        assertEquals(false, p.wantsTouchpad())
        p.chooseSystem("TAB", HostSystem.ANDROID)
        assertEquals(true, p.wantsTouchpad())
        p.setTouchpad("TAB", true)
        assertEquals(true, p.wantsTouchpad())
    }

    @Test fun settingsAreKeptForEachDevice() {
        val store = activity.getSharedPreferences("settings", 0)
        store.edit().putFloat("pointerSpeed", 1.58f).putStringSet("quickKeys", setOf("COPY")).commit() // an older version
        val p = Prefs(activity)
        p.lastHost = "A"
        assertEquals(1.58f, p.pointerSpeed)
        p.pointerSpeed = 2f; p.naturalScroll = false; p.quickKeys = setOf(QuickKey.CUT); p.dots = 5
        p.lastHost = "B"
        p.chooseSystem(HostSystem.ANDROID)
        assertEquals(1.58f, p.pointerSpeed)
        assertTrue(p.naturalScroll)
        assertEquals(listOf(QuickKey.BACK, QuickKey.COPY), p.shownKeys)
        assertEquals(5, p.dots) // for the phone
        p.lastHost = "A"
        assertEquals(2f, p.pointerSpeed); assertFalse(p.naturalScroll)
        assertEquals(listOf(QuickKey.CUT), Prefs(activity).shownKeys)
    }

    @Test fun askingForTheTouchpadDoesNotOverruleTheUser() {
        prefs.chooseSystem("PC", HostSystem.WINDOWS)
        prefs.sawTouchpad("PC")
        assertEquals(HostSystem.WINDOWS, prefs.systemOf("PC"))
        assertFalse(prefs.hasTouchpad("PC"))
        prefs.sawTouchpad("TAB")
        assertEquals(HostSystem.ANDROID, prefs.systemOf("TAB"))
        assertTrue(prefs.hasTouchpad("TAB"))
    }

    @Test fun onlyAnAndroidDevicePairedWithATouchpadHasOne() {
        prefs.lastHost = "TAB"
        prefs.chooseSystem("TAB", HostSystem.ANDROID)
        assertFalse(prefs.touchpad)
        prefs.setTouchpad("TAB", true)
        assertTrue(prefs.touchpad && prefs.androidSwipes && !prefs.pageSwipe)
        prefs.setTouchpad("MAC", true)
        assertFalse(prefs.hasTouchpad("MAC"))
        val panel = settingsPanel(activity, prefs, Host("Tab S11", "TAB"), 0, {}, {}, {}) as android.view.ViewGroup
        shoot(panel, "settings-touchpad")
    }

    @Test fun sliderFollowsTheFingerAndHoldsTheMiddle() {
        val got = mutableListOf<Int>()
        val s = Slider(activity, 50) { got += it }
        s.layout(0, 0, 1000, 150)
        s.dispatchTouchEvent(event(0, ACTION_DOWN, Triple(0, 500f, 70f)))
        s.dispatchTouchEvent(event(20, ACTION_MOVE, Triple(0, 505f, 120f))) // scrolling the panel
        assertTrue(got.isEmpty())
        s.dispatchTouchEvent(event(40, ACTION_MOVE, Triple(0, 700f, 70f)))
        s.dispatchTouchEvent(event(60, ACTION_MOVE, Triple(0, 2000f, 70f)))
        s.dispatchTouchEvent(event(80, ACTION_UP, Triple(0, 515f, 70f)))
        assertTrue("$got", got[0] in 65..80)
        assertEquals(listOf(100, 50), got.drop(1))
        for (p in 0..100) assertEquals(p, speedToPercent(percentToSpeed(p)))
        assertEquals(1f, percentToSpeed(50))
    }

    @Test fun pairingAsksForTheSystem() {
        val panel = pairPanel(activity, 0, { log += it }, { log += "done" })
        shoot(panel, "pair")
        val found = ArrayList<View>()
        panel.findViewsWithText(found, "Android", View.FIND_VIEWS_WITH_TEXT)
        (found.first { (it as android.widget.TextView).text == "Android" }.parent as View).performClick()
        assertEquals(listOf<Any>(HostSystem.ANDROID), log)
    }

    @Test fun pairingAgainIsExplained() {
        val panel = pairAgainPanel(activity, Host("Tab S11", "TAB"), 0, { log += "pair" }, { log += "done" })
        shoot(panel, "pair-again")
        for (id in listOf(R.string.again_ready, R.string.not_now)) {
            val found = ArrayList<View>()
            panel.findViewsWithText(found, activity.getString(id, "Tab S11"), View.FIND_VIEWS_WITH_TEXT)
            (found.single().parent as View).performClick()
        }
        assertEquals(listOf<Any>("pair", "done"), log)
    }
}
