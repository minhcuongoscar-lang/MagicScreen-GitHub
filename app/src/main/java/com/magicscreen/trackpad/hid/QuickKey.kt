package com.magicscreen.trackpad.hid

import com.magicscreen.trackpad.R

private const val CTRL = 0x01
private const val SHIFT = 0x02
private const val ALT = 0x04
/** ⌘ on a Mac, the Windows key on a PC. */
private const val META = 0x08
private const val PRINT_SCREEN = 0x46

/** What the phone is the trackpad of. HID does not tell, so the user says it. */
enum class HostSystem(val label: Int) { MAC(R.string.mac), WINDOWS(R.string.windows), ANDROID(R.string.android) }

/** What to press. A [consumer] key goes without the others. [label] is null for the usual one. */
class Press(val modifiers: Int, val key: Int, val label: Int? = null, val consumer: Int = 0)

/** The keys the sidebar can show, in the order it shows them. A system without a key has null. */
enum class QuickKey(
    private val label: Int, private val mac: Press?, private val windows: Press?, private val android: Press?,
    val byDefault: Boolean = true,
) {
    /** Elsewhere two fingers sideways do it; Android needs those for swiping. */
    BACK(R.string.key_back, null, null, Press(0, 0, consumer = AndroidOutput.BACK)),
    COPY(R.string.key_copy, Press(META, 0x06), Press(CTRL, 0x06), Press(CTRL, 0x06)),
    PASTE(R.string.key_paste, Press(META, 0x19), Press(CTRL, 0x19), Press(CTRL, 0x19)),
    CUT(R.string.key_cut, Press(META, 0x1B), Press(CTRL, 0x1B), Press(CTRL, 0x1B)),
    UNDO(R.string.key_undo, Press(META, 0x1D), Press(CTRL, 0x1D), Press(CTRL, 0x1D)),
    REDO(R.string.key_redo, Press(META or SHIFT, 0x1D), Press(CTRL, 0x1C), Press(CTRL or SHIFT, 0x1D), byDefault = false),
    SELECT_ALL(R.string.key_select_all, Press(META, 0x04), Press(CTRL, 0x04), Press(CTRL, 0x04)),
    SHOT_AREA(R.string.key_shot_area, Press(META or SHIFT, 0x21), Press(META or SHIFT, 0x16), null),
    SHOT_COPY(R.string.key_shot_copy, Press(META or SHIFT or CTRL, 0x21),
        Press(ALT, PRINT_SCREEN, R.string.key_shot_window), null),
    SHOT_FULL(R.string.key_shot_full, Press(META or SHIFT, 0x20), Press(META, PRINT_SCREEN), Press(0, PRINT_SCREEN), byDefault = false),
    SPOTLIGHT(R.string.key_spotlight, Press(META, 0x2C), Press(META, 0x16, R.string.key_search),
        Press(0, 0, R.string.key_search, consumer = AndroidOutput.SEARCH)),
    SWITCH_APP(R.string.key_switch_app, Press(META, 0x2B), Press(ALT, 0x2B), Press(ALT, 0x2B), byDefault = false),
    ESC(R.string.key_esc, Press(0, 0x29), Press(0, 0x29), Press(0, 0x29));

    fun on(system: HostSystem): Press? = when (system) {
        HostSystem.MAC -> mac
        HostSystem.WINDOWS -> windows
        HostSystem.ANDROID -> android
    }

    fun label(system: HostSystem) = on(system)?.label ?: label
}
