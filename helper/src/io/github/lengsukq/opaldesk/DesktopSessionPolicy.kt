package io.github.lengsukq.opaldesk

/** Logical workspace ownership; discovery and background connections are not sessions. */
internal enum class DesktopSessionMode { IDLE, LOCAL, WIRED, WIRELESS, REMOTE_DESKTOP, REMOTE_APP, MOONLIGHT }

internal enum class DesktopSessionDecision { START, KEEP, EXIT_CURRENT_FIRST }

internal enum class DesktopSessionCapability { LOCAL_DESKTOP, PHONE_TRACKPAD, EXTERNAL_INPUT_RESCUE, WINDOW_MANAGEMENT, BACKGROUND_CONNECTION, FILE_TRANSFER }

internal object DesktopSessionPolicy {
    fun resolve(remoteConnected: Boolean, remoteDesktop: Boolean, moonlightActive: Boolean,
                physicalActive: Boolean, wireless: Boolean, localActive: Boolean = false): DesktopSessionMode = when {
        moonlightActive -> DesktopSessionMode.MOONLIGHT
        remoteConnected -> if (remoteDesktop) DesktopSessionMode.REMOTE_DESKTOP else DesktopSessionMode.REMOTE_APP
        physicalActive -> if (wireless) DesktopSessionMode.WIRELESS else DesktopSessionMode.WIRED
        localActive -> DesktopSessionMode.LOCAL
        else -> DesktopSessionMode.IDLE
    }

    /** No implicit replacement. Explicit exit must complete before a different workspace starts. */
    fun transition(current: DesktopSessionMode, target: DesktopSessionMode): DesktopSessionDecision = when {
        current == target -> DesktopSessionDecision.KEEP
        current == DesktopSessionMode.IDLE -> DesktopSessionDecision.START
        else -> DesktopSessionDecision.EXIT_CURRENT_FIRST
    }

    fun canEnterLocal(current: DesktopSessionMode): Boolean =
        transition(current, DesktopSessionMode.LOCAL) != DesktopSessionDecision.EXIT_CURRENT_FIRST

    fun allows(mode: DesktopSessionMode, capability: DesktopSessionCapability): Boolean = when (capability) {
        DesktopSessionCapability.LOCAL_DESKTOP -> canEnterLocal(mode)
        DesktopSessionCapability.PHONE_TRACKPAD -> mode in setOf(DesktopSessionMode.WIRED, DesktopSessionMode.WIRELESS, DesktopSessionMode.REMOTE_DESKTOP)
        DesktopSessionCapability.EXTERNAL_INPUT_RESCUE -> mode == DesktopSessionMode.WIRED || mode == DesktopSessionMode.WIRELESS
        DesktopSessionCapability.WINDOW_MANAGEMENT -> mode in setOf(DesktopSessionMode.LOCAL, DesktopSessionMode.WIRED, DesktopSessionMode.WIRELESS, DesktopSessionMode.REMOTE_DESKTOP)
        DesktopSessionCapability.BACKGROUND_CONNECTION, DesktopSessionCapability.FILE_TRANSFER -> true
    }
}

/** Owner identity prevents a stale Activity from releasing another Activity's workspace. */
internal class DesktopSessionLease {
    private var owner: Any? = null
    private var mode = DesktopSessionMode.IDLE

    @Synchronized fun current(): DesktopSessionMode = mode

    @Synchronized fun claim(candidate: Any, target: DesktopSessionMode): Boolean {
        require(target != DesktopSessionMode.IDLE)
        if (owner === candidate) return mode == target
        if (owner != null) return false
        owner = candidate
        mode = target
        return true
    }

    @Synchronized fun release(candidate: Any) {
        if (owner === candidate) {
            owner = null
            mode = DesktopSessionMode.IDLE
        }
    }

    @Synchronized fun reclassify(candidate: Any, target: DesktopSessionMode): Boolean {
        if (owner !== candidate || target == DesktopSessionMode.IDLE) return false
        mode = target
        return true
    }
}
