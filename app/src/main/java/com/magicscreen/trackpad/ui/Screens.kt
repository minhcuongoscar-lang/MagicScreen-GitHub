package com.magicscreen.trackpad.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.magicscreen.trackpad.Prefs
import com.magicscreen.trackpad.R
import com.magicscreen.trackpad.hid.Host
import com.magicscreen.trackpad.hid.HostSystem
import com.magicscreen.trackpad.hid.LinkState
import com.magicscreen.trackpad.hid.QuickKey

interface HomeActions {
    fun pair()
    fun retry()
    fun turnOn()
    fun askPermission()
    fun connect(host: Host)
    fun openSettings()
}

private fun LinearLayout.wrap(v: View) =
    addView(v, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

/** Left: what this is and the main action. Right: the paired devices. [state] is null without permission. */
fun homeScreen(c: Context, state: LinkState?, hosts: List<Host>, on: HomeActions): View = row(c) {
    setBackgroundColor(Color.BLACK)
    gravity = Gravity.NO_GRAVITY
    setPadding(dp(48), 0, dp(48), 0)
    addView(column(c) {
        gravity = Gravity.CENTER_VERTICAL
        addView(text(c, c.getString(R.string.app_name), 40f).apply { typeface = Fonts.dotted(c) })
        gap(8)
        addView(text(c, when (state) {
            null -> c.getString(R.string.state_permission)
            LinkState.Starting -> c.getString(R.string.state_starting)
            LinkState.Ready -> c.getString(R.string.state_ready)
            is LinkState.Connecting -> c.getString(R.string.state_connecting, state.host.name)
            is LinkState.Connected -> state.host.name
            LinkState.BluetoothOff -> c.getString(R.string.state_off)
            LinkState.Unsupported -> c.getString(R.string.state_unsupported)
        }, 15f, GREY))
        gap(24)
        when (state) {
            null -> wrap(pill(c, c.getString(R.string.allow)) { on.askPermission() })
            LinkState.BluetoothOff -> wrap(pill(c, c.getString(R.string.turn_on)) { on.turnOn() })
            LinkState.Unsupported -> wrap(pill(c, c.getString(R.string.retry)) { on.retry() })
            else -> wrap(pill(c, c.getString(R.string.pair)) { on.pair() })
        }
    }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
    addView(ScrollView(c).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(column(c) {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(24), 0, dp(24))
            if (state != null) {
                addView(text(c, c.getString(R.string.paired), 14f, GREY))
                gap(6)
                if (hosts.isEmpty()) addView(text(c, c.getString(R.string.paired_none)).apply { minHeight = dp(46) })
                hosts.forEach { host -> divided(value(c, host.name, "→") { on.connect(host); null }) }
                divided(text(c, c.getString(R.string.pair_hint), 13f, GREY).apply { setPadding(0, dp(12), 0, dp(12)) })
            }
            divided(value(c, c.getString(R.string.settings), "") { on.openSettings(); null })
        })
    }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.1f).apply { marginStart = dp(56) })
}

private fun LinearLayout.divided(v: View) {
    if (childCount > 0) {
        addView(View(context).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)))
    }
    addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
}

private fun LinearLayout.heading(s: String) = divided(text(context, s, 14f, GREY).apply {
    minHeight = dp(46)
    gravity = Gravity.CENTER_VERTICAL
})

private fun LinearLayout.note(s: String) =
    addView(text(context, s, 13f, GREY).apply { setPadding(0, 0, 0, dp(12)) })

/** A panel at the right edge; touching anything beside it closes it. */
@SuppressLint("SetTextI18n")
fun settingsPanel(
    c: Context,
    prefs: Prefs,
    connectedTo: Host?,
    insetRight: Int,
    onChange: () -> Unit,
    onDisconnect: () -> Unit,
    onDone: () -> Unit,
    /** The other system has other settings: show the panel again. */
    onSystem: () -> Unit = {},
    onPairAgain: () -> Unit = {},
): View = FrameLayout(c).apply {
    setOnClickListener { onDone() }
    fun s(id: Int) = c.getString(id)
    val list = column(c) {
        setPadding(dp(22), dp(10), dp(22) + insetRight, dp(10))
        if (connectedTo != null) {
            heading(c.getString(R.string.only_for, connectedTo.name))
            divided(value(c, s(R.string.system), s(prefs.system.label)) {
                prefs.chooseSystem(HostSystem.entries[(prefs.system.ordinal + 1) % HostSystem.entries.size])
                onSystem()
                null
            })
        }
        divided(speed(c, s(R.string.pointer_speed), prefs.pointerSpeed) { prefs.pointerSpeed = it })
        divided(speed(c, s(R.string.scroll_speed), prefs.scrollSpeed) { prefs.scrollSpeed = it })
        fun direction() = s(if (prefs.naturalScroll) R.string.scroll_natural else R.string.scroll_reversed)
        divided(value(c, s(R.string.scroll_direction), direction()) {
            prefs.naturalScroll = !prefs.naturalScroll
            direction()
        })
        divided(toggle(c, s(R.string.tap_to_click), prefs.tapToClick) { prefs.tapToClick = it })
        // A device that sees a touchpad does the momentum itself.
        if (!prefs.touchpad) divided(toggle(c, s(R.string.momentum), prefs.momentum) { prefs.momentum = it })
        when (prefs.system) {
            HostSystem.MAC -> {
                divided(toggle(c, s(R.string.mac_app), prefs.macApp) { prefs.macApp = it })
                note(s(R.string.mac_app_hint))
            }
            HostSystem.WINDOWS -> {
                divided(toggle(c, s(R.string.page_swipe), prefs.pageSwipe) { prefs.pageSwipe = it })
                note(s(R.string.page_swipe_hint))
            }
            HostSystem.ANDROID -> if (connectedTo != null) {
                divided(value(c, c.getString(R.string.again_title, connectedTo.name), "→") { onPairAgain(); null })
                note(s(R.string.again_why))
            }
        }

        divided(text(c, s(R.string.quick_keys)).apply { minHeight = dp(46); gravity = Gravity.CENTER_VERTICAL })
        QuickKey.entries.filter { it.on(prefs.system) != null }.chunked(3).forEach { line ->
            addView(row(c) {
                line.forEach { key ->
                    addView(chip(c, s(key.label(prefs.system)), Icons.of(key), key in prefs.quickKeys) { on ->
                        prefs.quickKeys = if (on) prefs.quickKeys + key else prefs.quickKeys - key
                        onChange()
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
                }
                if (line.size < 3) addView(View(c), LinearLayout.LayoutParams(0, 0, 3f - line.size))
            })
        }
        gap(12)
        heading(s(R.string.for_all))
        divided(levels(c, s(R.string.dots), prefs.dots, canBeZero = true) { prefs.dots = it; onChange() })
        fun side() = s(if (prefs.buttonOnRight) R.string.right else R.string.left)
        divided(value(c, s(R.string.button_side), side()) {
            prefs.buttonOnRight = !prefs.buttonOnRight
            onChange()
            side()
        })
        divided(toggle(c, s(R.string.dot_effects), prefs.dotEffects) { prefs.dotEffects = it })
        divided(toggle(c, s(R.string.haptics), prefs.haptics) { prefs.haptics = it })
        divided(toggle(c, s(R.string.keep_screen_on), prefs.keepScreenOn) { prefs.keepScreenOn = it })
        note(s(R.string.keep_screen_on_hint))
        divided(text(c, s(R.string.gestures)).apply { minHeight = dp(46); gravity = Gravity.CENTER_VERTICAL })
        addView(text(c, s(when (prefs.system) {
            HostSystem.MAC -> R.string.gestures_list
            HostSystem.WINDOWS -> R.string.gestures_list_windows
            HostSystem.ANDROID -> R.string.gestures_list_android
        }), 13f, GREY).apply {
            setLineSpacing(dp(6).toFloat(), 1f)
            setPadding(0, 0, 0, dp(12))
        })
        if (connectedTo != null) divided(value(c, s(R.string.disconnect), connectedTo.name) { onDisconnect(); null })
        divided(value(c, s(R.string.done), "") { onDone(); null })
    }
    addView(row(c) {
        gravity = Gravity.NO_GRAVITY
        isClickable = true
        setBackgroundColor(Color.BLACK)
        addView(View(c).apply { setBackgroundColor(Color.rgb(0x2B, 0x2B, 0x2B)) }, LinearLayout.LayoutParams(dp(1), MATCH_PARENT))
        addView(ScrollView(c).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
    }, FrameLayout.LayoutParams(dp(360) + insetRight, MATCH_PARENT, Gravity.END))
}

/** A panel at the left edge with the paired devices, for switching between them. */
@SuppressLint("SetTextI18n")
fun devicesPanel(
    c: Context,
    devices: List<Host>,
    current: Host?,
    insetLeft: Int,
    onPick: (Host) -> Unit,
    onPair: () -> Unit,
    onDone: () -> Unit,
): View = leftPanel(c, insetLeft, onDone) {
    heading(c.getString(R.string.devices))
    devices.forEach { host ->
        val isCurrent = host.address == current?.address
        divided(value(c, host.name, if (isCurrent) c.getString(R.string.reconnect) else "→") {
            onPick(host) // the current one is connected afresh
            null
        }.apply { minimumHeight = dp(60) })
    }
    if (current != null) note(c.getString(R.string.reconnect_hint))
    divided(value(c, c.getString(R.string.pair), "+") { onPair(); null }.apply { minimumHeight = dp(60) })
    divided(text(c, c.getString(R.string.pair_switch_hint), 13f, GREY).apply { setPadding(0, dp(12), 0, dp(12)) })
}

/** Before pairing: a tablet gets a touchpad, the others would not know what to do with it. */
fun pairPanel(c: Context, insetLeft: Int, onPick: (HostSystem) -> Unit, onDone: () -> Unit): View = leftPanel(c, insetLeft, onDone) {
    heading(c.getString(R.string.pair_what))
    HostSystem.entries.forEach { system ->
        divided(value(c, c.getString(system.label), "→") { onPick(system); null }.apply { minimumHeight = dp(60) })
    }
    divided(text(c, c.getString(R.string.pair_again_hint), 13f, GREY).apply { setPadding(0, dp(12), 0, dp(12)) })
}

/** For an Android device that was paired before this app had a touchpad. */
fun pairAgainPanel(c: Context, host: Host, insetLeft: Int, onPair: () -> Unit, onDone: () -> Unit): View =
    leftPanel(c, insetLeft, onDone) {
        heading(c.getString(R.string.again_title, host.name))
        note(c.getString(R.string.again_why))
        // This order: a device that forgets the phone first pairs with it again at once, as a mouse.
        divided(value(c, c.getString(R.string.again_ready), "→") { onPair(); null }.apply { minimumHeight = dp(54) })
        for (step in listOf(R.string.again_forget, R.string.again_choose)) divided(text(c, c.getString(step, host.name)).apply {
            minHeight = dp(54)
            gravity = Gravity.CENTER_VERTICAL
        })
        divided(value(c, c.getString(R.string.not_now), "") { onDone(); null })
    }

private fun leftPanel(c: Context, insetLeft: Int, onDone: () -> Unit, build: LinearLayout.() -> Unit): View = FrameLayout(c).apply {
    setOnClickListener { onDone() }
    val list = column(c) {
        setPadding(dp(28) + insetLeft, dp(10), dp(22), dp(10))
        build()
    }
    addView(row(c) {
        gravity = Gravity.NO_GRAVITY
        isClickable = true
        setBackgroundColor(Color.BLACK)
        addView(ScrollView(c).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        addView(View(c).apply { setBackgroundColor(Color.rgb(0x2B, 0x2B, 0x2B)) }, LinearLayout.LayoutParams(dp(1), MATCH_PARENT))
    }, FrameLayout.LayoutParams(dp(360) + insetLeft, MATCH_PARENT, Gravity.START))
}
