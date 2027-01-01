package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.MessageDisplayedSynchronizationManager;
import org.json.JSONObject;

public final class MdsHandler {

    private final Account account;
    private final XmppConnection connection;

    public MdsHandler(final Account account, final XmppConnection connection) {
        this.account = account;
        this.connection = connection;
    }

    public void handle(final String kind, final String json) {
        final JSONObject event = EventPipe.parse(kind, json, account.getJid().asBareJid());
        if (event == null) {
            return;
        }
        connection
                .getManager(MessageDisplayedSynchronizationManager.class)
                .apply(event.optString("chat"), event.optString("stanzaId"));
    }
}
