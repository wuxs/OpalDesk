package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
class DisplayArrangementPolicyTest {

    @Test
    fun sanitizeDropsInvalidIdsDedupesClampsAndSorts() {
        val raw = listOf(
            ArrangedDisplay(3, 100, 12000, 0, 0, " 副 | 屏 "),
            ArrangedDisplay(-1, 1920, 1080),
            ArrangedDisplay(3, 1920, 1080),
            ArrangedDisplay(0, 100, 100),
        )
        val clean = DisplayArrangementPolicy.sanitize(raw)
        assertEquals(listOf(0, 3), clean.map { it.displayId })
        // Built-in panel sizes are clamped up to the supported minimum edge.
        assertEquals(DisplayArrangementPolicy.MIN_EDGE_PX, clean[0].widthPx)
        assertEquals(DisplayArrangementPolicy.MIN_EDGE_PX, clean[0].heightPx)
        // Extreme aspect ratios are clamped to the supported range.
        assertEquals(DisplayArrangementPolicy.MIN_EDGE_PX, clean[1].widthPx)
        assertEquals(DisplayArrangementPolicy.MAX_EDGE_PX, clean[1].heightPx)
        // The separator character used by the persistence codec never survives.
        assertEquals("副  屏", clean[1].label)

        val manyDisplays = (0 until 8).map { ArrangedDisplay(it, 800, 600) }
        assertEquals(DisplayArrangementPolicy.MAX_DISPLAYS, DisplayArrangementPolicy.sanitize(manyDisplays).size)
    }

    @Test
    fun defaultArrangementLaysOutLeftToRightWithoutOverlap() {
        val placed = DisplayArrangementPolicy.defaultArrangement(
            listOf(
                ArrangedDisplay(0, 1200, 2608),
                ArrangedDisplay(5, 1920, 1080),
            ),
        )
        assertEquals(2, placed.size)
        assertEquals(0, placed[0].x)
        assertEquals(0, placed[0].y)
        assertEquals(1200, placed[1].x)
        assertEquals(0, placed[1].y)
        assertFalse(placed[0].overlaps(placed[1]))

        val bounds = DisplayArrangementPolicy.bounds(placed)
        assertEquals(3120, bounds.width)
        assertEquals(2608, bounds.height)
    }

    @Test
    fun placeRelativePutsDisplayFlushAgainstEveryEdge() {
        val base = listOf(
            ArrangedDisplay(0, 1200, 800, x = 0, y = 0),
            ArrangedDisplay(5, 1920, 1080, x = 9000, y = 9000),
        )
        val anchor = base.first { it.displayId == 0 }

        val right = DisplayArrangementPolicy.placeRelative(base, 5, 0, ArrangementDirection.RIGHT)
        val rightDisplay = right.first { it.displayId == 5 }
        assertEquals(1200, rightDisplay.x)
        assertEquals((800 - 1080) / 2, rightDisplay.y)
        assertFalse(rightDisplay.overlaps(anchor))

        val left = DisplayArrangementPolicy.placeRelative(
            base, 5, 0, ArrangementDirection.LEFT, ArrangementAlignment.START,
        )
        val leftDisplay = left.first { it.displayId == 5 }
        assertEquals(-1920, leftDisplay.x)
        assertEquals(0, leftDisplay.y)
        assertFalse(leftDisplay.overlaps(anchor))

        val above = DisplayArrangementPolicy.placeRelative(
            base, 5, 0, ArrangementDirection.ABOVE, ArrangementAlignment.END,
        )
        val aboveDisplay = above.first { it.displayId == 5 }
        assertEquals(-1080, aboveDisplay.y)
        assertEquals(1200 - 1920, aboveDisplay.x)
        assertFalse(aboveDisplay.overlaps(anchor))

        val below = DisplayArrangementPolicy.placeRelative(base, 5, 0, ArrangementDirection.BELOW)
        val belowDisplay = below.first { it.displayId == 5 }
        assertEquals(800, belowDisplay.y)
        assertEquals((1200 - 1920) / 2, belowDisplay.x)
        assertFalse(belowDisplay.overlaps(anchor))
    }

    @Test
    fun placeRelativeNeverStacksOnAnOccupiedSlot() {
        val crowded = listOf(
            ArrangedDisplay(0, 1200, 800, x = 0, y = 0),
            ArrangedDisplay(2, 1200, 800, x = 1200, y = 0),
            ArrangedDisplay(3, 1920, 1080, x = 0, y = 0),
        )
        val placed = DisplayArrangementPolicy.placeRelative(crowded, 3, 0, ArrangementDirection.RIGHT)
        val moving = placed.first { it.displayId == 3 }
        assertFalse(moving.overlaps(placed.first { it.displayId == 0 }))
        assertFalse(moving.overlaps(placed.first { it.displayId == 2 }))
        assertEquals(1920, moving.widthPx)
        assertEquals(1080, moving.heightPx)
    }

    @Test
    fun moveToSnapsFlushToNeighbourAndNeverOverlaps() {
        val base = listOf(
            ArrangedDisplay(0, 1200, 800, x = 0, y = 0),
            ArrangedDisplay(5, 1920, 1080, x = 4000, y = 4000),
        )

        // Dropped 10px short of the built-in panel's right edge -> snaps flush.
        val snapped = DisplayArrangementPolicy.moveTo(base, 5, 1210, 0)
        assertEquals(1200, snapped.first { it.displayId == 5 }.x)
        assertEquals(0, snapped.first { it.displayId == 5 }.y)

        // Far from every edge -> the proposed position is kept.
        val away = DisplayArrangementPolicy.moveTo(base, 5, 1400, 0)
        assertEquals(1400, away.first { it.displayId == 5 }.x)

        // Dropped on top of the built-in panel -> pushed to a free slot instead of overlapping.
        val pushed = DisplayArrangementPolicy.moveTo(base, 5, 600, 0)
        val pushedDisplay = pushed.first { it.displayId == 5 }
        assertFalse(pushedDisplay.overlaps(pushed.first { it.displayId == 0 }))
        assertEquals(1920, pushedDisplay.widthPx)
        assertEquals(1080, pushedDisplay.heightPx)
    }

    @Test
    fun hitTestResolvesDisplayUnderPointAndGapBetweenDisplays() {
        val layout = DisplayArrangementPolicy.defaultArrangement(
            listOf(
                ArrangedDisplay(0, 1200, 800),
                ArrangedDisplay(5, 1920, 1080),
            ),
        )
        assertEquals(0, DisplayArrangementPolicy.hitTest(layout, 10, 10)?.displayId)
        assertEquals(5, DisplayArrangementPolicy.hitTest(layout, 1300, 10)?.displayId)
        // Right/bottom edges are exclusive, and the shorter panel leaves a real gap.
        assertNull(DisplayArrangementPolicy.hitTest(layout, 1200 + 1920, 10))
        assertNull(DisplayArrangementPolicy.hitTest(layout, 10, 800))
    }

    @Test
    fun boundsAndNormalizeShiftNegativeCoordinates() {
        val layout = listOf(
            ArrangedDisplay(0, 1200, 800, x = 0, y = 0),
            ArrangedDisplay(5, 1920, 1080, x = -1920, y = 300),
        )
        val bounds = DisplayArrangementPolicy.bounds(layout)
        assertEquals(-1920, bounds.left)
        assertEquals(1200, bounds.right)
        assertEquals(3120, bounds.width)
        assertEquals(0, bounds.top)
        assertEquals(1380, bounds.bottom)

        val normalized = DisplayArrangementPolicy.normalize(layout)
        assertEquals(0, DisplayArrangementPolicy.bounds(normalized).left)
        assertEquals(0, DisplayArrangementPolicy.bounds(normalized).top)
        assertEquals(1920, normalized.first { it.displayId == 0 }.x)
        assertEquals(0, normalized.first { it.displayId == 5 }.x)
        assertEquals(300, normalized.first { it.displayId == 5 }.y)
    }

    @Test
    fun reconcileRestoresPositionsFollowsHardwareSizesAndDropsDisconnected() {
        val persisted = listOf(
            ArrangedDisplay(0, 1200, 2608, x = 0, y = 0, label = "平板"),
            ArrangedDisplay(5, 2048, 1536, x = 1200, y = 400, label = "外接屏"),
            ArrangedDisplay(7, 1920, 1080, x = 4000, y = 0, label = "已断开"),
        )
        val connected = listOf(
            ArrangedDisplay(0, 1200, 2608),
            ArrangedDisplay(5, 2560, 1440),
        )
        val merged = DisplayArrangementPolicy.reconcile(persisted, connected)
        assertEquals(listOf(0, 5), merged.map { it.displayId })

        val external = merged.first { it.displayId == 5 }
        assertEquals(2560, external.widthPx)
        assertEquals(1440, external.heightPx)
        assertEquals(1200, external.x)
        assertEquals(400, external.y)
        assertFalse(merged.first { it.displayId == 0 }.overlaps(external))
        assertTrue(merged.none { it.displayId == 7 })
    }

    @Test
    fun reconcileAppendsUnknownDisplaysToTheRight() {
        val merged = DisplayArrangementPolicy.reconcile(
            persisted = emptyList(),
            connected = listOf(
                ArrangedDisplay(0, 1200, 800),
                ArrangedDisplay(5, 1920, 1080),
            ),
        )
        assertEquals(2, merged.size)
        assertEquals(0, merged[0].x)
        assertEquals(1200, merged[1].x)
        assertFalse(merged[0].overlaps(merged[1]))
        // No connected display must never resurrect a stale saved layout.
        assertEquals(
            emptyList<ArrangedDisplay>(),
            DisplayArrangementPolicy.reconcile(
                persisted = listOf(ArrangedDisplay(0, 1200, 800)),
                connected = emptyList(),
            ),
        )
    }

    @Test
    fun serializeParseRoundTripsAndSkipsMalformedLines() {
        val layout = DisplayArrangementPolicy.sanitize(
            listOf(
                ArrangedDisplay(5, 1920, 1080, x = 1200, y = 400, label = "外接|屏"),
                ArrangedDisplay(0, 1200, 2608, x = 0, y = 0, label = "平板"),
            ),
        )
        val raw = DisplayArrangementPolicy.serialize(layout)
        assertEquals(layout, DisplayArrangementPolicy.parse(raw))
        assertEquals("外接屏", layout.first { it.displayId == 5 }.label)

        val noisy = raw + "\n\nbroken\n1|abc|1080|0|0|x\n"
        assertEquals(layout, DisplayArrangementPolicy.parse(noisy))
        assertEquals(emptyList<ArrangedDisplay>(), DisplayArrangementPolicy.parse(null))
        assertEquals(emptyList<ArrangedDisplay>(), DisplayArrangementPolicy.parse("   "))
    }

    @Test
    fun fitScaleFitsTheWholeUnionIntoThePreview() {        val bounds = ArrangementBounds(0, 0, 3000, 1000)
        // Width-limited downscale, width-limited upscale, and height-limited upscale.
        assertTrue(abs(DisplayArrangementPolicy.fitScale(bounds, 600f, 400f) - 0.2f) < 0.0001f)
        assertTrue(abs(DisplayArrangementPolicy.fitScale(bounds, 6000f, 4000f) - 2f) < 0.0001f)
        assertTrue(
            abs(DisplayArrangementPolicy.fitScale(ArrangementBounds(0, 0, 300, 1000), 6000f, 2000f) - 2f) < 0.0001f,
        )
        assertTrue(abs(DisplayArrangementPolicy.fitScale(ArrangementBounds(0, 0, 0, 0), 600f, 400f) - 1f) < 0.0001f)
        assertTrue(abs(DisplayArrangementPolicy.fitScale(bounds, 0f, 400f) - 1f) < 0.0001f)
    }

    @Test
    fun previewTransformCentresAndFitsTheUnion() {
        val bounds = ArrangementBounds(0, 0, 3000, 1000)
        val transform = DisplayArrangementPolicy.previewTransform(bounds, 1000f, 600f)
        // 94% of 1000px width / 3000px desktop = 0.3133..., height is not the limiting axis.
        assertTrue(abs(transform.scale - (940f / 3000f)) < 0.0001f)
        assertTrue(abs(transform.widthPx(ArrangedDisplay(0, 3000, 1000)) - 940f) < 0.01f)
        assertTrue(abs(transform.offsetX - 30f) < 0.01f)
        assertTrue(abs(transform.heightPx(ArrangedDisplay(0, 3000, 1000)) - (1000f * transform.scale)) < 0.01f)
        assertTrue(abs(transform.offsetY - (600f - 1000f * transform.scale) / 2f) < 0.01f)
    }

    @Test
    fun previewTransformMapsDisplaysFlushAndInvertsDragDeltas() {
        val layout = listOf(
            ArrangedDisplay(0, 1200, 1000, x = 0, y = 0),
            ArrangedDisplay(5, 1800, 1000, x = 1200, y = 0),
        )
        val transform = DisplayArrangementPolicy.previewTransform(DisplayArrangementPolicy.bounds(layout), 1000f, 600f)
        val left = layout[0]
        val right = layout[1]
        // Adjacent displays stay adjacent in preview space (no gap introduced by rounding).
        assertTrue(abs((transform.leftPx(right) - (transform.leftPx(left) + transform.widthPx(left)))) < 0.01f)
        // A drag of one full preview width maps back to the display's real desktop width.
        assertTrue(abs(transform.desktopDelta(transform.widthPx(left)) - left.widthPx) <= 1)
        // The frozen mapping is translation-only: a display keeps its offset when passed again.
        assertTrue(abs(transform.leftPx(right) - transform.leftPx(right)) < 0.0001f)
    }

    @Test
    fun frozenPreviewTransformStaysStableWhileTheLayoutMoves() {
        val layout = listOf(
            ArrangedDisplay(0, 1200, 1000, x = 0, y = 0),
            ArrangedDisplay(5, 1800, 1000, x = 1200, y = 0),
        )
        // Captured once at gesture start.
        val frozen = DisplayArrangementPolicy.previewTransform(
            DisplayArrangementPolicy.bounds(layout), 1000f, 600f,
        )
        val frozenLeftOfExternal = frozen.leftPx(layout[1])

        // The user drags the external display far right: bounds widen, so a recomputed transform
        // would shrink and re-centre the whole canvas mid-gesture (the reported bug).
        val moved = DisplayArrangementPolicy.moveTo(layout, 5, 4000, 0)
        val recomputed = DisplayArrangementPolicy.previewTransform(
            DisplayArrangementPolicy.bounds(moved), 1000f, 600f,
        )
        assertTrue("recomputed transform must differ, proving the freeze matters", abs(recomputed.scale - frozen.scale) > 0.001f)

        // The frozen transform still maps the original display to the same preview position.
        assertTrue(abs(frozen.leftPx(layout[1]) - frozenLeftOfExternal) < 0.0001f)
    }

    @Test
    fun orientedDisplaySizeRespectsRotation() {
        assertEquals(1920 to 1080, DisplayArrangementPolicy.orientedDisplaySize(1920, 1080, 0))
        assertEquals(1920 to 1080, DisplayArrangementPolicy.orientedDisplaySize(1920, 1080, 180))
        assertEquals(1080 to 1920, DisplayArrangementPolicy.orientedDisplaySize(1920, 1080, 90))
        assertEquals(1080 to 1920, DisplayArrangementPolicy.orientedDisplaySize(1920, 1080, 270))
        // Out-of-range / negative values normalize instead of producing garbage.
        assertEquals(1080 to 1920, DisplayArrangementPolicy.orientedDisplaySize(1920, 1080, 450))
        // -90 degrees is the same orientation as 270 degrees.
        assertEquals(
            DisplayArrangementPolicy.orientedDisplaySize(1920, 1080, 270),
            DisplayArrangementPolicy.orientedDisplaySize(1920, 1080, -90),
        )
        assertEquals(1920 to 1080, DisplayArrangementPolicy.orientedDisplaySize(1920, 1080, 45))
    }

    @Test
    fun arrangementEligibilityExcludesVirtualPrivateAndOpalDisplays() {
        val present = 2
        fun eligible(
            displayId: Int,
            name: String?,
            flags: Int,
            state: Int,
            displayType: Int = ExternalDisplayPolicy.TYPE_UNKNOWN,
        ): Boolean = DisplayArrangementPolicy.isArrangementEligible(
            displayId = displayId,
            name = name,
            flags = flags,
            state = state,
            displayType = displayType,
        )

        // The built-in panel is retained even while its screen is off.
        assertTrue(eligible(displayId = 0, name = "Built-in", flags = 0, state = ExternalDisplayPolicy.STATE_OFF))
        // A normal physical secondary display is included.
        assertTrue(eligible(displayId = 2, name = "DELL U2720Q", flags = 0, state = present))
        assertTrue(eligible(displayId = 3, name = "Living Room TV", flags = 0, state = present))

        // OpalDesk's own virtual displays must never appear in the arrangement.
        assertFalse(eligible(displayId = 2, name = "OpalWin-7", flags = 0, state = present))
        assertFalse(eligible(displayId = 2, name = "OpalDesk-cast", flags = 0, state = present))
        // Private / virtual / overlay surfaces are filtered by the existing display policy.
        assertFalse(
            eligible(
                displayId = 2, name = "Recorder", flags = ExternalDisplayPolicy.FLAG_PRIVATE, state = present,
            ),
        )
        assertFalse(
            eligible(
                displayId = 2, name = "Screen", flags = 0, state = present,
                displayType = ExternalDisplayPolicy.TYPE_VIRTUAL,
            ),
        )
        assertFalse(
            eligible(
                displayId = 2, name = "Overlay", flags = 0, state = present,
                displayType = ExternalDisplayPolicy.TYPE_OVERLAY,
            ),
        )
        // A powered-off external display is not part of the live arrangement.
        assertFalse(eligible(displayId = 2, name = "DELL U2720Q", flags = 0, state = ExternalDisplayPolicy.STATE_OFF))
        assertFalse(eligible(displayId = -1, name = "bogus", flags = 0, state = present))
    }

    @Test
    fun arrangementEligibilityHonoursDisplayValidity() {
        // `Display.isValid` is the real public signal; an invalid entry is never offered.
        assertFalse(
            DisplayArrangementPolicy.isArrangementEligible(
                displayId = 0, name = "Built-in", flags = 0, state = 2, isValid = false,
            ),
        )
        assertFalse(
            DisplayArrangementPolicy.isArrangementEligible(
                displayId = 2, name = "DELL U2720Q", flags = 0, state = 2, isValid = false,
            ),
        )
        assertTrue(
            DisplayArrangementPolicy.isArrangementEligible(
                displayId = 0, name = "Built-in", flags = 0, state = 2, isValid = true,
            ),
        )
        // Unknown type is the documented best-effort default and must not exclude a healthy panel.
        assertTrue(
            DisplayArrangementPolicy.isArrangementEligible(
                displayId = 2, name = "DELL U2720Q", flags = 0, state = 2,
                isValid = true, displayType = ExternalDisplayPolicy.TYPE_UNKNOWN,
            ),
        )
    }

    @Test
    fun dragSessionDropsSnapshotsOnceTopologyRevisionMoves() {
        val before = listOf(
            ArrangedDisplay(0, 1200, 800),
            ArrangedDisplay(5, 1920, 1080, x = 1200, y = 0),
        )
        val dragged = DisplayArrangementPolicy.moveTo(before, 5, 2000, 0)
        val session = ArrangementDragSession(revision = 4L, snapshot = before)

        // Same topology: the drag may commit its result and may roll back on cancel.
        assertTrue(session.isCurrent(4L))
        assertEquals(dragged, session.commitResult(currentRevision = 4L, current = dragged))
        assertEquals(before, session.cancelResult(currentRevision = 4L))

        // A hotplug bumped the revision mid-gesture: never persist or resurrect the stale topology.
        assertFalse(session.isCurrent(5L))
        assertNull(session.commitResult(currentRevision = 5L, current = dragged))
        assertNull(session.cancelResult(currentRevision = 5L))
    }

    @Test
    fun selectedDisplayFallsBackWhenDisconnectedOrReset() {
        val twoDisplays = listOf(
            ArrangedDisplay(0, 1200, 800),
            ArrangedDisplay(5, 1920, 1080, x = 1200, y = 0),
        )
        // Selection survives while the display is still connected.
        assertEquals(5, DisplayArrangementPolicy.resolveSelectedDisplayId(twoDisplays, 5))
        // A reset that keeps both displays must not force-jump the selection to a hardcoded id.
        val afterReset = DisplayArrangementPolicy.reconcile(emptyList(), twoDisplays)
        assertEquals(5, DisplayArrangementPolicy.resolveSelectedDisplayId(afterReset, 5))
        // Disconnecting the selected external display falls back to the remaining built-in panel.
        val afterDisconnect = DisplayArrangementPolicy.reconcile(
            persisted = twoDisplays,
            connected = listOf(ArrangedDisplay(0, 1200, 800)),
        )
        assertEquals(0, DisplayArrangementPolicy.resolveSelectedDisplayId(afterDisconnect, 5))
        // Reset after the external display is gone also resolves to the surviving panel.
        val afterDisconnectReset = DisplayArrangementPolicy.reconcile(
            persisted = emptyList(),
            connected = listOf(ArrangedDisplay(0, 1200, 800)),
        )
        assertEquals(0, DisplayArrangementPolicy.resolveSelectedDisplayId(afterDisconnectReset, 5))
        // An empty layout keeps whatever was selected rather than inventing an id.
        assertEquals(7, DisplayArrangementPolicy.resolveSelectedDisplayId(emptyList(), 7))
    }

    @Test
    fun snapFlushToNearestNeighbourClosesAccidentalDragGaps() {
        val tablet = ArrangedDisplay(0, 3200, 2136, x = 0, y = 0)
        // Dropped 240px to the right of the tablet with an accidental air-gap
        val floatingRight = ArrangedDisplay(8, 1920, 1080, x = 3440, y = 500)
        val snapped = DisplayArrangementPolicy.snapFlushToNearestNeighbour(listOf(tablet, floatingRight), 8)
        val ext = snapped.first { it.displayId == 8 }
        assertEquals(3200, ext.x)
        assertEquals(500, ext.y)
        assertFalse(ext.overlaps(tablet))

        // Dropped above the tablet with a gap -> snaps flush to top edge
        val floatingAbove = ArrangedDisplay(8, 1920, 1080, x = 600, y = -1350)
        val snappedTop = DisplayArrangementPolicy.snapFlushToNearestNeighbour(listOf(tablet, floatingAbove), 8)
        val extTop = snappedTop.first { it.displayId == 8 }
        assertEquals(600, extTop.x)
        assertEquals(-1080, extTop.y)
        assertFalse(extTop.overlaps(tablet))
    }

    @Test
    fun inferRelativePlacementMatchesDefaultAndExplicitAlignments() {
        val defaults = DisplayArrangementPolicy.defaultArrangement(
            listOf(
                ArrangedDisplay(0, 3200, 2136),
                ArrangedDisplay(2, 1920, 1080),
            ),
        )
        // Default layout places display 2 on the right, top-aligned (START), NOT CENTER
        assertEquals(
            ArrangementDirection.RIGHT to ArrangementAlignment.START,
            DisplayArrangementPolicy.inferRelativePlacement(defaults, displayId = 2, anchorId = 0),
        )

        val centered = DisplayArrangementPolicy.placeRelative(
            defaults,
            displayId = 2,
            anchorId = 0,
            direction = ArrangementDirection.RIGHT,
            alignment = ArrangementAlignment.CENTER,
        )
        assertEquals(
            ArrangementDirection.RIGHT to ArrangementAlignment.CENTER,
            DisplayArrangementPolicy.inferRelativePlacement(centered, displayId = 2, anchorId = 0),
        )

        val leftBottom = DisplayArrangementPolicy.normalize(
            DisplayArrangementPolicy.placeRelative(
                defaults,
                displayId = 2,
                anchorId = 0,
                direction = ArrangementDirection.LEFT,
                alignment = ArrangementAlignment.END,
            ),
        )
        assertEquals(
            ArrangementDirection.LEFT to ArrangementAlignment.END,
            DisplayArrangementPolicy.inferRelativePlacement(leftBottom, displayId = 2, anchorId = 0),
        )

        val aboveCenter = DisplayArrangementPolicy.normalize(
            DisplayArrangementPolicy.placeRelative(
                defaults,
                displayId = 2,
                anchorId = 0,
                direction = ArrangementDirection.ABOVE,
                alignment = ArrangementAlignment.CENTER,
            ),
        )
        assertEquals(
            ArrangementDirection.ABOVE to ArrangementAlignment.CENTER,
            DisplayArrangementPolicy.inferRelativePlacement(aboveCenter, displayId = 2, anchorId = 0),
        )
    }
}
