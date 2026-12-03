package io.github.lengsukq.opaldesk.daemon.input;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class InputDumpInspectorTest {

    @Test
    public void parsesAndroid15PointerChoreographerMultiDisplay() {
        String dump = ""
                + "INPUT MANAGER (dumpsys input)\n"
                + "PointerChoreographer:\n"
                + "  show touches: false\n"
                + "  Default Mouse Display Id: 2\n"
                + "  MousePointerControllers:\n"
                + "    0 : PointerController:\n"
                + "      DisplayId: 0\n"
                + "      Position: [2558.5, 640.0]\n"
                + "      mLocked.displayWidth=2560, mLocked.displayHeight=1600\n"
                + "    2 : PointerController:\n"
                + "      DisplayId: 2\n"
                + "      Position: [12.0, 540.5]\n"
                + "      mLocked.displayWidth=1920, mLocked.displayHeight=1080\n"
                + "  TouchPointerControllers:\n"
                + "    10 : PointerController:\n"
                + "      DisplayId: 0\n"
                + "      Position: [999.0, 999.0]\n"
                + "Input Dispatcher State:\n"
                + "  FocusedDisplay: 0\n";

        InputDumpInspector.Snapshot snap = InputDumpInspector.parseDump(dump);
        assertEquals(2, snap.defaultMouseDisplayId);
        InputDumpInspector.PointerPosition d0 = snap.getForDisplay(0);
        assertNotNull(d0);
        assertEquals(2558.5f, d0.x, 0.01f);
        assertEquals(640.0f, d0.y, 0.01f);
        assertEquals(2560, d0.displayWidth);
        assertEquals(1600, d0.displayHeight);

        InputDumpInspector.PointerPosition d2 = snap.getForDisplay(2);
        assertNotNull(d2);
        assertEquals(12.0f, d2.x, 0.01f);
        assertEquals(540.5f, d2.y, 0.01f);
        assertEquals(1920, d2.displayWidth);
        assertEquals(1080, d2.displayHeight);
    }

    @Test
    public void parsesLegacyPointerControllerWithLockedFieldsAndSkipsSpots() {
        String dump = ""
                + "Input Reader State:\n"
                + "  PointerController:\n"
                + "    Presentation: POINTER\n"
                + "    Pointer Display ID: 0\n"
                + "    mLocked.displayWidth=2880, mLocked.displayHeight=1800\n"
                + "    mLocked.pointerX=140.2, mLocked.pointerY=910.4\n"
                + "    Spot Controllers:\n"
                + "      Position: [10.0, 10.0]\n"
                + "Input Dispatcher State:\n";

        InputDumpInspector.Snapshot snap = InputDumpInspector.parseDump(dump);
        InputDumpInspector.PointerPosition d0 = snap.getForDisplay(0);
        assertNotNull(d0);
        assertEquals(140.2f, d0.x, 0.01f);
        assertEquals(910.4f, d0.y, 0.01f);
        assertEquals(2880, d0.displayWidth);
        assertEquals(1800, d0.displayHeight);
    }

    @Test
    public void parsesPositionKeyValueFormatAndIgnoresSpotOnlyPresentation() {
        String dump = ""
                + "PointerController:\n"
                + "  Presentation: POINTER\n"
                + "  Pointer Display ID: 3\n"
                + "  Position: x=512.00, y=384.25\n";

        InputDumpInspector.Snapshot snap = InputDumpInspector.parseDump(dump);
        InputDumpInspector.PointerPosition d3 = snap.getForDisplay(3);
        assertNotNull(d3);
        assertEquals(512.0f, d3.x, 0.01f);
        assertEquals(384.25f, d3.y, 0.01f);

        String spotOnly = ""
                + "PointerController:\n"
                + "  Presentation: SPOT\n"
                + "  Pointer Display ID: 0\n"
                + "  Position: x=100.0, y=200.0\n";
        assertTrue(InputDumpInspector.parseDump(spotOnly).isEmpty());
    }

    @Test
    public void handlesEmptyAndMalformedDumpSafely() {
        assertTrue(InputDumpInspector.parseDump(null).isEmpty());
        assertTrue(InputDumpInspector.parseDump("").isEmpty());
        assertNull(InputDumpInspector.parseDump("PointerChoreographer:\n  MousePointerControllers:\n").getForDisplay(0));
    }
}
