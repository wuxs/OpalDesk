package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.lengsukq.opaldesk.prefs.SavedLayoutWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class StageCatalogDropPolicyTest {
    private val groups = StageTaskGroups(listOf(StageTaskGroup(1,"A",setOf(10)),StageTaskGroup(2,"B",setOf(20))),1)
    private val area = Rect(100f, 100f, 900f, 700f)
    private val rail = mapOf(2 to Rect(0f,100f,90f,200f),StageTaskGroups.NEW_GROUP_TARGET to Rect(0f,210f,90f,260f))
    private val slot = WindowRect(500,100,900,400)
    private val slots = listOf(slot to Rect(500f,100f,900f,400f))
    private fun target(p: Offset, g: StageTaskGroups = groups) = StageCatalogDropPolicy.resolve(p,area,rail,g,slots)

    @Test fun dropIntoInactiveGroup() = assertEquals(StageCatalogTarget(2),target(Offset(50f,150f)))
    @Test fun dropIntoWorkspace() = assertEquals(StageCatalogTarget(1),target(Offset(200f,500f)))
    @Test fun dropIntoVacancy() = assertEquals(StageCatalogTarget(1,slot),target(Offset(700f,300f)))
    @Test fun rejectOutsideOrNonFinite() {
        assertNull(target(Offset(950f,300f)))
        assertNull(target(Offset(Float.NaN,150f)))
        assertNull(target(Offset(50f,Float.POSITIVE_INFINITY)))
    }
    @Test fun rejectDeletedGroupAndFullRail() {
        assertNull(target(Offset(50f,150f),groups.copy(groups=listOf(groups.active))))
        val full = groups.copy(groups=(1..16).map { StageTaskGroup(it,"G",emptySet()) })
        assertNull(target(Offset(50f,230f),full))
    }
    @Test fun duplicateChecksOnlyTargetGroup() {
        val keys = mapOf(10 to "app",20 to "other")
        assertTrue(StageCatalogDropPolicy.duplicate(groups.active,"app",keys))
        assertFalse(StageCatalogDropPolicy.duplicate(groups.groups.last(),"app",keys))
        val dormant = groups.groups.last().copy(deferred=listOf(SavedLayoutWindow(pkg="app",leftRatio=0f,topRatio=0f,rightRatio=1f,bottomRatio=1f)))
        assertTrue(StageCatalogDropPolicy.duplicate(dormant,"app",keys))
    }
    @Test fun mergeCannotCreateDuplicate() {
        assertTrue(StageCatalogDropPolicy.conflicts(groups.groups.last(),groups.active,mapOf(10 to "app",20 to "app")))
        assertFalse(StageCatalogDropPolicy.conflicts(groups.groups.last(),groups.active,mapOf(10 to "app",20 to "other")))
    }
}
