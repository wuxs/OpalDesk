package io.github.lengsukq.opaldesk.daemon.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class ShellCommandStdinTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void streamsLargeFileThroughRealChildStdin() throws Exception {
        File file = tmp.newFile();
        byte[] payload = new byte[2 * 1024 * 1024 + 17];
        Files.write(file.toPath(), payload);
        ShellCommand.Result result = ShellCommand.runWithTimeout(new String[]{"wc", "-c"}, 5000, file);
        assertTrue(result.output, result.isSuccess());
        assertEquals(String.valueOf(payload.length), result.output.trim());
    }

    @Test public void earlyReaderExitDoesNotReportSuccessfulTransfer() throws Exception {
        File file = tmp.newFile();
        Files.write(file.toPath(), new byte[4 * 1024 * 1024]);
        ShellCommand.Result result = ShellCommand.runWithTimeout(new String[]{"true"}, 5000, file);
        assertFalse(result.isSuccess());
    }

    @Test public void blockedReaderTimesOut() throws Exception {
        File file = tmp.newFile();
        Files.write(file.toPath(), new byte[4 * 1024 * 1024]);
        ShellCommand.Result result = ShellCommand.runWithTimeout(new String[]{"sleep", "5"}, 100, file);
        assertTrue(result.timedOut);
        assertFalse(result.isSuccess());
    }
}
