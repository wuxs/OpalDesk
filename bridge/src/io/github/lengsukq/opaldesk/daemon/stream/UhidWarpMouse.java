package io.github.lengsukq.opaldesk.daemon.stream;

import android.hardware.input.InputManager;
import android.os.SystemClock;

import java.io.Closeable;
import java.io.FileDescriptor;
import java.lang.reflect.Method;

/**
 * Lightweight persistent Linux {@code /dev/uhid} relative mouse used solely by the daemon to warp
 * the real system {@code PointerController} cursor to a display's entry edge after automatic screen
 * switching.
 *
 * <p>Named {@code "OpalDesk Virtual Cursor Warp"} on {@code BUS_VIRTUAL} so physical-mouse routing,
 * wake monitors, and auto-edge observers strictly exclude it.
 */
public final class UhidWarpMouse implements Closeable {
    public static final String DEVICE_NAME = "OpalDesk Virtual Cursor Warp";
    private static final long INITIAL_SETTLE_MS = 120L;

    private final Object ioLock = new Object();
    private final String phys = UhidProtocol.warpMousePhys();
    private final UhidReportHelper.PortAssociationBinder assocBinder;
    private final InputManager inputManager;
    private final Object iInputManager;

    private FileDescriptor mouseFd;
    private volatile boolean closed = false;
    private String boundUniqueId = null;
    private int boundPhysicalPort = -1;

    public UhidWarpMouse(InputManager inputManager, Object iInputManager) {
        this.inputManager = inputManager;
        this.iInputManager = iInputManager;
        this.assocBinder = new UhidReportHelper.PortAssociationBinder(inputManager, iInputManager);
    }

    /**
     * Ensures the UHID device is open and associated with the requested target display
     * ({@code displayUniqueId} / {@code physicalPort}).
     *
     * @return {@code true} if the device is ready to emit relative HID motion reports.
     */
    public boolean ensureOpenAndAssociated(String displayUniqueId, int physicalPort) {
        boolean newlyOpened = false;
        synchronized (ioLock) {
            if (closed) return false;
            boolean needCreate = (mouseFd == null);
            if (needCreate) {
                if (!associateLocked(displayUniqueId, physicalPort)) {
                    System.err.println("OPALDESK_WARP_MOUSE_ASSOC_FAIL uniqueId="
                            + (displayUniqueId != null ? displayUniqueId : "")
                            + " port=" + physicalPort);
                    return false;
                }
                try {
                    mouseFd = UhidReportHelper.openUhidFd();
                    byte[] create = UhidProtocol.buildCreate2Event(
                            DEVICE_NAME,
                            phys,
                            "opaldesk-warp-mouse",
                            UhidProtocol.BUS_VIRTUAL,
                            UhidProtocol.VENDOR_ID,
                            UhidProtocol.PRODUCT_ID_MOUSE,
                            UhidProtocol.DEVICE_VERSION,
                            0,
                            UhidProtocol.getMouseReportDescriptor());
                    UhidReportHelper.writeAll(mouseFd, create);
                    newlyOpened = true;
                } catch (Throwable t) {
                    System.err.println("OPALDESK_WARP_MOUSE_OPEN_WARN: " + t.getMessage());
                    if (mouseFd != null) {
                        UhidReportHelper.destroyAndCloseFd(mouseFd);
                        mouseFd = null;
                    }
                    unbindAllLocked();
                    return false;
                }
            }
            if (!needCreate && !sameAssociationLocked(displayUniqueId, physicalPort)) {
                if (!associateLocked(displayUniqueId, physicalPort)) {
                    System.err.println("OPALDESK_WARP_MOUSE_REASSOC_FAIL uniqueId="
                            + (displayUniqueId != null ? displayUniqueId : "")
                            + " port=" + physicalPort);
                    return false;
                }
            }
        }
        if (newlyOpened) {
            SystemClock.sleep(INITIAL_SETTLE_MS);
        }
        return true;
    }

    /**
     * Writes an entire burst of relative mouse packets back-to-back into {@code /dev/uhid} with
     * zero inter-packet sleep so {@code InputReader} drains them inside a single compositor frame.
     */
    public boolean sendRelativeMovesBatch(int[] dxs, int[] dys) {
        if (dxs == null || dys == null || dxs.length == 0 || dxs.length != dys.length) return true;
        synchronized (ioLock) {
            if (closed || mouseFd == null) return false;
            try {
                for (int i = 0; i < dxs.length; i++) {
                    int dx = dxs[i];
                    int dy = dys[i];
                    if (dx == 0 && dy == 0) continue;
                    byte[] report = UhidProtocol.buildMouseReport(0, dx, dy);
                    UhidReportHelper.writeAll(mouseFd, UhidProtocol.buildInput2Event(report));
                }
                return true;
            } catch (Throwable t) {
                System.err.println("OPALDESK_WARP_MOUSE_BURST_WARN: " + t.getMessage());
                return false;
            }
        }
    }

    public boolean isOpenAndAssociatedWith(String displayUniqueId, int physicalPort) {
        synchronized (ioLock) {
            return !closed && mouseFd != null && sameAssociationLocked(displayUniqueId, physicalPort);
        }
    }

    @Override
    public void close() {
        synchronized (ioLock) {
            if (closed) return;
            closed = true;
            if (mouseFd != null) {
                UhidReportHelper.destroyAndCloseFd(mouseFd);
                mouseFd = null;
            }
            unbindAllLocked();
        }
    }

    private boolean sameAssociationLocked(String uniqueId, int physicalPort) {
        return matchesAssociation(boundUniqueId, boundPhysicalPort, uniqueId, physicalPort);
    }

    /**
     * Pure association-equality rule: when bound by {@code displayUniqueId}, matching compares
     * {@code displayUniqueId} directly (since {@link #associateLocked} intentionally leaves
     * {@code boundPhysicalPort == -1}); when bound via physical-port fallback, matching compares
     * the physical port only when no {@code displayUniqueId} is requested.
     */
    public static boolean matchesAssociation(
            String boundUniqueId,
            int boundPhysicalPort,
            String requestedUniqueId,
            int requestedPhysicalPort) {
        boolean hasBoundUid = boundUniqueId != null && !boundUniqueId.isEmpty();
        boolean hasReqUid = requestedUniqueId != null && !requestedUniqueId.isEmpty();
        if (hasBoundUid) {
            return hasReqUid && boundUniqueId.equals(requestedUniqueId);
        }
        return !hasReqUid && boundPhysicalPort >= 0 && boundPhysicalPort == requestedPhysicalPort;
    }

    private boolean associateLocked(String uniqueId, int physicalPort) {
        unbindAllLocked();
        if (uniqueId != null && !uniqueId.isEmpty()) {
            if (assocBinder.bindPortAssociation(phys, uniqueId)) {
                boundUniqueId = uniqueId;
                boundPhysicalPort = -1;
                return true;
            }
        }
        if (physicalPort >= 0) {
            if (invokePortAssoc("addPortAssociation", new Class<?>[]{String.class, int.class}, phys, physicalPort)) {
                boundUniqueId = null;
                boundPhysicalPort = physicalPort;
                return true;
            }
        }
        boundUniqueId = null;
        boundPhysicalPort = -1;
        return false;
    }

    private void unbindAllLocked() {
        assocBinder.unbindPortAssociation(phys);
        if (boundPhysicalPort >= 0) {
            invokePortAssoc("removePortAssociation", new Class<?>[]{String.class}, phys);
        }
        boundUniqueId = null;
        boundPhysicalPort = -1;
    }

    private boolean invokePortAssoc(String name, Class<?>[] types, Object... args) {
        if (invokeQuiet(iInputManager, name, types, args)) return true;
        return invokeQuiet(inputManager, name, types, args);
    }

    private static boolean invokeQuiet(Object target, String name, Class<?>[] types, Object... args) {
        if (target == null) return false;
        try {
            Method m = target.getClass().getMethod(name, types);
            m.invoke(target, args);
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }
}
