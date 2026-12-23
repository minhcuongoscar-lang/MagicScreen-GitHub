// Adapted from "Bluetooth HID" by fnosari (Apache License 2.0), modified. See NOTICE.
package com.magicscreen.trackpad.hid

/**
 * Sends reports in order from one thread, at least [PACE_MS] from start to
 * start. That is just under the 8.3 ms of a 120 Hz touch screen, so a sample
 * normally leaves at once instead of waiting for the previous one. Movement that
 * arrives faster than the link is merged, so the pointer never lags behind the
 * finger. Clicks and keys are never merged, and are retried when refused.
 */
class ReportQueue(private val send: (Report) -> Boolean) {
    private companion object {
        const val PACE_MS = 7L
        const val RETRIES = 4
    }

    private val lock = Object()
    private val queue = ArrayDeque<Report>()
    private var running = false

    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
        }
        Thread(::loop, "hid-reports").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() = synchronized(lock) {
        running = false
        lock.notifyAll()
    }

    fun submit(vararg reports: Report) = synchronized(lock) {
        for (r in reports) {
            val last = queue.lastOrNull()
            // Only movement joins a report: a button change must stay a report of its own.
            if (r is Report.Mouse && r.isMotion && last is Report.Mouse && last.isMotion &&
                last.buttons == r.buttons
            ) {
                queue[queue.lastIndex] = last + r
            } else if (r is Report.Touchpad && queue.size > 1 && last != null && r.follows(last) && r.follows(queue[queue.lastIndex - 1])) {
                queue[queue.lastIndex] = r // never the first of a touch, which says where it began
            } else {
                queue.addLast(r)
            }
        }
        lock.notifyAll()
    }

    /** Drops what is waiting, for when the host is gone. */
    fun clear() = synchronized(lock) { queue.clear() }

    private fun loop() {
        var next = 0L
        while (true) {
            val report = synchronized(lock) {
                while (running && queue.isEmpty()) lock.wait()
                if (!running) return
                // Wait inside the lock's wait(), so movement can still merge meanwhile.
                while (true) {
                    val left = next - System.nanoTime() / 1_000_000
                    if (left <= 0) break
                    lock.wait(left)
                    if (!running) return
                }
                if (queue.isEmpty()) return@synchronized null
                queue.removeFirst()
            }
            next = System.nanoTime() / 1_000_000 + PACE_MS
            if (report != null) deliver(report)
        }
    }

    private fun deliver(report: Report) {
        repeat(RETRIES) {
            if (send(report)) return
            Thread.sleep(PACE_MS * 2)
        }
    }
}
