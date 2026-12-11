package io.github.lengsukq.opaldesk.daemon.platform;

import org.junit.Test;
import java.util.Map;
import static org.junit.Assert.*;

public class PendingOrientationRequestsTest {
    @Test public void queuedRuntimeRequestsSurviveDispatchAndDrainExactlyOnce() {
        PendingOrientationRequests queue = new PendingOrientationRequests();
        queue.record(42, 1);
        queue.record(42, 0);
        queue.record(43, 6);
        Map<Integer, Integer> delivered = queue.drain();
        assertEquals(2, delivered.size());
        assertEquals(Integer.valueOf(0), delivered.get(42));
        assertEquals(Integer.valueOf(6), delivered.get(43));
        assertTrue(queue.drain().isEmpty());
        queue.record(42, -1);
        assertEquals(Integer.valueOf(-1), queue.drain().get(42));
        assertEquals(Integer.valueOf(0), delivered.get(42));
    }

    @Test public void boundsAndStopClearDoNotDropUpdatesForExistingTasks() {
        PendingOrientationRequests queue = new PendingOrientationRequests();
        for (int i = 1; i <= 65; i++) queue.record(i, 0);
        queue.record(64, 1);
        Map<Integer, Integer> delivered = queue.drain();
        assertEquals(64, delivered.size());
        assertFalse(delivered.containsKey(65));
        assertEquals(Integer.valueOf(1), delivered.get(64));
        queue.record(1, 0);
        queue.clear();
        assertTrue(queue.drain().isEmpty());
    }
}
