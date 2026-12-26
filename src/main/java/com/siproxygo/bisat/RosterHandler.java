package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.RosterManager;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class RosterHandler {

    private final Account account;
    private final XmppConnection connection;

    public RosterHandler(final Account account, final XmppConnection connection) {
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
        final var roster = connection.getManager(RosterManager.class);
        if (kind.equals("roster")) {
            final JSONArray items = event.optJSONArray("items");
            final List<RosterManager.Entry> entries = new ArrayList<>();
            for (int i = 0; items != null && i < items.length(); i++) {
                final var entry = entry(items.optJSONObject(i));
                if (entry != null) {
                    entries.add(entry);
                }
            }
            BisatLog.d("glue_event", "kind", kind, "account", jid(), "items", entries.size());
            roster.setRosterItems(entries);
        } else {
            final var entry = entry(event.optJSONObject("item"));
            final boolean removed = event.optBoolean("removed");
            BisatLog.d("glue_event", "kind", kind, "account", jid(), "removed", removed);
            if (entry != null) {
                roster.modifyRosterItem(entry, removed);
            }
        }
    }

    private RosterManager.Entry entry(final JSONObject item) {
        final Jid address = item == null ? null : EventPipe.jidOrNull(item.optString("jid"));
        if (address == null) {
            BisatLog.w("glue_roster_item_bad", "account", jid());
            return null;
        }
        final List<String> groups = new ArrayList<>();
        final JSONArray array = item.optJSONArray("groups");
        for (int i = 0; array != null && i < array.length(); i++) {
            groups.add(array.optString(i));
        }
        return new RosterManager.Entry(
                address.asBareJid(),
                Strings.emptyToNull(item.optString("name")),
                groups,
                item.optString("subscription", "none"),
                item.optBoolean("ask"));
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
