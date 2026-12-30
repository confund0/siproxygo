package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Account;
import com.siproxygo.ui.AccountDraft.Field;
import com.siproxygo.ui.AccountDraft.Key;
import com.siproxygo.xmpp.Jid;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AccountDraftTest {

    private Account account() {
        return new Account(Jid.of("alice@example.org"), "pw");
    }

    @Test
    public void changeIsPerTab() {
        final AccountDraft draft = new AccountDraft(account());
        assertFalse(draft.isChanged());
        draft.set(Key.HOST, "xmpp.example.org");
        assertTrue(draft.isChanged(AccountActivity.CONNECTION_TAB));
        assertFalse(draft.isChanged(AccountActivity.BASIC_TAB));
        assertTrue(draft.isChanged());
        draft.set(Key.HOST, "");
        assertFalse(draft.isChanged());
    }

    @Test
    public void undoOfOneTabKeepsTheOther() {
        final AccountDraft draft = new AccountDraft(account());
        draft.set(Key.ENABLED, false);
        draft.set(Key.PORT, "5223");
        draft.undo(AccountActivity.CONNECTION_TAB);
        assertFalse(draft.isChanged(AccountActivity.CONNECTION_TAB));
        assertEquals("5222", draft.text(Key.PORT));
        assertTrue(draft.isChanged(AccountActivity.BASIC_TAB));
        assertFalse(draft.flag(Key.ENABLED));
    }

    @Test
    public void applyWritesOnlyChangedValues() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        account.setHostname("other.example.org");
        account.setIdle(true);
        draft.set(Key.PORT, "5223");
        draft.set(Key.RECEIPTS, false);
        assertEquals(Field.NONE, draft.applyTo(account));
        assertEquals(5223, account.getPort());
        assertFalse(account.isReceiptsOn());
        assertEquals("other.example.org", account.getHostname());
        assertTrue(account.isIdleOn());
        assertEquals("pw", account.getPassword());
    }

    @Test
    public void emptyPasswordIsNotWritten() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.PASSWORD, "new");
        draft.set(Key.PASSWORD, "");
        draft.applyTo(account);
        assertEquals("pw", account.getPassword());
        draft.set(Key.PASSWORD, "new");
        draft.applyTo(account);
        assertEquals("new", account.getPassword());
    }

    @Test
    public void blankNicknameClearsIt() {
        final Account account = account();
        account.setDisplayName("Alice");
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.NICKNAME, "");
        draft.applyTo(account);
        assertEquals(null, account.getDisplayName());
    }

    @Test
    public void changedNicknameIsWritten() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.NICKNAME, "Alice");
        draft.applyTo(account);
        assertEquals("Alice", account.getDisplayName());
    }

    @Test
    public void onlyNicknameChangedIsTrueForJustTheNickname() {
        final AccountDraft draft = new AccountDraft(account());
        assertFalse(draft.onlyNicknameChanged());
        draft.set(Key.NICKNAME, "Alice");
        assertTrue(draft.onlyNicknameChanged());
        draft.set(Key.PORT, "5223");
        assertFalse(draft.onlyNicknameChanged());
    }

    @Test
    public void proxyWithNoHostFailsAndWritesNothing() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.ENABLED, false);
        draft.set(Key.PROXY_TYPE, "socks5");
        draft.set(Key.PROXY_PORT, "9050");
        assertEquals(Field.PROXY_HOST, draft.applyTo(account));
        assertEquals(Field.PROXY_HOST, draft.error());
        assertEquals("", account.getProxyType() == null ? "" : account.getProxyType());
        assertTrue(account.isEnabled());
    }

    @Test
    public void followUpdatesUnchangedAndKeepsChanged() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.HOST, "mine.example.org");
        account.setOption(Account.OPTION_DISABLED, true);
        account.setHostname("other.example.org");
        draft.follow(account);
        assertFalse(draft.flag(Key.ENABLED));
        assertFalse(draft.isChanged(AccountActivity.BASIC_TAB));
        assertEquals("mine.example.org", draft.text(Key.HOST));
        assertTrue(draft.isChanged(AccountActivity.CONNECTION_TAB));
        draft.undo(AccountActivity.CONNECTION_TAB);
        assertEquals("other.example.org", draft.text(Key.HOST));
    }

    @Test
    public void featuresAndPrivacyChangesAreTwoTabsUndoKeepsTheOther() {
        final AccountDraft draft = new AccountDraft(account());
        draft.set(Key.CALLS, false);
        draft.set(Key.RECEIPTS, false);
        assertTrue(draft.isChanged(AccountActivity.FEATURES_TAB));
        assertTrue(draft.isChanged(AccountActivity.PRIVACY_TAB));
        draft.undo(AccountActivity.FEATURES_TAB);
        assertFalse(draft.isChanged(AccountActivity.FEATURES_TAB));
        assertTrue(draft.isChanged(AccountActivity.PRIVACY_TAB));
        assertFalse(draft.flag(Key.RECEIPTS));
    }

    @Test
    public void orbotCheckboxFillsAndClearsTheProxy() {
        final AccountDraft draft = new AccountDraft(account());
        assertFalse(draft.isOrbotProxy());
        draft.setOrbotProxy(true);
        assertTrue(draft.isOrbotProxy());
        assertEquals("socks5", draft.text(Key.PROXY_TYPE));
        assertEquals("127.0.0.1", draft.text(Key.PROXY_HOST));
        assertEquals("9050", draft.text(Key.PROXY_PORT));
        draft.set(Key.PROXY_HOST, "other.example.org");
        assertFalse(draft.isOrbotProxy());
        draft.setOrbotProxy(false);
        assertEquals("", draft.text(Key.PROXY_TYPE));
    }

    @Test
    public void srvOverrideCheckboxIsDerivedFromHost() {
        final AccountDraft draft = new AccountDraft(account());
        assertFalse(draft.hasHostOverride());
        draft.set(Key.HOST, "xmpp.example.org");
        assertTrue(draft.hasHostOverride());
        draft.clearHostOverride();
        assertFalse(draft.hasHostOverride());
        assertEquals("", draft.text(Key.HOST));
        assertEquals("5222", draft.text(Key.PORT));
    }

    @Test
    public void clientCertChangeIsAppliedAndRemoveClears() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        assertEquals("", draft.text(Key.CLIENT_CERT));
        draft.set(Key.CLIENT_CERT, "my-alias");
        assertTrue(draft.isChanged(AccountActivity.SECURITY_TAB));
        draft.undo(AccountActivity.SECURITY_TAB);
        assertEquals("", draft.text(Key.CLIENT_CERT));
        draft.set(Key.CLIENT_CERT, "my-alias");
        draft.applyTo(account);
        assertEquals("my-alias", account.getPrivateKeyAlias());
        draft.follow(account);
        draft.set(Key.CLIENT_CERT, "");
        draft.applyTo(account);
        assertEquals(null, account.getPrivateKeyAlias());
    }

    @Test
    public void invalidPortFails() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.PORT, "999999");
        assertEquals(Field.PORT, draft.applyTo(account));
        assertEquals(5222, account.getPort());
    }

    @Test
    public void jidChangeIsApplied() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.JID, "newname@example.org");
        assertEquals(Field.NONE, draft.applyTo(account));
        assertEquals(Jid.of("newname@example.org"), account.getJid());
    }

    @Test
    public void invalidJidFailsAndWritesNothing() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.JID, "not a jid");
        assertEquals(Field.JID, draft.applyTo(account));
        assertEquals(Field.JID, draft.error());
        assertEquals(Jid.of("alice@example.org"), account.getJid());
    }

    @Test
    public void jidWithNoLocalPartFailsAndWritesNothing() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.JID, "example.org");
        assertEquals(Field.JID, draft.applyTo(account));
        assertEquals(Jid.of("alice@example.org"), account.getJid());
    }

    @Test
    public void undoOfBasicTabClearsTheJidError() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.JID, "not a jid");
        draft.applyTo(account);
        assertEquals(Field.JID, draft.error());
        draft.undo(AccountActivity.BASIC_TAB);
        assertEquals(Field.NONE, draft.error());
    }

    @Test
    public void undoOfBasicTabKeepsAConnectionError() {
        final Account account = account();
        final AccountDraft draft = new AccountDraft(account);
        draft.set(Key.PORT, "99999");
        draft.applyTo(account);
        assertEquals(Field.PORT, draft.error());
        draft.undo(AccountActivity.BASIC_TAB);
        assertEquals(Field.PORT, draft.error());
    }
}
