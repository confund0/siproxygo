package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.entities.ReadByMarker;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.ActivityManager;
import com.siproxygo.xmpp.manager.ChatStateManager;
import org.json.JSONObject;

final class MessageStatusHandler {

    private final XmppConnectionService service;
    private final Account account;
    private final XmppConnection connection;

    MessageStatusHandler(
            final XmppConnectionService service,
            final Account account,
            final XmppConnection connection) {
        this.service = service;
        this.account = account;
        this.connection = connection;
    }

    public void sent(final Message message, final ResultHandler.Result result) {
        final GlueError error = result.error();
        BisatLog.d("glue_message_sent", "account", jid(), "error", error);
        if (ResultHandler.NOT_CONNECTED.equals(error)) {
            service.markMessage(message, Message.STATUS_WAITING);
        } else if (ResultHandler.STOPPED.equals(error)) {
            BisatLog.d("glue_message_send_open", "account", jid());
        } else if (!result.ok()) {
            service.markMessage(message, Message.STATUS_SEND_FAILED, error.shortText());
        } else {
            if (!message.edited()) {
                final String id = result.value();
                message.setRemoteMsgId(id);
                service.databaseBackend.updateMessage(message, false);
            }
        }
    }

    void acked(final String id, final String kind) {
        Message message = null;
        for (final Conversation conversation : service.getConversations()) {
            if (conversation.getAccount() == account) {
                message = conversation.findMessageWithUuidOrRemoteId(id, null, false);
            }
            if (message != null) {
                break;
            }
        }
        if (message == null) {
            message = service.databaseBackend.getIndividualMessage(id);
        }
        if (message == null) {
            BisatLog.d("glue_status_no_row", "account", jid(), "kind", kind, "id", id);
            return;
        }
        final int status = message.getStatus();
        if (status == Message.STATUS_UNSEND || status == Message.STATUS_WAITING) {
            service.markMessage(message, Message.STATUS_SEND);
        }
    }

    void markedStatus(final String kind, final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            return;
        }
        final String id = event.optString("id");
        final boolean delivered = kind.equals("delivered");
        final GlueError error = delivered ? null : GlueError.of(event);
        final Message message =
                service.markMessage(
                        account,
                        from.asBareJid(),
                        id,
                        delivered ? Message.STATUS_SEND_RECEIVED : Message.STATUS_SEND_FAILED,
                        error == null ? null : error.shortText());
        if (message == null) {
            BisatLog.d("glue_status_no_row", "account", jid(), "kind", kind, "id", id);
        }
    }

    void displayed(final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        final String id = event.optString("id");
        if (from == null || id.isEmpty()) {
            return;
        }
        if (event.optString("type").equals("groupchat")) {
            roomDisplayed(from, id, event.optString("jid"));
            return;
        }
        if (event.optBoolean("sent")) {
            final Jid to = EventPipe.jidOrNull(event.optString("to"));
            final Conversation conversation = to == null ? null : service.find(account, to.asBareJid());
            final Message message =
                    conversation == null
                            ? null
                            : conversation.findMessageWithUuidOrRemoteId(id, null, true);
            if (message != null) {
                service.markReadUpTo(conversation, message);
            }
            connection
                    .getManager(ActivityManager.class)
                    .record(from, ActivityManager.ActivityType.DISPLAYED);
            return;
        }
        final Message displayed =
                service.markMessage(
                        account, from.asBareJid(), id, Message.STATUS_SEND_DISPLAYED);
        if (displayed == null) {
            BisatLog.d("glue_status_no_row", "account", jid(), "kind", "displayed", "id", id);
            return;
        }
        Message message = displayed.prev();
        while (message != null
                && message.getStatus() == Message.STATUS_SEND_RECEIVED
                && message.getTimeSent() < displayed.getTimeSent()) {
            service.markMessage(message, Message.STATUS_SEND_DISPLAYED);
            message = message.prev();
        }
    }

    private void roomDisplayed(final Jid from, final String id, final String jid) {
        final Conversation conversation = service.find(account, from.asBareJid());
        final Message message =
                conversation == null ? null : conversation.findMessageWithServerMsgId(id);
        if (message == null) {
            BisatLog.d("glue_status_no_row", "account", jid(), "kind", "displayed", "id", id);
            return;
        }
        final Jid realJid = EventPipe.jidOrNull(jid);
        if (realJid == null) {
            BisatLog.d("glue_room_displayed_anonymous", "account", jid(), "id", id);
            return;
        }
        if (realJid.asBareJid().equals(account.getJid().asBareJid())) {
            if (!message.isRead()) {
                service.markReadUpTo(conversation, message);
            }
            return;
        }
        if (message.addReadByMarker(new ReadByMarker(null, from, realJid))) {
            final MucOptions mucOptions = conversation.getMucOptions();
            final int status = message.getStatus();
            if (mucOptions.isPrivateAndNonAnonymous()
                    && (status == Message.STATUS_SEND || status == Message.STATUS_SEND_RECEIVED)
                    && message.getReadyByTrue().containsAll(mucOptions.getMembers())) {
                message.setStatus(Message.STATUS_SEND_DISPLAYED);
            }
            service.databaseBackend.updateMessage(message, false);
            service.updateConversationUi();
        }
    }

    void chatState(final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            return;
        }
        connection
                .getManager(ChatStateManager.class)
                .processIncoming(
                        from,
                        EventPipe.jidOrNull(event.optString("to")),
                        event.optString("state"),
                        event.optBoolean("sent"));
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
