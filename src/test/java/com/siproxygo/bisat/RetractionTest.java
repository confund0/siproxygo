package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.common.util.concurrent.ListenableFuture;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.ModerationManager;
import java.util.List;
import java.util.concurrent.ExecutionException;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RetractionTest {

    private static final String ROOM_TEXT = "room@conference.example.org";

    private Rig rig;
    private Conversation room;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        room = rig.service.findOrCreateConversation(rig.account, Jid.of(ROOM_TEXT), true, false);
    }

    private List<Message> rows(final Conversation conversation) {
        return rig.service.databaseBackend.getMessages(conversation, 50);
    }

    private Conversation chat(final String bare) {
        return rig.service.find(rig.account, Jid.of(bare));
    }

    private void roomMessage(final String nick, final String id, final String stanzaId)
            throws Exception {
        rig.emit(
                "message",
                new JSONObject()
                        .put("id", id)
                        .put("from", ROOM_TEXT + "/" + nick)
                        .put("to", "alice@example.org/SiproxyGo.abcd")
                        .put("type", "groupchat")
                        .put("body", "hi")
                        .put("sent", false)
                        .put("delay", 0)
                        .put("occupantId", "occ-" + nick)
                        .put("stanzaId", stanzaId)
                        .put("source", "live")
                        .put("roomSource", "groupchat")
                        .toString());
    }

    private void chatMessage(
            final String from, final String to, final String originId, final boolean sent)
            throws Exception {
        rig.emit(
                "message",
                new JSONObject()
                        .put("id", "id-" + originId)
                        .put("originId", originId)
                        .put("from", from)
                        .put("to", to)
                        .put("type", "chat")
                        .put("body", "hi")
                        .put("sent", sent)
                        .put("delay", 0)
                        .put("source", sent ? "carbon" : "live")
                        .put("roomSource", "")
                        .toString());
    }

    private void retracted(
            final String from,
            final String to,
            final String type,
            final String target,
            final String occupantId,
            final boolean sent)
            throws Exception {
        rig.emit(
                "messageRetracted",
                new JSONObject()
                        .put("id", "r1")
                        .put("from", from)
                        .put("to", to)
                        .put("type", type)
                        .put("target", target)
                        .put("occupantId", occupantId)
                        .put("sent", sent)
                        .put("delay", 0)
                        .put("source", "live")
                        .toString());
    }

    private void moderated(final String target) throws Exception {
        rig.emit(
                "messageModerated",
                new JSONObject()
                        .put("id", "m1")
                        .put("room", ROOM_TEXT)
                        .put("target", target)
                        .put("by", ROOM_TEXT + "/carol")
                        .put("delay", 0)
                        .put("source", "live")
                        .toString());
    }

    @Test
    public void roomRetractionBySameOccupantDeletes() throws Exception {
        roomMessage("bob", "b1", "s1");
        retracted(ROOM_TEXT + "/bob", "alice@example.org", "groupchat", "s1", "occ-bob", false);
        assertEquals(0, rows(room).size());
        assertEquals(0, room.countMessages());
    }

    @Test
    public void roomRetractionByOtherOccupantKeeps() throws Exception {
        roomMessage("bob", "b1", "s1");
        retracted(ROOM_TEXT + "/bob", "alice@example.org", "groupchat", "s1", "occ-mallory", false);
        assertEquals(1, rows(room).size());
    }

    @Test
    public void roomRetractionWithoutOccupantIdMatchesFullJid() throws Exception {
        roomMessage("bob", "b1", "s1");
        retracted(ROOM_TEXT + "/carol", "alice@example.org", "groupchat", "s1", "", false);
        assertEquals(1, rows(room).size());
        retracted(ROOM_TEXT + "/bob", "alice@example.org", "groupchat", "s1", "", false);
        assertEquals(0, rows(room).size());
    }

    @Test
    public void ownRoomRetractionDeletesOwnRowOnly() throws Exception {
        roomMessage("bob", "b1", "s1");
        rig.emit(
                "message",
                new JSONObject()
                        .put("id", "a1")
                        .put("from", ROOM_TEXT + "/alice")
                        .put("to", "alice@example.org/SiproxyGo.abcd")
                        .put("type", "groupchat")
                        .put("body", "mine")
                        .put("sent", true)
                        .put("delay", 0)
                        .put("stanzaId", "s2")
                        .put("source", "live")
                        .put("roomSource", "groupchat")
                        .toString());
        assertEquals(2, rows(room).size());
        retracted(ROOM_TEXT + "/alice", ROOM_TEXT, "groupchat", "s1", "occ-alice", true);
        assertEquals(2, rows(room).size());
        retracted(ROOM_TEXT + "/alice", ROOM_TEXT, "groupchat", "s2", "occ-alice", true);
        assertEquals(1, rows(room).size());
    }

    @Test
    public void chatRetractionBySenderDeletes() throws Exception {
        chatMessage("bob@example.org/phone", "alice@example.org/SiproxyGo.abcd", "o1", false);
        final Conversation bob = chat("bob@example.org");
        assertEquals(1, rows(bob).size());
        retracted("bob@example.org/laptop", "alice@example.org", "chat", "o1", "", false);
        assertEquals(0, rows(bob).size());
    }

    @Test
    public void chatRetractionByOtherJidKeeps() throws Exception {
        chatMessage("bob@example.org/phone", "alice@example.org/SiproxyGo.abcd", "o1", false);
        chatMessage("mallory@example.org/pc", "alice@example.org/SiproxyGo.abcd", "o2", false);
        retracted("mallory@example.org/pc", "alice@example.org", "chat", "o1", "", false);
        assertEquals(1, rows(chat("bob@example.org")).size());
    }

    @Test
    public void ownCarbonRetractionDeletesOwnRowOnly() throws Exception {
        chatMessage("alice@example.org/laptop", "bob@example.org", "o1", true);
        chatMessage("bob@example.org/phone", "alice@example.org/SiproxyGo.abcd", "o2", false);
        final Conversation bob = chat("bob@example.org");
        retracted("alice@example.org/laptop", "bob@example.org", "chat", "o2", "", true);
        assertEquals(2, rows(bob).size());
        retracted("alice@example.org/laptop", "bob@example.org", "chat", "o1", "", true);
        assertEquals(1, rows(bob).size());
        assertEquals(Message.STATUS_RECEIVED, rows(bob).get(0).getStatus());
    }

    @Test
    public void moderationDeletesByStanzaIdOnly() throws Exception {
        roomMessage("bob", "b1", "s1");
        moderated("b1");
        assertEquals(1, rows(room).size());
        moderated("s1");
        assertEquals(0, rows(room).size());
        assertEquals(0, room.countMessages());
    }

    private Run moderate(final String serverMsgId) throws Exception {
        final Message message = new Message(room, "hi", Message.ENCRYPTION_NONE);
        message.setServerMsgId(serverMsgId);
        final int from = rig.glue().calls.size();
        final var future = rig.connection.getManager(ModerationManager.class).moderate(message);
        rig.drain();
        return new Run(future, from);
    }

    private record Run(ListenableFuture<Void> future, int from) {}

    private void result(final int index, final String error) throws Exception {
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + index
                        + "\",\"op\":\"ModerateMessage\""
                        + (error == null ? "" : ",\"error\":" + error)
                        + "}");
    }

    @Test
    public void moderateCallsGlueAndResolvesOnResult() throws Exception {
        final var run = moderate("s1");
        assertEquals(
                List.of("moderateMessage " + ROOM_TEXT + " s1 "), rig.callsAfter(run.from()));
        assertFalse(run.future().isDone());
        result(run.from(), null);
        assertTrue(run.future().isDone());
        run.future().get();
    }

    @Test
    public void moderateFailsOnError() throws Exception {
        final var run = moderate("s1");
        result(run.from(), "{\"code\":\"stanza\",\"condition\":\"forbidden\",\"text\":\"no\"}");
        assertTrue(run.future().isDone());
        try {
            run.future().get();
            throw new AssertionError("future did not fail");
        } catch (final ExecutionException e) {
            assertTrue(e.getCause() instanceof IllegalStateException);
        }
    }
}
