package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.AccountDraft.Field;
import com.siproxygo.ui.AccountDraft.Key;
import com.siproxygo.xmpp.Jid;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AccountActivityTest {

    @Test
    public void tabsInOrder() {
        final List<Integer> tabs = AccountActivity.tabTitleResources();
        assertEquals(
                List.of(
                        R.string.account_tab_basic,
                        R.string.account_tab_connection,
                        R.string.account_tab_security,
                        R.string.account_tab_features,
                        R.string.account_tab_privacy,
                        R.string.account_tab_server),
                tabs);
    }

    private static XmppConnectionService serviceWithAccounts(final Account... accounts)
            throws Exception {
        final XmppConnectionService service =
                Robolectric.buildService(XmppConnectionService.class).get();
        final java.lang.reflect.Field field =
                XmppConnectionService.class.getDeclaredField("accounts");
        field.setAccessible(true);
        field.set(service, List.of(accounts));
        return service;
    }

    @Test
    public void duplicateJidIsRefusedAndWritesNothing() throws Exception {
        final Account account = new Account(Jid.of("alice@example.org"), "pw");
        final Account other = new Account(Jid.of("bob@example.org"), "pw");
        final XmppConnectionService service = serviceWithAccounts(account, other);
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.JID, "bob@example.org");
        assertEquals(Field.JID_TAKEN, AccountActivity.save(service, account, draft));
        assertEquals(Field.JID_TAKEN, draft.error());
        assertEquals(Jid.of("alice@example.org"), account.getJid());
    }

    private static Field saveNew(final String address) throws Exception {
        final Account account = new Account(Jid.of("new@localhost"), "");
        final XmppConnectionService service =
                serviceWithAccounts(new Account(Jid.of("bob@example.org"), "pw"));
        final AccountDraft draft = new AccountDraft(account, true);
        assertEquals("", draft.text(Key.JID));
        draft.set(Key.JID, address);
        draft.set(Key.PASSWORD, "secret");
        final Field error = AccountActivity.save(service, account, draft);
        assertEquals(error, draft.error());
        assertEquals(Jid.of("new@localhost"), account.getJid());
        assertEquals("", account.getPassword());
        assertNull(account.getXmppConnection());
        return error;
    }

    @Test
    public void newAccountEmptyAddressIsRefused() throws Exception {
        assertEquals(Field.JID, saveNew(""));
    }

    @Test
    public void newAccountInvalidAddressIsRefused() throws Exception {
        assertEquals(Field.JID, saveNew("not an address"));
        assertEquals(Field.JID, saveNew("example.org"));
    }

    @Test
    public void newAccountTakenAddressIsRefused() throws Exception {
        assertEquals(Field.JID_TAKEN, saveNew("bob@example.org"));
    }
}
