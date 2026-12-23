package com.magicscreen.trackpad

import com.magicscreen.trackpad.gesture.*
import com.magicscreen.trackpad.hid.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class HidTest {
    private data class Field(val report: Int, val usage: Int, val lMin: Int, val lMax: Int, val pMin: Int, val pMax: Int, val exp: Int)

    /** Reads the descriptor the way a host does. */
    private fun parse(d: ByteArray): Pair<Map<Int, Int>, List<Field>> {
        val bits = HashMap<Int, Int>(); val fields = mutableListOf<Field>()
        var i = 0; var id = 0; var page = 0; var size = 0; var count = 0; var depth = 0
        var lMin = 0; var lMax = 0; var pMin = 0; var pMax = 0; var exp = 0
        val usages = mutableListOf<Int>()
        while (i < d.size) {
            val b = d[i].toInt() and 0xFF
            val n = intArrayOf(0, 1, 2, 4)[b and 3]
            var u = 0
            for (k in 0 until n) u = u or ((d[i + 1 + k].toInt() and 0xFF) shl (8 * k))
            val s = when (n) { 1 -> u.toByte().toInt(); 2 -> u.toShort().toInt(); else -> u }
            i += 1 + n
            when (b and 0xFC) {
                0x04 -> page = u; 0x14 -> lMin = s; 0x24 -> lMax = s; 0x34 -> pMin = s; 0x44 -> pMax = s
                0x54 -> exp = u; 0x74 -> size = u; 0x84 -> id = u; 0x94 -> count = u
                0x08 -> usages += (page shl 16) or u
                0xA0 -> { depth++; usages.clear() }
                0xC0 -> depth--
                0x80 -> {
                    bits.merge(id, size * count, Int::plus)
                    usages.forEach { fields += Field(id, it, lMin, lMax, pMin, pMax, exp) }
                    usages.clear()
                }
            }
        }
        assertEquals(0, depth)
        return bits to fields
    }

    @Test fun reportSizesMatchTheDescriptor() {
        val (bits, _) = parse(Descriptor.BYTES)
        for (r in listOf(Report.Keys(), Report.Mouse(0), Report.Consumer())) {
            assertEquals(bits[r.id], r.bytes().size * 8)
            assertEquals(Report.size(r.id), r.bytes().size)
        }
    }

    /** Same arithmetic as IOHIDEventService::determineResolution in macOS. */
    @Test fun macSeesAFineWheelAndADefaultPointer() {
        val fields = parse(Descriptor.BYTES).second
        fun resolution(usage: Int): Int {
            val f = fields.single { it.report == 2 && it.usage == usage }
            if (f.pMin == f.lMin || f.pMax == f.lMax || f.pMax == f.pMin) return 0
            assertEquals(0, f.exp)
            return (f.lMax - f.lMin) / (f.pMax - f.pMin)
        }
        assertEquals(Descriptor.SCROLL_CPI, resolution(0x10038))
        assertEquals(Descriptor.SCROLL_CPI, resolution(0xC0238))
        assertEquals(0, resolution(0x10030))
    }

    @Test fun theTouchpadIsAddedAndChangesNothingElse() {
        val (bits, fields) = parse(Descriptor.WITH_TOUCHPAD)
        val (oldBits, oldFields) = parse(Descriptor.BYTES)
        assertTrue(Descriptor.WITH_TOUCHPAD.size <= Descriptor.MAX_BYTES)
        assertEquals(oldFields, fields.take(oldFields.size))
        for ((id, n) in oldBits) assertEquals(n, bits[id])
        val r = Report.Touchpad(listOf(Touch(3, 10f, 20f), Touch(4, 9999f, -5f)), true, 0x1234)
        assertEquals(bits[4], r.bytes().size * 8)
        assertEquals(Report.size(4), r.bytes().size)
        val x = fields.first { it.report == 4 && it.usage == 0x10030 }
        assertEquals(Descriptor.PAD_W * 10, x.pMax)
        val b = r.bytes()
        assertArrayEquals(byteArrayOf(0x31, 200.toByte(), 0, 0x90.toByte(), 1, 0x41), b.copyOf(6))
        assertEquals(x.lMax, (b[6].toInt() and 0xFF) or (b[7].toInt() and 0xFF shl 8)) // stays on the pad
        assertEquals(listOf<Byte>(0, 0), b.slice(8..9))
        assertEquals(listOf<Byte>(0x34, 0x12, 2, 0), b.slice(20..23))
        assertEquals(256, Report.feature(6)!!.size)
        assertNull(Report.feature(2))
    }

    @Test fun androidFingersAreAlwaysLifted() {
        val sent = mutableListOf<Report>()
        val out = AndroidOutput { sent += it }
        val f = listOf(Touch(0, 10f, 10f), Touch(1, 30f, 10f))
        out.fingers(f, false)
        out.releaseAll()
        val up = sent[1] as Report.Touchpad
        assertFalse(up.down)
        assertEquals((sent[0] as Report.Touchpad).fingers, up.fingers)
        sent.clear(); out.releaseAll()
        assertTrue(sent.none { it is Report.Touchpad })
    }

    @Test fun mouseBytes() {
        assertArrayEquals(byteArrayOf(1, 0x2C, 1, -1, -1, 5, 0, 0, 0), Report.Mouse(1, 300, -1, 5).bytes())
    }

    @Test fun everyShortcutEndsReleased() {
        val sent = mutableListOf<Report>()
        for (out in listOf(MacOutput { sent += it }, WindowsOutput { sent += it }, AndroidOutput { sent += it })) {
            for (s in Shortcut.entries) {
                sent.clear(); out.shortcut(s)
                assertTrue("$s", sent.last() == Report.Keys() || sent.last() == Report.Consumer())
                assertTrue(sent.size >= 2)
            }
            for (k in QuickKey.entries) {
                sent.clear(); out.press(k)
                if (k.on(when (out) { is MacOutput -> HostSystem.MAC; is WindowsOutput -> HostSystem.WINDOWS; else -> HostSystem.ANDROID }) == null) assertTrue(sent.isEmpty())
                else assertTrue("$k", sent.last() == Report.Keys() || sent.last() == Report.Consumer())
            }
        }
    }

    @Test fun pinchHoldsItsKeysOnceAndLetsGo() {
        val sent = mutableListOf<Report>()
        val out = MacOutput { sent += it }
        out.pinch(5); out.pinch(6); out.pinch(-7); out.pinchEnd(); out.pinchEnd()
        assertEquals(
            listOf(Report.Keys(0x0F), Report.Mouse(0, wheel = 5), Report.Mouse(0, wheel = 6),
                Report.Keys(0x8F), Report.Mouse(0, wheel = 7), Report.Keys()),
            sent)
    }

    @Test fun draggingKeepsTheButtonDown() {
        val sent = mutableListOf<Report>()
        val out = MacOutput { sent += it }
        out.hold(true); out.move(5, 0); out.hold(false); out.move(1, 0)
        assertEquals(listOf(1, 1, 0, 0), sent.map { (it as Report.Mouse).buttons })
    }

    @Test fun queueMergesMovesButNeverClicks() {
        val sent = CopyOnWriteArrayList<Report>()
        val q = ReportQueue { sent.add(it) }
        repeat(50) { q.submit(Report.Mouse(0, 2, 1)) }
        q.submit(Report.Mouse(1), Report.Mouse(0), Report.Mouse(1), Report.Mouse(0))
        q.submit(Report.Mouse(0, 7))
        q.start(); Thread.sleep(300); q.stop()
        assertEquals(
            listOf(Report.Mouse(0, 100, 50), Report.Mouse(1), Report.Mouse(0), Report.Mouse(1), Report.Mouse(0), Report.Mouse(0, 7)),
            sent.toList())
    }

    @Test fun windowsScrollsInWholeNotchesTheRightWay() {
        val sent = mutableListOf<Report>()
        val out = WindowsOutput { sent += it }
        // An inch of finger, in small steps: fingers going up, so towards the end of the page.
        repeat(Descriptor.SCROLL_CPI) { out.scroll(1, 0) }
        assertEquals(6, sent.size)
        assertTrue(sent.all { it == Report.Mouse(0, wheel = -1) })
        sent.clear()
        out.scroll(0, 40)
        assertEquals(listOf<Report>(Report.Mouse(0, pan = -1)), sent)
    }

    @Test fun windowsZoomsWithCtrlHeld() {
        val sent = mutableListOf<Report>()
        val out = WindowsOutput { sent += it }
        out.pinch(50); out.pinchEnd()
        assertTrue(sent.isEmpty())
        out.pinch(100); out.pinch(-100); out.pinchEnd(); out.pinchEnd()
        assertEquals(listOf(Report.Keys(1), Report.Mouse(0, wheel = 1), Report.Mouse(0, wheel = -1), Report.Keys()), sent)
    }

    @Test fun quickKeysOnBothSystems() {
        val sent = mutableListOf<Report>()
        val pc = WindowsOutput { sent += it }
        val mac = MacOutput { sent += it }
        fun pressed(out: HostOutput, k: QuickKey): Report.Keys {
            sent.clear(); out.press(k)
            return sent.filterIsInstance<Report.Keys>().single { it.key != 0 }
        }
        assertEquals(Report.Keys(8, 0x06), pressed(mac, QuickKey.COPY))
        assertEquals(Report.Keys(1, 0x06), pressed(pc, QuickKey.COPY))
        assertEquals(Report.Keys(1, 0x1C), pressed(pc, QuickKey.REDO))
        assertEquals(Report.Keys(0x0A, 0x16), pressed(pc, QuickKey.SHOT_AREA))
        assertEquals(Report.Keys(4, 0x46), pressed(pc, QuickKey.SHOT_COPY))
        assertEquals(Report.Keys(4, 0x2B), pressed(pc, QuickKey.SWITCH_APP))
        assertEquals(Report.Keys(0, 0x29), pressed(pc, QuickKey.ESC))
    }

    @Test fun androidUsesItsSystemKeys() {
        val sent = mutableListOf<Report>()
        val out = SwitchingOutput({ HostSystem.ANDROID }) { sent += it }
        fun consumer() = sent.filterIsInstance<Report.Consumer>().map { it.usage }.also { sent.clear() }
        out.shortcut(Shortcut.BACK)
        assertEquals(listOf(0x224, 0), consumer())
        out.shortcut(Shortcut.MISSION_CONTROL)
        assertTrue(Report.Keys(8, 0x2B) in sent && sent.last() == Report.Keys())
        out.press(QuickKey.SPOTLIGHT)
        assertEquals(listOf(0x221, 0), consumer())
        out.press(QuickKey.COPY)
        assertTrue(Report.Keys(1, 0x06) in sent)
    }
}
