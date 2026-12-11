package io.github.lengsukq.opaldesk.daemon.stream;

import org.junit.Test;
import java.security.SecureRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class PublicIpv6InvitationTest {
    @Test public void expiresAndIsSingleUse() {
        AtomicLong now = new AtomicLong(0);
        PublicIpv6Invitation invite = new PublicIpv6Invitation(new SecureRandom(), now::get);
        String first = invite.current();
        assertTrue(first.matches("[0-9a-f]{32}"));
        assertEquals(first, invite.current());
        assertFalse(invite.consume("bad"));
        assertTrue(invite.consume(first));
        assertFalse(invite.consume(first));
        String second = invite.current();
        assertNotEquals(first, second);
        now.addAndGet(300_000L);
        assertFalse(invite.consume(second));
        assertNotEquals(second, invite.current());
        invite.clear();
        assertFalse(invite.consume(second));
    }

    @Test public void twoConcurrentScansCannotConsumeSameInvitation() throws Exception {
        PublicIpv6Invitation invite = new PublicIpv6Invitation();
        String code = invite.current();
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger approved = new AtomicInteger();
        Runnable scan = () -> {
            try { start.await(); if (invite.consume(code)) approved.incrementAndGet(); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        };
        Thread a = new Thread(scan), b = new Thread(scan);
        a.start(); b.start(); start.countDown(); a.join(); b.join();
        assertEquals(1, approved.get());
    }
}
