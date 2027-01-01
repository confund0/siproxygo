package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Contact;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.RosterManager;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RosterHandlerTest {

    private static final Jid BOB = Jid.of("bob@example.org");
    private static final Jid CAROL = Jid.of("carol@example.org");

    private Rig rig;
    private XmppConnectionService.OnRosterUpdate rosterListener;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private RosterManager roster() {
        return rig.connection.getManager(RosterManager.class);
    }

    private Contact saved(final Jid jid) {
        return rig.service.databaseBackend.readRoster(rig.account).get(jid);
    }

    @Test
    public void rosterSetsContactsAndRows() throws Exception {
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"Bob\",\"groups\":[\"Friends\"],"
                        + "\"subscription\":\"both\",\"ask\":false},"
                        + "{\"jid\":\"carol@example.org\",\"name\":\"\",\"groups\":[],"
                        + "\"subscription\":\"none\",\"ask\":true}]}");
        final var bob = roster().getContact(BOB);
        assertTrue(bob.getOption(Contact.Options.IN_ROSTER));
        assertTrue(bob.getOption(Contact.Options.TO));
        assertTrue(bob.getOption(Contact.Options.FROM));
        assertFalse(bob.getOption(Contact.Options.ASKING));
        assertEquals("Bob", bob.getServerName());
        assertEquals(List.of("Friends"), List.copyOf(bob.getGroups()));
        final var carol = roster().getContact(CAROL);
        assertTrue(carol.getOption(Contact.Options.IN_ROSTER));
        assertFalse(carol.getOption(Contact.Options.TO));
        assertTrue(carol.getOption(Contact.Options.ASKING));
        assertNull(carol.getServerName());

        Rig.waitFor(() -> saved(BOB) != null && saved(CAROL) != null);
        assertEquals("Bob", saved(BOB).getServerName());
        assertTrue(saved(BOB).getOption(Contact.Options.FROM));
        assertTrue(saved(CAROL).getOption(Contact.Options.ASKING));
    }

    @Test
    public void rosterFiresRosterUi() throws Exception {
        final int[] fired = new int[1];
        rosterListener = () -> fired[0]++;
        rig.service.setOnRosterUpdateListener(rosterListener);
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"\",\"groups\":[],"
                        + "\"subscription\":\"none\",\"ask\":false}]}");
        assertTrue(fired[0] > 0);
    }

    @Test
    public void rosterDropsContactsNotInIt() throws Exception {
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"\",\"groups\":[],"
                        + "\"subscription\":\"to\",\"ask\":false}]}");
        Rig.waitFor(() -> saved(BOB) != null);
        rig.emit("roster", "{\"items\":[]}");
        assertFalse(roster().getContact(BOB).getOption(Contact.Options.IN_ROSTER));
        Rig.waitFor(() -> saved(BOB) == null);
    }

    @Test
    public void rosterBadJidItemSkippedGoodItemsApply() throws Exception {
        rig.emit(
                "roster",
                "{\"items\":[{\"jid\":\"bob@example.org\",\"name\":\"Bob\",\"groups\":[],"
                        + "\"subscription\":\"to\",\"ask\":false},"
                        + "{\"jid\":\"not a jid@@\",\"name\":\"Bad\",\"groups\":[],"
                        + "\"subscription\":\"to\",\"ask\":false}]}");
        final var bob = roster().getContact(BOB);
        assertTrue(bob.getOption(Contact.Options.IN_ROSTER));
        assertTrue(Rig.log().contains("event=glue_roster_item_bad"));
    }

    @Test
    public void rosterChangedBadJidLeavesRosterUnchanged() throws Exception {
        rig.emit(
                "rosterChanged",
                "{\"item\":{\"jid\":\"bob@example.org\",\"name\":\"Bobby\",\"groups\":[],"
                        + "\"subscription\":\"to\",\"ask\":true},\"removed\":false}");
        final var bob = roster().getContact(BOB);
        assertTrue(bob.getOption(Contact.Options.ASKING));
        rig.emit(
                "rosterChanged",
                "{\"item\":{\"jid\":\"not a jid@@\",\"name\":\"Bad\",\"groups\":[],"
                        + "\"subscription\":\"none\",\"ask\":false},\"removed\":true}");
        assertTrue(bob.getOption(Contact.Options.IN_ROSTER));
        assertTrue(bob.getOption(Contact.Options.ASKING));
        assertTrue(Rig.log().contains("event=glue_roster_item_bad"));
    }

    @Test
    public void rosterChangedAddsAndRemoves() throws Exception {
        rig.emit(
                "rosterChanged",
                "{\"item\":{\"jid\":\"bob@example.org\",\"name\":\"Bobby\",\"groups\":[],"
                        + "\"subscription\":\"from\",\"ask\":false},\"removed\":false}");
        final var bob = roster().getContact(BOB);
        assertTrue(bob.getOption(Contact.Options.IN_ROSTER));
        assertTrue(bob.getOption(Contact.Options.FROM));
        assertFalse(bob.getOption(Contact.Options.TO));
        assertEquals("Bobby", bob.getServerName());
        Rig.waitFor(() -> saved(BOB) != null);

        bob.setOption(Contact.Options.DIRTY_DELETE);
        rig.emit(
                "rosterChanged",
                "{\"item\":{\"jid\":\"bob@example.org\",\"name\":\"\",\"groups\":[],"
                        + "\"subscription\":\"none\",\"ask\":false},\"removed\":true}");
        assertFalse(bob.getOption(Contact.Options.IN_ROSTER));
        assertFalse(bob.getOption(Contact.Options.DIRTY_DELETE));
        Rig.waitFor(() -> saved(BOB) == null);
    }

    @Test
    public void rosterChangedClearsDirtyPush() throws Exception {
        final var bob = roster().getContact(BOB);
        bob.setServerName("Local");
        bob.setOption(Contact.Options.DIRTY_PUSH);
        rig.emit(
                "rosterChanged",
                "{\"item\":{\"jid\":\"bob@example.org\",\"name\":\"Server\",\"groups\":[],"
                        + "\"subscription\":\"none\",\"ask\":true},\"removed\":false}");
        assertEquals("Local", bob.getServerName());
        assertFalse(bob.getOption(Contact.Options.DIRTY_PUSH));
        assertTrue(bob.getOption(Contact.Options.IN_ROSTER));
    }

    @Test
    public void addRosterItemCallsGlue() throws Exception {
        final int from = rig.glue().calls.size();
        final var bob = roster().getContact(BOB);
        bob.setServerName("Bob");
        bob.setGroups(List.of("Friends"));
        rig.service.createContact(bob, null);
        rig.drain();
        assertEquals(
                List.of(
                        "setRosterItem bob@example.org Bob [\"Friends\"]",
                        "subscribe bob@example.org"),
                rig.callsAfter(from));
        assertTrue(bob.getOption(Contact.Options.DIRTY_PUSH));
    }

    @Test
    public void addRosterItemApprovesPendingRequest() throws Exception {
        final int from = rig.glue().calls.size();
        final var bob = roster().getContact(BOB);
        bob.setOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST);
        bob.setOption(Contact.Options.PREEMPTIVE_GRANT);
        roster().addRosterItem(bob, null);
        rig.drain();
        assertEquals(
                List.of("setRosterItem bob@example.org  []", "approveSubscription bob@example.org"),
                rig.callsAfter(from));
    }

    @Test
    public void deleteRosterItemCallsGlue() throws Exception {
        final int from = rig.glue().calls.size();
        final var bob = roster().getContact(BOB);
        rig.service.deleteContactOnServer(bob);
        rig.drain();
        assertEquals(List.of("removeRosterItem bob@example.org"), rig.callsAfter(from));
        assertTrue(bob.getOption(Contact.Options.DIRTY_DELETE));
    }

    @Test
    public void dirtyContactsResentOnNewSession() throws Exception {
        roster().getContact(BOB).setOption(Contact.Options.DIRTY_PUSH);
        roster().getContact(CAROL).setOption(Contact.Options.DIRTY_DELETE);
        rig.online();
        final var calls = rig.glue().calls;
        assertTrue(calls.toString(), calls.contains("setRosterItem bob@example.org  []"));
        assertTrue(calls.toString(), calls.contains("removeRosterItem carol@example.org"));
    }
}
