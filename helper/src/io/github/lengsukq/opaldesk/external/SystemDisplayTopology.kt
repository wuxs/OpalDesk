package io.github.lengsukq.opaldesk.external

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.util.SparseArray
import java.util.concurrent.Executor
import java.util.function.Consumer

/**
 * Thin, fail-closed adapter over the **public** Android 16 QPR2 (API 36.1) display-topology API, plus
 * the official system display-settings entry point.
 *
 * Only documented public SDK members are touched — no hidden APIs, no reflection into
 * `com.android.internal`/OEM packages, no shell commands, no input injection:
 *
 *  - `android.hardware.display.DisplayTopology`                     (added in version 36.1)
 *  - `DisplayManager.getDisplayTopology()`                         (added in version 36.1, may be null)
 *  - `DisplayManager.registerTopologyListener(Executor, Consumer)`  (added in version 36.1)
 *  - `DisplayManager.unregisterTopologyListener(Consumer)`          (added in version 36.1)
 *  - `DisplayTopology.getAbsoluteBounds()` -> `SparseArray<RectF>`  (dp bounds, added in version 36.1)
 *
 * Both the one-shot read and the listener are gated on [SystemTopologySync.isApiLevelSupported]
 * before any symbol is looked at. That matters: on Android 16.0 (`SDK_INT` 36, full SDK 3600000) the
 * class exists only as non-public framework/test API, so a presence probe would reach API that is not
 * public on the running release. Gating on the full SDK code keeps this adapter on public API only,
 * and simply reports [SystemTopologyAvailability.UNSUPPORTED] everywhere else.
 *
 * The symbols are resolved reflectively purely for **build portability**: `minSdk` is 30, so linking
 * them directly would require an SDK 36.1+ platform jar that the module cannot assume. Absence or
 * refusal (null topology, `SecurityException`, OEM lockdown) degrades to
 * [SystemTopologyAvailability.UNAVAILABLE] instead of raising.
 *
 * The public API is read-only by design — the 36.1 diff adds no `setDisplayTopology` and no
 * `DisplayTopology.Builder` — so this adapter never attempts to apply an arrangement. Changing the
 * real layout is left to the official settings page via [openDisplaySettings].
 */
internal object SystemDisplayTopology {
    private const val CLASS_DISPLAY_TOPOLOGY = "android.hardware.display.DisplayTopology"
    private const val METHOD_GET_TOPOLOGY = "getDisplayTopology"
    private const val METHOD_GET_ABSOLUTE_BOUNDS = "getAbsoluteBounds"
    private const val METHOD_REGISTER_LISTENER = "registerTopologyListener"
    private const val METHOD_UNREGISTER_LISTENER = "unregisterTopologyListener"

    /** Current topology, or a reason-tagged snapshot the caller renders instead of failing. */
    fun read(ctx: Context): SystemTopologySnapshot {
        if (!apiLevelSupportsTopology()) return SystemTopologySync.unsupported()
        val manager = displayManager(ctx) ?: return SystemTopologySync.unsupported()
        val accessor = topologyAccessor() ?: return SystemTopologySync.unsupported()
        val topology = runCatching { accessor.invoke(manager) }.getOrNull()
            ?: return SystemTopologySync.unavailable()
        return snapshotOf(topology)
    }

    /**
     * Subscribes to topology updates and returns a handle that unregisters the listener, or `null`
     * when the release does not publish this API / refuses the registration.
     */
    fun observe(ctx: Context, onTopology: (SystemTopologySnapshot) -> Unit): AutoCloseable? {
        if (!apiLevelSupportsTopology()) return null
        val manager = displayManager(ctx) ?: return null
        val register = managerMethod(METHOD_REGISTER_LISTENER, Executor::class.java, Consumer::class.java)
            ?: return null
        val unregister = managerMethod(METHOD_UNREGISTER_LISTENER, Consumer::class.java) ?: return null
        val listener = Consumer<Any> { topology -> onTopology(snapshotOf(topology)) }
        val registered = runCatching { register.invoke(manager, ctx.mainExecutor, listener) }.isSuccess
        if (!registered) return null
        return AutoCloseable { runCatching { unregister.invoke(manager, listener) } }
    }

    /**
     * Launches the official display settings page through [launch], falling back to the settings root
     * and finally to `false` so the caller can surface a message.
     *
     * `Intent.resolveActivity` is deliberately **not** used to pick the target: under the Android 11+
     * package-visibility rules an unlisted settings activity can resolve to `null` while the intent
     * still launches fine, so a resolve-based check produces false negatives. Instead the documented
     * action is launched directly and only a real launch failure triggers the fallback.
     *
     * The display page is the user-facing home of the real arrangement, but it is a **generic**
     * display-settings screen — whether it exposes an arrangement/multi-display editor depends on the
     * Android version and the OEM skin, so the UI must not promise that it does.
     */
    fun openDisplaySettings(launch: (Intent) -> Unit): Boolean {
        for (action in listOf(Settings.ACTION_DISPLAY_SETTINGS, Settings.ACTION_SETTINGS)) {
            val launched = runCatching { launch(Intent(action)) }.isSuccess
            if (launched) return true
        }
        return false
    }

    /**
     * Context-aware settings launcher safe for both `Activity` hosts and non-Activity hosts such as
     * `ExternalMonitorPresentation` (whose context wraps a `DisplayContext` without an
     * `ActivityResultRegistryOwner`, and therefore requires `FLAG_ACTIVITY_NEW_TASK`).
     */
    fun openDisplaySettings(ctx: Context): Boolean {
        val needsNewTask = SystemTopologySync.needsNewTaskFlagForContext(isActivityContext(ctx))
        return openDisplaySettings { intent ->
            if (needsNewTask) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        }
    }

    private fun isActivityContext(ctx: Context): Boolean {
        var current: Context? = ctx
        while (current is ContextWrapper) {
            if (current is Activity) return true
            current = current.baseContext
        }
        return current is Activity
    }

    /** Public topology API requires Android 16 QPR2 (full SDK 36.1); see the class doc. */
    private fun apiLevelSupportsTopology(): Boolean =
        SystemTopologySync.isApiLevelSupported(Build.VERSION.SDK_INT, fullSdkInt())

    /** `SDK_INT_FULL` only exists from API 36, so it must not be read on older releases. */
    private fun fullSdkInt(): Int =
        if (Build.VERSION.SDK_INT >= 36) Build.VERSION.SDK_INT_FULL else 0

    private fun displayManager(ctx: Context): DisplayManager? =
        ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

    /** `DisplayManager.getDisplayTopology()`, or `null` when this release has no public API. */
    private fun topologyAccessor(): java.lang.reflect.Method? {
        if (runCatching { Class.forName(CLASS_DISPLAY_TOPOLOGY) }.isFailure) return null
        return managerMethod(METHOD_GET_TOPOLOGY)
    }

    private fun managerMethod(name: String, vararg parameterTypes: Class<*>): java.lang.reflect.Method? =
        runCatching { DisplayManager::class.java.getMethod(name, *parameterTypes) }.getOrNull()

    /** Raw bounds go straight to the pure resolver, which owns both the cap and the empty case. */
    private fun snapshotOf(topology: Any?): SystemTopologySnapshot =
        SystemTopologySync.resolve(boundsOf(topology))

    /** Reads `DisplayTopology.getAbsoluteBounds()`, documented as a display-id -> dp-bounds map. */
    private fun boundsOf(topology: Any?): Map<Int, TopologyBoundsDp> {
        if (topology == null) return emptyMap()
        val accessor = runCatching {
            topology.javaClass.getMethod(METHOD_GET_ABSOLUTE_BOUNDS)
        }.getOrNull() ?: return emptyMap()
        val raw = runCatching { accessor.invoke(topology) as? SparseArray<*> }.getOrNull() ?: return emptyMap()
        val bounds = LinkedHashMap<Int, TopologyBoundsDp>(raw.size())
        for (index in 0 until raw.size()) {
            val rect = raw.valueAt(index) as? RectF ?: continue
            bounds[raw.keyAt(index)] = TopologyBoundsDp(rect.left, rect.top, rect.right, rect.bottom)
        }
        return bounds
    }
}
