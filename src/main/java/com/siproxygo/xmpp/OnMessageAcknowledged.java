package com.siproxygo.xmpp;

import com.siproxygo.entities.Account;

public interface OnMessageAcknowledged {
    boolean onMessageAcknowledged(Account account, Jid to, String id);
}
