package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.siproxygo.xmpp.manager.MessageArchiveManager;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ArchivePrefsTest {

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private MessageArchiveManager archive() {
        return rig.connection.getManager(MessageArchiveManager.class);
    }

    @Test
    public void fetchGivesTheResultValue() throws Exception {
        final int from = rig.glue().calls.size();
        final var future = archive().getArchivingPreference();
        rig.drain();
        assertEquals(List.of("archivePrefs"), rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"ArchivePrefs\",\"value\":{\"default\":\"roster\","
                        + "\"always\":[\"bob@example.org\"],\"never\":[]}}");
        final JSONObject prefs = future.get(1, TimeUnit.SECONDS);
        assertEquals("roster", prefs.getString("default"));
        assertEquals("bob@example.org", prefs.getJSONArray("always").getString(0));
        assertEquals(0, prefs.getJSONArray("never").length());
    }

    @Test
    public void fetchErrorFailsTheFuture() throws Exception {
        final int from = rig.glue().calls.size();
        final var future = archive().getArchivingPreference();
        rig.drain();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"ArchivePrefs\",\"error\":{\"code\":\"notSupported\","
                        + "\"condition\":\"feature-not-implemented\",\"text\":\"no MAM\"}}");
        assertThrows(ExecutionException.class, () -> future.get(1, TimeUnit.SECONDS));
    }

    @Test
    public void setSendsAllFields() throws Exception {
        final int from = rig.glue().calls.size();
        final var prefs =
                new JSONObject("{\"default\":\"always\",\"always\":[],\"never\":[\"x@y.z\"]}");
        archive().setArchivingPreference(prefs);
        rig.drain();
        assertEquals(List.of("setArchivePrefs " + prefs), rig.callsAfter(from));
    }
}
