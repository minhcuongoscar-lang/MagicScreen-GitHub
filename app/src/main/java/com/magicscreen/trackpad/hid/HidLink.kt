// Adapted from "Bluetooth HID" by fnosari (Apache License 2.0), modified. See NOTICE.
package com.magicscreen.trackpad.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log

data class Host(val name: String, val address: String, val kind: Kind = Kind.COMPUTER) {
    /** The class it announces. Tablets are PHONE or COMPUTER. */
    enum class Kind { COMPUTER, PHONE, OTHER }
}

sealed class LinkState {
    data object Starting : LinkState()
    data object Ready : LinkState()
    data class Connecting(val host: Host) : LinkState()
    data class Connected(val host: Host) : LinkState()
    data object BluetoothOff : LinkState()
    data object Unsupported : LinkState()
}

/**
 * The phone as a Bluetooth mouse + keyboard. Main thread only, except [send].
 * Call [open] only once BLUETOOTH_CONNECT is granted.
 */
@SuppressLint("MissingPermission")
class HidLink(
    private val context: Context,
    private val lastHost: () -> String?,
    private val onState: (LinkState) -> Unit,
    private val onTouchpadSeen: (String) -> Unit = {},
) {
    private companion object {
        const val TAG = "HidLink"
        const val REGISTER_WAIT_MS = 3000L
        const val RECONNECT_MS = 2000L
        /** Between letting go of one computer and calling the next. */
        const val SWITCH_MS = 300L
        const val RECONNECT_TRIES = 3
        /** A device that is there answers within some seconds. Android itself would try for up to 30. */
        const val CALL_MS = 10_000L
        /** Longest wait for Android to say that a call we gave up is over. */
        const val HANG_UP_MS = 1000L
        /** A device that does not take this phone for a trackpad hangs up well before this. */
        const val STEADY_MS = 3000L
    }

    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var connected: BluetoothDevice? = null
    private var opened = false
    /** Android keeps a requested proxy across Bluetooth off/on and reconnects it by itself. */
    private var proxyRequested = false
    var registered = false
        private set
    /**
     * Registered with the touchpad in [Descriptor]? A device looks at it when it pairs and keeps
     * what it saw, so switching between paired devices never needs another registration.
     */
    var touchpad = false
        private set
    private var registerAgain = false
    /** Waits for the registration that [registerAs] asked for. */
    private var whenRegistered: (() -> Unit)? = null
    private var triesLeft = 0
    private var steady = false
    /**
     * The other device ended a steady connection. If it did so because it forgot this phone,
     * Android keeps a note of that by mistake, and at the next disconnect it forgets whichever
     * device is connected by then. Registering again clears the note.
     */
    private var stale = false
    private var lettingGo = false
    /** The device that answers but hangs up at once, every time. It has to be paired again. */
    var refusedBy: Host? = null
        private set
    /** Address the user picked, or the last host; null once they disconnect on purpose. */
    private var target: String? = null
    /** The computer we are switching away from. If it calls back meanwhile, it is turned down. */
    private var leaving: String? = null
    /** The device being called. Until that ends Android refuses every other call, in and out. */
    private var calling: BluetoothDevice? = null

    var state: LinkState = LinkState.Starting
        private set(value) {
            if (field == value) return
            field = value
            onState(value)
        }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(plugged: BluetoothDevice?, isRegistered: Boolean) {
            Log.d(TAG, "registered=$isRegistered")
            registered = isRegistered
            if (!opened) return
            if (isRegistered) {
                if (connected == null) state = LinkState.Ready
                target = target ?: lastHost()
                triesLeft = RECONNECT_TRIES
                reconnect()
                whenRegistered?.let { whenRegistered = null; it() }
            } else {
                connected = null
                callEnded()
                if (registerAgain) {
                    register()
                } else if (state != LinkState.BluetoothOff) {
                    state = LinkState.Starting
                    expectRegistration()
                }
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, newState: Int) {
            Log.d(TAG, "connection state=$newState")
            if (!opened) return
            when (newState) {
                BluetoothProfile.STATE_DISCONNECTING -> lettingGo = true // only when this phone ends it
                BluetoothProfile.STATE_CONNECTING -> state = LinkState.Connecting(host(device))
                BluetoothProfile.STATE_CONNECTED -> {
                    main.removeCallbacks(reconnectTask)
                    callEnded()
                    connected = device
                    if (device.address == leaving && target != leaving && triesLeft > 0) {
                        hid?.disconnect(device)
                        return
                    }
                    leaving = null
                    target = device.address
                    steady = false
                    lettingGo = false
                    main.removeCallbacks(steadyTask)
                    main.postDelayed(steadyTask, STEADY_MS)
                    state = LinkState.Connected(host(device))
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (connected != null && connected != device) return
                    // A late word about a call given up earlier says nothing about the present one.
                    if (connected == null && calling != null && calling != device) return
                    val refused = connected != null && !steady && target == device.address && triesLeft <= 0
                    refusedBy = if (refused) host(device) else null
                    if (connected != null && steady && !lettingGo) stale = true
                    connected = null
                    main.removeCallbacks(steadyTask)
                    gone(device)
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val size = Report.size(id.toInt())
            val feature = if (type == BluetoothHidDevice.REPORT_TYPE_FEATURE) Report.feature(id.toInt()) else null
            if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && size > 0) {
                hid?.replyReport(device, type, id, ByteArray(size))
            } else if (feature != null) {
                Log.d(TAG, "asked for feature $id")
                hid?.replyReport(device, type, id, feature)
                onTouchpadSeen(device.address) // only a device that knows the touchpad asks
            } else {
                hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)
            }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }
    }

    /** Calls the device we want next, or the same one again after a pause. */
    private fun gone(device: BluetoothDevice) {
        callEnded()
        if (state == LinkState.BluetoothOff) return
        val next = if (device.address != target && triesLeft > 0) bonded(target) else null
        state = if (next != null) LinkState.Connecting(host(next)) else LinkState.Ready
        main.removeCallbacks(reconnectTask)
        if (triesLeft > 0) main.postDelayed(reconnectTask, if (next != null) SWITCH_MS else RECONNECT_MS)
    }

    private fun callEnded() {
        calling = null
        main.removeCallbacks(hangUpTask)
        main.removeCallbacks(hungUpTask)
    }

    private val hangUpTask = Runnable { hangUp() }

    /** Android does not always report the end of a call it never really made. */
    private val hungUpTask = Runnable { calling?.let(::gone) }

    private fun hangUp() {
        val device = calling ?: return
        Log.d(TAG, "giving up the call")
        main.removeCallbacks(hangUpTask)
        main.removeCallbacks(hungUpTask)
        main.postDelayed(hungUpTask, HANG_UP_MS)
        hid?.disconnect(device)
    }

    private val registerCheck = Runnable {
        if (opened && !registered && state == LinkState.Starting) state = LinkState.Unsupported
    }

    /** Only now a lost connection is worth new calls, or a device that hangs up is called forever. */
    private val steadyTask = Runnable {
        if (connected != null) {
            steady = true
            triesLeft = RECONNECT_TRIES
        }
    }

    private val reconnectTask = Runnable { reconnect() }

    private val profile = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(id: Int, proxy: BluetoothProfile) {
            if (!opened) {
                adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy)
                return
            }
            hid = proxy as BluetoothHidDevice
            register()
        }

        override fun onServiceDisconnected(id: Int) {
            hid = null
            connected = null
            callEnded()
            registered = false
            if (opened && state != LinkState.BluetoothOff) state = LinkState.Starting
        }
    }

    /** Starts, or picks up again after Android dropped the registration in the background. */
    fun open() {
        val a = adapter
        when {
            a == null -> state = LinkState.Unsupported
            !a.isEnabled -> { opened = true; state = LinkState.BluetoothOff }
            !proxyRequested -> {
                opened = true
                state = LinkState.Starting
                proxyRequested = a.getProfileProxy(context, profile, BluetoothProfile.HID_DEVICE)
                if (!proxyRequested) state = LinkState.Unsupported
            }
            hid == null -> state = LinkState.Starting // onServiceConnected will register
            !registered -> register()
            connected == null -> { triesLeft = RECONNECT_TRIES; reconnect() }
        }
    }

    fun close() {
        opened = false
        whenRegistered = null
        proxyRequested = false
        main.removeCallbacksAndMessages(null)
        hid?.let {
            runCatching { it.unregisterApp() }
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it)
        }
        hid = null
        connected = null
        calling = null
        registered = false
    }

    fun onBluetoothSwitched(on: Boolean) {
        if (on) {
            open()
        } else {
            main.removeCallbacks(reconnectTask)
            connected = null
            callEnded()
            registered = false
            state = LinkState.BluetoothOff
        }
    }

    private fun register() {
        if (registered) return
        registerAgain = false
        stale = false
        state = LinkState.Starting
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Magic Screen", "Trackpad", "Magic Screen",
            BluetoothHidDevice.SUBCLASS1_COMBO, if (touchpad) Descriptor.WITH_TOUCHPAD else Descriptor.BYTES,
        )
        hid?.registerApp(sdp, null, null, context.mainExecutor, callback)
        // registerApp() can return false and still succeed: only the callback counts.
        expectRegistration()
    }

    /**
     * For the first registration. Devices that are paired already do not notice, and an Android
     * device that is paired again gets its touchpad however the user goes about it.
     */
    fun startAs(withTouchpad: Boolean) {
        if (!registered) touchpad = withTouchpad
    }

    /**
     * Only before pairing. Android gives no other way to change it than to register again, and
     * refuses that while a dialog covers the app. So whatever opens one belongs in [then].
     */
    fun registerAs(withTouchpad: Boolean, then: () -> Unit) {
        if (touchpad == withTouchpad && registered) return then()
        whenRegistered = then
        if (touchpad == withTouchpad) return open()
        touchpad = withTouchpad
        registerAgain = registered
        if (registered) hid?.unregisterApp()
    }

    private fun expectRegistration() {
        main.removeCallbacks(registerCheck)
        main.postDelayed(registerCheck, REGISTER_WAIT_MS)
    }

    /** Paired devices, computers first. */
    fun pairedHosts(): List<Host> = adapter?.bondedDevices.orEmpty()
        .sortedWith(
            compareBy(
                { it.bluetoothClass?.majorDeviceClass != BluetoothClass.Device.Major.COMPUTER },
                { it.name ?: it.address },
            )
        )
        .map(::host)

    /**
     * Also switches: a phone can be the trackpad of one computer at a time. The connected one is
     * connected afresh: some connections to a Mac refuse the fast rhythm for as long as they
     * last, the next one usually takes it. Android does not tell an app which kind it has.
     */
    fun connect(host: Host) {
        val current = connected
        target = host.address
        triesLeft = RECONNECT_TRIES
        leaving = (current ?: calling)?.address?.takeIf { it != host.address }
        // The rest happens when the old connection or call is gone, see gone().
        when {
            current != null -> hid?.disconnect(current)
            calling == null -> reconnect()
            calling?.address != host.address -> {
                state = LinkState.Connecting(host)
                hangUp()
            }
        }
    }

    fun disconnect() {
        triesLeft = 0
        target = null
        leaving = null
        main.removeCallbacks(reconnectTask)
        connected?.let { hid?.disconnect(it) } ?: hangUp()
    }

    private fun reconnect() {
        main.removeCallbacks(reconnectTask)
        if (!registered || connected != null || calling != null) return
        val device = bonded(target) ?: return
        if (stale) { // calls again as soon as it is registered
            stale = false
            registerAgain = hid?.unregisterApp() == true
            if (registerAgain) return
        }
        triesLeft--
        if (hid?.connect(device) != true) return
        calling = device
        main.postDelayed(hangUpTask, CALL_MS)
        state = LinkState.Connecting(host(device))
    }

    fun send(report: Report): Boolean {
        val device = connected ?: return true // nobody to send to: drop it
        return hid?.sendReport(device, report.id, report.bytes()) ?: false
    }

    private fun bonded(address: String?) = adapter?.bondedDevices?.firstOrNull { it.address == address }

    private fun host(d: BluetoothDevice) = Host(d.name ?: d.address, d.address,
        when (d.bluetoothClass?.majorDeviceClass) {
            BluetoothClass.Device.Major.COMPUTER -> Host.Kind.COMPUTER
            BluetoothClass.Device.Major.PHONE -> Host.Kind.PHONE
            else -> Host.Kind.OTHER
        })
}
