package com.siproxygo.ui.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Role;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.entities.MucOptions.User;
import com.siproxygo.persistance.DatabaseBackend;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import java.util.Collections;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MucAccessRulesTest {

    private static User user(final Affiliation affiliation, final Role role) {
        return user(affiliation, role, true);
    }

    private static User user(
            final Affiliation affiliation, final Role role, final boolean hasRealJid) {
        final Application app = RuntimeEnvironment.getApplication();
        final XmppConnectionService service =
                Robolectric.buildService(XmppConnectionService.class).get();
        service.databaseBackend = DatabaseBackend.getInstance(app);
        final Account account = new Account(Jid.of("self@example.com"), "secret");
        final XmppConnection connection = new XmppConnection(account, service);
        account.setXmppConnection(connection);
        final Conversation conversation =
                new Conversation(
                        "room", account, Jid.of("room@conference.example.com"), Conversation.MODE_MULTI);
        final MucOptions options = new MucOptions(conversation);
        final Jid jid = Jid.of("user@example.com/nick");
        final Jid realJid = hasRealJid ? jid.asBareJid() : null;
        return new User(options, jid, realJid, null, role, affiliation, Collections.emptySet());
    }

    @Test
    public void ownerSetsAllFourAffiliationsOnAnyoneButSelf() {
        final User self = user(Affiliation.OWNER, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertEquals(
                Set.of(Affiliation.OWNER, Affiliation.ADMIN, Affiliation.MEMBER, Affiliation.NONE),
                MucAccessRules.settableAffiliations(self, target));
    }

    @Test
    public void adminSetsMemberAndNoneBelowAdminOnly() {
        final User self = user(Affiliation.ADMIN, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertEquals(
                Set.of(Affiliation.MEMBER, Affiliation.NONE),
                MucAccessRules.settableAffiliations(self, target));
    }

    @Test
    public void adminMaySetNothingOnAnotherAdmin() {
        final User self = user(Affiliation.ADMIN, Role.MODERATOR);
        final User target = user(Affiliation.ADMIN, Role.MODERATOR);
        assertEquals(Set.of(), MucAccessRules.settableAffiliations(self, target));
    }

    @Test
    public void memberMaySetNoAffiliation() {
        final User self = user(Affiliation.MEMBER, Role.PARTICIPANT);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertEquals(Set.of(), MucAccessRules.settableAffiliations(self, target));
    }

    @Test
    public void adminSetsModeratorBelowAdminOnly() {
        final User self = user(Affiliation.ADMIN, Role.PARTICIPANT);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertEquals(Set.of(Role.MODERATOR), MucAccessRules.settableRoles(self, target));
    }

    @Test
    public void adminMaySetNoRoleOnAnotherAdmin() {
        final User self = user(Affiliation.ADMIN, Role.MODERATOR);
        final User target = user(Affiliation.ADMIN, Role.MODERATOR);
        assertEquals(Set.of(), MucAccessRules.settableRoles(self, target));
    }

    @Test
    public void moderatorSetsParticipantAndVisitorOnNonModerator() {
        final User self = user(Affiliation.MEMBER, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertEquals(
                Set.of(Role.PARTICIPANT, Role.VISITOR),
                MucAccessRules.settableRoles(self, target));
    }

    @Test
    public void moderatorMaySetNoRoleOnAnotherModerator() {
        final User self = user(Affiliation.MEMBER, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.MODERATOR);
        assertEquals(Set.of(), MucAccessRules.settableRoles(self, target));
    }

    @Test
    public void participantMaySetNoRole() {
        final User self = user(Affiliation.MEMBER, Role.PARTICIPANT);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertEquals(Set.of(), MucAccessRules.settableRoles(self, target));
    }

    @Test
    public void ownerModeratorMayDoBoth() {
        final User self = user(Affiliation.OWNER, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertEquals(
                Set.of(Role.MODERATOR, Role.PARTICIPANT, Role.VISITOR),
                MucAccessRules.settableRoles(self, target));
    }

    @Test
    public void moderatorMayKickParticipantInRoom() {
        final User self = user(Affiliation.MEMBER, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertTrue(MucAccessRules.mayKick(self, target));
    }

    @Test
    public void moderatorMayNotKickAlreadyGone() {
        final User self = user(Affiliation.MEMBER, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.NONE);
        assertFalse(MucAccessRules.mayKick(self, target));
    }

    @Test
    public void moderatorMayNotKickAdmin() {
        final User self = user(Affiliation.MEMBER, Role.MODERATOR);
        final User target = user(Affiliation.ADMIN, Role.MODERATOR);
        assertFalse(MucAccessRules.mayKick(self, target));
    }

    @Test
    public void participantMayNotKick() {
        final User self = user(Affiliation.MEMBER, Role.PARTICIPANT);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertFalse(MucAccessRules.mayKick(self, target));
    }

    @Test
    public void adminMayBanBelowWithRealJid() {
        final User self = user(Affiliation.ADMIN, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT);
        assertTrue(MucAccessRules.mayBan(self, target));
    }

    @Test
    public void ownerMayBanAnyoneWithRealJid() {
        final User self = user(Affiliation.OWNER, Role.MODERATOR);
        final User target = user(Affiliation.ADMIN, Role.MODERATOR);
        assertTrue(MucAccessRules.mayBan(self, target));
    }

    @Test
    public void adminMayNotBanAnotherAdmin() {
        final User self = user(Affiliation.ADMIN, Role.MODERATOR);
        final User target = user(Affiliation.ADMIN, Role.MODERATOR);
        assertFalse(MucAccessRules.mayBan(self, target));
    }

    @Test
    public void adminMayNotBanWithoutRealJid() {
        final User self = user(Affiliation.ADMIN, Role.MODERATOR);
        final User target = user(Affiliation.MEMBER, Role.PARTICIPANT, false);
        assertFalse(MucAccessRules.mayBan(self, target));
    }
}
