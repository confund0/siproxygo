package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.common.util.concurrent.ListenableFuture;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.DiscoManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.android.xmpp.model.disco.info.Feature;
import com.siproxygo.android.xmpp.model.disco.info.InfoQuery;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Role;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RoomCallsTest {

    private static final Jid ROOM = Jid.of("room@conference.example.org");
    private static final String ROOM_TEXT = "room@conference.example.org";

    private Rig rig;
    private Conversation conversation;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        conversation = rig.service.findOrCreateConversation(rig.account, ROOM, true, false);
    }

    private MultiUserChatManager muc() {
        return rig.connection.getManager(MultiUserChatManager.class);
    }

    private void result(final int index, final String op, final String errorJson)
            throws InterruptedException {
        final String error = errorJson == null ? "" : ",\"error\":" + errorJson;
        rig.emit("result", "{\"id\":\"req-" + index + "\",\"op\":\"" + op + "\"" + error + "}");
    }

    private static String stanzaError(final String condition) {
        return errorOf(new GlueError("stanza", condition, 0, condition));
    }

    private static GlueError netError(final String text) {
        return new GlueError("net", text);
    }

    private static String errorOf(final GlueError error) {
        return "{\"code\":\""
                + error.code()
                + "\",\"condition\":\""
                + error.condition()
                + "\",\"text\":\""
                + error.text()
                + "\"}";
    }

    private String[] joinCall(final int from) {
        final List<String> calls = rig.callsAfter(from);
        assertEquals(calls.toString(), 1, calls.size());
        final String[] parts = calls.get(0).split(" ", 4);
        assertEquals("joinRoom", parts[0]);
        assertEquals(ROOM_TEXT, parts[1]);
        return parts;
    }

    private static Map<String, String> configFields(final JSONObject options) throws Exception {
        final JSONArray fields = options.getJSONObject("config").getJSONArray("fields");
        final Map<String, String> out = new HashMap<>();
        for (int i = 0; i < fields.length(); i++) {
            final JSONObject field = fields.getJSONObject(i);
            final JSONArray values = field.getJSONArray("values");
            assertEquals(1, values.length());
            out.put(field.getString("var"), values.getString(0));
        }
        return out;
    }

    @Test
    public void joinSendsJoinRoomWithChannelConfig() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().join(conversation);
        rig.drain();
        final String[] call = joinCall(from);
        assertEquals("alice", call[2]);
        final JSONObject options = new JSONObject(call[3]);
        assertFalse(options.has("password"));
        assertFalse(options.has("since"));
        final Map<String, String> config = configFields(options);
        assertEquals("1", config.get("muc#roomconfig_persistentroom"));
        assertEquals("0", config.get("muc#roomconfig_membersonly"));
        assertEquals("1", config.get("muc#roomconfig_publicroom"));
        assertEquals("moderators", config.get("muc#roomconfig_whois"));
        assertTrue(muc().isJoinInProgress(conversation));
        assertFalse(future.isDone());

        result(from, "JoinRoom", null);
        assertTrue(future.isDone());
        future.get();
        assertFalse(muc().isJoinInProgress(conversation));
        assertEquals(MucOptions.Error.NONE, conversation.getMucOptions().getError());
    }

    @Test
    public void joinSendsPasswordAndSinceOfLastMessage() throws Exception {
        final Message received =
                new Message(conversation, "hi", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        received.setCounterpart(Jid.of("room@conference.example.org/bob"));
        received.setTime(1700000000000L);
        conversation.add(received);
        conversation.setMucPassword("pw");
        final int from = rig.glue().calls.size();
        muc().join(conversation);
        rig.drain();
        final JSONObject options = new JSONObject(joinCall(from)[3]);
        assertEquals("pw", options.getString("password"));
        assertEquals(1700000000000L, options.getLong("since"));
    }

    @Test
    public void createPublicChannelJoinCarriesItsConfig() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Conversation> future = muc().createPublicChannel(ROOM, "Name");
        rig.drain();
        final Map<String, String> config = configFields(new JSONObject(joinCall(from)[3]));
        assertEquals("0", config.get("muc#roomconfig_membersonly"));
        assertEquals("1", config.get("muc#roomconfig_publicroom"));
        assertEquals("moderators", config.get("muc#roomconfig_whois"));
        assertEquals("Name", config.get("muc#roomconfig_roomname"));
        assertFalse(future.isDone());

        result(from, "JoinRoom", null);
        assertTrue(future.isDone());
        assertEquals(conversation, future.get());
    }

    @Test
    public void createPrivateGroupChatJoinCarriesMembersOnlyAndName() throws Exception {
        seedMucService();
        final int from = rig.glue().calls.size();
        final ListenableFuture<Conversation> future =
                muc().createPrivateGroupChat("Team", List.of());
        rig.drain();
        final List<String> calls = rig.callsAfter(from);
        assertEquals(calls.toString(), 1, calls.size());
        final String[] call = calls.get(0).split(" ", 4);
        assertEquals("joinRoom", call[0]);
        assertTrue(call[1], call[1].endsWith("@conference.example.org"));
        final Map<String, String> config = configFields(new JSONObject(call[3]));
        assertEquals("1", config.get("muc#roomconfig_membersonly"));
        assertEquals("0", config.get("muc#roomconfig_publicroom"));
        assertEquals("anyone", config.get("muc#roomconfig_whois"));
        assertEquals("Team", config.get("muc#roomconfig_roomname"));
        assertEquals(
                "0", config.get("{http://prosody.im/protocol/muc}roomconfig_allowmemberinvites"));
        assertFalse(future.isDone());

        result(from, "JoinRoom", null);
        assertTrue(future.isDone());
        final Conversation created = future.get();
        assertEquals(call[1], created.getAddress().asBareJid().toString());
        assertTrue(created.isAcceptNonAnonymous());
    }

    @Test
    public void createPrivateGroupChatInvitesEachInvitee() throws Exception {
        seedMucService();
        final Jid bob = Jid.of("bob@example.org");
        final Jid carol = Jid.of("carol@example.org");
        final int from = rig.glue().calls.size();
        final ListenableFuture<Conversation> future =
                muc().createPrivateGroupChat("Team", List.of(bob, carol));
        rig.drain();
        final String room = joinCallRoom(from);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"JoinRoom\",\"value\":{\"jid\":\""
                        + room
                        + "\",\"info\":{\"features\":[\"muc_membersonly\"]}}}");
        rig.drain();
        assertTrue(future.isDone());
        assertEquals(
                List.of(
                        "setAffiliation " + room + " " + bob + " member",
                        "setAffiliation " + room + " " + carol + " member"),
                invites(from + 1));
        final List<String> calls = rig.glue().calls;
        result(
                calls.indexOf("setAffiliation " + room + " " + bob + " member"),
                "SetAffiliation",
                null);
        result(
                calls.indexOf("setAffiliation " + room + " " + carol + " member"),
                "SetAffiliation",
                null);
        rig.drain();
        assertEquals(
                List.of(
                        "setAffiliation " + room + " " + bob + " member",
                        "setAffiliation " + room + " " + carol + " member",
                        "directInvite " + room + " " + bob + " ",
                        "directInvite " + room + " " + carol + " "),
                invites(from + 1));
    }

    private List<String> invites(final int from) {
        final List<String> invites = new ArrayList<>();
        for (final String call : rig.callsAfter(from)) {
            if (call.startsWith("setAffiliation ") || call.startsWith("directInvite ")) {
                invites.add(call);
            }
        }
        return invites;
    }

    @Test
    public void failedRoomServicesLeavesNoService() throws Exception {
        final int call = rig.glue().calls.indexOf("roomServices");
        result(call, "RoomServices", errorOf(netError("down")));
        rig.drain();
        assertEquals(List.of(), muc().getServices());
        assertFailed(muc().createPrivateGroupChat("Team", List.of()));
    }

    private String joinCallRoom(final int from) {
        final List<String> calls = rig.callsAfter(from);
        assertEquals(calls.toString(), 1, calls.size());
        final String[] call = calls.get(0).split(" ", 4);
        assertEquals("joinRoom", call[0]);
        assertTrue(call[1], call[1].endsWith("@conference.example.org"));
        return call[1];
    }

    private void seedMucService() throws Exception {
        assertEquals(List.of(), muc().getServices());
        final int call = rig.glue().calls.indexOf("roomServices");
        assertTrue(rig.glue().calls.toString(), call >= 0);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + call
                        + "\",\"op\":\"RoomServices\","
                        + "\"value\":[\"conference.example.org\",\"chat.example.org\"]}");
        rig.drain();
        assertEquals(Jid.of("conference.example.org"), muc().getService());
    }

    @Test
    public void joinOkResultAloneLeavesRoomOffline() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().join(conversation);
        rig.drain();
        joinCall(from);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"JoinRoom\",\"value\":{\"jid\":\""
                        + ROOM_TEXT
                        + "\",\"nick\":\"alice\",\"state\":\"joined\",\"subject\":\"\","
                        + "\"occupant\":{\"nick\":\"alice\",\"affiliation\":\"member\","
                        + "\"role\":\"participant\",\"self\":true}}}");
        future.get();
        assertFalse(conversation.getMucOptions().online());
        assertEquals(List.of(), rig.callsAfter(from + 1));
    }

    @Test
    public void joinOkAfterRoomJoinedCallsNothing() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().join(conversation);
        rig.drain();
        joinCall(from);
        joined();
        final int after = rig.glue().calls.size();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"JoinRoom\",\"value\":{\"jid\":\""
                        + ROOM_TEXT
                        + "\",\"nick\":\"alice\",\"state\":\"joined\",\"subject\":\"\","
                        + "\"occupant\":{\"nick\":\"alice\",\"affiliation\":\"member\","
                        + "\"role\":\"moderator\",\"self\":true}}}");
        future.get();
        assertEquals(List.of(), rig.callsAfter(after));
        assertTrue(conversation.getMucOptions().online());
        assertEquals(Role.PARTICIPANT, conversation.getMucOptions().getSelf().getRole());
    }

    private Message waiting() {
        final Message message =
                new Message(conversation, "queued", Message.ENCRYPTION_NONE, Message.STATUS_WAITING);
        message.setCounterpart(ROOM);
        conversation.add(message);
        return message;
    }

    private static boolean hasSend(final List<String> calls) {
        return calls.stream().anyMatch(c -> c.startsWith("sendRoomMessage "));
    }

    @Test
    public void joinOkSendsUnsentMessages() throws Exception {
        final Message message = waiting();
        final int from = rig.glue().calls.size();
        muc().join(conversation);
        rig.drain();
        result(from, "JoinRoom", null);
        assertEquals(Message.STATUS_UNSEND, message.getStatus());
        assertTrue(rig.callsAfter(from).toString(), hasSend(rig.callsAfter(from)));
    }

    @Test
    public void joinErrorKeepsUnsentMessages() throws Exception {
        final Message message = waiting();
        final int from = rig.glue().calls.size();
        muc().join(conversation);
        rig.drain();
        result(from, "JoinRoom", errorOf(netError("bisat: join room: conflict")));
        assertEquals(Message.STATUS_WAITING, message.getStatus());
        assertFalse(rig.callsAfter(from).toString(), hasSend(rig.callsAfter(from)));
    }

    @Test
    public void joinErrorFailsFutureAndSetsError() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().join(conversation);
        rig.drain();
        result(from, "JoinRoom", errorOf(netError("bisat: join room: conflict")));
        assertTrue(future.isDone());
        assertFailed(future);
        assertFalse(muc().isJoinInProgress(conversation));
        assertEquals(MucOptions.Error.UNKNOWN, conversation.getMucOptions().getError());
    }

    @Test
    public void joinErrorConditionSetsItsError() throws Exception {
        final int from = rig.glue().calls.size();
        muc().join(conversation);
        rig.drain();
        result(from, "JoinRoom", stanzaError("registration-required"));
        assertEquals(MucOptions.Error.MEMBERS_ONLY, conversation.getMucOptions().getError());
    }

    private static GlueError stanza(final String condition) {
        return new GlueError("stanza", condition, 0, condition);
    }

    @Test
    public void joinErrorMapsConditions() {
        assertEquals(MucOptions.Error.NICK_IN_USE, RoomHandler.joinError(stanza("conflict")));
        assertEquals(
                MucOptions.Error.PASSWORD_REQUIRED, RoomHandler.joinError(stanza("not-authorized")));
        assertEquals(
                MucOptions.Error.MEMBERS_ONLY,
                RoomHandler.joinError(stanza("registration-required")));
        assertEquals(MucOptions.Error.BANNED, RoomHandler.joinError(stanza("forbidden")));
        assertEquals(
                MucOptions.Error.SERVER_NOT_FOUND,
                RoomHandler.joinError(stanza("remote-server-not-found")));
        assertEquals(MucOptions.Error.UNKNOWN, RoomHandler.joinError(stanza("item-not-found")));
    }

    @Test
    public void joinWithoutConnectionSetsNoError() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().join(conversation);
        rig.drain();
        result(from, "JoinRoom", errorOf(ResultHandler.NOT_CONNECTED));
        assertFailed(future);
        assertEquals(MucOptions.Error.NONE, conversation.getMucOptions().getError());
    }

    private static void assertFailed(final ListenableFuture<?> future) throws Exception {
        assertTrue("future still open", future.isDone());
        try {
            future.get();
            throw new AssertionError("future did not fail");
        } catch (final ExecutionException expected) {
        }
    }

    @Test
    public void leaveSendsLeaveRoom() throws Exception {
        final int from = rig.glue().calls.size();
        muc().leave(conversation);
        rig.drain();
        assertEquals(List.of("leaveRoom " + ROOM_TEXT + " "), rig.callsAfter(from));
    }

    @Test
    public void setSubjectSendsSetRoomSubject() throws Exception {
        final int from = rig.glue().calls.size();
        muc().setSubject(conversation, "New topic");
        rig.drain();
        assertEquals(List.of("setRoomSubject " + ROOM_TEXT + " New topic"), rig.callsAfter(from));
    }

    private void joined() throws InterruptedException {
        rig.emit(
                "roomJoined",
                "{\"room\":\""
                        + ROOM_TEXT
                        + "\",\"nick\":\"alice\",\"codes\":[110],\"rejoin\":false,"
                        + "\"occupant\":{\"nick\":\"alice\",\"affiliation\":\"member\","
                        + "\"role\":\"participant\",\"self\":true}}");
        assertTrue(conversation.getMucOptions().online());
    }

    @Test
    public void renameOnlineEndsWithSetRoomNickResult() throws Exception {
        joined();
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().changeUsername(conversation, "alice2");
        rig.drain();
        assertEquals(List.of("setRoomNick " + ROOM_TEXT + " alice2"), rig.callsAfter(from));
        assertFalse(future.isDone());
        result(from, "SetRoomNick", null);
        assertTrue(future.isDone());
        future.get();
    }

    @Test
    public void renameErrorFailsFuture() throws Exception {
        joined();
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().changeUsername(conversation, "bob");
        rig.drain();
        result(from, "SetRoomNick", errorOf(netError("bisat: set room nick: conflict")));
        assertTrue(future.isDone());
        assertFailed(future);
    }

    @Test
    public void roomJoinedTurnsSingleConversationIntoRoom() throws Exception {
        conversation.setMode(Conversation.MODE_SINGLE);
        rig.service.databaseBackend.updateConversation(conversation);
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().join(conversation);
        rig.drain();
        joinCall(from);
        assertEquals(Conversation.MODE_SINGLE, conversation.getMode());
        joined();
        assertEquals(Conversation.MODE_MULTI, conversation.getMode());
        result(from, "JoinRoom", null);
        future.get();
        assertEquals(
                Conversation.MODE_MULTI,
                rig.service.databaseBackend.findConversation(conversation.getUuid()).getMode());
    }

    @Test
    public void joinErrorKeepsSingleConversation() throws Exception {
        conversation.setMode(Conversation.MODE_SINGLE);
        final int from = rig.glue().calls.size();
        muc().join(conversation);
        rig.drain();
        result(from, "JoinRoom", stanzaError("item-not-found"));
        assertEquals(Conversation.MODE_SINGLE, conversation.getMode());
    }

    @Test
    public void requiredRenameSendsSetRoomNick() throws Exception {
        rig.emit(
                "roomJoined",
                "{\"room\":\""
                        + ROOM_TEXT
                        + "\",\"nick\":\"other\",\"codes\":[110],\"rejoin\":false,"
                        + "\"occupant\":{\"nick\":\"other\",\"affiliation\":\"member\","
                        + "\"role\":\"participant\",\"self\":true}}");
        assertEquals("other", conversation.getMucOptions().getActualNick());
        final int from = rig.glue().calls.size();
        muc().checkMucRequiresRename(conversation);
        rig.drain();
        assertEquals(List.of("setRoomNick " + ROOM_TEXT + " alice"), rig.callsAfter(from));
    }

    @Test
    public void sameNickNeedsNoRename() throws Exception {
        joined();
        final int from = rig.glue().calls.size();
        muc().checkMucRequiresRename(conversation);
        rig.drain();
        assertEquals(List.of(), rig.callsAfter(from));
    }

    private Message sendToRoom(final Message message) throws Exception {
        rig.service.sendMessage(message);
        rig.drain();
        return message;
    }

    private Message row(final String uuid) {
        for (final Message m : rig.service.databaseBackend.getMessages(conversation, 50)) {
            if (m.getUuid().equals(uuid)) {
                return m;
            }
        }
        throw new AssertionError("no row " + uuid);
    }

    @Test
    public void roomSendGoesToSendRoomMessageThenAckedMovesStatus() throws Exception {
        joined();
        final int from = rig.glue().calls.size();
        final Message message =
                sendToRoom(new Message(conversation, "hello", Message.ENCRYPTION_NONE));
        final String id = message.getUuid();
        assertEquals(
                List.of("sendRoomMessage " + ROOM_TEXT + " hello {\"id\":\"" + id + "\"}"),
                rig.callsAfter(from));
        assertEquals(Message.STATUS_UNSEND, row(id).getStatus());
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"SendRoomMessage\",\"value\":\""
                        + id
                        + "\"}");
        assertEquals(id, row(id).getRemoteMsgId());
        assertEquals(Message.STATUS_UNSEND, row(id).getStatus());
        rig.emit("acked", "{\"id\":\"" + id + "\"}");
        assertEquals(Message.STATUS_SEND, row(id).getStatus());
    }

    @Test
    public void privateRoomMessageGoesToSendMessage() throws Exception {
        joined();
        final int from = rig.glue().calls.size();
        final Message message = new Message(conversation, "psst", Message.ENCRYPTION_NONE);
        message.setCounterpart(Jid.of(ROOM_TEXT + "/bob"));
        message.setType(Message.TYPE_PRIVATE);
        sendToRoom(message);
        assertEquals(
                List.of(
                        "sendMessage "
                                + ROOM_TEXT
                                + "/bob psst {\"id\":\""
                                + message.getUuid()
                                + "\"}"),
                rig.callsAfter(from));
    }

    @Test
    public void omemoRoomMessageGoesToSendRoomEncrypted() throws Exception {
        joined();
        final int from = rig.glue().calls.size();
        final Message message =
                sendToRoom(new Message(conversation, "secret", Message.ENCRYPTION_AXOLOTL));
        final String id = message.getUuid();
        assertEquals(
                List.of("sendRoomEncrypted " + ROOM_TEXT + " secret {\"id\":\"" + id + "\"}"),
                rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"SendRoomEncrypted\",\"value\":\""
                        + id
                        + "\"}");
        assertEquals(id, row(id).getRemoteMsgId());
        assertEquals(Message.STATUS_UNSEND, row(id).getStatus());
    }

    @Test
    public void omemoRoomMessageErrorFailsTheRow() throws Exception {
        joined();
        final int from = rig.glue().calls.size();
        final Message message =
                sendToRoom(new Message(conversation, "secret", Message.ENCRYPTION_AXOLOTL));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"SendRoomEncrypted\",\"error\":{\"code\":\"noDevice\","
                        + "\"text\":\"no device: bob@example.org\"}}");
        assertEquals(Message.STATUS_SEND_FAILED, row(message.getUuid()).getStatus());
    }

    @Test
    public void renameOfflineJoinsWithNewNick() throws Exception {
        final int from = rig.glue().calls.size();
        muc().changeUsername(conversation, "alice2");
        rig.drain();
        assertEquals("alice2", joinCall(from)[2]);
    }

    @Test
    public void pushConfigurationSendsSetRoomConfigWithChangedFields() throws Exception {
        final int from = rig.glue().calls.size();
        final Map<String, Object> input = new HashMap<>();
        input.put("muc#roomconfig_roomname", "New name");
        input.put("muc#roomconfig_membersonly", true);
        final ListenableFuture<Void> future = muc().pushConfiguration(conversation, input);
        rig.drain();
        final List<String> calls = rig.callsAfter(from);
        assertEquals(calls.toString(), 1, calls.size());
        final String[] parts = calls.get(0).split(" ", 3);
        assertEquals("setRoomConfig", parts[0]);
        assertEquals(ROOM_TEXT, parts[1]);
        final Map<String, String> config = configFields(new JSONObject("{\"config\":" + parts[2] + "}"));
        assertEquals("New name", config.get("muc#roomconfig_roomname"));
        assertEquals("1", config.get("muc#roomconfig_membersonly"));
        assertFalse(future.isDone());
        result(from, "SetRoomConfig", null);
        assertTrue(future.isDone());
        future.get();
    }

    @Test
    public void pushConfigurationErrorFailsFuture() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future =
                muc().pushConfiguration(conversation, Map.of("muc#roomconfig_roomname", "x"));
        rig.drain();
        result(from, "SetRoomConfig", errorOf(netError("bisat: set room config: forbidden")));
        assertTrue(future.isDone());
        assertFailed(future);
    }

    @Test
    public void pushConfigurationSendsAllValuesOfAList() throws Exception {
        final int from = rig.glue().calls.size();
        muc().pushConfiguration(
                conversation,
                Map.of(
                        "muc#roomconfig_roomadmins",
                        List.of("bob@example.org", "carol@example.org")));
        rig.drain();
        final List<String> calls = rig.callsAfter(from);
        assertEquals(calls.toString(), 1, calls.size());
        final String[] parts = calls.get(0).split(" ", 3);
        final JSONArray fields = new JSONObject(parts[2]).getJSONArray("fields");
        assertEquals(1, fields.length());
        assertEquals("muc#roomconfig_roomadmins", fields.getJSONObject(0).getString("var"));
        assertEquals(
                "[\"bob@example.org\",\"carol@example.org\"]",
                fields.getJSONObject(0).getJSONArray("values").toString());
    }

    @Test
    public void pushConfigurationKeepsAVarTheCallerSetOverTheExtras() throws Exception {
        final int from = rig.glue().calls.size();
        muc().pushConfiguration(
                conversation,
                Map.of("muc#roomconfig_allowpm", "anyone", "allow_private_messages", "0"));
        rig.drain();
        final List<String> calls = rig.callsAfter(from);
        assertEquals(calls.toString(), 1, calls.size());
        final JSONArray fields =
                new JSONObject(calls.get(0).split(" ", 3)[2]).getJSONArray("fields");
        String allow = null;
        for (int i = 0; i < fields.length(); i++) {
            final JSONObject field = fields.getJSONObject(i);
            if ("allow_private_messages".equals(field.getString("var"))) {
                allow = field.getJSONArray("values").getString(0);
            }
        }
        assertEquals("0", allow);
    }

    @Test
    public void fetchConfigurationParsesTheForm() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<RoomForm> future = muc().fetchConfiguration(conversation);
        rig.drain();
        assertEquals(List.of("roomConfig " + ROOM_TEXT), rig.callsAfter(from));
        assertFalse(future.isDone());
        resultWithValue(
                from,
                "RoomConfig",
                "{\"fields\":[{\"var\":\"muc#roomconfig_roomname\",\"type\":\"text-single\","
                        + "\"values\":[\"Coven\"]}]}");
        assertTrue(future.isDone());
        final RoomForm.Field field = future.get().fields().get(0);
        assertEquals("muc#roomconfig_roomname", field.var());
        assertEquals(List.of("Coven"), field.values());
    }

    @Test
    public void fetchConfigurationErrorFailsFuture() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<RoomForm> future = muc().fetchConfiguration(conversation);
        rig.drain();
        result(from, "RoomConfig", stanzaError("forbidden"));
        assertFailed(future);
    }

    @Test
    public void destroySendsDestroyRoom() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().destroy(ROOM);
        rig.drain();
        assertEquals(List.of("destroyRoom " + ROOM_TEXT), rig.callsAfter(from));
        assertFalse(future.isDone());
        result(from, "DestroyRoom", null);
        assertTrue(future.isDone());
        future.get();
    }

    @Test
    public void destroyErrorFailsFuture() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().destroy(ROOM);
        rig.drain();
        result(from, "DestroyRoom", errorOf(netError("bisat: destroy room: forbidden")));
        assertTrue(future.isDone());
        assertFailed(future);
    }

    private void seedMember(final Jid user, final Affiliation affiliation) {
        final var mucOptions = conversation.getMucOptions();
        final var member =
                new MucOptions.User(
                        mucOptions, null, user, null, Role.NONE, affiliation, Set.of());
        mucOptions.updateUser(member, null);
    }

    @Test
    public void banSendsSetAffiliationOutcast() throws Exception {
        final Jid bob = Jid.of("bob@example.org");
        seedMember(bob, Affiliation.MEMBER);
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future =
                muc().setAffiliation(conversation, Affiliation.OUTCAST, bob, "");
        rig.drain();
        assertEquals(
                List.of("setAffiliation " + ROOM_TEXT + " " + bob + " outcast"),
                rig.callsAfter(from));
        assertFalse(future.isDone());
        result(from, "SetAffiliation", null);
        assertTrue(future.isDone());
        future.get();
        final var user =
                conversation.getMucOptions().getUser(MucOptions.IdentifiableUser.realAddress(bob));
        assertEquals(Affiliation.OUTCAST, user.getAffiliation());
    }

    @Test
    public void banErrorFailsFutureAndKeepsAffiliation() throws Exception {
        final Jid bob = Jid.of("bob@example.org");
        seedMember(bob, Affiliation.MEMBER);
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future =
                muc().setAffiliation(conversation, Affiliation.OUTCAST, bob, "");
        rig.drain();
        result(from, "SetAffiliation", errorOf(netError("bisat: set affiliation: forbidden")));
        assertTrue(future.isDone());
        assertFailed(future);
        final var user =
                conversation.getMucOptions().getUser(MucOptions.IdentifiableUser.realAddress(bob));
        assertEquals(Affiliation.MEMBER, user.getAffiliation());
    }

    @Test
    public void inviteOfMemberInMembersOnlyRoomSendsOnlyADirectInviteToTheBareJid()
            throws Exception {
        seedMembersOnlyRoom();
        seedMember(Jid.of("bob@example.org"), Affiliation.MEMBER);
        conversation.getMucOptions().setPassword("pw");
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future =
                muc().invite(conversation, Jid.of("bob@example.org/phone"));
        rig.drain();
        assertEquals(
                List.of("directInvite " + ROOM_TEXT + " bob@example.org pw"),
                rig.callsAfter(from));
        result(from, "DirectInvite", null);
        assertTrue(future.isDone());
        future.get();
    }

    @Test
    public void directInviteSendsTheRoomPasswordToTheFullJid() throws Exception {
        conversation.getMucOptions().setPassword("pw");
        final int from = rig.glue().calls.size();
        muc().directInvite(conversation, Jid.of("alice@example.org/tablet"));
        rig.drain();
        assertEquals(
                List.of("directInvite " + ROOM_TEXT + " alice@example.org/tablet pw"),
                rig.callsAfter(from));
    }

    @Test
    public void inviteOfOutcastInOpenRoomSendsOnlyADirectInvite() throws Exception {
        final Jid bob = Jid.of("bob@example.org");
        seedMember(bob, Affiliation.OUTCAST);
        conversation.getMucOptions().setPassword("pw");
        final int from = rig.glue().calls.size();
        muc().invite(conversation, bob);
        rig.drain();
        assertEquals(
                List.of("directInvite " + ROOM_TEXT + " " + bob + " pw"), rig.callsAfter(from));
    }

    @Test
    public void inviteOfUnknownInMembersOnlyRoomWaitsForMemberThenDirectInvites()
            throws Exception {
        seedMembersOnlyRoom();
        conversation.getMucOptions().setPassword("pw");
        final Jid bob = Jid.of("bob@example.org");
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().invite(conversation, bob);
        rig.drain();
        assertEquals(
                List.of("setAffiliation " + ROOM_TEXT + " " + bob + " member"),
                rig.callsAfter(from));
        result(from, "SetAffiliation", null);
        rig.drain();
        assertEquals(
                List.of(
                        "setAffiliation " + ROOM_TEXT + " " + bob + " member",
                        "directInvite " + ROOM_TEXT + " " + bob + " pw"),
                rig.callsAfter(from));
        assertFalse(future.isDone());
        result(from + 1, "DirectInvite", null);
        assertTrue(future.isDone());
        future.get();
    }

    @Test
    public void inviteInMembersOnlyRoomFailsAndSendsNoInviteOnSetAffiliationError()
            throws Exception {
        seedMembersOnlyRoom();
        final Jid bob = Jid.of("bob@example.org");
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().invite(conversation, bob);
        rig.drain();
        result(from, "SetAffiliation", errorOf(netError("bisat: set affiliation: forbidden")));
        rig.drain();
        assertFailed(future);
        assertEquals(
                List.of("setAffiliation " + ROOM_TEXT + " " + bob + " member"),
                rig.callsAfter(from));
    }

    @Test
    public void kickSendsSetRoleNone() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().setRole(ROOM, Role.NONE, "bob", "");
        rig.drain();
        assertEquals(List.of("setRole " + ROOM_TEXT + " bob none"), rig.callsAfter(from));
        assertFalse(future.isDone());
        result(from, "SetRole", null);
        assertTrue(future.isDone());
        future.get();
    }

    private void resultWithValue(final int index, final String op, final String value)
            throws Exception {
        final var event = new JSONObject();
        event.put("id", "req-" + index);
        event.put("op", op);
        event.put("value", value);
        rig.emit("result", event.toString());
    }

    private static String occupantJson(final String jid, final String affiliation) {
        return "{\"nick\":\"\",\"jid\":\""
                + jid
                + "\",\"affiliation\":\""
                + affiliation
                + "\",\"role\":\"\",\"show\":\"\",\"status\":\"\",\"self\":false,"
                + "\"occupantId\":\"\"}";
    }

    @SuppressWarnings("unchecked")
    private void seedMembersOnlyRoom() throws Exception {
        final InfoQuery info = new InfoQuery();
        info.addExtensions(Feature.of(List.of("muc_membersonly")));
        final DiscoManager disco = rig.connection.getManager(DiscoManager.class);
        final Field entities = DiscoManager.class.getDeclaredField("entityInformation");
        entities.setAccessible(true);
        ((Map<Jid, InfoQuery>) entities.get(disco)).put(ROOM, info);
    }

    @Test
    public void fetchMembersRecordsThreeCallsAndSetsAffiliations() throws Exception {
        seedMembersOnlyRoom();
        final Jid bob = Jid.of("bob@example.org");
        final Jid carol = Jid.of("carol@example.org");
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().fetchMembers(conversation);
        rig.drain();
        assertEquals(
                List.of(
                        "members " + ROOM_TEXT + " owner",
                        "members " + ROOM_TEXT + " admin",
                        "members " + ROOM_TEXT + " member"),
                rig.callsAfter(from));
        resultWithValue(from, "Members", "[" + occupantJson(bob.toString(), "owner") + "]");
        resultWithValue(from + 1, "Members", "[]");
        resultWithValue(from + 2, "Members", "[" + occupantJson(carol.toString(), "member") + "]");
        rig.drain();
        assertTrue(future.isDone());
        future.get();
        final var mucOptions = conversation.getMucOptions();
        assertEquals(
                Affiliation.OWNER,
                mucOptions
                        .getUser(MucOptions.IdentifiableUser.realAddress(bob))
                        .getAffiliation());
        assertEquals(
                Affiliation.MEMBER,
                mucOptions
                        .getUser(MucOptions.IdentifiableUser.realAddress(carol))
                        .getAffiliation());
    }

    @Test
    public void fetchMembersSkipsAnEmptyJid() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().fetchMembers(conversation);
        rig.drain();
        resultWithValue(from, "Members", "[" + occupantJson("", "owner") + "]");
        resultWithValue(from + 1, "Members", "[]");
        resultWithValue(from + 2, "Members", "[]");
        rig.drain();
        assertTrue(future.isDone());
        future.get();
        assertTrue(conversation.getMucOptions().getMembers().isEmpty());
    }

    @Test
    public void fetchMembersErrorOnOneCallFailsFuture() throws Exception {
        final int from = rig.glue().calls.size();
        final ListenableFuture<Void> future = muc().fetchMembers(conversation);
        rig.drain();
        resultWithValue(from, "Members", "[]");
        result(from + 1, "Members", errorOf(netError("bisat: members: forbidden")));
        resultWithValue(from + 2, "Members", "[]");
        rig.drain();
        assertTrue(future.isDone());
        assertFailed(future);
        assertTrue(conversation.getMucOptions().getMembers().isEmpty());
    }
}
