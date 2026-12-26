package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.preference.PreferenceManager;
import com.siproxygo.AppSettings;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.PresenceTemplate;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.BlockingManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import com.siproxygo.xmpp.manager.RosterManager;
import com.siproxygo.android.xmpp.model.idle.LastUserInteraction;
import com.siproxygo.android.xmpp.model.stanza.Presence;
import java.time.Instant;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PresenceHandlerTest {

    private static final Jid BOB = Jid.of("bob@example.org");

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private Contact bob() {
        return rig.connection.getManager(RosterManager.class).getContact(BOB);
    }

    private PresenceManager presences() {
        return rig.connection.getManager(PresenceManager.class);
    }

    @Test
    public void presenceAddsAndRemovesResources() throws Exception {
        rig.emit(
                "presence",
                "{\"from\":\"bob@example.org/phone\",\"available\":true,\"show\":\"away\","
                        + "\"status\":\"out\",\"priority\":5}");
        rig.emit(
                "presence",
                "{\"from\":\"bob@example.org/pc\",\"available\":true,\"show\":\"\","
                        + "\"status\":\"\",\"priority\":0}");
        final List<Presence> both = bob().getPresences();
        assertEquals(2, both.size());
        final var phone = both.get(0);
        assertEquals(Jid.of("bob@example.org/phone"), phone.getFrom());
        assertEquals(Presence.Availability.AWAY, phone.getAvailability());
        assertEquals("out", phone.getStatus());
        assertEquals(Presence.Availability.ONLINE, both.get(1).getAvailability());
        assertNull(both.get(1).getStatus());

        rig.emit(
                "presence",
                "{\"from\":\"bob@example.org/phone\",\"available\":true,\"show\":\"dnd\","
                        + "\"status\":\"\",\"priority\":5}");
        assertEquals(2, bob().getPresences().size());
        assertEquals(Presence.Availability.DND, bob().getPresences().get(1).getAvailability());

        rig.emit(
                "presence",
                "{\"from\":\"bob@example.org/pc\",\"available\":false,\"show\":\"\","
                        + "\"status\":\"\",\"priority\":0}");
        assertEquals(1, bob().getPresences().size());
        assertEquals(Jid.of("bob@example.org/phone"), bob().getPresences().get(0).getFrom());

        rig.emit(
                "presence",
                "{\"from\":\"bob@example.org\",\"available\":false,\"show\":\"\","
                        + "\"status\":\"\",\"priority\":0}");
        assertTrue(bob().getPresences().isEmpty());
    }

    @Test
    public void presenceSinceShowsAsIdle() throws Exception {
        rig.emit(
                "presence",
                "{\"from\":\"bob@example.org/phone\",\"available\":true,\"show\":\"away\","
                        + "\"status\":\"\",\"priority\":0,\"since\":1766000000000}");
        final var interaction = bob().getLastUserInteraction();
        assertTrue(
                interaction.toString(), interaction instanceof LastUserInteraction.Idle);
        assertEquals(
                Instant.ofEpochMilli(1766000000000L),
                ((LastUserInteraction.Idle) interaction).getSince());

        rig.emit(
                "presence",
                "{\"from\":\"bob@example.org/phone\",\"available\":true,\"show\":\"\","
                        + "\"status\":\"\",\"priority\":0}");
        assertTrue(bob().getLastUserInteraction() instanceof LastUserInteraction.Online);
    }

    @Test
    public void subscriptionRequestMarksContactAndOpensConversation() throws Exception {
        rig.emit("subscriptionRequest", "{\"from\":\"bob@example.org\",\"status\":\"hi, it's Bob\"}");
        assertTrue(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
        final var conversation = rig.service.find(rig.account, BOB);
        assertEquals(1, conversation.countMessages());
        assertEquals("hi, it's Bob", conversation.getLatestMessage().getBody());
    }

    @Test
    public void subscriptionRequestFiresRosterUi() throws Exception {
        final int[] fired = new int[1];
        final XmppConnectionService.OnRosterUpdate listener = () -> fired[0]++;
        rig.service.setOnRosterUpdateListener(listener);
        rig.emit("subscriptionRequest", "{\"from\":\"bob@example.org\",\"status\":\"\"}");
        assertEquals(1, fired[0]);
    }

    @Test
    public void subscriptionRequestWithPreemptiveGrantApproves() throws Exception {
        bob().setOption(Contact.Options.PREEMPTIVE_GRANT);
        final int from = rig.glue().calls.size();
        rig.emit("subscriptionRequest", "{\"from\":\"bob@example.org\",\"status\":\"\"}");
        assertEquals(List.of("approveSubscription bob@example.org"), rig.callsAfter(from));
        assertFalse(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
    }

    @Test
    public void subscriptionRequestFromBlockedIsIgnored() throws Exception {
        rig.connection.getManager(BlockingManager.class).setBlocklist(List.of(BOB));
        rig.emit(
                "subscriptionRequest",
                "{\"from\":\"bob@example.org\",\"status\":\"x\",\"nick\":\"Bobby\"}");
        assertFalse(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
        assertNull(rig.service.find(rig.account, BOB));
        assertEquals("bob", bob().getPublicDisplayName());
    }

    @Test
    public void subscriptionRequestNickSetsPresenceName() throws Exception {
        rig.emit(
                "subscriptionRequest",
                "{\"from\":\"bob@example.org\",\"status\":\"\",\"nick\":\"Bobby\"}");
        assertEquals("Bobby", bob().getPublicDisplayName());
        assertTrue(bob().getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST));
    }

    @Test
    public void subscriptionCallsGlue() throws Exception {
        final int from = rig.glue().calls.size();
        presences().subscribe(BOB);
        presences().unsubscribe(BOB);
        presences().subscribed(BOB);
        rig.service.stopPresenceUpdatesTo(bob());
        rig.drain();
        assertEquals(
                List.of(
                        "subscribe bob@example.org",
                        "unsubscribe bob@example.org",
                        "approveSubscription bob@example.org",
                        "denySubscription bob@example.org"),
                rig.callsAfter(from));
    }

    @Test
    public void subscribeSendsDisplayNameAsNick() throws Exception {
        rig.account.setDisplayName("Alice");
        final int from = rig.glue().calls.size();
        presences().subscribe(BOB);
        rig.drain();
        assertEquals(List.of("subscribe bob@example.org nick=Alice"), rig.callsAfter(from));
    }

    @Test
    public void changeStatusSetsPresence() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(rig.app)
                .edit()
                .putBoolean(AppSettings.MANUALLY_CHANGE_PRESENCE, true)
                .commit();
        final int from = rig.glue().calls.size();
        rig.service.changeStatus(
                rig.account,
                new PresenceTemplate(Presence.Availability.DND, "in a meeting"),
                null);
        rig.drain();
        assertEquals(List.of("setPresence dnd in a meeting"), rig.callsAfter(from));
        assertEquals("in a meeting", rig.saved().getPresenceStatusMessage());
    }

    @Test
    public void shareAvailabilityOffSendsOnlineRegardlessOfStatus() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(rig.app)
                .edit()
                .putBoolean(AppSettings.MANUALLY_CHANGE_PRESENCE, true)
                .commit();
        rig.account.setShareAvailability(false);
        final int from = rig.glue().calls.size();
        rig.service.changeStatus(
                rig.account, new PresenceTemplate(Presence.Availability.AWAY, "lunch"), null);
        rig.drain();
        assertEquals(List.of("setPresence  lunch"), rig.callsAfter(from));
    }

    @Test
    public void bindPathDoesNotSetPresence() throws Exception {
        assertFalse(rig.glue().calls.toString(), rig.glue().calls.contains("setPresence  "));
    }

    private void broadcastLastActivity() {
        rig.account.setIdle(true);
    }

    private static boolean hasIdleCall(final List<String> calls) {
        return calls.stream().anyMatch(c -> c.startsWith("setIdleSince"));
    }

    @Test
    public void idleOnFirstSessionOfGlueOnly() throws Exception {
        assertFalse(rig.glue().calls.toString(), hasIdleCall(rig.glue().calls));
        broadcastLastActivity();
        rig.online();
        assertTrue(rig.glue().calls.toString(), rig.glue().calls.contains("setIdleSince 0"));
        final int from = rig.glue().calls.size();
        rig.emit("{\"state\":\"disconnected\",\"error\":{\"code\":\"net\",\"text\":\"reset\"}}");
        rig.emit("{\"state\":\"connected\"}");
        final var after = rig.callsAfter(from);
        assertFalse(after.toString(), hasIdleCall(after));
    }

    @Test
    public void backgroundSendsIdleAndForegroundEndsIt() throws Exception {
        broadcastLastActivity();
        final XmppConnectionService.OnRosterUpdate listener = () -> {};
        rig.service.setOnRosterUpdateListener(listener);
        rig.drain();
        final int from = rig.glue().calls.size();
        final long before = System.currentTimeMillis();
        rig.service.removeOnRosterUpdateListener(listener);
        rig.drain();
        final long since = rig.service.getLastActivity();
        rig.service.setOnRosterUpdateListener(listener);
        rig.drain();
        assertTrue(since >= before);
        assertEquals(List.of("setIdleSince " + since, "setIdleSince 0"), rig.callsAfter(from));
    }

    @Test
    public void backgroundIdlesOnlyTheAccountWithIdleOn() throws Exception {
        rig.account.setIdle(true);
        final var other = rig.addAccount("carol@example.org/SiproxyGo.abcd");
        other.setIdle(false);
        rig.online(other);
        final FakeGoGlue aliceGlue = rig.glues.get(0);
        final FakeGoGlue carolGlue = rig.glue();
        final XmppConnectionService.OnRosterUpdate listener = () -> {};
        rig.service.setOnRosterUpdateListener(listener);
        rig.drain();
        final int fromAlice = aliceGlue.calls.size();
        final int fromCarol = carolGlue.calls.size();
        rig.service.removeOnRosterUpdateListener(listener);
        rig.drain();
        rig.drain(other.getXmppConnection());
        assertTrue(hasIdleCall(rig.callsAfterFor(aliceGlue, fromAlice)));
        assertFalse(hasIdleCall(rig.callsAfterFor(carolGlue, fromCarol)));
    }
}
