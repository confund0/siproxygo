package com.siproxygo.bisat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class GoldenEventsTest {

    private static final Set<String> UNPORTED =
            Set.of(
                    "roomDeclined");

    @Test
    public void everyGoldenEventParsesAndRoutes() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        final File[] files = goldenEventFiles();
        assertTrue("no golden event-*.json files found", files.length > 0);
        int seen = Rig.log().length();
        for (final File file : files) {
            final String kind = kindOf(file.getName());
            final String json = new String(Files.readAllBytes(file.toPath()));
            rig.glue().onEvent.accept(kind, json);
            rig.drain();
            final String log = Rig.log();
            final String added = log.substring(Math.min(seen, log.length()));
            seen = log.length();
            assertFalse(
                    file.getName() + " failed to parse: " + added,
                    added.contains("event=glue_event_bad kind=" + kind));
            assertFalse(
                    file.getName() + " threw in its handler: " + added,
                    added.contains("event=glue_event_failed"));
            if (!UNPORTED.contains(kind)) {
                assertFalse(
                        file.getName() + " has no route: " + added,
                        added.contains("event=glue_event_unported") && added.contains("kind=" + kind));
            }
        }
    }

    @Test
    public void everyRoutedKindHasAGoldenSample() throws Exception {
        final File dir = goldenDir();
        for (final String kind : EventPipeTest.KINDS) {
            if (kind.equals("result")) {
                continue;
            }
            assertTrue(
                    "no golden sample for kind " + kind,
                    new File(dir, "event-" + kind + ".json").isFile());
        }
    }

    private static String kindOf(final String fileName) {
        String name = fileName.substring("event-".length());
        if (name.endsWith(".min.json")) {
            return name.substring(0, name.length() - ".min.json".length());
        }
        return name.substring(0, name.length() - ".json".length());
    }

    private static File[] goldenEventFiles() throws URISyntaxException {
        final File[] files =
                goldenDir().listFiles((d, name) -> name.startsWith("event-") && name.endsWith(".json"));
        return files == null ? new File[0] : files;
    }

    private static File goldenDir() throws URISyntaxException {
        final var url = GoldenEventsTest.class.getClassLoader().getResource("golden");
        return new File(url.toURI());
    }
}
