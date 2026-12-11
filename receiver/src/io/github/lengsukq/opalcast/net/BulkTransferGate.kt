package io.github.lengsukq.opalcast.net

import java.io.Closeable
import java.util.Locale

/** Process-wide bulk file admission; control RPCs and casting remain independent. */
internal class BulkTransferGate(private val limit: Int = 2) {
    private val active = mutableMapOf<String, Any>()

    @Synchronized fun acquire(fingerprint: String): Closeable? {
        val device = fingerprint.lowercase(Locale.ROOT)
        if (device.isBlank() || active.containsKey(device) || active.size >= limit.coerceAtLeast(1)) return null
        val token = Any()
        active[device] = token
        return Closeable { release(device, token) }
    }

    @Synchronized private fun release(device: String, token: Any) {
        if (active[device] === token) active.remove(device)
    }
}
