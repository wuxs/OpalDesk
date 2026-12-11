package io.github.lengsukq.opaldesk.daemon.input;

import org.junit.Test;
import static org.junit.Assert.*;
import static io.github.lengsukq.opaldesk.daemon.input.DaemonMouseEdgePolicy.*;
import static io.github.lengsukq.opaldesk.daemon.input.ThreeFingerSwipeRecognizer.Action.*;

public class ThreeFingerSwipeRecognizerTest {
    private final ThreeFingerSwipeRecognizer parser = new ThreeFingerSwipeRecognizer(1, 1);
    private long now = 1000;

    private void event(int type, int code, int value) { assertNull(parser.feed(type, code, value, now)); }
    private ThreeFingerSwipeRecognizer.Action frame() { return parser.feed(EV_SYN, SYN_REPORT, 0, now); }
    private void touch(int slot, int x, int y) {
        event(EV_ABS, ABS_MT_SLOT, slot);
        event(EV_ABS, ABS_MT_TRACKING_ID, slot + 10);
        position(slot, x, y);
    }
    private void position(int slot, int x, int y) {
        event(EV_ABS, ABS_MT_SLOT, slot);
        event(EV_ABS, ABS_MT_POSITION_X, x);
        event(EV_ABS, ABS_MT_POSITION_Y, y);
    }
    private void start() {
        assertNull(frame());
        for (int i = 0; i < 3; i++) touch(i, 100 + 20 * i, 100);
        assertNull(frame()); assertTrue(parser.isTracking());
    }
    private void move(int dx, int dy) {
        now += 100;
        for (int i = 0; i < 3; i++) position(i, 100 + 20 * i + dx, 100 + dy);
        assertNull(frame());
    }
    private void lift(int slot) {
        event(EV_ABS, ABS_MT_SLOT, slot);
        event(EV_ABS, ABS_MT_TRACKING_ID, -1);
    }
    private ThreeFingerSwipeRecognizer.Action finish() {
        now += 20;
        lift(0); assertNull(frame());
        lift(1); assertNull(frame());
        lift(2); return frame();
    }

    @Test public void firstGestureNeedsNoPriorSwipeWhenTouchDownIsExplicit() {
        event(EV_KEY, BTN_TOUCH, 1);
        for (int i = 0; i < 3; i++) touch(i, 100 + 20 * i, 100);
        assertNull(frame()); assertTrue(parser.isTracking());
        move(65, 0); assertEquals(RIGHT, finish());
    }

    @Test public void horizontalSwipeEmitsExactlyOnceAfterAllFingersLift() {
        start(); move(-65, 5); assertEquals(LEFT, finish()); assertNull(frame());
        start(); move(65, -5); assertEquals(RIGHT, finish()); assertNull(frame());
    }
    @Test public void verticalSwipeDistinguishesHold() {
        start(); move(2, -70); assertEquals(HOME, finish());
        start(); move(0, -70); now += 400; assertEquals(RECENTS, finish());
        start(); move(0, 70); assertEquals(SCREENSHOT, finish());
    }
    @Test public void rejectsSmallDiagonalPinchAndOneFingerMovement() {
        start(); move(20, 0); assertNull(finish());
        start(); move(70, 70); assertNull(finish());
        start(); now += 100; position(0, 30, 100); position(1, 120, 100); position(2, 210, 100); assertNull(frame()); assertNull(finish());
        start(); now += 100; position(0, 290, 100); assertNull(frame()); assertNull(finish());
    }
    @Test public void rejectsFourFingersClicksAndRecontact() {
        start(); move(60, 0); touch(3, 160, 100); assertNull(frame()); lift(3); assertNull(frame()); assertNull(finish());
        start(); move(60, 0); event(EV_KEY, BTN_MOUSE_FIRST, 1); assertNull(finish());
        start(); move(60, 0); lift(0); assertNull(frame()); touch(0, 150, 100); assertNull(frame()); assertNull(finish());
    }
    @Test public void droppedFrameCancelsGestureAndWaitsForCleanRelease() {
        start(); move(60, 0); event(EV_SYN, SYN_DROPPED, 0); assertFalse(parser.isTracking());
        event(EV_KEY, BTN_TOUCH, 0); assertNull(frame());
        start(); move(60, 0); assertEquals(RIGHT, finish());
    }
    @Test public void excessiveDurationAndTwoFingersDoNotEmit() {
        start(); move(60, 0); now += 2600; assertNull(finish());
        touch(0, 100, 100); touch(1, 120, 100); assertNull(frame());
        position(0, 180, 100); position(1, 200, 100); assertNull(frame());
        lift(0); lift(1); assertNull(frame());
    }
}
