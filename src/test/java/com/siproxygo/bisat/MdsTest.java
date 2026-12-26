package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.MessageDisplayedSynchronizationManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MdsTest {

    private static final String ME = "alice@example.org/SiproxyGo.abcd";
    private static final String BOB = "bob@example.org";
    private static final String CAROL = "carol@example.org";
    private static final String DAVE = "dave@example.org";
    private static final String ROOM = "room@conference.example.org";

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig(ME);
        rig.online();
        received(BOB, "s1");
        received(BOB, "s2");
        received(BOB, "s3");
        received(CAROL, "c1");
    }

    private void received(final String bare, final String stanzaId) throws Exception {
        received(bare, stanzaId, "live");
    }

    private void received(final String bare, final String stanzaId, final String source)
            throws Exception {
        received(bare + "/phone", "chat", "", stanzaId, source);
    }

    private void received(
            final String from,
            final String type,
            final String roomSource,
            final String stanzaId,
            final String source)
            throws Exception {
        rig.emit(
                "message",
                new JSONObject()
                        .put("id", "id-" + stanzaId)
                        .put("from", from)
                        .put("to", ME)
                        .put("type", type)
                        .put("body", "hi " + stanzaId)
                        .put("sent", false)
                        .put("delay", 0)
                        .put("stanzaId", stanzaId)
                        .put("source", source)
                        .put("roomSource", roomSource)
                        .toString());
    }

    private static JSONObject state(final String chat, final String stanzaId) throws Exception {
        return new JSONObject().put("chat", chat).put("stanzaId", stanzaId);
    }

    private void fetched(final String tail) throws Exception {
        final int index = rig.glue().calls.indexOf("displayedStates");
        assertFalse("bind path made no displayedStates call", index < 0);
        rig.emit(
                "result", "{\"id\":\"req-" + index + "\",\"op\":\"DisplayedStates\"" + tail + "}");
    }

    private Conversation chat(final String bare) {
        return rig.service.find(rig.account, Jid.of(bare));
    }

    private Message row(final String bare, final String stanzaId) {
        for (final Message m : rig.service.databaseBackend.getMessages(chat(bare), 50)) {
            if (stanzaId.equals(m.getServerMsgId())) {
                return m;
            }
        }
        throw new AssertionError("no row " + stanzaId);
    }

    private boolean read(final String bare, final String stanzaId) {
        return chat(bare).findMessageWithServerMsgId(stanzaId).isRead();
    }

    private void assertBobReadUpToS2() throws Exception {
        assertEquals("s2", chat(BOB).getDisplayState());
        assertTrue(read(BOB, "s1"));
        assertTrue(read(BOB, "s2"));
        assertFalse(read(BOB, "s3"));
        assertFalse(read(CAROL, "c1"));
        assertNull(chat(CAROL).getDisplayState());
        Rig.waitFor(() -> row(BOB, "s1").isRead() && row(BOB, "s2").isRead());
        assertFalse(row(BOB, "s3").isRead());
    }

    @Test
    public void newSessionFetchesOnce() {
        assertEquals(1, Collections.frequency(rig.glue().calls, "displayedStates"));
    }

    @Test
    public void fetchMarksTheChatReadUpToTheId() throws Exception {
        fetched(",\"value\":" + new JSONArray().put(state(BOB, "s2")));
        assertBobReadUpToS2();
        final String log = Rig.log();
        assertTrue(log, log.contains("event=mds_apply account=alice@example.org chat=" + BOB
                + " found=true"));
    }

    @Test
    public void pushMarksTheChatReadUpToTheId() throws Exception {
        rig.emit("chatDisplayed", state(BOB, "s2").toString());
        assertBobReadUpToS2();
    }

    @Test
    public void idOfAMessageNotLoadedIsKept() throws Exception {
        fetched(",\"value\":" + new JSONArray().put(state(BOB, "s9")));
        assertEquals("s9", chat(BOB).getDisplayState());
        assertFalse(read(BOB, "s1"));
    }

    @Test
    public void catchUpEndAppliesTheKeptId() throws Exception {
        fetched(",\"value\":" + new JSONArray().put(state(BOB, "s9")));
        received(BOB, "s9", "catchUp");
        assertFalse(read(BOB, "s9"));
        rig.emit("catchUpEnded", "{\"room\":\"\",\"count\":1,\"complete\":true}");
        assertTrue(read(BOB, "s9"));
        assertTrue(read(BOB, "s1"));
        assertFalse(read(CAROL, "c1"));
    }

    @Test
    public void roomCatchUpEndAppliesToThatRoomOnly() throws Exception {
        final Conversation room =
                rig.service.findOrCreateConversation(rig.account, Jid.of(ROOM), true, false);
        rig.emit("chatDisplayed", state(ROOM, "r9").toString());
        rig.emit("chatDisplayed", state(BOB, "s9").toString());
        received(ROOM + "/carol", "groupchat", "groupchat", "r9", "catchUp");
        received(BOB, "s9", "catchUp");
        rig.emit("catchUpEnded", "{\"room\":\"" + ROOM + "\",\"count\":1,\"complete\":true}");
        assertTrue(room.findMessageWithServerMsgId("r9").isRead());
        assertFalse(read(BOB, "s9"));
    }

    @Test
    public void roomPmStateFindsTheRoom() throws Exception {
        final Conversation room =
                rig.service.findOrCreateConversation(rig.account, Jid.of(ROOM), true, false);
        received(ROOM + "/carol", "chat", "private", "p1", "live");
        assertFalse(room.findMessageWithServerMsgId("p1").isRead());
        rig.emit("chatDisplayed", state(ROOM + "/carol", "p1").toString());
        assertEquals("p1", room.getDisplayState());
        assertTrue(room.findMessageWithServerMsgId("p1").isRead());
    }

    @Test
    public void resumedSessionDoesNotFetch() throws Exception {
        rig.reconnect();
        rig.emit("{\"state\":\"connected\",\"resumed\":true}");
        rig.drain();
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
        assertFalse(rig.glue().calls.contains("displayedStates"));
    }

    @Test
    public void unknownChatIsSkipped() throws Exception {
        fetched(",\"value\":" + new JSONArray().put(state(DAVE, "d1")));
        assertNull(chat(DAVE));
        assertFalse(read(BOB, "s1"));
        assertNull(chat(BOB).getDisplayState());
        final String log = Rig.log();
        assertTrue(log, log.contains("event=mds_apply account=alice@example.org chat=" + DAVE
                + " found=false"));
    }

    private List<JSONObject> setDisplayedCalls() throws Exception {
        final List<JSONObject> found = new ArrayList<>();
        for (final String call : rig.glue().calls) {
            if (call.startsWith("setDisplayed ")) {
                found.add(new JSONObject(call.substring("setDisplayed ".length())));
            }
        }
        return found;
    }

    private static void assertSet(
            final JSONObject json,
            final String from,
            final String type,
            final String stanzaId,
            final String roomSource)
            throws Exception {
        assertEquals(from, json.getString("from"));
        assertEquals(ME, json.getString("to"));
        assertEquals(type, json.getString("type"));
        assertFalse(json.getBoolean("sent"));
        assertEquals(stanzaId, json.getString("stanzaId"));
        assertEquals(roomSource, json.getString("roomSource"));
    }

    private Conversation room() {
        return rig.service.findOrCreateConversation(rig.account, Jid.of(ROOM), true, false);
    }

    @Test
    public void readingAChatSetsDisplayed() throws Exception {
        rig.service.sendReadMarker(chat(BOB), null);
        rig.drain();
        final List<JSONObject> calls = setDisplayedCalls();
        assertEquals(1, calls.size());
        assertSet(calls.get(0), BOB + "/phone", "chat", "s3", "");
    }

    @Test
    public void readingARoomSetsDisplayed() throws Exception {
        final Conversation room = room();
        received(ROOM + "/carol", "groupchat", "groupchat", "r1", "live");
        rig.service.sendReadMarker(room, null);
        rig.drain();
        final List<JSONObject> calls = setDisplayedCalls();
        assertEquals(1, calls.size());
        assertSet(calls.get(0), ROOM + "/carol", "groupchat", "r1", "groupchat");
    }

    @Test
    public void roomPmSetsDisplayedAsPrivate() throws Exception {
        final Conversation room = room();
        received(ROOM + "/carol", "chat", "private", "p1", "live");
        rig.service.sendReadMarker(room, null);
        rig.drain();
        assertEquals(List.of(), setDisplayedCalls());
        rig.connection
                .getManager(MessageDisplayedSynchronizationManager.class)
                .displayed(room.findMessageWithServerMsgId("p1"));
        rig.drain();
        final List<JSONObject> calls = setDisplayedCalls();
        assertEquals(1, calls.size());
        assertSet(calls.get(0), ROOM + "/carol", "chat", "p1", "private");
    }

    @Test
    public void noStanzaIdNoSetDisplayed() throws Exception {
        rig.emit(
                "message",
                new JSONObject()
                        .put("id", "id-none")
                        .put("from", DAVE + "/phone")
                        .put("to", ME)
                        .put("type", "chat")
                        .put("body", "hi")
                        .put("sent", false)
                        .put("delay", 0)
                        .put("source", "live")
                        .put("roomSource", "")
                        .toString());
        final Conversation dave = chat(DAVE);
        assertTrue(dave.findMessageWithUuidOrRemoteId("id-none", null, null) != null);
        rig.service.sendReadMarker(dave, null);
        rig.drain();
        assertTrue(dave.findMessageWithUuidOrRemoteId("id-none", null, null).isRead());
        assertEquals(List.of(), setDisplayedCalls());
    }

    @Test
    public void notSupportedChangesNothing() throws Exception {
        rig.service.sendReadMarker(chat(BOB), null);
        rig.drain();
        final int index = rig.glue().calls.indexOf(rig.glue().calls.stream()
                .filter(c -> c.startsWith("setDisplayed ")).findFirst().orElseThrow());
        final int before = rig.glue().calls.size();
        rig.emit(
                "result",
                "{\"id\":\"req-" + index + "\",\"op\":\"SetDisplayed\",\"error\":{\"code\":"
                        + "\"notSupported\",\"condition\":\"\",\"text\":\"\"}}");
        rig.drain();
        assertEquals(before, rig.glue().calls.size());
        assertTrue(read(BOB, "s3"));
        assertNull(chat(BOB).getDisplayState());
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
        final String log = Rig.log();
        assertTrue(log, log.contains("event=mds_set account=alice@example.org result=notSupported"));
    }

    @Test
    public void failedFetchChangesNothing() throws Exception {
        fetched(",\"error\":{\"code\":\"stanza\",\"condition\":\"item-not-found\",\"text\":\"\"}");
        assertNull(chat(BOB).getDisplayState());
        assertFalse(read(BOB, "s1"));
        final String log = Rig.log();
        assertTrue(log, log.contains("event=mds_fetch_failed account=alice@example.org code=stanza"));
    }
}
