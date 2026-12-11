package io.github.lengsukq.opaldesk.daemon.stream;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UhidWarpMouseTest {

    @Test
    public void matchesAssociationByUniqueIdIgnoresRequestedPhysicalPort() {
        // Real physical displays pass both uniqueId and physicalPort >= 0, while associateLocked()
        // binds via uniqueId and leaves boundPhysicalPort == -1.
        assertTrue(UhidWarpMouse.matchesAssociation("local:4630946446083286017", -1, "local:4630946446083286017", 1));
        assertTrue(UhidWarpMouse.matchesAssociation("local:panel-0", -1, "local:panel-0", 0));
        assertTrue(UhidWarpMouse.matchesAssociation("local:panel-0", -1, "local:panel-0", -1));
        assertFalse(UhidWarpMouse.matchesAssociation("local:panel-0", -1, "local:hdmi-1", 1));
        assertFalse(UhidWarpMouse.matchesAssociation("local:panel-0", -1, null, 0));
        assertFalse(UhidWarpMouse.matchesAssociation("local:panel-0", -1, "", 0));
    }

    @Test
    public void matchesAssociationByPhysicalPortFallbackOnlyWhenNoUniqueIdRequested() {
        assertTrue(UhidWarpMouse.matchesAssociation(null, 2, null, 2));
        assertTrue(UhidWarpMouse.matchesAssociation(null, 2, "", 2));
        assertFalse(UhidWarpMouse.matchesAssociation(null, 2, null, 1));
        assertFalse(UhidWarpMouse.matchesAssociation(null, 2, "local:hdmi-2", 2));
        assertFalse(UhidWarpMouse.matchesAssociation(null, -1, null, -1));
    }
}
