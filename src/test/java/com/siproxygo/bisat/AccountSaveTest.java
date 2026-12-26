package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Account;
import com.siproxygo.ui.AccountActivity;
import com.siproxygo.ui.AccountDraft;
import com.siproxygo.ui.AccountDraft.Field;
import com.siproxygo.ui.AccountDraft.Key;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AccountSaveTest {

    private Field save(final Rig rig, final AccountDraft draft) {
        try {
            return AccountActivity.save(rig.service, rig.account, draft);
        } catch (final IllegalStateException e) {
            assertEquals("Application is not Conversations", e.getMessage());
            return Field.NONE;
        }
    }

    private Field save(final Rig rig, final Key key, final Object value) {
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(key, value);
        return save(rig, draft);
    }

    @Test
    public void offDisablesAndDoesNotConnect() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        save(rig, Key.ENABLED, false);
        assertTrue(rig.account.isOptionSet(Account.OPTION_DISABLED));
        assertFalse(rig.account.isConnectionEnabled());
        assertTrue(rig.saved().isOptionSet(Account.OPTION_DISABLED));
    }

    @Test
    public void onClearsDisabled() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setOption(Account.OPTION_SOFT_DISABLED, true);
        save(rig, Key.ENABLED, false);
        save(rig, Key.ENABLED, true);
        assertFalse(rig.account.isOptionSet(Account.OPTION_DISABLED));
        assertFalse(rig.account.isOptionSet(Account.OPTION_SOFT_DISABLED));
        assertFalse(rig.saved().isOptionSet(Account.OPTION_DISABLED));
        assertFalse(rig.saved().isOptionSet(Account.OPTION_SOFT_DISABLED));
    }

    @Test
    public void savesHostPortAndProxy() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(Key.HOST, "xmpp.example.org");
        draft.set(Key.PORT, "5223");
        draft.set(Key.PROXY_TYPE, "socks5");
        draft.set(Key.PROXY_HOST, "127.0.0.1");
        draft.set(Key.PROXY_PORT, "9050");
        assertEquals(Field.NONE, save(rig, draft));
        final var saved = rig.saved();
        assertEquals("xmpp.example.org", saved.getHostname());
        assertEquals(5223, saved.getPort());
        assertEquals("socks5", saved.getProxyType());
        assertEquals("127.0.0.1", saved.getProxyHost());
        assertEquals(9050, saved.getProxyPort());
    }

    @Test
    public void proxyTypeNoneClearsProxyFields() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setProxyType("http");
        rig.account.setProxyHost("h");
        rig.account.setProxyPort(8118);
        assertEquals(Field.NONE, save(rig, Key.PROXY_TYPE, ""));
        final var saved = rig.saved();
        assertEquals("", saved.getProxyType());
        assertEquals("", saved.getProxyHost());
        assertEquals(0, saved.getProxyPort());
    }

    @Test
    public void proxySocks5WithNoHostIsRefused() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(Key.PROXY_TYPE, "socks5");
        draft.set(Key.PROXY_PORT, "9050");
        assertEquals(Field.PROXY_HOST, save(rig, draft));
        assertFalse("socks5".equals(rig.saved().getProxyType()));
    }

    @Test
    public void invalidPortIsRefused() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(Key.HOST, "xmpp.example.org");
        draft.set(Key.PORT, "999999");
        assertEquals(Field.PORT, save(rig, draft));
        assertEquals("", rig.saved().getHostname());
    }
}
