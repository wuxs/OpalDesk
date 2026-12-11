package io.github.lengsukq.opaldesk.daemon.stream;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class SessionMediaQueueTest {
    @Test public void hundredResizeRequestsPreserveOrderAndModeBarrier() {
        var queue = new SessionMediaQueue();
        List<Runnable> scheduled = new ArrayList<>();
        List<Integer> executed = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            final int n = i;
            queue.submit(scheduled::add, () -> executed.add(n));
        }
        assertEquals(1, scheduled.size());
        scheduled.remove(0).run();
        assertEquals(100, executed.size());
        for (int i = 0; i < 100; i++) assertEquals(i, executed.get(i).intValue());
    }

    @Test public void disconnectDropsPendingAndNewCommands() {
        var queue = new SessionMediaQueue();
        List<Runnable> scheduled = new ArrayList<>();
        queue.submit(scheduled::add, () -> fail("closed session must not run"));
        queue.close();
        queue.submit(scheduled::add, () -> fail("closed session must not accept"));
        scheduled.get(0).run();
        assertEquals(1, scheduled.size());
    }
}
