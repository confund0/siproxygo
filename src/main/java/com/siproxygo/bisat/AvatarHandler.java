package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.AvatarManager;
import org.json.JSONException;
import org.json.JSONObject;

public final class AvatarHandler {

    private final Account account;
    private final XmppConnection connection;

    public AvatarHandler(final Account account, final XmppConnection connection) {
        this.account = account;
        this.connection = connection;
    }

    public void handle(final String kind, final String json) {
        final JSONObject event;
        try {
            event = new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", kind, "account", jid());
            return;
        }
        final Jid from = EventPipe.jidOrNull(event.optString("jid"));
        if (from == null) {
            BisatLog.w("glue_avatar_jid_bad", "kind", kind, "account", jid());
            return;
        }
        final String hash = event.optString("hash");
        BisatLog.d(
                "glue_event",
                "kind",
                kind,
                "account",
                jid(),
                "from",
                from,
                "hash",
                hash,
                "source",
                event.optString("source"),
                "room",
                event.optBoolean("room"));
        connection.getManager(AvatarManager.class).handleAvatar(from, hash);
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
