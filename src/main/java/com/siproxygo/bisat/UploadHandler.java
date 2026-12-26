package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Transferable;
import com.siproxygo.services.DebouncedInterfaceUpdater;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.MimeUtils;
import java.io.File;
import org.json.JSONException;
import org.json.JSONObject;

public final class UploadHandler {

    private final XmppConnectionService service;
    private final Account account;
    private final EventPipe pipe;
    private volatile long maxSize = -1;

    public UploadHandler(
            final XmppConnectionService service, final Account account, final EventPipe pipe) {
        this.service = service;
        this.account = account;
        this.pipe = pipe;
    }

    public void requestService() {
        pipe.call("UploadService", GoGlue::uploadService, this::onUploadService);
    }

    private void onUploadService(final ResultHandler.Result result) {
        if (ResultHandler.NOT_CONNECTED.equals(result.error())
                || ResultHandler.STOPPED.equals(result.error())) {
            return;
        }
        long max = -1;
        if (result.ok()) {
            try {
                max = Math.max(0, new JSONObject(result.value()).optLong("maxSize"));
            } catch (final JSONException e) {
                BisatLog.w("glue_result_bad", "account", jid(), "op", result.op());
            }
        }
        final boolean found = maxSize < 0 && max >= 0;
        maxSize = max;
        BisatLog.d("glue_upload_service", "account", jid(), "error", result.error(), "max", max);
        if (account.setOption(Account.OPTION_HTTP_UPLOAD_AVAILABLE, max >= 0)) {
            service.databaseBackend.updateAccount(account);
            service.updateAccountUi();
        }
        if (found) {
            for (final var conversation : service.getConversations()) {
                if (conversation.getAccount() == account) {
                    service.sendUnsentMessages(conversation);
                }
            }
        }
    }

    public long maxSize() {
        return maxSize;
    }

    public boolean isAvailableForSize(final long size) {
        final long max = maxSize;
        return max == 0 || (max > 0 && size <= max);
    }

    public void upload(final Message message, final boolean delay) {
        pipe.post(() -> start(message, delay));
    }

    private void start(final Message message, final boolean delay) {
        if (message.getTransferable() instanceof Upload) {
            BisatLog.d("glue_upload_skipped", "account", jid(), "reason", "in progress");
            return;
        }
        final File file = service.getFileBackend().getFile(message, false);
        final boolean encrypt = message.getEncryption() == Message.ENCRYPTION_AXOLOTL;
        final String mime = Strings.nullToEmpty(MimeUtils.getMimeType(file));
        final Upload upload = new Upload(file);
        message.resetFileParams();
        pipe.call(
                "UploadFile",
                glue -> {
                    upload.id = glue.uploadFile(file.getAbsolutePath(), file.getName(), mime, encrypt);
                    return upload.id;
                },
                result -> uploaded(message, upload, delay, result),
                upload::progress);
        message.setTransferable(upload);
        service.markMessage(message, Message.STATUS_UNSEND);
    }

    private void uploaded(
            final Message message,
            final Upload upload,
            final boolean delay,
            final ResultHandler.Result result) {
        final String url = result.ok() ? firstUrl(result.value()) : null;
        BisatLog.d("glue_upload_done", "account", jid(), "error", result.error(), "url", url != null);
        if (url == null) {
            message.setTransferable(null);
            if (ResultHandler.NOT_CONNECTED.equals(result.error())
                    || ResultHandler.STOPPED.equals(result.error())) {
                service.markMessage(message, Message.STATUS_WAITING);
                return;
            }
            final String error;
            if (ResultHandler.CANCELED.equals(result.error())) {
                error = Message.ERROR_MESSAGE_CANCELLED;
            } else if (result.ok()) {
                error = "upload: no url in result";
            } else {
                error = result.error().shortText();
            }
            service.markMessage(message, Message.STATUS_SEND_FAILED, error);
            return;
        }
        final var fileBackend = service.getFileBackend();
        fileBackend.updateFileParams(message, url);
        service.updateMessage(message);
        fileBackend.updateMediaScanner(upload.file);
        message.setTransferable(null);
        if (!message.isPrivateMessage()) {
            message.setCounterpart(message.getConversation().getAddress().asBareJid());
        }
        service.resendMessage(message, delay);
    }

    private static String firstUrl(final String sharedFile) {
        try {
            return EventPipe.firstUrl(new JSONObject(sharedFile));
        } catch (final JSONException e) {
            return null;
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }

    private final class Upload implements Transferable {

        private final File file;
        private final DebouncedInterfaceUpdater ui = new DebouncedInterfaceUpdater(service);
        private volatile long size;
        private volatile long done;
        private String id;

        private Upload(final File file) {
            this.file = file;
            this.size = file.length();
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
            pipe.post(
                    () -> {
                        if (id != null) {
                            pipe.cancel(id);
                        }
                    });
        }

        private void progress(final long done, final long total) {
            this.done = done;
            if (total > 0) {
                this.size = total;
            }
            ui.run();
        }
    }
}
