package com.magicscreen.trackpad.hid

import com.magicscreen.trackpad.gesture.GestureEngine
import com.magicscreen.trackpad.gesture.Shortcut
import com.magicscreen.trackpad.gesture.Sideways

/**
 * For systems that take every wheel count for a full notch, unlike the Mac. The gestures
 * count [Descriptor.SCROLL_CPI] to the inch; here [scrollCounts] of them make a notch.
 */
abstract class NotchOutput(scrollCounts: Int, submit: (Array<out Report>) -> Unit) : HostOutput(submit) {
    companion object {
        /** Browsers zoom by about a tenth per notch: e^0.095. */
        const val PINCH_COUNTS = (0.095f * GestureEngine.PINCH_COUNTS_PER_E).toInt()
    }

    /** Turns fine counts into whole notches. */
    private class Notches(private val size: Int) {
        private var rest = 0

        fun add(counts: Int): Int {
            if (counts > 0 && rest < 0 || counts < 0 && rest > 0) rest = 0 // turned around
            rest += counts
            val n = rest / size
            rest -= n * size
            return n
        }

        fun clear() { rest = 0 }
    }

    private val wheels = Notches(scrollCounts)
    private val pans = Notches(scrollCounts)
    private val zooms = Notches(PINCH_COUNTS)
    private var pinching = false

    /** The counts assume the Mac's natural scrolling, which reverses them. Others do not. */
    override fun scroll(wheel: Int, pan: Int) {
        val w = -wheels.add(wheel)
        val p = -pans.add(pan)
        if (w != 0 || p != 0) put(Report.Mouse(buttons, wheel = w, pan = p))
    }

    /** Ctrl + wheel. */
    override fun pinch(counts: Int) {
        val n = zooms.add(counts)
        if (n == 0) return
        if (!pinching) put(Report.Keys(CTRL))
        pinching = true
        put(Report.Mouse(buttons, wheel = n))
    }

    override fun pinchEnd() {
        if (pinching) put(Report.Keys())
        pinching = false
        zooms.clear()
    }

    /** Only the helper app on the Mac wants to know. */
    override fun sideways(state: Sideways) {}

    override fun releaseAll() {
        pinching = false
        wheels.clear()
        pans.clear()
        zooms.clear()
        super.releaseAll()
    }
}

/** Gestures as HID reports, using the default Windows 10 and 11 shortcuts. A notch is 4 mm. */
class WindowsOutput(submit: (Array<out Report>) -> Unit) : NotchOutput(31, submit) {
    private companion object {
        const val KEY_S = 0x16
    }

    override val system get() = HostSystem.WINDOWS

    override fun shortcut(shortcut: Shortcut) = when (shortcut) {
        Shortcut.MISSION_CONTROL -> keys(META, KEY_TAB)
        Shortcut.APP_EXPOSE, Shortcut.SHOW_DESKTOP -> keys(META, KEY_D)
        Shortcut.NEXT_SPACE -> keys(CTRL or META, KEY_RIGHT)
        Shortcut.PREVIOUS_SPACE -> keys(CTRL or META, KEY_LEFT)
        Shortcut.APPS -> put(Report.Keys(META), Report.Keys()) // Start
        Shortcut.LOOK_UP -> keys(META, KEY_S)
        Shortcut.ZOOM_IN -> keys(CTRL, KEY_EQUAL)
        Shortcut.ZOOM_OUT -> keys(CTRL, KEY_MINUS)
        Shortcut.BACK -> keys(ALT, KEY_LEFT)
        Shortcut.FORWARD -> keys(ALT, KEY_RIGHT)
    }
}
