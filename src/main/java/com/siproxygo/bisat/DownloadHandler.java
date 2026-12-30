package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Transferable;
import com.siproxygo.persistance.FileBackend;
import com.siproxygo.services.AbstractConnectionManager;
import com.siproxygo.services.DebouncedInterfaceUpdater;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.Compatibility;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class DownloadHandler {

    static final String OVER_MAX_CODE = "sizeOverMax";

    private final XmppConnectionService service;
    private final Account account;
    private final EventPipe pipe;

    public DownloadHandler(
            final XmppConnectionService service, final Account account, final EventPipe pipe) {
        this.service = service;
        this.account = account;
        this.pipe = pipe;
    }

    void received(final Message message, final JSONObject file) {
        final long size = file.optLong("size");
        final String url = EventPipe.firstUrl(file);
        if (size > 0) {
            FileBackend.updateFileParams(message, url, size);
            service.databaseBackend.updateMessage(message, true);
        }
        final Download download = new Download(message, file.toString(), url, size);
        final var autoAccept = new AppSettings(service).getAutoAcceptFileSize();
        final boolean auto =
                autoAccept.isPresent()
                        && size <= autoAccept.get()
                        && Compatibility.hasStoragePermission(service)
                        && service.isDataSaverDisabled();
        BisatLog.d("glue_download_offer", "account", jid(), "size", size, "auto", auto);
        if (auto) {
            download.accepted = true;
            start(download, false, autoAccept.get());
            return;
        }
        offer(download);
    }

    private void offer(final Download download) {
        final Message message = download.message;
        download.accepted = false;
        download.status = Transferable.STATUS_OFFER;
        message.setTransferable(download);
        service.getNotificationService().push(message);
        service.updateConversationUi();
    }

    public void download(final Message message) {
        pipe.post(
                () -> {
                    if (message.getTransferable() instanceof Download running) {
                        if (running.status != Transferable.STATUS_DOWNLOADING) {
                            start(running, true, 0);
                        }
                        return;
                    }
                    final var params = message.getFileParams();
                    final String url =
                            params.url != null ? params.url : message.getBody().split("\n")[0];
                    final long size = params.size == null ? 0 : params.size;
                    final JSONObject file = new JSONObject();
                    try {
                        file.put("urls", new JSONArray().put(url));
                        if (size > 0) {
                            file.put("size", size);
                        }
                    } catch (final JSONException e) {
                        throw new IllegalStateException(e);
                    }
                    start(new Download(message, file.toString(), url, size), true, 0);
                });
    }

    private void start(final Download download, final boolean interactive, final long maxBytes) {
        final Message message = download.message;
        if (message.isDeleted()) {
            if (message.getType() == Message.TYPE_PRIVATE_FILE) {
                message.setType(Message.TYPE_PRIVATE);
            } else if (message.isFileOrImage()) {
                message.setType(Message.TYPE_TEXT);
            }
            message.setOob(true);
            message.setDeleted(false);
            service.updateMessage(message);
        }
        final String ext = AbstractConnectionManager.Extension.of(download.path()).getExtension();
        final String uuid = message.getUuid();
        service
                .getFileBackend()
                .setupRelativeFilePath(
                        message, Strings.isNullOrEmpty(ext) ? uuid : uuid + "." + ext);
        if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL
                && !download.url.startsWith("aesgcm:")) {
            message.setEncryption(Message.ENCRYPTION_NONE);
        }
        final File partial = new FileBackend.Cache(service).partial(uuid);
        download.status = Transferable.STATUS_DOWNLOADING;
        message.setTransferable(download);
        service.updateConversationUi();
        pipe.call(
                "Download",
                glue -> {
                    download.id =
                            glue.download(download.json, partial.getAbsolutePath(), maxBytes);
                    return download.id;
                },
                result -> done(download, partial, interactive, result),
                download::progress);
    }

    private void done(
            final Download download,
            final File partial,
            final boolean interactive,
            final ResultHandler.Result result) {
        final Message message = download.message;
        download.id = null;
        BisatLog.d("glue_download_done", "account", jid(), "error", result.error());
        final var fileBackend = service.getFileBackend();
        if (result.ok()) {
            try {
                FileBackend.move(partial, fileBackend.getFile(message, false));
            } catch (final IOException e) {
                BisatLog.w("glue_download_move_failed", "account", jid(), "error", e.toString());
                failed(download, interactive, R.string.download_failed_could_not_write_file);
                return;
            }
            message.setType(
                    message.isPrivateMessage() ? Message.TYPE_PRIVATE_FILE : Message.TYPE_FILE);
            fileBackend.updateFileParams(message, download.url);
            service.updateMessage(message);
            message.setTransferable(null);
            final boolean notify = download.accepted && !message.isRead();
            service.updateConversationUi();
            fileBackend.updateMediaScanner(
                    fileBackend.getFile(message),
                    () -> {
                        if (notify) {
                            service.getNotificationService().push(message);
                        }
                    });
            return;
        }
        if (ResultHandler.CANCELED.code().equals(result.error().code())) {
            message.setTransferable(null);
            if (message.isFileOrImage()) {
                message.setDeleted(true);
            }
            service.updateConversationUi();
            return;
        }
        if (ResultHandler.noSession(result.error())) {
            if (!interactive) {
                offer(download);
                return;
            }
            if (ResultHandler.STOPPED.code().equals(result.error().code())) {
                message.setTransferable(null);
                service.updateConversationUi();
                return;
            }
        }
        if (OVER_MAX_CODE.equals(result.error().code())) {
            offer(download);
            return;
        }
        failed(download, interactive, toast(result.error()));
    }

    static int toast(final GlueError error) {
        return switch (error.code()) {
            case "invalidArgument" -> R.string.download_failed_could_not_write_file;
            case "fileMismatch" -> R.string.download_failed_invalid_file;
            case "net", "tls", "notConnected", "timeout", "stream" ->
                    R.string.download_failed_could_not_connect;
            default -> R.string.download_failed_file_not_found;
        };
    }

    private void failed(final Download download, final boolean interactive, final int toast) {
        final Message message = download.message;
        message.setTransferable(null);
        if (interactive) {
            service.showErrorToastInUi(toast);
        } else {
            service.getNotificationService().push(message);
        }
        service.updateConversationUi();
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }

    public final class Download implements Transferable {

        private final Message message;
        private final String json;
        private final String url;
        private final DebouncedInterfaceUpdater ui = new DebouncedInterfaceUpdater(service);
        private volatile int status;
        private volatile long size;
        private volatile long done;
        private boolean accepted;
        private String id;

        private Download(
                final Message message, final String json, final String url, final long size) {
            this.message = message;
            this.json = json;
            this.url = url;
            this.size = size;
        }

        private String path() {
            String name = "";
            try {
                name = new JSONObject(json).optString("name");
            } catch (final JSONException ignored) {
            }
            if (!name.isEmpty()) {
                return name;
            }
            try {
                return Strings.nullToEmpty(new URI(url).getRawPath());
            } catch (final URISyntaxException e) {
                return "";
            }
        }

        @Override
        public boolean start() {
            download(message);
            return true;
        }

        @Override
        public int getStatus() {
            return status;
        }

        @Override
        public Long getFileSize() {
            final long total = size;
            return total > 0 ? total : null;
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
                            return;
                        }
                        if (message.getTransferable() == this) {
                            message.setTransferable(null);
                            service.updateConversationUi();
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
