package io.github.lengsukq.opaldesk

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.app.Activity
import android.content.Context
import android.content.Intent
import io.github.lengsukq.opaldesk.compositor.drainWindowSurfaceOperations
import io.github.lengsukq.opaldesk.compositor.completeWindowSurfaceRelease
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge
import io.github.lengsukq.opaldesk.external.ExternalDesktopSession
import io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.asContextElement

internal data class DesktopRenderGrant(val daemon: IBinder, val owner: IBinder, val generation: Long, val remoteDisplayId: Int)
internal data class PhysicalLaunchGrant(val daemon: IBinder, val generation: Long, val displayId: Int)

internal fun Parcel.writeDesktopGrant(grant: DesktopRenderGrant?) {
    writeStrongBinder(grant?.owner)
    writeLong(grant?.generation ?: 0L)
}

internal enum class DesktopSessionPhase { IDLE, STARTING, ACTIVE, STOPPING, RECOVERING }

/**
 * Shared helper-side admission control. Daemon remote status and the existing external
 * session registry remain authoritative for their respective transports.
 */
internal object DesktopSessionCoordinator {
    private val lease = DesktopSessionLease()
    private val _leaseMode = MutableStateFlow(DesktopSessionMode.IDLE)
    val leaseMode = _leaseMode.asStateFlow()
    private val _phase = MutableStateFlow(DesktopSessionPhase.IDLE)
    val phase = _phase.asStateFlow()
    private var renderer: Any? = null
    private var grant: DesktopRenderGrant? = null
    private var afterRelease: (() -> Unit)? = null
    private var localEpoch = 0L
    private data class CommandOrigin(val grant: DesktopRenderGrant?)
    private val commandOrigin = ThreadLocal<CommandOrigin?>()

    fun commandContext(value: DesktopRenderGrant?): kotlin.coroutines.CoroutineContext =
        commandOrigin.asContextElement(CommandOrigin(value))

    @Synchronized fun commandGrant(): DesktopRenderGrant? {
        val origin = commandOrigin.get()
        return if (origin != null) origin.grant else grant
    }

    @Synchronized fun isControlOriginCurrent(value: DesktopRenderGrant?): Boolean =
        grant === value && (value == null || value.daemon === BridgeClient.currentBinderFast())

    @Synchronized fun idleEpoch(): Long? = localEpoch.takeIf { grant == null && _phase.value == DesktopSessionPhase.IDLE }
    @Synchronized fun isIdleEpochCurrent(value: Long): Boolean = idleEpoch() == value

    /** Cold shell launches receive the daemon Binder asynchronously; never block the UI waiting. */
    suspend fun awaitBinderAndDrain(ctx: Context, remoteDisplayId: Int = -1): Boolean {
        BridgeClient.requestBinder(ctx)
        return withTimeoutOrNull(4500L) {
            while (BridgeClient.currentBinderFast() == null || phase.value == DesktopSessionPhase.STOPPING ||
                phase.value == DesktopSessionPhase.RECOVERING || mustWaitForRemoteHandoff(remoteDisplayId)) delay(40L)
            true
        } ?: false
    }

    @Synchronized fun mustWaitForRemoteHandoff(displayId: Int): Boolean =
        displayId > 0 && grant?.remoteDisplayId?.let { it > 0 && it != displayId } == true

    fun reportRendererReady(value: DesktopRenderGrant) {
        BridgeClient.ioExec.execute {
            if (!isCurrent(value)) return@execute
            val accepted = BridgeClient.transact(value.daemon, BridgeProtocol.Tx.DESKTOP_RENDERER_READY, false, { p ->
                p.writeStrongBinder(value.owner)
                p.writeLong(value.generation)
            }) { it.readInt() != 0 }
            OpalLogStore.i("DesktopSession", "RendererReady generation=${value.generation} accepted=$accepted")
            if (accepted == true) BridgeClient.mainHandler.post {
                val owner = synchronized(this) { renderer.takeIf { isCurrent(value) } }
                (owner as? ExternalDesktopActivity)?.onRendererReady()
            }
        }
    }

    fun reservePhysicalLaunchAsync(displayId: Int, onDone: (PhysicalLaunchGrant?) -> Unit) {
        val daemon = BridgeClient.currentBinderFast()
        BridgeClient.desktopControlExec.execute {
            val token = daemon?.takeIf { BridgeClient.currentBinderFast() === it }?.let {
                BridgeClient.transact(it, BridgeProtocol.Tx.RESERVE_PHYSICAL_LAUNCH, false, { p ->
                    p.writeStrongBinder(BridgeProvider.procToken)
                    p.writeInt(displayId)
                }) { p -> p.readLong() }
            } ?: 0L
            BridgeClient.mainHandler.post {
                onDone(if (daemon != null && token > 0 && BridgeClient.currentBinderFast() === daemon)
                    PhysicalLaunchGrant(daemon, token, displayId) else null)
            }
        }
    }

    fun cancelPhysicalLaunch(value: PhysicalLaunchGrant) {
        BridgeClient.desktopControlExec.execute {
            if (BridgeClient.currentBinderFast() !== value.daemon) return@execute
            BridgeClient.transact(value.daemon, BridgeProtocol.Tx.CANCEL_PHYSICAL_LAUNCH, false,
                { it.writeLong(value.generation) }) { it.readInt() }
        }
    }

    fun abortPhysicalLaunch(token: Long) {
        val owner = synchronized(this) { renderer as? ExternalDesktopActivity }
        owner?.abortUnreadyPhysicalLaunch(token)
    }

    fun onDaemonIdentityChanged() {
        synchronized(this) {
            val old = grant
            if (old != null && BridgeClient.currentBinderFast() !== old.daemon) {
                BridgeClient.activeDexSessionTags.clear()
                BridgeClient.localDesktopMousePinned = false
                BridgeClient.pendingExternalMouseTarget = null
                if (_phase.value != DesktopSessionPhase.STOPPING) _phase.value = DesktopSessionPhase.RECOVERING
            }
        }
        BridgeClient.mainHandler.post {
            val owner = synchronized(this) {
                val old = grant
                if (old == null || BridgeClient.currentBinderFast() === old.daemon) null
                else if (_phase.value == DesktopSessionPhase.STOPPING) {
                    clearReleased(renderer, old)
                    null
                } else {
                    _phase.value = DesktopSessionPhase.RECOVERING
                    renderer
                }
            }
            if (owner is Activity && !owner.isFinishing && !owner.isDestroyed) owner.finish()
        }
    }

    private fun acquire(owner: Any, mode: DesktopSessionMode, remoteDisplayId: Int = -1,
                        reservation: Long = 0, physicalDisplay: Int = -1): Boolean {
        if (renderer === owner) return _phase.value == DesktopSessionPhase.ACTIVE && grant?.daemon === BridgeClient.currentBinderFast()
        if (renderer != null || !lease.claim(owner, mode)) return false
        localEpoch++
        _leaseMode.value = mode
        _phase.value = DesktopSessionPhase.STARTING
        val daemon = BridgeClient.currentBinderFast()
        val identity = Binder()
        val token = daemon?.let {
            BridgeClient.transact(it, BridgeProtocol.Tx.ACQUIRE_DESKTOP_OWNERSHIP, false, { p ->
                p.writeStrongBinder(BridgeProvider.procToken)
                p.writeStrongBinder(identity)
                p.writeInt(remoteDisplayId)
                p.writeLong(reservation)
                p.writeInt(physicalDisplay)
            }) { p -> p.readLong() }
        } ?: 0L
        if (daemon == null || token <= 0L) {
            lease.release(owner)
            _leaseMode.value = DesktopSessionMode.IDLE
            _phase.value = DesktopSessionPhase.IDLE
            OpalLogStore.w("DesktopSession", "Admission rejected mode=$mode display=$remoteDisplayId")
            return false
        }
        renderer = owner
        grant = DesktopRenderGrant(daemon, identity, token, remoteDisplayId)
        _leaseMode.value = mode
        _phase.value = DesktopSessionPhase.ACTIVE
        OpalLogStore.i("DesktopSession", "Acquired mode=$mode generation=$token display=$remoteDisplayId")
        return true
    }

    @Synchronized fun renderGrant(owner: Any): DesktopRenderGrant? = grant.takeIf { renderer === owner }
    @Synchronized fun hasGrant(value: DesktopRenderGrant): Boolean = grant === value
    @Synchronized fun ownsCurrentDaemon(owner: Any): Boolean =
        renderer === owner && grant?.daemon != null && grant?.daemon === BridgeClient.currentBinderFast()
    @Synchronized fun isCurrent(value: DesktopRenderGrant): Boolean =
        grant === value && _phase.value == DesktopSessionPhase.ACTIVE && BridgeClient.currentBinderFast() === value.daemon

    @Synchronized fun reclassifyLocalFallback(owner: Any) {
        if (renderer !== owner || _phase.value != DesktopSessionPhase.ACTIVE) return
        lease.reclassify(owner, DesktopSessionMode.LOCAL)
        _leaseMode.value = DesktopSessionMode.LOCAL
    }

    @Synchronized fun resumeLocalFallback(context: Context): Boolean {
        if (_phase.value != DesktopSessionPhase.ACTIVE || lease.current() != DesktopSessionMode.LOCAL ||
            renderer !is ExternalDesktopActivity) return false
        context.startActivity(Intent(context, ExternalDesktopActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(ExternalDesktopActivity.EXTRA_RESUME_LOCAL_FALLBACK, true)
        })
        return true
    }

    fun resolve(remote: RemoteStreamStatus, external: ExternalDesktopSession, held: DesktopSessionMode): DesktopSessionMode {
        val observed = DesktopSessionPolicy.resolve(
            remoteConnected = remote.connected,
            remoteDesktop = remote.hasActiveDesktopCast,
            moonlightActive = remote.moonlightActive,
            physicalActive = external.isPhysicalActive,
            wireless = external.isWirelessDisplay,
        )
        return if (observed != DesktopSessionMode.IDLE) observed else held
    }

    @Synchronized fun current(remote: RemoteStreamStatus = BridgeClient.remoteStatusFlow.value): DesktopSessionMode =
        resolve(remote, ExternalTrackpadBridge.sessionFlow.value, lease.current())

    fun canEnterLocal(remote: RemoteStreamStatus = BridgeClient.remoteStatusFlow.value): Boolean =
        phase.value != DesktopSessionPhase.STOPPING && phase.value != DesktopSessionPhase.RECOVERING &&
            DesktopSessionPolicy.allows(current(remote), DesktopSessionCapability.LOCAL_DESKTOP)

    @Synchronized fun claimLocal(owner: Any): Boolean {
        return canEnterLocal() && acquire(owner, DesktopSessionMode.LOCAL)
    }

    @Synchronized fun canProjectPhysical(wireless: Boolean, displayId: Int? = null): Boolean {
        if (phase.value == DesktopSessionPhase.STOPPING || phase.value == DesktopSessionPhase.RECOVERING) return false
        val target = if (wireless) DesktopSessionMode.WIRELESS else DesktopSessionMode.WIRED
        val external = ExternalTrackpadBridge.sessionFlow.value
        if (displayId != null && external.isPhysicalActive && external.displayId != displayId) return false
        return DesktopSessionPolicy.transition(current(), target) != DesktopSessionDecision.EXIT_CURRENT_FIRST
    }

    @Synchronized fun claimPhysical(owner: Any, wireless: Boolean, reservation: Long = 0, displayId: Int = -1): Boolean {
        val target = if (wireless) DesktopSessionMode.WIRELESS else DesktopSessionMode.WIRED
        return canProjectPhysical(wireless, displayId.takeIf { it > 0 }) &&
            acquire(owner, target, reservation = reservation, physicalDisplay = displayId)
    }

    @Synchronized fun claimRemote(owner: Any, displayId: Int): Boolean =
        acquire(owner, DesktopSessionMode.REMOTE_DESKTOP, displayId)

    private fun clearReleased(owner: Any?, old: DesktopRenderGrant) {
        if (owner == null || renderer !== owner || grant !== old) return
        lease.release(owner)
        completeWindowSurfaceRelease(old)
        localEpoch++
        renderer = null
        grant = null
        _leaseMode.value = DesktopSessionMode.IDLE
        _phase.value = DesktopSessionPhase.IDLE
        OpalLogStore.i("DesktopSession", "Released generation=${old.generation}")
        val continuation = afterRelease
        afterRelease = null
        if (continuation != null) continuation() else BridgeService.requestExternalAutoScan()
    }

    @Synchronized fun release(owner: Any, onReleased: (() -> Unit)? = null) {
        val old = grant ?: return
        if (renderer !== owner || _phase.value == DesktopSessionPhase.STOPPING) return
        afterRelease = onReleased
        _phase.value = DesktopSessionPhase.STOPPING
        // Called after composition disposal. Wait for earlier surface, input and control transactions.
        drainWindowSurfaceOperations {
            BridgeClient.inputExec.execute {
                BridgeClient.desktopControlExec.execute {
                    confirmRelease(owner, old, 0)
                }
            }
        }
    }

    private fun confirmRelease(owner: Any, old: DesktopRenderGrant, attempt: Int) {
        val released = BridgeClient.transact(old.daemon, BridgeProtocol.Tx.RELEASE_DESKTOP_OWNERSHIP, false, { p ->
            p.writeStrongBinder(old.owner)
            p.writeLong(old.generation)
        }) { it.readInt() != 0 }
        BridgeClient.mainHandler.post {
            synchronized(this) {
                if (renderer !== owner || grant !== old) return@synchronized
                if (released == true || BridgeClient.currentBinderFast() !== old.daemon) {
                    clearReleased(owner, old)
                } else if (attempt < 4) {
                    BridgeClient.mainHandler.postDelayed({
                        BridgeClient.desktopControlExec.execute { confirmRelease(owner, old, attempt + 1) }
                    }, 150L * (attempt + 1))
                } else {
                    OpalLogStore.w("DesktopSession", "Release unconfirmed generation=${old.generation}; restart engine to recover")
                }
            }
        }
    }
}
