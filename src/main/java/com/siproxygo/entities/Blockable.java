package com.siproxygo.entities;

import androidx.annotation.NonNull;
import com.siproxygo.xmpp.Jid;

public interface Blockable {
    boolean isBlocked();

    boolean isDomainBlocked();

    @NonNull
    Jid getBlockedAddress();

    Jid getAddress();

    Account getAccount();
}
