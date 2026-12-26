package com.siproxygo.xmpp.manager;

import android.content.Context;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.android.xmpp.model.data.Data;

public class PepManager extends AbstractManager {

    public PepManager(Context context, XmppConnection connection) {
        super(context, connection);
    }

    public ListenableFuture<Void> delete(final String node) {
        final var future = pubSubManager().delete(pepService(), node);
        return Futures.transform(future, iq -> null, MoreExecutors.directExecutor());
    }

    public ListenableFuture<Data> getNodeConfiguration(final String node) {
        return pubSubManager().getNodeConfiguration(pepService(), node);
    }

    public boolean isAvailable() {
        return true;
    }

    private PubSubManager pubSubManager() {
        return getManager(PubSubManager.class);
    }

    private Jid pepService() {
        return this.getAccount().getJid().asBareJid();
    }
}
