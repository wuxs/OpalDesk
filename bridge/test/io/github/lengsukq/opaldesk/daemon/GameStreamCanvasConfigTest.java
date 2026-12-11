package io.github.lengsukq.opaldesk.daemon;

import java.io.File;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class GameStreamCanvasConfigTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void negotiatedCanvasIsSessionScopedAndRejectsPhoneUpdates() throws Exception {
        File conf=new File(tmp.getRoot(),"daemon.conf"), profiles=new File(tmp.getRoot(),"profiles.conf");
        DaemonConfig cfg=new DaemonConfig(conf);
        cfg.updateRuntimeConfig(-1,-1,1080,2400,320);
        assertTrue(cfg.beginGameStreamCanvas(1,1920,1080,240));
        assertFalse(cfg.beginGameStreamCanvas(2,2560,1440,240));
        cfg.updateRuntimeConfig(-1,-1,1080,2400,320);
        assertEquals(1920,cfg.getCanvasWidth());
        assertEquals(1080,cfg.getCanvasHeight());
        assertEquals(240,cfg.getCanvasDpi());
        cfg.endGameStreamCanvas(2);
        assertEquals(1920,cfg.getCanvasWidth());
        cfg.endGameStreamCanvas(1);
        assertEquals(1080,cfg.getCanvasWidth());
        assertEquals(2400,cfg.getCanvasHeight());
        assertTrue(cfg.beginGameStreamCanvas(2,3024,1900,240));
        assertEquals(3024,cfg.getCanvasWidth());
        assertEquals(1900,cfg.getCanvasHeight());
        cfg.endGameStreamCanvas(1);
        assertEquals(3024,cfg.getCanvasWidth());
        cfg.endGameStreamCanvas(2);
        DaemonConfig persisted=new DaemonConfig(conf);
        persisted.loadAll();
        assertEquals(1080,persisted.getCanvasWidth());
        assertEquals(2400,persisted.getCanvasHeight());
    }
}
