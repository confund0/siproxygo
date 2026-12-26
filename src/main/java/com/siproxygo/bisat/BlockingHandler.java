package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.BlockingManager;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class BlockingHandler {

    private final Account account;
    private final XmppConnection connection;

    public BlockingHandler(final Account account, final XmppConnection connection) {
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
        final List<Jid> addresses = new ArrayList<>();
        final JSONArray jids = event.optJSONArray("jids");
        for (int i = 0; jids != null && i < jids.length(); i++) {
            final Jid address = EventPipe.jidOrNull(jids.optString(i));
            if (address != null) {
                addresses.add(address);
            }
        }
        final var blocking = connection.getManager(BlockingManager.class);
        if (kind.equals("blocklist")) {
            BisatLog.d("glue_event", "kind", kind, "account", jid(), "jids", addresses.size());
            blocking.setBlocklist(addresses);
            return;
        }
        final boolean blocked = event.optBoolean("blocked");
        final boolean all = event.optBoolean("all");
        BisatLog.d(
                "glue_event",
                "kind",
                kind,
                "account",
                jid(),
                "jids",
                addresses.size(),
                "blocked",
                blocked,
                "all",
                all);
        if (blocked) {
            blocking.pushBlock(addresses);
        } else {
            blocking.pushUnblock(addresses, all);
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
