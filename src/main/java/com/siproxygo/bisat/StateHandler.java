package com.siproxygo.bisat;

import android.content.Context;
import com.siproxygo.entities.Account;
import com.siproxygo.utils.NetworkManager;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import org.json.JSONException;
import org.json.JSONObject;

public final class StateHandler {

    private final Context context;
    private final Account account;
    private final XmppConnection connection;

    public StateHandler(
            final Context context, final Account account, final XmppConnection connection) {
        this.context = context;
        this.account = account;
        this.connection = connection;
    }

    public void handle(final String json) {
        final JSONObject event;
        try {
            event = new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", "state", "account", jid());
            return;
        }
        final String state = event.optString("state");
        final GlueError error = GlueError.of(event);
        final String code = error == null ? "" : error.code();
        final boolean resumed = event.optBoolean("resumed");
        BisatLog.d(
                "glue_event",
                "kind",
                "state",
                "account",
                jid(),
                "state",
                state,
                "code",
                code,
                "resumed",
                resumed,
                "error",
                error);
        switch (state) {
            case "connecting" -> {
                account.setOfferedSpki(null);
                connection.onGlueState(Account.State.CONNECTING);
            }
            case "connected" -> {
                account.setOfferedSpki(null);
                connection.onGlueOnline(resumed, boundJid(event.optString("jid")));
            }
            case "disconnected" -> connection.onGlueState(Account.State.OFFLINE);
            case "failed" -> failed(code, error);
            default -> BisatLog.w("glue_state_unknown", "account", jid(), "state", state);
        }
    }

    void failed(final String code, final GlueError error) {
        final String spki = "tlsCert".equals(code) && error != null ? error.spki() : null;
        account.setOfferedSpki(spki);
        if (spki != null) {
            BisatLog.d("glue_tls_cert_offered", "account", jid(), "spki", spki);
        }
        final boolean disabled =
                "auth".equals(code) && error != null && "account-disabled".equals(error.condition());
        connection.onGlueState(disabled ? Account.State.ACCOUNT_DISABLED : stateFor(context, code));
    }

    static Account.State stateFor(final Context context, final String code) {
        return switch (code) {
            case "auth" -> Account.State.UNAUTHORIZED;
            case "tls", "tlsCert" -> Account.State.TLS_ERROR;
            case "clientKey" -> Account.State.CLIENT_KEY_ERROR;
            case "clientCert" -> Account.State.CLIENT_CERT_REFUSED;
            case "proxy" -> Account.State.PROXY_NOT_AVAILABLE;
            case "net" ->
                    switch (new NetworkManager(context).getHint()) {
                        case ACTIVE -> Account.State.SERVER_NOT_FOUND;
                        case NO_INTERNET -> Account.State.NO_INTERNET;
                        case AIRPLANE_MODE -> Account.State.AIRPLANE_MODE;
                    };
            default -> Account.State.INCOMPATIBLE_SERVER;
        };
    }

    static String code(final String error) {
        try {
            return new JSONObject(error).optString("code");
        } catch (final JSONException e) {
            return "";
        }
    }

    private Jid boundJid(final String jid) {
        if (jid.isEmpty()) {
            return null;
        }
        try {
            return Jid.of(jid);
        } catch (final IllegalArgumentException e) {
            BisatLog.w("glue_bound_jid_bad", "account", jid());
            return null;
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
