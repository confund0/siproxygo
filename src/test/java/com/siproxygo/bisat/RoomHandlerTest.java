package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.preference.PreferenceManager;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.services.CountingNotificationService;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.android.model.ImmutableBookmark;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Role;
import java.util.List;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RoomHandlerTest {

    private static final Jid ROOM = Jid.of("room@conference.example.org");
    private static final String SELF =
            "\"occupant\":{\"nick\":\"alice\",\"jid\":\"alice@example.org/SiproxyGo.abcd\","
                    + "\"affiliation\":\"member\",\"role\":\"participant\",\"show\":\"\","
                    + "\"status\":\"\",\"self\":true,\"occupantId\":\"oid-a\"}";
    private static final String JOINED =
            "{\"room\":\"room@conference.example.org\",\"nick\":\"alice\",\"codes\":[110],"
                    + "\"rejoin\":false,"
                    + SELF
                    + "}";
    private static final String FEATURES =
            "\"info\":{\"features\":[\"muc_membersonly\",\"muc_nonanonymous\",\"urn:xmpp:mam:2\","
                    + "\"urn:xmpp:occupant-id:0\"]}";

    private Rig rig;
    private Conversation conversation;
    private final int[] uiFired = new int[1];

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        conversation = rig.service.findOrCreateConversation(rig.account, ROOM, true, false);
        final XmppConnectionService.OnConversationUpdate listener = () -> uiFired[0]++;
        rig.service.setOnConversationListChangedListener(listener);
    }

    private MucOptions muc() {
        return conversation.getMucOptions();
    }

    private void joined() throws InterruptedException {
        rig.emit("roomJoined", JOINED);
        assertTrue(muc().online());
        uiFired[0] = 0;
    }

    private void joinedWith(final boolean rejoin, final String features) throws Exception {
        final int from = rig.glue().calls.size();
        rig.emit(
                "roomJoined",
                JOINED.replace(
                        "\"rejoin\":false",
                        "\"rejoin\":" + rejoin + (features.isEmpty() ? "" : "," + features)));
        assertEquals(List.of("occupants room@conference.example.org"), rig.callsAfter(from));
    }

    private void assertFeatures(final boolean on) {
        assertEquals(on, muc().membersOnly());
        assertEquals(on, muc().nonanonymous());
        assertEquals(on, muc().mamSupport());
        assertEquals(on, muc().occupantId());
    }

    @Test
    public void roomJoinedFeaturesFillDiscoCache() throws Exception {
        joinedWith(false, FEATURES);
        assertFeatures(true);
        assertTrue(uiFired[0] > 0);
    }

    @Test
    public void rejoinWithoutFeaturesKeepsThem() throws Exception {
        joinedWith(false, FEATURES);
        joinedWith(true, "");
        assertFeatures(true);
    }

    @Test
    public void roomJoinedWithoutFeaturesLeavesThemFalse() throws Exception {
        joinedWith(false, "");
        assertFeatures(false);
    }

    private static String prosodyInfo(final String name, final String changeSubject) {
        return "\"info\":{\"identities\":[{\"category\":\"conference\",\"type\":\"text\","
                + "\"name\":\"Coven identity\"}],\"features\":[\"http://jabber.org/protocol/muc\"],"
                + "\"forms\":[{\"type\":\"http://jabber.org/protocol/muc#roominfo\",\"fields\":{"
                + "\"muc#roomconfig_roomname\":[\""
                + name
                + "\"],\"muc#roomconfig_changesubject\":[\""
                + changeSubject
                + "\"],\"muc#roomconfig_allowinvites\":[\"1\"],"
                + "\"muc#roominfo_description\":[\"The place\"],\"muc#roominfo_lang\":[\"en\"],"
                + "\"muc#roominfo_occupants\":[\"2\"],\"muc#roominfo_avatarhash\":[]}}]}";
    }

    @Test
    public void roomJoinedInfoGivesNameAndChangeSubjectProsody() throws Exception {
        joinedWith(false, prosodyInfo("Coven", "1"));
        assertEquals("Coven", muc().getName());
        assertEquals("Coven", muc().getRoomConfigName());
        assertTrue(muc().participantsCanChangeSubject());
        assertTrue(muc().allowInvites());
    }

    @Test
    public void roomJoinedInfoGivesNameAndChangeSubjectEjabberd() throws Exception {
        joinedWith(
                false,
                "\"info\":{\"identities\":[{\"category\":\"conference\",\"type\":\"text\","
                        + "\"name\":\"Coven\"}],\"features\":[\"muc_open\"],\"forms\":[{\"type\":"
                        + "\"http://jabber.org/protocol/muc#roominfo\",\"fields\":{"
                        + "\"muc#roomconfig_changesubject\":[\"1\"],"
                        + "\"muc#roomconfig_roomname\":[\"Coven\"],"
                        + "\"muc#roomconfig_allowinvites\":[\"0\"],"
                        + "\"muc#roomconfig_allowpm\":[\"moderators\"],"
                        + "\"muc#roomconfig_allow_query_users\":[\"1\"],"
                        + "\"muc#roominfo_description\":[\"\"],\"muc#roominfo_lang\":[\"en\"],"
                        + "\"muc#roominfo_occupants\":[\"1\"]}}]}");
        assertEquals("Coven", muc().getName());
        assertTrue(muc().participantsCanChangeSubject());
        assertFalse(muc().allowInvites());
        assertFalse(muc().allowPmRaw());
    }

    @Test
    public void roomNameFallsBackToIdentityName() throws Exception {
        joinedWith(
                false,
                "\"info\":{\"identities\":[{\"category\":\"conference\",\"type\":\"text\","
                        + "\"name\":\"Coven\",\"lang\":\"en\"}],\"features\":[\"muc_open\"]}");
        assertEquals("Coven", muc().getName());
        assertNull(muc().getRoomConfigName());
        assertFalse(muc().participantsCanChangeSubject());
    }

    @Test
    public void roomInfoChangedUpdatesNameAndChangeSubject() throws Exception {
        joinedWith(false, prosodyInfo("Coven", "0"));
        assertFalse(muc().participantsCanChangeSubject());
        uiFired[0] = 0;
        rig.emit(
                "roomInfoChanged",
                "{\"room\":\"room@conference.example.org\"," + prosodyInfo("Witches", "1") + "}");
        assertEquals("Witches", muc().getName());
        assertTrue(muc().participantsCanChangeSubject());
        assertTrue(uiFired[0] > 0);
    }

    @Test
    public void roomInfoChangedWithoutInfoKeepsCache() throws Exception {
        joinedWith(false, prosodyInfo("Coven", "1"));
        rig.emit("roomInfoChanged", "{\"room\":\"room@conference.example.org\"}");
        assertEquals("Coven", muc().getName());
        assertTrue(muc().participantsCanChangeSubject());
    }

    @Test
    public void roomConfigChangedCountsAndFiresUi() throws Exception {
        joined();
        final int version = muc().getConfigVersion();
        rig.emit("roomConfigChanged", "{\"room\":\"room@conference.example.org\",\"codes\":[104]}");
        assertEquals(version + 1, muc().getConfigVersion());
        assertTrue(uiFired[0] > 0);
    }

    private List<String> renamedWithBookmark(final String name) throws Exception {
        joinedWith(false, prosodyInfo("Coven", "1"));
        rig.connection
                .getManager(BookmarkManager.class)
                .putBookmark(
                        ImmutableBookmark.builder()
                                .account(rig.account)
                                .address(ROOM)
                                .name(name)
                                .nick("al")
                                .isAutoJoin(true)
                                .build());
        final int from = rig.glue().calls.size();
        rig.emit(
                "roomInfoChanged",
                "{\"room\":\"room@conference.example.org\"," + prosodyInfo("Witches", "1") + "}");
        rig.drain();
        return rig.callsAfter(from);
    }

    @Test
    public void roomRenameRenamesBookmarkWithRoomName() throws Exception {
        final List<String> calls = renamedWithBookmark("Coven");
        assertEquals(1, calls.size());
        assertTrue(calls.get(0), calls.get(0).startsWith("setBookmark "));
        final var json = new JSONObject(calls.get(0).substring("setBookmark ".length()));
        assertEquals(ROOM.toString(), json.getString("room"));
        assertEquals("Witches", json.getString("name"));
        assertEquals("al", json.getString("nick"));
        assertTrue(json.getBoolean("autojoin"));
        assertEquals(
                "Witches",
                rig.connection.getManager(BookmarkManager.class).getBookmark(ROOM).getName());
    }

    @Test
    public void roomRenameKeepsBookmarkWithOwnName() throws Exception {
        assertEquals(List.of(), renamedWithBookmark("Our room"));
        assertEquals(
                "Our room",
                rig.connection.getManager(BookmarkManager.class).getBookmark(ROOM).getName());
    }

    @Test
    public void participantInModeratedRoomIsParticipating() throws Exception {
        joinedWith(false, "\"info\":{\"features\":[\"muc_moderated\"]}");
        assertTrue(muc().moderated());
        assertTrue(muc().participating());
    }

    @Test
    public void visitorInModeratedRoomIsNotParticipating() throws Exception {
        rig.emit(
                "roomJoined",
                JOINED.replace("\"participant\"", "\"visitor\"")
                        .replace("\"rejoin\":false", "\"rejoin\":false,\"info\":{\"features\":[\"muc_moderated\"]}"));
        assertTrue(muc().online());
        assertEquals(Role.VISITOR, muc().getSelf().getRole());
        assertFalse(muc().participating());
    }

    @Test
    public void roomJoinedWithoutOccupantStaysOffline() throws Exception {
        rig.emit(
                "roomJoined",
                "{\"room\":\"room@conference.example.org\",\"nick\":\"alice\",\"rejoin\":false}");
        assertFalse(muc().online());
        assertTrue(Rig.log().contains("event=glue_event_bad kind=roomJoined"));
    }

    private static String occupant(
            final String nick,
            final String jid,
            final String role,
            final String affiliation,
            final boolean self,
            final boolean available) {
        return "{\"room\":\"room@conference.example.org\",\"occupant\":{\"nick\":\""
                + nick
                + "\",\"jid\":\""
                + jid
                + "\",\"affiliation\":\""
                + affiliation
                + "\",\"role\":\""
                + role
                + "\",\"show\":\"\",\"status\":\"\",\"self\":"
                + self
                + "},\"available\":"
                + available
                + ",\"newNick\":\"\",\"codes\":[]}";
    }

    @Test
    public void roomJoinedSetsSelfOnline() throws Exception {
        rig.emit("roomJoined", JOINED);
        final var self = muc().getSelf();
        assertTrue(muc().online());
        assertEquals(Jid.of("room@conference.example.org/alice"), self.getFullJid());
        assertEquals(Jid.of("alice@example.org"), self.getRealJid());
        assertEquals("oid-a", self.getOccupantId());
        assertEquals(Role.PARTICIPANT, self.getRole());
        assertEquals(Affiliation.MEMBER, self.getAffiliation());
        assertEquals(Role.PARTICIPANT, conversation.getMucRoleOrNone());
        assertEquals(Affiliation.MEMBER, conversation.getMucAffiliationOrNone());
        assertEquals(Jid.of("room@conference.example.org/alice"), conversation.getAddress());
        assertTrue(uiFired[0] > 0);
    }

    private static String occupantRow(
            final String nick,
            final String jid,
            final String role,
            final String affiliation,
            final boolean self) {
        return "{\"nick\":\""
                + nick
                + "\",\"jid\":\""
                + jid
                + "\",\"affiliation\":\""
                + affiliation
                + "\",\"role\":\""
                + role
                + "\",\"show\":\"\",\"status\":\"\",\"self\":"
                + self
                + ",\"occupantId\":\"\"}";
    }

    @Test
    public void occupantsAfterRoomJoinedFillUsers() throws Exception {
        final int from = rig.glue().calls.size();
        rig.emit("roomJoined", JOINED);
        assertEquals(List.of("occupants room@conference.example.org"), rig.callsAfter(from));
        uiFired[0] = 0;
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"Occupants\",\"value\":["
                        + occupantRow("alice", "alice@example.org", "participant", "member", true)
                        + ","
                        + occupantRow("bob", "bob@example.org", "moderator", "owner", false)
                        + ","
                        + occupantRow("carol", "", "visitor", "none", false)
                        + "]}");
        final var bob = muc().getUser(Jid.of("room@conference.example.org/bob"));
        assertEquals(Jid.of("bob@example.org"), bob.getRealJid());
        assertEquals(Role.MODERATOR, bob.getRole());
        assertEquals(Affiliation.OWNER, bob.getAffiliation());
        final var carol = muc().getUser(Jid.of("room@conference.example.org/carol"));
        assertNull(carol.getRealJid());
        assertEquals(Role.VISITOR, carol.getRole());
        assertEquals(Affiliation.NONE, carol.getAffiliation());
        assertEquals(2, muc().getUserCount());
        assertTrue(uiFired[0] > 0);
    }

    @Test
    public void occupantsErrorChangesNothing() throws Exception {
        final int from = rig.glue().calls.size();
        rig.emit("roomJoined", JOINED);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"Occupants\",\"error\":{\"code\":\"notJoined\",\"text\":\"not joined\"}}");
        assertEquals(0, muc().getUserCount());
        assertTrue(muc().online());
    }

    @Test
    public void unknownRoomCreatesNoConversation() throws Exception {
        final Jid other = Jid.of("other@conference.example.org");
        rig.emit("roomJoined", JOINED.replace("room@", "other@"));
        rig.emit("roomSubject", "{\"room\":\"other@conference.example.org\",\"subject\":\"x\"}");
        assertNull(rig.service.find(rig.account, other));
        assertTrue(Rig.log().contains("event=glue_room_unknown"));
    }

    private static String left(final String cause, final String fields) {
        return "{\"room\":\"room@conference.example.org\",\"cause\":\""
                + cause
                + "\""
                + (fields.isEmpty() ? "" : "," + fields)
                + "}";
    }

    private void assertLeft(final String cause, final String fields, final MucOptions.Error error)
            throws Exception {
        joined();
        rig.emit("roomLeft", left(cause, fields));
        assertFalse(muc().online());
        assertEquals(error, muc().getError());
        assertTrue(uiFired[0] > 0);
    }

    @Test
    public void roomLeftRequestedHasNoError() throws Exception {
        assertLeft("requested", "\"codes\":[110]", MucOptions.Error.NONE);
    }

    @Test
    public void roomLeftDestroyed() throws Exception {
        assertLeft(
                "destroyed",
                "\"codes\":[110],\"alternate\":\"new@conference.example.org\"",
                MucOptions.Error.DESTROYED);
    }

    @Test
    public void roomLeftKicked() throws Exception {
        assertLeft(
                "kicked",
                "\"codes\":[307,110],\"actor\":\"mod\",\"reason\":\"spam\"",
                MucOptions.Error.KICKED);
        assertEquals("mod", muc().getLeftActor());
        assertEquals("spam", muc().getLeftReason());
    }

    @Test
    public void roomLeftBanned() throws Exception {
        assertLeft("banned", "\"codes\":[301,110]", MucOptions.Error.BANNED);
        assertEquals("", muc().getLeftActor());
        assertEquals("", muc().getLeftReason());
    }

    @Test
    public void roomLeftMembersOnly() throws Exception {
        assertLeft("membersOnly", "\"codes\":[322,110]", MucOptions.Error.MEMBERS_ONLY);
    }

    @Test
    public void roomLeftAffiliationChange() throws Exception {
        assertLeft("affiliation", "\"codes\":[321,110]", MucOptions.Error.MEMBERS_ONLY);
    }

    @Test
    public void roomLeftShutdown() throws Exception {
        assertLeft("shutdown", "\"codes\":[332]", MucOptions.Error.SHUTDOWN);
    }

    @Test
    public void roomLeftRemovedIsUnknown() throws Exception {
        assertLeft("removed", "\"codes\":[110]", MucOptions.Error.UNKNOWN);
    }

    @Test
    public void roomLeftCauseWinsOverCodes() throws Exception {
        assertLeft("requested", "\"codes\":[307,110]", MucOptions.Error.NONE);
    }

    @Test
    public void roomLeftRejoinFailedNickInUse() throws Exception {
        joined();
        rig.emit(
                "roomLeft",
                "{\"room\":\"room@conference.example.org\",\"cause\":\"joinFailed\","
                        + "\"error\":{\"code\":\"stanza\",\"condition\":\"conflict\",\"text\":\"conflict\"}}");
        assertEquals(MucOptions.Error.NICK_IN_USE, muc().getError());
    }

    @Test
    public void roomLeftRejoinFailedOther() throws Exception {
        joined();
        rig.emit(
                "roomLeft",
                "{\"room\":\"room@conference.example.org\",\"cause\":\"joinFailed\","
                        + "\"error\":{\"code\":\"stanza\",\"condition\":\"item-not-found\",\"text\":\"x\"}}");
        assertEquals(MucOptions.Error.UNKNOWN, muc().getError());
    }

    @Test
    public void occupantComesAndGoes() throws Exception {
        joined();
        final Jid bob = Jid.of("room@conference.example.org/bob");
        rig.emit("occupant", occupant("bob", "bob@example.org/pc", "moderator", "admin", false, true));
        final var user = muc().getUser(bob);
        assertEquals(Role.MODERATOR, user.getRole());
        assertEquals(Affiliation.ADMIN, user.getAffiliation());
        assertEquals(Jid.of("bob@example.org"), user.getRealJid());
        assertNull(user.getOccupantId());
        assertTrue(uiFired[0] > 0);

        rig.emit("occupant", occupant("bob", "", "none", "none", false, false));
        assertNull(muc().getUser(bob));
    }

    @Test
    public void selfOccupantUpdatesOurRole() throws Exception {
        joined();
        rig.emit(
                "occupant",
                occupant("alice", "alice@example.org/SiproxyGo.abcd", "moderator", "owner", true, true));
        assertEquals(Role.MODERATOR, muc().getSelf().getRole());
        assertEquals(Affiliation.OWNER, conversation.getMucAffiliationOrNone());
        assertTrue(muc().online());
    }

    @Test
    public void ourNickChange() throws Exception {
        joined();
        final var before = muc().getSelf();
        rig.emit(
                "occupant",
                "{\"room\":\"room@conference.example.org\",\"occupant\":{\"nick\":\"alice\","
                        + "\"jid\":\"alice@example.org/SiproxyGo.abcd\",\"affiliation\":\"member\","
                        + "\"role\":\"participant\",\"show\":\"\",\"status\":\"\",\"self\":true},"
                        + "\"available\":false,\"newNick\":\"alice2\",\"codes\":[303,110]}");
        assertSame(before, muc().getSelf());
        assertTrue(muc().online());

        rig.emit(
                "occupant",
                occupant(
                        "alice2", "alice@example.org/SiproxyGo.abcd", "participant", "member", true, true));
        final Jid renamed = Jid.of("room@conference.example.org/alice2");
        assertEquals(renamed, muc().getSelf().getFullJid());
        assertEquals(renamed, conversation.getAddress());
        assertTrue(muc().online());
    }

    @Test
    public void occupantWithoutJid() throws Exception {
        joined();
        rig.emit(
                "occupant",
                "{\"room\":\"room@conference.example.org\",\"occupant\":{\"nick\":\"carol\","
                        + "\"affiliation\":\"none\",\"role\":\"participant\",\"show\":\"\","
                        + "\"status\":\"\",\"self\":false},\"available\":true}");
        final var user = muc().getUser(Jid.of("room@conference.example.org/carol"));
        assertNull(user.getRealJid());
        assertEquals(Role.PARTICIPANT, user.getRole());
    }

    @Test
    public void roomSubjectSetsSubject() throws Exception {
        joined();
        rig.emit(
                "roomSubject",
                "{\"room\":\"room@conference.example.org\",\"subject\":\"Topic\","
                        + "\"from\":\"room@conference.example.org/bob\",\"delay\":0}");
        assertEquals("Topic", muc().getSubject());
        assertTrue(uiFired[0] > 0);
        Rig.waitFor(
                () -> {
                    final var saved =
                            rig.service.databaseBackend.findConversation(rig.account, ROOM);
                    return saved != null && "Topic".equals(saved.getMucSubject());
                });
    }

    private static String roomMessage(
            final String nick,
            final String id,
            final String stanzaId,
            final String body,
            final boolean sent) {
        return "{\"id\":\""
                + id
                + "\",\"from\":\"room@conference.example.org/"
                + nick
                + "\",\"to\":\"alice@example.org/SiproxyGo.abcd\",\"type\":\"groupchat\","
                + "\"body\":\""
                + body
                + "\",\"stanzaId\":\""
                + stanzaId
                + "\",\"sent\":"
                + sent
                + ",\"delay\":0,\"device\":0,\"markable\":true,\"occupantId\":\"occ-"
                + nick
                + "\",\"refId\":\""
                + id
                + "\",\"source\":\"live\",\"roomSource\":\"groupchat\"}";
    }

    private List<Message> rows() {
        return rig.service.databaseBackend.getMessages(conversation, 50);
    }

    private Message sentRow(final String body) {
        final Message message =
                new Message(conversation, body, Message.ENCRYPTION_NONE, Message.STATUS_UNSEND);
        message.setCounterpart(ROOM);
        conversation.add(message);
        rig.service.databaseBackend.createMessage(message);
        return message;
    }

    private Message row(final String uuid) {
        for (final Message m : rows()) {
            if (m.getUuid().equals(uuid)) {
                return m;
            }
        }
        throw new AssertionError("no row " + uuid);
    }

    @Test
    public void roomMessageInsertsRow() throws Exception {
        joined();
        final var alerts = CountingNotificationService.install(rig.service);
        rig.emit(
                "message",
                roomMessage("bob", "m1", "s1", "hi all", false)
                        .replace("\"delay\":0", "\"delay\":1700000000000"));
        final List<Message> rows = rows();
        assertEquals(1, rows.size());
        final Message m = rows.get(0);
        assertEquals("hi all", m.getBody());
        assertEquals(Message.STATUS_RECEIVED, m.getStatus());
        assertEquals(Jid.of("room@conference.example.org/bob"), m.getCounterpart());
        assertNull(m.getTrueCounterpart());
        assertEquals("m1", m.getRemoteMsgId());
        assertEquals("s1", m.getServerMsgId());
        assertEquals("occ-bob", m.getOccupantId());
        assertEquals(1700000000000L, m.getTimeSent());
        assertFalse(m.isCarbon());
        assertFalse(conversation.findMessageWithServerMsgId("s1").isRead());
        assertEquals(1, alerts.pushed);
        assertTrue(uiFired[0] > 0);
        assertNull(rig.account.getRoster().getContact(ROOM).getLastResource());
    }

    @Test
    public void roomMessageForUnknownRoomIsDropped() throws Exception {
        final Jid other = Jid.of("other@conference.example.org");
        rig.emit("message", roomMessage("bob", "m1", "s1", "hi", false).replace("room@", "other@"));
        assertNull(rig.service.find(rig.account, other));
        assertTrue(Rig.log().contains("event=glue_room_unknown kind=message"));
    }

    @Test
    public void roomMessageForOneToOneChatIsDropped() throws Exception {
        final Jid other = Jid.of("other@conference.example.org");
        final Conversation chat =
                rig.service.findOrCreateConversation(rig.account, other, false, false);
        rig.emit("message", roomMessage("bob", "m1", "s1", "hi", false).replace("room@", "other@"));
        assertEquals(0, rig.service.databaseBackend.getMessages(chat, 50).size());
        assertEquals(0, chat.countMessages());
    }

    @Test
    public void sameStanzaIdTwiceIsOneRow() throws Exception {
        rig.emit("message", roomMessage("bob", "m1", "s1", "hi", false));
        rig.emit("message", roomMessage("bob", "m1-again", "s1", "hi", false));
        assertEquals(1, rows().size());
        assertEquals(1, conversation.countMessages());
    }

    @Test
    public void sameIdFromTwoOccupantsIsTwoRows() throws Exception {
        rig.emit("message", roomMessage("bob", "m1", "", "from bob", false));
        rig.emit("message", roomMessage("carol", "m1", "", "from carol", false));
        assertEquals(2, rows().size());
        rig.emit("message", roomMessage("bob", "m1", "", "from bob", false));
        assertEquals(2, rows().size());
    }

    @Test
    public void redeliveryOfRowNotInMemoryIsOneRow() throws Exception {
        rig.emit("message", roomMessage("bob", "m1", "", "from bob", false));
        conversation.remove(
                conversation.findMessageWithRemoteId(
                        "m1", Jid.of("room@conference.example.org/bob")));
        rig.emit("message", roomMessage("bob", "m1", "", "from bob", false));
        assertEquals(1, rows().size());
        rig.emit("message", roomMessage("carol", "m1", "", "from carol", false));
        assertEquals(2, rows().size());
    }

    @Test
    public void messageFromRoomItselfIsRoomMessage() throws Exception {
        rig.emit(
                "message",
                roomMessage("bob", "r1", "", "room notice", false)
                        .replace("room@conference.example.org/bob", "room@conference.example.org")
                        .replace("\"type\":\"groupchat\"", "\"type\":\"normal\"")
                        .replace("\"roomSource\":\"groupchat\"", "\"roomSource\":\"room\""));
        assertEquals(1, rows().size());
        final Message m = rows().get(0);
        assertEquals("room notice", m.getBody());
        assertEquals(Message.STATUS_RECEIVED, m.getStatus());
        assertEquals(ROOM, m.getCounterpart());
    }

    @Test
    public void ownEchoMatchesSentRow() throws Exception {
        final Message sent = sentRow("mine");
        uiFired[0] = 0;
        rig.emit("message", roomMessage("alice", sent.getUuid(), "s5", "mine", true));
        assertEquals(1, rows().size());
        final Message saved = row(sent.getUuid());
        assertEquals(Message.STATUS_SEND_RECEIVED, saved.getStatus());
        assertEquals("s5", saved.getServerMsgId());
        assertTrue(uiFired[0] > 0);
    }

    @Test
    public void ownEchoMatchesSentRowByRemoteId() throws Exception {
        final Message sent = sentRow("mine");
        sent.setRemoteMsgId("w1");
        rig.service.databaseBackend.updateMessage(sent, false);
        rig.emit("message", roomMessage("alice", "w1", "s5", "mine", true));
        assertEquals(1, rows().size());
        assertEquals("s5", row(sent.getUuid()).getServerMsgId());
    }

    @Test
    public void ownEchoFromOtherClientInsertsSentRow() throws Exception {
        final var alerts = CountingNotificationService.install(rig.service);
        rig.emit("message", roomMessage("bob", "m1", "s1", "hi", false));
        rig.emit("message", roomMessage("alice", "x1", "s2", "from laptop", true));
        assertEquals(2, rows().size());
        final Message m = conversation.findMessageWithServerMsgId("s2");
        assertEquals(Message.STATUS_SEND_RECEIVED, m.getStatus());
        assertEquals(Jid.of("room@conference.example.org/alice"), m.getCounterpart());
        assertEquals("x1", m.getRemoteMsgId());
        assertTrue(m.isCarbon());
        assertEquals(1, alerts.pushed);
        assertTrue(conversation.findMessageWithServerMsgId("s1").isRead());
    }

    @Test
    public void roomStanzaIdMarksSentRow() throws Exception {
        final Message sent = sentRow("mine");
        rig.emit("acked", "{\"id\":\"" + sent.getUuid() + "\"}");
        assertEquals(Message.STATUS_SEND, row(sent.getUuid()).getStatus());
        uiFired[0] = 0;
        rig.emit(
                "roomStanzaId",
                "{\"room\":\"room@conference.example.org\",\"id\":\""
                        + sent.getUuid()
                        + "\",\"stanzaId\":\"s7\"}");
        final Message saved = row(sent.getUuid());
        assertEquals(Message.STATUS_SEND_RECEIVED, saved.getStatus());
        assertEquals("s7", saved.getServerMsgId());
        assertEquals(1, rows().size());
        assertTrue(uiFired[0] > 0);
    }

    @Test
    public void roomStanzaIdWithoutStanzaIdMarksSentRow() throws Exception {
        final Message sent = sentRow("mine");
        rig.emit("acked", "{\"id\":\"" + sent.getUuid() + "\"}");
        uiFired[0] = 0;
        rig.emit(
                "roomStanzaId",
                "{\"room\":\"room@conference.example.org\",\"id\":\""
                        + sent.getUuid()
                        + "\",\"stanzaId\":\"\"}");
        final Message saved = row(sent.getUuid());
        assertEquals(Message.STATUS_SEND_RECEIVED, saved.getStatus());
        assertNull(saved.getServerMsgId());
        assertEquals(1, rows().size());
        assertTrue(uiFired[0] > 0);
    }

    @Test
    public void roomStanzaIdForUnknownIdChangesNothing() throws Exception {
        final Message sent = sentRow("mine");
        rig.emit(
                "roomStanzaId",
                "{\"room\":\"room@conference.example.org\",\"id\":\"nope\",\"stanzaId\":\"s7\"}");
        assertNull(row(sent.getUuid()).getServerMsgId());
        assertEquals(Message.STATUS_UNSEND, row(sent.getUuid()).getStatus());
        assertTrue(Rig.log().contains("event=glue_status_no_row"));
    }

    private static String roomPrivate(final String id, final boolean sent) {
        final String pm =
                roomMessage("bob", id, "", "psst", false)
                        .replace("\"type\":\"groupchat\"", "\"type\":\"chat\"")
                        .replace("\"roomSource\":\"groupchat\"", "\"roomSource\":\"private\"");
        return sent
                ? pm.replace("\"from\":\"room@conference.example.org/bob\"", "\"from\":\"alice@example.org/laptop\"")
                        .replace("\"to\":\"alice@example.org/SiproxyGo.abcd\"", "\"to\":\"room@conference.example.org/bob\"")
                        .replace("\"sent\":false", "\"sent\":true")
                : pm;
    }

    @Test
    public void privateMessageIsDroppedByRoomSourceWithoutRoomRow() throws Exception {
        final Jid other = Jid.of("other@conference.example.org");
        rig.emit("message", roomPrivate("p1", false).replace("room@", "other@"));
        rig.emit("message", roomPrivate("p2", true).replace("room@", "other@"));
        assertNull(rig.service.find(rig.account, other));
        assertNull(rig.service.databaseBackend.findConversation(rig.account, other));
        assertEquals(0, rows().size());
    }

    @Test
    public void groupchatOfRoomWeLeftMakesNoRow() throws Exception {
        final Jid other = Jid.of("other@conference.example.org");
        rig.emit(
                "message",
                roomMessage("bob", "m1", "s1", "hi", false)
                        .replace("room@", "other@")
                        .replace("\"roomSource\":\"groupchat\"", "\"roomSource\":\"\""));
        assertNull(rig.service.find(rig.account, other));
        assertNull(rig.service.databaseBackend.findConversation(rig.account, other));
        assertTrue(Rig.log().contains("event=glue_room_unknown kind=message"));
    }

    @Test
    public void roomSourceGroupchatRoutesNotType() throws Exception {
        rig.emit(
                "message",
                roomMessage("bob", "m1", "s1", "hi", false)
                        .replace("\"type\":\"groupchat\"", "\"type\":\"normal\""));
        assertEquals(1, rows().size());
        assertEquals("occ-bob", rows().get(0).getOccupantId());
    }

    @Test
    public void oneToOneMessageNeverGoesIntoRoomRow() throws Exception {
        rig.emit(
                "message",
                roomMessage("bob", "m1", "s1", "hi", false)
                        .replace("room@conference.example.org/bob", "room@conference.example.org")
                        .replace("\"type\":\"groupchat\"", "\"type\":\"normal\"")
                        .replace("\"roomSource\":\"groupchat\"", "\"roomSource\":\"\""));
        assertEquals(0, rows().size());
        assertEquals(Conversation.MODE_MULTI, conversation.getMode());
        assertTrue(Rig.log().contains("event=glue_room_not_joined"));
    }

    @Test
    public void unknownRoomSourceIsDropped() throws Exception {
        rig.emit(
                "message",
                roomMessage("bob", "m1", "s1", "hi", false)
                        .replace("\"roomSource\":\"groupchat\"", "\"roomSource\":\"later\""));
        assertEquals(0, rows().size());
        assertTrue(Rig.log().contains("event=glue_room_source_bad"));
    }

    private static String roomDecryptFailed(final String roomSource, final String room) {
        return "{\"from\":\""
                + room
                + "/bob\",\"to\":\"alice@example.org/SiproxyGo.abcd\",\"id\":\"e1\","
                + "\"type\":\"groupchat\",\"sent\":false,\"stanzaId\":\"s9\",\"error\":\"x\","
                + "\"reason\":\"failed\",\"device\":4711,\"version\":0,\"namespace\":\"\","
                + "\"source\":\"live\",\"roomSource\":\""
                + roomSource
                + "\"}";
    }

    @Test
    public void roomDecryptFailedGoesIntoRoom() throws Exception {
        rig.emit("decryptFailed", roomDecryptFailed("groupchat", "room@conference.example.org"));
        assertEquals(1, rows().size());
        assertEquals(Message.ENCRYPTION_AXOLOTL_FAILED, rows().get(0).getEncryption());
        assertEquals(Jid.of("room@conference.example.org/bob"), rows().get(0).getCounterpart());
        assertNull(rows().get(0).getOccupantId());
    }

    @Test
    public void roomDecryptFailedKeepsOccupantId() throws Exception {
        rig.emit(
                "decryptFailed",
                roomDecryptFailed("groupchat", "room@conference.example.org")
                        .replace("\"source\"", "\"occupantId\":\"occ-bob\",\"source\""));
        assertEquals("occ-bob", rows().get(0).getOccupantId());
    }

    @Test
    public void roomDecryptFailedSameIdFromTwoOccupantsIsTwoRows() throws Exception {
        final String bob = roomDecryptFailed("groupchat", "room@conference.example.org");
        rig.emit("decryptFailed", bob.replace("\"s9\"", "\"\""));
        rig.emit("decryptFailed", bob.replace("\"s9\"", "\"\"").replace("/bob\"", "/carol\""));
        assertEquals(2, rows().size());
        rig.emit("decryptFailed", bob.replace("\"s9\"", "\"\""));
        assertEquals(2, rows().size());
    }

    @Test
    public void decryptFailedOfRoomWeLeftMakesNoRow() throws Exception {
        final Jid other = Jid.of("other@conference.example.org");
        rig.emit("decryptFailed", roomDecryptFailed("", "other@conference.example.org"));
        assertNull(rig.service.find(rig.account, other));
        assertNull(rig.service.databaseBackend.findConversation(rig.account, other));
    }

    @Test
    public void roomPrivateDecryptFailedOfUnknownRoomMakesNoRow() throws Exception {
        final Jid other = Jid.of("other@conference.example.org");
        rig.emit(
                "decryptFailed",
                roomDecryptFailed("private", "other@conference.example.org")
                        .replace("\"groupchat\",\"sent\"", "\"chat\",\"sent\""));
        assertNull(rig.service.find(rig.account, other));
        assertNull(rig.service.databaseBackend.findConversation(rig.account, other));
    }

    private static String correction(
            final String nick, final String id, final String stanzaId, final String body,
            final boolean sent, final String replace) {
        return roomMessage(nick, id, stanzaId, body, sent)
                .replace("\"source\"", "\"replace\":\"" + replace + "\",\"source\"");
    }

    @Test
    public void peerCorrectionEditsRow() throws Exception {
        rig.emit("message", roomMessage("bob", "m1", "s1", "helo", false));
        rig.emit("message", correction("bob", "m2", "s2", "hello", false, "m1"));
        assertEquals(1, rows().size());
        final Message m = rows().get(0);
        assertEquals("hello", m.getBody());
        assertEquals(Message.STATUS_RECEIVED, m.getStatus());
        assertTrue(m.hasEditHistory());
        assertEquals(1, conversation.countMessages());
        rig.emit("message", correction("bob", "m2", "s2", "hello", false, "m1"));
        assertEquals(1, rows().size());
        assertEquals(2, rows().get(0).getVersionsAsMessages().size());
    }

    @Test
    public void ownOtherClientCorrectionEditsRow() throws Exception {
        rig.emit("message", roomMessage("alice", "x1", "s1", "helo", true));
        rig.emit("message", correction("alice", "x2", "s2", "hello", true, "x1"));
        assertEquals(1, rows().size());
        final Message m = rows().get(0);
        assertEquals("hello", m.getBody());
        assertEquals(Message.STATUS_SEND_RECEIVED, m.getStatus());
        assertEquals(1, conversation.countMessages());
    }

    @Test
    public void correctionByOtherOccupantIsNewRow() throws Exception {
        rig.emit("message", roomMessage("bob", "m1", "s1", "helo", false));
        rig.emit("message", correction("carol", "m2", "s2", "hijack", false, "m1"));
        assertEquals(2, rows().size());
        assertEquals("helo", conversation.findMessageWithServerMsgId("s1").getBody());
    }

    @Test
    public void correctionWithoutOccupantIdIsNewRow() throws Exception {
        rig.emit(
                "message",
                roomMessage("bob", "m1", "s1", "helo", false).replace("\"occ-bob\"", "\"\""));
        rig.emit(
                "message",
                correction("carol", "m2", "s2", "hijack", false, "m1")
                        .replace("\"occ-carol\"", "\"\""));
        assertEquals(2, rows().size());
        assertEquals("helo", conversation.findMessageWithServerMsgId("s1").getBody());
    }

    @Test
    public void roomCatchUpAlertsOnItsEnd() throws Exception {
        final var alerts = CountingNotificationService.install(rig.service);
        rig.emit(
                "message",
                roomMessage("bob", "m1", "s1", "hi", false).replace("\"live\"", "\"catchUp\""));
        assertEquals(0, alerts.pushed);
        assertEquals(1, alerts.backlog);
        rig.emit(
                "catchUpEnded",
                "{\"room\":\"room@conference.example.org\",\"count\":1,\"complete\":true}");
        assertEquals(1, alerts.finished);
    }

    private Message ownRoomRow() throws Exception {
        final Message sent = sentRow("mine");
        rig.emit("acked", "{\"id\":\"" + sent.getUuid() + "\"}");
        rig.emit(
                "roomStanzaId",
                "{\"room\":\"room@conference.example.org\",\"id\":\""
                        + sent.getUuid()
                        + "\",\"stanzaId\":\"s7\"}");
        return sent;
    }

    private static String roomDisplayed(final String nick, final String id, final String jid) {
        return "{\"id\":\""
                + id
                + "\",\"from\":\"room@conference.example.org/"
                + nick
                + "\",\"to\":\"alice@example.org/SiproxyGo.abcd\",\"type\":\"groupchat\","
                + "\"sent\":false,\"jid\":\""
                + jid
                + "\"}";
    }

    @Test
    public void roomDisplayedAddsReadByMarker() throws Exception {
        joined();
        final Message sent = ownRoomRow();
        uiFired[0] = 0;
        rig.emit("displayed", roomDisplayed("bob", "s7", "bob@example.org"));
        final Message saved = row(sent.getUuid());
        assertEquals(1, saved.getReadByMarkers().size());
        final var marker = saved.getReadByMarkers().iterator().next();
        assertEquals(Jid.of("bob@example.org"), marker.realJid());
        assertEquals(Jid.of("room@conference.example.org/bob"), marker.fullJid());
        assertEquals(Message.STATUS_SEND_RECEIVED, saved.getStatus());
        assertTrue(uiFired[0] > 0);
    }

    @Test
    public void roomDisplayedByAllMembersMarksDisplayed() throws Exception {
        joinedWith(false, FEATURES);
        rig.emit("occupant", occupant("bob", "bob@example.org/pc", "participant", "member", false, true));
        rig.emit(
                "occupant",
                occupant("carol", "carol@example.org/pc", "participant", "member", false, true));
        final Message sent = ownRoomRow();
        rig.emit("displayed", roomDisplayed("bob", "s7", "bob@example.org"));
        assertEquals(Message.STATUS_SEND_RECEIVED, row(sent.getUuid()).getStatus());
        rig.emit("displayed", roomDisplayed("carol", "s7", "carol@example.org"));
        assertEquals(Message.STATUS_SEND_DISPLAYED, row(sent.getUuid()).getStatus());
    }

    @Test
    public void roomDisplayedByOurAccountMarksRead() throws Exception {
        joined();
        rig.emit("message", roomMessage("bob", "m1", "s1", "hi", false));
        assertFalse(conversation.findMessageWithServerMsgId("s1").isRead());
        rig.emit("displayed", roomDisplayed("alice2", "s1", "alice@example.org"));
        assertTrue(conversation.findMessageWithServerMsgId("s1").isRead());
        assertTrue(conversation.findMessageWithServerMsgId("s1").getReadByMarkers().isEmpty());
    }

    @Test
    public void roomDisplayedWithoutJidChangesNothing() throws Exception {
        joined();
        final Message sent = ownRoomRow();
        rig.emit("displayed", roomDisplayed("bob", "s7", ""));
        assertTrue(row(sent.getUuid()).getReadByMarkers().isEmpty());
        assertEquals(Message.STATUS_SEND_RECEIVED, row(sent.getUuid()).getStatus());
    }

    @Test
    public void roomDisplayedForUnknownStanzaIdChangesNothing() throws Exception {
        joined();
        final Message sent = ownRoomRow();
        rig.emit("displayed", roomDisplayed("bob", "s99", "bob@example.org"));
        assertTrue(row(sent.getUuid()).getReadByMarkers().isEmpty());
        assertTrue(Rig.log().contains("kind=displayed id=s99"));
    }

    private static final Jid INVITED = Jid.of("party@conference.example.org");

    private static String invite(final String from) {
        return "{\"room\":\"party@conference.example.org\",\"from\":\""
                + from
                + "\",\"password\":\"pw\",\"direct\":true,\"continue\":false}";
    }

    private void assertInviteIgnored(final int from) {
        assertNull(rig.service.find(rig.account, INVITED));
        assertNull(rig.service.databaseBackend.findConversation(rig.account, INVITED));
        assertTrue(rig.callsAfter(from).stream().noneMatch(c -> c.startsWith("joinRoom ")));
    }

    @Test
    public void roomInviteFromContactJoinsWithPassword() throws Exception {
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"Bob\",\"groups\":[],"
                        + "\"subscription\":\"both\",\"ask\":false}]}");
        final int from = rig.glue().calls.size();
        rig.emit("roomInvite", invite("bob@example.org/pc"));
        final Conversation invited = rig.service.find(rig.account, INVITED);
        assertNotNull(invited);
        assertEquals(Conversation.MODE_MULTI, invited.getMode());
        assertEquals("pw", invited.getMucOptions().getPassword());
        assertEquals(
                "pw",
                rig.service
                        .databaseBackend
                        .findConversation(rig.account, INVITED)
                        .getMucOptions()
                        .getPassword());
        assertTrue(
                rig.callsAfter(from).stream()
                        .anyMatch(c -> c.startsWith("joinRoom party@conference.example.org ")));
    }

    @Test
    public void roomInviteFromStrangerWithSettingOffIsIgnored() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(rig.app)
                .edit()
                .putBoolean("accept_invites_from_strangers", false)
                .commit();
        final int from = rig.glue().calls.size();
        rig.emit("roomInvite", invite("mallory@example.org/pc"));
        assertInviteIgnored(from);
    }

    @Test
    public void roomInviteFromBlockedJidIsIgnored() throws Exception {
        rig.emit("blocklist", "{\"jids\":[\"mallory@example.org\"]}");
        final int from = rig.glue().calls.size();
        rig.emit("roomInvite", invite("mallory@example.org"));
        assertInviteIgnored(from);
    }
}
