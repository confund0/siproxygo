package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.siproxygo.xmpp.Jid;
import org.junit.Test;

public class CreateAccountActivityTest {

    @Test
    public void bareDomainIsAServerName() {
        assertTrue(CreateAccountActivity.isServerDomain("yax.im"));
    }

    @Test
    public void anAddressIsNotAServerName() {
        assertFalse(CreateAccountActivity.isServerDomain("user@yax.im"));
    }

    @Test
    public void aResourceIsNotAServerName() {
        assertFalse(CreateAccountActivity.isServerDomain("yax.im/res"));
    }

    @Test
    public void emptyIsNotAServerName() {
        assertFalse(CreateAccountActivity.isServerDomain(""));
    }

    @Test
    public void notADomainIsNotAServerName() {
        assertFalse(CreateAccountActivity.isServerDomain("not a domain"));
    }

    @Test
    public void accountJidIsUsernameAtDomain() {
        assertEquals(
                Jid.of("alice@yax.im"), CreateAccountActivity.accountJid("alice", "yax.im"));
    }
}
