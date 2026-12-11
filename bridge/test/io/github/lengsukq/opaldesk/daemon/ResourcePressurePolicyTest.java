package io.github.lengsukq.opaldesk.daemon;
import io.github.lengsukq.opaldesk.daemon.compositor.ResourcePressurePolicy;
import org.junit.Test;
import static org.junit.Assert.*;
public class ResourcePressurePolicyTest {
    @Test public void thresholdsScaleAndPerformanceModePreservesHardBudget() {
        ResourcePressurePolicy p = new ResourcePressurePolicy();
        assertEquals(2, p.update(500000, 16000000));
        assertEquals(4, p.softBudget(6));
        p.setMode(1);
        assertEquals(6, p.softBudget(6));
        p.setMode(2);
        assertEquals(3, p.softBudget(6));
        assertEquals(0, p.update(4000000, 16000000));
        assertEquals(5, p.softBudget(6));
    }
    @Test public void pressureUsesHysteresisAndNeverDropsBelowTwo() {
        ResourcePressurePolicy p = new ResourcePressurePolicy();
        assertEquals(0, p.update(1500000, 4000000));
        assertEquals(2, p.update(200000, 4000000));
        assertEquals(4, p.softBudget(6));
        assertEquals(2, p.softBudget(2));
        assertEquals(2, p.update(-1, 4000000));
        assertEquals(1, p.update(450000, 4000000));
        assertEquals(0, p.update(1200000, 4000000));
    }
}
