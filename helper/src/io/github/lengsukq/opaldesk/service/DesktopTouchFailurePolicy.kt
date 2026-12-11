package io.github.lengsukq.opaldesk.service

/** Match the specific platform caption bug, never swallow unrelated Compose/app exceptions. */
internal object DesktopTouchFailurePolicy {
    fun isUnsupportedFreeformToggle(error: IllegalStateException): Boolean =
        error.message == "This activity is currently not freeform-enabled" &&
            error.stackTrace.any { it.className == "com.android.internal.widget.DecorCaptionView" &&
                it.methodName == "toggleFreeformWindowingMode" } &&
            error.stackTrace.any { it.className == "android.app.ActivityClient" &&
                it.methodName == "toggleFreeformWindowingMode" }
}
