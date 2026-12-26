package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.xmpp.Jid;
import java.util.List;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RoomPmReceiveTest {

    private static final String ROOM_TEXT = "room@conference.example.org";

    private Rig rig;
    private Conversation conversation;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        conversation =
                rig.service.findOrCreateConversation(
                        rig.account, Jid.of(ROOM_TEXT), true, false);
    }

    private List<Message> rows() {
        return rig.service.databaseBackend.getMessages(conversation, 50);
    }

    private static JSONObject pm(
            final String id, final String nick, final String jid, final boolean sent)
            throws Exception {
        final String occupant = ROOM_TEXT + "/" + nick;
        return new JSONObject()
                .put("id", id)
                .put("from", sent ? "alice@example.org/laptop" : occupant)
                .put("to", sent ? occupant : "alice@example.org/SiproxyGo.abcd")
                .put("type", "chat")
                .put("body", "psst")
                .put("sent", sent)
                .put("delay", 0)
                .put("device", 0)
                .put("markable", true)
                .put("occupantId", "occ-" + nick)
                .put("jid", jid)
                .put("refId", id)
                .put("source", sent ? "carbon" : "live")
                .put("roomSource", "private");
    }

    @Test
    public void receivedPmIsPrivateRowInRoom() throws Exception {
        rig.emit("message", pm("p1", "bob", "bob@example.org", false).put("stanzaId", "s1").toString());
        assertEquals(1, rows().size());
        final Message row = rows().get(0);
        assertEquals(Message.TYPE_PRIVATE, row.getType());
        assertEquals(Message.STATUS_RECEIVED, row.getStatus());
        assertEquals(Jid.of(ROOM_TEXT + "/bob"), row.getCounterpart());
        assertEquals(Jid.of("bob@example.org"), row.getTrueCounterpart());
        assertEquals("occ-bob", row.getOccupantId());
        assertEquals("p1", row.getRemoteMsgId());
        assertEquals("s1", row.getServerMsgId());
    }

    @Test
    public void unknownRealJidGivesNoTrueCounterpart() throws Exception {
        rig.emit("message", pm("p1", "bob", "", false).toString());
        assertEquals(1, rows().size());
        assertNull(rows().get(0).getTrueCounterpart());
    }

    @Test
    public void sentCarbonIsSendRowToOccupant() throws Exception {
        rig.emit("message", pm("p1", "bob", "bob@example.org", true).toString());
        assertEquals(1, rows().size());
        final Message row = rows().get(0);
        assertEquals(Message.STATUS_SEND, row.getStatus());
        assertEquals(Message.TYPE_PRIVATE, row.getType());
        assertEquals(Jid.of(ROOM_TEXT + "/bob"), row.getCounterpart());
        assertEquals(Jid.of("bob@example.org"), row.getTrueCounterpart());
        assertTrue(row.isCarbon());
    }

    @Test
    public void sameIdCountsPerOccupant() throws Exception {
        rig.emit("message", pm("p1", "bob", "", false).toString());
        rig.emit("message", pm("p1", "bob", "", false).toString());
        assertEquals(1, rows().size());
        rig.emit("message", pm("p1", "carol", "", false).toString());
        assertEquals(2, rows().size());
    }

    @Test
    public void sentCarbonTwiceIsOneRow() throws Exception {
        rig.emit("message", pm("p1", "bob", "", true).toString());
        rig.emit("message", pm("p1", "bob", "", true).toString());
        assertEquals(1, rows().size());
    }

    private static String pmDecryptFailed(final String id, final String nick) throws Exception {
        return new JSONObject()
                .put("from", ROOM_TEXT + "/" + nick)
                .put("to", "alice@example.org/SiproxyGo.abcd")
                .put("id", id)
                .put("type", "chat")
                .put("sent", false)
                .put("delay", 0)
                .put("reason", "failed")
                .put("device", 4711)
                .put("version", 0)
                .put("namespace", "")
                .put("jid", nick + "@example.org")
                .put("occupantId", "occ-" + nick)
                .put("source", "live")
                .put("roomSource", "private")
                .toString();
    }

    @Test
    public void privateDecryptFailedIsPrivateRow() throws Exception {
        rig.emit("decryptFailed", pmDecryptFailed("e1", "bob"));
        assertEquals(1, rows().size());
        final Message row = rows().get(0);
        assertEquals(Message.TYPE_PRIVATE, row.getType());
        assertEquals(Message.ENCRYPTION_AXOLOTL_FAILED, row.getEncryption());
        assertEquals(Jid.of(ROOM_TEXT + "/bob"), row.getCounterpart());
        assertEquals(Jid.of("bob@example.org"), row.getTrueCounterpart());
        assertEquals("occ-bob", row.getOccupantId());
    }

    @Test
    public void privateDecryptFailedIdCountsPerOccupant() throws Exception {
        rig.emit("decryptFailed", pmDecryptFailed("e1", "bob"));
        rig.emit("decryptFailed", pmDecryptFailed("e1", "bob"));
        assertEquals(1, rows().size());
        rig.emit("decryptFailed", pmDecryptFailed("e1", "carol"));
        assertEquals(2, rows().size());
    }
}
