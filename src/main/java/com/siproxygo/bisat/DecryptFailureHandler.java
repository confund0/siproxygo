package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import org.json.JSONObject;

final class DecryptFailureHandler {

    private final XmppConnectionService service;
    private final Account account;

    DecryptFailureHandler(final XmppConnectionService service, final Account account) {
        this.service = service;
        this.account = account;
    }

    void decryptFailed(final JSONObject event) {
        final boolean sent = event.optBoolean("sent");
        final Jid counterpart = EventPipe.jidOrNull(event.optString(sent ? "to" : "from"));
        if (counterpart == null || counterpart.asBareJid().equals(account.getJid().asBareJid())) {
            return;
        }
        final int status = sent ? Message.STATUS_SEND : Message.STATUS_RECEIVED;
        final String id = Strings.emptyToNull(event.optString("id"));
        final String serverMsgId = Strings.emptyToNull(event.optString("stanzaId"));
        final long time = ReceivedMessageHandler.time(event.optLong("delay"));
        if (ReceivedMessageHandler.expired(service, time)) {
            return;
        }
        final boolean received = status == Message.STATUS_RECEIVED;
        if (ReceivedMessageHandler.archivedDuplicate(
                service, account, event, counterpart, id, serverMsgId, received, false)) {
            return;
        }
        final Conversation conversation =
                ReceivedMessageHandler.conversation(service, account, event, counterpart);
        if (conversation == null) {
            return;
        }
        final boolean privateMessage = ReceivedMessageHandler.isRoomPrivate(event);
        final Message duplicate =
                (ReceivedMessageHandler.isRoomMessage(event) && !sent) || privateMessage
                        ? ReceivedMessageHandler.roomDuplicate(
                                service, conversation, id, serverMsgId, counterpart)
                        : ReceivedMessageHandler.duplicate(
                                service, conversation, id, serverMsgId, received);
        if (duplicate != null) {
            return;
        }
        final String reason = event.optString("reason");
        final Message message;
        if (reason.equals("unsupported")) {
            final String body =
                    service.getString(R.string.unsupported_encryption, event.optString("namespace"));
            message = new Message(conversation, body, Message.ENCRYPTION_NONE, status);
        } else {
            final int encryption =
                    reason.equals("notForDevice")
                            ? Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE
                            : Message.ENCRYPTION_AXOLOTL_FAILED;
            message = new Message(conversation, "", encryption, status);
        }
        message.setCounterpart(counterpart);
        message.setRemoteMsgId(id);
        message.setServerMsgId(serverMsgId);
        message.setCarbon(sent);
        message.setTime(time);
        if (privateMessage) {
            message.setType(Message.TYPE_PRIVATE);
            message.setTrueCounterpart(EventPipe.jidOrNull(event.optString("jid")));
        }
        if (ReceivedMessageHandler.isRoomMessage(event) || privateMessage) {
            message.setOccupantId(Strings.emptyToNull(event.optString("occupantId")));
        }
        conversation.add(message);
        if (sent) {
            service.markRead(conversation);
        } else {
            message.markUnread();
        }
        service.databaseBackend.createMessage(message);
        service.updateConversationUi();
    }
}
