package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.siproxygo.AppSettings;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Transferable;
import com.siproxygo.entities.TransferablePlaceholder;
import com.siproxygo.persistance.FileBackend;
import com.siproxygo.services.AbstractConnectionManager;
import com.siproxygo.services.DebouncedInterfaceUpdater;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.Compatibility;
import com.siproxygo.xmpp.Jid;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

public final class FileTransferHandler {

    private static final Set<String> CANCELLED = Set.of("cancel", "timeout", "decline", "busy");
    private static final Set<String> DECRYPT_FAILED =
            Set.of("notForDevice", "noSession", "unknownSender", "unsupported", "failed");

    private final XmppConnectionService service;
    private final Account account;
    private final EventPipe pipe;
    private final Map<String, Transfer> transfers = new HashMap<>();

    public FileTransferHandler(
            final XmppConnectionService service, final Account account, final EventPipe pipe) {
        this.service = service;
        this.account = account;
        this.pipe = pipe;
    }

    public void handle(final String kind, final String json) {
        final JSONObject event;
        try {
            event = new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", kind, "account", jid());
            return;
        }
        final String sid = event.optString("sid");
        BisatLog.d("glue_event", "kind", kind, "account", jid(), "sid", sid);
        if (sid.isEmpty()) {
            BisatLog.w("glue_file_bad", "kind", kind, "account", jid());
            return;
        }
        switch (kind) {
            case "fileOffer" -> offer(sid, event);
            case "fileOfferEnded" -> ended(sid, event);
            default -> BisatLog.w("glue_file_bad", "kind", kind, "account", jid());
        }
    }

    private void offer(final String sid, final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        final long size = event.optLong("size");
        if (from == null || size <= 0) {
            BisatLog.w("glue_file_bad", "kind", "fileOffer", "account", jid(), "sid", sid);
            return;
        }
        final Conversation conversation =
                service.findOrCreateConversation(account, from.asBareJid(), false, false);
        if (conversation.findMessageWithRemoteId(sid, from.asBareJid()) != null) {
            BisatLog.d("glue_file_offer_repeat", "account", jid(), "sid", sid);
            return;
        }
        final Message message =
                new Message(conversation, "", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        final int device = event.optInt("device");
        if (device != 0) {
            message.setEncryption(Message.ENCRYPTION_AXOLOTL);
            message.setOmemo(device, event.optInt("trust"));
            message.setFingerprint(OmemoHandler.fingerprint(event.optString("fingerprint")));
        }
        message.setRemoteMsgId(sid);
        final String ext =
                AbstractConnectionManager.Extension.of(event.optString("name")).getExtension();
        final String uuid = message.getUuid();
        service.getFileBackend()
                .setupRelativeFilePath(
                        message, Strings.isNullOrEmpty(ext) ? uuid : uuid + "." + ext);
        final Transfer transfer = new Transfer(sid, message, size);
        message.setTransferable(transfer);
        transfers.put(sid, transfer);
        conversation.add(message);
        final var autoAccept = new AppSettings(service).getAutoAcceptFileSize();
        final boolean auto =
                account.getRoster().getContact(from).showInContactList()
                        && Compatibility.hasStoragePermission(service)
                        && autoAccept.isPresent()
                        && size <= autoAccept.get()
                        && service.isDataSaverDisabled();
        BisatLog.d("glue_file_offer", "account", jid(), "from", from, "size", size, "auto", auto);
        if (auto) {
            transfer.accepted = true;
            accept(transfer);
            return;
        }
        message.markUnread();
        service.updateConversationUi();
        service.getNotificationService().push(message);
    }

    private void ended(final String sid, final JSONObject event) {
        final String reason = event.optString("reason");
        final Transfer transfer = transfers.get(sid);
        if (transfer == null) {
            if (DECRYPT_FAILED.contains(reason)) {
                undecryptable(sid, event, reason);
            } else {
                BisatLog.d("glue_file_offer_unknown", "account", jid(), "sid", sid);
            }
            return;
        }
        BisatLog.d("glue_file_offer_ended", "account", jid(), "sid", sid, "reason", reason);
        end(transfer, CANCELLED.contains(reason));
    }

    private void undecryptable(final String sid, final JSONObject event, final String reason) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            BisatLog.w("glue_file_bad", "kind", "fileOfferEnded", "account", jid(), "sid", sid);
            return;
        }
        final Conversation conversation =
                ReceivedMessageHandler.conversation(service, account, event, from);
        if (conversation == null) {
            return;
        }
        if (conversation.findMessageWithRemoteId(sid, from.asBareJid()) != null) {
            BisatLog.d("glue_file_offer_repeat", "account", jid(), "sid", sid);
            return;
        }
        BisatLog.d("glue_file_offer_undecryptable", "account", jid(), "sid", sid, "reason", reason);
        final int encryption =
                reason.equals("notForDevice")
                        ? Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE
                        : Message.ENCRYPTION_AXOLOTL_FAILED;
        final Message message =
                new Message(conversation, "", encryption, Message.STATUS_RECEIVED);
        message.setRemoteMsgId(sid);
        conversation.add(message);
        message.markUnread();
        service.databaseBackend.createMessage(message);
        service.updateConversationUi();
    }

    private void accept(final Transfer transfer) {
        final Message message = transfer.message;
        final File partial = new FileBackend.Cache(service).partial(message.getUuid());
        transfer.status = Transferable.STATUS_DOWNLOADING;
        service.updateConversationUi();
        pipe.call(
                "AcceptFile",
                glue -> {
                    transfer.id = glue.acceptFile(transfer.sid, partial.getAbsolutePath(), 0);
                    return transfer.id;
                },
                result -> done(transfer, partial, result),
                transfer::progress);
    }

    private void done(
            final Transfer transfer, final File partial, final ResultHandler.Result result) {
        final Message message = transfer.message;
        transfer.id = null;
        BisatLog.d("glue_file_accept_done", "account", jid(), "error", result.error());
        if (!result.ok()) {
            final GlueError error = result.error();
            end(
                    transfer,
                    ResultHandler.CANCELED.code().equals(error.code())
                            || ("transferEnded".equals(error.code())
                                    && CANCELLED.contains(error.condition())));
            return;
        }
        final var fileBackend = service.getFileBackend();
        final File file = fileBackend.getFile(message, false);
        try {
            FileBackend.move(partial, file);
        } catch (final IOException e) {
            BisatLog.w("glue_file_move_failed", "account", jid(), "error", e.toString());
            end(transfer, false);
            return;
        }
        transfers.remove(transfer.sid);
        message.setTransferable(null);
        fileBackend.updateFileParams(message);
        service.databaseBackend.createMessage(message);
        if (transfer.accepted) {
            message.markUnread();
            fileBackend.updateMediaScanner(
                    fileBackend.getFile(message),
                    () -> service.getNotificationService().push(message));
        } else {
            fileBackend.updateMediaScanner(fileBackend.getFile(message));
        }
        service.updateConversationUi();
    }

    void stopped() {
        for (final Transfer transfer : new ArrayList<>(transfers.values())) {
            BisatLog.d("glue_file_offer_dropped", "account", jid(), "sid", transfer.sid);
            end(transfer, false);
        }
    }

    private void end(final Transfer transfer, final boolean cancelled) {
        transfers.remove(transfer.sid);
        transfer.message.setTransferable(
                new TransferablePlaceholder(
                        cancelled ? Transferable.STATUS_CANCELLED : Transferable.STATUS_FAILED));
        service.updateConversationUi();
    }

    public void send(final Message message) {
        pipe.post(() -> startSend(message));
    }

    private void startSend(final Message message) {
        final int encryption = message.getEncryption();
        final boolean encrypt = encryption == Message.ENCRYPTION_AXOLOTL;
        if (!encrypt && encryption != Message.ENCRYPTION_NONE) {
            BisatLog.d("glue_file_send_blocked", "account", jid());
            service.markMessage(message, Message.STATUS_SEND_FAILED);
            return;
        }
        final Transferable old = message.getTransferable();
        if (old != null) {
            old.cancel();
        }
        final Jid counterpart = message.getCounterpart();
        final Jid to =
                counterpart != null && counterpart.isFullJid()
                        ? counterpart
                        : message.getConversation().getAddress().asBareJid();
        final File file = service.getFileBackend().getFile(message);
        final String mediaType = Strings.nullToEmpty(message.getMimeType());
        final Send send = new Send(message, file.length());
        message.setTransferable(send);
        service.markMessage(message, Message.STATUS_WAITING);
        BisatLog.d(
                "glue_file_send",
                "account",
                jid(),
                "to",
                to,
                "size",
                send.size,
                "encrypt",
                encrypt);
        pipe.call(
                "SendFile",
                glue -> {
                    send.id =
                            glue.sendFile(
                                    to.toString(),
                                    file.getAbsolutePath(),
                                    file.getName(),
                                    mediaType,
                                    encrypt);
                    service.markMessage(message, Message.STATUS_OFFERED);
                    return send.id;
                },
                result -> sent(send, result),
                send::progress);
    }

    private void sent(final Send send, final ResultHandler.Result result) {
        final Message message = send.message;
        send.id = null;
        BisatLog.d("glue_file_send_done", "account", jid(), "error", result.error());
        if (message.getTransferable() != send) {
            return;
        }
        message.setTransferable(null);
        if (result.ok()) {
            service.markMessage(message, Message.STATUS_SEND_RECEIVED);
            return;
        }
        final GlueError error = result.error();
        if (ResultHandler.noSession(error)) {
            service.markMessage(message, Message.STATUS_WAITING);
            return;
        }
        service.markMessage(
                message,
                Message.STATUS_SEND_FAILED,
                ResultHandler.CANCELED.code().equals(error.code())
                        ? Message.ERROR_MESSAGE_CANCELLED
                        : error.shortText());
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }

    private final class Send implements Transferable {

        private final Message message;
        private final DebouncedInterfaceUpdater ui = new DebouncedInterfaceUpdater(service);
        private volatile long size;
        private volatile long done;
        private String id;

        private Send(final Message message, final long size) {
            this.message = message;
            this.size = size;
        }

        @Override
        public boolean start() {
            return false;
        }

        @Override
        public int getStatus() {
            return STATUS_UPLOADING;
        }

        @Override
        public Long getFileSize() {
            return size;
        }

        @Override
        public int getProgress() {
            final long total = size;
            return total <= 0 ? 0 : (int) (done * 100 / total);
        }

        @Override
        public void cancel() {
            pipe.post(() -> stop(true));
        }

        private void stop(final boolean again) {
            if (id != null) {
                pipe.cancel(id);
            } else if (again && message.getTransferable() == this) {
                pipe.post(() -> stop(false));
            }
        }

        private void progress(final long done, final long total) {
            if (message.getTransferable() != this) {
                return;
            }
            final boolean first = message.getStatus() == Message.STATUS_OFFERED;
            this.done = done;
            if (total > 0) {
                this.size = total;
            }
            if (first) {
                service.markMessage(message, Message.STATUS_UNSEND);
            } else {
                ui.run();
            }
        }
    }

    public final class Transfer implements Transferable {

        private final String sid;
        private final Message message;
        private final DebouncedInterfaceUpdater ui = new DebouncedInterfaceUpdater(service);
        private final long size;
        private volatile int status = Transferable.STATUS_OFFER;
        private volatile long done;
        private boolean accepted;
        private String id;

        private Transfer(final String sid, final Message message, final long size) {
            this.sid = sid;
            this.message = message;
            this.size = size;
        }

        @Override
        public boolean start() {
            pipe.post(
                    () -> {
                        if (message.getTransferable() == this
                                && status == Transferable.STATUS_OFFER) {
                            accept(this);
                        }
                    });
            return true;
        }

        @Override
        public int getStatus() {
            return status;
        }

        @Override
        public Long getFileSize() {
            return size;
        }

        @Override
        public int getProgress() {
            return (int) (done * 100 / size);
        }

        @Override
        public void cancel() {
            pipe.post(() -> stop(true));
        }

        private void stop(final boolean again) {
            if (id != null) {
                pipe.cancel(id);
                return;
            }
            if (message.getTransferable() != this) {
                return;
            }
            if (status == Transferable.STATUS_DOWNLOADING) {
                if (again) {
                    pipe.post(() -> stop(false));
                }
                return;
            }
            if (status == Transferable.STATUS_OFFER) {
                pipe.call("RejectFile", glue -> glue.rejectFile(sid, ""), null);
                end(this, true);
            }
        }

        private void progress(final long done, final long total) {
            this.done = done;
            ui.run();
        }
    }
}
