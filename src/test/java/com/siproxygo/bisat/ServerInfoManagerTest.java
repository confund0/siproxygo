package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.siproxygo.xmpp.manager.ServerInfoManager;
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
public class ServerInfoManagerTest {

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private ServerInfoManager serverInfo() {
        return rig.connection.getManager(ServerInfoManager.class);
    }

    @Test
    public void serverInfoCallsDiscoInfoOnTheDomain() throws Exception {
        final int from = rig.glue().calls.size();
        final var future = serverInfo().serverInfo();
        rig.drain();
        assertEquals(List.of("discoInfo example.org "), rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"DiscoInfo\",\"value\":{\"identities\":[],"
                        + "\"features\":[\"urn:xmpp:mam:2\"],\"forms\":[]}}");
        final JSONObject result = future.get(1, TimeUnit.SECONDS);
        assertEquals(1, result.getJSONArray("features").length());
        assertEquals("urn:xmpp:mam:2", result.getJSONArray("features").getString(0));
    }

    @Test
    public void serverInfoErrorFailsTheFuture() throws Exception {
        final int from = rig.glue().calls.size();
        final var future = serverInfo().serverInfo();
        rig.drain();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"DiscoInfo\",\"error\":{\"code\":\"timeout\","
                        + "\"condition\":\"remote-server-timeout\",\"text\":\"no reply\"}}");
        assertThrows(ExecutionException.class, () -> future.get(1, TimeUnit.SECONDS));
    }

    @Test
    public void softwareVersionCallsSoftwareVersionOnTheDomain() throws Exception {
        final int from = rig.glue().calls.size();
        final var future = serverInfo().softwareVersion();
        rig.drain();
        assertEquals(List.of("softwareVersion example.org"), rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"SoftwareVersion\",\"value\":{\"name\":\"Prosody\","
                        + "\"version\":\"13.0\",\"os\":\"Linux\"}}");
        final JSONObject result = future.get(1, TimeUnit.SECONDS);
        assertEquals("Prosody", result.getString("name"));
        assertEquals("13.0", result.getString("version"));
        assertEquals("Linux", result.getString("os"));
    }

    @Test
    public void uploadServiceGivesTheResultValue() throws Exception {
        final int from = rig.glue().calls.size();
        final var future = serverInfo().uploadService();
        rig.drain();
        assertEquals(List.of("uploadService"), rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"UploadService\",\"value\":{\"jid\":\"upload.example.org\","
                        + "\"maxSize\":16777216}}");
        final JSONObject result = future.get(1, TimeUnit.SECONDS);
        assertEquals("upload.example.org", result.getString("jid"));
        assertEquals(16777216, result.getLong("maxSize"));
    }
}
