package io.github.lengsukq.opaldesk.ui

import io.github.lengsukq.opaldesk.DesktopSessionMode
import io.github.lengsukq.opaldesk.DesktopSessionPolicy

/** Never recommend disrupting a running session to reactivate the engine. */
internal enum class HostSessionStage { OFFLINE, REMOTE_DESKTOP, REMOTE_APP, EXTERNAL, REACTIVATE, READY }

internal fun hostSessionStage(
    engineConnected: Boolean, remoteConnected: Boolean, remoteDesktop: Boolean,
    externalActive: Boolean, restartRequired: Boolean,
): HostSessionStage {
    if (!engineConnected) return HostSessionStage.OFFLINE
    return when (DesktopSessionPolicy.resolve(remoteConnected, remoteDesktop, false, externalActive, false)) {
        DesktopSessionMode.REMOTE_DESKTOP -> HostSessionStage.REMOTE_DESKTOP
        DesktopSessionMode.REMOTE_APP -> HostSessionStage.REMOTE_APP
        DesktopSessionMode.WIRED, DesktopSessionMode.WIRELESS -> HostSessionStage.EXTERNAL
        else -> if (restartRequired) HostSessionStage.REACTIVATE else HostSessionStage.READY
    }
}

/** Keep full tab labels and 48dp touch targets instead of collapsing them at large font scales. */
internal fun hostNavOverflows(availableWidthDp: Float, fontScale: Float): Boolean =
    availableWidthDp < 304f * fontScale.coerceAtLeast(1f)

/** Use the panel's real width rather than orientation (including split-screen and font scaling). */
internal fun hostHeroSideBySide(availableWidthDp: Float, fontScale: Float): Boolean =
    availableWidthDp >= 520f * fontScale.coerceAtLeast(1f)

internal fun hostNavInline(availableWidthDp: Float, fontScale: Float): Boolean =
    availableWidthDp >= 560f * fontScale.coerceAtLeast(1f)
