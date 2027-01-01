package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

public final class EventPipe {

    private final XmppConnectionService service;
    private final Account account;
    private final StateHandler stateHandler;
    private final RosterHandler rosterHandler;
    private final PresenceHandler presenceHandler;
    private final AvatarHandler avatarHandler;
    private final NickHandler nickHandler;
    private final BlockingHandler blockingHandler;
    private final BookmarkHandler bookmarkHandler;
    private final MessageHandler messageHandler;
    private final RoomHandler roomHandler;
    private final CallHandler callHandler;
    private final OmemoHandler omemoHandler;
    private final UploadHandler uploadHandler;
    private final DownloadHandler downloadHandler;
    private final FileTransferHandler fileTransferHandler;
    private final RetractionHandler retractionHandler;
    private final ReactionHandler reactionHandler;
    private final MdsHandler mdsHandler;
    private final ResultHandler resultHandler;
    private final ThreadPoolExecutor executor =
            new ThreadPoolExecutor(
                    1, 1, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), EventPipe::thread);
    private final Map<String, BiConsumer<Long, Long>> progress = new HashMap<>();

    private int generation;
    private GoGlue glue;
    private boolean sessionUp;
    private Boolean lastNetworkUp;
    private int dispatching;

    public EventPipe(
            final XmppConnectionService service,
            final Account account,
            final XmppConnection connection) {
        this.service = service;
        this.account = account;
        this.stateHandler = new StateHandler(service, account, connection);
        this.rosterHandler = new RosterHandler(account, connection);
        this.presenceHandler = new PresenceHandler(account, connection);
        this.avatarHandler = new AvatarHandler(account, connection);
        this.nickHandler = new NickHandler(service, account, connection);
        this.blockingHandler = new BlockingHandler(account, connection);
        this.bookmarkHandler = new BookmarkHandler(service, account, connection);
        this.messageHandler = new MessageHandler(service, account, connection, this);
        this.roomHandler = new RoomHandler(service, account, connection);
        this.callHandler = new CallHandler(account, connection);
        this.omemoHandler = new OmemoHandler(service, account, connection, this);
        this.uploadHandler = new UploadHandler(service, account, this);
        this.downloadHandler = new DownloadHandler(service, account, this);
        this.fileTransferHandler = new FileTransferHandler(service, account, this);
        this.retractionHandler = new RetractionHandler(service, account);
        this.reactionHandler = new ReactionHandler(service, account);
        this.mdsHandler = new MdsHandler(account, connection);
        this.resultHandler = new ResultHandler(account);
        this.executor.allowCoreThreadTimeOut(true);
    }

    private static Thread thread(final Runnable runnable) {
        return new Thread(runnable, "bisat-events");
    }

    public MessageHandler messages() {
        return messageHandler;
    }

    public OmemoHandler omemo() {
        return omemoHandler;
    }

    public UploadHandler uploads() {
        return uploadHandler;
    }

    public DownloadHandler downloads() {
        return downloadHandler;
    }

    public RoomHandler rooms() {
        return roomHandler;
    }

    public FileTransferHandler fileTransfers() {
        return fileTransferHandler;
    }

    <T> T read(final Function<GoGlue, T> read, final T none) {
        final GoGlue current = current();
        return current == null ? none : read.apply(current);
    }

    public void post(final Runnable task) {
        executor.execute(
                () -> {
                    try {
                        task.run();
                    } catch (final RuntimeException e) {
                        BisatLog.w("glue_task_failed", "account", jid(), "error", e.toString());
                    }
                });
    }

    static JSONObject parse(final String kind, final String json, final Object jid) {
        try {
            return new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", kind, "account", jid);
            return null;
        }
    }

    public int next() {
        final GoGlue old;
        final int next;
        synchronized (this) {
            next = ++generation;
            old = glue;
            glue = null;
            sessionUp = false;
        }
        post(resultHandler::stopped);
        post(messageHandler::stopped);
        post(fileTransferHandler::stopped);
        post(callHandler::stopped);
        if (old != null) {
            BisatLog.d("glue_stop", "account", jid());
            post(old::stop);
        }
        return next;
    }

    public synchronized boolean isCurrent(final int g) {
        return g == generation;
    }

    public boolean isDispatchCurrent() {
        return isCurrent(dispatching);
    }

    public synchronized void sessionUp() {
        if (dispatching == generation && glue != null) {
            sessionUp = true;
        }
    }

    public synchronized boolean retries() {
        return glue != null && sessionUp;
    }

    public void start(final int g, final String configJson) {
        synchronized (this) {
            if (g != generation) {
                BisatLog.d("glue_start_skipped", "account", jid(), "reason", "stale");
                return;
            }
            lastNetworkUp = null;
            try {
                glue =
                        BisatClient.factory.create(
                                configJson, (kind, json) -> post(() -> dispatch(g, kind, json)));
            } catch (final Exception e) {
                BisatLog.w("glue_config_rejected", "account", jid(), "error", e.getMessage());
                stateHandler.failed(StateHandler.code(String.valueOf(e.getMessage())), null);
                return;
            }
            final String alias = account.getPrivateKeyAlias();
            if (alias != null) {
                glue.setClientKey(new KeyChainClientKey(service, alias));
            }
            BisatLog.d("glue_start", "account", jid(), "client_key", alias != null);
            glue.start();
        }
    }

    public void networkChanged(final boolean up) {
        final GoGlue current;
        final boolean changed;
        synchronized (this) {
            current = glue;
            changed = current != null && (lastNetworkUp == null || lastNetworkUp != up);
            if (changed) {
                lastNetworkUp = up;
            }
        }
        if (changed) {
            BisatLog.d("glue_network_changed", "account", jid(), "up", up);
            current.networkChanged(up);
        }
    }

    public void setActive(final boolean active) {
        final GoGlue current = current();
        BisatLog.d("glue_set_active", "account", jid(), "active", active, "running", current != null);
        if (current != null) {
            current.setActive(active);
        }
    }

    public void call(
            final String op,
            final Function<GoGlue, String> call,
            final Consumer<ResultHandler.Result> onResult) {
        call(op, call, onResult, null);
    }

    public void call(
            final String op,
            final Function<GoGlue, String> call,
            final Consumer<ResultHandler.Result> onResult,
            final BiConsumer<Long, Long> onProgress) {
        post(
                () -> {
                    final GoGlue current = current();
                    if (current == null) {
                        BisatLog.d("glue_call", "account", jid(), "op", op, "running", false);
                        if (onResult != null) {
                            onResult.accept(new ResultHandler.Result(op, ResultHandler.NOT_CONNECTED));
                        }
                        return;
                    }
                    final String id;
                    try {
                        id = call.apply(current);
                    } catch (final RuntimeException e) {
                        BisatLog.w(
                                "glue_call_failed", "account", jid(), "op", op, "error", e.toString());
                        if (onResult != null) {
                            onResult.accept(new ResultHandler.Result(op, ResultHandler.FAILED));
                        }
                        return;
                    }
                    BisatLog.d("glue_call", "account", jid(), "op", op, "id", id);
                    if (onProgress != null && onResult != null) {
                        progress.put(id, onProgress);
                        resultHandler.expect(
                                id,
                                op,
                                result -> {
                                    progress.remove(id);
                                    onResult.accept(result);
                                });
                    } else if (onResult != null) {
                        resultHandler.expect(id, op, onResult);
                    }
                });
    }

    public void cancel(final String id) {
        final GoGlue current = current();
        BisatLog.d("glue_cancel", "account", jid(), "id", id, "running", current != null);
        if (current != null) {
            current.cancel(id);
        }
    }

    private synchronized GoGlue current() {
        return glue;
    }

    private void dispatch(final int g, final String kind, final String json) {
        if (!isCurrent(g)) {
            BisatLog.d("glue_event_dropped", "account", jid(), "kind", kind, "reason", "stale");
            return;
        }
        if (!kind.equals("result") && !service.getAccounts().contains(account)) {
            BisatLog.d("glue_event_dropped", "account", jid(), "kind", kind, "reason", "deleted");
            return;
        }
        dispatching = g;
        try {
            switch (kind) {
                case "state" -> stateHandler.handle(json);
                case "roster", "rosterChanged" -> rosterHandler.handle(kind, json);
                case "presence", "subscriptionRequest", "presenceError" ->
                        presenceHandler.handle(kind, json);
                case "avatar" -> avatarHandler.handle(kind, json);
                case "nick" -> nickHandler.handle(kind, json);
                case "blocklist", "blocklistChanged" -> blockingHandler.handle(kind, json);
                case "bookmark" -> bookmarkHandler.handle(kind, json);
                case "message",
                        "acked",
                        "delivered",
                        "displayed",
                        "messageError",
                        "chatState",
                        "decryptFailed",
                        "catchUpEnded",
                        "historyEnded" ->
                        messageHandler.handle(kind, json);
                case "roomJoined",
                        "roomLeft",
                        "occupant",
                        "roomSubject",
                        "roomStanzaId",
                        "roomInfoChanged",
                        "roomConfigChanged",
                        "roomInvite" ->
                        roomHandler.handle(kind, json);
                case "callIncoming",
                        "callRinging",
                        "callAccepted",
                        "callOffer",
                        "callAnswer",
                        "callRenegotiate",
                        "callCandidate",
                        "callEnded",
                        "callMissed",
                        "callContentAdd",
                        "callInfo" ->
                        callHandler.handle(kind, json);
                case "messageRetracted", "messageModerated" ->
                        retractionHandler.handle(kind, json);
                case "messageReactions" -> reactionHandler.handle(json);
                case "chatDisplayed" -> mdsHandler.handle(kind, json);
                case "fileOffer", "fileOfferEnded" -> fileTransferHandler.handle(kind, json);
                case "devices", "keyMismatch" -> omemoHandler.handle(kind, json);
                case "result" -> resultHandler.handle(kind, json);
                case "progress" -> progress(json);
                default -> BisatLog.d("glue_event_unported", "account", jid(), "kind", kind);
            }
        } catch (final RuntimeException e) {
            BisatLog.w("glue_event_failed", "account", jid(), "kind", kind, "error", e.toString());
        }
    }

    private void progress(final String json) {
        final JSONObject event = parse("progress", json, jid());
        if (event == null) {
            return;
        }
        final String id = event.optString("reqId");
        final var listener = progress.get(id);
        BisatLog.d(
                "glue_event", "kind", "progress", "account", jid(), "id", id, "waited", listener != null);
        if (listener != null) {
            listener.accept(event.optLong("done"), event.optLong("total"));
        }
    }

    static String firstUrl(final JSONObject file) {
        final JSONArray urls = file == null ? null : file.optJSONArray("urls");
        final String url = urls == null ? "" : urls.optString(0);
        return url.isEmpty() ? null : url;
    }

    static Jid jidOrNull(final String jid) {
        try {
            return Jid.of(jid);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
