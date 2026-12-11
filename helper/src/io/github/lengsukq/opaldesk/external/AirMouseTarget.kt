package io.github.lengsukq.opaldesk.external

/** All implementations validate the same desktop owner before sending new input. */
internal interface AirMouseTarget {
    fun isAvailable(): Boolean
    fun move(dx: Float, dy: Float)
    fun primary(down: Boolean)
    fun secondary()
    fun scroll(h: Float, v: Float)
    fun cancel()
}

internal class LocalAirMouseTarget(
    private val valid: () -> Boolean,
    private val moveCursor: (Float, Float) -> Unit,
    private val button: (Boolean) -> Unit,
    private val rightClick: () -> Unit,
    private val wheel: (Float, Float) -> Unit,
    private val release: () -> Unit,
) : AirMouseTarget {
    override fun isAvailable() = valid()
    override fun move(dx: Float, dy: Float) { if (valid()) AirMouseDispatchScope.run { moveCursor(dx,dy) } }
    override fun primary(down: Boolean) { if (valid()) AirMouseDispatchScope.run { button(down) } }
    override fun secondary() { if (valid()) AirMouseDispatchScope.run(secondary = true) { rightClick() } }
    override fun scroll(h: Float, v: Float) { if (valid()) AirMouseDispatchScope.run { wheel(h,v) } }
    override fun cancel() {
        io.github.lengsukq.opaldesk.discardAirMousePendingWindowMoves()
        AirMouseDispatchScope.run { release() }
    }
}

/** Only covers synchronous synthetic dispatch from the air mouse. */
internal object AirMouseDispatchScope {
    private val local = ThreadLocal<Boolean>()
    val active: Boolean get() = local.get() != null
    val secondary: Boolean get() = local.get() == true
    fun run(secondary: Boolean = false, block: () -> Unit) {
        val old = local.get()
        local.set(secondary || old == true)
        try { block() } finally {
            if (old == null) local.remove() else local.set(old)
        }
    }
}
