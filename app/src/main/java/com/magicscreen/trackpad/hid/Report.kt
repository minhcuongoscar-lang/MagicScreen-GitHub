package com.magicscreen.trackpad.hid

import com.magicscreen.trackpad.gesture.Touch

/** One input report of [Descriptor]; [bytes] excludes the report ID. */
sealed class Report(val id: Int) {
    abstract fun bytes(): ByteArray

    data class Keys(val modifiers: Int = 0, val key: Int = 0) : Report(1) {
        override fun bytes() = byteArrayOf(modifiers.toByte(), 0, key.toByte(), 0, 0, 0, 0, 0)
    }

    data class Mouse(
        val buttons: Int,
        val dx: Int = 0,
        val dy: Int = 0,
        val wheel: Int = 0,
        val pan: Int = 0,
    ) : Report(2) {
        val isMotion get() = dx != 0 || dy != 0 || wheel != 0 || pan != 0

        override fun bytes(): ByteArray {
            val out = ByteArray(9)
            out[0] = buttons.toByte()
            intArrayOf(dx, dy, wheel, pan).forEachIndexed { i, raw ->
                val v = raw.coerceIn(-Descriptor.AXIS_MAX, Descriptor.AXIS_MAX)
                out[1 + i * 2] = v.toByte()
                out[2 + i * 2] = (v shr 8).toByte()
            }
            return out
        }

        operator fun plus(o: Mouse) =
            Mouse(buttons, dx + o.dx, dy + o.dy, wheel + o.wheel, pan + o.pan)
    }

    data class Consumer(val usage: Int = 0) : Report(3) {
        override fun bytes() = byteArrayOf(usage.toByte(), (usage shr 8).toByte())
    }

    /** All fingers on the touchpad, in mm. Lifted ones are sent once more with [down] false. */
    data class Touchpad(val fingers: List<Touch>, val down: Boolean, val time: Int) : Report(4) {
        override fun bytes(): ByteArray {
            val out = ByteArray(24)
            fun put(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v shr 8).toByte() }
            fingers.take(Descriptor.PAD_FINGERS).forEachIndexed { i, f ->
                out[i * 5] = ((if (down) 1 else 0) or (f.id and 15 shl 4)).toByte()
                put(i * 5 + 1, (f.x.coerceIn(0f, Descriptor.PAD_W.toFloat()) * Descriptor.PAD_UNITS).toInt())
                put(i * 5 + 3, (f.y.coerceIn(0f, Descriptor.PAD_H.toFloat()) * Descriptor.PAD_UNITS).toInt())
            }
            put(20, time)
            out[22] = fingers.size.coerceAtMost(Descriptor.PAD_FINGERS).toByte()
            return out
        }

        /** The same fingers a moment later: then only the newest positions matter. */
        fun follows(o: Report) = o is Touchpad && o.down && down && o.fingers.map { it.id } == fingers.map { it.id }
    }

    companion object {
        /** What a feature report holds, for GET_REPORT. */
        fun feature(id: Int) = when (id) {
            5 -> byteArrayOf((0x10 or Descriptor.PAD_FINGERS).toByte())
            6 -> ByteArray(256)
            else -> null
        }

        /** Input payload size per report ID, for GET_REPORT. */
        fun size(id: Int) = when (id) { 1 -> 8; 2 -> 9; 3 -> 2; 4 -> 24; else -> 0 }
    }
}
