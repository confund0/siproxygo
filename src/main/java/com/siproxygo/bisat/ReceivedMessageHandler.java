package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.google.gson.JsonObject;
import com.siproxygo.AppSettings;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.ActivityManager;
import com.siproxygo.xmpp.manager.MessageDisplayedSynchronizationManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

final class ReceivedMessageHandler {

    private final XmppConnectionService service;
    private final Account account;
    private final XmppConnection connection;
    private final EventPipe pipe;
    private final Map<String, Fetch> fetches = new ConcurrentHashMap<>();

    private static final class Fetch {
        final Conversation conversation;
        volatile XmppConnectionService.OnMoreMessagesLoaded callback;

        Fetch(
                final Conversation conversation,
                final XmppConnectionService.OnMoreMessagesLoaded callback) {
            this.conversation = conversation;
            this.callback = callback;
        }
    }

    ReceivedMessageHandler(
            final XmppConnectionService service,
            final Account account,
            final XmppConnection connection,
            final EventPipe pipe) {
        this.service = service;
        this.account = account;
        this.connection = connection;
        this.pipe = pipe;
    }

    void message(final JSONObject event) {
        final boolean history = event.optString("source").equals("history");
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        final Jid to = EventPipe.jidOrNull(event.optString("to"));
        if (from == null) {
            BisatLog.w("glue_message_from_bad", "account", jid());
            return;
        }
        final boolean groupchat = isRoomMessage(event);
        final boolean privateMessage = isRoomPrivate(event);
        final Jid own = account.getJid().asBareJid();
        final boolean sent = event.optBoolean("sent");
        final boolean selfAddressed =
                !groupchat && sent && (to == null || own.equals(to.asBareJid()));
        final int status;
        if (groupchat) {
            status = sent ? Message.STATUS_SEND_RECEIVED : Message.STATUS_RECEIVED;
        } else {
            status = sent && !selfAddressed ? Message.STATUS_SEND : Message.STATUS_RECEIVED;
        }
        final Jid counterpart = status == Message.STATUS_SEND ? to : from;
        final String originId = event.optString("originId");
        final String remoteMsgId =
                Strings.emptyToNull(originId.isEmpty() ? event.optString("id") : originId);
        final String serverMsgId = Strings.emptyToNull(event.optString("stanzaId"));
        final JSONObject file = firstFile(event.optJSONArray("files"));
        final String url = file == null ? null : EventPipe.firstUrl(file);
        final String text = event.optString("body");
        final String plain = text.isEmpty() && url != null ? url : text;
        if (plain.isEmpty()) {
            return;
        }
        final String body =
                plain.equals(url) ? plain : event.optString("replyFallback") + plain;
        final Boolean received = selfAddressed ? null : status == Message.STATUS_RECEIVED;
        if (archivedDuplicate(
                service, account, event, counterpart, remoteMsgId, serverMsgId, received, true)) {
            return;
        }
        final Conversation conversation = conversation(service, account, event, counterpart);
        if (conversation == null) {
            return;
        }
        final String replace = event.optString("replace");
        final Message message = new Message(conversation, body, Message.ENCRYPTION_NONE, status);
        final int device = event.optInt("device");
        if (device != 0) {
            message.setEncryption(Message.ENCRYPTION_AXOLOTL);
            message.setOmemo(device, event.optInt("trust"));
            message.setFingerprint(OmemoHandler.fingerprint(event.optString("fingerprint")));
        }
        message.setCounterpart(counterpart);
        message.setRemoteMsgId(remoteMsgId);
        message.setServerMsgId(serverMsgId);
        message.setCarbon(sent);
        final long delay = event.optLong("delay");
        message.setTime(time(delay));
        message.setOob(url != null && url.equals(body));
        message.markable = event.optBoolean("markable");
        if (privateMessage) {
            message.setType(Message.TYPE_PRIVATE);
            message.setTrueCounterpart(EventPipe.jidOrNull(event.optString("jid")));
        }
        if (groupchat || privateMessage) {
            message.setOccupantId(Strings.emptyToNull(event.optString("occupantId")));
        } else {
            final var contact = account.getRoster().getContact(from);
            contact.setLastResource(from.isBareJid() ? "" : from.getResource());
        }

        if (!replace.isEmpty()
                && message.acceptMessageCorrection()
                && account.isCorrectionOn()) {
            final String occupantId =
                    groupchat ? Strings.nullToEmpty(message.getOccupantId()) : null;
            final Message replaced =
                    conversation.findMessageWithUuidOrRemoteId(
                            replace, occupantId, status == Message.STATUS_RECEIVED);
            if (replaced != null && replaced.acceptMessageCorrection()) {
                synchronized (replaced) {
                    if (!replaced.putEdited(message)) {
                        BisatLog.d("glue_message_edit_known", "account", jid());
                        return;
                    }
                    final String uuid = replaced.getUuid();
                    replaced.setUuid(UUID.randomUUID().toString());
                    replaced.setEncryption(message.getEncryption());
                    if (replaced.getStatus() == Message.STATUS_RECEIVED && !history) {
                        replaced.markUnread();
                    }
                    service.updateMessage(replaced, uuid);
                }
                service.getNotificationService().updateNotification();
                return;
            }
            BisatLog.d("glue_message_edit_unknown", "account", jid());
        }

        if (expired(service, message.getTimeSent())) {
            return;
        }
        final Message duplicate =
                (groupchat && !sent) || privateMessage
                        ? roomDuplicate(
                                service, conversation, remoteMsgId, serverMsgId, counterpart)
                        : duplicate(service, conversation, remoteMsgId, serverMsgId, received);
        if (duplicate != null && isDecryptError(duplicate)) {
            conversation.remove(duplicate);
            service.databaseBackend.deleteMessage(duplicate.getUuid());
        } else if (duplicate != null) {
            if (groupchat && sent) {
                RoomHandler.reflected(service, duplicate, serverMsgId);
            } else if (duplicate.getServerMsgId() == null && serverMsgId != null) {
                duplicate.setServerMsgId(serverMsgId);
                service.databaseBackend.updateMessage(duplicate, false);
            }
            BisatLog.d("glue_message_duplicate", "account", jid());
            return;
        }

        if (history) {
            conversation.prepend(0, message);
            service.databaseBackend.createMessage(message);
            return;
        }
        conversation.add(message);
        final boolean notify;
        if (status != Message.STATUS_RECEIVED) {
            service.markRead(conversation);
            if (delay == 0) {
                connection
                        .getManager(ActivityManager.class)
                        .record(from, ActivityManager.ActivityType.MESSAGE);
            }
            notify = false;
        } else {
            message.markUnread();
            notify = true;
        }
        service.databaseBackend.createMessage(message);
        if (file != null
                && message.trusted()
                && message.treatAsDownloadable()
                && new AppSettings(service).getAutoAcceptFileSize().isPresent()) {
            pipe.downloads().received(message, file);
        } else if (notify && event.optString("source").equals("catchUp")) {
            service.getNotificationService().pushFromBacklog(message);
        } else if (notify) {
            service.getNotificationService().push(message);
        }
        service.updateConversationUi();
    }

    static boolean isRoomMessage(final JSONObject event) {
        final String roomSource = event.optString("roomSource");
        return roomSource.equals("groupchat") || roomSource.equals("room");
    }

    static boolean isRoomPrivate(final JSONObject event) {
        return event.optString("roomSource").equals("private");
    }

    static Conversation conversation(
            final XmppConnectionService service,
            final Account account,
            final JSONObject event,
            final Jid counterpart) {
        final String own = account.getJid().asBareJid().toString();
        final Jid bare = counterpart.asBareJid();
        switch (event.optString("roomSource")) {
            case "groupchat", "room", "private" -> {
                final Conversation room = service.find(account, bare);
                if (room == null || room.getMode() != Conversation.MODE_MULTI) {
                    BisatLog.d("glue_room_unknown", "kind", "message", "account", own, "room", bare);
                    return null;
                }
                return room;
            }
            case "" -> {
                if (event.optString("type").equals("groupchat")) {
                    BisatLog.d("glue_room_unknown", "kind", "message", "account", own, "room", bare);
                    return null;
                }
                final Conversation existing = service.find(account, bare);
                if (existing != null && existing.getMode() == Conversation.MODE_MULTI) {
                    BisatLog.d("glue_room_not_joined", "kind", "message", "account", own, "room", bare);
                    return null;
                }
                return service.findOrCreateConversation(account, bare, false, false);
            }
            default -> {
                BisatLog.w("glue_room_source_bad", "account", own, "value", event.optString("roomSource"));
                return null;
            }
        }
    }

    void catchUpEnded(final JSONObject event) {
        final String room = event.optString("room");
        if (!room.isEmpty() && event.optInt("count") == 0) {
            return;
        }
        BisatLog.d(
                "glue_backlog_done",
                "account",
                jid(),
                "room",
                room,
                "error",
                GlueError.of(event));
        final var mds = connection.getManager(MessageDisplayedSynchronizationManager.class);
        final Jid roomJid = EventPipe.jidOrNull(room);
        for (final Conversation conversation : service.getConversations()) {
            if (conversation.getAccount() == account
                    && (room.isEmpty()
                            || conversation.getAddress().asBareJid().equals(roomJid))) {
                conversation.sort();
                mds.applyKept(conversation);
            }
        }
        service.getNotificationService().finishBacklog(true, account);
    }

    boolean historyRunning(
            final Conversation conversation,
            final XmppConnectionService.OnMoreMessagesLoaded callback) {
        final Fetch fetch = fetches.get(conversation.getUuid());
        if (fetch == null) {
            return false;
        }
        fetch.callback = callback;
        return true;
    }

    void fetchHistory(
            final Conversation conversation,
            final XmppConnectionService.OnMoreMessagesLoaded callback) {
        final Fetch fetch = new Fetch(conversation, callback);
        final Fetch running = fetches.putIfAbsent(conversation.getUuid(), fetch);
        if (running != null) {
            running.callback = callback;
            return;
        }
        final String with = conversation.getAddress().asBareJid().toString();
        final String before = before(conversation);
        final var query = new JsonObject();
        query.addProperty("with", with);
        query.addProperty("room", conversation.getMode() == Conversation.MODE_MULTI);
        query.addProperty("before", before);
        query.addProperty("end", 0);
        query.addProperty("max", 0);
        final String json = query.toString();
        BisatLog.d("glue_history_fetch", "account", jid(), "with", with, "before", before);
        pipe.call(
                "FetchHistory",
                glue -> glue.fetchHistory(json),
                result -> {
                    if (!result.ok()) {
                        fetches.remove(conversation.getUuid(), fetch);
                        BisatLog.w(
                                "glue_history_failed",
                                "account",
                                jid(),
                                "with",
                                with,
                                "error",
                                result.error());
                    }
                });
    }

    private static String before(final Conversation conversation) {
        final String oldest = conversation.getHistoryOldest();
        if (oldest != null) {
            return oldest;
        }
        final List<Message> loaded = new ArrayList<>();
        conversation.populateWithMessages(loaded);
        for (final Message message : loaded) {
            if (message.getServerMsgId() != null) {
                return message.getServerMsgId();
            }
        }
        return "";
    }

    void historyEnded(final JSONObject event) {
        final Jid with = EventPipe.jidOrNull(event.optString("with"));
        Fetch fetch = null;
        for (final var entry : fetches.entrySet()) {
            if (entry.getValue().conversation.getAddress().asBareJid().equals(with)) {
                fetch = entry.getValue();
                fetches.remove(entry.getKey(), fetch);
                break;
            }
        }
        final GlueError error = GlueError.of(event);
        final boolean complete = event.optBoolean("complete");
        BisatLog.d(
                "glue_history_done",
                "account",
                jid(),
                "with",
                with,
                "count",
                event.optInt("count"),
                "complete",
                complete,
                "error",
                error,
                "waited",
                fetch != null);
        if (fetch == null) {
            return;
        }
        final Conversation conversation = fetch.conversation;
        conversation.sort();
        connection.getManager(MessageDisplayedSynchronizationManager.class).applyKept(conversation);
        final String oldest = event.optString("oldest");
        if (!oldest.isEmpty()) {
            conversation.setHistoryOldest(oldest);
        }
        if (error != null) {
            BisatLog.w("glue_history_failed", "account", jid(), "with", with, "error", error);
            return;
        }
        if (complete) {
            conversation.setHasMessagesLeftOnServer(false);
        }
        fetch.callback.onMoreMessagesLoaded(event.optInt("count"), conversation);
    }

    void historyStopped() {
        for (final Fetch fetch : fetches.values()) {
            fetch.conversation.messagesLoaded.set(true);
        }
        fetches.clear();
    }

    static long time(final long delay) {
        return delay > 0 ? delay : System.currentTimeMillis();
    }

    static boolean expired(final XmppConnectionService service, final long time) {
        final var deletion = new AppSettings(service).getAutomaticMessageDeletionInstant();
        return deletion.isPresent() && time < deletion.get().toEpochMilli();
    }

    static boolean isDecryptError(final Message message) {
        final int encryption = message.getEncryption();
        return encryption == Message.ENCRYPTION_AXOLOTL_FAILED
                || encryption == Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE;
    }

    static Message duplicate(
            final XmppConnectionService service,
            final Conversation conversation,
            final String remoteMsgId,
            final String serverMsgId,
            final Boolean received) {
        final Message byServerId = byServerMsgId(service, conversation, serverMsgId);
        if (byServerId != null || remoteMsgId == null) {
            return byServerId;
        }
        final Message inMemory =
                conversation.findMessageWithUuidOrRemoteId(remoteMsgId, null, received);
        if (inMemory != null) {
            return inMemory;
        }
        for (final Message stored :
                service.databaseBackend.getMessagesWithUuidOrRemoteId(conversation, remoteMsgId)) {
            if (otherArchiveEntry(stored, serverMsgId)
                    || (received != null
                            && (stored.getStatus() == Message.STATUS_RECEIVED) != received)) {
                continue;
            }
            return stored;
        }
        return null;
    }

    private static boolean otherArchiveEntry(final Message stored, final String serverMsgId) {
        return serverMsgId != null && stored.getServerMsgId() != null;
    }

    static Message roomDuplicate(
            final XmppConnectionService service,
            final Conversation conversation,
            final String remoteMsgId,
            final String serverMsgId,
            final Jid occupant) {
        final Message byServerId = byServerMsgId(service, conversation, serverMsgId);
        if (byServerId != null || remoteMsgId == null) {
            return byServerId;
        }
        final Message inMemory = conversation.findMessageWithRemoteId(remoteMsgId, occupant);
        if (inMemory != null) {
            return inMemory;
        }
        for (final Message stored :
                service.databaseBackend.getMessagesWithUuidOrRemoteId(conversation, remoteMsgId)) {
            if (!otherArchiveEntry(stored, serverMsgId)
                    && occupant.equals(stored.getCounterpart())) {
                return stored;
            }
        }
        return null;
    }

    private static Message byServerMsgId(
            final XmppConnectionService service,
            final Conversation conversation,
            final String serverMsgId) {
        final Message inMemory = conversation.findMessageWithServerMsgId(serverMsgId);
        return inMemory != null || serverMsgId == null
                ? inMemory
                : service.databaseBackend.getMessageWithServerMsgId(conversation, serverMsgId);
    }

    static boolean archivedDuplicate(
            final XmppConnectionService service,
            final Account account,
            final JSONObject event,
            final Jid counterpart,
            final String remoteMsgId,
            final String serverMsgId,
            final Boolean received,
            final boolean readable) {
        final Jid bare = counterpart.asBareJid();
        if (!event.optString("roomSource").isEmpty() || service.find(account, bare) != null) {
            return false;
        }
        final Conversation archived = service.databaseBackend.findConversation(account, bare);
        final Message known =
                archived == null
                        ? null
                        : duplicate(service, archived, remoteMsgId, serverMsgId, received);
        if (known == null || (readable && isDecryptError(known))) {
            return false;
        }
        if (known.getServerMsgId() == null && serverMsgId != null) {
            known.setServerMsgId(serverMsgId);
            service.databaseBackend.updateMessage(known, false);
        }
        BisatLog.d(
                "glue_message_duplicate",
                "account",
                account.getJid().asBareJid().toString(),
                "archived",
                true);
        return true;
    }

    private static JSONObject firstFile(final JSONArray files) {
        for (int i = 0; files != null && i < files.length(); i++) {
            final JSONObject file = files.optJSONObject(i);
            final JSONArray urls = file == null ? null : file.optJSONArray("urls");
            if (urls != null && urls.length() > 0) {
                return file;
            }
        }
        return null;
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
