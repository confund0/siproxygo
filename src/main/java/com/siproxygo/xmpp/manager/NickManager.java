package com.siproxygo.xmpp.manager;

import android.content.Context;
import com.google.common.base.Strings;
import com.siproxygo.xmpp.XmppConnection;

public class NickManager extends AbstractManager {

    public NickManager(final Context context, final XmppConnection connection) {
        super(context, connection);
    }

    public void publish(final String name) {
        connection.call(
                "PublishNick", glue -> glue.publishNick(Strings.nullToEmpty(name)), null);
    }
}
