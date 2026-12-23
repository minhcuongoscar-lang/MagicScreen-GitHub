package com.magicscreen.trackpad

import com.magicscreen.trackpad.gesture.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GestureEngineTest {
    private class Cfg : GestureEngine.Settings {
        override var naturalScroll = true
        override var pointerSpeed = 1f
        override var scrollSpeed = 1f
        override var tapToClick = true
        override var momentum = true
        override var macApp = false
        override var isMac = true
        override var pageSwipe = true
        override var touchpad = false
        override var androidSwipes = false
    }

    private class Out : GestureEngine.Output {
        var x = 0; var y = 0; var wheel = 0; var pan = 0
        val events = mutableListOf<Any>()
        override fun move(dx: Int, dy: Int) { x += dx; y += dy }
        override fun scroll(wheel: Int, pan: Int) { this.wheel += wheel; this.pan += pan }
        override fun click(click: Click) { events += click }
        override fun hold(down: Boolean) { events += if (down) "down" else "up" }
        override fun shortcut(shortcut: Shortcut) { events += shortcut }
        override fun pinch(counts: Int) { events += counts }
        override fun pinchEnd() { events += "end" }
        override fun sideways(state: Sideways) { events += state }
        val raw = mutableListOf<List<Touch>>()
        override fun fingers(now: List<Touch>, pinch: Boolean) { raw += now; if (now.isEmpty()) events += if (pinch) "pinched" else "swiped" }
        val still get() = x == 0 && y == 0 && wheel == 0 && pan == 0
    }

    private val cfg = Cfg()
    private val out = Out()
    private val e = GestureEngine(out, cfg)
    private var t = 1000L

    private fun fingers(n: Int) = List(n) { Touch(it, 40f + it * 15, 35f + (it % 2) * 5) }

    /** Fingers land 10 ms apart, move together over [ms], lift 10 ms apart. */
    private fun swipe(n: Int, dx: Float, dy: Float, ms: Long = 160) =
        drag(fingers(n), ms) { f, p -> f.copy(x = f.x + dx * p, y = f.y + dy * p) }

    private fun drag(start: List<Touch>, ms: Long = 160, at: (Touch, Float) -> Touch) {
        for (i in 1..start.size) { e.touch(t, start.take(i)); t += 10 }
        var now = start
        for (s in 1..(ms / 8).toInt()) {
            now = start.map { at(it, s * 8f / ms) }
            e.touch(t, now); t += 8
        }
        while (now.isNotEmpty()) { now = now.dropLast(1); e.touch(t, now); t += 10 }
    }

    /** Pinch: every finger moves [mm] away from the common centre. */
    private fun spread(n: Int, mm: Float) {
        val f = fingers(n)
        val cx = f.map { it.x }.average().toFloat(); val cy = f.map { it.y }.average().toFloat()
        drag(f) { a, p ->
            val d = kotlin.math.hypot(a.x - cx, a.y - cy)
            a.copy(x = a.x + (a.x - cx) / d * mm * p, y = a.y + (a.y - cy) / d * mm * p)
        }
    }

    @Test fun taps() {
        swipe(1, 0f, 0f, 40); swipe(2, 0f, 0f, 40); swipe(3, 0f, 0f, 40)
        assertEquals(listOf(Click.LEFT, Click.RIGHT, Shortcut.LOOK_UP), out.events)
        assertTrue(out.still)
    }

    @Test fun tapToClickOffKeepsRightClick() {
        cfg.tapToClick = false
        swipe(1, 0f, 0f, 40); swipe(2, 0f, 0f, 40)
        assertEquals(listOf<Any>(Click.RIGHT), out.events)
    }

    @Test fun longPressIsNotATap() { swipe(1, 0f, 0f, 400); assertTrue(out.events.isEmpty()) }

    @Test fun oneFingerMoves() {
        swipe(1, 20f, -10f)
        assertTrue(out.x > 200 && out.y < -100)
        assertTrue(out.events.isEmpty()); assertEquals(0, out.wheel)
    }

    @Test fun fastMovesGoFurther() {
        swipe(1, 20f, 0f, 1600); val slow = out.x; out.x = 0
        swipe(1, 20f, 0f, 80)
        assertTrue("${out.x} vs $slow", out.x > slow * 1.4)
    }

    @Test fun naturalAndReversedScroll() {
        cfg.momentum = false
        swipe(2, 0f, -20f); assertTrue("${out.wheel}", out.wheel in 130..160)
        assertEquals(0, out.x); assertEquals(0, out.pan)
        val natural = out.wheel; out.wheel = 0
        cfg.naturalScroll = false
        swipe(2, 0f, -20f); assertEquals(-natural.toFloat(), out.wheel.toFloat(), 2f)
        cfg.naturalScroll = true
        swipe(2, 20f, 0f); assertTrue(out.pan > 100)
        assertTrue(out.events.isEmpty())
    }

    @Test fun flickCoastsAndATouchStopsItWithoutClicking() {
        swipe(2, 0f, -25f, 80)
        assertTrue(e.isCoasting)
        val before = out.wheel
        repeat(10) { t += 8; e.tick(t) }
        assertTrue(out.wheel > before)
        swipe(1, 0f, 0f, 40)
        assertFalse(e.isCoasting); assertTrue(out.events.isEmpty())
    }

    @Test fun coastEnds() {
        swipe(2, 0f, -25f, 80)
        repeat(600) { t += 8; e.tick(t) }
        assertFalse(e.isCoasting)
    }

    @Test fun stoppingBeforeLiftDoesNotCoast() {
        val f = fingers(2)
        e.touch(t, f)
        for (i in 1..10) { t += 8; e.touch(t, f.map { it.copy(y = it.y - i * 2) }) }
        t += 200; e.touch(t, emptyList())
        assertFalse(e.isCoasting)
    }

    @Test fun pinchZooms() {
        spread(2, 6f)
        assertTrue(out.events.isNotEmpty() && out.events.all { it == Shortcut.ZOOM_IN })
        out.events.clear(); spread(2, -4f)
        assertTrue(out.events.isNotEmpty() && out.events.all { it == Shortcut.ZOOM_OUT })
        assertTrue(out.still)
    }

    @Test fun realPinchIsSmoothAndEnds() {
        cfg.macApp = true
        spread(2, 6f)
        assertEquals("end", out.events.last())
        val zoom = out.events.filterIsInstance<Int>()
        assertEquals(out.events.size - 1, zoom.size)
        assertTrue("$zoom", zoom.size >= 8 && zoom.all { it in 1..80 })
        // from 15.8 + 3 mm apart (where it is recognised) to 15.8 + 12 mm
        assertTrue("${zoom.sum()}", zoom.sum() in 250..400)
        out.events.clear(); spread(2, -4f)
        assertTrue(out.events.filterIsInstance<Int>().all { it < 0 })
        assertTrue(out.still)
    }

    @Test fun sidewaysScrollIsMarkedFromStartToEndOfMomentum() {
        cfg.macApp = true
        swipe(2, 25f, 1f, 80)
        assertEquals(listOf<Any>(Sideways.FINGERS, Sideways.COAST), out.events)
        repeat(600) { t += 8; e.tick(t) }
        assertEquals(Sideways.NONE, out.events.last()); assertEquals(3, out.events.size)
        out.events.clear()
        swipe(2, -25f, 1f, 80); swipe(1, 0f, 0f, 40) // a touch ends the momentum
        assertEquals(listOf<Any>(Sideways.FINGERS, Sideways.COAST, Sideways.NONE), out.events)
        out.events.clear()
        cfg.momentum = false; swipe(2, 25f, 1f)
        assertEquals(listOf<Any>(Sideways.FINGERS, Sideways.NONE), out.events)
    }

    @Test fun verticalScrollIsNotMarked() {
        cfg.macApp = true
        swipe(2, 1f, 25f); assertTrue(out.events.isEmpty())
    }

    @Test fun cancelEndsSidewaysScroll() {
        cfg.macApp = true
        swipe(2, 25f, 1f, 80); e.cancel()
        assertEquals(Sideways.NONE, out.events.last())
    }

    @Test fun swipesFireOnceWithThreeAndFourFingers() {
        for (n in 3..4) {
            out.events.clear()
            swipe(n, -30f, 2f); swipe(n, 30f, 2f)
            assertEquals(listOf<Any>(Shortcut.NEXT_SPACE, Shortcut.PREVIOUS_SPACE), out.events)
            assertTrue(out.still)
        }
    }

    @Test fun oppositeSwipeClosesWhatWasOpened() {
        swipe(3, 0f, -25f); swipe(3, 0f, 25f); swipe(3, 0f, 25f); swipe(3, 0f, -25f)
        assertEquals(
            listOf<Any>(Shortcut.MISSION_CONTROL, Shortcut.MISSION_CONTROL, Shortcut.APP_EXPOSE, Shortcut.APP_EXPOSE),
            out.events)
    }

    @Test fun clickingInMissionControlEndsIt() {
        swipe(3, 0f, -25f); swipe(1, 0f, 0f, 40); swipe(3, 0f, 25f)
        assertEquals(listOf<Any>(Shortcut.MISSION_CONTROL, Click.LEFT, Shortcut.APP_EXPOSE), out.events)
    }

    @Test fun fourFingerPinch() {
        spread(4, -8f); assertEquals(listOf<Any>(Shortcut.APPS), out.events)
        spread(4, 8f); spread(4, 8f)
        assertEquals(listOf<Any>(Shortcut.APPS, Shortcut.APPS, Shortcut.SHOW_DESKTOP), out.events)
    }

    @Test fun buttonPlusFingerDrags() {
        e.hold(true); t += 50
        swipe(1, 20f, 0f)
        assertTrue(out.x > 200)
        swipe(1, 0f, 0f, 40) // repositioning the finger does not click
        e.hold(false)
        assertEquals(listOf<Any>("down", "up"), out.events)
    }

    @Test fun cancelReleasesTheButton() {
        e.hold(true); e.touch(t, fingers(1)); e.cancel()
        assertEquals(listOf<Any>("down", "up"), out.events)
    }

    @Test fun liftingAfterScrollDoesNotJerkThePointer() {
        val f = fingers(2)
        drag(f) { a, p -> a.copy(y = a.y - 20 * p) }
        assertEquals(0, abs(out.x) + abs(out.y))
    }

    @Test fun windowsGoesBackAndForwardOncePerSwipe() {
        cfg.isMac = false; cfg.macApp = true
        swipe(2, 25f, 1f); t += 500; swipe(2, -25f, -1f)
        assertEquals(listOf<Any>(Shortcut.BACK, Shortcut.FORWARD), out.events)
        assertTrue(out.still)
    }

    @Test fun windowsStillScrollsAfterASidewaysStart() {
        cfg.isMac = false
        drag(fingers(2), 320) { f, p -> f.copy(x = f.x + minOf(1f, p * 20), y = f.y + maxOf(0f, p - 0.05f) * 30) }
        assertTrue(out.events.isEmpty())
        assertTrue(abs(out.wheel) > 100)
        assertEquals(0, out.pan)
    }

    @Test fun windowsScrollsSidewaysWithPageSwipeOff() {
        cfg.isMac = false; cfg.pageSwipe = false
        swipe(2, 25f, 0f)
        assertTrue(out.events.isEmpty())
        assertTrue(out.pan > 100)
    }

    @Test fun windowsPinchIsSmoothWithoutTheMacApp() {
        cfg.isMac = false
        spread(2, 12f)
        assertTrue("${out.events}", out.events.size > 2 && out.events.last() == "end")
        assertTrue(out.events.dropLast(1).all { it is Int && it > 0 })
    }

    private fun android() { cfg.isMac = false; cfg.pageSwipe = false; cfg.androidSwipes = true }

    @Test fun aTouchpadGetsTheFingersFromWhereTheyLanded() {
        android(); cfg.touchpad = true; cfg.scrollSpeed = 2f
        swipe(2, 0f, 20f)
        assertEquals(listOf<Any>("swiped"), out.events)
        assertTrue(out.still)
        assertEquals(fingers(2), out.raw.first())
        val last = out.raw.dropLast(1).last()
        assertEquals(fingers(2)[0].y + 40f, last[0].y, 0.5f)
        assertEquals(15f, last[1].x - last[0].x, 0.01f) // the gap must not look like a pinch
    }

    @Test fun aTouchpadGetsSidewaysSwipesPinchesAndReversedSwipes() {
        android(); cfg.touchpad = true
        swipe(2, 25f, 0f); t += 500
        assertEquals(listOf<Any>("swiped"), out.events)
        spread(2, 12f); t += 500
        assertEquals(listOf<Any>("swiped", "pinched"), out.events)
        out.raw.clear(); cfg.naturalScroll = false
        swipe(2, 0f, 20f)
        assertEquals(fingers(2)[0].y - 20f, out.raw.dropLast(1).last()[0].y, 0.5f)
        assertTrue(out.still)
    }

    @Test fun cancellingLiftsTheFingersOnTheTouchpad() {
        android(); cfg.touchpad = true
        val f = fingers(2)
        e.touch(t, f)
        for (n in 1..10) e.touch(t + n * 8, f.map { it.copy(y = it.y + n) })
        e.cancel()
        assertEquals("swiped", out.events.first())
        assertTrue(out.raw.last().isEmpty())
    }

    @Test fun androidWithoutATouchpadGetsKeys() {
        android()
        swipe(3, 0f, -25f); t += 500; swipe(3, 0f, 25f); t += 500; swipe(4, 0f, -25f); t += 500
        swipe(3, 25f, 0f); t += 500; swipe(4, -25f, 0f)
        assertEquals(listOf<Any>(Shortcut.MISSION_CONTROL, Shortcut.APP_EXPOSE, Shortcut.MISSION_CONTROL, Shortcut.PREVIOUS_SPACE, Shortcut.NEXT_SPACE), out.events)
    }

    @Test fun aTouchpadGetsThreeAndFourFingersOnceAndNothingAfterwards() {
        android(); cfg.touchpad = true; cfg.scrollSpeed = 2f; cfg.naturalScroll = false
        for ((n, dx, dy) in listOf(Triple(3, 0f, -25f), Triple(4, 0f, -25f), Triple(4, 25f, 0f), Triple(3, 0f, 25f))) {
            out.raw.clear(); out.events.clear()
            swipe(n, dx, dy); t += 500
            assertEquals(listOf<Any>("swiped"), out.events)
            assertEquals(1, out.raw.count { it.isEmpty() })
            assertTrue(out.raw.dropLast(1).all { it.size == n })
            assertEquals(fingers(n), out.raw.first())
            assertTrue(abs(out.raw[1][0].x - out.raw[0][0].x) + abs(out.raw[1][0].y - out.raw[0][0].y) < 8f)
            val last = out.raw.dropLast(1).last() // speed and direction are for scrolling only
            assertEquals(fingers(n)[0].x + dx, last[0].x, 0.5f); assertEquals(fingers(n)[0].y + dy, last[0].y, 0.5f)
        }
        out.events.clear(); swipe(3, 25f, 0f)
        assertEquals(listOf<Any>(Shortcut.PREVIOUS_SPACE), out.events)
        assertTrue(out.still)
    }

    @Test fun threeFingersTapIsBackOnAndroidOnly() {
        fun tap() { e.touch(t, fingers(3)); e.touch(t + 60, emptyList()); t += 500 }
        tap(); android(); tap(); cfg.touchpad = true; tap()
        assertEquals(listOf<Any>(Shortcut.LOOK_UP, Shortcut.BACK, Shortcut.BACK), out.events)
    }

    /** Android takes a resting thumb and a moving finger for one finger, and zooms nothing. */
    @Test fun aPinchWithARestingThumbOpensEvenly() {
        android(); cfg.touchpad = true
        val thumb = Touch(0, 60f, 45f)
        for ((x, y) in listOf(105f to 12f, 105f to 45f, 75f to 5f)) {
            out.raw.clear(); out.events.clear()
            drag(listOf(thumb, Touch(1, 75f, 35f)), 320) { f, p ->
                if (f.id == 0) f else f.copy(x = 75f + (x - 75f) * p, y = 35f + (y - 35f) * p)
            }
            t += 500
            assertEquals(listOf<Any>("pinched"), out.events)
            val sent = out.raw.dropLast(1)
            assertTrue(sent.all { it[0].y == it[1].y })
            assertTrue(sent.all { abs(it[0].x + it[1].x - sent[0][0].x - sent[0][1].x) < 0.01f })
            assertEquals(kotlin.math.hypot(x - 60f, y - 45f), sent.last()[1].x - sent.last()[0].x, 0.5f)
        }
    }

    @Test fun unevenTwoFingerSwipesStillSwipe() {
        android(); cfg.touchpad = true
        drag(fingers(2), 320) { f, p -> f.copy(y = f.y + p * (if (f.id == fingers(2)[0].id) 25f else 14f)) }
        assertEquals(listOf<Any>("swiped"), out.events)
    }

    @Test fun pinchingFiveFingersStillGoesHomeWithATouchpad() {
        android(); cfg.touchpad = true
        spread(5, -10f)
        assertEquals(listOf<Any>(Shortcut.APPS), out.events)
    }
}
