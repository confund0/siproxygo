package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.OnUpdateBlocklist;
import com.siproxygo.xmpp.manager.BlockingManager;
import com.siproxygo.xmpp.manager.RosterManager;
import java.util.List;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BlockingHandlerTest {

    private static final Jid SPAM = Jid.of("spam@example.org");
    private static final Jid EVIL = Jid.of("evil.example");

    private Rig rig;
    private OnUpdateBlocklist blocklistListener;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private BlockingManager blocking() {
        return rig.connection.getManager(BlockingManager.class);
    }

    @Test
    public void blocklistReplacesListAndArchivesChats() throws Exception {
        blocking().setBlocklist(List.of(Jid.of("old@example.org")));
        final var chat = rig.service.findOrCreateConversation(rig.account, SPAM, false, false);
        rig.emit("blocklist", "{\"jids\":[\"spam@example.org\",\"evil.example\"]}");
        assertEquals(Set.of(SPAM, EVIL), blocking().getBlocklist());
        assertTrue(blocking().isBlocked(Jid.of("anyone@evil.example")));
        assertFalse(rig.service.getConversations().contains(chat));
    }

    @Test
    public void blocklistChangedBlocksAndUnblocks() throws Exception {
        rig.emit("blocklistChanged", "{\"jids\":[\"spam@example.org\"],\"blocked\":true,\"all\":false}");
        rig.emit("blocklistChanged", "{\"jids\":[\"evil.example\"],\"blocked\":true,\"all\":false}");
        assertEquals(Set.of(SPAM, EVIL), blocking().getBlocklist());
        rig.emit("blocklistChanged", "{\"jids\":[\"spam@example.org\"],\"blocked\":false,\"all\":false}");
        assertEquals(Set.of(EVIL), blocking().getBlocklist());
        rig.emit("blocklistChanged", "{\"jids\":[],\"blocked\":false,\"all\":true}");
        assertTrue(blocking().getBlocklist().isEmpty());
    }

    @Test
    public void blocklistChangedFiresBlocklistUi() throws Exception {
        final int[] fired = new int[1];
        blocklistListener = status -> fired[0]++;
        rig.service.setOnUpdateBlocklistListener(blocklistListener);
        rig.emit("blocklistChanged", "{\"jids\":[\"spam@example.org\"],\"blocked\":true,\"all\":false}");
        assertEquals(1, fired[0]);
        rig.emit("blocklistChanged", "{\"jids\":[\"spam@example.org\"],\"blocked\":false,\"all\":false}");
        assertEquals(2, fired[0]);
    }

    @Test
    public void blockCallsGlueAndAddsOnSuccess() throws Exception {
        final int from = rig.glue().calls.size();
        final var spam = rig.connection.getManager(RosterManager.class).getContact(SPAM);
        rig.service.sendBlockRequest(spam, true, "server-msg-id");
        rig.drain();
        assertEquals(List.of("block [\"spam@example.org\"]"), rig.callsAfter(from));
        assertFalse(blocking().isBlocked(SPAM));
        rig.emit("result", "{\"id\":\"req-" + from + "\",\"op\":\"Block\"}");
        assertTrue(blocking().isBlocked(SPAM));
    }

    @Test
    public void blockFailureLeavesListAlone() throws Exception {
        final int from = rig.glue().calls.size();
        final var spam = rig.connection.getManager(RosterManager.class).getContact(SPAM);
        rig.service.sendBlockRequest(spam, false, null);
        rig.drain();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"Block\",\"error\":{\"code\":\"stanza\",\"condition\":\"forbidden\","
                        + "\"text\":\"forbidden\"}}");
        assertFalse(blocking().isBlocked(SPAM));
    }

    @Test
    public void unblockCallsGlueAndRemovesOnSuccess() throws Exception {
        blocking().setBlocklist(List.of(SPAM));
        final int from = rig.glue().calls.size();
        final var spam = rig.connection.getManager(RosterManager.class).getContact(SPAM);
        rig.service.sendUnblockRequest(spam);
        rig.drain();
        assertEquals(List.of("unblock [\"spam@example.org\"]"), rig.callsAfter(from));
        assertTrue(blocking().isBlocked(SPAM));
        rig.emit("result", "{\"id\":\"req-" + from + "\",\"op\":\"Unblock\"}");
        assertFalse(blocking().isBlocked(SPAM));
    }
}
