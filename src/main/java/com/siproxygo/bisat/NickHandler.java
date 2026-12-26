package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.RosterManager;
import java.util.Objects;
import org.json.JSONException;
import org.json.JSONObject;

public final class NickHandler {

    private final XmppConnectionService service;
    private final Account account;
    private final XmppConnection connection;

    public NickHandler(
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
        final Jid from = EventPipe.jidOrNull(event.optString("jid"));
        if (from == null) {
            BisatLog.w("glue_nick_jid_bad", "kind", kind, "account", jid());
            return;
        }
        final String nick = Strings.emptyToNull(event.optString("nick"));
        BisatLog.d(
                "glue_event",
                "kind",
                kind,
                "account",
                jid(),
                "from",
                from,
                "nick",
                nick,
                "source",
                event.optString("source"));
        if (from.asBareJid().equals(account.getJid().asBareJid())) {
            if (Objects.equals(account.getDisplayName(), nick)) {
                return;
            }
            account.setDisplayName(nick);
            service.databaseBackend.updateAccount(account);
            service.checkMucRequiresRename();
            service.updateConversationUi();
            service.updateAccountUi();
        } else {
            final var contact = connection.getManager(RosterManager.class).getContact(from);
            if (contact.setPresenceName(nick)) {
                connection.getManager(RosterManager.class).writeToDatabaseAsync();
                service.getAvatarService().clear(contact);
                service.updateConversationUi();
            }
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
