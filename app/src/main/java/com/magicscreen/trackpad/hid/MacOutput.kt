package com.magicscreen.trackpad.hid

import com.magicscreen.trackpad.gesture.Shortcut
import com.magicscreen.trackpad.gesture.Sideways
import kotlin.math.abs

/** Gestures as HID reports, using the default macOS shortcuts. */
class MacOutput(submit: (Array<out Report>) -> Unit) : HostOutput(submit) {
    private companion object {
        /** ⌃⌥⇧⌘: marks wheel movement as a pinch, see mac/main.swift. */
        const val PINCH_IN = 0x0F
        const val PINCH_OUT = 0x8F // and the right ⌘
        /** ⌃⌥⌘: marks sideways scrolling. No ⇧, which would swap the scroll axes. */
        const val SIDE_FINGERS = 0x0D
        const val SIDE_COAST = 0x4D // and the right ⌥

        const val KEY_LEFT_BRACKET = 0x2F
        const val KEY_RIGHT_BRACKET = 0x30
        const val KEY_F11 = 0x44

        /** The Launchpad / Apps key of Mac keyboards from other makers. */
        const val CONSUMER_APPS = 0x2A0
    }

    private var pinchKeys = 0

    override fun scroll(wheel: Int, pan: Int) = put(Report.Mouse(buttons, wheel = wheel, pan = pan))

    override fun shortcut(shortcut: Shortcut) = when (shortcut) {
        Shortcut.MISSION_CONTROL -> keys(CTRL, KEY_UP)
        Shortcut.APP_EXPOSE -> keys(CTRL, KEY_DOWN)
        Shortcut.NEXT_SPACE -> keys(CTRL, KEY_RIGHT)
        Shortcut.PREVIOUS_SPACE -> keys(CTRL, KEY_LEFT)
        Shortcut.SHOW_DESKTOP -> keys(0, KEY_F11)
        Shortcut.ZOOM_IN -> keys(META, KEY_EQUAL)
        Shortcut.ZOOM_OUT -> keys(META, KEY_MINUS)
        Shortcut.LOOK_UP -> keys(CTRL or META, KEY_D)
        Shortcut.BACK -> keys(META, KEY_LEFT_BRACKET)
        Shortcut.FORWARD -> keys(META, KEY_RIGHT_BRACKET)
        Shortcut.APPS -> consumer(CONSUMER_APPS)
    }

    override val system get() = HostSystem.MAC

    override fun pinch(counts: Int) {
        val keys = if (counts > 0) PINCH_IN else PINCH_OUT
        if (keys != pinchKeys) put(Report.Keys(keys))
        pinchKeys = keys
        put(Report.Mouse(buttons, wheel = abs(counts)))
    }

    override fun pinchEnd() {
        if (pinchKeys != 0) put(Report.Keys())
        pinchKeys = 0
    }

    override fun sideways(state: Sideways) = put(Report.Keys(when (state) {
        Sideways.NONE -> 0
        Sideways.FINGERS -> SIDE_FINGERS
        Sideways.COAST -> SIDE_COAST
    }))

    override fun releaseAll() {
        pinchKeys = 0
        super.releaseAll()
    }
}
