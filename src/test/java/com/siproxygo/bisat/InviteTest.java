package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import androidx.preference.PreferenceManager;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.adapter.InviteAdapter;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class InviteTest {

    private static final Jid ROOM = Jid.of("party@conference.example.org");

    private Rig rig;
    private final int[] uiFired = new int[1];

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        rig.service.setOnConversationListChangedListener(() -> uiFired[0]++);
    }

    private static String invite(final String from, final String reason, final String password) {
        return "{\"room\":\"party@conference.example.org\",\"from\":\""
                + from
                + "\",\"reason\":\""
                + reason
                + "\",\"password\":\""
                + password
                + "\",\"direct\":true,\"continue\":false,\"thread\":\"\"}";
    }

    private void bobIsContact() throws InterruptedException {
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"Bob\",\"groups\":[],"
                        + "\"subscription\":\"both\",\"ask\":false}]}");
    }

    private void acceptStrangers(final boolean on) {
        PreferenceManager.getDefaultSharedPreferences(rig.app)
                .edit()
                .putBoolean("accept_invites_from_strangers", on)
                .commit();
    }

    private List<RoomInvite> invites() {
        return rig.service.databaseBackend.getInvites(rig.account);
    }

    private void assertNothing(final int from) {
        assertTrue(invites().isEmpty());
        assertNull(rig.service.find(rig.account, ROOM));
        assertTrue(rig.callsAfter(from).stream().noneMatch(c -> c.startsWith("joinRoom ")));
    }

    @Test
    public void contactInviteStoresOneOpenRowAndDoesNotJoin() throws Exception {
        bobIsContact();
        final int from = rig.glue().calls.size();
        final int fired = uiFired[0];
        rig.emit("roomInvite", invite("bob@example.org/pc", "come in", "pw"));
        final List<RoomInvite> rows = invites();
        assertEquals(1, rows.size());
        final RoomInvite row = rows.get(0);
        assertEquals(RoomInvite.STATE_OPEN, row.getState());
        assertEquals(ROOM, row.getRoom());
        assertEquals(Jid.of("bob@example.org/pc"), row.getInviter());
        assertEquals("come in", row.getReason());
        assertEquals("pw", row.getPassword());
        assertTrue(row.isDirect());
        assertTrue(row.getReceived() > 0);
        assertNull(rig.service.find(rig.account, ROOM));
        assertNull(rig.service.databaseBackend.findConversation(rig.account, ROOM));
        assertTrue(rig.callsAfter(from).stream().noneMatch(c -> c.startsWith("joinRoom ")));
        assertTrue(uiFired[0] > fired);
        assertTrue(Rig.log().contains("by=bob@example.org/pc new=true"));
    }

    @Test
    public void sameInviteAgainUpdatesTheOpenRow() throws Exception {
        bobIsContact();
        rig.emit("roomInvite", invite("bob@example.org/pc", "come in", "pw"));
        final long first = invites().get(0).getReceived();
        Thread.sleep(5);
        rig.emit("roomInvite", invite("bob@example.org/pc", "still there?", "pw2"));
        final List<RoomInvite> rows = invites();
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).getReceived() > first);
        assertEquals("still there?", rows.get(0).getReason());
        assertEquals("pw2", rows.get(0).getPassword());
        assertTrue(Rig.log().contains("by=bob@example.org/pc new=false"));
    }

    @Test
    public void sameContactFromSecondResourceUpdatesTheOpenRow() throws Exception {
        bobIsContact();
        rig.emit("roomInvite", invite("bob@example.org/pc", "come in", "pw"));
        rig.emit(
                "roomInvite",
                invite("bob@example.org/phone", "come in", "pw")
                        .replace("\"direct\":true", "\"direct\":false"));
        final List<RoomInvite> rows = invites();
        assertEquals(1, rows.size());
        assertEquals(Jid.of("bob@example.org/phone"), rows.get(0).getInviter());
        assertFalse(rows.get(0).isDirect());
    }

    private MultiUserChatManager muc() {
        return rig.connection.getManager(MultiUserChatManager.class);
    }

    private RoomInvite openInvite(final String inviter) throws InterruptedException {
        return storedInvite(invite(inviter, "", "pw"));
    }

    private RoomInvite openMediatedInvite(final String inviter) throws InterruptedException {
        return storedInvite(
                invite(inviter, "", "pw").replace("\"direct\":true", "\"direct\":false"));
    }

    private RoomInvite storedInvite(final String json) throws InterruptedException {
        rig.emit("roomInvite", json);
        final List<RoomInvite> rows = invites();
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    private void act(final Runnable action) throws InterruptedException {
        action.run();
        rig.drain();
        rig.drain();
    }

    private List<String> callsOf(final int from, final String prefix) {
        return rig.callsAfter(from).stream().filter(c -> c.startsWith(prefix)).toList();
    }

    @Test
    public void joinJoinsSavesBookmarkAndMarksJoined() throws Exception {
        bobIsContact();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        final int from = rig.glue().calls.size();
        act(() -> muc().joinInvite(invite));
        final Conversation c = rig.service.find(rig.account, ROOM);
        assertNotNull(c);
        assertEquals(Conversation.MODE_MULTI, c.getMode());
        assertEquals("pw", c.getMucOptions().getPassword());
        assertEquals(RoomInvite.STATE_OPEN, invites().get(0).getState());
        joinResult(from, "");
        final List<String> saves = callsOf(from, "setBookmark ");
        assertEquals(rig.callsAfter(from).toString(), 1, saves.size());
        final var json = new JSONObject(saves.get(0).substring("setBookmark ".length()));
        assertEquals(ROOM.toString(), json.getString("room"));
        assertTrue(json.getBoolean("autojoin"));
        assertEquals(RoomInvite.STATE_JOINED, invites().get(0).getState());
    }

    private void joinResult(final int from, final String error) throws InterruptedException {
        final int join = rig.glue().calls.indexOf(callsOf(from, "joinRoom " + ROOM + " ").get(0));
        rig.emit("result", "{\"id\":\"req-" + join + "\",\"op\":\"JoinRoom\"" + error + "}");
    }

    @Test
    public void failedJoinLeavesTheInviteOpen() throws Exception {
        bobIsContact();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        final int from = rig.glue().calls.size();
        act(() -> muc().joinInvite(invite));
        joinResult(
                from,
                ",\"error\":{\"code\":\"stanza\",\"condition\":\"forbidden\",\"text\":\"no\"}");
        assertEquals(RoomInvite.STATE_OPEN, invites().get(0).getState());
        assertTrue(callsOf(from, "setBookmark ").isEmpty());
        assertTrue(Rig.log().contains("event=invite_join_failed"));
        assertTrue(Rig.log().contains("code=stanza"));
    }

    @Test
    public void actionRunsOnTheAccountExecutor() throws Exception {
        bobIsContact();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        final CountDownLatch release = new CountDownLatch(1);
        rig.connection.post(
                () -> {
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (final InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
        muc().rejectInvite(invite);
        assertEquals(RoomInvite.STATE_OPEN, invites().get(0).getState());
        release.countDown();
        rig.drain();
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
    }

    @Test
    public void rejectBeforeJoinResultKeepsRejected() throws Exception {
        bobIsContact();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        final int from = rig.glue().calls.size();
        act(() -> muc().joinInvite(invite));
        act(() -> muc().rejectInvite(invite));
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
        joinResult(from, "");
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
        assertTrue(Rig.log().contains("event=invite_not_open"));
    }

    @Test
    public void rejectOnJoinedRowSendsNoDecline() throws Exception {
        bobIsContact();
        final RoomInvite shown = openMediatedInvite("bob@example.org/pc");
        final RoomInvite stored = rig.service.databaseBackend.findInvite(shown.getUuid());
        stored.setState(RoomInvite.STATE_JOINED);
        rig.service.databaseBackend.updateInvite(stored);
        final int from = rig.glue().calls.size();
        act(() -> muc().rejectInvite(shown));
        assertTrue(callsOf(from, "declineInvite ").isEmpty());
        assertEquals(RoomInvite.STATE_JOINED, invites().get(0).getState());
        assertTrue(Rig.log().contains("event=invite_not_open"));
    }

    @Test
    public void rejectMediatedFromContactDeclines() throws Exception {
        bobIsContact();
        final RoomInvite invite = openMediatedInvite("bob@example.org/pc");
        final int from = rig.glue().calls.size();
        act(() -> muc().rejectInvite(invite));
        assertEquals(
                List.of("declineInvite " + ROOM + " bob@example.org/pc "),
                callsOf(from, "declineInvite "));
        assertTrue(callsOf(from, "dismissInvite ").isEmpty());
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
        assertNull(rig.service.find(rig.account, ROOM));
    }

    @Test
    public void rejectDirectFromContactSendsNoDecline() throws Exception {
        bobIsContact();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        final int from = rig.glue().calls.size();
        act(() -> muc().rejectInvite(invite));
        assertTrue(callsOf(from, "declineInvite ").isEmpty());
        assertEquals(List.of("dismissInvite " + ROOM), callsOf(from, "dismissInvite "));
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
    }

    @Test
    public void rejectFromStrangerSendsNoDecline() throws Exception {
        acceptStrangers(true);
        final RoomInvite invite = openMediatedInvite("mallory@example.org/pc");
        final int from = rig.glue().calls.size();
        act(() -> muc().rejectInvite(invite));
        assertTrue(callsOf(from, "declineInvite ").isEmpty());
        assertEquals(List.of("dismissInvite " + ROOM), callsOf(from, "dismissInvite "));
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
    }

    @Test
    public void blockBlocksBareInviterWithoutDecline() throws Exception {
        bobIsContact();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        final int from = rig.glue().calls.size();
        act(() -> muc().blockInvite(invite));
        assertEquals(List.of("block [\"bob@example.org\"]"), callsOf(from, "block "));
        assertTrue(callsOf(from, "declineInvite ").isEmpty());
        assertEquals(List.of("dismissInvite " + ROOM), callsOf(from, "dismissInvite "));
        assertEquals(RoomInvite.STATE_BLOCKED, invites().get(0).getState());
    }

    @Test
    public void strangerInviteWithSettingOffIsDropped() throws Exception {
        acceptStrangers(false);
        final int from = rig.glue().calls.size();
        rig.emit("roomInvite", invite("mallory@example.org/pc", "", ""));
        assertNothing(from);
    }

    @Test
    public void strangerInviteWithSettingOnIsStored() throws Exception {
        acceptStrangers(true);
        final int from = rig.glue().calls.size();
        rig.emit("roomInvite", invite("mallory@example.org/pc", "", ""));
        final List<RoomInvite> rows = invites();
        assertEquals(1, rows.size());
        assertNull(rows.get(0).getReason());
        assertNull(rows.get(0).getPassword());
        assertTrue(rig.callsAfter(from).stream().noneMatch(c -> c.startsWith("joinRoom ")));
    }

    @Test
    public void blockedInviterIsDropped() throws Exception {
        acceptStrangers(true);
        rig.emit("blocklist", "{\"jids\":[\"mallory@example.org\"]}");
        final int from = rig.glue().calls.size();
        rig.emit("roomInvite", invite("mallory@example.org", "", ""));
        assertNothing(from);
    }

    @Test
    public void invitesGoWithTheAccount() throws Exception {
        bobIsContact();
        rig.emit("roomInvite", invite("bob@example.org/pc", "", ""));
        assertEquals(1, invites().size());
        rig.service.databaseBackend.deleteAccount(rig.account);
        assertTrue(invites().isEmpty());
    }

    private void grantNotificationPermission() {
        Shadows.shadowOf(rig.app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
    }

    private int notificationCount() {
        return Shadows.shadowOf(rig.app.getSystemService(NotificationManager.class)).size();
    }

    private Notification lastNotification() {
        final var all =
                Shadows.shadowOf(rig.app.getSystemService(NotificationManager.class))
                        .getAllNotifications();
        return all.get(all.size() - 1);
    }

    @Test
    public void openInvitePostsOneNotificationWithThreeActions() throws Exception {
        grantNotificationPermission();
        bobIsContact();
        final int before = notificationCount();
        rig.emit("roomInvite", invite("bob@example.org/pc", "come in", "pw"));
        assertEquals(before + 1, notificationCount());
        final Notification notification = lastNotification();
        assertEquals("invites", notification.getChannelId());
        assertEquals(3, notification.actions.length);
    }

    @Test
    public void rejectCancelsTheNotification() throws Exception {
        grantNotificationPermission();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        final int open = notificationCount();
        act(() -> muc().rejectInvite(invite));
        assertEquals(open - 1, notificationCount());
    }

    @Test
    public void serviceActionRejectInviteCallsRejectInvite() throws Exception {
        bobIsContact();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        final Intent intent = new Intent(rig.app, XmppConnectionService.class);
        intent.setAction(XmppConnectionService.ACTION_REJECT_INVITE);
        intent.putExtra("account", rig.account.getUuid());
        intent.putExtra("invite", invite.getUuid());
        rig.service.onStartCommand(intent, 0, 0);
        rig.drain();
        rig.drain();
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
    }

    @Test
    public void blockMediatedBlocksTheRoomNotTheClaimedInviter() throws Exception {
        bobIsContact();
        final RoomInvite invite = openMediatedInvite("bob@example.org/pc");
        final int from = rig.glue().calls.size();
        act(() -> muc().blockInvite(invite));
        assertEquals(List.of("block [\"party@conference.example.org\"]"), callsOf(from, "block "));
        assertEquals(RoomInvite.STATE_BLOCKED, invites().get(0).getState());
    }

    @Test
    public void mediatedInviteTextNamesTheRoom() throws Exception {
        grantNotificationPermission();
        bobIsContact();
        final RoomInvite invite = openMediatedInvite("bob@example.org/pc");
        final String expected = "from bob@example.org via party@conference.example.org";
        assertEquals(expected, InviteAdapter.fromLine(rig.app, invite));
        assertEquals(
                expected,
                lastNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString());
    }

    @Test
    public void directInviteTextNamesTheInviterOnly() throws Exception {
        bobIsContact();
        final RoomInvite invite = openInvite("bob@example.org/pc");
        assertEquals("from bob@example.org", InviteAdapter.fromLine(rig.app, invite));
    }

    @Test
    public void inviteActionIntentsAreImmutable() throws Exception {
        grantNotificationPermission();
        bobIsContact();
        openInvite("bob@example.org/pc");
        final Notification notification = lastNotification();
        assertEquals(3, notification.actions.length);
        for (final Notification.Action action : notification.actions) {
            final int flags = Shadows.shadowOf(action.actionIntent).getFlags();
            assertTrue((flags & PendingIntent.FLAG_IMMUTABLE) != 0);
            assertEquals(0, flags & PendingIntent.FLAG_MUTABLE);
        }
    }

    @Test
    public void serviceActionOnAnotherAccountsInviteIsDropped() throws Exception {
        final Account second = rig.addAccount("carol@example.org/SiproxyGo.xyz");
        final RoomInvite theirs =
                new RoomInvite(
                        second.getUuid(), ROOM, Jid.of("bob@example.org/pc"), "", "", true);
        rig.service.databaseBackend.insertInvite(theirs);
        final Intent intent = new Intent(rig.app, XmppConnectionService.class);
        intent.setAction(XmppConnectionService.ACTION_REJECT_INVITE);
        intent.putExtra("account", rig.account.getUuid());
        intent.putExtra("invite", theirs.getUuid());
        rig.service.onStartCommand(intent, 0, 0);
        rig.drain();
        rig.drain();
        assertEquals(
                RoomInvite.STATE_OPEN,
                rig.service.databaseBackend.findInvite(theirs.getUuid()).getState());
        assertTrue(Rig.log().contains("event=invite_action_unknown"));
    }
}
