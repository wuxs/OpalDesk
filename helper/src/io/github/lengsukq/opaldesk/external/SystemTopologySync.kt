package io.github.lengsukq.opaldesk.external

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Availability of the platform's physical-display topology.
 *
 * The feature rests on three **public** SDK symbols, each documented as "Added in version 36.1"
 * (Android 16 QPR2, minor SDK level 36.1) on developer.android.com:
 *
 *  - `android.hardware.display.DisplayTopology` (`final class`, `implements Parcelable`)
 *  - `DisplayManager.getDisplayTopology()` — "may be null", and only includes displays a mouse
 *    cursor can reach
 *  - `DisplayManager.registerTopologyListener(Executor, Consumer<DisplayTopology>)` /
 *    `unregisterTopologyListener(Consumer<DisplayTopology>)`
 *
 * None of them carries a permission annotation, and the API-36.1 diff contains **no** mutable
 * counterpart (`setDisplayTopology` / `DisplayTopology.Builder` do not exist). `DisplayTopology`
 * itself only offers `getAbsoluteBounds()`, which returns dp bounds per logical display id.
 *
 * Consequence for OpalDesk: the system arrangement can be *shown* and *described*, but it can only be
 * *changed* by the user in the official system display settings.
 */
enum class SystemTopologyAvailability {
    /** API 36.1 symbols are present and the platform reported a topology. */
    AVAILABLE,

    /** Symbols are present but the platform returned nothing or refused the query (OEM policy). */
    UNAVAILABLE,

    /** The API level or the SDK symbols are missing (Android 15 and lower, and Android 16.0). */
    UNSUPPORTED,
}

/**
 * One display rectangle as reported by the platform topology, in density-independent pixels.
 *
 * Kept free of `android.graphics.RectF` so the geometry stays a pure JVM unit-test target.
 */
data class TopologyBoundsDp(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val isFinite: Boolean
        get() = left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite()

    val widthDp: Float get() = right - left

    val heightDp: Float get() = bottom - top

    val isEmpty: Boolean get() = widthDp <= 0f || heightDp <= 0f
}

/** One reported display, exactly as the platform placed it. */
data class SystemTopologyTile(val displayId: Int, val bounds: TopologyBoundsDp) {
    val widthDp: Float get() = bounds.widthDp

    val heightDp: Float get() = bounds.heightDp
}

/** Immutable snapshot of the platform topology: availability plus the reported dp bounds by id. */
data class SystemTopologySnapshot(
    val availability: SystemTopologyAvailability,
    val boundsByDisplayId: Map<Int, TopologyBoundsDp> = emptyMap(),
    /** Reported displays beyond [SystemTopologySync.MAX_DISPLAYS], which the preview cannot draw. */
    val droppedDisplayCount: Int = 0,
) {
    val isAvailable: Boolean get() = availability == SystemTopologyAvailability.AVAILABLE

    val displayCount: Int get() = boundsByDisplayId.size
}

/**
 * Read-only geometry of the system arrangement, entirely in **dp**.
 *
 * Deliberately a separate model from [ArrangedDisplay]: the system topology is expressed in dp while
 * OpalDesk's editable arrangement is in physical pixels read from `Display.Mode`, and one activity's
 * density cannot convert between them for a display that has its own density. Mixing the two spaces
 * would place flush system displays on top of each other, so the system preview keeps its own exact
 * dp coordinates and the local edit stays untouched.
 */
data class SystemTopologyPreview(
    /** Exact union of every reported rectangle. */
    val union: TopologyBoundsDp,
    /** One tile per reported display, in display-id order. */
    val tiles: List<SystemTopologyTile>,
) {
    val isEmpty: Boolean get() = tiles.isEmpty()

    /**
     * Uniform canvas mapping: one scale for both axes, so the reported aspect ratios survive instead
     * of being stretched to the card width.
     */
    fun transform(canvasWidth: Float, canvasHeight: Float, fillFraction: Float = 0.92f): TopologyPreviewTransform {
        val safeWidth = if (canvasWidth.isFinite() && canvasWidth > 0f) canvasWidth else 1f
        val safeHeight = if (canvasHeight.isFinite() && canvasHeight > 0f) canvasHeight else 1f
        val safeFill = fillFraction.coerceIn(0.1f, 1f)
        val raw = min(
            safeWidth * safeFill / union.widthDp,
            safeHeight * safeFill / union.heightDp,
        )
        val scale = if (raw.isFinite() && raw > 0f) raw else 1f
        return TopologyPreviewTransform(
            scale = scale,
            offsetX = (safeWidth - union.widthDp * scale) / 2f,
            offsetY = (safeHeight - union.heightDp * scale) / 2f,
        )
    }
}

/** dp -> canvas mapping produced by [SystemTopologyPreview.transform]. */
data class TopologyPreviewTransform(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
) {
    fun leftPx(union: TopologyBoundsDp, tile: SystemTopologyTile): Float =
        offsetX + (tile.bounds.left - union.left) * scale

    fun topPx(union: TopologyBoundsDp, tile: SystemTopologyTile): Float =
        offsetY + (tile.bounds.top - union.top) * scale

    fun widthPx(tile: SystemTopologyTile): Float = tile.widthDp * scale

    fun heightPx(tile: SystemTopologyTile): Float = tile.heightDp * scale
}

/**
 * Pure JVM logic for describing the system display topology.
 *
 * Everything here stays in the unit the platform reports (**dp**) and never converts into the local
 * preview's pixel space, so reported bounds are preserved exactly and flush displays stay flush
 * regardless of each display's density. Nothing is written back to the platform: as documented on
 * [SystemTopologyAvailability] there is no public authorized way for an app to set the topology, so
 * the real layout is changed in the system settings page.
 */
object SystemTopologySync {
    /**
     * First *major* API level that can carry the 36.1 topology APIs.
     *
     * Only used to decide whether [android.os.Build.VERSION.SDK_INT_FULL] may be read at all; it is
     * **not** sufficient on its own, because `SDK_INT` is 36 on Android 16.0, where the topology
     * symbols exist only as non-public framework/test API.
     */
    const val TOPOLOGY_MAJOR_SDK_INT = 36

    /**
     * `Build.VERSION_CODES_FULL.BAKLAVA_1` — Android 16, minor release 1 (API 36.1), the first release
     * that publishes the topology API. Documented value is 3600001; spelled out here because this
     * module also compiles against the API 36 platform, where `BAKLAVA_1` does not exist yet
     * (`BAKLAVA`, the 16.0 code, is 3600000). A unit test pins the value so a drift in the
     * documented-as-unstable encoding cannot go unnoticed.
     */
    const val FULL_SDK_BAKLAVA_1 = 3_600_001

    /** Explicit preview limit, matching the local arrangement cap. */
    const val MAX_DISPLAYS = DisplayArrangementPolicy.MAX_DISPLAYS

    /**
     * Whether the topology API is **public** on the running release.
     *
     * Both parts are required: the major level keeps Android 16.0 (SDK_INT 36, full code 3600000)
     * out — probing symbols there would reach non-public API — and the full code admits only 36.1+.
     * [fullSdkInt] is 0 on releases that predate `SDK_INT_FULL`.
     */
    fun isApiLevelSupported(majorSdkInt: Int, fullSdkInt: Int): Boolean =
        majorSdkInt >= TOPOLOGY_MAJOR_SDK_INT && fullSdkInt >= FULL_SDK_BAKLAVA_1

    fun unsupported(): SystemTopologySnapshot =
        SystemTopologySnapshot(SystemTopologyAvailability.UNSUPPORTED)

    fun unavailable(): SystemTopologySnapshot =
        SystemTopologySnapshot(SystemTopologyAvailability.UNAVAILABLE)

    /**
     * Snapshot for a successful read.
     *
     * Reported bounds are kept **exactly** as the platform sent them; only entries that cannot be
     * drawn at all (negative id, non-finite, zero/negative area) are discarded, and the number of
     * displays dropped by the [MAX_DISPLAYS] cap is reported so the UI can state the limit instead of
     * silently hiding a screen.
     */
    fun available(reported: Map<Int, TopologyBoundsDp>): SystemTopologySnapshot {
        val usable = reported.filterKeys { it >= 0 }.filterValues { it.isFinite && !it.isEmpty }
        val kept = sanitizeBounds(usable)
        return SystemTopologySnapshot(
            availability = SystemTopologyAvailability.AVAILABLE,
            boundsByDisplayId = kept,
            droppedDisplayCount = (usable.size - kept.size).coerceAtLeast(0),
        )
    }

    /**
     * Snapshot for one raw platform read.
     *
     * The raw map must be passed through untouched: [available] is what applies the
     * [MAX_DISPLAYS] cap, so pre-sanitizing here would hide the surplus and always report
     * `droppedDisplayCount == 0`. A read that yields no usable display at all (null, empty, or every
     * entry undrawable) is reported as [UNAVAILABLE] rather than as an empty-but-available topology.
     */
    fun resolve(reported: Map<Int, TopologyBoundsDp>?): SystemTopologySnapshot {
        if (reported == null) return unavailable()
        val snapshot = available(reported)
        return if (snapshot.displayCount == 0) unavailable() else snapshot
    }

    /** Exact bounds of the drawable entries, id-ordered and capped at [MAX_DISPLAYS]. */
    fun sanitizeBounds(raw: Map<Int, TopologyBoundsDp>): Map<Int, TopologyBoundsDp> =
        raw.entries
            .filter { (displayId, bounds) ->
                displayId >= 0 && bounds.isFinite && !bounds.isEmpty
            }
            .sortedBy { it.key }
            .take(MAX_DISPLAYS)
            .associateTo(LinkedHashMap()) { it.key to it.value }

    /** Union extent of the reported topology in dp, or `null` when nothing usable was reported. */
    fun extentsDp(snapshot: SystemTopologySnapshot): Pair<Int, Int>? {
        val reported = snapshot.boundsByDisplayId.values
        if (!snapshot.isAvailable || reported.isEmpty()) return null
        val width = reported.maxOf { it.right } - reported.minOf { it.left }
        val height = reported.maxOf { it.bottom } - reported.minOf { it.top }
        if (width <= 0f || height <= 0f) return null
        return width.roundToInt() to height.roundToInt()
    }

    /**
     * Drawable preview of the reported arrangement, or `null` when there is nothing to draw.
     *
     * Built from the snapshot alone — never from the locally connected display list — so every
     * cursor-reachable id the platform reports is shown, including displays OpalDesk's own reader
     * filters out.
     */
    fun preview(snapshot: SystemTopologySnapshot): SystemTopologyPreview? {
        if (!snapshot.isAvailable) return null
        val tiles = snapshot.boundsByDisplayId.entries
            .sortedBy { it.key }
            .map { (displayId, bounds) -> SystemTopologyTile(displayId, bounds) }
        if (tiles.isEmpty()) return null
        val union = TopologyBoundsDp(
            left = tiles.minOf { it.bounds.left },
            top = tiles.minOf { it.bounds.top },
            right = tiles.maxOf { it.bounds.right },
            bottom = tiles.maxOf { it.bounds.bottom },
        )
        if (union.isEmpty) return null
        return SystemTopologyPreview(union, tiles)
    }

    /** Non-Activity hosts (such as `ExternalMonitorPresentation`) require `FLAG_ACTIVITY_NEW_TASK`. */
    fun needsNewTaskFlagForContext(isActivityContext: Boolean): Boolean = !isActivityContext
}
