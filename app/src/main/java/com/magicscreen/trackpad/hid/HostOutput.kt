package com.magicscreen.trackpad.hid

import com.magicscreen.trackpad.gesture.Click
import com.magicscreen.trackpad.gesture.GestureEngine
import com.magicscreen.trackpad.gesture.Shortcut
import com.magicscreen.trackpad.gesture.Sideways
import com.magicscreen.trackpad.gesture.Touch

/** What a gesture sends to any computer. The rest depends on its system. */
abstract class HostOutput(private val submit: (Array<out Report>) -> Unit) : GestureEngine.Output {
    protected companion object {
        const val LEFT = 1
        const val RIGHT = 2

        const val CTRL = 0x01
        const val ALT = 0x04
        const val META = 0x08

        const val KEY_D = 0x07
        const val KEY_TAB = 0x2B
        const val KEY_MINUS = 0x2D
        const val KEY_EQUAL = 0x2E
        const val KEY_RIGHT = 0x4F
        const val KEY_LEFT = 0x50
        const val KEY_DOWN = 0x51
        const val KEY_UP = 0x52
    }

    protected var buttons = 0

    protected abstract val system: HostSystem

    fun press(key: QuickKey) {
        val p = key.on(system) ?: return
        if (p.consumer != 0) consumer(p.consumer) else keys(p.modifiers, p.key)
    }

    override fun move(dx: Int, dy: Int) = put(Report.Mouse(buttons, dx, dy))

    override fun click(click: Click) {
        val b = if (click == Click.LEFT) LEFT else RIGHT
        put(Report.Mouse(buttons or b), Report.Mouse(buttons))
    }

    override fun hold(down: Boolean) {
        buttons = if (down) LEFT else 0
        put(Report.Mouse(buttons))
    }

    /** Everything up, whatever happened before. */
    open fun releaseAll() {
        buttons = 0
        put(Report.Mouse(0), Report.Keys(), Report.Consumer())
    }

    protected fun keys(modifiers: Int, key: Int) {
        if (modifiers != 0) put(Report.Keys(modifiers))
        put(Report.Keys(modifiers, key), Report.Keys(modifiers), Report.Keys())
    }

    protected fun consumer(usage: Int) = put(Report.Consumer(usage), Report.Consumer())

    protected fun put(vararg r: Report) = submit(r)
}

/** Sends what the connected [system] understands. */
class SwitchingOutput(
    private val system: () -> HostSystem,
    submit: (Array<out Report>) -> Unit,
) : GestureEngine.Output {
    private val mac = MacOutput(submit)
    private val pc = WindowsOutput(submit)
    private val android = AndroidOutput(submit)
    private val now: HostOutput get() = when (system()) {
        HostSystem.MAC -> mac
        HostSystem.WINDOWS -> pc
        HostSystem.ANDROID -> android
    }

    override fun move(dx: Int, dy: Int) = now.move(dx, dy)
    override fun scroll(wheel: Int, pan: Int) = now.scroll(wheel, pan)
    override fun click(click: Click) = now.click(click)
    override fun hold(down: Boolean) = now.hold(down)
    override fun shortcut(shortcut: Shortcut) = now.shortcut(shortcut)
    override fun pinch(counts: Int) = now.pinch(counts)
    override fun pinchEnd() = now.pinchEnd()
    override fun sideways(state: Sideways) = now.sideways(state)
    override fun fingers(now: List<Touch>, pinch: Boolean) = this.now.fingers(now, pinch)
    fun press(key: QuickKey) = now.press(key)

    fun releaseAll() {
        mac.releaseAll()
        pc.releaseAll()
        android.releaseAll()
    }
}
