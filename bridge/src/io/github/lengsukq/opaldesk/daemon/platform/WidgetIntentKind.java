package io.github.lengsukq.opaldesk.daemon.platform;

import android.content.IntentSender;
import java.lang.reflect.Method;

/** Read-only AOSP metadata probe. Never dispatch or unwrap the contents of an intent. */
public final class WidgetIntentKind {
    private WidgetIntentKind() {}

    public static boolean isActivity(Object activityManager, IntentSender sender) {
        if (activityManager == null || sender == null) return false;
        try {
            Object target = IntentSender.class.getMethod("getTarget").invoke(sender);
            if (target == null) return false;
            Class<?> senderClass = Class.forName("android.content.IIntentSender");
            Class<?> managerClass = Class.forName("android.app.IActivityManager");
            try {
                Object info = managerClass.getMethod("getInfoForIntentSender", senderClass)
                        .invoke(activityManager, target);
                if (info == null) return false;
                Method type = info.getClass().getMethod("getIntentSenderType");
                // AOSP ActivityManager.INTENT_SENDER_ACTIVITY == 2.
                return ((Number) type.invoke(info)).intValue() == 2;
            } catch (NoSuchMethodException unavailableOnOlderAndroid) {
                return Boolean.TRUE.equals(managerClass.getMethod("isIntentSenderAnActivity", senderClass)
                        .invoke(activityManager, target));
            }
        } catch (Exception | LinkageError unsupported) {
            return false;
        }
    }
}
