package com.siproxygo.xmpp;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.common.base.Strings;
import com.google.common.collect.ClassToInstanceMap;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableSet;
import com.google.common.primitives.Ints;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import de.gultsch.common.MiniUri;
import com.siproxygo.Config;
import com.siproxygo.bisat.BisatConfig;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.DownloadHandler;
import com.siproxygo.bisat.EventPipe;
import com.siproxygo.bisat.FileTransferHandler;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.bisat.OmemoHandler;
import com.siproxygo.bisat.ResultHandler;
import com.siproxygo.bisat.RoomHandler;
import com.siproxygo.bisat.UploadHandler;
import com.siproxygo.crypto.PgpDecryptionService;
import com.siproxygo.crypto.axolotl.AxolotlService;
import com.siproxygo.entities.Account;
import com.siproxygo.persistance.DatabaseBackend;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.CryptoHelper;
import com.siproxygo.xmpp.manager.AbstractManager;
import com.siproxygo.xmpp.manager.CarbonsManager;
import com.siproxygo.xmpp.manager.DiscoManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.xmpp.manager.OAuthManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import com.siproxygo.android.xmpp.IqProcessingException;
import com.siproxygo.android.xmpp.model.Extension;
import com.siproxygo.android.xmpp.model.StreamElement;
import com.siproxygo.android.xmpp.model.csi.Indication;
import com.siproxygo.android.xmpp.model.error.Condition;
import com.siproxygo.android.xmpp.model.error.Text;
import com.siproxygo.android.xmpp.model.sm.Request;
import com.siproxygo.android.xmpp.model.stanza.Iq;
import com.siproxygo.android.xmpp.model.stanza.Presence;
import com.siproxygo.android.xmpp.model.stanza.Stanza;
import com.siproxygo.android.xmpp.processor.AccountStateProcessor;
import com.siproxygo.android.xmpp.processor.BindProcessor;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

public class XmppConnection {

    protected final Account account;
    private final Features features = new Features();
    private final XmppConnectionService mXmppConnectionService;
    private final EventPipe pipe;
    private long lastConnectionStarted = 0;
    private long lastSessionStarted = 0;
    private int attempt = 0;
    private final Consumer<Account.State> accountStateProcessor;
    private AxolotlService axolotlService;
    private final PgpDecryptionService pgpDecryptionService;
    private final Runnable bindProcessor;
    private final ClassToInstanceMap<AbstractManager> managers;

    public XmppConnection(final Account account, final XmppConnectionService service) {
        this.account = account;
        this.mXmppConnectionService = service;
        this.bindProcessor = new BindProcessor(service, this);
        this.accountStateProcessor = new AccountStateProcessor(service, this);
        this.managers = Managers.get(service, this);
        this.setAxolotlService(new AxolotlService(account, service));
        this.pgpDecryptionService = new PgpDecryptionService(service);
        this.pipe = new EventPipe(service, account, this);
    }

    private void changeState(final Account.State nextStatus) {
        synchronized (this) {
            if (account.getStatus() != nextStatus) {
                if (nextStatus == Account.State.OFFLINE
                        && account.getStatus() != Account.State.CONNECTING
                        && account.getStatus() != Account.State.ONLINE
                        && account.getStatus() != Account.State.DISABLED
                        && account.getStatus() != Account.State.LOGGED_OUT) {
                    return;
                }
                if (nextStatus == Account.State.ONLINE) {
                    this.attempt = 0;
                }
                account.setStatus(nextStatus);
            } else {
                return;
            }
        }
        this.accountStateProcessor.accept(nextStatus);
    }

    private void changeStateTerminal(final Account.State state) {
        this.pipe.next();
        this.pipe.post(() -> this.changeState(state));
    }

    private void prepareNewConnection() {
        this.lastConnectionStarted = SystemClock.elapsedRealtime();
        this.changeState(Account.State.CONNECTING);
    }

    public void post(final Runnable task) {
        this.pipe.post(task);
    }

    public void call(
            final String op,
            final Function<GoGlue, String> call,
            @Nullable final Consumer<ResultHandler.Result> onResult) {
        this.pipe.call(op, call, onResult);
    }

    public UploadHandler uploads() {
        return this.pipe.uploads();
    }

    public DownloadHandler downloads() {
        return this.pipe.downloads();
    }

    public RoomHandler rooms() {
        return this.pipe.rooms();
    }

    public FileTransferHandler fileTransfers() {
        return this.pipe.fileTransfers();
    }

    public boolean historyRunning(
            final com.siproxygo.entities.Conversation conversation,
            final XmppConnectionService.OnMoreMessagesLoaded callback) {
        return this.pipe.messages().historyRunning(conversation, callback);
    }

    public void fetchHistory(
            final com.siproxygo.entities.Conversation conversation,
            final XmppConnectionService.OnMoreMessagesLoaded callback) {
        this.pipe.messages().fetchHistory(conversation, callback);
    }

    public void sendMessage(final com.siproxygo.entities.Message message) {
        final var handler = this.pipe.messages();
        final String uuid = message.getUuid();
        final int encryption = message.getEncryption();
        final boolean omemo =
                encryption == com.siproxygo.entities.Message.ENCRYPTION_AXOLOTL;
        if (!omemo && encryption != com.siproxygo.entities.Message.ENCRYPTION_NONE) {
            refuseSend(message, "SendMessage");
            return;
        }
        final String to = message.getCounterpart().toString();
        final String options = sendOptions(message, uuid);
        final String body = message.isFileOrImage() ? "" : message.getBody();
        final String op = omemo ? "SendEncrypted" : "SendMessage";
        this.pipe.call(
                op,
                glue ->
                        omemo
                                ? glue.sendEncrypted(to, body, options)
                                : glue.sendMessage(to, body, options),
                result -> handler.sent(message, result));
    }

    public void sendRoomMessage(final com.siproxygo.entities.Message message) {
        final var handler = this.pipe.messages();
        final String uuid = message.getUuid();
        final int encryption = message.getEncryption();
        final boolean omemo =
                encryption == com.siproxygo.entities.Message.ENCRYPTION_AXOLOTL;
        if (!omemo && encryption != com.siproxygo.entities.Message.ENCRYPTION_NONE) {
            refuseSend(message, "SendRoomMessage");
            return;
        }
        final String room = message.getCounterpart().asBareJid().toString();
        final String options = sendOptions(message, uuid);
        final String body = message.isFileOrImage() ? "" : message.getBody();
        final String op = omemo ? "SendRoomEncrypted" : "SendRoomMessage";
        this.pipe.call(
                op,
                glue ->
                        omemo
                                ? glue.sendRoomEncrypted(room, body, options)
                                : glue.sendRoomMessage(room, body, options),
                result -> handler.sent(message, result));
    }

    private void refuseSend(final com.siproxygo.entities.Message message, final String op) {
        BisatLog.w(
                "glue_send_refused",
                "account",
                account.getJid().asBareJid(),
                "op",
                op,
                "encryption",
                message.getEncryption());
        final var handler = this.pipe.messages();
        final var result = new ResultHandler.Result(op, ResultHandler.ENCRYPTION_UNSUPPORTED);
        this.pipe.post(() -> handler.sent(message, result));
    }

    private String sendOptions(
            final com.siproxygo.entities.Message message, final String uuid) {
        final var options = new com.google.gson.JsonObject();
        if (message.edited()) {
            options.addProperty("replace", message.getMessageId());
        }
        if (message.isFileOrImage()) {
            final var files = new com.google.gson.JsonArray();
            files.add(sharedFile(message));
            options.add("files", files);
        }
        options.addProperty("id", uuid);
        return options.toString();
    }

    private com.google.gson.JsonObject sharedFile(
            final com.siproxygo.entities.Message message) {
        final var params = message.getFileParams();
        final var file = new com.google.gson.JsonObject();
        file.addProperty("name", mXmppConnectionService.getFileBackend().getFile(message).getName());
        file.addProperty("mediaType", Strings.nullToEmpty(message.getMimeType()));
        file.addProperty("size", params.getSize());
        file.addProperty("width", params.width);
        file.addProperty("height", params.height);
        file.addProperty("length", params.runtime);
        final var urls = new com.google.gson.JsonArray();
        urls.add(params.url);
        file.add("urls", urls);
        return file;
    }

    public void reconnect() {
        final int generation = this.pipe.next();
        this.pipe.post(
                () -> {
                    if (!this.pipe.isCurrent(generation)) {
                        return;
                    }
                    this.attempt++;
                    prepareNewConnection();
                    final var config =
                            BisatConfig.json(
                                    mXmppConnectionService,
                                    mXmppConnectionService.databaseBackend,
                                    account);
                    this.pipe.start(generation, config);
                });
    }

    public void disconnect() {
        Log.d(Config.LOGTAG, account.getJid().asBareJid() + ": disconnecting");
        this.pipe.next();
    }

    public boolean glueRetries() {
        return this.pipe.retries();
    }

    public void networkChanged(final boolean up) {
        this.pipe.networkChanged(up);
    }

    public void setActive(final boolean active) {
        this.pipe.setActive(active);
    }

    public void onGlueState(final Account.State state) {
        if (state == Account.State.CONNECTING) {
            this.lastConnectionStarted = SystemClock.elapsedRealtime();
        }
        this.changeState(state);
        if (state == Account.State.OFFLINE) {
            this.attempt = Math.max(0, this.attempt - 1);
        }
    }

    public void onGlueOnline(final boolean resumed, @Nullable final Jid bound) {
        if (account.getStatus() == Account.State.ONLINE) {
            BisatLog.d("glue_online_again", "account", account.getJid().asBareJid());
            return;
        }
        if (!this.pipe.retries() && account.isIdleOn()) {
            getManager(PresenceManager.class).idle();
        }
        this.pipe.sessionUp();
        uploads().requestService();
        getManager(MultiUserChatManager.class).requestServices();
        if (bound != null && bound.asBareJid().equals(account.getJid().asBareJid())) {
            if (account.setJid(bound)) {
                Log.d(
                        Config.LOGTAG,
                        account.getJid().asBareJid()
                                + ": jid changed during bind. updating database");
                mXmppConnectionService.databaseBackend.updateAccount(account);
            }
        } else if (bound != null) {
            BisatLog.w("glue_bound_jid_foreign", "account", account.getJid().asBareJid());
        }
        this.lastSessionStarted = SystemClock.elapsedRealtime();
        if (resumed) {
            changeStatusToOnline();
            return;
        }
        try {
            mXmppConnectionService.restoredFromDatabaseLatch.await();
        } catch (final InterruptedException e) {
            Log.d(
                    Config.LOGTAG,
                    account.getJid().asBareJid()
                            + ": interrupted while waiting for DB restore during bind");
            return;
        }
        if (!this.pipe.isDispatchCurrent()) {
            BisatLog.d("glue_online_stale", "account", account.getJid().asBareJid());
            return;
        }
        getManager(CarbonsManager.class).setEnabledOnBind(false);
        getManager(DiscoManager.class).clear();
        this.bindProcessor.run();
        changeStatusToOnline();
    }

    private void changeStatusToOnline() {
        Log.d(
                Config.LOGTAG,
                account.getJid().asBareJid() + ": online with resource " + account.getResource());
        changeState(Account.State.ONLINE);
    }

    public OAuthManager.PendingAuthorization getPendingAuthorization() {
        return getManager(OAuthManager.class).getPendingAuthorization();
    }

    public void resetEverything() {
        resetAttemptCount();
        getManager(DiscoManager.class).clear();
    }

    public void sendRequestStanza() {
        this.sendPacket(new Request());
    }

    public ListenableFuture<Iq> sendIqPacket(final Iq request) {
        return sendIqPacket(request, false);
    }

    public ListenableFuture<Iq> sendIqPacket(final Iq request, final boolean allowUnbound) {
        this.sendIqPacket(request, null, allowUnbound);
        return Futures.immediateFailedFuture(new IllegalStateException("bisat: unported iq"));
    }

    public void sendIqPacket(
            final Iq packet, final Consumer<Iq> callback, final boolean force) {
        if (packet.getId() == null) {
            packet.setId(CryptoHelper.random(9));
        }
        this.sendPacket(packet);
    }

    public void sendResultFor(final Iq request, final Extension... extensions) {
        final var from = request.getFrom();
        final var id = request.getId();
        final var response = new Iq(Iq.Type.RESULT);
        response.setTo(from);
        response.setId(id);
        for (final Extension extension : extensions) {
            response.addExtension(extension);
        }
        this.sendPacket(response);
    }

    public void sendErrorFor(final Iq request, final IqProcessingException exception) {
        final var condition = exception.getCondition();
        final var text = exception.getText();
        if (Strings.isNullOrEmpty(text)) {
            sendErrorFor(request, condition);
        } else {
            sendErrorFor(request, condition, new Text(text));
        }
    }

    public void sendErrorFor(
            final Stanza request,
            final Condition condition,
            final com.siproxygo.android.xmpp.model.error.Error.Extension... extensions) {
        sendErrorFor(request, condition, null, extensions);
    }

    public void sendErrorFor(
            final Stanza request,
            final Condition condition,
            final Text text,
            final com.siproxygo.android.xmpp.model.error.Error.Extension... extensions) {
        final var from = request.getFrom();
        final var id = request.getId();
        if (id == null) {
            return;
        }
        final var response = errorResponse(request);
        response.setTo(from);
        response.setId(id);
        final var errorTypeCode = Condition.ERROR_CONDITION_MAPPING.get(condition.getClass());
        final var error =
                response.addExtension(new com.siproxygo.android.xmpp.model.error.Error());
        if (errorTypeCode != null) {
            error.setType(errorTypeCode.errorType());
            error.setCode(errorTypeCode.legacyErrorCode());
        }
        error.setCondition(condition);
        error.addExtensions(extensions);
        if (text != null) {
            error.addText(text);
        }
        this.sendPacket(response);
    }

    private static Stanza errorResponse(final Stanza request) {
        return switch (request) {
            case Iq ignored -> new Iq(Iq.Type.ERROR);
            case com.siproxygo.android.xmpp.model.stanza.Message ignored ->
                    new com.siproxygo.android.xmpp.model.stanza.Message(
                            com.siproxygo.android.xmpp.model.stanza.Message.Type.ERROR);
            case Presence ignored -> new Presence(Presence.Type.ERROR);
            default ->
                    throw new IllegalArgumentException(
                            "Can not create error for " + request.getClass().getSimpleName());
        };
    }

    public void sendMessagePacket(final com.siproxygo.android.xmpp.model.stanza.Message packet) {
        this.sendPacket(packet);
    }

    public void sendPresencePacket(final Presence packet) {
        this.sendPacket(packet);
    }

    public void send(final Indication indication) {
        this.sendPacket(indication);
    }

    private void sendPacket(final StreamElement packet) {
        final var children = packet.getChildren();
        final String namespace = children.isEmpty() ? "none" : children.get(0).getNamespace();
        BisatLog.d(
                "unported",
                "account",
                account.getJid().asBareJid(),
                "stanza",
                packet.getName(),
                "namespace",
                namespace);
    }

    public <M extends AbstractManager> M getManager(final Class<M> clazz) {
        return this.managers.getInstance(clazz);
    }

    public Set<Jid> getMucServersWithholdAccount() {
        final var services = getManager(MultiUserChatManager.class).getServices();
        return ImmutableSet.copyOf(
                Collections2.filter(services, s -> !s.equals(account.getDomain())));
    }

    public int getTimeToNextAttempt(final boolean aggressive) {
        final int interval;
        if (aggressive) {
            interval = Math.min((int) (3 * Math.pow(1.3, attempt)), 60);
        } else {
            final int additionalTime =
                    account.getLastErrorStatus() == Account.State.POLICY_VIOLATION ? 3 : 0;
            interval = Math.min((int) (25 * Math.pow(1.3, (additionalTime + attempt))), 300);
        }
        final var connectionDuration = Ints.saturatedCast(getConnectionDuration() / 1000);
        return interval - connectionDuration;
    }

    public int getAttempt() {
        return this.attempt;
    }

    public Features getFeatures() {
        return this.features;
    }

    public long getLastSessionEstablished() {
        final long diff = SystemClock.elapsedRealtime() - this.lastSessionStarted;
        return System.currentTimeMillis() - diff;
    }

    public boolean hasSessionEstablished() {
        return this.lastSessionStarted != 0;
    }

    public long getConnectionDuration() {
        return SystemClock.elapsedRealtime() - this.lastConnectionStarted;
    }

    public void resetAttemptCount() {
        this.attempt = 0;
        if (account.getStatus() != Account.State.CONNECTING) {
            this.lastConnectionStarted = 0;
        }
    }

    public StanzaRxTx getStanzaRxTx() {
        return new StanzaRxTx(0, 0);
    }

    public void triggerConnectionTimeout() {
        final var duration = getConnectionDuration();
        Log.d(
                Config.LOGTAG,
                account.getJid().asBareJid() + ": connection timeout after " + duration + "ms");

        this.lastConnectionStarted = SystemClock.elapsedRealtime();

        this.changeStateTerminal(Account.State.CONNECTION_TIMEOUT);
    }

    public boolean fromServer(final Stanza stanza) {
        final var account = this.account.getJid();
        final Jid from = stanza.getFrom();
        return from == null
                || from.equals(account.getDomain())
                || from.equals(account.asBareJid())
                || from.equals(account);
    }

    public boolean fromAccount(final Stanza stanza) {
        final var account = this.account.getJid();
        final Jid from = stanza.getFrom();
        return from == null || from.asBareJid().equals(account.asBareJid());
    }

    public boolean isConnectedToInternet() {
        return true;
    }

    public AxolotlService getAxolotlService() {
        return this.axolotlService;
    }

    public OmemoHandler omemo() {
        return this.pipe.omemo();
    }

    public PgpDecryptionService getPgpDecryptionService() {
        return this.pgpDecryptionService;
    }

    public void setAxolotlService(AxolotlService axolotlService) {
        this.axolotlService = axolotlService;
    }

    public void processOauthRedirect(final MiniUri.Application uri) {
        final var future = getManager(OAuthManager.class).processOauthRedirect(uri);
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final OAuthManager.TokenResponse result) {
                        account.setOauthAccessToken(result.accessToken());
                        changeStateTerminal(Account.State.REGISTRATION_SUCCESSFUL);
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(Config.LOGTAG, "could not exchange token", t);
                        changeStateTerminal(Account.State.UNAUTHORIZED);
                    }
                },
                MoreExecutors.directExecutor());
    }

    public record StanzaRxTx(int rx, int tx) {}

    public abstract static class Delegate {

        protected final Context context;
        protected final XmppConnection connection;

        protected Delegate(final Context context, final XmppConnection connection) {
            this.context = context;
            this.connection = connection;
        }

        protected Account getAccount() {
            return connection.account;
        }

        protected DatabaseBackend getDatabase() {
            return DatabaseBackend.getInstance(context);
        }

        protected <T extends AbstractManager> T getManager(final Class<T> type) {
            return connection.getManager(type);
        }
    }

    public class Features {

        public boolean sm() {
            return true;
        }

        public boolean bind2() {
            return false;
        }

        public boolean sasl2() {
            return false;
        }

        public String loginMechanism() {
            return null;
        }
    }
}
