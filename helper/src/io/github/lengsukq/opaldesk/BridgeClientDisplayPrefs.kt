package io.github.lengsukq.opaldesk

import android.content.Context
import android.os.IBinder
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.external.ResolutionOutputChannel
import io.github.lengsukq.opaldesk.external.SlotResolutionAction
import io.github.lengsukq.opaldesk.external.SlotResolutionEvalInput
import io.github.lengsukq.opaldesk.external.SlotResolutionPolicy
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import io.github.lengsukq.opaldesk.prefs.WorkspaceProfileConfig
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.DexImeRuntimeState
import io.github.lengsukq.opaldesk.protocol.DexImeStateParser
import kotlin.math.roundToInt

internal fun BridgeClient.setExternalDisplayModeAsyncImpl(
    displayId: Int,
    width: Int,
    height: Int,
    fps: Float,
    scalingMode: Int,
    onDone: ((Boolean) -> Unit)?,
) {
    ioExec.execute {
        val svc = getService()
        val ok = if (svc != null) {
            transact(
                svc,
                BridgeProtocol.Tx.SET_EXTERNAL_DISPLAY_MODE,
                oneway = false,
                writeArgs = { d ->
                    d.writeInt(displayId)
                    d.writeInt(width)
                    d.writeInt(height)
                    d.writeInt((fps * 100f).toInt())
                    d.writeInt(scalingMode)
                },
            ) { it.readInt() != 0 } ?: false
        } else {
            false
        }
        if (ok) {
            if (displayId < 0) {
                val activeRemoteId = _remoteStatusFlow.value.desktopDisplayId
                remoteCustomResolutionOverriddenDisplayId =
                    if ((width > 0 || height > 0 || fps > 0f) && activeRemoteId > 0) activeRemoteId else -1
            } else if (displayId > 0) {
                externalNative1To1ActiveDisplayId =
                    if (scalingMode == BridgeProtocol.ExternalScaling.NATIVE_1TO1) displayId else -1
            }
            refreshRemoteStatus()
            refreshStatus()
            BridgeService.requestExternalDisplayRescan(0L)
            BridgeService.requestExternalDisplayRescan(350L)
        }
        if (onDone != null) mainHandler.post { onDone(ok) }
    }
}

internal fun BridgeClient.updateMouseTouchCompatibilityAsyncImpl(enabled: Boolean) {
    ioExec.execute {
        val svc = getService() ?: return@execute
        transact(svc, BridgeProtocol.Tx.UPDATE_DISPLAY_PREFS, oneway = false, writeArgs = { d ->
            repeat(5) { d.writeInt(-1) }
            d.writeInt(if (enabled) 1 else 0)
        }) { it.readInt() }
        refreshStatus()
    }
}

internal fun BridgeClient.updateFollowAppOrientationAsyncImpl(enabled: Boolean) {
    ioExec.execute {
        val svc = getService() ?: return@execute
        transact(svc, BridgeProtocol.Tx.UPDATE_DISPLAY_PREFS, oneway = false, writeArgs = { d ->
            repeat(4) { d.writeInt(-1) }
            d.writeInt(if (enabled) 1 else 0)
        }) { it.readInt() }
        refreshStatus()
    }
}

internal fun BridgeClient.updateDefaultWindowPresetAsyncImpl(preset: Int) {
    if (preset !in BridgeProtocol.WindowPreset.PORTRAIT..BridgeProtocol.WindowPreset.DESKTOP) return
    ioExec.execute {
        val svc = getService() ?: return@execute
        transact(svc, BridgeProtocol.Tx.UPDATE_DISPLAY_PREFS, oneway = false, writeArgs = { d ->
            d.writeInt(-1) // Leave FPS unchanged.
            d.writeInt(-1) // Leave DPI unchanged.
            d.writeInt(-1) // Leave supersampling unchanged.
            d.writeInt(preset)
        }) { it.readInt() }
        refreshStatus()
    }
}

internal fun BridgeClient.setHostScreenPowerAsyncImpl(screenOn: Boolean, onDone: ((Boolean) -> Unit)?) {
    val requestedBinder = currentBinderFast()
    val originGrant = DesktopSessionCoordinator.commandGrant()
    desktopControlExec.execute {
        val svc = requestedBinder?.takeIf { currentBinderFast() === it && DesktopSessionCoordinator.isControlOriginCurrent(originGrant) }
        val start = android.os.SystemClock.elapsedRealtime()
        OpalLogStore.i("ScreenPower", "request on=$screenOn daemon=${svc != null} previouslyOff=${_statusFlow.value.hostScreenOff} cast=${_remoteStatusFlow.value.connected}")
        val ok = if (svc != null) {
            transact(
                svc,
                BridgeProtocol.Tx.SET_HOST_SCREEN_POWER,
                oneway = false,
                writeArgs = { d -> d.writeInt(if (screenOn) 1 else 0) },
            ) { it.readInt() != 0 } ?: false
        } else {
            false
        }
        refreshStatus()
        val result = "result on=$screenOn ok=$ok reportedOff=${_statusFlow.value.hostScreenOff} elapsedMs=${android.os.SystemClock.elapsedRealtime() - start}"
        if (ok) OpalLogStore.i("ScreenPower", result) else OpalLogStore.w("ScreenPower", result)
        if (onDone != null) mainHandler.post { onDone(ok) }
    }
}

internal fun BridgeClient.tryWakeHostScreenFromKeyEventImpl(event: android.view.KeyEvent): Boolean {
    if (!_statusFlow.value.hostScreenOff) return false
    val isWakeKey = when (event.keyCode) {
        android.view.KeyEvent.KEYCODE_VOLUME_UP,
        android.view.KeyEvent.KEYCODE_VOLUME_DOWN,
        android.view.KeyEvent.KEYCODE_POWER,
        android.view.KeyEvent.KEYCODE_WAKEUP -> true
        else -> false
    }
    if (!isWakeKey) return false
    if (event.action == android.view.KeyEvent.ACTION_DOWN) {
        setHostScreenPowerAsync(true)
    }
    return true
}

internal fun BridgeClient.updateDisplayPrefsAsyncImpl(
    targetFps: Int,
    windowDpiScalePct: Int,
    windowSupersampleMode: Int,
) {
    ProfileConfigStore.persistWorkingDisplayPrefs(
        ctx = appContext,
        targetFps = targetFps,
        windowDpiScalePct = windowDpiScalePct,
    )
    ioExec.execute {
        val svc = getService() ?: return@execute
        transact(
            svc,
            BridgeProtocol.Tx.UPDATE_DISPLAY_PREFS,
            oneway = false,
            writeArgs = { d ->
                d.writeInt(targetFps)
                d.writeInt(windowDpiScalePct)
                if (windowSupersampleMode >= 0) {
                    d.writeInt(windowSupersampleMode)
                }
            },
        ) { it.readInt() }
        refreshStatus()
        refreshSceneSnapshot()
    }
}

internal fun BridgeClient.launchExternalDesktopOnDisplayAsyncImpl(
    displayId: Int,
    isWireless: Boolean,
    reservation: PhysicalLaunchGrant,
    launchToken: Long,
    onDone: ((Boolean) -> Unit)?,
) {
    if (displayId <= 0) {
        if (onDone != null) mainHandler.post { onDone(false) }
        return
    }
    ioExec.execute {
        val svc = reservation.daemon.takeIf { currentBinderFast() === it }
        val ok = if (svc != null) {
            transact(
                svc,
                BridgeProtocol.Tx.LAUNCH_EXTERNAL_DESKTOP,
                oneway = false,
                writeArgs = { d ->
                    d.writeInt(displayId)
                    d.writeInt(if (isWireless) 1 else 0)
                    d.writeLong(reservation.generation)
                    d.writeLong(launchToken)
                },
            ) { it.readInt() != 0 } ?: false
        } else {
            false
        }
        if (onDone != null) mainHandler.post { onDone(ok) }
    }
}

internal fun BridgeClient.enableConnectedExternalDisplaysAsyncImpl(
    onDone: ((Int) -> Unit)?,
) {
    ioExec.execute {
        val svc = getService()
        val enabledCount = if (svc != null) {
            runCatching {
                transact(
                    svc,
                    BridgeProtocol.Tx.ENABLE_CONNECTED_EXTERNAL_DISPLAYS,
                    oneway = false,
                    writeArgs = {},
                ) { r ->
                    if (r.dataAvail() >= 4) r.readInt() else 0
                }
            }.getOrNull() ?: 0
        } else {
            0
        }
        if (enabledCount > 0) {
            BridgeService.requestExternalDisplayRescan(150L)
            BridgeService.requestExternalDisplayRescan(600L)
        }
        if (onDone != null) mainHandler.post { onDone(enabledCount) }
    }
}

internal fun BridgeClient.setExcludeExternalAppsFromRecentsAsyncImpl(
    ctx: Context?,
    enabled: Boolean,
    onDone: ((Boolean) -> Unit)?,
) {
    bindAppContext(ctx)
    AppPrefs.setExcludeExternalAppsFromRecents(ctx ?: appContext, enabled)
    ioExec.execute {
        val svc = getService()
        val ok = if (svc != null) {
            transact(
                svc,
                BridgeProtocol.Tx.SET_EXCLUDE_FROM_RECENTS,
                oneway = false,
                writeArgs = { d -> d.writeInt(if (enabled) 1 else 0) },
            ) { it.readInt() != 0 } ?: false
        } else {
            false
        }
        if (ok) {
            refreshStatus()
        }
        if (onDone != null) mainHandler.post { onDone(ok) }
    }
}

internal fun BridgeClient.setGlobalCustomDpiAsyncImpl(ctx: Context?, globalCustomDpi: Int) {
    bindAppContext(ctx)
    val updated = ProfileConfigStore.setWorkingGlobalCustomDpi(globalCustomDpi)
    val gen = globalDpiGen.incrementAndGet()
    dpiExec.execute {
        if (globalDpiGen.get() != gen) return@execute
        val svc = getService() ?: return@execute
        transact(
            svc,
            BridgeProtocol.Tx.SET_ADVANCED_DPI_CONFIG,
            oneway = false,
            writeArgs = { d ->
                d.writeInt(updated.globalCustomDpi)
                d.writeInt(0)
                d.writeString("")
            },
        ) { it.readInt() }
        if (globalDpiGen.get() == gen) {
            refreshStatus()
            refreshSceneSnapshot()
        }
    }
}

internal fun BridgeClient.setAppCustomDpiAsyncImpl(ctx: Context?, pkg: String, customDpi: Int) {
    bindAppContext(ctx)
    val clamped = ProfileConfigStore.normalizeAppDisplayPreference(customDpi)
    ProfileConfigStore.persistWorkingAppDisplayPreference(ctx, pkg, clamped)
    val gen = globalDpiGen.incrementAndGet()
    appDpiGenByPkg[pkg] = gen
    dpiExec.execute {
        if (appDpiGenByPkg[pkg] != gen) return@execute
        val svc = getService() ?: return@execute
        transact(
            svc,
            BridgeProtocol.Tx.SET_APP_CUSTOM_DPI,
            oneway = false,
            writeArgs = { d ->
                d.writeString(pkg)
                d.writeInt(clamped)
            },
        ) { it.readInt() }
        if (appDpiGenByPkg[pkg] == gen) {
            refreshSceneSnapshot()
        }
    }
}

internal fun BridgeClient.syncProfileToDaemonAsyncImpl(
    profile: WorkspaceProfileConfig,
    onDone: (() -> Unit)?,
) {
    ioExec.execute {
        val svc = getService()
        if (svc != null) {
            syncProfileToDaemonSync(svc, profile)
            refreshStatus()
            refreshSceneSnapshot()
        }
        if (onDone != null) mainHandler.post(onDone)
    }
}

internal fun BridgeClient.dispatchSlotResolutionAction(
    targetDisplayId: Int,
    action: SlotResolutionAction,
    slotId: Int,
    reason: String,
) {
    when (action) {
        is SlotResolutionAction.ApplyCustom -> {
            OpalLogStore.i(
                "Slots",
                "Applying Slot ${slotId + 1} custom resolution ${action.spec.width}x${action.spec.height}@${action.spec.fps}Hz " +
                    "(scaling=${action.scalingMode}) [$reason]",
            )
            setExternalDisplayModeAsync(
                displayId = targetDisplayId,
                width = action.spec.width,
                height = action.spec.height,
                fps = action.spec.fps.toFloat(),
                scalingMode = action.scalingMode,
            )
        }
        is SlotResolutionAction.ApplyNative1To1 -> {
            OpalLogStore.i(
                "Slots",
                "Applying Slot ${slotId + 1} 1:1 native ${action.nativeWidth}x${action.nativeHeight} [$reason]",
            )
            setExternalDisplayModeAsync(
                displayId = targetDisplayId,
                width = action.nativeWidth,
                height = action.nativeHeight,
                fps = 0f,
                scalingMode = BridgeProtocol.ExternalScaling.NATIVE_1TO1,
            )
        }
        is SlotResolutionAction.AutoNormalizeNative -> {
            OpalLogStore.i(
                "Slots",
                "Auto-normalizing displayId=$targetDisplayId to native ${action.nativeWidth}x${action.nativeHeight} [$reason]",
            )
            setExternalDisplayModeAsync(
                displayId = targetDisplayId,
                width = action.nativeWidth,
                height = action.nativeHeight,
                fps = 0f,
                scalingMode = BridgeProtocol.ExternalScaling.SMART_AUTO,
            )
        }
        is SlotResolutionAction.RestoreNative -> {
            OpalLogStore.i(
                "Slots",
                "Restoring native/negotiated resolution for Slot ${slotId + 1} (scaling=${action.scalingMode}) [$reason]",
            )
            setExternalDisplayModeAsync(
                displayId = targetDisplayId,
                width = 0,
                height = 0,
                fps = 0f,
                scalingMode = action.scalingMode,
            )
        }
        SlotResolutionAction.NoOp -> Unit
    }
}

internal fun BridgeClient.applySlotResolutionForCurrentOutputImpl(
    slot: WorkspaceProfileConfig,
    ext: BridgeService.ExternalDisplayInfo?,
    remote: io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus,
    previousNative1To1Active: Boolean,
    restoreNativeIfUnset: Boolean,
    reason: String,
) {
    if (!_statusFlow.value.connected) return
    // GameStream negotiates its own resolution before PLAY. Never apply a
    // local/OpalCast slot to the active Moonlight output.
    if (remote.moonlightActive) return
    when {
        ext != null -> {
            val action = SlotResolutionPolicy.evaluate(
                SlotResolutionEvalInput(
                    channel = ResolutionOutputChannel.EXTERNAL_DISPLAY,
                    slot = slot,
                    currentWidth = ext.width,
                    currentHeight = ext.height,
                    currentFps = ext.refreshRateHz,
                    nativeWidth = ext.nativeWidth,
                    nativeHeight = ext.nativeHeight,
                    isCustomSizeOverride = ext.isCustomSizeOverride,
                    previousNative1To1Active = previousNative1To1Active ||
                        externalNative1To1ActiveDisplayId == ext.displayId,
                    hasAnisotropyDistortion = ext.hasAnisotropyDistortion,
                    mirrorCollapsed = ext.logicalMirrorCollapsed,
                    restoreNativeIfUnset = restoreNativeIfUnset,
                ),
            )
            dispatchSlotResolutionAction(
                targetDisplayId = ext.displayId,
                action = action,
                slotId = slot.id,
                reason = "${reason}_ext",
            )
        }
        remote.hasActiveDesktopCast -> {
            val curHz = (remote.fpsX100 / 100f).roundToInt().coerceAtLeast(24)
            val isOverridden = remoteCustomResolutionOverriddenDisplayId > 0 &&
                remoteCustomResolutionOverriddenDisplayId == remote.desktopDisplayId
            val action = SlotResolutionPolicy.evaluate(
                SlotResolutionEvalInput(
                    channel = ResolutionOutputChannel.REMOTE_CAST,
                    slot = slot,
                    currentWidth = remote.width,
                    currentHeight = remote.height,
                    currentFps = curHz,
                    isCustomSizeOverride = isOverridden,
                    restoreNativeIfUnset = restoreNativeIfUnset,
                ),
            )
            dispatchSlotResolutionAction(
                targetDisplayId = -1,
                action = action,
                slotId = slot.id,
                reason = "${reason}_cast",
            )
        }
    }
}

internal fun BridgeClient.switchProfileSlotAndApplyDisplayAsyncImpl(
    ctx: Context?,
    slotId: Int,
    onDone: ((WorkspaceProfileConfig) -> Unit)?,
) {
    bindAppContext(ctx)
    val previousSlot = ProfileConfigStore.workingConfig
    val loaded = ProfileConfigStore.loadSlot(ctx, slotId)
    val ext = BridgeService.externalDisplayFlow.value
    val remote = _remoteStatusFlow.value

    applySlotResolutionForCurrentOutputImpl(
        slot = loaded,
        ext = ext,
        remote = remote,
        previousNative1To1Active = previousSlot.externalNative1To1,
        restoreNativeIfUnset = true,
        reason = "manual_switch",
    )

    syncProfileToDaemonAsyncImpl(loaded) {
        onDone?.invoke(loaded)
    }
}

internal fun BridgeClient.syncProfileToDaemonSync(
    svc: IBinder,
    profile: WorkspaceProfileConfig,
    reconnect: Boolean = false,
) {
    transact(
        svc,
        BridgeProtocol.Tx.UPDATE_COMPOSITOR_CONFIG,
        oneway = false,
        writeArgs = { d ->
            d.writeInt(profile.inputBackendMode)
            d.writeInt(profile.maxVdCount)
            d.writeInt(-1)
            d.writeInt(-1)
            d.writeInt(-1)
        },
    ) { it.readInt() }
    transact(
        svc,
        BridgeProtocol.Tx.UPDATE_DISPLAY_PREFS,
        oneway = false,
        writeArgs = { d ->
            d.writeInt(profile.targetFps)
            d.writeInt(profile.windowDpiScalePct)
        },
    ) { it.readInt() }
    // Reconnection must not replace the daemon's newer persisted window memory
    // with the last explicitly saved slot. Explicit slot switches still apply
    // their saved bounds, without dropping entries absent from the slot.
    if (reconnect) {
        val json = transact(svc, BridgeProtocol.Tx.GET_ADVANCED_CONFIG_STATE, oneway = false, writeArgs = {}) {
            it.readString().orEmpty()
        }
        ProfileConfigStore.mergeDaemonBoundsIntoWorking(json)
    } else {
        transact(
            svc,
            BridgeProtocol.Tx.SYNC_APP_WINDOW_BOUNDS,
            oneway = false,
            writeArgs = { d -> d.writeString(profile.formatAppBoundsForDaemon()) },
        ) { it.readInt() }
    }
    transact(
        svc,
        BridgeProtocol.Tx.SET_ADVANCED_DPI_CONFIG,
        oneway = false,
        writeArgs = { d ->
            d.writeInt(profile.globalCustomDpi)
            d.writeInt(1)
            d.writeString(profile.formatAppDpisForDaemon())
        },
    ) { it.readInt() }
}

internal fun BridgeClient.pullDaemonWindowBoundsSyncImpl() {
    val svc = getService() ?: return
    val json = transact(svc, BridgeProtocol.Tx.GET_ADVANCED_CONFIG_STATE, oneway = false, writeArgs = {}) {
        it.readString().orEmpty()
    }
    ProfileConfigStore.mergeDaemonBoundsIntoWorking(json)
}

internal fun BridgeClient.pullDaemonWindowBoundsAsyncImpl(onDone: (() -> Unit)?) {
    ioExec.execute {
        pullDaemonWindowBoundsSync()
        if (onDone != null) mainHandler.post(onDone)
    }
}

internal data class PendingExternalMouseTarget(
    val mode: Int,
    val externalDisplayId: Int,
)

internal fun BridgeClient.replayPendingMouseTargetsSync(svc: IBinder) {
    // Replay after a reconnect only re-applies **manual** intent + pin lifecycle. Automatic switches
    // are session-scoped and are never persisted or replayed.
    //
    // The gate must be released on EVERY exit path (superseded, stale binder, no binder), otherwise a
    // manual selection that lands between scheduling and execution would leave this binder with
    // `replayCompleted` false forever and every automatic switch would be refused.
    // Read-only: a replay queued on an old binder must not invalidate a live manual command that is
    // already queued on the new one.
    val generation = currentManualMouseTargetGeneration()
    val binderAtSchedule = svc
    val originGrant = DesktopSessionCoordinator.commandGrant()
    desktopControlExec.execute {
        try {
            if (currentBinderFast() !== binderAtSchedule ||
                !DesktopSessionCoordinator.isControlOriginCurrent(originGrant)) return@execute
            // Pin lifecycle is not a manual target intent: replay it even if a manual selection
            // superseded the target generation, otherwise Display 0 pinning would be lost.
            if (localDesktopMousePinned) {
                transact(svc, BridgeProtocol.Tx.SET_MOUSE_TARGET, oneway = false, writeArgs = { d ->
                    d.writeInt(BridgeProtocol.MouseTarget.PIN_LOCAL_DISPLAY0)
                    d.writeInt(-1)
                }) { it.readInt() }
            }
            val pendingExt = pendingExternalMouseTarget
            if (isCurrentManualMouseTargetGeneration(generation) &&
                pendingExt != null && pendingExt.externalDisplayId > android.view.Display.DEFAULT_DISPLAY
            ) {
                transact(svc, BridgeProtocol.Tx.SET_MOUSE_TARGET, oneway = false, writeArgs = { d ->
                    d.writeInt(pendingExt.mode)
                    d.writeInt(pendingExt.externalDisplayId)
                }) { it.readInt() }
            }
        } finally {
            // Only the *current* binder may be marked ready. A late-finishing initialisation of an
            // older binder must not overwrite the readiness of a newer one (B may finish before A).
            if (currentBinderFast() === binderAtSchedule) markReplayCompleted(binderAtSchedule)
        }
    }
}

internal fun BridgeClient.setMouseTargetAsyncImpl(
    targetMode: Int,
    externalDisplayId: Int,
    onDone: ((Int) -> Unit)?,
    persist: Boolean = true,
) {
    if (persist) pendingExternalMouseTarget = if (
        externalDisplayId > android.view.Display.DEFAULT_DISPLAY &&
        targetMode != BridgeProtocol.MouseTarget.RELEASE_EXTERNAL
    ) {
        PendingExternalMouseTarget(targetMode, externalDisplayId)
    } else {
        null
    }
    val generation = nextManualMouseTargetGeneration()
    enqueueTargetCommand(targetMode, externalDisplayId, generation, isAuto = false, persist = persist) { result ->
        onDone?.invoke((result as? BridgeClient.MouseTargetResult.Acknowledged)?.boundMouseCount ?: 0)
    }
}

/**
 * Automatic edge switch. Never writes [pendingExternalMouseTarget] (so a reconnect cannot replay it),
 * carries its own generation, and validates the owning session in the worker right before sending.
 */
internal fun BridgeClient.setAutoMouseTargetAsyncImpl(
    targetMode: Int,
    externalDisplayId: Int,
    validity: BridgeClient.AutoEdgeValidity,
    entryTarget: BridgeClient.AutoEdgeEntryTarget? = null,
    onResult: ((BridgeClient.MouseTargetResult) -> Unit)?,
) {
    val generation = nextAutoMouseTargetGeneration()
    enqueueTargetCommand(
        targetMode = targetMode,
        externalDisplayId = externalDisplayId,
        generation = generation,
        isAuto = true,
        persist = false,
        validity = validity,
        entryTarget = entryTarget,
    ) { result ->
        onResult?.invoke(result)
    }
}

internal fun BridgeClient.syncMouseAutoEdgeConfigAsyncImpl(
    enabled: Boolean,
    externalDisplayId: Int,
    layout: List<io.github.lengsukq.opaldesk.external.ArrangedDisplay>,
    seedDisplayId: Int,
    seedX: Float,
    seedY: Float,
    onResult: ((Boolean) -> Unit)?,
) {
    val requestedBinder = currentBinderFast()
    val originGrant = DesktopSessionCoordinator.commandGrant()
    desktopControlExec.execute {
        val svc = requestedBinder?.takeIf {
            currentBinderFast() === it && DesktopSessionCoordinator.isControlOriginCurrent(originGrant)
        }
        val active = if (svc != null) {
            runCatching {
                transact(
                    svc,
                    BridgeProtocol.Tx.SET_MOUSE_AUTO_EDGE_CONFIG,
                    oneway = false,
                    writeArgs = { d ->
                        d.writeInt(if (enabled) 1 else 0)
                        d.writeInt(externalDisplayId)
                        val safeLayout = if (enabled) {
                            layout.take(io.github.lengsukq.opaldesk.external.DisplayArrangementPolicy.MAX_DISPLAYS)
                        } else {
                            emptyList()
                        }
                        d.writeInt(safeLayout.size)
                        for (disp in safeLayout) {
                            d.writeInt(disp.displayId)
                            d.writeInt(disp.x)
                            d.writeInt(disp.y)
                            d.writeInt(disp.widthPx)
                            d.writeInt(disp.heightPx)
                        }
                        val hasSeed = seedDisplayId >= 0 && seedX.isFinite() && seedY.isFinite()
                        d.writeInt(if (hasSeed) 1 else 0)
                        d.writeInt(if (hasSeed) seedDisplayId else -1)
                        d.writeFloat(if (hasSeed) seedX else 0f)
                        d.writeFloat(if (hasSeed) seedY else 0f)
                    },
                ) { r ->
                    r.dataAvail() >= 4 && r.readInt() != 0
                }
            }.getOrNull() ?: false
        } else {
            false
        }
        if (onResult != null) {
            mainHandler.post { onResult(active) }
        }
    }
}

private fun BridgeClient.enqueueTargetCommand(
    targetMode: Int,
    externalDisplayId: Int,
    generation: Long,
    isAuto: Boolean,
    persist: Boolean,
    validity: BridgeClient.AutoEdgeValidity? = null,
    entryTarget: BridgeClient.AutoEdgeEntryTarget? = null,
    onResult: ((BridgeClient.MouseTargetResult) -> Unit)?,
) {
    if (isAuto) {
        // Defensive: automatic intent must never occupy the reconnect replay slot.
        check(
            !io.github.lengsukq.opaldesk.external.MouseTargetQueuePolicy.shouldPersistForReplay(
                io.github.lengsukq.opaldesk.external.MouseTargetQueuePolicy.IntentKind.AUTO_TARGET,
            ),
        )
    }
    val requestedBinder = currentBinderFast()
    val originGrant = DesktopSessionCoordinator.commandGrant()
    desktopControlExec.execute {
        // A command belongs to the binder and desktop owner that submitted it.
        val svc = requestedBinder?.takeIf {
            currentBinderFast() === it && DesktopSessionCoordinator.isControlOriginCurrent(originGrant)
        }
        val generationCurrent = if (isAuto) {
            isCurrentAutoMouseTargetGeneration(generation)
        } else {
            isCurrentManualMouseTargetGeneration(generation)
        }
        val kind = if (isAuto) {
            io.github.lengsukq.opaldesk.external.MouseTargetQueuePolicy.IntentKind.AUTO_TARGET
        } else {
            io.github.lengsukq.opaldesk.external.MouseTargetQueuePolicy.IntentKind.MANUAL_TARGET
        }
        val autoValid = !isAuto || isAutoValiditySatisfied(svc, validity)
        val send = io.github.lengsukq.opaldesk.external.MouseTargetQueuePolicy
            .shouldSend(kind, generationCurrent, autoValid)
        if (!send) {
            onResult?.let { cb -> mainHandler.post { cb(BridgeClient.MouseTargetResult.Stale) } }
            return@execute
        }
        val bound = if (svc != null) {
            runCatching {
                transact(
                    svc,
                    BridgeProtocol.Tx.SET_MOUSE_TARGET,
                    oneway = false,
                    writeArgs = { d ->
                        d.writeInt(targetMode)
                        d.writeInt(externalDisplayId)
                        // The upstream protocol's optional persist flag precedes the entry-position extension.
                        val hasEntry = entryTarget != null && entryTarget.entryEdgeCode != BridgeProtocol.MouseEntryEdge.NONE
                        if (!persist || hasEntry) d.writeInt(if (persist) 1 else 0)
                        if (entryTarget != null && hasEntry) {
                            d.writeInt(1)
                            d.writeInt(entryTarget.entryEdgeCode)
                            d.writeFloat(entryTarget.entryX)
                            d.writeFloat(entryTarget.entryY)
                            d.writeInt(entryTarget.targetWidthPx)
                            d.writeInt(entryTarget.targetHeightPx)
                        }
                    },
                ) { r ->
                    r.readInt()
                    if (r.dataAvail() >= 4) r.readInt() else 0
                }
            }.getOrNull()
        } else {
            null
        }
        refreshStatus()
        refreshDexImeState()
        mainHandler.post {
            onResult?.invoke(
                if (bound == null) {
                    BridgeClient.MouseTargetResult.Unavailable
                } else {
                    BridgeClient.MouseTargetResult.Acknowledged(bound)
                },
            )
        }
    }
}

/** Owner + session + epoch must still match when the command reaches the worker. */
private fun BridgeClient.isAutoValiditySatisfied(
    svc: IBinder?,
    validity: BridgeClient.AutoEdgeValidity?,
): Boolean {
    val v = validity ?: return false
    val session = io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge.sessionFlow.value
    if (!session.isPhysicalActive) return false
    if (session.displayId != v.externalDisplayId) return false
    if (io.github.lengsukq.opaldesk.external.ExternalInputRescue.owns(v.externalDisplayId)) return false
    if (!isCurrentAutoRequest(v.requestId)) return false
    // A request that sat in the queue past its deadline must never reach the daemon.
    // Same comparison as the policy (now >= deadline): never send a request the policy has expired.
    if (android.os.SystemClock.uptimeMillis() >= v.deadlineUptimeMs) return false
    // The policy epoch advanced (hotplug / rotation / arrangement / remote / manual): stale.
    if (v.currentEpoch() != v.epoch) return false
    if (io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge.sessionFlow.value.isRemoteCastDisplay) return false
    // Reconnect ordering: never let an auto switch run before the new binder's manual replay.
    if (!isReplayCompletedFor(svc)) return false
    return io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge.isOwner(v.ownerToken)
}

internal fun BridgeClient.setLocalDesktopMousePinAsyncImpl(pinned: Boolean) {
    localDesktopMousePinned = pinned
    val mode = if (pinned) {
        BridgeProtocol.MouseTarget.PIN_LOCAL_DISPLAY0
    } else {
        BridgeProtocol.MouseTarget.UNPIN_LOCAL_DISPLAY0
    }
    val requestedBinder = currentBinderFast()
    val originGrant = DesktopSessionCoordinator.commandGrant()
    desktopControlExec.execute {
        val svc = requestedBinder?.takeIf { currentBinderFast() === it && DesktopSessionCoordinator.isControlOriginCurrent(originGrant) } ?: return@execute
        transact(
            svc,
            BridgeProtocol.Tx.SET_MOUSE_TARGET,
            oneway = false,
            writeArgs = { d ->
                d.writeInt(mode)
                d.writeInt(-1)
            },
        ) { it.readInt() }
        refreshDexImeState()
    }
}

internal fun BridgeClient.releaseExternalMouseRoutingAsyncImpl() {
    pendingExternalMouseTarget = null
    invalidateAutoMouseTargetIntents()
    val requestedBinder = currentBinderFast()
    val originGrant = DesktopSessionCoordinator.commandGrant()
    desktopControlExec.execute {
        val svc = requestedBinder?.takeIf { currentBinderFast() === it && DesktopSessionCoordinator.isControlOriginCurrent(originGrant) } ?: return@execute
        transact(
            svc,
            BridgeProtocol.Tx.SET_MOUSE_TARGET,
            oneway = false,
            writeArgs = { d ->
                d.writeInt(BridgeProtocol.MouseTarget.RELEASE_EXTERNAL)
                d.writeInt(-1)
            },
        ) { it.readInt() }
        refreshStatus()
        refreshDexImeState()
    }
}

internal fun BridgeClient.onHostTaskRemovedImpl(hasPhysicalExternal: Boolean) {
    localDesktopMousePinned = false
    if (!hasPhysicalExternal) pendingExternalMouseTarget = null
    invalidateAutoMouseTargetIntents()
    val requestedBinder = currentBinderFast()
    val originGrant = DesktopSessionCoordinator.commandGrant()
    desktopControlExec.execute {
        val start = android.os.SystemClock.elapsedRealtime()
        val svc = requestedBinder?.takeIf { currentBinderFast() === it && DesktopSessionCoordinator.isControlOriginCurrent(originGrant) } ?: run {
            OpalLogStore.w("InputFocus", "task_removed skipped daemon_disconnected")
            return@execute
        }
        if (_statusFlow.value.hostScreenOff && !_remoteStatusFlow.value.connected && !hasPhysicalExternal) {
            val wakeResult = transact(
                svc,
                BridgeProtocol.Tx.SET_HOST_SCREEN_POWER,
                oneway = false,
                writeArgs = { d -> d.writeInt(1) },
            ) { it.readInt() }
            OpalLogStore.i("InputFocus", "task_removed wake_result=$wakeResult")
        }
        val releaseMode = if (!hasPhysicalExternal && !_remoteStatusFlow.value.connected) {
            BridgeProtocol.MouseTarget.RELEASE_EXTERNAL
        } else {
            BridgeProtocol.MouseTarget.UNPIN_LOCAL_DISPLAY0
        }
        val result = transact(
            svc,
            BridgeProtocol.Tx.SET_MOUSE_TARGET,
            oneway = false,
            writeArgs = { d ->
                d.writeInt(releaseMode)
                d.writeInt(-1)
            },
        ) { it.readInt() }
        refreshStatus()
        OpalLogStore.i("InputFocus", "task_removed releaseMode=$releaseMode result=$result ext=$hasPhysicalExternal cast=${_remoteStatusFlow.value.connected} elapsedMs=${android.os.SystemClock.elapsedRealtime() - start}")
    }
}

internal fun BridgeClient.setPointerSpeedAsyncImpl(sensitivity: Float) {
    inputExec.execute {
        val svc = getService() ?: return@execute
        transact(
            svc,
            BridgeProtocol.Tx.SET_POINTER_SPEED,
            oneway = true,
            writeArgs = { d -> d.writeFloat(sensitivity) },
            readReply = { Unit },
        )
    }
}

internal fun BridgeClient.sendLocalImeFocus(
    focused: Boolean,
    hostDisplayId: Int,
    oneway: Boolean,
    onAck: (() -> Unit)?,
) {
    val original = currentBinderFast()
    val grant = DesktopSessionCoordinator.commandGrant()
    inputExec.execute {
        val svc = original?.takeIf { currentBinderFast() === it && DesktopSessionCoordinator.isControlOriginCurrent(grant) }
        if (svc != null) {
            transact(
                svc,
                BridgeProtocol.Tx.SET_LOCAL_IME_FOCUS,
                oneway = oneway,
                writeArgs = { d ->
                    d.writeInt(if (focused) 1 else 0)
                    d.writeInt(hostDisplayId.coerceAtLeast(0))
                },
                readReply = { r -> if (!oneway && r.dataAvail() >= 4) r.readInt() else 1 },
            )
        }
        if (onAck != null) {
            mainHandler.post(onAck)
        }
    }
}

internal fun BridgeClient.syncDexImeConfigSync(svc: IBinder, ctx: Context) {
    val displayMode = AppPrefs.getDexImeDisplayMode(ctx)
    val lockedIme = AppPrefs.getDexLockedImeId(ctx)
    val muteOnCast = AppPrefs.isMuteHostImeOnCastEnabled(ctx)
    val hardKbd = AppPrefs.getHardKbdSoftImeMode(ctx)
    val autoBridgeCast = AppPrefs.isAutoBridgeImeOnCastEnabled(ctx)
    transact(svc, BridgeProtocol.Tx.SET_DEX_IME_CONFIG, oneway = false, writeArgs = { d ->
        d.writeInt(displayMode)
        d.writeString(lockedIme)
        d.writeInt(if (muteOnCast) 1 else 0)
        d.writeInt(hardKbd)
        d.writeInt(if (autoBridgeCast) 1 else 0)
    }) { r ->
        r.readInt()
        if (r.dataAvail() > 0) r.readString()
    }
}

internal fun BridgeClient.setDexImeConfigAsyncImpl(
    ctx: Context?,
    displayMode: Int,
    lockedImeId: String,
    muteHostOnCast: Boolean,
    showWithHardKbd: Int,
    autoBridgeImeOnCast: Boolean,
    onDone: ((ok: Boolean, activeImeId: String) -> Unit)?,
) {
    if (ctx != null) {
        AppPrefs.setDexImeDisplayMode(ctx, displayMode)
        AppPrefs.setDexLockedImeId(ctx, lockedImeId)
        AppPrefs.setMuteHostImeOnCastEnabled(ctx, muteHostOnCast)
        AppPrefs.setHardKbdSoftImeMode(ctx, showWithHardKbd)
        AppPrefs.setAutoBridgeImeOnCastEnabled(ctx, autoBridgeImeOnCast)
    }
    ioExec.execute {
        val svc = getService()
        if (svc == null) {
            if (onDone != null) mainHandler.post { onDone(false, "") }
            return@execute
        }
        val result = transact(svc, BridgeProtocol.Tx.SET_DEX_IME_CONFIG, oneway = false, writeArgs = { d ->
            d.writeInt(displayMode)
            d.writeString(lockedImeId.trim())
            d.writeInt(if (muteHostOnCast) 1 else 0)
            d.writeInt(showWithHardKbd)
            d.writeInt(if (autoBridgeImeOnCast) 1 else 0)
        }) { r ->
            val ok = r.readInt() != 0
            val activeIme = if (r.dataAvail() > 0) r.readString().orEmpty() else ""
            ok to activeIme
        }
        refreshDexImeState()
        if (onDone != null) {
            mainHandler.post { onDone(result?.first == true, result?.second.orEmpty()) }
        }
    }
}

internal fun BridgeClient.setDexImeSessionActiveImpl(tag: String, active: Boolean) {
    val wasActive = activeDexSessionTags.isNotEmpty()
    if (active) {
        activeDexSessionTags.add(tag)
    } else {
        activeDexSessionTags.remove(tag)
    }
    val nowActive = activeDexSessionTags.isNotEmpty()
    io.github.lengsukq.opaldesk.input.BetaPeripheralLockClient.onSessionChanged()
    if (wasActive == nowActive) return
    val requestedBinder = currentBinderFast()
    val originGrant = DesktopSessionCoordinator.commandGrant()
    desktopControlExec.execute {
        val svc = requestedBinder?.takeIf { currentBinderFast() === it && DesktopSessionCoordinator.isControlOriginCurrent(originGrant) } ?: return@execute
        transact(svc, BridgeProtocol.Tx.SET_DEX_IME_SESSION_ACTIVE, oneway = false, writeArgs = { d ->
            d.writeInt(if (nowActive) 1 else 0)
        }) { it.readInt() }
        refreshDexImeState()
    }
}

internal fun BridgeClient.refreshDexImeStateImpl(): DexImeRuntimeState {
    val svc = getService()
    if (svc == null) {
        val empty = DexImeRuntimeState()
        _imeStateFlow.value = empty
        return empty
    }
    val json = transact(svc, BridgeProtocol.Tx.GET_SYSTEM_IME_STATE, oneway = false, writeArgs = {}) { r ->
        r.readString().orEmpty()
    }
    return DexImeStateParser.parse(json).also { _imeStateFlow.value = it }
}

internal fun BridgeClient.refreshDexImeStateAsyncImpl(onDone: ((DexImeRuntimeState) -> Unit)?) {
    ioExec.execute {
        val state = refreshDexImeState()
        if (onDone != null) mainHandler.post { onDone(state) }
    }
}

internal fun BridgeClient.notifyBridgeImeEventAsyncImpl(
    eventType: Int,
    imeDisplayId: Int,
    inputType: Int,
    pkg: String,
    onYieldResult: ((String) -> Unit)?,
) {
    inputExec.execute {
        val svc = getService()
        if (svc == null) {
            if (onYieldResult != null) mainHandler.post { onYieldResult("") }
            return@execute
        }
        val oneway = onYieldResult == null && eventType != BridgeProtocol.BridgeImeEvent.YIELD_TO_DISPLAY0
        val yieldedImeId = transact(
            svc,
            BridgeProtocol.Tx.NOTIFY_BRIDGE_IME_EVENT,
            oneway = oneway,
            writeArgs = { d ->
                d.writeInt(eventType)
                d.writeInt(imeDisplayId)
                d.writeInt(inputType)
                d.writeString(pkg)
            },
        ) { r ->
            if (!oneway) {
                r.readInt()
                if (r.dataAvail() > 0) r.readString().orEmpty() else ""
            } else {
                ""
            }
        }.orEmpty()
        if (eventType == BridgeProtocol.BridgeImeEvent.YIELD_TO_DISPLAY0) {
            ioExec.execute { refreshDexImeState() }
        }
        if (onYieldResult != null) {
            mainHandler.post { onYieldResult(yieldedImeId) }
        }
    }
}
