package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.preference.PreferenceManager;
import com.siproxygo.AppSettings;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.CountingNotificationService;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.ActivityManager;
import com.siproxygo.xmpp.manager.ChatStateManager;
import com.siproxygo.android.xmpp.model.state.Composing;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MessageHandlerTest {

    private static final Jid BOB = Jid.of("bob@example.org");

    private Rig rig;
    private XmppConnectionService.OnConversationUpdate conversationListener;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private static String message(final String id, final String stanzaId, final String body) {
        return "{\"id\":\""
                + id
                + "\",\"from\":\"bob@example.org/phone\",\"to\":\"alice@example.org/SiproxyGo.abcd\","
                + "\"type\":\"chat\",\"body\":\""
                + body
                + "\",\"stanzaId\":\""
                + stanzaId
                + "\",\"sent\":false,\"delay\":0,\"device\":0,\"markable\":true,\"refId\":\""
                + id
                + "\"}";
    }

    private Conversation bob() {
        return rig.service.find(rig.account, BOB);
    }

    private List<Message> rows() {
        return rig.service.databaseBackend.getMessages(bob(), 50);
    }

    private Message row(final String uuid) {
        for (final Message m : rows()) {
            if (m.getUuid().equals(uuid)) {
                return m;
            }
        }
        throw new AssertionError("no row " + uuid);
    }

    private Message remote(final String id) {
        for (final Message m : rows()) {
            if (id.equals(m.getRemoteMsgId())) {
                return m;
            }
        }
        throw new AssertionError("no row with remote id " + id);
    }

    @Test
    public void messageInsertsRow() throws Exception {
        rig.emit(
                "message",
                "{\"id\":\"m1\",\"from\":\"bob@example.org/phone\","
                        + "\"to\":\"alice@example.org/SiproxyGo.abcd\",\"type\":\"chat\","
                        + "\"body\":\"hi\",\"originId\":\"o1\",\"stanzaId\":\"s1\",\"sent\":false,"
                        + "\"delay\":1700000000000,\"device\":0,\"markable\":true,\"refId\":\"o1\"}");
        final List<Message> rows = rows();
        assertEquals(1, rows.size());
        final Message m = rows.get(0);
        assertEquals("hi", m.getBody());
        assertEquals(Message.STATUS_RECEIVED, m.getStatus());
        assertEquals("o1", m.getRemoteMsgId());
        assertEquals("s1", m.getServerMsgId());
        assertEquals(Jid.of("bob@example.org/phone"), m.getCounterpart());
        assertEquals(1700000000000L, m.getTimeSent());
        assertFalse(m.isCarbon());
        assertTrue(m.markable);
        assertEquals(Message.ENCRYPTION_NONE, m.getEncryption());
        assertFalse(bob().findMessageWithUuidOrRemoteId("o1", null, null).isRead());
    }

    @Test
    public void messageFiresConversationUi() throws Exception {
        final int[] fired = new int[1];
        conversationListener = () -> fired[0]++;
        rig.service.setOnConversationListChangedListener(conversationListener);
        rig.emit("message", message("m1", "s1", "hi"));
        assertTrue(fired[0] > 0);
    }

    @Test
    public void sameStanzaIdTwiceIsOneRow() throws Exception {
        rig.emit("message", message("m1", "s1", "hi"));
        rig.emit("message", message("m1-again", "s1", "hi"));
        assertEquals(1, rows().size());
        assertEquals(1, bob().countMessages());
    }

    @Test
    public void sameIdWithoutStanzaIdIsOneRow() throws Exception {
        rig.emit("message", message("m1", "", "hi"));
        rig.emit("message", message("m1", "s9", "hi"));
        assertEquals(1, rows().size());
        assertEquals("s9", rows().get(0).getServerMsgId());
    }

    @Test
    public void omemoMessageKeepsEncryption() throws Exception {
        rig.emit("message", message("m1", "s1", "secret").replace("\"device\":0", "\"device\":4711"));
        assertEquals(Message.ENCRYPTION_AXOLOTL, rows().get(0).getEncryption());
        assertNull(rows().get(0).getFingerprint());
    }

    @Test
    public void omemoMessageTakesFingerprintFromEvent() throws Exception {
        rig.emit(
                "message",
                message("m1", "s1", "secret")
                        .replace(
                                "\"device\":0",
                                "\"device\":4711,\"fingerprint\":\"aabbccdd 00112233\""));
        assertEquals("05aabbccdd00112233", rows().get(0).getFingerprint());
    }

    @Test
    public void omemoMessageVerifiedIsTrusted() throws Exception {
        rig.emit(
                "message",
                message("m1", "s1", "secret").replace("\"device\":0", "\"device\":7,\"trust\":3"));
        final Message saved = rows().get(0);
        assertNull(saved.getFingerprint());
        assertEquals(7, saved.getOmemoDevice());
        assertEquals(Message.OMEMO_VERIFIED, saved.getOmemoTrust());
        assertTrue(saved.isTrusted());
    }

    @Test
    public void omemoMessageUntrustedIsNotTrusted() throws Exception {
        rig.emit(
                "message",
                message("m1", "s1", "secret").replace("\"device\":0", "\"device\":7,\"trust\":2"));
        assertFalse(rows().get(0).isTrusted());
    }

    @Test
    public void fileUrlBecomesBody() throws Exception {
        rig.emit(
                "message",
                message("m1", "s1", "")
                        .replace(
                                "\"refId\"",
                                "\"files\":[{\"id\":\"f\",\"urls\":[\"https://up.example.org/a.jpg\"]}],"
                                        + "\"refId\""));
        assertEquals("https://up.example.org/a.jpg", rows().get(0).getBody());
    }

    @Test
    public void sentCopyGoesToRecipientChat() throws Exception {
        rig.emit(
                "message",
                "{\"id\":\"c1\",\"from\":\"alice@example.org/laptop\",\"to\":\"bob@example.org\","
                        + "\"type\":\"chat\",\"body\":\"from laptop\",\"stanzaId\":\"s2\","
                        + "\"sent\":true,\"delay\":0,\"device\":0,\"markable\":true,\"refId\":\"c1\"}");
        final Message m = rows().get(0);
        assertEquals(Message.STATUS_SEND, m.getStatus());
        assertTrue(m.isCarbon());
        assertEquals(BOB, m.getCounterpart());
        assertEquals("c1", m.getRemoteMsgId());
    }

    @Test
    public void correctionReplacesBody() throws Exception {
        rig.emit("message", message("m1", "s1", "helo"));
        rig.emit(
                "message",
                message("m2", "s2", "hello").replace("\"refId\"", "\"replace\":\"m1\",\"refId\""));
        assertEquals(1, rows().size());
        assertEquals("hello", rows().get(0).getBody());
        assertEquals(1, bob().countMessages());
    }

    @Test
    public void replyShowsQuote() throws Exception {
        rig.emit("message", reply("m1", "s1", "yes"));
        assertEquals("> quoted\nyes", rows().get(0).getBody());
    }

    @Test
    public void correctedReplyKeepsQuote() throws Exception {
        rig.emit("message", reply("m1", "s1", "yse"));
        rig.emit(
                "message",
                reply("m2", "s2", "yes").replace("\"refId\"", "\"replace\":\"m1\",\"refId\""));
        assertEquals(1, rows().size());
        assertEquals("> quoted\nyes", rows().get(0).getBody());
    }

    @Test
    public void fileUrlReplyKeepsBareUrl() throws Exception {
        rig.emit(
                "message",
                reply("m1", "s1", "https://up.example.org/a.jpg")
                        .replace(
                                "\"refId\"",
                                "\"files\":[{\"id\":\"f\",\"urls\":[\"https://up.example.org/a.jpg\"]}],"
                                        + "\"refId\""));
        final Message m = rows().get(0);
        assertEquals("https://up.example.org/a.jpg", m.getBody());
        assertTrue(m.isOOb());
    }

    private static String reply(final String id, final String stanzaId, final String body) {
        return message(id, stanzaId, body)
                .replace("\"refId\"", "\"replyFallback\":\"> quoted\\n\",\"refId\"");
    }

    private Message send(final String body) throws Exception {
        return send(body, Message.ENCRYPTION_NONE);
    }

    private Message send(final String body, final int encryption) throws Exception {
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        final Message message = new Message(conversation, body, encryption);
        rig.service.sendMessage(message);
        rig.drain();
        return message;
    }

    private void result(final GlueError error, final String value) throws Exception {
        result(rig.glue().calls.size() - 1, error, value);
    }

    private void result(final int call, final GlueError error, final String value)
            throws Exception {
        final String errorField = error == null ? "" : ",\"error\":" + errorJson(error);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + call
                        + "\",\"op\":\"SendMessage\""
                        + errorField
                        + ",\"value\":\""
                        + value
                        + "\"}");
    }

    private static String errorJson(final GlueError error) {
        return "{\"code\":\""
                + error.code()
                + "\",\"condition\":\""
                + error.condition()
                + "\",\"status\":"
                + error.status()
                + ",\"text\":\""
                + error.text()
                + "\"}";
    }

    @Test
    public void sendCallsGlue() throws Exception {
        final Message message = send("hello");
        final var calls = rig.glue().calls;
        assertEquals(
                "sendMessage bob@example.org hello " + id(message), calls.get(calls.size() - 1));
        assertEquals(Message.STATUS_UNSEND, row(message.getUuid()).getStatus());
    }

    @Test
    public void sendIdThenReceiptsMoveStatus() throws Exception {
        final Message message = send("hello");
        final String id = message.getUuid();
        result(null, id);
        assertEquals(id, row(message.getUuid()).getRemoteMsgId());
        rig.emit("acked", "{\"id\":\"" + id + "\"}");
        assertEquals(Message.STATUS_SEND, row(message.getUuid()).getStatus());
        rig.emit("delivered", "{\"id\":\"" + id + "\",\"from\":\"bob@example.org/phone\"}");
        assertEquals(Message.STATUS_SEND_RECEIVED, row(message.getUuid()).getStatus());
        rig.emit(
                "displayed",
                "{\"id\":\"" + id + "\",\"from\":\"bob@example.org/phone\",\"to\":\"alice@example.org\","
                        + "\"type\":\"chat\",\"sent\":false,\"jid\":\"\"}");
        assertEquals(Message.STATUS_SEND_DISPLAYED, row(message.getUuid()).getStatus());
    }

    private Message sendReceived(final String body) throws Exception {
        final Message message = send(body);
        final String id = message.getUuid();
        result(null, id);
        rig.emit("acked", "{\"id\":\"" + id + "\"}");
        rig.emit("delivered", "{\"id\":\"" + id + "\",\"from\":\"bob@example.org/phone\"}");
        Thread.sleep(2);
        return message;
    }

    private static String displayedFor(final String id) {
        return "{\"id\":\""
                + id
                + "\",\"from\":\"bob@example.org/phone\",\"to\":\"alice@example.org\","
                + "\"type\":\"chat\",\"sent\":false,\"jid\":\"\"}";
    }

    @Test
    public void displayedForNewestCoversEarlierRows() throws Exception {
        final Message m1 = sendReceived("one");
        final Message m2 = sendReceived("two");
        final Message m3 = sendReceived("three");
        rig.emit("displayed", displayedFor(m3.getUuid()));
        assertEquals(Message.STATUS_SEND_DISPLAYED, row(m1.getUuid()).getStatus());
        assertEquals(Message.STATUS_SEND_DISPLAYED, row(m2.getUuid()).getStatus());
        assertEquals(Message.STATUS_SEND_DISPLAYED, row(m3.getUuid()).getStatus());
    }

    @Test
    public void displayedForOldestLeavesNewerRowsAlone() throws Exception {
        final Message m1 = sendReceived("one");
        final Message m2 = sendReceived("two");
        final Message m3 = sendReceived("three");
        rig.emit("displayed", displayedFor(m1.getUuid()));
        assertEquals(Message.STATUS_SEND_DISPLAYED, row(m1.getUuid()).getStatus());
        assertEquals(Message.STATUS_SEND_RECEIVED, row(m2.getUuid()).getStatus());
        assertEquals(Message.STATUS_SEND_RECEIVED, row(m3.getUuid()).getStatus());
    }

    @Test
    public void ackBeforeResultStillMovesStatus() throws Exception {
        final Message message = send("hello");
        final String id = message.getUuid();
        rig.emit("acked", "{\"id\":\"" + id + "\"}");
        result(null, id);
        assertEquals(Message.STATUS_SEND, row(message.getUuid()).getStatus());
    }

    @Test
    public void ackOnlyMovesItsOwnRow() throws Exception {
        final Message first = send("one");
        result(null, first.getUuid());
        final Message second = send("two");
        result(null, second.getUuid());
        rig.emit("acked", "{\"id\":\"" + second.getUuid() + "\"}");
        assertEquals(Message.STATUS_UNSEND, row(first.getUuid()).getStatus());
        assertEquals(Message.STATUS_SEND, row(second.getUuid()).getStatus());
    }

    @Test
    public void messageErrorFailsRow() throws Exception {
        final Message message = send("hello");
        final String id = message.getUuid();
        result(null, id);
        rig.emit(
                "messageError",
                "{\"id\":\""
                        + id
                        + "\",\"from\":\"bob@example.org\",\"error\":{\"code\":\"stanza\","
                        + "\"condition\":\"service-unavailable\",\"text\":\"service-unavailable\"}}");
        final Message saved = row(message.getUuid());
        assertEquals(Message.STATUS_SEND_FAILED, saved.getStatus());
        assertEquals("stanza: service-unavailable", saved.getErrorMessage());
    }

    @Test
    public void sendNotConnectedWaits() throws Exception {
        final Message message = send("hello");
        result(ResultHandler.NOT_CONNECTED, "");
        assertEquals(Message.STATUS_WAITING, row(message.getUuid()).getStatus());
    }

    @Test
    public void sendErrorFails() throws Exception {
        final Message message = send("hello");
        result(new GlueError("invalidArgument", "bad address"), "");
        assertEquals(Message.STATUS_SEND_FAILED, row(message.getUuid()).getStatus());
    }

    @Test
    public void resendCallsGlueAgain() throws Exception {
        final Message message = send("hello");
        result(ResultHandler.NOT_CONNECTED, "");
        final int before = rig.glue().calls.size();
        rig.service.resendMessage(message, false);
        rig.drain();
        assertEquals(before + 1, rig.glue().calls.size());
        assertEquals(
                "sendMessage bob@example.org hello " + id(message), rig.glue().calls.get(before));
        assertEquals(Message.STATUS_UNSEND, row(message.getUuid()).getStatus());
        assertEquals(1, rows().size());
    }

    @Test
    public void ownDisplayedMarksChatRead() throws Exception {
        rig.emit("message", message("m1", "s1", "hi"));
        assertFalse(bob().findMessageWithUuidOrRemoteId("m1", null, null).isRead());
        rig.emit(
                "displayed",
                "{\"id\":\"m1\",\"from\":\"alice@example.org/laptop\",\"to\":\"bob@example.org\","
                        + "\"type\":\"chat\",\"sent\":true,\"jid\":\"\"}");
        assertTrue(bob().findMessageWithUuidOrRemoteId("m1", null, null).isRead());
    }

    @Test
    public void chatStateSetsIncoming() throws Exception {
        rig.emit("chatState", "{\"from\":\"bob@example.org/phone\",\"state\":\"composing\"}");
        assertEquals(
                Composing.class,
                rig.connection.getManager(ChatStateManager.class).getIncoming(BOB));
    }

    private void bobInRoster() throws InterruptedException {
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"Bob\",\"groups\":[],"
                        + "\"subscription\":\"both\",\"ask\":false}]}");
    }

    private List<String> callsStarting(final String prefix) {
        final List<String> found = new ArrayList<>();
        for (final String call : rig.glue().calls) {
            if (call.startsWith(prefix)) {
                found.add(call.substring(prefix.length()));
            }
        }
        return found;
    }

    @Test
    public void readMarkerGoesToGlue() throws Exception {
        bobInRoster();
        rig.emit(
                "message",
                message("m1", "s1", "hi").replace("\"stanzaId\"", "\"originId\":\"o1\",\"stanzaId\""));
        rig.service.sendReadMarker(bob(), null);
        rig.drain();
        final List<String> sent = callsStarting("sendDisplayed ");
        assertEquals(1, sent.size());
        final JSONObject json = new JSONObject(sent.get(0));
        assertEquals("o1", json.getString("id"));
        assertEquals("bob@example.org/phone", json.getString("from"));
        assertEquals("alice@example.org/SiproxyGo.abcd", json.getString("to"));
        assertEquals("chat", json.getString("type"));
        assertFalse(json.getBoolean("sent"));
        assertEquals("s1", json.getString("stanzaId"));
        assertTrue(json.getBoolean("markable"));
    }

    @Test
    public void readMarkerNotSentWithReceiptsOff() throws Exception {
        rig.account.setReceipts(false);
        bobInRoster();
        rig.emit(
                "message",
                message("m1", "s1", "hi").replace("\"stanzaId\"", "\"originId\":\"o1\",\"stanzaId\""));
        rig.service.sendReadMarker(bob(), null);
        rig.drain();
        assertEquals(List.of(), callsStarting("sendDisplayed "));
    }

    @Test
    public void readMarkerNotForUnmarkable() throws Exception {
        bobInRoster();
        rig.emit("message", message("m1", "s1", "hi").replace("\"markable\":true", "\"markable\":false"));
        rig.service.sendReadMarker(bob(), null);
        rig.drain();
        assertEquals(List.of(), callsStarting("sendDisplayed "));
        assertTrue(bob().findMessageWithUuidOrRemoteId("m1", null, null).isRead());
    }

    @Test
    public void chatStateGoesToGlueOnce() throws Exception {
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        ChatStateManager.send(conversation, Composing.class);
        ChatStateManager.send(conversation, Composing.class);
        rig.drain();
        assertEquals(List.of("bob@example.org composing"), callsStarting("sendChatState "));
    }

    @Test
    public void chatStateNotSentWithChatStatesOff() throws Exception {
        rig.account.setChatStates(false);
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        ChatStateManager.send(conversation, Composing.class);
        rig.drain();
        assertEquals(List.of(), callsStarting("sendChatState "));
    }

    private static String ownState(final String state) {
        return "{\"from\":\"alice@example.org/laptop\",\"to\":\"bob@example.org\",\"state\":\""
                + state
                + "\",\"sent\":true}";
    }

    @Test
    public void ownSentComposingMarksChatRead() throws Exception {
        rig.emit("message", message("m1", "s1", "hi"));
        rig.emit("chatState", ownState("composing"));
        assertTrue(bob().findMessageWithUuidOrRemoteId("m1", null, null).isRead());
        assertNull(
                rig.connection
                        .getManager(ChatStateManager.class)
                        .getIncoming(Jid.of("alice@example.org")));
        assertNull(rig.connection.getManager(ChatStateManager.class).getIncoming(BOB));
        ChatStateManager.send(bob(), Composing.class);
        rig.drain();
        assertEquals(List.of(), callsStarting("sendChatState "));
    }

    @Test
    public void ownSentPausedKeepsChatUnread() throws Exception {
        rig.emit("message", message("m1", "s1", "hi"));
        rig.emit("chatState", ownState("paused"));
        assertFalse(bob().findMessageWithUuidOrRemoteId("m1", null, null).isRead());
    }

    @Test
    public void ownChatStateIsDropped() throws Exception {
        rig.emit("chatState", "{\"from\":\"alice@example.org/laptop\",\"state\":\"composing\"}");
        assertNull(
                rig.connection
                        .getManager(ChatStateManager.class)
                        .getIncoming(Jid.of("alice@example.org")));
    }

    private static String decryptFailed(final String id, final String reason) {
        return "{\"from\":\"bob@example.org/phone\",\"to\":\"alice@example.org/SiproxyGo.abcd\","
                + "\"id\":\""
                + id
                + "\",\"sent\":false,\"error\":\"bisat: some text\",\"reason\":\""
                + reason
                + "\",\"device\":4711,\"version\":0,\"namespace\":\"eu.siacs.conversations.axolotl\"}";
    }

    @Test
    public void decryptFailedInsertsRow() throws Exception {
        rig.emit("decryptFailed", decryptFailed("e1", "notForDevice"));
        rig.emit("decryptFailed", decryptFailed("e2", "failed"));
        rig.emit("decryptFailed", decryptFailed("e2", "failed"));
        rig.emit("decryptFailed", decryptFailed("e3", "noSession"));
        assertEquals(3, rows().size());
        assertEquals(Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE, remote("e1").getEncryption());
        assertEquals(Message.ENCRYPTION_AXOLOTL_FAILED, remote("e2").getEncryption());
        assertEquals(Message.ENCRYPTION_AXOLOTL_FAILED, remote("e3").getEncryption());
        assertEquals(Message.STATUS_RECEIVED, remote("e2").getStatus());
        assertFalse(remote("e2").isRead());
    }

    @Test
    public void decryptFailedReadsReasonNotText() throws Exception {
        rig.emit(
                "decryptFailed",
                decryptFailed("e1", "failed")
                        .replace("bisat: some text", "omemo message is not encrypted for this device"));
        assertEquals(Message.ENCRYPTION_AXOLOTL_FAILED, remote("e1").getEncryption());
    }

    @Test
    public void decryptFailedWithoutReasonIsFailed() throws Exception {
        rig.emit(
                "decryptFailed",
                "{\"from\":\"bob@example.org/phone\",\"id\":\"e1\",\"error\":\"bisat: broken\"}");
        assertEquals(Message.ENCRYPTION_AXOLOTL_FAILED, remote("e1").getEncryption());
    }

    @Test
    public void unsupportedEncryptionIsPlainRow() throws Exception {
        rig.emit(
                "decryptFailed",
                decryptFailed("e1", "unsupported")
                        .replace("eu.siacs.conversations.axolotl", "urn:xmpp:openpgp:0"));
        final Message m = remote("e1");
        assertEquals(Message.ENCRYPTION_NONE, m.getEncryption());
        assertEquals(Message.STATUS_RECEIVED, m.getStatus());
        assertTrue(m.getBody(), m.getBody().contains("urn:xmpp:openpgp:0"));
    }

    private static String archivedDecryptFailed(final String id) {
        return decryptFailed(id, "failed")
                .replace("\"sent\"", "\"stanzaId\":\"s1\",\"delay\":1700000000000,\"sent\"");
    }

    @Test
    public void decryptFailedTakesDelayAndStanzaId() throws Exception {
        rig.emit("decryptFailed", archivedDecryptFailed("e1"));
        final Message m = remote("e1");
        assertEquals(1700000000000L, m.getTimeSent());
        assertEquals("s1", m.getServerMsgId());
    }

    @Test
    public void decryptFailedOlderThanDeletionIsDropped() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(rig.app)
                .edit()
                .putString(AppSettings.AUTOMATIC_MESSAGE_DELETION, "86400")
                .commit();
        rig.emit("decryptFailed", archivedDecryptFailed("e1"));
        assertNull(bob());
    }

    @Test
    public void decryptFailedCatchUpCopyIsOneRow() throws Exception {
        rig.emit("decryptFailed", archivedDecryptFailed("e1"));
        rig.emit("decryptFailed", archivedDecryptFailed("e2"));
        assertEquals(1, rows().size());
    }

    @Test
    public void readableCopyWithNewIdReplacesDecryptError() throws Exception {
        rig.emit("decryptFailed", archivedDecryptFailed("e1"));
        rig.emit("message", message("m1", "s1", "hi"));
        assertEquals(1, rows().size());
        assertEquals("hi", rows().get(0).getBody());
    }

    private static String ownDecryptFailed(final String to) {
        return "{\"from\":\"alice@example.org/laptop\","
                + to
                + "\"id\":\"e9\",\"sent\":true,\"error\":\"bisat: broken\",\"reason\":\"notForDevice\","
                + "\"device\":17,\"version\":0,\"namespace\":\"eu.siacs.conversations.axolotl\"}";
    }

    @Test
    public void ownUndecryptableSendGoesToRecipientChat() throws Exception {
        rig.emit("message", message("m1", "s1", "hi"));
        rig.emit("decryptFailed", ownDecryptFailed("\"to\":\"bob@example.org\","));
        rig.emit("decryptFailed", ownDecryptFailed("\"to\":\"bob@example.org\","));
        assertEquals(2, rows().size());
        assertTrue(bob().findMessageWithUuidOrRemoteId("m1", null, null).isRead());
        final Message m = remote("e9");
        assertEquals(Message.STATUS_SEND, m.getStatus());
        assertEquals(BOB, m.getCounterpart());
        assertTrue(m.isCarbon());
        assertTrue(bob().findMessageWithUuidOrRemoteId("e9", null, null).isRead());
    }

    @Test
    public void ownUndecryptableSendWithoutRecipientIsDropped() throws Exception {
        rig.emit("decryptFailed", ownDecryptFailed(""));
        assertNull(bob());
        assertNull(rig.service.find(rig.account, Jid.of("alice@example.org")));
    }

    private static String id(final Message message) {
        return "{\"id\":\"" + message.getUuid() + "\"}";
    }

    private int sendCalls() {
        int n = 0;
        for (final String call : rig.glue().calls) {
            if (call.startsWith("sendMessage ")) {
                n++;
            }
        }
        return n;
    }

    private String lastCall() {
        final var calls = rig.glue().calls;
        return calls.get(calls.size() - 1);
    }

    @Test
    public void omemoSendCallsSendEncrypted() throws Exception {
        final Message message = send("secret", Message.ENCRYPTION_AXOLOTL);
        assertEquals("sendEncrypted bob@example.org secret " + id(message), lastCall());
        assertEquals(0, sendCalls());
        final String id = message.getUuid();
        result(null, id);
        final Message saved = row(message.getUuid());
        assertEquals(id, saved.getRemoteMsgId());
        assertEquals(Message.ENCRYPTION_AXOLOTL, saved.getEncryption());
    }

    @Test
    public void omemoErrorFailsRowWithText() throws Exception {
        final Message message = send("secret", Message.ENCRYPTION_AXOLOTL);
        result(new GlueError("noDevice", "no device"), "");
        final Message saved = row(message.getUuid());
        assertEquals(Message.STATUS_SEND_FAILED, saved.getStatus());
        assertEquals("noDevice: no device", saved.getErrorMessage());
        assertEquals(0, sendCalls());
    }

    @Test
    public void omemoResendCallsSendEncrypted() throws Exception {
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        final Message message =
                new Message(
                        conversation, "secret", Message.ENCRYPTION_AXOLOTL, Message.STATUS_WAITING);
        conversation.add(message);
        rig.service.databaseBackend.createMessage(message);
        rig.service.sendUnsentMessages(conversation);
        rig.drain();
        assertEquals("sendEncrypted bob@example.org secret " + id(message), lastCall());
        assertEquals(0, sendCalls());
    }

    @Test
    public void storedPgpChoiceFallsBackToDefault() throws Exception {
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        conversation.setNextEncryption(Message.ENCRYPTION_PGP);
        assertNotEquals(Message.ENCRYPTION_PGP, conversation.getNextEncryption());
    }

    @Test
    public void pgpRowNeverReachesGlue() throws Exception {
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        final Message message = new Message(conversation, "x", Message.ENCRYPTION_PGP);
        conversation.add(message);
        rig.service.databaseBackend.createMessage(message);
        final int before = rig.glue().calls.size();
        rig.connection.sendMessage(message);
        rig.drain();
        assertEquals(before, rig.glue().calls.size());
        assertEquals(Message.STATUS_SEND_FAILED, row(message.getUuid()).getStatus());
    }


    private void correct(final Message message, final String body) throws Exception {
        final String uuid = message.getUuid();
        message.putEdited(new Message.BodyVersion(body, message.getEncryption(), null));
        rig.service.databaseBackend.updateMessage(message, uuid);
        rig.service.sendMessage(message);
        rig.drain();
    }

    private static String replace(final String first, final Message message) {
        return "{\"replace\":\"" + first + "\",\"id\":\"" + message.getUuid() + "\"}";
    }

    @Test
    public void correctionSendsReplaceOfFirstId() throws Exception {
        final Message message = send("helo");
        final String firstId = message.getUuid();
        result(null, firstId);
        correct(message, "hello");
        assertEquals(
                "sendMessage bob@example.org hello " + replace(firstId, message), lastCall());
        correct(message, "hello!");
        assertEquals(
                "sendMessage bob@example.org hello! " + replace(firstId, message), lastCall());
        assertEquals(1, rows().size());
    }

    @Test
    public void omemoCorrectionSendsReplace() throws Exception {
        final Message message = send("helo", Message.ENCRYPTION_AXOLOTL);
        final String firstId = message.getUuid();
        result(null, firstId);
        correct(message, "hello");
        assertEquals(
                "sendEncrypted bob@example.org hello " + replace(firstId, message), lastCall());
    }

    @Test
    public void correctionAckMovesStatus() throws Exception {
        final Message message = send("helo");
        final String firstId = message.getUuid();
        result(null, firstId);
        rig.emit("acked", "{\"id\":\"" + firstId + "\"}");
        correct(message, "hello");
        assertEquals(Message.STATUS_UNSEND, row(message.getUuid()).getStatus());
        rig.emit("acked", "{\"id\":\"" + message.getUuid() + "\"}");
        final Message saved = row(message.getUuid());
        assertEquals(Message.STATUS_SEND, saved.getStatus());
        assertEquals(firstId, saved.getRemoteMsgId());
    }

    @Test
    public void archiveCopyOfOwnCorrectionIsNoNewVersion() throws Exception {
        final Message message = send("helo");
        final String firstId = message.getUuid();
        result(null, firstId);
        correct(message, "hello");
        final String correctionId = message.getUuid();
        rig.emit(
                "message",
                "{\"id\":\""
                        + correctionId
                        + "\",\"from\":\"alice@example.org/SiproxyGo.abcd\","
                        + "\"to\":\"bob@example.org\",\"type\":\"chat\",\"body\":\"hello\","
                        + "\"originId\":\""
                        + correctionId
                        + "\",\"stanzaId\":\"s8\",\"sent\":true,\"replace\":\""
                        + firstId
                        + "\",\"delay\":1700000000000,\"device\":0,\"markable\":true,\"refId\":\""
                        + correctionId
                        + "\"}");
        assertEquals(1, rows().size());
        assertEquals(2, row(message.getUuid()).getVersionsAsMessages().size());
    }

    @Test
    public void takenSendIsNotResentAfterReconnect() throws Exception {
        final Message message = send("hello");
        final String id = message.getUuid();
        result(null, id);
        rig.online();
        assertEquals(0, sendCalls());
        final Message saved = row(message.getUuid());
        assertEquals(Message.STATUS_UNSEND, saved.getStatus());
        assertEquals(id, saved.getRemoteMsgId());
    }

    @Test
    public void openSendIsNotResentAfterReconnect() throws Exception {
        final Message message = send("hello");
        rig.online();
        assertEquals(0, sendCalls());
        assertEquals(Message.STATUS_UNSEND, row(message.getUuid()).getStatus());
    }

    @Test
    public void openSendAckedByUuidAfterReconnect() throws Exception {
        final Message message = send("hello");
        rig.online();
        assertNull(row(message.getUuid()).getRemoteMsgId());
        rig.emit("acked", "{\"id\":\"" + message.getUuid() + "\"}");
        assertEquals(Message.STATUS_SEND, row(message.getUuid()).getStatus());
        rig.emit(
                "delivered",
                "{\"id\":\"" + message.getUuid() + "\",\"from\":\"bob@example.org/phone\"}");
        assertEquals(Message.STATUS_SEND_RECEIVED, row(message.getUuid()).getStatus());
    }

    @Test
    public void glueStateErrorFails() throws Exception {
        final Message message = send("hello");
        result(new GlueError("panic", "boom"), "");
        assertEquals(Message.STATUS_SEND_FAILED, row(message.getUuid()).getStatus());
    }

    @Test
    public void readableCopyReplacesDecryptError() throws Exception {
        rig.emit(
                "decryptFailed",
                "{\"from\":\"bob@example.org/phone\",\"id\":\"e1\",\"error\":\"bisat: broken\"}");
        rig.emit("message", message("e1", "s1", "hi"));
        assertEquals(1, rows().size());
        assertEquals("hi", rows().get(0).getBody());
        assertEquals(Message.ENCRYPTION_NONE, rows().get(0).getEncryption());
        assertEquals(1, bob().countMessages());
    }

    @Test
    public void echoOfNoteToSelfIsOneRow() throws Exception {
        final Jid self = Jid.of("alice@example.org");
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, self, false, false);
        final Message message = new Message(conversation, "note", Message.ENCRYPTION_NONE);
        rig.service.sendMessage(message);
        rig.drain();
        final String id = message.getUuid();
        result(null, id);
        rig.emit(
                "message",
                "{\"id\":\""
                        + id
                        + "\",\"from\":\"alice@example.org/SiproxyGo.abcd\","
                        + "\"to\":\"alice@example.org\",\"type\":\"chat\",\"body\":\"note\","
                        + "\"originId\":\""
                        + id
                        + "\",\"stanzaId\":\"s9\",\"sent\":true,\"source\":\"live\","
                        + "\"delay\":0,\"device\":0,\"markable\":true,\"refId\":\""
                        + id
                        + "\"}");
        final List<Message> rows = rig.service.databaseBackend.getMessages(conversation, 50);
        assertEquals(1, rows.size());
        assertEquals("s9", rows.get(0).getServerMsgId());
    }

    @Test
    public void archiveCopyOfOwnSendIsOneRow() throws Exception {
        final Message message = send("hello");
        final String id = message.getUuid();
        result(null, id);
        rig.emit(
                "message",
                "{\"id\":\""
                        + id
                        + "\",\"from\":\"alice@example.org/SiproxyGo.abcd\","
                        + "\"to\":\"bob@example.org\",\"type\":\"chat\",\"body\":\"hello\","
                        + "\"originId\":\""
                        + id
                        + "\",\"stanzaId\":\"s7\",\"sent\":true,"
                        + "\"delay\":1700000000000,\"device\":0,\"markable\":true,\"refId\":\""
                        + id
                        + "\"}");
        assertEquals(1, rows().size());
        assertEquals("s7", row(message.getUuid()).getServerMsgId());
    }

    private static String sentCopy(final long delay) {
        return "{\"id\":\"c1\",\"from\":\"alice@example.org/laptop\",\"to\":\"bob@example.org\","
                + "\"type\":\"chat\",\"body\":\"from laptop\",\"stanzaId\":\"s2\",\"sent\":true,"
                + "\"delay\":"
                + delay
                + ",\"device\":0,\"markable\":true,\"refId\":\"c1\"}";
    }

    private boolean activityRecorded() {
        PreferenceManager.getDefaultSharedPreferences(rig.app)
                .edit()
                .putString(AppSettings.GRACE_PERIOD_LENGTH, "120")
                .commit();
        return rig.connection.getManager(ActivityManager.class).isInGracePeriod();
    }

    @Test
    public void catchUpSentCopyRecordsNoActivity() throws Exception {
        rig.emit("message", sentCopy(1700000000000L));
        assertFalse(activityRecorded());
    }

    @Test
    public void liveSentCopyRecordsActivity() throws Exception {
        rig.emit("message", sentCopy(0));
        assertTrue(activityRecorded());
    }

    @Test
    public void catchUpGivesOneBacklogAlert() throws Exception {
        final var alerts = CountingNotificationService.install(rig.service);
        for (int i = 0; i < 20; i++) {
            rig.emit("message", fromSource(message("d" + i, "sd" + i, "hi"), "catchUp"));
        }
        assertEquals(20, rows().size());
        assertEquals(0, alerts.pushed);
        assertEquals(20, alerts.backlog);
        assertEquals(0, alerts.finished);
        rig.emit("catchUpEnded", "{\"room\":\"\",\"count\":20,\"complete\":true}");
        assertEquals(1, alerts.finished);
    }

    @Test
    public void roomCatchUpEndedLeavesBacklog() throws Exception {
        final var alerts = CountingNotificationService.install(rig.service);
        rig.emit(
                "catchUpEnded",
                "{\"room\":\"room@conference.example.org\",\"count\":0,\"complete\":true}");
        assertEquals(0, alerts.finished);
    }

    @Test
    public void heldMessageAlertsAtOnce() throws Exception {
        final var alerts = CountingNotificationService.install(rig.service);
        rig.emit(
                "message",
                fromSource(message("m1", "s1", "hi"), "held")
                        .replace("\"delay\":0", "\"delay\":1700000000000"));
        assertEquals(1, alerts.pushed);
        assertEquals(0, alerts.backlog);
    }

    private static String fromSource(final String message, final String source) {
        return message.replace("\"sent\"", "\"source\":\"" + source + "\",\"sent\"");
    }

    @Test
    public void liveMessageAlertsAtOnce() throws Exception {
        final var alerts = CountingNotificationService.install(rig.service);
        rig.emit("message", message("m1", "s1", "hi"));
        assertEquals(1, alerts.pushed);
        assertEquals(0, alerts.backlog);
    }

    private void restore(final Conversation conversation) throws Exception {
        final var method =
                XmppConnectionService.class.getDeclaredMethod(
                        "restoreMessages", Conversation.class);
        method.setAccessible(true);
        conversation.clearMessages();
        method.invoke(rig.service, conversation);
    }

    @Test
    public void restoreResendsSendWithoutResultWithSameUuid() throws Exception {
        final Message taken = send("one");
        result(null, "w1");
        final Message open = send("two");
        restore(bob());
        assertEquals(Message.STATUS_UNSEND, row(taken.getUuid()).getStatus());
        assertEquals(Message.STATUS_WAITING, row(open.getUuid()).getStatus());
        rig.online();
        assertEquals(1, sendCalls());
        assertEquals("sendMessage bob@example.org two " + id(open), lastCall());
        assertEquals(Message.STATUS_UNSEND, row(open.getUuid()).getStatus());
        result(null, open.getUuid());
        rig.emit("acked", "{\"id\":\"" + open.getUuid() + "\"}");
        assertEquals(Message.STATUS_SEND, row(open.getUuid()).getStatus());
        assertEquals(open.getUuid(), row(open.getUuid()).getRemoteMsgId());
    }

    @Test
    public void twoCorrectionsGetTheirOwnIds() throws Exception {
        final Message message = send("helo");
        final String firstId = message.getUuid();
        result(null, firstId);
        correct(message, "hello");
        final String secondId = message.getUuid();
        correct(message, "hello!");
        final String thirdId = message.getUuid();
        final Message saved = row(thirdId);
        final List<String> ids = new ArrayList<>();
        for (final Message version : saved.getVersionsAsMessages()) {
            ids.add(version.getRemoteMsgId());
        }
        assertEquals(List.of(firstId, secondId, thirdId), ids);
        assertEquals(firstId, saved.getRemoteMsgId());
        rig.emit("acked", "{\"id\":\"w9\"}");
        final Message next = send("next");
        result(null, "w9");
        assertEquals(Message.STATUS_UNSEND, row(next.getUuid()).getStatus());
    }

    private List<Message> storedRows() {
        return rig.service.databaseBackend.getMessages(
                rig.service.databaseBackend.findConversation(rig.account, BOB), 50);
    }

    private Message stored(final String uuid) {
        for (final Message m : storedRows()) {
            if (m.getUuid().equals(uuid)) {
                return m;
            }
        }
        throw new AssertionError("no row " + uuid);
    }

    private void archiveBob() throws Exception {
        rig.service.archiveConversation(bob());
        rig.drain();
        assertNull(bob());
    }

    @Test
    public void redeliveryOfRowNotInMemoryIsOneRow() throws Exception {
        rig.emit("message", message("m1", "s1", "hi"));
        rig.emit("message", message("m2", "", "ho"));
        bob().remove(bob().findMessageWithUuidOrRemoteId("m1", null, null));
        bob().remove(bob().findMessageWithUuidOrRemoteId("m2", null, null));
        rig.emit("message", message("m1-again", "s1", "hi"));
        rig.emit("message", message("m2", "s2", "ho"));
        assertEquals(2, rows().size());
        assertEquals("s2", remote("m2").getServerMsgId());
    }

    @Test
    public void receivedIdOfSentRowNotInMemoryIsNewRow() throws Exception {
        final Message sent = send("hello");
        result(null, sent.getUuid());
        bob().remove(sent);
        rig.emit("message", message(sent.getUuid(), "", "hi"));
        assertEquals(2, rows().size());
        bob().clearMessages();
        rig.emit("message", message(sent.getUuid(), "", "hi"));
        assertEquals(2, rows().size());
    }

    @Test
    public void redeliveryKeepsArchivedChatArchived() throws Exception {
        rig.emit("message", message("m1", "s1", "hi"));
        archiveBob();
        rig.emit("message", message("m1", "s1", "hi"));
        assertNull(bob());
        assertEquals(1, storedRows().size());
        rig.emit("message", message("m2", "s2", "new"));
        assertEquals(2, rows().size());
    }

    @Test
    public void decryptFailedRedeliveryKeepsArchivedChatArchived() throws Exception {
        rig.emit("decryptFailed", decryptFailed("e1", "failed"));
        archiveBob();
        rig.emit("decryptFailed", decryptFailed("e1", "failed"));
        assertNull(bob());
        assertEquals(1, storedRows().size());
    }

    @Test
    public void readableCopyReplacesDecryptErrorOfArchivedChat() throws Exception {
        rig.emit("decryptFailed", decryptFailed("e1", "failed"));
        archiveBob();
        rig.emit("message", message("e1", "s1", "hi"));
        assertEquals(1, rows().size());
        assertEquals("hi", rows().get(0).getBody());
    }

    @Test
    public void statusEventsMoveRowOfArchivedChat() throws Exception {
        final Message message = send("hello");
        final String id = message.getUuid();
        result(null, id);
        archiveBob();
        rig.emit("acked", "{\"id\":\"" + id + "\"}");
        assertEquals(Message.STATUS_SEND, stored(id).getStatus());
        rig.emit("delivered", "{\"id\":\"" + id + "\",\"from\":\"bob@example.org/phone\"}");
        assertEquals(Message.STATUS_SEND_RECEIVED, stored(id).getStatus());
        rig.emit("displayed", displayedFor(id));
        assertEquals(Message.STATUS_SEND_DISPLAYED, stored(id).getStatus());
        assertNull(bob());
    }

    @Test
    public void receiptLeavesReceivedRowOfArchivedChat() throws Exception {
        rig.emit("message", message("m1", "s1", "hi"));
        archiveBob();
        rig.emit("delivered", "{\"id\":\"m1\",\"from\":\"bob@example.org/phone\"}");
        assertEquals(Message.STATUS_RECEIVED, storedRows().get(0).getStatus());
        assertTrue(Rig.log().contains("event=glue_status_no_row account=alice@example.org"
                + " kind=delivered id=m1"));
    }
}
