package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.PresenceManager;
import org.json.JSONException;
import org.json.JSONObject;

public final class PresenceHandler {

    private final Account account;
    private final XmppConnection connection;

    public PresenceHandler(final Account account, final XmppConnection connection) {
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
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            BisatLog.w("glue_presence_from_bad", "kind", kind, "account", jid());
            return;
        }
        final var presences = connection.getManager(PresenceManager.class);
        switch (kind) {
            case "presence" -> {
                final boolean available = event.optBoolean("available");
                final String show = event.optString("show");
                final long since = event.optLong("since");
                BisatLog.d(
                        "glue_event",
                        "kind",
                        kind,
                        "account",
                        jid(),
                        "from",
                        from,
                        "available",
                        available,
                        "show",
                        show,
                        "since",
                        since);
                presences.handlePresence(
                        from, available, show, event.optString("status"), since);
            }
            case "subscriptionRequest" -> {
                BisatLog.d("glue_event", "kind", kind, "account", jid(), "from", from);
                presences.handleSubscriptionRequest(
                        from.asBareJid(), event.optString("status"), event.optString("nick"));
            }
            default ->
                    BisatLog.d(
                            "glue_event",
                            "kind",
                            kind,
                            "account",
                            jid(),
                            "from",
                            from,
                            "error",
                            GlueError.of(event));
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
