package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import org.json.JSONException;
import org.json.JSONObject;

final class RetractionHandler {

    private final XmppConnectionService service;
    private final Account account;

    RetractionHandler(final XmppConnectionService service, final Account account) {
        this.service = service;
        this.account = account;
    }

    void handle(final String kind, final String json) {
        final JSONObject event;
        try {
            event = new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", kind, "account", jid());
            return;
        }
        final String target = event.optString("target");
        BisatLog.d(
                "glue_event",
                "kind",
                kind,
                "account",
                jid(),
                "target",
                target,
                "source",
                event.optString("source"));
        if (target.isEmpty()) {
            return;
        }
        if (kind.equals("messageModerated")) {
            moderated(event, target);
        } else {
            retracted(event, target);
        }
    }

    private void moderated(final JSONObject event, final String target) {
        final Conversation room = room(EventPipe.jidOrNull(event.optString("room")));
        if (room == null) {
            return;
        }
        final Message message = byServerMsgId(room, target);
        if (message == null) {
            BisatLog.d("glue_retract_target_unknown", "account", jid(), "target", target);
            return;
        }
        delete(room, message);
    }

    private void retracted(final JSONObject event, final String target) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            BisatLog.w("glue_retract_from_bad", "account", jid());
            return;
        }
        final boolean sent = event.optBoolean("sent");
        final Conversation conversation;
        final Message message;
        final boolean sameSender;
        if (event.optString("type").equals("groupchat")) {
            conversation = room(from);
            if (conversation == null) {
                return;
            }
            message = byServerMsgId(conversation, target);
            final String occupantId = event.optString("occupantId");
            sameSender =
                    message != null
                            && (sent
                                    ? message.getStatus() != Message.STATUS_RECEIVED
                                    : occupantId.isEmpty()
                                            ? from.equals(message.getCounterpart())
                                            : occupantId.equals(message.getOccupantId()));
        } else {
            final Jid peer = sent ? EventPipe.jidOrNull(event.optString("to")) : from;
            conversation = peer == null ? null : service.find(account, peer.asBareJid());
            if (conversation == null) {
                BisatLog.d("glue_retract_chat_unknown", "account", jid());
                return;
            }
            if (conversation.getMode() == Conversation.MODE_MULTI) {
                BisatLog.d("glue_retract_room_pm", "account", jid());
                return;
            }
            final Message inMemory = conversation.findMessageWithUuidOrRemoteId(target, null, !sent);
            message =
                    inMemory != null
                            ? inMemory
                            : service.databaseBackend.getMessageWithUuidOrRemoteId(
                                    conversation, target);
            sameSender =
                    message != null && (message.getStatus() == Message.STATUS_RECEIVED) != sent;
        }
        if (message == null) {
            BisatLog.d("glue_retract_target_unknown", "account", jid(), "target", target);
            return;
        }
        if (!sameSender) {
            BisatLog.d("glue_retract_sender_other", "account", jid(), "target", target);
            return;
        }
        delete(conversation, message);
    }

    private Conversation room(final Jid room) {
        final Conversation conversation =
                room == null ? null : service.find(account, room.asBareJid());
        if (conversation == null || conversation.getMode() != Conversation.MODE_MULTI) {
            BisatLog.d("glue_room_unknown", "kind", "retraction", "account", jid(), "room", room);
            return null;
        }
        return conversation;
    }

    private Message byServerMsgId(final Conversation conversation, final String id) {
        final Message inMemory = conversation.findMessageWithServerMsgId(id);
        return inMemory != null
                ? inMemory
                : service.databaseBackend.getMessageWithServerMsgId(conversation, id);
    }

    private void delete(final Conversation conversation, final Message message) {
        conversation.remove(message);
        service.getNotificationService().clear(message);
        if (service.databaseBackend.deleteMessage(message.getUuid())) {
            BisatLog.d("glue_retract_deleted", "account", jid(), "uuid", message.getUuid());
            deleteAssociatedFile(message);
        }
        service.updateConversationUi();
    }

    private void deleteAssociatedFile(final Message message) {
        if (message.isFileOrImage()) {
            final var storageLocation = message.getRelativeFilePath();
            if (storageLocation == null) {
                return;
            }
            final var file = storageLocation.file();
            final var messagesWithFile = service.databaseBackend.getMessagesWithFile(file);
            if (messagesWithFile.isEmpty() && file.exists()) {
                synchronized (service.FILENAMES_TO_IGNORE_DELETION) {
                    service.FILENAMES_TO_IGNORE_DELETION.add(file.getAbsolutePath());
                }
                if (file.delete()) {
                    BisatLog.d("glue_retract_file_deleted", "account", jid());
                }
            }
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
