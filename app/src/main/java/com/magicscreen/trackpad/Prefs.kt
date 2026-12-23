package com.magicscreen.trackpad

import android.content.Context
import android.content.SharedPreferences
import com.magicscreen.trackpad.gesture.GestureEngine
import com.magicscreen.trackpad.hid.HostSystem
import com.magicscreen.trackpad.hid.QuickKey
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * Settings, cached in memory because the gesture engine reads them on every touch. Those
 * about control are kept for each device ("pointerSpeed 00:11:…"). A device without its own
 * value has the one saved without an address, which is also what changes with no device.
 */
class Prefs(context: Context) : GestureEngine.Settings {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val perDevice = ArrayList<Cached<*>>()
    private var keys: Set<QuickKey>? = null

    /** The device in use, or the last one. */
    var lastHost: String? = store.getString("lastHost", null)
        set(v) {
            field = v
            store.edit().putString("lastHost", v).apply()
            load()
        }

    // ---- for each device ----

    override var naturalScroll by device(true)
    override var pointerSpeed by device(1f)
    override var scrollSpeed by device(1f)
    override var tapToClick by device(true)
    override var momentum by device(true)
    override var macApp by device(true)
    private var swipesPages by device(true)

    /** Only where sideways scrolling matters less: Android swipes with two fingers. */
    override var pageSwipe
        get() = swipesPages && system == HostSystem.WINDOWS
        set(v) { swipesPages = v }

    var system = HostSystem.MAC
        private set
    override val isMac get() = system == HostSystem.MAC
    override val androidSwipes get() = system == HostSystem.ANDROID
    override var touchpad = false
        private set

    /** Empty hides the sidebar. */
    var quickKeys: Set<QuickKey>
        get() = keys ?: savedKeys().also { keys = it }
        set(v) {
            keys = v
            showKeys()
            store.edit().putStringSet(key("quickKeys"), v.map { it.name }.toSet()).apply()
        }

    /** The [quickKeys] that [system] has, in order. */
    var shownKeys = emptyList<QuickKey>()
        private set

    // ---- for the phone ----

    var dotEffects by phone(true)
    /** While connected. The pad goes black by itself, see PadView. */
    var keepScreenOn by phone(true)
    var haptics by phone(true)
    var buttonOnRight by phone(false)
    /** Brightness of the resting dots, 0 (pure black) to 5. */
    var dots by phone(3)

    init { load() }

    private fun key(name: String) = lastHost?.let { "$name $it" } ?: name

    private fun load() {
        perDevice.forEach { it.forget() }
        system = systemOf(lastHost)
        touchpad = lastHost?.let(::hasTouchpad) ?: false
        keys = null
        showKeys()
    }

    private fun showKeys() {
        shownKeys = QuickKey.entries.filter { it in quickKeys && it.on(system) != null }
    }

    private fun savedKeys(): Set<QuickKey> {
        val own = store.getStringSet(key("quickKeys"), null)
        // Before settings were kept for each device there was no Back key to choose.
        val names = own ?: store.getStringSet("quickKeys", null)?.plus(QuickKey.BACK.name)
        return QuickKey.entries.filter { if (names != null) it.name in names else it.byDefault }.toSet()
    }

    fun systemOf(host: String?) =
        HostSystem.entries.firstOrNull { it.name == store.getString("system $host", null) } ?: HostSystem.MAC

    fun hasChosenSystem(host: String? = lastHost) = store.contains("system $host")

    fun chooseSystem(v: HostSystem) { lastHost?.let { chooseSystem(it, v) } }

    fun chooseSystem(host: String, v: HostSystem) {
        store.edit().putString("system $host", v.name).apply()
        if (host == lastHost) load()
    }

    /** Whether [host] has asked about the touchpad, so it surely sees one. */
    fun hasTouchpad(host: String) = store.getBoolean("sees touchpad $host", false) && systemOf(host) == HostSystem.ANDROID

    /** Is there an Android device? Even one that knows the touchpad may ask for it again. */
    fun wantsTouchpad() = store.all.any { (k, v) -> k.startsWith("system ") && v == HostSystem.ANDROID.name }

    /** [host] asked about the touchpad. Windows and Linux do too, so what the user chose stays. */
    fun sawTouchpad(host: String) {
        if (!hasChosenSystem(host)) chooseSystem(host, HostSystem.ANDROID)
        setTouchpad(host, true)
    }

    fun setTouchpad(host: String, v: Boolean) {
        store.edit().putBoolean("sees touchpad $host", v).apply()
        if (host == lastHost) load()
    }

    private fun <T : Any> device(default: T) = Cached(default) { key(it) }.also { perDevice += it }

    private fun <T : Any> phone(default: T) = Cached(default) { it }

    private inner class Cached<T : Any>(private val default: T, private val key: (String) -> String) :
        ReadWriteProperty<Any?, T> {
        private var value: T? = null

        fun forget() { value = null }

        @Suppress("UNCHECKED_CAST")
        override fun getValue(thisRef: Any?, property: KProperty<*>): T =
            value ?: ((store.all.let { it[key(property.name)] ?: it[property.name] } ?: default) as T).also { value = it }

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            this.value = value
            val k = key(property.name)
            store.edit().apply {
                when (value) {
                    is Boolean -> putBoolean(k, value)
                    is Int -> putInt(k, value)
                    is Float -> putFloat(k, value)
                    else -> error("cannot save $value")
                }
            }.apply()
        }
    }
}
