package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.sink.DisplaySink;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamResourceLeaseTest {
    private static OpalCastProtocol.HelloMsg hello() {
        return new OpalCastProtocol.HelloMsg(1, "Test", "id", "h264", 1920,1080,240,60,
                12000,0,true,"","","wifi_tls",OpalCastProtocol.SESSION_ROLE_DESKTOP,"","","macos");
    }

    @Test public void automaticUsbReverseDoesNotEvictExistingDesktop() {
        RemoteSessionRegistry registry = new RemoteSessionRegistry();
        ClientSession wifi = client(10);
        ClientSession reverse = new ClientSession(11, DisplaySink.SINK_REMOTE_USB, false, false,
                OpalCastProtocol.SESSION_ROLE_DESKTOP, "", "usb-id", "Android USB",
                () -> {}, new ByteArrayOutputStream(), null);
        assertFalse(registry.registerSession(wifi, hello(), "id").capacityExceeded);
        assertTrue(registry.registerSession(reverse, hello(), "usb-id").capacityExceeded);
        assertFalse(wifi.isClosed());
        registry.unregisterSession(wifi, false, false, false);
        registry.finishTransportCleanup(10);
        assertFalse(registry.registerSession(reverse, hello(), "usb-id").capacityExceeded);
    }
    private static ClientSession client(int id) {
        return new ClientSession(id, DisplaySink.SINK_REMOTE_WIFI,false,true,
                OpalCastProtocol.SESSION_ROLE_DESKTOP,"","id","test", () -> {},
                new ByteArrayOutputStream(),null);
    }

    @Test public void reservationBlocksRegistrationAndStaleRelease() {
        RemoteSessionRegistry registry = new RemoteSessionRegistry();
        long lease = registry.acquireGameStreamLease();
        assertTrue(lease > 0);
        assertFalse(registry.hasCapacityForSession(hello(), "id"));
        ClientSession client = client(1);
        assertTrue(registry.registerSession(client,hello(),"id").gameStreamBusy);
        assertFalse(registry.releaseGameStreamLease(lease+1));
        assertEquals(0,registry.acquireGameStreamLease());
        assertTrue(registry.releaseGameStreamLease(lease));
        assertFalse(registry.registerSession(client,hello(),"id").capacityExceeded);
        assertEquals(0,registry.acquireGameStreamLease());
        registry.unregisterSession(client,false,false,false);
        assertEquals(0,registry.acquireGameStreamLease());
        registry.finishTransportCleanup(1);
        long next = registry.acquireGameStreamLease();
        assertTrue(next > lease);
        assertFalse(registry.releaseGameStreamLease(lease));
        assertTrue(registry.releaseGameStreamLease(next));
    }

    @Test public void disconnectedTransportCannotRacePendingDisplayConstruction() {
        RemoteSessionRegistry registry = new RemoteSessionRegistry();
        ClientSession client = client(2);
        assertFalse(registry.registerSession(client,hello(),"id").capacityExceeded);
        assertTrue(registry.beginOpalCastSetup(2));
        registry.unregisterSession(client,false,false,false);
        registry.finishTransportCleanup(2);
        assertEquals(0,registry.acquireGameStreamLease());
        assertFalse(registry.beginOpalCastSetup(2));
        registry.finishOpalCastSetup(2);
        assertTrue(registry.acquireGameStreamLease() > 0);
    }

    @Test public void simultaneousReservationAndRegistrationHaveOnlyOneWinner() throws Exception {
        for (int i = 0; i < 50; i++) {
            RemoteSessionRegistry registry = new RemoteSessionRegistry();
            ClientSession client = client(3);
            CountDownLatch start = new CountDownLatch(1);
            AtomicReference<Long> lease = new AtomicReference<>();
            AtomicReference<RemoteSessionRegistry.RegistrationOutcome> registered = new AtomicReference<>();
            Thread a = new Thread(() -> { await(start); lease.set(registry.acquireGameStreamLease()); });
            Thread b = new Thread(() -> { await(start); registered.set(registry.registerSession(client,hello(),"id")); });
            a.start(); b.start(); start.countDown();
            a.join(2000); b.join(2000);
            assertNotNull(lease.get());
            assertNotNull(registered.get());
            assertEquals(lease.get() > 0, registered.get().gameStreamBusy);
        }
    }

    private static void await(CountDownLatch latch) {
        try { if (!latch.await(2, TimeUnit.SECONDS)) throw new AssertionError("timeout"); }
        catch (InterruptedException e) { throw new AssertionError(e); }
    }
}
