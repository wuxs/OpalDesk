package io.github.lengsukq.opaldesk.daemon.input;

import org.junit.Test;
import static org.junit.Assert.*;

public class AcceptedKeySequencesTest {
    @Test public void recordsOnlyExplicitlyAcceptedAndDrainsByTarget() {
        AcceptedKeySequences<Integer> keys = new AcceptedKeySequences<>();
        AcceptedKeySequences.Key a = new AcceptedKeySequences.Key(1, 30, 4);
        AcceptedKeySequences.Key b = new AcceptedKeySequences.Key(2, 30, 4);
        assertNull(keys.get(a));
        assertNull(keys.finish(a));
        keys.accept(a, 5);
        keys.accept(b, 6);
        assertEquals(1, keys.drain(target -> target == 5).size());
        assertNull(keys.finish(a));
        assertEquals(Integer.valueOf(6), keys.finish(b));
        assertNull(keys.finish(b));
    }
}
