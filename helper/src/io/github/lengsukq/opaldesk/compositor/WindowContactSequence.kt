package io.github.lengsukq.opaldesk.compositor

/** A contact must start and finish on the same live display, never on a restored replacement. */
internal class WindowContactSequence {
    data class Target(val displayId: Int, val uniqueId: String, val taskId: Int)

    private var target: Target? = null
    private var downTime: Long = 0L

    fun begin(time: Long, liveTarget: Target?) {
        downTime = time
        target = liveTarget
    }

    fun accepts(time: Long, liveTarget: Target?): Boolean =
        target != null && target == liveTarget && downTime == time

    fun finish() {
        target = null
        downTime = 0L
    }
}
