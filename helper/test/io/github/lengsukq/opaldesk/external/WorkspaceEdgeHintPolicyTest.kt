package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Deterministic JVM tests for the workspace edge-hint geometry.
 *
 * These cover the device-observable cases the prototype must get right: the four joined edges,
 * mixed display sizes (only the shared span of an edge counts), centre-aligned displays, a gap
 * between displays, leaving the edge band, corners, and display hotplug/rearrangement.
 */
class WorkspaceEdgeHintPolicyTest {

    private val builtIn = ArrangedDisplay(0, 1000, 800, x = 0, y = 0, label = "Tablet")

    @Test
    fun rightJoinedEdgeReportsTargetEntryAndSharedSpan() {
        // External display is shorter and centre-aligned: only y = 100..700 touches the right edge.
        val external = ArrangedDisplay(5, 800, 600, x = 1000, y = 100, label = "External")
        val layout = listOf(builtIn, external)

        val hit = WorkspaceEdgeHintPolicy.findTarget(layout, activeDisplayId = 0, pointerX = 999, pointerY = 400, bandPx = 20)

        requireNotNull(hit)
        assertEquals(WorkspaceEdgeSide.RIGHT, hit.edge)
        assertEquals(5, hit.targetDisplayId)
        assertEquals("External", hit.targetLabel)
        assertEquals(WorkspaceEdgeSide.LEFT, hit.targetEntryEdge)
        assertEquals(0.5f, hit.entryFraction, 0.0001f)
        assertEquals(0.125f, hit.joinStartFraction, 0.0001f)
        assertEquals(0.875f, hit.joinEndFraction, 0.0001f)
    }

    @Test
    fun outsideSharedSpanOfMixedSizeEdgeDoesNotClaimTarget() {
        val external = ArrangedDisplay(5, 800, 600, x = 1000, y = 100)
        val layout = listOf(builtIn, external)

        // Above the short external panel: the pixel is on the built-in right edge, but not joined.
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 0, pointerX = 999, pointerY = 50, bandPx = 20))
        // Below it as well.
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 0, pointerX = 999, pointerY = 750, bandPx = 20))
    }

    @Test
    fun gapBetweenDisplaysIsNotAJoin() {
        val external = ArrangedDisplay(5, 800, 600, x = 1004, y = 100)
        assertNull(
            WorkspaceEdgeHintPolicy.findTarget(listOf(builtIn, external), 0, pointerX = 999, pointerY = 400, bandPx = 20),
        )
    }

    @Test
    fun pointerOutsideEdgeBandIsNotAHint() {
        val external = ArrangedDisplay(5, 800, 600, x = 1000, y = 100)
        val layout = listOf(builtIn, external)
        // 100 px away from the right edge: outside the 20 px band and not near any other edge.
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 0, pointerX = 900, pointerY = 400, bandPx = 20))
        // Leaving the band while the neighbour is still joined resets the hint.
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 0, pointerX = 500, pointerY = 400, bandPx = 20))
    }

    @Test
    fun pointerOutsideActiveDisplayNeverProducesAHint() {
        val external = ArrangedDisplay(5, 800, 600, x = 1000, y = 100)
        val layout = listOf(builtIn, external)
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 0, pointerX = -1, pointerY = 400, bandPx = 20))
        // x == right is already the neighbour's first pixel in desktop space, not the active edge.
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 0, pointerX = 1000, pointerY = 400, bandPx = 20))
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 99, pointerX = 999, pointerY = 400, bandPx = 20))
    }

    @Test
    fun leftJoinedEdgeMapsEntryToTargetRightEdge() {
        val active = ArrangedDisplay(0, 1000, 800, x = 1000, y = 0)
        val external = ArrangedDisplay(7, 800, 600, x = 200, y = 50)
        val hit = WorkspaceEdgeHintPolicy.findTarget(
            listOf(active, external), activeDisplayId = 0, pointerX = 1000, pointerY = 400, bandPx = 10,
        )

        requireNotNull(hit)
        assertEquals(WorkspaceEdgeSide.LEFT, hit.edge)
        assertEquals(WorkspaceEdgeSide.RIGHT, hit.targetEntryEdge)
        assertEquals(7, hit.targetDisplayId)
        assertEquals((400 - 50) / 600f, hit.entryFraction, 0.0001f)
        // The shared span is the whole shorter external panel, not the full active edge.
        assertEquals(50 / 800f, hit.joinStartFraction, 0.0001f)
        assertEquals(650 / 800f, hit.joinEndFraction, 0.0001f)
    }

    @Test
    fun aboveAndBelowJoinedEdgesUsePerpendicularMapping() {
        val active = ArrangedDisplay(0, 1000, 800, x = 0, y = 800)
        val above = ArrangedDisplay(3, 600, 400, x = 150, y = 400)
        val topHit = WorkspaceEdgeHintPolicy.findTarget(
            listOf(active, above), activeDisplayId = 0, pointerX = 500, pointerY = 800, bandPx = 12,
        )

        requireNotNull(topHit)
        assertEquals(WorkspaceEdgeSide.TOP, topHit.edge)
        assertEquals(WorkspaceEdgeSide.BOTTOM, topHit.targetEntryEdge)
        assertEquals((500 - 150) / 600f, topHit.entryFraction, 0.0001f)
        assertEquals(150 / 1000f, topHit.joinStartFraction, 0.0001f)
        assertEquals(750 / 1000f, topHit.joinEndFraction, 0.0001f)

        val activeTop = ArrangedDisplay(0, 1000, 800, x = 0, y = 0)
        val below = ArrangedDisplay(3, 600, 400, x = 100, y = 800)
        val bottomHit = WorkspaceEdgeHintPolicy.findTarget(
            listOf(activeTop, below), activeDisplayId = 0, pointerX = 500, pointerY = 799, bandPx = 12,
        )

        requireNotNull(bottomHit)
        assertEquals(WorkspaceEdgeSide.BOTTOM, bottomHit.edge)
        assertEquals(WorkspaceEdgeSide.TOP, bottomHit.targetEntryEdge)
        assertEquals((500 - 100) / 600f, bottomHit.entryFraction, 0.0001f)
    }

    @Test
    fun stackedNeighboursOnOneEdgeResolveByPointerSpan() {
        val upper = ArrangedDisplay(5, 800, 400, x = 1000, y = 0)
        val lower = ArrangedDisplay(6, 800, 400, x = 1000, y = 400)
        val layout = listOf(builtIn, upper, lower)

        assertEquals(5, WorkspaceEdgeHintPolicy.findTarget(layout, 0, 999, 200, 20)?.targetDisplayId)
        assertEquals(6, WorkspaceEdgeHintPolicy.findTarget(layout, 0, 999, 600, 20)?.targetDisplayId)
        // The exact shared boundary belongs to the lower display, consistently with contains().
        assertEquals(6, WorkspaceEdgeHintPolicy.findTarget(layout, 0, 999, 400, 20)?.targetDisplayId)
    }

    @Test
    fun cornerTieBreaksDeterministically() {
        val layout = listOf(
            builtIn,
            ArrangedDisplay(5, 800, 800, x = 1000, y = 0),
            ArrangedDisplay(6, 800, 800, x = 0, y = -800),
            ArrangedDisplay(7, 800, 800, x = -800, y = 0),
        )
        // x = 0, y = 0 touches LEFT and TOP equally; enum declaration order resolves it.
        val corner = WorkspaceEdgeHintPolicy.findTarget(layout, 0, pointerX = 0, pointerY = 0, bandPx = 20)
        requireNotNull(corner)
        assertEquals(WorkspaceEdgeSide.LEFT, corner.edge)
        assertEquals(7, corner.targetDisplayId)
    }

    @Test
    fun hotplugAndRearrangementInvalidateTheHint() {
        val external = ArrangedDisplay(5, 800, 600, x = 1000, y = 100)
        val joined = listOf(builtIn, external)
        requireNotNull(WorkspaceEdgeHintPolicy.findTarget(joined, 0, 999, 400, 20))

        // Unplugged: the same sample must no longer resolve a target.
        assertNull(WorkspaceEdgeHintPolicy.findTarget(listOf(builtIn), 0, 999, 400, 20))
        // Still connected but moved away (gap): no join.
        assertNull(
            WorkspaceEdgeHintPolicy.findTarget(
                listOf(builtIn, external.copy(x = 1200)),
                0, 999, 400, 20,
            ),
        )
        // Resized so the pointer no longer lies on the shared span.
        assertNull(
            WorkspaceEdgeHintPolicy.findTarget(
                listOf(builtIn, external.copy(heightPx = 300)),
                0, 999, 400, 20,
            ),
        )
    }

    @Test
    fun visibleTargetRetainsOnlyWhileBadgeIsHovered() {
        val hit = WorkspaceEdgeTarget(
            edge = WorkspaceEdgeSide.RIGHT,
            targetDisplayId = 5,
            targetLabel = "External",
            targetEntryEdge = WorkspaceEdgeSide.LEFT,
            entryFraction = 0.5f,
            joinStartFraction = 0.125f,
            joinEndFraction = 0.875f,
        )
        // Live hit is always shown.
        assertEquals(hit, WorkspaceEdgeHintPolicy.visibleTarget(hit, null, badgeHovered = false))
        // Leaving the band hides the hint again (leave reset) ...
        assertNull(WorkspaceEdgeHintPolicy.visibleTarget(null, hit, badgeHovered = false))
        // ... unless the pointer moved onto the badge's own controls to use the manual switch.
        assertEquals(hit, WorkspaceEdgeHintPolicy.visibleTarget(null, hit, badgeHovered = true))
        assertNull(WorkspaceEdgeHintPolicy.visibleTarget(null, null, badgeHovered = true))
        // A newer live hit supersedes the retained one.
        val newer = hit.copy(targetDisplayId = 6)
        assertEquals(newer, WorkspaceEdgeHintPolicy.visibleTarget(newer, hit, badgeHovered = true))
    }

    @Test
    fun closerUnjoinedEdgeDoesNotHideFartherJoinedEdge() {
        // Only the RIGHT edge has a neighbour. The pointer sits nearer the unjoined TOP edge, so
        // "nearest geometric edge" would return null; the nearest *joined* edge must win instead.
        val external = ArrangedDisplay(5, 800, 800, x = 1000, y = 0)
        val layout = listOf(builtIn, external)

        val hit = WorkspaceEdgeHintPolicy.findTarget(layout, 0, pointerX = 995, pointerY = 2, bandPx = 10)

        requireNotNull(hit)
        assertEquals(WorkspaceEdgeSide.RIGHT, hit.edge)
        assertEquals(5, hit.targetDisplayId)
    }

    @Test
    fun displayBandScalesTheWindowBandToSavedDisplayPixels() {
        // A 28 px window band on a 2000 px-wide canvas maps to 14 px on a 1000 px display.
        assertEquals(14, WorkspaceEdgeHintPolicy.displayBandPx(28, 2000, 1000))
        // The opposite direction scales up, and invalid input disables the band.
        assertEquals(56, WorkspaceEdgeHintPolicy.displayBandPx(28, 1000, 2000))
        assertEquals(0, WorkspaceEdgeHintPolicy.displayBandPx(0, 1000, 1000))
        assertEquals(0, WorkspaceEdgeHintPolicy.displayBandPx(28, 0, 1000))
        assertEquals(0, WorkspaceEdgeHintPolicy.displayBandPx(28, 1000, 0))
        // A valid band never collapses to zero on a tiny display.
        assertEquals(1, WorkspaceEdgeHintPolicy.displayBandPx(1, 10000, 100))
    }

    @Test
    fun scaledBandKeepsEdgeDetectionConsistentWithTheWorkspaceRatio() {
        val external = ArrangedDisplay(5, 800, 800, x = 1000, y = 0)
        val layout = listOf(builtIn, external)

        // Desktop distance to the right edge is 15 px. A band converted from a scaled 2000 px
        // window (28 window px -> 14 display px) must reject it; the older naive 20 px band would
        // have claimed it.
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 0, 984, 400, bandXPx = 14, bandYPx = 14))
        // The same sample is inside a 16 display-px band.
        assertEquals(
            5,
            WorkspaceEdgeHintPolicy.findTarget(layout, 0, 984, 400, bandXPx = 16, bandYPx = 16)?.targetDisplayId,
        )
        // Bands are per-axis: a zero horizontal band disables the vertical join, and vice versa.
        assertNull(WorkspaceEdgeHintPolicy.findTarget(layout, 0, 999, 400, bandXPx = 0, bandYPx = 20))
        assertEquals(
            5,
            WorkspaceEdgeHintPolicy.findTarget(layout, 0, 999, 400, bandXPx = 20, bandYPx = 0)?.targetDisplayId,
        )

        // End-to-end scaling: a 2000 px-wide workspace canvas maps its pointer into a 1000 px display,
        // and its 28 px window band converts to 14 display px on both axes.
        val desktop = requireNotNull(
            WorkspaceEdgeHintPolicy.pointerToDesktop(builtIn, xFraction = 1970f / 2000f, yFraction = 800f / 1600f),
        )
        assertEquals(984, desktop.first)
        assertEquals(400, desktop.second)
        val scaledBandX = WorkspaceEdgeHintPolicy.displayBandPx(28, 2000, builtIn.widthPx)
        val scaledBandY = WorkspaceEdgeHintPolicy.displayBandPx(28, 1600, builtIn.heightPx)
        assertEquals(14, scaledBandX)
        assertEquals(14, scaledBandY)
        assertNull(
            WorkspaceEdgeHintPolicy.findTarget(layout, 0, desktop.first, desktop.second, scaledBandX, scaledBandY),
        )
    }

    @Test
    fun pointerToDesktopMapsFractionsAndRejectsOutOfBounds() {
        val active = ArrangedDisplay(0, 1920, 1080)
        assertEquals(0 to 0, WorkspaceEdgeHintPolicy.pointerToDesktop(active, 0f, 0f))
        assertEquals(1919 to 1079, WorkspaceEdgeHintPolicy.pointerToDesktop(active, 1f, 1f))
        assertEquals(960 to 540, WorkspaceEdgeHintPolicy.pointerToDesktop(active, 0.5f, 0.5f))
        // Out-of-bounds or non-finite samples are a leave, never a clamped edge position.
        assertNull(WorkspaceEdgeHintPolicy.pointerToDesktop(active, -0.01f, 0.5f))
        assertNull(WorkspaceEdgeHintPolicy.pointerToDesktop(active, 1.01f, 0.5f))
        assertNull(WorkspaceEdgeHintPolicy.pointerToDesktop(active, 0.5f, -0.01f))
        assertNull(WorkspaceEdgeHintPolicy.pointerToDesktop(active, Float.NaN, 0.5f))
    }
}
