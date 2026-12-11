package io.github.lengsukq.opaldesk.daemon.platform;

import android.content.ComponentName;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.view.Display;

import io.github.lengsukq.opaldesk.daemon.BridgeBuildConfig;
import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;
import io.github.lengsukq.opaldesk.daemon.ipc.HelperClientBridge;

import java.util.UUID;

/**
 * Launches the black window in the actual APK process, not app_process/shell.
 * The verified helper provider owns the request and confirms drawing/teardown.
 */
public final class HostScreenBlackOverlay implements AndroidDisplayPowerHelper.BlackOverlay {
    private final AndroidServices services;
    private final HelperClientBridge helper;
    private final Binder daemonLifetime = new Binder();
    private String token;

    public HostScreenBlackOverlay(AndroidServices services, HelperClientBridge helper) {
        this.services = services;
        this.helper = helper;
    }

    @Override
    public boolean matchesToken(String request) {
        return token != null && token.equals(request);
    }

    @Override
    public boolean show() {
        if (token != null && !hide()) return false;
        String request = UUID.randomUUID().toString();
        token = request;
        long identity = Binder.clearCallingIdentity();
        try {
            if (!call("prepare", request)) {
                hide();
                return false;
            }
            Intent intent = new Intent().setComponent(new ComponentName(
                    BridgeBuildConfig.HELPER_PACKAGE, BridgeBuildConfig.HELPER_PACKAGE + ".HostBlackoutActivity"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            intent.putExtra("blackoutToken", request);
            Bundle options = TaskApiAdapter.makeFullscreenLaunchOptions(Display.DEFAULT_DISPLAY).toBundle();
            if (!services.startActivityAsShell(intent, options) || !call("await", request)) {
                hide();
                return false;
            }
            return true;
        } catch (RuntimeException failure) {
            System.err.println("OPALDESK_PSEUDO_BLACKOUT_WARN: " + failure);
            hide();
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public boolean hide() {
        if (token == null) return true;
        long identity = Binder.clearCallingIdentity();
        try {
            if (!call("hide", token)) return false;
            token = null;
            return true;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private boolean call(String operation, String request) {
        Bundle extras = new Bundle();
        extras.putString("operation", operation);
        extras.putString("blackoutToken", request);
        if ("prepare".equals(operation)) extras.putBinder("daemonLifetime", daemonLifetime);
        try {
            Bundle result = helper.callHelperProvider(BridgeProtocol.PROVIDER_METHOD_HOST_BLACKOUT, extras);
            return result != null && result.getBoolean("ok", false);
        } catch (RuntimeException failure) {
            System.err.println("OPALDESK_PSEUDO_BLACKOUT_IPC_WARN: " + failure);
            return false;
        }
    }
}
