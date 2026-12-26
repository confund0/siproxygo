package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BisatLogTest {

    @Before
    public void setUp() {
        BisatLog.init(RuntimeEnvironment.getApplication());
        BisatLog.maxFileSizeBytes = 2L * 1024 * 1024;
    }

    @Test
    public void formatQuotesValuesWithSpaces() {
        final String line = BisatLog.format("DEBUG", "connect", "jid", "a b", "port", 5222);
        assertTrue(line.contains("jid=\"a b\""));
        assertTrue(line.contains("port=5222"));
        assertTrue(line.contains("event=connect"));
    }

    @Test
    public void formatLeavesPlainValuesUnquoted() {
        final String line = BisatLog.format("INFO", "state", "status", "online");
        assertTrue(line.contains("status=online"));
    }

    @Test
    public void debugOffDropsLine() throws InterruptedException, IOException {
        BisatLog.setDebug(false);
        final File before = BisatLog.files().length > 0 ? BisatLog.files()[0] : null;
        final long sizeBefore = before == null ? 0 : before.length();
        BisatLog.d("ignored_event", "k", "v");
        BisatLog.flush();
        final File after = BisatLog.files().length > 0 ? BisatLog.files()[0] : null;
        final long sizeAfter = after == null ? 0 : after.length();
        assertEquals(sizeBefore, sizeAfter);
    }

    @Test
    public void debugOnWritesLine() throws InterruptedException, IOException {
        BisatLog.setDebug(true);
        BisatLog.d("recorded_event", "k", "v");
        BisatLog.flush();
        final String content = readMainLogFile();
        assertTrue(content.contains("recorded_event"));
    }

    @Test
    public void crashWritesOneLineAtOnce() throws IOException {
        BisatLog.setDebug(false);
        BisatLog.crash("java.lang.IllegalStateException: x\n\tat A.b(A.java:1)");
        final String content = readMainLogFile();
        assertTrue(
                content.contains(
                        "event=app_crash trace=\"java.lang.IllegalStateException: x\\n\tat A.b(A.java:1)\"\n"));
    }

    @Test
    public void rotatesAtSizeLimit() throws InterruptedException, IOException {
        BisatLog.maxFileSizeBytes = 200;
        BisatLog.setDebug(true);
        for (int i = 0; i < 20; i++) {
            BisatLog.i("rotation_test_event_" + i, "k", "v");
        }
        BisatLog.flush();
        final File[] files = BisatLog.files();
        assertTrue("expected rotation files, got " + files.length, files.length > 1);
    }

    private String readMainLogFile() throws IOException {
        for (final File file : BisatLog.files()) {
            if (file.getName().equals("bisat.log")) {
                return new String(Files.readAllBytes(file.toPath()));
            }
        }
        return "";
    }
}
