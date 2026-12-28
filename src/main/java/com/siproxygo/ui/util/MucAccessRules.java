package com.siproxygo.ui.util;

import com.google.common.collect.ImmutableSet;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Role;
import com.siproxygo.entities.MucOptions.User;
import java.util.Set;

public final class MucAccessRules {

    private MucAccessRules() {}

    public static Set<Affiliation> settableAffiliations(final User self, final User target) {
        if (self.getAffiliation() == Affiliation.OWNER) {
            return ImmutableSet.of(
                    Affiliation.OWNER, Affiliation.ADMIN, Affiliation.MEMBER, Affiliation.NONE);
        }
        if (self.getAffiliation() == Affiliation.ADMIN && !target.ranks(Affiliation.ADMIN)) {
            return ImmutableSet.of(Affiliation.MEMBER, Affiliation.NONE);
        }
        return ImmutableSet.of();
    }

    public static Set<Role> settableRoles(final User self, final User target) {
        final boolean targetBelowAdmin = !target.ranks(Affiliation.ADMIN);
        final ImmutableSet.Builder<Role> roles = ImmutableSet.builder();
        if (self.ranks(Affiliation.ADMIN) && targetBelowAdmin) {
            roles.add(Role.MODERATOR);
        }
        if (self.ranks(Role.MODERATOR)
                && target.getRole() != Role.MODERATOR
                && targetBelowAdmin) {
            roles.add(Role.PARTICIPANT);
            roles.add(Role.VISITOR);
        }
        return roles.build();
    }

    public static boolean mayKick(final User self, final User target) {
        return self.ranks(Role.MODERATOR)
                && target.getRole() != Role.NONE
                && !target.ranks(Affiliation.ADMIN);
    }

    public static boolean mayBan(final User self, final User target) {
        return target.getRealJid() != null
                && ((self.ranks(Affiliation.ADMIN) && self.outranks(target.getAffiliation()))
                        || self.getAffiliation() == Affiliation.OWNER);
    }
}
