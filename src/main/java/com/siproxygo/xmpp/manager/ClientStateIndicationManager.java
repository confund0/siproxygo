package com.siproxygo.xmpp.manager;

import android.content.Context;
import com.siproxygo.xmpp.XmppConnection;

public class ClientStateIndicationManager extends AbstractManager {

    public ClientStateIndicationManager(final Context context, final XmppConnection connection) {
        super(context, connection);
    }

    public boolean hasFeature() {
        return true;
    }

    public void indicateActive() {
        this.connection.setActive(true);
    }

    public void indicateInactive() {
        this.connection.setActive(false);
    }
}
