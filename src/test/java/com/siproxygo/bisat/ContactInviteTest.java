package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import androidx.preference.PreferenceManager;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.BlockingManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import com.siproxygo.xmpp.manager.RosterManager;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ContactInviteTest {

    private static final Jid BOB = Jid.of("bob@example.org");

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private static String request(final String status) {
        return "{\"from\":\"bob@example.org\",\"status\":\"" + status + "\"}";
    }

    private Contact bob() {
        return rig.connection.getManager(RosterManager.class).getContact(BOB);
    }

    private List<RoomInvite> invites() {
        return rig.service.databaseBackend.getInvites(rig.account);
    }

    @Test
    public void requestFromStrangerStoresOneOpenContactRow() throws Exception {
        rig.emit("subscriptionRequest", request("hi, it's Bob"));
        final List<RoomInvite> rows = invites();
        assertEquals(1, rows.size());
        final RoomInvite row = rows.get(0);
        assertEquals(RoomInvite.KIND_CONTACT, row.getKind());
        assertEquals(RoomInvite.STATE_OPEN, row.getState());
        assertNull(row.getRoom());
        assertEquals(BOB, row.getInviter());
        assertEquals("hi, it's Bob", row.getReason());
        assertTrue(row.getReceived() > 0);
        assertNull(rig.service.find(rig.account, BOB));
        assertNull(rig.service.databaseBackend.findConversation(rig.account, BOB));
        assertTrue(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
        assertTrue(Rig.log().contains("contact_invite_stored"));
        assertTrue(Rig.log().contains("from=bob@example.org new=true"));
    }

    @Test
    public void sameRequestAgainUpdatesTheOpenRow() throws Exception {
        rig.emit("subscriptionRequest", request("hi"));
        final long first = invites().get(0).getReceived();
        Thread.sleep(5);
        rig.emit("subscriptionRequest", request("hi again"));
        final List<RoomInvite> rows = invites();
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).getReceived() > first);
        assertEquals("hi again", rows.get(0).getReason());
        assertTrue(Rig.log().contains("from=bob@example.org new=false"));
    }

    @Test
    public void requestFromBlockedStoresNoRow() throws Exception {
        rig.connection.getManager(BlockingManager.class).setBlocklist(List.of(BOB));
        rig.emit("subscriptionRequest", request("x"));
        assertTrue(invites().isEmpty());
        assertFalse(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
    }

    @Test
    public void requestWithPreemptiveGrantApprovesAndStoresNoRow() throws Exception {
        bob().setOption(Contact.Options.PREEMPTIVE_GRANT);
        final int from = rig.glue().calls.size();
        rig.emit("subscriptionRequest", request(""));
        assertEquals(List.of("approveSubscription bob@example.org"), rig.callsAfter(from));
        assertTrue(invites().isEmpty());
    }

    @Test
    public void roomInviteRowKeepsKindRoom() throws Exception {
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"Bob\",\"groups\":[],"
                        + "\"subscription\":\"both\",\"ask\":false}]}");
        rig.emit(
                "roomInvite",
                "{\"room\":\"party@conference.example.org\",\"from\":\"bob@example.org/pc\","
                        + "\"reason\":\"\",\"password\":\"\",\"direct\":true,"
                        + "\"continue\":false,\"thread\":\"\"}");
        assertEquals(RoomInvite.KIND_ROOM, invites().get(0).getKind());
        assertNull(rig.service.databaseBackend.findOpenContactInvite(rig.account, BOB));
    }

    private PresenceManager presences() {
        return rig.connection.getManager(PresenceManager.class);
    }

    private RoomInvite openInvite() throws InterruptedException {
        rig.emit("subscriptionRequest", request(""));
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
    public void allowApprovesAndAsksBackAStranger() throws Exception {
        final RoomInvite invite = openInvite();
        final int from = rig.glue().calls.size();
        act(() -> presences().allowInvite(invite));
        assertEquals(
                List.of("approveSubscription bob@example.org"),
                callsOf(from, "approveSubscription "));
        assertEquals(1, callsOf(from, "subscribe bob@example.org").size());
        assertEquals(RoomInvite.STATE_JOINED, invites().get(0).getState());
        assertFalse(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
        assertTrue(Rig.log().contains("from=bob@example.org ask_back=true"));
    }

    @Test
    public void allowDoesNotAskBackWhenWeHaveTheirPresence() throws Exception {
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"Bob\",\"groups\":[],"
                        + "\"subscription\":\"to\",\"ask\":false}]}");
        final RoomInvite invite = openInvite();
        final int from = rig.glue().calls.size();
        act(() -> presences().allowInvite(invite));
        assertEquals(1, callsOf(from, "approveSubscription ").size());
        assertTrue(callsOf(from, "subscribe ").isEmpty());
        assertEquals(RoomInvite.STATE_JOINED, invites().get(0).getState());
    }

    @Test
    public void denyDeniesAndMarksRejected() throws Exception {
        final RoomInvite invite = openInvite();
        final int from = rig.glue().calls.size();
        act(() -> presences().denyInvite(invite));
        assertEquals(List.of("denySubscription bob@example.org"), rig.callsAfter(from));
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
        assertFalse(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
    }

    @Test
    public void blockBlocksBareJidWithoutApproveOrDeny() throws Exception {
        final RoomInvite invite = openInvite();
        final int from = rig.glue().calls.size();
        act(() -> presences().blockInvite(invite));
        assertEquals(List.of("block [\"bob@example.org\"]"), rig.callsAfter(from));
        assertEquals(RoomInvite.STATE_BLOCKED, invites().get(0).getState());
        assertFalse(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
    }

    @Test
    public void actionOnClosedRowDoesNothing() throws Exception {
        final RoomInvite shown = openInvite();
        final RoomInvite stored = rig.service.databaseBackend.findInvite(shown.getUuid());
        stored.setState(RoomInvite.STATE_REJECTED);
        rig.service.databaseBackend.updateInvite(stored);
        final int from = rig.glue().calls.size();
        act(() -> presences().allowInvite(shown));
        act(() -> presences().blockInvite(shown));
        assertTrue(rig.callsAfter(from).isEmpty());
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
        assertTrue(Rig.log().contains("event=contact_invite_not_open"));
    }

    @Test
    public void requestPostsANotificationWithAllowDenyBlock() throws Exception {
        Shadows.shadowOf(rig.app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        final var manager = Shadows.shadowOf(rig.app.getSystemService(NotificationManager.class));
        final int before = manager.size();
        rig.emit("subscriptionRequest", request("hi"));
        assertEquals(before + 1, manager.size());
        final List<Notification> all = manager.getAllNotifications();
        final Notification notification = all.get(all.size() - 1);
        assertEquals("invites", notification.getChannelId());
        assertEquals(3, notification.actions.length);
        final List<String> labels =
                List.of(
                        notification.actions[0].title.toString(),
                        notification.actions[1].title.toString(),
                        notification.actions[2].title.toString());
        assertEquals(List.of("Deny", "Block", "Accept"), labels);
        assertEquals(
                "Contact request",
                notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertEquals(
                "bob@example.org: hi",
                notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString());
    }

    private static String push(final String subscription, final boolean removed) {
        return "{\"item\":{\"jid\":\"bob@example.org\",\"name\":\"\",\"groups\":[],"
                + "\"subscription\":\""
                + subscription
                + "\",\"ask\":false},\"removed\":"
                + removed
                + "}";
    }

    @Test
    public void rosterPushFromClosesTheOpenRowAsJoined() throws Exception {
        Shadows.shadowOf(rig.app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        final var manager = Shadows.shadowOf(rig.app.getSystemService(NotificationManager.class));
        final int before = manager.size();
        openInvite();
        assertEquals(before + 1, manager.size());
        rig.emit("rosterChanged", push("from", false));
        assertEquals(RoomInvite.STATE_JOINED, invites().get(0).getState());
        assertEquals(before, manager.size());
        assertTrue(Rig.log().contains("state=joined by=roster"));
    }

    @Test
    public void rosterRemoveClosesTheOpenRowAsRejected() throws Exception {
        openInvite();
        rig.emit("rosterChanged", push("none", true));
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
        assertTrue(Rig.log().contains("state=rejected by=roster"));
    }

    @Test
    public void stopPresenceUpdatesToClosesTheOpenRowAsRejected() throws Exception {
        openInvite();
        final int from = rig.glue().calls.size();
        act(() -> rig.service.stopPresenceUpdatesTo(bob()));
        assertEquals(List.of("denySubscription bob@example.org"), rig.callsAfter(from));
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
        assertTrue(Rig.log().contains("state=rejected by=deny"));
    }

    private int notificationsAfterStrangerRequest(final boolean notifyStrangers)
            throws InterruptedException {
        Shadows.shadowOf(rig.app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        PreferenceManager.getDefaultSharedPreferences(rig.app)
                .edit()
                .putBoolean("notifications_from_strangers", notifyStrangers)
                .commit();
        final var manager = Shadows.shadowOf(rig.app.getSystemService(NotificationManager.class));
        final int before = manager.size();
        rig.emit("subscriptionRequest", request("hi"));
        assertEquals(1, invites().size());
        assertEquals(RoomInvite.STATE_OPEN, invites().get(0).getState());
        return manager.size() - before;
    }

    @Test
    public void strangerRequestWithNotificationsOffStoresRowWithoutNotification()
            throws Exception {
        assertEquals(0, notificationsAfterStrangerRequest(false));
    }

    @Test
    public void strangerRequestWithNotificationsOnPostsOneNotification() throws Exception {
        assertEquals(1, notificationsAfterStrangerRequest(true));
    }

    private List<String> dispatch(final String action) throws Exception {
        final RoomInvite invite = openInvite();
        final int from = rig.glue().calls.size();
        final Intent intent = new Intent(rig.app, XmppConnectionService.class);
        intent.setAction(action);
        intent.putExtra("account", rig.account.getUuid());
        intent.putExtra("invite", invite.getUuid());
        rig.service.onStartCommand(intent, 0, 0);
        rig.drain();
        rig.drain();
        return rig.callsAfter(from);
    }

    @Test
    public void serviceActionAllowInviteCallsAllowInvite() throws Exception {
        final List<String> calls = dispatch(XmppConnectionService.ACTION_ALLOW_INVITE);
        assertTrue(calls.contains("approveSubscription bob@example.org"));
        assertFalse(calls.contains("denySubscription bob@example.org"));
        assertEquals(RoomInvite.STATE_JOINED, invites().get(0).getState());
    }

    @Test
    public void serviceActionDenyInviteCallsDenyInvite() throws Exception {
        final List<String> calls = dispatch(XmppConnectionService.ACTION_DENY_INVITE);
        assertEquals(List.of("denySubscription bob@example.org"), calls);
        assertEquals(RoomInvite.STATE_REJECTED, invites().get(0).getState());
    }

    @Test
    public void serviceActionBlockInviteCallsBlockInvite() throws Exception {
        final List<String> calls = dispatch(XmppConnectionService.ACTION_BLOCK_INVITE);
        assertEquals(List.of("block [\"bob@example.org\"]"), calls);
        assertEquals(RoomInvite.STATE_BLOCKED, invites().get(0).getState());
    }
}
