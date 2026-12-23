package com.magicscreen.trackpad.hid

import com.magicscreen.trackpad.gesture.Shortcut
import com.magicscreen.trackpad.gesture.Touch

/**
 * Gestures for an Android tablet or phone. Android knows the consumer keys Home, Back,
 * Forward and Search by itself. A notch, 64 dp there, is 6 mm.
 */
class AndroidOutput(submit: (Array<out Report>) -> Unit) : NotchOutput(47, submit) {
    companion object {
        const val SEARCH = 0x221
        private const val HOME = 0x223
        const val BACK = 0x224
        private const val FORWARD = 0x225
        /** Where the phone's glass, about 150 x 70 mm, lies on the touchpad: in the middle. */
        private const val LEFT_MM = (Descriptor.PAD_W - 150) / 2f
        private const val TOP_MM = (Descriptor.PAD_H - 70) / 2f
    }

    override val system get() = HostSystem.ANDROID

    private var touching = emptyList<Touch>()

    override fun fingers(now: List<Touch>, pinch: Boolean) {
        val time = (System.nanoTime() / 100_000).toInt() and 0xFFFF
        if (now.isNotEmpty()) put(Report.Touchpad(now.map { it.copy(x = it.x + LEFT_MM, y = it.y + TOP_MM) }.also { touching = it }, true, time))
        else if (touching.isNotEmpty()) {
            put(Report.Touchpad(touching, false, time))
            touching = now
        }
    }

    override fun releaseAll() {
        fingers(emptyList(), false)
        super.releaseAll()
    }

    override fun shortcut(shortcut: Shortcut) = when (shortcut) {
        Shortcut.MISSION_CONTROL -> keys(META, KEY_TAB) // recent apps; One UI ignores the Select Task key
        Shortcut.NEXT_SPACE, Shortcut.PREVIOUS_SPACE -> keys(ALT, KEY_TAB) // the app used before
        Shortcut.APP_EXPOSE, Shortcut.APPS, Shortcut.SHOW_DESKTOP -> consumer(HOME)
        Shortcut.LOOK_UP -> consumer(SEARCH)
        Shortcut.ZOOM_IN -> keys(CTRL, KEY_EQUAL)
        Shortcut.ZOOM_OUT -> keys(CTRL, KEY_MINUS)
        Shortcut.BACK -> consumer(BACK)
        Shortcut.FORWARD -> consumer(FORWARD)
    }
}
