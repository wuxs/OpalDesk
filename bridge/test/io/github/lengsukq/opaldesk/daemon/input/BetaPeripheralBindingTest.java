package io.github.lengsukq.opaldesk.daemon.input;

import org.junit.Test;
import static org.junit.Assert.*;
import static io.github.lengsukq.opaldesk.daemon.input.BetaPeripheralBinding.Observation.*;

public class BetaPeripheralBindingTest {
    @Test public void targetRequiresBothIdAndUniqueIdentity() {
        BetaPeripheralBinding binding = new BetaPeripheralBinding("abc", 5, "virtual:old", -1, 0);
        assertEquals(TARGET, binding.observe(5, "virtual:old"));
        assertEquals(OTHER, binding.observe(5, "virtual:new"));
        assertEquals(OTHER, binding.observe(8, "local:8"));
        assertEquals(BASELINE, binding.observe(-1, null));
        assertEquals(BASELINE, binding.observe(0, "local:0"));
        assertEquals(UNKNOWN, binding.observe(null, null));
    }

    @Test public void releaseMustSettleBeforeRebinding() {
        BetaPeripheralBinding binding = new BetaPeripheralBinding("abc", 5, "virtual:old", -1, 0);
        binding.beginRelease(100);
        assertFalse(binding.releaseSettled(BASELINE, false, 500));
        binding.removalSent = true;
        assertFalse(binding.releaseSettled(BASELINE, false, 600));
        assertFalse(binding.releaseSettled(TARGET, false, 800));
        assertFalse(binding.releaseSettled(BASELINE, false, 900));
        assertTrue(binding.releaseSettled(BASELINE, false, 1200));
    }

    @Test public void disconnectedCleanupStillRequiresNativeRemovalAndQuietPeriod() {
        BetaPeripheralBinding binding = new BetaPeripheralBinding("abc", 5, "virtual:old", -1, 0);
        binding.beginRelease(0);
        assertFalse(binding.releaseSettled(UNKNOWN, true, 500));
        binding.removalSent = true;
        assertFalse(binding.releaseSettled(UNKNOWN, true, 600));
        assertTrue(binding.releaseSettled(UNKNOWN, true, 900));
    }

    @Test public void ownershipJournalRoundTripsAndRejectsLegacyOrInvalidRows() {
        BetaPeripheralBinding original = new BetaPeripheralBinding("abc", 9, "virtual:uid with spaces", -1, 0);
        BetaPeripheralBinding restored = BetaPeripheralBinding.parse(original.journalLine(), 5);
        assertNotNull(restored);
        assertEquals("abc", restored.descriptor);
        assertTrue(restored.matches(9, "virtual:uid with spaces"));
        assertEquals(-1, restored.baseline);
        assertNull(BetaPeripheralBinding.parse("abc", 0));
        assertNull(BetaPeripheralBinding.parse("abc\t0\t-1\tdmlk", 0));
    }
}
