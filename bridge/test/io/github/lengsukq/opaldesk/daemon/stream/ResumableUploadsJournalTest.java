package io.github.lengsukq.opaldesk.daemon.stream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.file.Files;
import java.util.Properties;
import static org.junit.Assert.*;

public class ResumableUploadsJournalTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void restoresActualOffsetAndRejectsUnsafeCheckpoint() throws Exception {
        File root = tmp.newFolder("target").getCanonicalFile();
        File part = new File(root, ".opalcast-resume-test.part");
        Files.write(part.toPath(), new byte[]{1, 2, 3});
        File record = tmp.newFile("record.job");
        Properties p = new Properties();
        p.setProperty("owner", "client-A");
        p.setProperty("name", "report.txt");
        p.setProperty("hash", "a".repeat(64));
        p.setProperty("root", root.getPath());
        p.setProperty("part", part.getName());
        p.setProperty("total", "6");
        p.setProperty("touched", Long.toString(System.currentTimeMillis()));
        try (FileOutputStream out = new FileOutputStream(record)) { p.store(out, null); }
        assertEquals(3L, ResumableUploads.persistedOffset(record));
        Files.write(part.toPath(), new byte[]{1,2,3,4});
        assertEquals(4L, ResumableUploads.persistedOffset(record));
        p.setProperty("part", "../outside.part");
        try (FileOutputStream out = new FileOutputStream(record)) { p.store(out, null); }
        try { ResumableUploads.persistedOffset(record); fail("unsafe part"); }
        catch (IOException expected) {}
    }

    @Test public void recoversReceiptWhenProcessDiedImmediatelyAfterRename() throws Exception {
        File root = tmp.newFolder("final").getCanonicalFile();
        File target = new File(root, "report.txt");
        Files.write(target.toPath(), new byte[]{97,98,99});
        File record = tmp.newFile("final.job");
        Properties p = new Properties();
        p.setProperty("owner", "client-A");
        p.setProperty("name", "report.txt");
        p.setProperty("hash", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        p.setProperty("root", root.getPath());
        p.setProperty("part", ".opalcast-resume-test.part");
        p.setProperty("total", "3");
        p.setProperty("touched", Long.toString(System.currentTimeMillis()));
        p.setProperty("finalizing", target.getName());
        try (FileOutputStream out = new FileOutputStream(record)) { p.store(out, null); }
        assertEquals(3L, ResumableUploads.persistedOffset(record));
        Files.write(target.toPath(), new byte[]{97,98,100});
        try { ResumableUploads.persistedOffset(record); fail("changed completed file"); }
        catch (IOException expected) {}
    }
}
