package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Contact;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.RosterManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class NickHandlerTest {

    private static final Jid BOB = Jid.of("bob@example.org");

    private Rig rig;
    private final int[] conversationUi = new int[1];
    private final int[] accountUi = new int[1];
    private final XmppConnectionService.OnConversationUpdate conversations =
            () -> conversationUi[0]++;
    private final XmppConnectionService.OnAccountUpdate accounts = () -> accountUi[0]++;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        rig.service.setOnConversationListChangedListener(conversations);
        rig.service.setOnAccountListChangedListener(accounts);
        bob().setOption(Contact.Options.IN_ROSTER);
        bob().setOption(Contact.Options.FROM);
        bob().setOption(Contact.Options.TO);
    }

    private static String nick(final String jid, final String nick, final String source) {
        return "{\"jid\":\"" + jid + "\",\"nick\":\"" + nick + "\",\"source\":\"" + source + "\"}";
    }

    private Contact bob() {
        return rig.connection.getManager(RosterManager.class).getContact(BOB);
    }

    private Contact savedBob() {
        return rig.service.databaseBackend.readRoster(rig.account).get(BOB);
    }

    @Test
    public void ownNickSetsAndSavesDisplayName() throws Exception {
        rig.emit("nick", nick("alice@example.org", "Alice A.", "pep"));
        assertEquals("Alice A.", rig.account.getDisplayName());
        assertEquals("Alice A.", rig.saved().getDisplayName());
        assertEquals(1, accountUi[0]);
        assertEquals(1, conversationUi[0]);

        rig.emit("nick", nick("alice@example.org", "Alice A.", "pep"));
        assertEquals(1, accountUi[0]);

        rig.emit("nick", nick("alice@example.org", "", "pep"));
        assertNull(rig.account.getDisplayName());
        assertNull(rig.saved().getDisplayName());
        assertEquals(2, accountUi[0]);
    }

    @Test
    public void contactNickSetsPresenceName() throws Exception {
        rig.emit("nick", nick("bob@example.org", "Bobby", "message"));
        assertEquals("Bobby", bob().getDisplayName());
        assertEquals(1, conversationUi[0]);
        Rig.waitFor(() -> savedBob() != null && "Bobby".equals(savedBob().getPublicDisplayName()));
        assertTrue(Rig.log().contains("nick=Bobby source=message"));

        rig.emit("nick", nick("bob@example.org", "Bobby", "pep"));
        assertEquals(1, conversationUi[0]);
        assertEquals(0, accountUi[0]);
    }

    @Test
    public void emptyContactNickClears() throws Exception {
        rig.emit("nick", nick("bob@example.org", "Bobby", "pep"));
        rig.emit("nick", nick("bob@example.org", "", "pep"));
        assertEquals("bob", bob().getDisplayName());
        assertEquals(2, conversationUi[0]);
        Rig.waitFor(() -> savedBob() != null && "bob".equals(savedBob().getPublicDisplayName()));
    }

    @Test
    public void badJidIsDropped() throws Exception {
        rig.emit("nick", nick("not a jid@@", "Bobby", "pep"));
        assertEquals(0, conversationUi[0]);
        assertEquals(0, accountUi[0]);
        assertNull(rig.account.getDisplayName());
        assertTrue(Rig.log().contains("event=glue_nick_jid_bad"));
    }
}
