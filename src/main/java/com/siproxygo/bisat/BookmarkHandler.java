package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.BookmarkManager;
import java.util.Collections;
import org.json.JSONException;
import org.json.JSONObject;

public final class BookmarkHandler {

    private final XmppConnectionService service;
    private final Account account;
    private final XmppConnection connection;

    public BookmarkHandler(
            final XmppConnectionService service,
            final Account account,
            final XmppConnection connection) {
        this.service = service;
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
        final var manager = connection.getManager(BookmarkManager.class);
        final boolean removed = event.optBoolean("removed");
        final boolean all = event.optBoolean("all");
        final JSONObject item = event.optJSONObject("bookmark");
        final String room = item == null ? "" : item.optString("room");
        BisatLog.d(
                "glue_event",
                "kind",
                kind,
                "account",
                jid(),
                "room",
                room,
                "removed",
                removed,
                "all",
                all);
        if (all) {
            final var previous = manager.getBookmarkAddresses();
            manager.setBookmarks(Collections.emptyMap());
            for (final Jid address : previous) {
                manager.processDeletedBookmark(address);
            }
            return;
        }
        if (removed) {
            final Jid address = EventPipe.jidOrNull(room);
            if (address == null || address.isFullJid()) {
                BisatLog.w("glue_event_bad", "kind", kind, "account", jid());
                return;
            }
            manager.removeBookmark(address);
            manager.processDeletedBookmark(address);
            service.updateConversationUi();
            return;
        }
        final var bookmark = item == null ? null : BookmarkJson.toBookmark(account, item);
        if (bookmark == null) {
            BisatLog.w("glue_event_bad", "kind", kind, "account", jid());
            return;
        }
        manager.putBookmark(bookmark);
        manager.processModifiedBookmark(bookmark, true);
        service.updateConversationUi();
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
