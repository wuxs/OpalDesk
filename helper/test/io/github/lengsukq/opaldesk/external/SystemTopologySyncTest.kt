package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemTopologySyncTest {

    @Test
    fun topologyApiNeedsFullSdk36_1NotJustMajorSdk36() {
        // Android 15 and lower: SDK_INT_FULL does not exist, so the adapter passes 0.
        assertFalse(SystemTopologySync.isApiLevelSupported(30, 0))
        assertFalse(SystemTopologySync.isApiLevelSupported(35, 0))
        // The regression the review found: Android 16.0 reports major 36 and full 3600000, where the
        // topology symbols are not public API, so the gate must reject it.
        assertFalse(SystemTopologySync.isApiLevelSupported(36, 3_600_000))
        // Android 16 QPR2 / API 36.1 and later majors are public.
        assertTrue(SystemTopologySync.isApiLevelSupported(36, SystemTopologySync.FULL_SDK_BAKLAVA_1))
        assertTrue(SystemTopologySync.isApiLevelSupported(37, 3_700_000))
        // A full code alone is never enough without the matching major level.
        assertFalse(SystemTopologySync.isApiLevelSupported(35, 3_700_000))
    }

    @Test
    fun fullSdkConstantMatchesTheDocumentedBaklava1Code() {
        // Build.VERSION_CODES_FULL.BAKLAVA = 3600000 (Android 16.0), BAKLAVA_1 = 3600001 (16 minor 1).
        assertEquals(3_600_001, SystemTopologySync.FULL_SDK_BAKLAVA_1)
        assertTrue(SystemTopologySync.FULL_SDK_BAKLAVA_1 > 3_600_000)
        assertEquals(36, SystemTopologySync.TOPOLOGY_MAJOR_SDK_INT)
    }

    @Test
    fun unsupportedAndUnavailableSnapshotsHaveNothingToDraw() {
        for (snapshot in listOf(SystemTopologySync.unsupported(), SystemTopologySync.unavailable())) {
            assertFalse(snapshot.isAvailable)
            assertEquals(0, snapshot.displayCount)
            assertEquals(0, snapshot.droppedDisplayCount)
            assertNull(SystemTopologySync.extentsDp(snapshot))
            assertNull(SystemTopologySync.preview(snapshot))
        }
        assertEquals(SystemTopologyAvailability.UNSUPPORTED, SystemTopologySync.unsupported().availability)
        assertEquals(SystemTopologyAvailability.UNAVAILABLE, SystemTopologySync.unavailable().availability)
    }

    @Test
    fun reportedBoundsArePreservedExactlyInsteadOfBeingClamped() {
        // A display legitimately placed left of / above the primary has negative coordinates, and an
        // unusual OEM value must survive untouched: the preview re-scales, it never rewrites geometry.
        val reported = mapOf(
            0 to TopologyBoundsDp(0f, 0f, 800f, 1280f),
            4 to TopologyBoundsDp(-1600.5f, -900.25f, -800.5f, 379.75f),
        )
        val snapshot = SystemTopologySync.available(reported)

        assertEquals(reported, snapshot.boundsByDisplayId)
        assertEquals(0, snapshot.droppedDisplayCount)

        val preview = SystemTopologySync.preview(snapshot)!!
        assertEquals(reported.getValue(4), preview.tiles.first { it.displayId == 4 }.bounds)
        assertEquals(-1600.5f, preview.union.left, 0.001f)
        assertEquals(-900.25f, preview.union.top, 0.001f)
    }

    @Test
    fun undrawableEntriesAreDroppedAndThePreviewLimitIsReported() {
        val dropped = SystemTopologySync.available(
            mapOf(
                1 to TopologyBoundsDp(0f, 0f, 800f, 600f),
                2 to TopologyBoundsDp(Float.NaN, 0f, 500f, 500f),
                3 to TopologyBoundsDp(0f, 0f, 0f, 500f),
                -1 to TopologyBoundsDp(0f, 0f, 100f, 100f),
            ),
        )
        assertEquals(listOf(1), dropped.boundsByDisplayId.keys.toList())
        assertEquals(0, dropped.droppedDisplayCount)

        // Nine drawable displays exceed the explicit preview cap; the surplus is counted, not hidden.
        val many = (0 until 9).associateWith { TopologyBoundsDp(0f, 0f, 800f, 600f) }
        val capped = SystemTopologySync.available(many)
        assertEquals(SystemTopologySync.MAX_DISPLAYS, capped.displayCount)
        assertEquals(9 - SystemTopologySync.MAX_DISPLAYS, capped.droppedDisplayCount)
    }

    @Test
    fun previewShowsEveryReportedDisplayEvenOnesTheLocalReaderFilteredOut() {
        // Ids 0/1 exist locally; 5 is reported by the platform but absent from OpalDesk's own
        // connected-display list. The preview is built from the snapshot alone, so 5 must still show.
        val snapshot = SystemTopologySync.available(
            mapOf(
                0 to TopologyBoundsDp(0f, 0f, 800f, 1280f),
                1 to TopologyBoundsDp(800f, 0f, 2720f, 1080f),
                5 to TopologyBoundsDp(2720f, 0f, 4000f, 1080f),
            ),
        )

        val preview = SystemTopologySync.preview(snapshot)!!

        assertEquals(listOf(0, 1, 5), preview.tiles.map { it.displayId })
        assertEquals(0f, preview.union.left, 0.001f)
        assertEquals(4000f, preview.union.right, 0.001f)
        assertEquals(1280f, preview.union.bottom, 0.001f)
    }

    @Test
    fun mixedSizeDisplaysStayFlushAndAspectTrueInTheSystemPreview() {
        // Two displays with different sizes and densities, flush in the system's own dp space. The old
        // dp-position + physical-pixel-size mix made these overlap; a dp-only model keeps them flush.
        val snapshot = SystemTopologySync.available(
            mapOf(
                0 to TopologyBoundsDp(0f, 0f, 800f, 1280f),
                1 to TopologyBoundsDp(800f, 0f, 2720f, 1080f),
            ),
        )
        val preview = SystemTopologySync.preview(snapshot)!!
        val transform = preview.transform(canvasWidth = 1000f, canvasHeight = 1000f)

        val tablet = preview.tiles.first { it.displayId == 0 }
        val monitor = preview.tiles.first { it.displayId == 1 }

        // Flush: the monitor starts exactly where the tablet ends, in canvas space.
        assertEquals(
            transform.leftPx(preview.union, tablet) + transform.widthPx(tablet),
            transform.leftPx(preview.union, monitor),
            0.001f,
        )
        // No overlap and no gap in the perpendicular axis: both start at the union's top edge.
        assertEquals(transform.topPx(preview.union, tablet), transform.topPx(preview.union, monitor), 0.001f)

        // One uniform scale for both axes, so reported aspect ratios survive (no per-axis stretching).
        val tabletAspect = transform.widthPx(tablet) / transform.heightPx(tablet)
        val monitorAspect = transform.widthPx(monitor) / transform.heightPx(monitor)
        assertEquals(800f / 1280f, tabletAspect, 0.0001f)
        assertEquals(1920f / 1080f, monitorAspect, 0.0001f)

        // Both displays are drawn with the same dp -> canvas factor regardless of their density.
        assertEquals(
            transform.widthPx(tablet) / tablet.widthDp,
            transform.widthPx(monitor) / monitor.widthDp,
            0.0001f,
        )
    }

    @Test
    fun previewTransformFitsAndCentresWithinTheCanvas() {
        val preview = SystemTopologySync.preview(
            SystemTopologySync.available(mapOf(0 to TopologyBoundsDp(0f, 0f, 2000f, 500f))),
        )!!
        val transform = preview.transform(canvasWidth = 1000f, canvasHeight = 400f)

        val tile = preview.tiles.single()
        // Width-limited fit: 92% of 1000px for a 2000dp-wide union.
        assertEquals(0.46f, transform.scale, 0.0001f)
        assertTrue(transform.leftPx(preview.union, tile) >= 0f)
        assertTrue(transform.topPx(preview.union, tile) >= 0f)
        assertTrue(transform.leftPx(preview.union, tile) + transform.widthPx(tile) <= 1000.01f)
    }

    @Test
    fun degenerateCanvasStillProducesFiniteGeometry() {
        val preview = SystemTopologySync.preview(
            SystemTopologySync.available(mapOf(0 to TopologyBoundsDp(0f, 0f, 800f, 600f))),
        )!!
        for ((width, height) in listOf(0f to 0f, -10f to -10f, Float.NaN to 100f)) {
            val transform = preview.transform(width, height)
            assertTrue(transform.scale.isFinite() && transform.scale > 0f)
            assertTrue(transform.widthPx(preview.tiles.single()).isFinite())
        }
    }

    @Test
    fun resolveKeepsTheReportedSurplusInsteadOfPreCappingIt() {
        // Regression: the adapter used to sanitize (and therefore cap) the raw map before calling
        // available(), so droppedDisplayCount could never be non-zero. resolve() must see the raw map.
        val nineDisplays = (0 until 9).associateWith { TopologyBoundsDp(0f, 0f, 800f, 600f) }

        val snapshot = SystemTopologySync.resolve(nineDisplays)

        assertEquals(SystemTopologyAvailability.AVAILABLE, snapshot.availability)
        assertEquals(SystemTopologySync.MAX_DISPLAYS, snapshot.displayCount)
        assertEquals(9 - SystemTopologySync.MAX_DISPLAYS, snapshot.droppedDisplayCount)
    }

    @Test
    fun resolveTreatsAMissingOrUnusableReadAsUnavailable() {
        assertUnavailable(SystemTopologySync.resolve(null))
        // Nothing reported at all.
        assertUnavailable(SystemTopologySync.resolve(emptyMap()))
        // Reported, but every entry is undrawable: an empty-but-available topology would be a lie.
        assertUnavailable(
            SystemTopologySync.resolve(
                mapOf(
                    0 to TopologyBoundsDp(Float.NaN, 0f, 100f, 100f),
                    1 to TopologyBoundsDp(0f, 0f, 0f, 0f),
                    -2 to TopologyBoundsDp(0f, 0f, 50f, 50f),
                ),
            ),
        )
    }

    private fun assertUnavailable(snapshot: SystemTopologySnapshot) {
        assertEquals(SystemTopologyAvailability.UNAVAILABLE, snapshot.availability)
        assertEquals(0, snapshot.displayCount)
        assertNull(SystemTopologySync.preview(snapshot))
    }

    @Test
    fun resolveMarksAUsableReadAsAvailableWithExactBounds() {
        val reported = mapOf(
            0 to TopologyBoundsDp(0f, 0f, 800f, 1280f),
            1 to TopologyBoundsDp(800f, 0f, 2720f, 1080f),
        )
        val snapshot = SystemTopologySync.resolve(reported)

        assertEquals(SystemTopologyAvailability.AVAILABLE, snapshot.availability)
        assertEquals(reported, snapshot.boundsByDisplayId)
        assertEquals(0, snapshot.droppedDisplayCount)
    }

    @Test
    fun extentsDpIsTheUnionOfEveryReportedDisplay() {
        assertEquals(
            2000 to 500,
            SystemTopologySync.extentsDp(
                SystemTopologySync.available(
                    mapOf(
                        0 to TopologyBoundsDp(0f, 0f, 1000f, 500f),
                        1 to TopologyBoundsDp(1000f, 0f, 2000f, 500f),
                    ),
                ),
            ),
        )
        // A display placed left of / above the primary still contributes to the extent.
        assertEquals(
            1000 to 500,
            SystemTopologySync.extentsDp(
                SystemTopologySync.available(mapOf(4 to TopologyBoundsDp(-500f, -300f, 500f, 200f))),
            ),
        )
        assertNull(SystemTopologySync.extentsDp(SystemTopologySync.available(emptyMap())))
    }

    @Test
    fun nonActivityPresentationContextRequiresNewTaskFlagForSettingsLaunch() {
        assertTrue(SystemTopologySync.needsNewTaskFlagForContext(isActivityContext = false))
        assertFalse(SystemTopologySync.needsNewTaskFlagForContext(isActivityContext = true))
    }
}
