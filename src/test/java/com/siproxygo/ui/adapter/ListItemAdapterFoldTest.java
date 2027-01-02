package com.siproxygo.ui.adapter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import java.util.Collections;
import java.util.Set;
import org.junit.Test;

public class ListItemAdapterFoldTest {

    private static Account account(final String local) {
        return new Account(Jid.of(local + "@example.com"), "pw");
    }

    @Test
    public void noSoleUnfold_unfoldedUnlessFolded() {
        final Account a = account("a");
        final Account b = account("b");
        final Set<String> folded = Set.of(b.getUuid());
        assertTrue(ListItemAdapter.isUnfolded(a, folded, null));
        assertFalse(ListItemAdapter.isUnfolded(b, folded, null));
    }

    @Test
    public void soleUnfoldedAccount_onlyThatAccountUnfolded() {
        final Account a = account("a");
        final Account b = account("b");
        assertTrue(ListItemAdapter.isUnfolded(a, Collections.emptySet(), a.getUuid()));
        assertFalse(ListItemAdapter.isUnfolded(b, Collections.emptySet(), a.getUuid()));
    }
}
