package com.magicscreen.trackpad

import android.Manifest.permission.BLUETOOTH_ADVERTISE
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import com.magicscreen.trackpad.hid.HidLink
import com.magicscreen.trackpad.hid.Host
import com.magicscreen.trackpad.hid.HostSystem
import com.magicscreen.trackpad.hid.LinkState
import com.magicscreen.trackpad.hid.ReportQueue
import com.magicscreen.trackpad.hid.SwitchingOutput
import com.magicscreen.trackpad.ui.HomeActions
import com.magicscreen.trackpad.ui.PadView
import com.magicscreen.trackpad.ui.devicesPanel
import com.magicscreen.trackpad.ui.homeScreen
import com.magicscreen.trackpad.ui.pairAgainPanel
import com.magicscreen.trackpad.ui.pairPanel
import com.magicscreen.trackpad.ui.settingsPanel

/** Connected: the pad. Otherwise: the connection screen. Settings on top of either. */
@SuppressLint("MissingPermission") // checked by hasPermission before every Bluetooth call
class MainActivity : Activity(), HomeActions {

    private companion object {
        const val KEEP_AWAKE_MS = 4000L
        /** The user may still be in the Bluetooth settings when the new device connects. */
        const val PAIRED_MS = 60_000L
        /** Leaves a new device the time to look at what this phone is, and to connect by itself. */
        const val CONNECT_PAIRED_MS = 4000L
    }

    private lateinit var prefs: Prefs
    private lateinit var link: HidLink
    private lateinit var queue: ReportQueue
    private lateinit var output: SwitchingOutput
    private lateinit var pad: PadView
    private lateinit var root: FrameLayout
    private var inSettings = false
    private var inDevices = false
    private var inPairing = false
    /** The device to pair again. It stays while the user is in the Bluetooth settings. */
    private var again: Host? = null
    private val askedAgain = HashSet<String>()
    /** What the user said the device is that will pair next. */
    private var pairingAs: HostSystem? = null

    private val hasPermission get() = checkSelfPermission(BLUETOOTH_CONNECT) == PERMISSION_GRANTED
    private val connectedHost get() = (link.state as? LinkState.Connected)?.host

    private val bluetoothSwitch = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> if (hasPermission) link.onBluetoothSwitched(true)
                BluetoothAdapter.STATE_OFF -> link.onBluetoothSwitched(false)
            }
        }
    }

    /**
     * A device that was just paired appears in the list. Whether it sees a touchpad shows only
     * when it connects, see [onTouchpadSeen].
     */
    private val bondChange = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            @Suppress("DEPRECATION") // the other one needs Android 13
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.address
            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                BluetoothDevice.BOND_BONDED -> if (device != null) {
                    pairingAs?.let {
                        prefs.chooseSystem(device, it)
                        root.postDelayed({ connectPaired(device) }, CONNECT_PAIRED_MS)
                    }
                    pairingAs = null
                    root.removeCallbacks(stopPairing)
                    root.postDelayed(stopPairing, PAIRED_MS)
                }
                BluetoothDevice.BOND_NONE -> if (device != null) prefs.setTouchpad(device, false)
            }
            render()
        }
    }

    private val stopPairing = Runnable { PairingService.stop(this) }

    /**
     * Android puts the Bluetooth link in a slow power-saving mode 5 s after the last
     * report, which makes the next touch lag. An empty movement now and then prevents it.
     */
    private val keepAwake = object : Runnable {
        override fun run() {
            if (connectedHost != null) output.move(0, 0)
            root.postDelayed(this, KEEP_AWAKE_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        prefs = Prefs(this)
        link = HidLink(applicationContext, { prefs.lastHost }, ::onLinkState, ::onTouchpadSeen)
        link.startAs(withTouchpad = prefs.wantsTouchpad())
        queue = ReportQueue(link::send)
        queue.start()
        output = SwitchingOutput({ prefs.system }) { queue.submit(*it) }
        pad = PadView(this, prefs, output, output::press) { openSettings() }
        pad.onHost = ::openDevices
        root = FrameLayout(this)
        setContentView(root)
        registerReceiver(bluetoothSwitch, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        registerReceiver(bondChange, IntentFilter("android.bluetooth.device.action.BOND_STATE_CHANGED"))
        if (!hasPermission) requestPermissions(arrayOf(BLUETOOTH_CONNECT, BLUETOOTH_ADVERTISE), 1)
        render()
    }

    /** Not onStart: Android can drop the registration under a dialog, which only pauses us. */
    override fun onResume() {
        super.onResume()
        if (hasPermission) link.open()
        render()
        root.removeCallbacks(keepAwake)
        root.post(keepAwake)
    }

    override fun onStop() {
        root.removeCallbacks(keepAwake)
        pad.reset()
        output.releaseAll()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(bluetoothSwitch)
        unregisterReceiver(bondChange)
        PairingService.stop(this)
        link.close()
        queue.stop()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars() else pad.reset()
    }

    private fun hideBars() {
        window.insetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (hasPermission) link.open()
        render()
    }

    /** The only proof: a pairing can succeed and still leave the other device with a mouse. */
    private fun onTouchpadSeen(address: String) {
        if (prefs.hasTouchpad(address)) return
        prefs.sawTouchpad(address)
        again = null
        render()
    }

    private fun onLinkState(state: LinkState) {
        if (state is LinkState.Connected) {
            prefs.lastHost = state.host.address
            if (state.host.kind == Host.Kind.PHONE && !prefs.hasChosenSystem()) prefs.chooseSystem(HostSystem.ANDROID)
            if (prefs.system != HostSystem.ANDROID || prefs.touchpad) again = null
            else if (askedAgain.add(state.host.address)) again = state.host
            queue.clear()
            output.releaseAll()
        } else {
            pad.reset()
            queue.clear()
            link.refusedBy?.let { again = it }
        }
        render()
    }

    private fun render() {
        val connected = connectedHost
        pad.hostName = connected?.name.orEmpty()
        val base = if (connected != null) pad else homeScreen(
            this,
            if (hasPermission) link.state else null,
            if (hasPermission) link.pairedHosts() else emptyList(),
            this,
        )
        if (base !== pad || pad.parent == null) {
            root.removeAllViews()
            root.addView(base)
        } else if (root.childCount > 1) {
            root.removeViewAt(1)
        }
        if (inSettings) {
            val inset = root.rootWindowInsets?.displayCutout?.safeInsetRight ?: 0
            root.addView(settingsPanel(this, prefs, connected, inset, onChange = pad::invalidate, onDisconnect = ::disconnect, onDone = ::closePanels, onSystem = ::render, onPairAgain = {
                again = connected
                inSettings = false
                render()
            }))
        }
        if (connected == null) inDevices = false
        if (inDevices) {
            val inset = root.rootWindowInsets?.displayCutout?.safeInsetLeft ?: 0
            val devices = link.pairedHosts().filter { it.kind != Host.Kind.OTHER || it.address == connected?.address }
            root.addView(devicesPanel(this, devices, connected, inset, onPick = { host ->
                closePanels()
                connect(host)
            }, onPair = {
                closePanels()
                pair()
            }, onDone = ::closePanels))
        }
        again?.let {
            val inset = root.rootWindowInsets?.displayCutout?.safeInsetLeft ?: 0
            root.addView(pairAgainPanel(this, it, inset, onPair = {
                pairAs(prefs.systemOf(it.address))
                again = it // the other steps are still to be read
                render()
            }, onDone = ::closePanels))
        }
        if (inPairing) {
            val inset = root.rootWindowInsets?.displayCutout?.safeInsetLeft ?: 0
            root.addView(pairPanel(this, inset, ::pairAs, ::closePanels))
        }
        if (connected != null && prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun closePanels() {
        inSettings = false
        inDevices = false
        inPairing = false
        again = null
        render()
    }

    /** Until the user connects again. */
    private fun disconnect() {
        prefs.lastHost = null
        link.disconnect()
        closePanels()
    }

    private fun openDevices() {
        pad.reset()
        inDevices = true
        render()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            inSettings || inDevices || inPairing || again != null -> closePanels()
            connectedHost != null -> openSettings() // a stray edge swipe must not drop the connection
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // ---- HomeActions ----

    override fun openSettings() {
        pad.reset()
        inSettings = true
        render()
    }

    override fun pair() {
        if (checkSelfPermission(BLUETOOTH_ADVERTISE) != PERMISSION_GRANTED) return askPermission()
        pad.reset()
        inPairing = true
        render()
    }

    private fun connectPaired(address: String) {
        if (connectedHost == null) link.pairedHosts().firstOrNull { it.address == address }?.let(link::connect)
    }

    private fun pairAs(system: HostSystem) {
        disconnect() // or the last device would come back first
        pairingAs = system
        root.removeCallbacks(stopPairing) // of the pairing before
        PairingService.start(this)
        link.registerAs(withTouchpad = system == HostSystem.ANDROID) {
            startActivity(
                Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, PairingService.PAIRING_S)
            )
        }
    }

    override fun retry() {
        link.close()
        link.open()
    }

    override fun turnOn() = startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))

    /** Android stops asking after two refusals, so go to the app's own settings page. */
    override fun askPermission() {
        if (shouldShowRequestPermissionRationale(BLUETOOTH_CONNECT)) {
            requestPermissions(arrayOf(BLUETOOTH_CONNECT, BLUETOOTH_ADVERTISE), 1)
        } else {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        }
    }

    override fun connect(host: Host) {
        pairingAs = null
        stopPairing.run()
        link.connect(host)
    }
}
