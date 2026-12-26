package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Reaction;
import com.siproxygo.xmpp.Jid;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ReactionTest {

    private static final String ME = "alice@example.org/SiproxyGo.abcd";
    private static final String BOB = "bob@example.org/phone";
    private static final String ROOM_TEXT = "room@conference.example.org";

    private static final Map<String, String> EMOJI =
            Map.of("A", "\uD83D\uDC4D", "B", "\uD83D\uDE02", "C", "\uD83C\uDF89",
                    "X", "\uD83D\uDE42", "Y", "\uD83D\uDE2E");

    private Rig rig;
    private Conversation room;

    @Before
    public void setUp() throws Exception {
        rig = new Rig(ME);
        rig.online();
        room = rig.service.findOrCreateConversation(rig.account, Jid.of(ROOM_TEXT), true, false);
    }

    private Message row(final Conversation conversation) {
        final List<Message> rows = rig.service.databaseBackend.getMessages(conversation, 50);
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    private static String text(final Message message) {
        final StringBuilder out = new StringBuilder();
        for (final Reaction r : message.getReactions()) {
            String letter = r.reaction;
            for (final Map.Entry<String, String> e : EMOJI.entrySet()) {
                if (e.getValue().equals(r.reaction)) {
                    letter = e.getKey();
                }
            }
            out.append(r.from)
                    .append(' ')
                    .append(letter)
                    .append(' ')
                    .append(r.received)
                    .append(' ')
                    .append(r.occupantId)
                    .append(';');
        }
        return out.toString();
    }

    private Conversation chat() {
        return rig.service.find(rig.account, Jid.of("bob@example.org"));
    }

    private void chatMessage(final String originId) throws Exception {
        rig.emit(
                "message",
                new JSONObject()
                        .put("id", "id-" + originId)
                        .put("originId", originId)
                        .put("from", BOB)
                        .put("to", ME)
                        .put("type", "chat")
                        .put("body", "hi")
                        .put("sent", false)
                        .put("delay", 0)
                        .put("source", "live")
                        .put("roomSource", "")
                        .toString());
    }

    private void roomMessage(final String stanzaId) throws Exception {
        rig.emit(
                "message",
                new JSONObject()
                        .put("id", "b1")
                        .put("from", ROOM_TEXT + "/bob")
                        .put("to", ME)
                        .put("type", "groupchat")
                        .put("body", "hi")
                        .put("sent", false)
                        .put("delay", 0)
                        .put("occupantId", "occ-bob")
                        .put("stanzaId", stanzaId)
                        .put("source", "live")
                        .put("roomSource", "groupchat")
                        .toString());
    }

    private void reactions(
            final String from,
            final String to,
            final String type,
            final String target,
            final String occupantId,
            final boolean sent,
            final String... reactions)
            throws Exception {
        rig.emit(
                "messageReactions",
                new JSONObject()
                        .put("id", "x1")
                        .put("from", from)
                        .put("to", to)
                        .put("type", type)
                        .put("target", target)
                        .put(
                                "reactions",
                                new JSONArray(
                                        Arrays.stream(reactions)
                                                .map(r -> EMOJI.getOrDefault(r, r))
                                                .toList()))
                        .put("occupantId", occupantId)
                        .put("sent", sent)
                        .put("delay", 0)
                        .put("source", "live")
                        .toString());
    }

    @Test
    public void chatReactionSetsPeerSet() throws Exception {
        chatMessage("o1");
        reactions(BOB, ME, "chat", "o1", "", false, "A", "B");
        assertEquals(BOB + " A true null;" + BOB + " B true null;", text(row(chat())));
        assertEquals(text(row(chat())), text(chat().findMessageWithUuidOrRemoteId("o1", null, null)));
    }

    @Test
    public void chatReactionSecondSetReplaces() throws Exception {
        chatMessage("o1");
        reactions(BOB, ME, "chat", "o1", "", false, "A", "B");
        reactions("bob@example.org/laptop", ME, "chat", "o1", "", false, "C");
        assertEquals("bob@example.org/laptop C true null;", text(row(chat())));
    }

    @Test
    public void chatReactionEmptyRemoves() throws Exception {
        chatMessage("o1");
        reactions(BOB, ME, "chat", "o1", "", false, "A");
        reactions(BOB, ME, "chat", "o1", "", false);
        assertEquals("", text(row(chat())));
    }

    @Test
    public void ownEchoReplacesOwnSetOnly() throws Exception {
        chatMessage("o1");
        reactions(BOB, ME, "chat", "o1", "", false, "A");
        reactions("alice@example.org/other", BOB, "chat", "o1", "", true, "X");
        reactions("alice@example.org/other", BOB, "chat", "o1", "", true, "Y");
        assertEquals(
                BOB + " A true null;alice@example.org Y false null;", text(row(chat())));
    }

    @Test
    public void roomReactionKeyedByOccupantId() throws Exception {
        roomMessage("s1");
        reactions(ROOM_TEXT + "/carol", ME, "groupchat", "s1", "occ-carol", false, "A");
        reactions(ROOM_TEXT + "/carol2", ME, "groupchat", "s1", "occ-carol", false, "B");
        reactions(ROOM_TEXT + "/dave", ME, "groupchat", "s1", "occ-dave", false, "C");
        assertEquals(
                ROOM_TEXT
                        + "/carol2 B true occ-carol;"
                        + ROOM_TEXT
                        + "/dave C true occ-dave;",
                text(row(room)));
    }

    @Test
    public void roomOwnEchoNotReceived() throws Exception {
        roomMessage("s1");
        reactions(ROOM_TEXT + "/alice", ME, "groupchat", "s1", "occ-alice", true, "A");
        assertEquals(ROOM_TEXT + "/alice A false occ-alice;", text(row(room)));
    }

    private boolean send(final Message message, final String... reactions) throws Exception {
        final boolean sent =
                rig.connection
                        .getManager(com.siproxygo.xmpp.manager.ReactionManager.class)
                        .sendReactions(message, List.of(reactions));
        rig.drain();
        return sent;
    }

    private void joinRoom() throws Exception {
        rig.emit(
                "roomJoined",
                "{\"room\":\"room@conference.example.org\",\"nick\":\"alice\",\"codes\":[110],"
                        + "\"rejoin\":false,\"occupant\":{\"nick\":\"alice\",\"jid\":"
                        + "\"alice@example.org/SiproxyGo.abcd\",\"affiliation\":\"member\","
                        + "\"role\":\"participant\",\"show\":\"\",\"status\":\"\",\"self\":true,"
                        + "\"occupantId\":\"occ-alice\"}}");
    }

    @Test
    public void chatSendCallsReactAndStoresOwnSet() throws Exception {
        chatMessage("o1");
        final int from = rig.glue().calls.size();
        assertTrue(send(chat().findMessageWithUuidOrRemoteId("o1", null, null), "A", "B"));
        assertEquals(List.of("react bob@example.org o1 [\"A\",\"B\"]"), rig.callsAfter(from));
        assertEquals(
                ME + " A false null;" + ME + " B false null;",
                text(row(chat())));
    }

    @Test
    public void chatSendEmptyRemovesAll() throws Exception {
        chatMessage("o1");
        send(chat().findMessageWithUuidOrRemoteId("o1", null, null), "A");
        final int from = rig.glue().calls.size();
        send(chat().findMessageWithUuidOrRemoteId("o1", null, null));
        assertEquals(List.of("react bob@example.org o1 []"), rig.callsAfter(from));
        assertEquals("", text(row(chat())));
    }

    @Test
    public void roomSendCallsReactInRoomWithStanzaId() throws Exception {
        joinRoom();
        roomMessage("s1");
        final int from = rig.glue().calls.size();
        assertTrue(send(room.findMessageWithServerMsgId("s1"), "A"));
        assertEquals(List.of("reactInRoom " + ROOM_TEXT + " s1 [\"A\"]"), rig.callsAfter(from));
        assertEquals(ROOM_TEXT + "/alice A false occ-alice;", text(row(room)));
    }

    @Test
    public void failedSendLogsCodeAndRevertsLocalSet() throws Exception {
        chatMessage("o1");
        final int from = rig.glue().calls.size();
        send(chat().findMessageWithUuidOrRemoteId("o1", null, null), "A");
        rig.emit(
                "result",
                new JSONObject()
                        .put("id", "req-" + from)
                        .put("op", "React")
                        .put("error", new JSONObject().put("code", "invalidArgument"))
                        .toString());
        assertTrue(
                Rig.log()
                        .contains(
                                "event=reaction_send_failed account=alice@example.org op=React"
                                        + " target=o1 code=invalidArgument"));
        assertEquals("", text(row(chat())));
    }

    @Test
    public void nonEmojiReactionIsDropped() throws Exception {
        chatMessage("o1");
        reactions(BOB, ME, "chat", "o1", "", false, "lol", "A");
        assertEquals(BOB + " A true null;", text(row(chat())));
    }

    @Test
    public void missingTargetLogsAndChangesNothing() throws Exception {
        chatMessage("o1");
        roomMessage("s1");
        reactions(BOB, ME, "chat", "o-missing-1", "", false, "A");
        reactions(ROOM_TEXT + "/carol", ME, "groupchat", "s-missing-2", "occ-carol", false, "A");
        assertEquals("", text(row(chat())));
        assertEquals("", text(row(room)));
        final String log = Rig.log();
        assertTrue(log.contains("event=reaction_target_missing account=alice@example.org target=o-missing-1"));
        assertTrue(log.contains("event=reaction_target_missing account=alice@example.org target=s-missing-2"));
    }
}
