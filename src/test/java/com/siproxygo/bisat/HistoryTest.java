package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.CountingNotificationService;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class HistoryTest {

    private static final Jid BOB = Jid.of("bob@example.org");
    private static final Jid ROOM = Jid.of("room@conference.example.org");

    private Rig rig;
    private final List<Integer> loaded = new CopyOnWriteArrayList<>();
    private final XmppConnectionService.OnMoreMessagesLoaded callback =
            new XmppConnectionService.OnMoreMessagesLoaded() {
                @Override
                public void onMoreMessagesLoaded(final int count, final Conversation c) {
                    loaded.add(count);
                }

                @Override
                public void informUser(final int r) {}
            };

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        rig.emit("message", message("m1", "s1", "newest", 0, "live"));
    }

    private static String message(
            final String id,
            final String stanzaId,
            final String body,
            final long delay,
            final String source) {
        return "{\"id\":\""
                + id
                + "\",\"from\":\"bob@example.org/phone\",\"to\":\"alice@example.org/SiproxyGo.abcd\","
                + "\"type\":\"chat\",\"body\":\""
                + body
                + "\",\"stanzaId\":\""
                + stanzaId
                + "\",\"source\":\""
                + source
                + "\",\"sent\":false,\"delay\":"
                + delay
                + ",\"device\":0,\"markable\":true,\"refId\":\""
                + id
                + "\"}";
    }

    private static String query(final String with, final boolean room, final String before) {
        return "fetchHistory {\"with\":\""
                + with
                + "\",\"room\":"
                + room
                + ",\"before\":\""
                + before
                + "\",\"end\":0,\"max\":0}";
    }

    private static String ended(final String with, final String oldest, final boolean complete) {
        return "{\"id\":\"run1\",\"with\":\""
                + with
                + "\",\"room\":false,\"count\":2,\"oldest\":\""
                + oldest
                + "\",\"complete\":"
                + complete
                + "}";
    }

    private Conversation bob() {
        return rig.service.find(rig.account, BOB);
    }

    private List<Message> loadedRows(final Conversation conversation) {
        final List<Message> rows = new ArrayList<>();
        conversation.populateWithMessages(rows);
        return rows;
    }

    private List<String> scroll(final Conversation conversation) throws Exception {
        return scroll(conversation, loadedRows(conversation).get(0).getTimeSent());
    }

    private List<String> scroll(final Conversation conversation, final long before)
            throws Exception {
        final int from = rig.glue().calls.size();
        rig.service.loadMoreMessages(conversation, before, callback);
        final CountDownLatch latch = new CountDownLatch(1);
        XmppConnectionService.DATABASE_READER.execute(latch::countDown);
        assertTrue(latch.await(10, TimeUnit.SECONDS));
        rig.drain();
        return rig.callsAfter(from);
    }

    private void result(final int call, final String error) throws Exception {
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + call
                        + "\",\"op\":\"FetchHistory\""
                        + (error == null
                                ? ",\"value\":\"run1\"}"
                                : ",\"error\":{\"code\":\"" + error + "\",\"text\":\"x\"}}"));
    }

    @Test
    public void emptyDbFetchesBeforeOldestArchiveId() throws Exception {
        assertEquals(List.of(query("bob@example.org", false, "s1")), scroll(bob()));
    }

    @Test
    public void roomJoinedWithNoRowsFetchesAfterCatchUp() throws Exception {
        final Conversation room =
                rig.service.findOrCreateConversation(rig.account, ROOM, true, true, false);
        rig.drain();
        rig.emit(
                "roomJoined",
                "{\"room\":\"room@conference.example.org\",\"nick\":\"alice\",\"codes\":[110],"
                        + "\"rejoin\":false,\"occupant\":{\"nick\":\"alice\",\"jid\":"
                        + "\"alice@example.org/SiproxyGo.abcd\",\"affiliation\":\"member\","
                        + "\"role\":\"participant\",\"show\":\"\",\"status\":\"\",\"self\":true,"
                        + "\"occupantId\":\"oid-a\"}}");
        rig.emit("roomSubject", "{\"room\":\"room@conference.example.org\",\"subject\":\"x\"}");
        assertEquals(0, loadedRows(room).size());
        rig.emit(
                "message",
                "{\"id\":\"r1\",\"from\":\"room@conference.example.org/bob\",\"to\":"
                        + "\"alice@example.org/SiproxyGo.abcd\",\"type\":\"groupchat\",\"body\":"
                        + "\"hi\",\"stanzaId\":\"rs1\",\"sent\":false,\"delay\":0,\"device\":0,"
                        + "\"markable\":true,\"occupantId\":\"occ-bob\",\"refId\":\"r1\","
                        + "\"source\":\"catchUp\",\"roomSource\":\"groupchat\"}");
        assertEquals(List.of(query(ROOM.toString(), true, "rs1")), scroll(room));
    }

    @Test
    public void runningFetchIsNotAskedTwice() throws Exception {
        scroll(bob());
        assertEquals(List.of(), scroll(bob()));
    }

    @Test
    public void historyRowsGoInFrontWithoutAlert() throws Exception {
        final var alerts = CountingNotificationService.install(rig.service);
        scroll(bob());
        rig.emit("message", message("h3", "a3", "old", 1600000002000L, "history"));
        rig.emit("message", message("m1", "s1", "newest", 1600000003000L, "history"));
        rig.emit("message", message("h1", "a1", "oldest", 1600000000000L, "history"));
        rig.emit("message", message("h2", "a2", "older", 1600000001000L, "history"));
        assertEquals(0, alerts.pushed);
        assertEquals(0, alerts.backlog);
        assertEquals("m1", loadedRows(bob()).get(3).getRemoteMsgId());
        final List<Message> saved = rig.service.databaseBackend.getMessages(bob(), 50);
        assertEquals(4, saved.size());
        for (final Message m : saved) {
            assertTrue(m.getRemoteMsgId().equals("m1") || m.isRead());
        }
        assertEquals(List.of(), loaded);
        rig.emit("historyEnded", ended("bob@example.org", "a1", false));
        assertEquals(List.of(2), loaded);
        final List<String> order = new ArrayList<>();
        for (final Message m : loadedRows(bob())) {
            order.add(m.getRemoteMsgId());
        }
        assertEquals(List.of("h1", "h2", "h3", "m1"), order);
    }

    @Test
    public void historyEndAppliesTheKeptDisplayedState() throws Exception {
        rig.emit("chatDisplayed", "{\"chat\":\"bob@example.org\",\"stanzaId\":\"a9\"}");
        assertFalse(bob().findMessageWithServerMsgId("s1").isRead());
        scroll(bob());
        rig.emit(
                "message",
                message("h9", "a9", "newer", System.currentTimeMillis() + 60000, "history"));
        assertFalse(bob().findMessageWithServerMsgId("s1").isRead());
        rig.emit("historyEnded", ended("bob@example.org", "a9", false));
        assertTrue(bob().findMessageWithServerMsgId("s1").isRead());
    }

    @Test
    public void scrollDuringFetchReadsNoRowTwice() throws Exception {
        final long newest = loadedRows(bob()).get(0).getTimeSent();
        scroll(bob());
        rig.emit("message", message("h1", "a1", "older", 1600000000000L, "history"));
        assertEquals(List.of(), scroll(bob(), newest));
        assertEquals(2, loadedRows(bob()).size());
    }

    @Test
    public void historyCorrectionEditsItsRowOfTheSameRun() throws Exception {
        scroll(bob());
        rig.emit("message", message("h1", "a1", "helo", 1600000000000L, "history"));
        rig.emit(
                "message",
                message("h2", "a2", "hello", 1600000001000L, "history")
                        .replace("\"sent\"", "\"replace\":\"h1\",\"sent\""));
        final List<Message> saved = rig.service.databaseBackend.getMessages(bob(), 50);
        assertEquals(2, saved.size());
        final Message edited = saved.get(0);
        assertEquals("hello", edited.getBody());
        assertTrue(edited.isRead());
    }

    @Test
    public void nextFetchStartsBeforeTheRunsOldest() throws Exception {
        scroll(bob());
        rig.emit("historyEnded", ended("bob@example.org", "a1", false));
        assertEquals(List.of(2), loaded);
        assertEquals(List.of(query("bob@example.org", false, "a1")), scroll(bob()));
    }

    @Test
    public void completeArchiveStopsFetches() throws Exception {
        scroll(bob());
        rig.emit("historyEnded", ended("bob@example.org", "a1", true));
        assertEquals(List.of(2), loaded);
        assertEquals(List.of(), scroll(bob()));
    }

    @Test
    public void noMessagesLeftLogsTheSkip() throws Exception {
        bob().setHasMessagesLeftOnServer(false);
        assertEquals(List.of(), scroll(bob()));
        assertTrue(
                Rig.log()
                        .contains(
                                "event=history_fetch_skipped with=bob@example.org left=false"
                                        + " cleared=false blocked=false server=false"
                                        + " running=false"));
    }

    @Test
    public void serverAddressSkipsTheFetch() throws Exception {
        final Conversation server =
                rig.service.findOrCreateConversation(
                        rig.account, Jid.of("example.org"), false, true, false);
        rig.drain();
        assertEquals(List.of(), scroll(server, 1600000000000L));
        assertTrue(Rig.log().contains("with=example.org left=true cleared=false"
                + " blocked=false server=true"));
    }

    @Test
    public void callErrorEndsTheWait() throws Exception {
        final int call = rig.glue().calls.size();
        scroll(bob());
        result(call, "notConnected");
        assertEquals(List.of(), loaded);
        assertEquals(List.of(query("bob@example.org", false, "s1")), scroll(bob()));
    }

    @Test
    public void endErrorEndsTheWaitAndKeepsFetching() throws Exception {
        final int call = rig.glue().calls.size();
        scroll(bob());
        result(call, null);
        rig.emit(
                "historyEnded",
                "{\"id\":\"run1\",\"with\":\"bob@example.org\",\"room\":false,\"count\":0,"
                        + "\"complete\":true,\"error\":{\"code\":\"notConnected\",\"text\":\"x\"}}");
        assertEquals(List.of(), loaded);
        assertEquals(List.of(query("bob@example.org", false, "s1")), scroll(bob()));
    }

    @Test
    public void glueRestartEndsTheWait() throws Exception {
        final int call = rig.glue().calls.size();
        scroll(bob());
        result(call, null);
        rig.online();
        assertEquals(List.of(query("bob@example.org", false, "s1")), scroll(bob()));
    }

    @Test
    public void dbPageKeepsRowsThatTieTheOldestLoaded() throws Exception {
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        final Message older = stored(conversation, "older", 1000L);
        final Message tie = stored(conversation, "tie", 2000L);
        final Message loaded = stored(conversation, "loaded", 2000L);
        conversation.add(loaded);
        assertEquals(List.of(older.getUuid(), tie.getUuid()), page(conversation, 50));
        assertEquals(List.of(tie.getUuid()), page(conversation, 1));
    }

    private List<String> page(final Conversation conversation, final int limit) {
        final List<String> uuids = new ArrayList<>();
        for (final Message m :
                rig.service.databaseBackend.getMessages(conversation, limit, 2000L)) {
            uuids.add(m.getUuid());
        }
        return uuids;
    }

    private Message stored(final Conversation conversation, final String body, final long time) {
        final Message message =
                new Message(
                        conversation, body, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        message.setTime(time);
        rig.service.databaseBackend.createMessage(message);
        return message;
    }
}
