package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.XmppConnection;
import org.json.JSONException;
import org.json.JSONObject;

public final class MessageHandler {

    private final Account account;
    private final ReceivedMessageHandler received;
    private final MessageStatusHandler status;
    private final DecryptFailureHandler decryptFailure;

    public MessageHandler(
            final XmppConnectionService service,
            final Account account,
            final XmppConnection connection,
            final EventPipe pipe) {
        this.account = account;
        this.received = new ReceivedMessageHandler(service, account, connection, pipe);
        this.status = new MessageStatusHandler(service, account, connection);
        this.decryptFailure = new DecryptFailureHandler(service, account);
    }

    public void handle(final String kind, final String json) {
        final JSONObject event;
        try {
            event = new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", kind, "account", jid());
            return;
        }
        final String id = event.optString("id");
        BisatLog.d("glue_event", "kind", kind, "account", jid(), "id", id);
        switch (kind) {
            case "message" -> received.message(event);
            case "acked" -> status.acked(id, kind);
            case "delivered", "messageError" -> status.markedStatus(kind, event);
            case "displayed" -> status.displayed(event);
            case "chatState" -> status.chatState(event);
            case "decryptFailed" -> decryptFailure.decryptFailed(event);
            case "catchUpEnded" -> received.catchUpEnded(event);
            case "historyEnded" -> received.historyEnded(event);
            default -> BisatLog.d("glue_event_unported", "account", jid(), "kind", kind);
        }
    }

    public void sent(final Message message, final ResultHandler.Result result) {
        status.sent(message, result);
    }

    public boolean historyRunning(
            final Conversation conversation, final XmppConnectionService.OnMoreMessagesLoaded callback) {
        return received.historyRunning(conversation, callback);
    }

    public void fetchHistory(
            final Conversation conversation, final XmppConnectionService.OnMoreMessagesLoaded callback) {
        received.fetchHistory(conversation, callback);
    }

    void stopped() {
        received.historyStopped();
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
