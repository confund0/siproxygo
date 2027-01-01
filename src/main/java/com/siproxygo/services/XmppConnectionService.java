package com.siproxygo.services;

import static com.siproxygo.utils.Compatibility.s;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.PowerManager.WakeLock;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.provider.ContactsContract;
import android.security.KeyChain;
import android.util.Log;
import android.util.LruCache;
import android.util.Pair;
import androidx.annotation.NonNull;
import androidx.core.app.RemoteInput;
import androidx.core.content.ContextCompat;
import com.google.common.base.Objects;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Maps;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;
import de.gultsch.common.MiniUri;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.Conversations;
import com.siproxygo.R;
import com.siproxygo.android.JabberIdContact;
import com.siproxygo.bisat.BisatConfig;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.ChatAddress;
import com.siproxygo.bisat.OmemoHandler;
import com.siproxygo.bisat.GlueException;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.crypto.OmemoSetting;
import com.siproxygo.crypto.PgpDecryptionService;
import com.siproxygo.crypto.PgpEngine;
import com.siproxygo.crypto.axolotl.AxolotlService;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Blockable;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.entities.PresenceTemplate;
import com.siproxygo.entities.Presences;
import com.siproxygo.http.HttpConnectionManager;
import com.siproxygo.http.ServiceOutageStatus;
import com.siproxygo.persistance.DatabaseBackend;
import com.siproxygo.persistance.FileBackend;
import com.siproxygo.receiver.SystemEventReceiver;
import com.siproxygo.ui.ChooseAccountForProfilePictureActivity;
import com.siproxygo.ui.RtpSessionActivity;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.ui.interfaces.OnAvatarPublication;
import com.siproxygo.ui.interfaces.OnMediaLoaded;
import com.siproxygo.ui.interfaces.OnSearchResultsAvailable;
import com.siproxygo.utils.AccountUtils;
import com.siproxygo.utils.Compatibility;
import com.siproxygo.utils.ConversationsFileObserver;
import com.siproxygo.utils.CryptoHelper;
import com.siproxygo.utils.MimeUtils;
import com.siproxygo.utils.NetworkManager;
import com.siproxygo.utils.QuickLoader;
import com.siproxygo.utils.ReplacingSerialSingleThreadExecutor;
import com.siproxygo.utils.Resolver;
import com.siproxygo.utils.SerialSingleThreadExecutor;
import com.siproxygo.utils.TorServiceUtils;
import com.siproxygo.utils.WakeLockHelper;
import com.siproxygo.xml.LocalizedContent;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.OnContactStatusChanged;
import com.siproxygo.xmpp.OnKeyStatusUpdated;
import com.siproxygo.xmpp.OnUpdateBlocklist;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.jingle.AbstractJingleConnection;
import com.siproxygo.xmpp.jingle.JingleRtpConnection;
import com.siproxygo.xmpp.jingle.Media;
import com.siproxygo.xmpp.jingle.RtpEndUserState;
import com.siproxygo.xmpp.manager.ActivityManager;
import com.siproxygo.xmpp.manager.AvatarManager;
import com.siproxygo.xmpp.manager.BlockingManager;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.xmpp.manager.ChatStateManager;
import com.siproxygo.xmpp.manager.ClientStateIndicationManager;
import com.siproxygo.xmpp.manager.DisplayedManager;
import com.siproxygo.xmpp.manager.JingleManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.xmpp.manager.PepManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import com.siproxygo.xmpp.manager.RosterManager;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.ImmutableBookmark;
import com.siproxygo.android.xmpp.model.stanza.Iq;
import java.io.File;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import me.leolin.shortcutbadger.ShortcutBadger;
import org.json.JSONException;
import org.json.JSONObject;
import org.jxmpp.stringprep.libidn.LibIdnXmppStringprep;
import org.openintents.openpgp.IOpenPgpService2;
import org.openintents.openpgp.util.OpenPgpApi;
import org.openintents.openpgp.util.OpenPgpServiceConnection;

public class XmppConnectionService extends Service {

    public static final String ACTION_REPLY_TO_CONVERSATION = "reply_to_conversations";
    public static final String ACTION_MARK_AS_READ = "mark_as_read";
    public static final String ACTION_JOIN_INVITE = "join_invite";
    public static final String ACTION_REJECT_INVITE = "reject_invite";
    public static final String ACTION_BLOCK_INVITE = "block_invite";
    public static final String ACTION_ALLOW_INVITE = "allow_invite";
    public static final String ACTION_DENY_INVITE = "deny_invite";
    public static final String ACTION_SNOOZE = "snooze";
    public static final String ACTION_CLEAR_MESSAGE_NOTIFICATION = "clear_message_notification";
    public static final String ACTION_CLEAR_MISSED_CALL_NOTIFICATION =
            "clear_missed_call_notification";
    public static final String ACTION_DISMISS_ERROR_NOTIFICATIONS = "dismiss_error";
    public static final String ACTION_TRY_AGAIN = "try_again";

    public static final String ACTION_TEMPORARILY_DISABLE = "temporarily_disable";
    public static final String ACTION_DISMISS_CALL = "dismiss_call";
    public static final String ACTION_END_CALL = "end_call";
    public static final String ACTION_CALL_INTEGRATION_SERVICE_STARTED =
            "call_integration_service_started";
    public static final String ACTION_PING = "com.siproxygo.PING";
    public static final String ACTION_PING_IDLE = "com.siproxygo.PING_IDLE";
    public static final String ACTION_PING_INTERNAL = "com.siproxygo.PING_INTERNAL";
    public static final String ACTION_POST_CONNECTIVITY_CHANGE =
            "com.siproxygo.POST_CONNECTIVITY_CHANGE";
    public static final String ACTION_QUICK_LOG = "com.siproxygo.QUICK_LOG";


    public final CountDownLatch restoredFromDatabaseLatch = new CountDownLatch(1);
    private static final Executor FILE_OBSERVER_EXECUTOR = Executors.newSingleThreadExecutor();
    public static final Executor FILE_ATTACHMENT_EXECUTOR = Executors.newSingleThreadExecutor();

    public final ScheduledExecutorService internalPingExecutor =
            Executors.newSingleThreadScheduledExecutor();
    private static final SerialSingleThreadExecutor VIDEO_COMPRESSION_EXECUTOR =
            new SerialSingleThreadExecutor("VideoCompression");
    private final SerialSingleThreadExecutor mDatabaseWriterExecutor =
            new SerialSingleThreadExecutor("DatabaseWriter");
    public static final SerialSingleThreadExecutor DATABASE_READER =
            new SerialSingleThreadExecutor("DatabaseReader");
    private final SerialSingleThreadExecutor mNotificationExecutor =
            new SerialSingleThreadExecutor("NotificationExecutor");
    private final IBinder mBinder = new XmppConnectionBinder();
    private final List<Conversation> conversations = new CopyOnWriteArrayList<>();
    public DatabaseBackend databaseBackend;
    private final ReplacingSerialSingleThreadExecutor mContactMergerExecutor =
            new ReplacingSerialSingleThreadExecutor("ContactMerger");

    private final AppSettings appSettings = new AppSettings(this);
    private final FileBackend fileBackend = new FileBackend(this);
    private MemorizingTrustManager mMemorizingTrustManager;
    private final NotificationService mNotificationService = new NotificationService(this);
    private final ChannelDiscoveryService mChannelDiscoveryService =
            new ChannelDiscoveryService(this);
    private final ShortcutService mShortcutService = new ShortcutService(this);
    private final AtomicBoolean mInitialAddressbookSyncCompleted = new AtomicBoolean(false);
    private final AtomicBoolean mOngoingVideoTranscoding = new AtomicBoolean(false);
    private final AtomicBoolean mForceDuringOnCreate = new AtomicBoolean(false);
    private final AtomicReference<OngoingCall> ongoingCall = new AtomicReference<>();
    public OnContactStatusChanged onContactStatusChanged =
            (contact, online) -> {
                final var conversation = find(contact);
                if (conversation == null) {
                    return;
                }
                if (online) {
                    if (contact.getPresences().size() == 1) {
                        sendUnsentMessages(conversation);
                    }
                }
            };
    private List<Account> accounts;
    private final HttpConnectionManager mHttpConnectionManager = new HttpConnectionManager(this);
    private final AvatarService mAvatarService = new AvatarService(this);
    private final QuickConversationsService mQuickConversationsService =
            new QuickConversationsService(this);
    private final ConversationsFileObserver fileObserver =
            new ConversationsFileObserver(this, this::markFileDeleted);
    private boolean destroyed = false;
    private static final String SETTING_LAST_ACTIVITY_TS = "last_activity_timestamp";
    private long mLastActivity = 0;

    private int unreadCount = -1;

    private final Set<OnConversationUpdate> mOnConversationUpdates =
            Collections.newSetFromMap(new WeakHashMap<OnConversationUpdate, Boolean>());
    private final Set<OnShowErrorToast> mOnShowErrorToasts =
            Collections.newSetFromMap(new WeakHashMap<OnShowErrorToast, Boolean>());
    private final Set<OnAccountUpdate> mOnAccountUpdates =
            Collections.newSetFromMap(new WeakHashMap<OnAccountUpdate, Boolean>());
    private final Set<OnRosterUpdate> mOnRosterUpdates =
            Collections.newSetFromMap(new WeakHashMap<OnRosterUpdate, Boolean>());
    private final Set<OnUpdateBlocklist> mOnUpdateBlocklist =
            Collections.newSetFromMap(new WeakHashMap<OnUpdateBlocklist, Boolean>());
    private final Set<OnMucRosterUpdate> mOnMucRosterUpdate =
            Collections.newSetFromMap(new WeakHashMap<OnMucRosterUpdate, Boolean>());
    private final Set<OnKeyStatusUpdated> mOnKeyStatusUpdated =
            Collections.newSetFromMap(new WeakHashMap<OnKeyStatusUpdated, Boolean>());
    private final Set<OnJingleRtpConnectionUpdate> onJingleRtpConnectionUpdate =
            Collections.newSetFromMap(new WeakHashMap<OnJingleRtpConnectionUpdate, Boolean>());

    private final Object LISTENER_LOCK = new Object();

    public final Set<String> FILENAMES_TO_IGNORE_DELETION = new HashSet<>();

    private final AtomicLong mLastExpiryRun = new AtomicLong(0);

    private OpenPgpServiceConnection pgpServiceConnection;
    private PgpEngine mPgpEngine = null;
    private WakeLock wakeLock;
    private LruCache<String, Bitmap> mBitmapCache;
    private final BroadcastReceiver mInternalEventReceiver = new InternalEventReceiver();
    private final BroadcastReceiver mInternalRestrictedEventReceiver =
            new RestrictedEventReceiver(List.of(TorServiceUtils.ACTION_STATUS));
    private final BroadcastReceiver mInternalScreenEventReceiver = new InternalEventReceiver();

    public void startOngoingVideoTranscodingForegroundNotification() {
        mOngoingVideoTranscoding.set(true);
        toggleForegroundService();
    }

    public void stopOngoingVideoTranscodingForegroundNotification() {
        mOngoingVideoTranscoding.set(false);
        toggleForegroundService();
    }

    public PgpEngine getPgpEngine() {
        if (pgpServiceConnection != null && pgpServiceConnection.isBound()) {
            if (this.mPgpEngine == null) {
                this.mPgpEngine =
                        new PgpEngine(
                                new OpenPgpApi(
                                        getApplicationContext(), pgpServiceConnection.getService()),
                                this);
            }
            return mPgpEngine;
        } else {
            return null;
        }
    }

    public OpenPgpApi getOpenPgpApi() {
        if (pgpServiceConnection != null && pgpServiceConnection.isBound()) {
            return new OpenPgpApi(this, pgpServiceConnection.getService());
        } else {
            return null;
        }
    }

    public AppSettings getAppSettings() {
        return this.appSettings;
    }

    public FileBackend getFileBackend() {
        return this.fileBackend;
    }

    public AvatarService getAvatarService() {
        return this.mAvatarService;
    }

    public ListenableFuture<Void> attachLocationToConversation(
            final Conversation conversation, final Uri uri) {
        final var encryption = conversation.getNextEncryption();
        final Message message = new Message(conversation, uri.toString(), encryption);
        Message.configurePrivateMessage(message);
        return encryptIfNeededAndSend(message);
    }

    public ListenableFuture<Void> attachFileToConversation(
            final Conversation conversation, final Uri uri, final String type) {
        final Message message;
        if (conversation.getNextEncryption() == Message.ENCRYPTION_PGP) {
            message = new Message(conversation, "", Message.ENCRYPTION_DECRYPTED);
        } else {
            message = new Message(conversation, "", conversation.getNextEncryption());
        }
        if (!Message.configurePrivateFileMessage(message)) {
            message.setCounterpart(conversation.getNextCounterpart());
            message.setType(Message.TYPE_FILE);
        }
        final var future = submitAttachToConversation(uri, type, message);
        return Futures.transformAsync(
                future, v -> encryptIfNeededAndSend(message), MoreExecutors.directExecutor());
    }

    private ListenableFuture<Void> submitAttachToConversation(
            final Uri uri, final String type, final Message message) {
        final AttachFileToConversationRunnable runnable =
                new AttachFileToConversationRunnable(this, uri, type, message);
        if (runnable.isVideoMessage()) {
            return Futures.submit(runnable, VIDEO_COMPRESSION_EXECUTOR);
        } else {
            return Futures.submit(runnable, FILE_ATTACHMENT_EXECUTOR);
        }
    }

    public ListenableFuture<Void> attachImageToConversation(
            final Conversation conversation, final Uri uri, final String type) {
        final var messageUuid = FileBackend.getMessageUuid(this, uri);
        if (messageUuid.isPresent()) {
            return attachFileToConversation(conversation, uri, type);
        }
        final String mimeType = MimeUtils.guessMimeTypeFromUriAndMime(this, uri, type);
        final String compressPictures = getCompressPicturesPreference();

        if ("never".equals(compressPictures)
                || (mimeType != null && mimeType.endsWith("/gif"))
                || getFileBackend().unusualBounds(uri)) {
            Log.d(
                    Config.LOGTAG,
                    conversation.getAccount().getJid().asBareJid()
                            + ": not compressing picture. sending as file");
            return attachFileToConversation(conversation, uri, mimeType);
        }
        final Message message;
        if (conversation.getNextEncryption() == Message.ENCRYPTION_PGP) {
            message = new Message(conversation, "", Message.ENCRYPTION_DECRYPTED);
        } else {
            message = new Message(conversation, "", conversation.getNextEncryption());
        }
        if (!Message.configurePrivateFileMessage(message)) {
            message.setCounterpart(conversation.getNextCounterpart());
            message.setType(Message.TYPE_IMAGE);
        }
        Log.d(Config.LOGTAG, "attachImage: type=" + message.getType());
        final var imageCopyFuture =
                Futures.submit(
                        () -> getFileBackend().copyImageToPrivateStorage(message, uri),
                        FILE_ATTACHMENT_EXECUTOR);
        final var future =
                Futures.catchingAsync(
                        imageCopyFuture,
                        FileBackend.ImageCompressionException.class,
                        ex -> {
                            message.setType(Message.TYPE_FILE);
                            return submitAttachToConversation(uri, type, message);
                        },
                        MoreExecutors.directExecutor());
        return Futures.transformAsync(
                future, v -> encryptIfNeededAndSend(message), MoreExecutors.directExecutor());
    }

    public Conversation find(Bookmark bookmark) {
        return find(bookmark.getAccount(), bookmark.getAddress());
    }

    public Conversation find(final Account account, final Jid jid) {
        return find(getConversations(), account, jid);
    }

    public void search(
            final List<String> term,
            final String uuid,
            final OnSearchResultsAvailable onSearchResultsAvailable) {
        MessageSearchTask.search(this, term, uuid, onSearchResultsAvailable);
    }

    @Override
    public int onStartCommand(final Intent intent, int flags, int startId) {
        final String action = Strings.nullToEmpty(intent == null ? null : intent.getAction());
        final boolean needsForegroundService =
                intent != null
                        && intent.getBooleanExtra(
                                Compatibility.EXTRA_NEEDS_FOREGROUND_SERVICE, false);
        if (needsForegroundService) {
            Log.d(
                    Config.LOGTAG,
                    "toggle forced foreground service after receiving event (action="
                            + action
                            + ")");
            toggleForegroundService(true);
        }
        final String uuid = intent == null ? null : intent.getStringExtra("uuid");
        switch (action) {
            case ConnectivityManager.CONNECTIVITY_ACTION:
                if (new NetworkManager(this).getHint() == NetworkManager.Hint.ACTIVE) {
                    if (Config.POST_CONNECTIVITY_CHANGE_PING_INTERVAL > 0) {
                        schedulePostConnectivityChange();
                    }
                    if (Config.RESET_ATTEMPT_COUNT_ON_NETWORK_CHANGE) {
                        resetAllAttemptCounts(true);
                    }
                    Resolver.clearCache();
                }
                break;
            case Intent.ACTION_SHUTDOWN:
                logoutAndSave(true);
                return START_NOT_STICKY;
            case ACTION_CLEAR_MESSAGE_NOTIFICATION:
                mNotificationExecutor.execute(() -> {
                    try {
                        final Conversation c = findConversationByUuid(uuid);
                        if (c != null) {
                            mNotificationService.clearMessages(c);
                        } else {
                            mNotificationService.clearMessages();
                        }
                        restoredFromDatabaseLatch.await();

                    } catch (InterruptedException e) {
                        Log.d(Config.LOGTAG, "unable to process clear message notification");
                    }
                });
                break;
            case ACTION_CLEAR_MISSED_CALL_NOTIFICATION:
                mNotificationExecutor.execute(() -> {
                    try {
                        final Conversation c = findConversationByUuid(uuid);
                        if (c != null) {
                            mNotificationService.clearMissedCalls(c);
                        } else {
                            mNotificationService.clearMissedCalls();
                        }
                        restoredFromDatabaseLatch.await();

                    } catch (InterruptedException e) {
                        Log.d(Config.LOGTAG, "unable to process clear missed call notification");
                    }
                });
                break;
            case ACTION_DISMISS_CALL:
                {
                    final String sessionId =
                            intent == null
                                    ? null
                                    : intent.getStringExtra(RtpSessionActivity.EXTRA_SESSION_ID);
                    rejectRtpSession(sessionId);
                    break;
                }
            case TorServiceUtils.ACTION_STATUS:
                final String status =
                        intent == null ? null : intent.getStringExtra(TorServiceUtils.EXTRA_STATUS);
                if ("ON".equals(status)) {
                    handleOrbotStartedEvent();
                    return START_STICKY;
                }
                break;
            case ACTION_END_CALL:
                {
                    final String sessionId =
                            intent == null
                                    ? null
                                    : intent.getStringExtra(RtpSessionActivity.EXTRA_SESSION_ID);
                    endRtpSession(sessionId);
                }
                break;
            case ACTION_DISMISS_ERROR_NOTIFICATIONS:
                dismissErrorNotifications();
                break;
            case ACTION_TRY_AGAIN:
                resetAllAttemptCounts(false);
                break;
            case ACTION_REPLY_TO_CONVERSATION:
                final Bundle remoteInput =
                        intent == null ? null : RemoteInput.getResultsFromIntent(intent);
                if (remoteInput == null) {
                    break;
                }
                final CharSequence body = remoteInput.getCharSequence("text_reply");
                final boolean dismissNotification =
                        intent.getBooleanExtra("dismiss_notification", false);
                final String lastMessageUuid = intent.getStringExtra("last_message_uuid");
                if (body == null || body.length() <= 0) {
                    break;
                }
                mNotificationExecutor.execute(() -> {
                    try {
                        restoredFromDatabaseLatch.await();
                        final Conversation c = findConversationByUuid(uuid);
                        if (c != null) {
                            directReply(c, body.toString(), lastMessageUuid, dismissNotification);
                        }
                    } catch (InterruptedException e) {
                        Log.d(Config.LOGTAG, "unable to process direct reply");
                    }
                });
                break;
            case ACTION_MARK_AS_READ:
                mNotificationExecutor.execute(() -> {
                    final Conversation c = findConversationByUuid(uuid);
                    if (c == null) {
                        Log.d(
                                Config.LOGTAG,
                                "received mark read intent for unknown conversation ("
                                        + uuid
                                        + ")");
                        return;
                    }
                    try {
                        restoredFromDatabaseLatch.await();
                        sendReadMarker(c, null);
                    } catch (InterruptedException e) {
                        Log.d(
                                Config.LOGTAG,
                                "unable to process notification read marker for"
                                        + " conversation "
                                        + c.getName());
                    }
                });
                break;
            case ACTION_JOIN_INVITE:
            case ACTION_REJECT_INVITE:
            case ACTION_BLOCK_INVITE:
            case ACTION_ALLOW_INVITE:
            case ACTION_DENY_INVITE:
                {
                    final String accountUuid =
                            intent == null ? null : intent.getStringExtra("account");
                    final String inviteUuid =
                            intent == null ? null : intent.getStringExtra("invite");
                    final Account inviteAccount =
                            accountUuid == null ? null : findAccountByUuid(accountUuid);
                    if (inviteAccount == null
                            || inviteUuid == null
                            || inviteAccount.getXmppConnection() == null) {
                        BisatLog.d(
                                "invite_action_unknown",
                                "action",
                                action,
                                "account",
                                accountUuid,
                                "invite",
                                inviteUuid);
                        break;
                    }
                    final var connection = inviteAccount.getXmppConnection();
                    if (ACTION_ALLOW_INVITE.equals(action) || ACTION_DENY_INVITE.equals(action)) {
                        connection.getManager(PresenceManager.class).inviteAction(inviteUuid, action);
                    } else {
                        connection
                                .getManager(MultiUserChatManager.class)
                                .inviteAction(inviteUuid, action);
                    }
                }
                break;
            case ACTION_SNOOZE:
                mNotificationExecutor.execute(() -> {
                    final Conversation c = findConversationByUuid(uuid);
                    if (c == null) {
                        Log.d(
                                Config.LOGTAG,
                                "received snooze intent for unknown conversation (" + uuid + ")");
                        return;
                    }
                    c.setMutedTill(Instant.now().plus(Duration.ofMinutes(30)));
                    mNotificationService.clearMessages(c);
                    updateConversation(c);
                });
            case AudioManager.RINGER_MODE_CHANGED_ACTION:
            case NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED:
                if (appSettings.isDndSyncSystem() && appSettings.isAutomaticAvailability()) {
                    refreshAllPresences();
                }
                break;
            case Intent.ACTION_SCREEN_ON:
                deactivateGracePeriod();
            case Intent.ACTION_USER_PRESENT:
            case Intent.ACTION_SCREEN_OFF:
                if (appSettings.isAwayWhenScreenLocked() && appSettings.isAutomaticAvailability()) {
                    refreshAllPresences();
                }
                break;
            case ACTION_PING_IDLE:
                scheduleNextIdlePing();
                break;
            case ACTION_QUICK_LOG:
                final String message = intent == null ? null : intent.getStringExtra("message");
                if (message != null && Config.QUICK_LOG) {
                    quickLog(message);
                }
                break;
            case Intent.ACTION_SEND:
                final Uri uri = intent == null ? null : intent.getData();
                if (uri != null) {
                    Log.d(Config.LOGTAG, "received uri permission for " + uri);
                }
                return START_STICKY;
            case ACTION_TEMPORARILY_DISABLE:
                toggleSoftDisabled(true);
                if (checkListeners()) {
                    stopSelf();
                }
                return START_NOT_STICKY;
        }
        try {
            internalPingExecutor.execute(() -> manageAccountConnectionStates(action));
        } catch (final RejectedExecutionException e) {
            Log.e(Config.LOGTAG, "can not schedule connection states manager");
        }
        if (SystemClock.elapsedRealtime() - mLastExpiryRun.get() >= Config.EXPIRY_INTERVAL) {
            expireOldMessages();
        }
        return START_STICKY;
    }

    private void rejectRtpSession(final String sessionId) {
        Log.d(Config.LOGTAG, "received intent to dismiss call with session id " + sessionId);
        for (final var account : this.accounts) {
            final var jingleManager = account.getXmppConnection().getManager(JingleManager.class);
            jingleManager.rejectRtpSession(sessionId);
        }
    }

    public JingleRtpConnection getOngoingRtpConnection() {
        for (final var account : this.accounts) {
            final var jingleManager = account.getXmppConnection().getManager(JingleManager.class);
            final var ongoing = jingleManager.getOngoingRtpConnection();
            if (ongoing != null) {
                return ongoing;
            }
        }
        return null;
    }

    private void endRtpSession(final String sessionId) {
        Log.d(Config.LOGTAG, "received intent to end call with session id " + sessionId);
        for (final var account : this.accounts) {
            final var jingleManager = account.getXmppConnection().getManager(JingleManager.class);
            jingleManager.endRtpSession(sessionId);
        }
    }

    private void quickLog(final String message) {
        if (Strings.isNullOrEmpty(message)) {
            return;
        }
        final Account account = AccountUtils.getFirstEnabled(this);
        if (account == null) {
            return;
        }
        final Conversation conversation =
                findOrCreateConversation(account, Config.BUG_REPORTS, false, true);
        final Message report = new Message(conversation, message, Message.ENCRYPTION_NONE);
        report.setStatus(Message.STATUS_RECEIVED);
        conversation.add(report);
        databaseBackend.createMessage(report);
        updateConversationUi();
    }

    public void manageAccountConnectionStatesInternal() {
        manageAccountConnectionStates(ACTION_PING_INTERNAL);
    }

    private synchronized void manageAccountConnectionStates(final String action) {
        WakeLockHelper.acquire(wakeLock);
        final boolean connectivityChange = ConnectivityManager.CONNECTIVITY_ACTION.equals(action);
        final boolean networkUp = new NetworkManager(this).getHint() == NetworkManager.Hint.ACTIVE;
        for (final Account account : accounts) {
            if (connectivityChange) {
                account.getXmppConnection().networkChanged(networkUp);
            }
            processAccountState(account, networkUp, !connectivityChange);
        }
        WakeLockHelper.release(wakeLock);
    }

    private void handleOrbotStartedEvent() {
        for (final Account account : accounts) {
            if (account.getStatus() == Account.State.PROXY_NOT_AVAILABLE) {
                reconnectAccount(account);
            }
        }
    }

    private void processAccountState(
            final Account account, final boolean networkUp, final boolean nudge) {
        final var connection = account.getXmppConnection();
        if (!account.getStatus().isAttemptReconnect()) {
            return;
        }
        final var requestCode = account.getUuid().hashCode();
        if (account.getStatus() == Account.State.ONLINE) {
            if (nudge) {
                connection.networkChanged(networkUp);
            }
            this.scheduleWakeUpCall(Config.PING_MAX_INTERVAL * 1000L, requestCode);
        } else if (account.getStatus() == Account.State.OFFLINE) {
            if (connection.glueRetries()) {
                if (nudge) {
                    connection.networkChanged(networkUp);
                }
                this.scheduleWakeUpCall(Config.PING_MAX_INTERVAL * 1000L, requestCode);
            } else {
                reconnectAccount(account);
            }
        } else if (account.getStatus() == Account.State.CONNECTING) {
            final var connectionDuration = connection.getConnectionDuration();
            final var connectionTimeout = Config.CONNECT_TIMEOUT * 1000L - connectionDuration;
            if (connectionTimeout < 0) {
                connection.triggerConnectionTimeout();
            } else {
                scheduleWakeUpCall(connectionTimeout, requestCode);
            }
        } else {
            final boolean aggressive =
                    account.getStatus() == Account.State.SEE_OTHER_HOST
                            || connection.getManager(JingleManager.class).hasJingleRtpConnection();
            if (connection.getTimeToNextAttempt(aggressive) <= 0) {
                reconnectAccount(account);
            }
        }
    }

    private void toggleSoftDisabled(final boolean softDisabled) {
        for (final Account account : this.accounts) {
            if (account.isEnabled()) {
                if (account.setOption(Account.OPTION_SOFT_DISABLED, softDisabled)) {
                    updateAccount(account);
                }
            }
        }
    }

    public void fetchServiceOutageStatus(final Account account) {
        account.getXmppConnection()
                .call(
                        "OutageStatus",
                        GoGlue::outageStatus,
                        result -> {
                            final var jid = account.getJid().asBareJid();
                            if (!result.ok()) {
                                BisatLog.d(
                                        "outage_status_failed",
                                        "account",
                                        jid,
                                        "error",
                                        result.error());
                                return;
                            }
                            final ServiceOutageStatus sos;
                            try {
                                sos = ServiceOutageStatus.of(new JSONObject(result.value()));
                            } catch (final JSONException e) {
                                BisatLog.w("outage_status_bad", "account", jid);
                                return;
                            }
                            BisatLog.d("outage_status", "account", jid, "status", sos);
                            account.setServiceOutageStatus(sos);
                            updateAccountUi();
                        });
    }

    public void discoverChannels(
            String query,
            ChannelDiscoveryService.Method method,
            Set<String> domains,
            ChannelDiscoveryService.OnChannelSearchResultsFound onChannelSearchResultsFound) {
        mChannelDiscoveryService.discover(
                Strings.nullToEmpty(query).trim(), method, domains, onChannelSearchResultsFound);
    }

    public boolean isDataSaverDisabled() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return true;
        }
        final ConnectivityManager connectivityManager = getSystemService(ConnectivityManager.class);
        return !Compatibility.isActiveNetworkMetered(connectivityManager)
                || Compatibility.getRestrictBackgroundStatus(connectivityManager)
                        == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED;
    }

    private ListenableFuture<Void> directReply(
            final Conversation conversation,
            final String body,
            final String lastMessageUuid,
            final boolean dismissAfterReply) {
        final Message inReplyTo =
                lastMessageUuid == null ? null : conversation.findMessageWithUuid(lastMessageUuid);
        final Message message = new Message(conversation, body, conversation.getNextEncryption());
        if (inReplyTo != null && inReplyTo.isPrivateMessage()) {
            Message.configurePrivateMessage(message, inReplyTo.getCounterpart());
        }
        message.markUnread();
        final var future = encryptIfNeededAndSend(message);
        return Futures.transform(
                future,
                v -> {
                    if (dismissAfterReply) {
                        markRead(conversation, true);
                    } else {
                        mNotificationService.pushFromDirectReply(message);
                    }
                    return null;
                },
                MoreExecutors.directExecutor());
    }

    private String getCompressPicturesPreference() {
        return getPreferences()
                .getString(
                        "picture_compression",
                        getResources().getString(R.string.picture_compression));
    }

    private void resetAllAttemptCounts(final boolean reallyAll) {
        for (final var account : accounts) {
            if (account.hasErrorStatus() || reallyAll) {
                Log.d(Config.LOGTAG, account.getJid().asBareJid() + ": resetting attempt count");
                final var connection = account.getXmppConnection();
                connection.resetAttemptCount();
            }
            if (account.setShowErrorNotification(true)) {
                mDatabaseWriterExecutor.execute(() -> databaseBackend.updateAccount(account));
            }
        }
        mNotificationService.updateErrorNotification();
    }

    private void dismissErrorNotifications() {
        for (final Account account : this.accounts) {
            if (account.hasErrorStatus()) {
                Log.d(
                        Config.LOGTAG,
                        account.getJid().asBareJid() + ": dismissing error notification");
                if (account.setShowErrorNotification(false)) {
                    mDatabaseWriterExecutor.execute(() -> databaseBackend.updateAccount(account));
                }
            }
        }
    }

    private void expireOldMessages() {
        expireOldMessages(false);
    }

    public void expireOldMessages(final boolean resetHasMessagesLeftOnServer) {
        mLastExpiryRun.set(SystemClock.elapsedRealtime());
        final ListenableFuture<List<DatabaseBackend.FilePathInfo>> filesFuture =
                Futures.submit(
                        () -> {
                            final var deletion = appSettings.getAutomaticMessageDeletionInstant();
                            if (deletion.isEmpty()) {
                                return Collections.emptyList();
                            }
                            final var files = databaseBackend.expireOldMessages(deletion.get());
                            synchronized (this.conversations) {
                                for (final var conversation : this.conversations) {
                                    conversation.expireOldMessages(deletion.get());
                                    if (resetHasMessagesLeftOnServer) {
                                        conversation.messagesLoaded.set(true);
                                        conversation.setHasMessagesLeftOnServer(true);
                                    }
                                }
                            }
                            return files;
                        },
                        mDatabaseWriterExecutor);
        final var future =
                Futures.transform(filesFuture, this::deleteFiles, FILE_ATTACHMENT_EXECUTOR);
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Integer c) {
                        Log.d(Config.LOGTAG, "expired old messages including " + c + " files");
                    }

                    @Override
                    public void onFailure(Throwable t) {}
                },
                MoreExecutors.directExecutor());
    }

    @SuppressLint("TrulyRandom")
    @Override
    public void onCreate() {
        LibIdnXmppStringprep.setup();
        if (Compatibility.twentySix()) {
            mNotificationService.initializeChannels();
        }
        mForceDuringOnCreate.set(Compatibility.twentySix());
        toggleForegroundService();
        this.destroyed = false;
        OmemoSetting.load(this);
        updateMemorizingTrustManager();
        final int maxMemory = (int) (Runtime.getRuntime().maxMemory() / 1024);
        final int cacheSize = maxMemory / 8;
        this.mBitmapCache =
                new LruCache<>(cacheSize) {
                    @Override
                    protected int sizeOf(final String key, final Bitmap bitmap) {
                        return bitmap.getByteCount() / 1024;
                    }
                };
        if (mLastActivity == 0) {
            mLastActivity =
                    getPreferences().getLong(SETTING_LAST_ACTIVITY_TS, System.currentTimeMillis());
        }
        Log.d(Config.LOGTAG, "initializing database...");
        this.databaseBackend = DatabaseBackend.getInstance(getApplicationContext());
        Log.d(Config.LOGTAG, "restoring accounts...");
        this.accounts = databaseBackend.getAccounts();
        for (final var account : this.accounts) {
            account.setXmppConnection(new XmppConnection(account, this));
        }
        final boolean hasEnabledAccounts = hasEnabledAccounts();
        toggleSetProfilePictureActivity(hasEnabledAccounts);

        if (CallIntegration.hasSystemFeature(this)) {
            CallIntegrationConnectionService.togglePhoneAccountsAsync(this, this.accounts);
        }

        restoreFromDatabase();

        if (QuickConversationsService.isContactListIntegration(this)
                && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
                        == PackageManager.PERMISSION_GRANTED) {
            startContactObserver();
        }
        FILE_OBSERVER_EXECUTOR.execute(fileBackend::deleteHistoricAvatarPath);
        if (Compatibility.hasStoragePermission(this)) {
            Log.d(Config.LOGTAG, "starting file observer");
            FILE_OBSERVER_EXECUTOR.execute(this.fileObserver::restartWatching);
            FILE_OBSERVER_EXECUTOR.execute(this::checkForDeletedFiles);
        }
        this.pgpServiceConnection =
                new OpenPgpServiceConnection(
                        this,
                        "org.sufficientlysecure.keychain",
                        new OpenPgpServiceConnection.OnBound() {
                            @Override
                            public void onBound(final IOpenPgpService2 service) {
                                for (Account account : accounts) {
                                    final PgpDecryptionService pgp =
                                            account.getPgpDecryptionService();
                                    if (pgp != null) {
                                        pgp.continueDecryption(true);
                                    }
                                }
                            }

                            @Override
                            public void onError(final Exception exception) {
                                Log.e(Config.LOGTAG, "could not bind to OpenKeyChain", exception);
                            }
                        });
        this.pgpServiceConnection.bindToService();

        final PowerManager powerManager = getSystemService(PowerManager.class);
        if (powerManager != null) {
            this.wakeLock =
                    powerManager.newWakeLock(
                            PowerManager.PARTIAL_WAKE_LOCK, "Conversations:Service");
        }

        toggleForegroundService();
        updateUnreadCountBadge();
        toggleScreenEventReceiver();
        final IntentFilter systemBroadcastFilter = new IntentFilter();
        scheduleNextIdlePing();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            systemBroadcastFilter.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
        }
        systemBroadcastFilter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        systemBroadcastFilter.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        systemBroadcastFilter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        ContextCompat.registerReceiver(
                this,
                this.mInternalEventReceiver,
                systemBroadcastFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED);
        final IntentFilter exportedBroadcastFilter = new IntentFilter();
        exportedBroadcastFilter.addAction(TorServiceUtils.ACTION_STATUS);
        ContextCompat.registerReceiver(
                this,
                this.mInternalRestrictedEventReceiver,
                exportedBroadcastFilter,
                ContextCompat.RECEIVER_EXPORTED);
        mForceDuringOnCreate.set(false);
        toggleForegroundService();
        internalPingExecutor.scheduleWithFixedDelay(
                this::manageAccountConnectionStatesInternal, 10, 10, TimeUnit.SECONDS);
        final SharedPreferences sharedPreferences =
                androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        sharedPreferences.registerOnSharedPreferenceChangeListener((sp, key) -> {
            Log.d(Config.LOGTAG, "preference '" + key + "' has changed");
            if (AppSettings.KEEP_FOREGROUND_SERVICE.equals(key)) {
                toggleForegroundService();
            }
        });
    }

    private void checkForDeletedFiles() {
        if (destroyed) {
            Log.d(
                    Config.LOGTAG,
                    "Do not check for deleted files because service has been destroyed");
            return;
        }
        final long start = SystemClock.elapsedRealtime();
        final var relativeFilePaths = databaseBackend.getFilePathInfo();
        final var modifiedBuilder = new ImmutableList.Builder<DatabaseBackend.FilePathInfo>();
        for (final var filePath : relativeFilePaths) {
            if (destroyed) {
                Log.d(
                        Config.LOGTAG,
                        "Stop checking for deleted files because service has been destroyed");
                return;
            }
            if (Strings.isNullOrEmpty(filePath.path)) {
                continue;
            }
            if (filePath.path.charAt(0) == '/') {
                final File file = new File(filePath.path);
                if (filePath.setDeleted(!file.exists())) {
                    modifiedBuilder.add(filePath);
                }
            }
        }
        final var modified = modifiedBuilder.build();
        final long duration = SystemClock.elapsedRealtime() - start;
        Log.d(
                Config.LOGTAG,
                "found "
                        + modified.size()
                        + " modified files on start up. total="
                        + relativeFilePaths.size()
                        + ". ("
                        + duration
                        + "ms)");
        if (!modified.isEmpty()) {
            databaseBackend.markFilesAsChanged(modified);
            markChangedFiles(modified);
        }
    }

    public void startContactObserver() {
        try {
            startContactObserverOrThrow();
        } catch (final RuntimeException e) {
            Log.e(Config.LOGTAG, "could not start contact observer", e);
        }
    }

    private void startContactObserverOrThrow() {
        final var observer =
                new ContentObserver(null) {
                    @Override
                    public void onChange(boolean selfChange) {
                        super.onChange(selfChange);
                        if (restoredFromDatabaseLatch.getCount() == 0) {
                            loadPhoneContacts();
                        }
                    }
                };
        getContentResolver()
                .registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_COMPLETE) {
            Log.d(Config.LOGTAG, "clear cache due to low memory");
            getBitmapCache().evictAll();
        }
    }

    @Override
    public void onDestroy() {
        try {
            unregisterReceiver(this.mInternalEventReceiver);
            unregisterReceiver(this.mInternalRestrictedEventReceiver);
            unregisterReceiver(this.mInternalScreenEventReceiver);
        } catch (final RuntimeException e) {
        }
        destroyed = false;
        fileObserver.stopWatching();
        internalPingExecutor.shutdown();
        super.onDestroy();
    }

    public void restartFileObserverAndCheckForDeletedFiles() {
        this.restartFileObserver();
        FILE_OBSERVER_EXECUTOR.execute(this::checkForDeletedFiles);
    }

    public void restartFileObserver() {
        Log.d(Config.LOGTAG, "restarting file observer");
        FILE_OBSERVER_EXECUTOR.execute(this.fileObserver::restartWatching);
    }

    public void toggleScreenEventReceiver() {
        if (appSettings.isAwayWhenScreenLocked() && appSettings.isAutomaticAvailability()) {
            final IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(this.mInternalScreenEventReceiver, filter);
        } else {
            try {
                unregisterReceiver(this.mInternalScreenEventReceiver);
            } catch (IllegalArgumentException e) {
            }
        }
    }

    public void toggleForegroundService() {
        toggleForegroundService(false);
    }

    public void setOngoingCall(
            AbstractJingleConnection.Id id, Set<Media> media, final boolean reconnecting) {
        ongoingCall.set(new OngoingCall(id, media, reconnecting));
        toggleForegroundService(false);
    }

    public void removeOngoingCall() {
        ongoingCall.set(null);
        toggleForegroundService(false);
    }

    private void toggleForegroundService(final boolean force) {
        final boolean status;
        final OngoingCall ongoing = ongoingCall.get();
        final boolean ongoingVideoTranscoding = mOngoingVideoTranscoding.get();
        final int id;
        if (force
                || mForceDuringOnCreate.get()
                || ongoingVideoTranscoding
                || ongoing != null
                || (appSettings.isKeepForegroundService() && hasEnabledAccounts())) {
            final Notification notification;
            if (ongoing != null) {
                notification = this.mNotificationService.getOngoingCallNotification(ongoing);
                id = NotificationService.ONGOING_CALL_NOTIFICATION_ID;
                startForegroundOrCatch(id, notification, true);
            } else if (ongoingVideoTranscoding) {
                notification = this.mNotificationService.getIndeterminateVideoTranscoding();
                id = NotificationService.ONGOING_VIDEO_TRANSCODING_NOTIFICATION_ID;
                startForegroundOrCatch(id, notification, false);
            } else {
                notification = this.mNotificationService.createForegroundNotification();
                id = NotificationService.FOREGROUND_NOTIFICATION_ID;
                startForegroundOrCatch(id, notification, false);
            }
            mNotificationService.notify(id, notification);
            status = true;
        } else {
            id = 0;
            stopForeground(true);
            status = false;
        }

        for (final int toBeRemoved :
                Collections2.filter(
                        Arrays.asList(
                                NotificationService.FOREGROUND_NOTIFICATION_ID,
                                NotificationService.ONGOING_CALL_NOTIFICATION_ID,
                                NotificationService.ONGOING_VIDEO_TRANSCODING_NOTIFICATION_ID),
                        i -> i != id)) {
            mNotificationService.cancel(toBeRemoved);
        }
        Log.d(
                Config.LOGTAG,
                "ForegroundService: " + (status ? "on" : "off") + ", notification: " + id);
    }

    private void startForegroundOrCatch(
            final int id, final Notification notification, final boolean requireMicrophone) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                final int foregroundServiceType;
                if (requireMicrophone
                        && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED) {
                    foregroundServiceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                    Log.d(Config.LOGTAG, "defaulting to microphone foreground service type");
                } else if (getSystemService(PowerManager.class)
                        .isIgnoringBatteryOptimizations(getPackageName())) {
                    foregroundServiceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED;
                } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    foregroundServiceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
                    foregroundServiceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                } else {
                    foregroundServiceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
                    Log.w(Config.LOGTAG, "falling back to special use foreground service type");
                }
                startForeground(id, notification, foregroundServiceType);
            } else {
                startForeground(id, notification);
            }
        } catch (final IllegalStateException | SecurityException e) {
            Log.e(Config.LOGTAG, "Could not start foreground service", e);
        }
    }

    public boolean foregroundNotificationNeedsUpdatingWhenErrorStateChanges() {
        return !mOngoingVideoTranscoding.get()
                && ongoingCall.get() == null
                && appSettings.isKeepForegroundService()
                && hasEnabledAccounts();
    }

    @Override
    public void onTaskRemoved(final Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if ((appSettings.isKeepForegroundService() && hasEnabledAccounts())
                || mOngoingVideoTranscoding.get()
                || ongoingCall.get() != null) {
            Log.d(Config.LOGTAG, "ignoring onTaskRemoved because foreground service is activated");
        } else {
            this.logoutAndSave(false);
        }
    }

    private void logoutAndSave(final boolean stop) {
        int activeAccounts = 0;
        for (final var account : accounts) {
            if (account.isConnectionEnabled()) {
                account.getXmppConnection().getManager(RosterManager.class).writeToDatabase();
                activeAccounts++;
                account.getXmppConnection().post(() -> logout(account));
            }
        }
        if (stop || activeAccounts == 0) {
            Log.d(Config.LOGTAG, "good bye");
            stopSelf();
        }
    }

    private void schedulePostConnectivityChange() {
        final AlarmManager alarmManager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        final long triggerAtMillis =
                SystemClock.elapsedRealtime()
                        + (Config.POST_CONNECTIVITY_CHANGE_PING_INTERVAL * 1000);
        final Intent intent = new Intent(this, SystemEventReceiver.class);
        intent.setAction(ACTION_POST_CONNECTIVITY_CHANGE);
        try {
            final PendingIntent pendingIntent =
                    PendingIntent.getBroadcast(
                            this,
                            1,
                            intent,
                            s()
                                    ? PendingIntent.FLAG_IMMUTABLE
                                            | PendingIntent.FLAG_UPDATE_CURRENT
                                    : PendingIntent.FLAG_UPDATE_CURRENT);
            alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAtMillis, pendingIntent);
        } catch (RuntimeException e) {
            Log.e(Config.LOGTAG, "unable to schedule alarm for post connectivity change", e);
        }
    }

    public void scheduleWakeUpCall(final int seconds, final int requestCode) {
        scheduleWakeUpCall((seconds < 0 ? 1 : seconds + 1) * 1000L, requestCode);
    }

    public void scheduleWakeUpCall(final long milliSeconds, final int requestCode) {
        final var timeToWake = SystemClock.elapsedRealtime() + milliSeconds;
        final var alarmManager = getSystemService(AlarmManager.class);
        final Intent intent = new Intent(this, SystemEventReceiver.class);
        intent.setAction(ACTION_PING);
        try {
            final PendingIntent pendingIntent =
                    PendingIntent.getBroadcast(
                            this, requestCode, intent, PendingIntent.FLAG_IMMUTABLE);
            alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, timeToWake, pendingIntent);
        } catch (final RuntimeException e) {
            Log.e(Config.LOGTAG, "unable to schedule alarm for ping", e);
        }
    }

    private void scheduleNextIdlePing() {
        final long timeToWake = SystemClock.elapsedRealtime() + (Config.IDLE_PING_INTERVAL * 1000);
        final AlarmManager alarmManager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        final Intent intent = new Intent(this, SystemEventReceiver.class);
        intent.setAction(ACTION_PING_IDLE);
        try {
            final PendingIntent pendingIntent =
                    PendingIntent.getBroadcast(
                            this,
                            0,
                            intent,
                            s()
                                    ? PendingIntent.FLAG_IMMUTABLE
                                            | PendingIntent.FLAG_UPDATE_CURRENT
                                    : PendingIntent.FLAG_UPDATE_CURRENT);
            alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, timeToWake, pendingIntent);
        } catch (RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to schedule alarm for idle ping", e);
        }
    }

    private void sendFileMessage(
            final Message message, final boolean delay, final boolean forceP2P) {
        final var account = message.getConversation().getAccount();
        Log.d(
                Config.LOGTAG,
                account.getJid().asBareJid() + ": send file message. forceP2P=" + forceP2P);
        final var file = fileBackend.getFile(message, false);
        if (!forceP2P
                && (account.httpUploadAvailable(file.length())
                        || message.getConversation().getMode() == Conversation.MODE_MULTI)) {
            account.getXmppConnection().uploads().upload(message, delay);
        } else {
            account.getXmppConnection().fileTransfers().send(message);
        }
    }

    public ListenableFuture<Void> encryptIfNeededAndSend(final Message message) {
        return Futures.transform(
                PgpEngine.encryptIfNeeded(getPgpEngine(), message),
                v -> {
                    sendMessage(message);
                    return null;
                },
                MoreExecutors.directExecutor());
    }

    public void sendMessage(final Message message) {
        sendMessage(message, false, false, false);
    }

    private void sendMessage(
            final Message message,
            final boolean resend,
            final boolean delay,
            final boolean forceP2P) {
        final Account account = message.getConversation().getAccount();
        if (account.setShowErrorNotification(true)) {
            databaseBackend.updateAccount(account);
            mNotificationService.updateErrorNotification();
        }
        final Conversation conversation = (Conversation) message.getConversation();
        account.getXmppConnection().getManager(ActivityManager.class).reset();

        boolean send = false;
        final boolean addToConversation = !message.edited();
        boolean saveInDb = addToConversation;
        message.setStatus(Message.STATUS_WAITING);

        if (message.getEncryption() != Message.ENCRYPTION_NONE
                && conversation.getMode() == Conversation.MODE_MULTI
                && conversation.isPrivateAndNonAnonymous()) {
            if (conversation.setFormerlyPrivateNonAnonymous(true)) {
                databaseBackend.updateConversation(conversation);
            }
        }

        final boolean inProgressJoin =
                account.getXmppConnection()
                        .getManager(MultiUserChatManager.class)
                        .isJoinInProgress(conversation);

        if (account.isOnlineAndConnected() && !inProgressJoin) {
            switch (message.getEncryption()) {
                case Message.ENCRYPTION_NONE:
                    if (message.needsUploading()) {
                        if (account.httpUploadAvailable(
                                        fileBackend.getFile(message, false).length())
                                || conversation.getMode() == Conversation.MODE_MULTI
                                || message.fixCounterpart()) {
                            this.sendFileMessage(message, delay, forceP2P);
                        } else {
                            break;
                        }
                    } else {
                        send = true;
                    }
                    break;
                case Message.ENCRYPTION_PGP:
                case Message.ENCRYPTION_DECRYPTED:
                    if (message.needsUploading()) {
                        if (account.httpUploadAvailable(
                                        fileBackend.getFile(message, false).length())
                                || conversation.getMode() == Conversation.MODE_MULTI
                                || message.fixCounterpart()) {
                            this.sendFileMessage(message, delay, forceP2P);
                        } else {
                            break;
                        }
                    } else {
                        Log.d(Config.LOGTAG, "bisat: unported XmppConnectionService.sendMessage");
                    }
                    break;
                case Message.ENCRYPTION_AXOLOTL:
                    message.setFingerprint(account.getAxolotlService().getOwnFingerprint());
                    if (message.needsUploading()) {
                        if (account.httpUploadAvailable(
                                        fileBackend.getFile(message, false).length())
                                || conversation.getMode() == Conversation.MODE_MULTI
                                || message.fixCounterpart()) {
                            this.sendFileMessage(message, delay, forceP2P);
                        } else {
                            break;
                        }
                    } else {
                        send = true;
                    }
                    break;
            }
            if (send) {
                if (account.getXmppConnection().getFeatures().sm()
                        || (conversation.getMode() == Conversation.MODE_MULTI
                                && message.getCounterpart().isBareJid())) {
                    message.setStatus(Message.STATUS_UNSEND);
                } else {
                    message.setStatus(Message.STATUS_SEND);
                }
            }
        } else {
            switch (message.getEncryption()) {
                case Message.ENCRYPTION_DECRYPTED:
                    if (!message.needsUploading()) {
                        String pgpBody = message.getEncryptedBody();
                        String decryptedBody = message.getBody();
                        message.setBody(pgpBody);
                        message.setEncryption(Message.ENCRYPTION_PGP);
                        if (message.edited()) {
                            message.setBody(decryptedBody);
                            message.setEncryption(Message.ENCRYPTION_DECRYPTED);
                            if (!databaseBackend.updateMessage(message, true)) {
                                Log.e(Config.LOGTAG, "error updated message in DB after edit");
                            }
                            updateConversationUi();
                            return;
                        } else {
                            databaseBackend.createMessage(message);
                            saveInDb = false;
                            message.setBody(decryptedBody);
                            message.setEncryption(Message.ENCRYPTION_DECRYPTED);
                        }
                    }
                    break;
                case Message.ENCRYPTION_AXOLOTL:
                    message.setFingerprint(account.getAxolotlService().getOwnFingerprint());
                    break;
            }
        }

        boolean mucMessage =
                conversation.getMode() == Conversation.MODE_MULTI && !message.isPrivateMessage();
        if (mucMessage) {
            message.setCounterpart(conversation.getMucOptions().getSelf().getFullJid());
        }

        if (resend) {
            if (send && addToConversation) {
                if (account.getXmppConnection().getFeatures().sm() || mucMessage) {
                    markMessage(message, Message.STATUS_UNSEND);
                } else {
                    markMessage(message, Message.STATUS_SEND);
                }
            }
        } else {
            if (addToConversation) {
                conversation.add(message);
            }
            if (saveInDb) {
                databaseBackend.createMessage(message);
            } else if (message.edited()) {
                if (!databaseBackend.updateMessage(message, false)) {
                    Log.e(Config.LOGTAG, "error updated message in DB after edit");
                }
            }
            updateConversationUi();
        }
        if (send) {
            account.getXmppConnection()
                    .getManager(ChatStateManager.class)
                    .setOutgoingChatState(conversation, Config.DEFAULT_CHAT_STATE);
            if (mucMessage) {
                account.getXmppConnection().sendRoomMessage(message);
            } else {
                account.getXmppConnection().sendMessage(message);
            }
        }
    }

    public void sendUnsentMessages(final Conversation conversation) {
        conversation.findWaitingMessages(message -> resendMessage(message, true));
    }

    public void resendMessage(final Message message, final boolean delay) {
        sendMessage(message, true, delay, false);
    }

    public void markReadUpToStanzaId(final Conversation conversation, final String stanzaId) {
        final Message message = conversation.findMessageWithServerMsgId(stanzaId);
        if (message == null) {
            return;
        }
        markReadUpTo(conversation, message);
    }

    public void markReadUpTo(final Conversation conversation, final Message message) {
        final boolean isDismissNotification = isDismissNotification(message);
        final var uuid = message.getUuid();
        Log.d(
                Config.LOGTAG,
                conversation.getAccount().getJid().asBareJid()
                        + ": mark "
                        + conversation.getAddress().asBareJid()
                        + " as read up to "
                        + uuid);
        markRead(conversation, uuid, isDismissNotification);
    }

    private static boolean isDismissNotification(final Message message) {
        Message next = message.next();
        while (next != null) {
            if (message.getStatus() == Message.STATUS_RECEIVED) {
                return false;
            }
            next = next.next();
        }
        return true;
    }

    public void createBookmark(final Account account, final Bookmark bookmark) {
        account.getXmppConnection().getManager(BookmarkManager.class).create(bookmark);
    }

    public void deleteBookmark(final Account account, final Bookmark bookmark) {
        account.getXmppConnection().getManager(BookmarkManager.class).delete(bookmark);
    }

    private void restoreFromDatabase() {
        synchronized (this.conversations) {
            final Map<String, Account> accountLookupTable =
                    ImmutableMap.copyOf(Maps.uniqueIndex(this.accounts, Account::getUuid));
            Log.d(Config.LOGTAG, "restoring conversations...");
            final long startTimeConversationsRestore = SystemClock.elapsedRealtime();
            this.conversations.addAll(
                    databaseBackend.getConversations(Conversation.STATUS_AVAILABLE));
            for (Iterator<Conversation> iterator = conversations.listIterator();
                    iterator.hasNext(); ) {
                Conversation conversation = iterator.next();
                Account account = accountLookupTable.get(conversation.getAccountUuid());
                if (account != null) {
                    conversation.setAccount(account);
                } else {
                    Log.e(
                            Config.LOGTAG,
                            "unable to restore Conversations with " + conversation.getAddress());
                    iterator.remove();
                }
            }
            long diffConversationsRestore =
                    SystemClock.elapsedRealtime() - startTimeConversationsRestore;
            Log.d(
                    Config.LOGTAG,
                    "finished restoring conversations in " + diffConversationsRestore + "ms");
            Runnable runnable =
                    () -> {
                        try {
                            if (DatabaseBackend.requiresMessageIndexRebuild()) {
                                DatabaseBackend.getInstance(this).rebuildMessagesIndex();
                            }
                            final var deletion = appSettings.getAutomaticMessageDeletionInstant();
                            mLastExpiryRun.set(SystemClock.elapsedRealtime());
                            if (deletion.isPresent()) {
                                Log.d(
                                        Config.LOGTAG,
                                        "deleting messages that are older than " + deletion.get());
                                final var files = databaseBackend.expireOldMessages(deletion.get());
                                FILE_ATTACHMENT_EXECUTOR.execute(() -> deleteFiles(files));
                            }
                            Log.d(Config.LOGTAG, "restoring roster...");
                            for (final Account account : accounts) {
                                account.getXmppConnection().getManager(RosterManager.class).restore();
                            }
                            getBitmapCache().evictAll();
                            loadPhoneContacts();
                            Log.d(Config.LOGTAG, "restoring messages...");
                            final long startMessageRestore = SystemClock.elapsedRealtime();
                            final Conversation quickLoad = QuickLoader.get(this.conversations);
                            if (quickLoad != null) {
                                restoreMessages(quickLoad);
                                updateConversationUi();
                                final long diffMessageRestore =
                                        SystemClock.elapsedRealtime() - startMessageRestore;
                                Log.d(
                                        Config.LOGTAG,
                                        "quickly restored "
                                                + quickLoad.getName()
                                                + " after "
                                                + diffMessageRestore
                                                + "ms");
                            }
                            for (Conversation conversation : this.conversations) {
                                if (quickLoad != conversation) {
                                    restoreMessages(conversation);
                                }
                            }
                            mNotificationService.finishBacklog();
                            final long diffMessageRestore =
                                    SystemClock.elapsedRealtime() - startMessageRestore;
                            Log.d(
                                    Config.LOGTAG,
                                    "finished restoring messages in " + diffMessageRestore + "ms");
                            updateConversationUi();
                        } finally {
                            restoredFromDatabaseLatch.countDown();
                        }
                    };
            DATABASE_READER.execute(
                    runnable);
        }
    }

    private void restoreMessages(Conversation conversation) {
        final var messages = databaseBackend.getMessages(conversation, Config.PAGE_SIZE);
        conversation.addAll(0, messages);
        for (final Message message : messages) {
            if (message.getStatus() == Message.STATUS_UNSEND && message.getRemoteMsgId() == null) {
                markMessage(message, Message.STATUS_WAITING);
            }
        }
        conversation.findUnreadMessagesAndCalls(mNotificationService::pushFromBacklog);
    }

    public void loadPhoneContacts() {
        mContactMergerExecutor.execute(() -> {
            final Map<Jid, JabberIdContact> contacts = JabberIdContact.load(this);
            Log.d(Config.LOGTAG, "start merging phone contacts with roster");
            for (final Account account : accounts) {
                final var remaining =
                        new HashSet<>(
                                account.getRoster().getWithSystemAccounts(JabberIdContact.class));
                for (final JabberIdContact jidContact : contacts.values()) {
                    final Contact contact = account.getRoster().getContact(jidContact.getJid());
                    boolean needsCacheClean = contact.setPhoneContact(jidContact);
                    if (needsCacheClean) {
                        getAvatarService().clear(contact);
                    }
                    remaining.remove(contact);
                }
                for (final Contact contact : remaining) {
                    boolean needsCacheClean = contact.unsetPhoneContact(JabberIdContact.class);
                    if (needsCacheClean) {
                        getAvatarService().clear(contact);
                    }
                }
            }
            Log.d(Config.LOGTAG, "finished merging phone contacts");
            mShortcutService.refresh(mInitialAddressbookSyncCompleted.compareAndSet(false, true));
            updateRosterUi();
            mQuickConversationsService.considerSync();
        });
    }

    public List<Conversation> getConversations() {
        return this.conversations;
    }

    public ListenableFuture<Void> deleteMediaFiles(final Collection<File> files) {
        return Futures.submit(
                () -> {
                    for (final var file : files) {
                        synchronized (FILENAMES_TO_IGNORE_DELETION) {
                            FILENAMES_TO_IGNORE_DELETION.add(file.getAbsolutePath());
                        }
                        if (file.delete()) {
                            markFileDeleted(file);
                            fileBackend.updateMediaScanner(file);
                        }
                    }
                },
                FILE_ATTACHMENT_EXECUTOR);
    }

    private void markFileDeleted(final File file) {
        synchronized (FILENAMES_TO_IGNORE_DELETION) {
            if (FILENAMES_TO_IGNORE_DELETION.remove(file.getAbsolutePath())) {
                Log.d(Config.LOGTAG, "ignored deletion of " + file.getAbsolutePath());
                return;
            }
        }
        final var uuids = databaseBackend.markFileAsDeleted(file);
        Log.d(
                Config.LOGTAG,
                "deleted file " + file.getAbsolutePath() + ", database hits=" + uuids.size());
        markUuidsAsDeletedFiles(uuids);
    }

    private void markUuidsAsDeletedFiles(final List<String> uuids) {
        boolean deleted = false;
        for (Conversation conversation : getConversations()) {
            deleted |= conversation.markAsDeleted(uuids);
        }
        for (final String uuid : uuids) {
            evictPreview(uuid);
        }
        if (deleted) {
            updateConversationUi();
        }
    }

    private void markChangedFiles(final List<DatabaseBackend.FilePathInfo> infos) {
        boolean changed = false;
        for (Conversation conversation : getConversations()) {
            changed |= conversation.markAsChanged(infos);
        }
        if (changed) {
            updateConversationUi();
        }
    }

    public void populateWithOrderedConversations(final List<Conversation> list) {
        populateWithOrderedConversations(list, true, true);
    }

    public void populateWithOrderedConversations(
            final List<Conversation> list, final boolean includeNoFileUpload, final boolean sort) {
        final List<String> orderedUuids;
        if (sort) {
            orderedUuids = null;
        } else {
            orderedUuids = new ArrayList<>();
            for (Conversation conversation : list) {
                orderedUuids.add(conversation.getUuid());
            }
        }
        list.clear();
        if (includeNoFileUpload) {
            list.addAll(getConversations());
        } else {
            for (Conversation conversation : getConversations()) {
                if (conversation.getMode() == Conversation.MODE_SINGLE
                        || (conversation.getAccount().httpUploadAvailable()
                                && conversation.getMucOptions().participating())) {
                    list.add(conversation);
                }
            }
        }
        try {
            if (orderedUuids != null) {
                Collections.sort(
                        list,
                        (a, b) -> {
                            final int indexA = orderedUuids.indexOf(a.getUuid());
                            final int indexB = orderedUuids.indexOf(b.getUuid());
                            if (indexA == -1 || indexB == -1 || indexA == indexB) {
                                return a.compareTo(b);
                            }
                            return indexA - indexB;
                        });
            } else {
                Collections.sort(list);
            }
        } catch (IllegalArgumentException e) {
        }
    }

    public void loadMoreMessages(
            final Conversation conversation,
            final long timestamp,
            final OnMoreMessagesLoaded callback) {
        final var with = conversation.getAddress().asBareJid();
        if (timestamp == 0) {
            BisatLog.d("history_timestamp_zero", "with", with);
            return;
        }
        BisatLog.d("history_load_more", "with", with, "before", timestamp);
        final var connection = conversation.getAccount().getXmppConnection();
        final Runnable runnable =
                () -> {
                    if (connection.historyRunning(conversation, callback)) {
                        BisatLog.d("history_fetch_skipped", "with", with, "running", true);
                        return;
                    }
                    final List<Message> messages =
                            databaseBackend.getMessages(conversation, 50, timestamp);
                    if (messages.size() > 0) {
                        BisatLog.d("history_db_rows", "with", with, "count", messages.size());
                        conversation.addAll(0, messages);
                        callback.onMoreMessagesLoaded(messages.size(), conversation);
                        return;
                    }
                    final var lastClear = conversation.getLastClearHistory();
                    final boolean left = conversation.hasMessagesLeftOnServer();
                    final boolean cleared = lastClear != null && lastClear.timestamp() != 0;
                    final boolean blocked =
                            conversation.getMode() != Conversation.MODE_MULTI
                                    && conversation.isBlocked();
                    final boolean server = with.getLocal() == null;
                    if (left && !cleared && !blocked && !server) {
                        connection.fetchHistory(conversation, callback);
                    } else {
                        BisatLog.d(
                                "history_fetch_skipped",
                                "with",
                                with,
                                "left",
                                left,
                                "cleared",
                                cleared,
                                "blocked",
                                blocked,
                                "server",
                                server,
                                "running",
                                false);
                    }
                };
        DATABASE_READER.execute(runnable);
    }

    public List<Account> getAccounts() {
        return this.accounts;
    }

    public Conversation find(final Contact contact) {
        for (final Conversation conversation : this.conversations) {
            if (conversation.getContact() == contact) {
                return conversation;
            }
        }
        return null;
    }

    public Conversation find(
            final Iterable<Conversation> haystack, final Account account, final Jid jid) {
        if (jid == null) {
            return null;
        }
        for (final Conversation conversation : haystack) {
            if ((account == null || conversation.getAccount() == account)
                    && (conversation.getAddress().asBareJid().equals(jid.asBareJid()))) {
                return conversation;
            }
        }
        return null;
    }

    public boolean isConversationStillOpen(final Conversation conversation) {
        synchronized (this.conversations) {
            for (Conversation current : this.conversations) {
                if (current == conversation) {
                    return true;
                }
            }
        }
        return false;
    }

    public Conversation findOrCreateConversation(
            Account account, Jid jid, boolean muc, final boolean async) {
        return this.findOrCreateConversation(account, jid, muc, false, async);
    }

    public Conversation findOrCreateConversation(
            final Account account,
            final Jid jid,
            final boolean muc,
            final boolean joinAfterCreate,
            final boolean async) {
        synchronized (this.conversations) {
            final var cached = find(account, jid);
            if (cached != null) {
                return cached;
            }
            final var existing = databaseBackend.findConversation(account, jid);
            final Conversation conversation;
            final boolean loadMessagesFromDb;
            if (existing != null) {
                conversation = existing;
                loadMessagesFromDb = restoreFromArchive(conversation, jid, muc);
            } else {
                String conversationName;
                final Contact contact = account.getRoster().getContact(jid);
                if (contact != null) {
                    conversationName = contact.getDisplayName();
                } else {
                    conversationName = jid.getLocal();
                }
                if (muc) {
                    conversation =
                            new Conversation(
                                    conversationName, account, jid, Conversation.MODE_MULTI);
                } else {
                    conversation =
                            new Conversation(
                                    conversationName,
                                    account,
                                    jid.asBareJid(),
                                    Conversation.MODE_SINGLE);
                }
                this.databaseBackend.createConversation(conversation);
                loadMessagesFromDb = false;
            }
            if (async) {
                DATABASE_READER.execute(() ->
                        postProcessConversation(
                                conversation, loadMessagesFromDb, joinAfterCreate));
            } else {
                postProcessConversation(conversation, loadMessagesFromDb, joinAfterCreate);
            }
            this.conversations.add(conversation);
            updateConversationUi();
            return conversation;
        }
    }

    public Conversation findConversationByUuidReliable(final String uuid) {
        final var cached = findConversationByUuid(uuid);
        if (cached != null) {
            return cached;
        }
        final var existing = databaseBackend.findConversation(uuid);
        if (existing == null) {
            return null;
        }
        Log.d(Config.LOGTAG, "restoring conversation with " + existing.getAddress() + " from DB");
        final Map<String, Account> accounts =
                ImmutableMap.copyOf(Maps.uniqueIndex(this.accounts, Account::getUuid));
        final var account = accounts.get(existing.getAccountUuid());
        if (account == null) {
            Log.d(Config.LOGTAG, "could not find account " + existing.getAccountUuid());
            return null;
        }
        existing.setAccount(account);
        final var loadMessagesFromDb = restoreFromArchive(existing);
        DATABASE_READER.execute(() ->
                postProcessConversation(
                        existing,
                        loadMessagesFromDb,
                        existing.getMode() == Conversational.MODE_MULTI));
        this.conversations.add(existing);
        if (existing.getMode() == Conversational.MODE_MULTI) {
            account.getXmppConnection()
                    .getManager(BookmarkManager.class)
                    .ensureBookmarkIsAutoJoin(existing);
        }
        updateConversationUi();
        return existing;
    }

    private boolean restoreFromArchive(
            final Conversation conversation, final Jid jid, final boolean muc) {
        if (!muc) {
            conversation.setMode(Conversation.MODE_SINGLE);
            conversation.setContactJid(jid.asBareJid());
        }
        return restoreFromArchive(conversation);
    }

    private boolean restoreFromArchive(final Conversation conversation) {
        conversation.setStatus(Conversation.STATUS_AVAILABLE);
        databaseBackend.updateConversation(conversation);
        return conversation.messagesLoaded.compareAndSet(true, false);
    }

    private void postProcessConversation(
            final Conversation c, final boolean loadMessagesFromDb, final boolean joinAfterCreate) {
        if (loadMessagesFromDb) {
            c.addAll(0, databaseBackend.getMessages(c, Config.PAGE_SIZE));
            updateConversationUi();
            c.messagesLoaded.set(true);
        }
        if (joinAfterCreate) {
            joinMuc(c);
        }
    }

    public void archiveConversation(Conversation conversation) {
        archiveConversation(conversation, true);
    }

    public void archiveConversation(
            Conversation conversation, final boolean maySynchronizeWithBookmarks) {
        final var account = conversation.getAccount();
        final var connection = account.getXmppConnection();
        getNotificationService().clear(conversation);
        conversation.setStatus(Conversation.STATUS_ARCHIVED);
        conversation.setNextMessage(null);
        synchronized (this.conversations) {
            if (conversation.getMode() == Conversation.MODE_MULTI) {
                if (conversation.getAccount().getStatus() == Account.State.ONLINE) {
                    final Bookmark existing = conversation.getBookmark();
                    if (maySynchronizeWithBookmarks && existing != null) {
                        if (conversation.getMucOptions().getError() == MucOptions.Error.DESTROYED) {
                            deleteBookmark(account, existing);
                        } else if (existing.isAutoJoin()) {
                            final var bookmark =
                                    ImmutableBookmark.builder()
                                            .from(existing)
                                            .isAutoJoin(false)
                                            .build();
                            createBookmark(bookmark.getAccount(), bookmark);
                        }
                    }
                }
                connection.getManager(MultiUserChatManager.class).leave(conversation);
            } else {
                if (conversation
                        .getContact()
                        .getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST)) {
                    stopPresenceUpdatesTo(conversation.getContact());
                }
            }
            updateConversation(conversation);
            this.conversations.remove(conversation);
            updateConversationUi();
        }
    }

    public void stopPresenceUpdatesTo(final Contact contact) {
        Log.d(Config.LOGTAG, "Canceling presence request from " + contact.getAddress().toString());
        contact.resetOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST);
        contact.getAccount()
                .getXmppConnection()
                .getManager(PresenceManager.class)
                .unsubscribed(contact.getAddress().asBareJid());
    }

    public void createAccount(final Account account) {
        account.setXmppConnection(new XmppConnection(account, this));
        databaseBackend.createAccount(account);
        if (CallIntegration.hasSystemFeature(this)) {
            CallIntegrationConnectionService.togglePhoneAccountAsync(this, account);
        }
        this.accounts.add(account);
        this.reconnectAccountInBackground(account);
        updateAccountUi();
        Conversations.getInstance(this).resetAccounts();
        toggleForegroundService();
    }

    private void toggleSetProfilePictureActivity(final boolean enabled) {
        try {
            final ComponentName name =
                    new ComponentName(this, ChooseAccountForProfilePictureActivity.class);
            final int targetState =
                    enabled
                            ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            getPackageManager()
                    .setComponentEnabledSetting(name, targetState, PackageManager.DONT_KILL_APP);
        } catch (IllegalStateException e) {
            Log.d(Config.LOGTAG, "unable to toggle profile picture activity");
        }
    }

    public void updateKeyInAccount(final Account account, final String alias) {
        Log.d(Config.LOGTAG, account.getJid().asBareJid() + ": update key in account " + alias);
        try {
            X509Certificate[] chain =
                    KeyChain.getCertificateChain(XmppConnectionService.this, alias);
            Log.d(Config.LOGTAG, account.getJid().asBareJid() + " loaded certificate chain");
            Pair<Jid, String> info = CryptoHelper.extractJidAndName(chain[0]);
            if (info == null) {
                showErrorToastInUi(R.string.certificate_does_not_contain_jid);
                return;
            }
            if (account.getJid().asBareJid().equals(info.first)) {
                account.setPrivateKeyAlias(alias);
                account.setDisplayName(info.second);
                databaseBackend.updateAccount(account);
                if (Config.X509_VERIFICATION) {
                    try {
                        getMemorizingTrustManager()
                                .getNonInteractive()
                                .checkClientTrusted(chain, "RSA");
                    } catch (CertificateException e) {
                        showErrorToastInUi(R.string.certificate_chain_is_not_trusted);
                    }
                    account.getAxolotlService().regenerateKeys(true);
                }
            } else {
                showErrorToastInUi(R.string.jid_does_not_match_certificate);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public boolean updateAccount(final Account account) {
        if (databaseBackend.updateAccount(account)) {
            account.setShowErrorNotification(true);
            databaseBackend.updateAccount(account);
            reconnectAccountInBackground(account);
            updateAccountUi();
            getNotificationService().updateErrorNotification();
            toggleForegroundService();
            Conversations.getInstance(this).resetAccounts();
            mChannelDiscoveryService.cleanCache();
            if (CallIntegration.hasSystemFeature(this)) {
                CallIntegrationConnectionService.togglePhoneAccountAsync(this, account);
            }
            return true;
        } else {
            return false;
        }
    }

    public ListenableFuture<Void> updateAccountPasswordOnServer(
            final Account account, final String newPassword) {
        final var future = SettableFuture.<Void>create();
        account.getXmppConnection()
                .call(
                        "ChangePassword",
                        glue -> glue.changePassword(newPassword),
                        result -> {
                            BisatLog.d(
                                    "password_change",
                                    "account",
                                    account.getJid().asBareJid(),
                                    "result",
                                    result.ok() ? "ok" : result.error().code());
                            if (!result.ok()) {
                                future.setException(new GlueException(result.error()));
                                return;
                            }
                            account.setPassword(newPassword);
                            account.setOption(Account.OPTION_MAGIC_CREATE, false);
                            databaseBackend.updateAccount(account);
                            future.set(null);
                        });
        return future;
    }

    public ListenableFuture<Void> removeAccountOnServer(final Account account) {
        final var future = SettableFuture.<Void>create();
        account.getXmppConnection()
                .call(
                        "RemoveAccount",
                        GoGlue::removeAccount,
                        result -> {
                            BisatLog.d(
                                    "account_remove",
                                    "account",
                                    account.getJid().asBareJid(),
                                    "result",
                                    result.ok() ? "ok" : result.error().code());
                            if (result.ok()) {
                                future.set(null);
                            } else {
                                future.setException(new GlueException(result.error()));
                            }
                        });
        return future;
    }

    private void deleteBisatStore(final Account account) {
        final File store = BisatConfig.storeFile(this, account);
        final var jid = account.getJid().asBareJid();
        if (!store.exists() || store.delete()) {
            BisatLog.d("store_deleted", "account", jid, "files", store, "ok", true);
        } else {
            BisatLog.w("store_deleted", "account", jid, "files", store, "ok", false);
        }
    }

    public void deleteAccount(final Account account) {
        final boolean connected = account.getStatus() == Account.State.ONLINE;
        synchronized (this.conversations) {
            for (final Conversation conversation : conversations) {
                if (conversation.getAccount() == account) {
                    if (conversation.getMode() == Conversation.MODE_MULTI) {
                        if (connected) {
                            account.getXmppConnection()
                                    .getManager(MultiUserChatManager.class)
                                    .unavailable(conversation);
                        }
                    }
                    conversations.remove(conversation);
                    mNotificationService.clear(conversation);
                }
            }
            final var connection = account.getXmppConnection();
            final Runnable stop =
                    () -> {
                        if (connected) {
                            logout(account);
                        } else {
                            connection.disconnect();
                        }
                        connection.post(() -> deleteBisatStore(account));
                    };
            if (connected) {
                account.getAxolotlService()
                        .removeOwnDevice(
                                result -> {
                                    BisatLog.d(
                                            "own_device_remove",
                                            "account",
                                            account.getJid().asBareJid(),
                                            "result",
                                            result.ok() ? "ok" : result.error().code());
                                    stop.run();
                                });
            } else {
                connection.post(stop);
            }
            mDatabaseWriterExecutor.execute(() -> {
                if (databaseBackend.deleteAccount(account)) {
                    Log.d(Config.LOGTAG, "deleted account from database");
                }
            });
            this.accounts.remove(account);
            if (CallIntegration.hasSystemFeature(this)) {
                CallIntegrationConnectionService.unregisterPhoneAccount(this, account);
            }
            updateAccountUi();
            mNotificationService.updateErrorNotification();
            Conversations.getInstance(this).resetAccounts();
            toggleForegroundService();
        }
    }

    public void setOnConversationListChangedListener(OnConversationUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            remainingListeners = checkListeners();
            if (!this.mOnConversationUpdates.add(listener)) {
                Log.w(
                        Config.LOGTAG,
                        listener.getClass().getName()
                                + " is already registered as ConversationListChangedListener");
            }
            this.mNotificationService.setIsInForeground(!this.mOnConversationUpdates.isEmpty());
        }
        if (remainingListeners) {
            switchToForeground();
        }
    }

    public void removeOnConversationListChangedListener(OnConversationUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            this.mOnConversationUpdates.remove(listener);
            this.mNotificationService.setIsInForeground(!this.mOnConversationUpdates.isEmpty());
            remainingListeners = checkListeners();
        }
        if (remainingListeners) {
            switchToBackground();
        }
    }

    public void setOnShowErrorToastListener(OnShowErrorToast listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            remainingListeners = checkListeners();
            if (!this.mOnShowErrorToasts.add(listener)) {
                Log.w(
                        Config.LOGTAG,
                        listener.getClass().getName()
                                + " is already registered as OnShowErrorToastListener");
            }
        }
        if (remainingListeners) {
            switchToForeground();
        }
    }

    public void removeOnShowErrorToastListener(OnShowErrorToast onShowErrorToast) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            this.mOnShowErrorToasts.remove(onShowErrorToast);
            remainingListeners = checkListeners();
        }
        if (remainingListeners) {
            switchToBackground();
        }
    }

    public void setOnAccountListChangedListener(OnAccountUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            remainingListeners = checkListeners();
            if (!this.mOnAccountUpdates.add(listener)) {
                Log.w(
                        Config.LOGTAG,
                        listener.getClass().getName()
                                + " is already registered as OnAccountListChangedtListener");
            }
        }
        if (remainingListeners) {
            switchToForeground();
        }
    }

    public void removeOnAccountListChangedListener(OnAccountUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            this.mOnAccountUpdates.remove(listener);
            remainingListeners = checkListeners();
        }
        if (remainingListeners) {
            switchToBackground();
        }
    }

    public void setOnRosterUpdateListener(final OnRosterUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            remainingListeners = checkListeners();
            if (!this.mOnRosterUpdates.add(listener)) {
                Log.w(
                        Config.LOGTAG,
                        listener.getClass().getName()
                                + " is already registered as OnRosterUpdateListener");
            }
        }
        if (remainingListeners) {
            switchToForeground();
        }
    }

    public void removeOnRosterUpdateListener(final OnRosterUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            this.mOnRosterUpdates.remove(listener);
            remainingListeners = checkListeners();
        }
        if (remainingListeners) {
            switchToBackground();
        }
    }

    public void setOnUpdateBlocklistListener(final OnUpdateBlocklist listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            remainingListeners = checkListeners();
            if (!this.mOnUpdateBlocklist.add(listener)) {
                Log.w(
                        Config.LOGTAG,
                        listener.getClass().getName()
                                + " is already registered as OnUpdateBlocklistListener");
            }
        }
        if (remainingListeners) {
            switchToForeground();
        }
    }

    public void removeOnUpdateBlocklistListener(final OnUpdateBlocklist listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            this.mOnUpdateBlocklist.remove(listener);
            remainingListeners = checkListeners();
        }
        if (remainingListeners) {
            switchToBackground();
        }
    }

    public void setOnKeyStatusUpdatedListener(final OnKeyStatusUpdated listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            remainingListeners = checkListeners();
            if (!this.mOnKeyStatusUpdated.add(listener)) {
                Log.w(
                        Config.LOGTAG,
                        listener.getClass().getName()
                                + " is already registered as OnKeyStatusUpdateListener");
            }
        }
        if (remainingListeners) {
            switchToForeground();
        }
    }

    public void removeOnNewKeysAvailableListener(final OnKeyStatusUpdated listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            this.mOnKeyStatusUpdated.remove(listener);
            remainingListeners = checkListeners();
        }
        if (remainingListeners) {
            switchToBackground();
        }
    }

    public void setOnRtpConnectionUpdateListener(final OnJingleRtpConnectionUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            remainingListeners = checkListeners();
            if (!this.onJingleRtpConnectionUpdate.add(listener)) {
                Log.w(
                        Config.LOGTAG,
                        listener.getClass().getName()
                                + " is already registered as OnJingleRtpConnectionUpdate");
            }
        }
        if (remainingListeners) {
            switchToForeground();
        }
    }

    public void removeRtpConnectionUpdateListener(final OnJingleRtpConnectionUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            this.onJingleRtpConnectionUpdate.remove(listener);
            remainingListeners = checkListeners();
        }
        if (remainingListeners) {
            switchToBackground();
        }
    }

    public void setOnMucRosterUpdateListener(OnMucRosterUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            remainingListeners = checkListeners();
            if (!this.mOnMucRosterUpdate.add(listener)) {
                Log.w(
                        Config.LOGTAG,
                        listener.getClass().getName()
                                + " is already registered as OnMucRosterListener");
            }
        }
        if (remainingListeners) {
            switchToForeground();
        }
    }

    public void removeOnMucRosterUpdateListener(final OnMucRosterUpdate listener) {
        final boolean remainingListeners;
        synchronized (LISTENER_LOCK) {
            this.mOnMucRosterUpdate.remove(listener);
            remainingListeners = checkListeners();
        }
        if (remainingListeners) {
            switchToBackground();
        }
    }

    public boolean checkListeners() {
        return (this.mOnAccountUpdates.isEmpty()
                && this.mOnConversationUpdates.isEmpty()
                && this.mOnRosterUpdates.isEmpty()
                && this.mOnMucRosterUpdate.isEmpty()
                && this.mOnUpdateBlocklist.isEmpty()
                && this.mOnShowErrorToasts.isEmpty()
                && this.onJingleRtpConnectionUpdate.isEmpty()
                && this.mOnKeyStatusUpdated.isEmpty());
    }

    private void switchToForeground() {
        toggleSoftDisabled(false);
        for (final var account : getAccounts()) {
            final XmppConnection connection = account.getXmppConnection();
            connection.getManager(MultiUserChatManager.class).resetChatStates();
            connection.getManager(ChatStateManager.class).resetChatStates();
            if (account.getStatus() != Account.State.ONLINE) {
                continue;
            }
            connection.getManager(ActivityManager.class).reset();
            final var csiManager = connection.getManager(ClientStateIndicationManager.class);
            if (csiManager.hasFeature()) {
                csiManager.indicateActive();
            }
        }
        refreshAllIdle();
        Log.d(Config.LOGTAG, "app switched into foreground");
    }

    private void switchToBackground() {
        mLastActivity = System.currentTimeMillis();
        getPreferences().edit().putLong(SETTING_LAST_ACTIVITY_TS, mLastActivity).apply();
        refreshAllIdle();
        for (final var account : getAccounts()) {
            if (account.getStatus() != Account.State.ONLINE) {
                continue;
            }
            final var connection = account.getXmppConnection();
            final var csiManager = connection.getManager(ClientStateIndicationManager.class);
            if (csiManager.hasFeature()) {
                csiManager.indicateInactive();
            }
        }
        this.mNotificationService.setIsInForeground(false);
        Log.d(Config.LOGTAG, "app switched into background");
    }

    public void connectMultiModeConversations(Account account) {
        List<Conversation> conversations = getConversations();
        for (Conversation conversation : conversations) {
            if (conversation.getMode() == Conversation.MODE_MULTI
                    && conversation.getAccount() == account) {
                joinMuc(conversation);
            }
        }
    }

    public void joinMuc(final Conversation conversation) {
        final var account = conversation.getAccount();
        account.getXmppConnection().getManager(MultiUserChatManager.class).join(conversation);
    }

    public void providePasswordForMuc(final Conversation conversation, final String password) {
        final var account = conversation.getAccount();
        account.getXmppConnection()
                .getManager(MultiUserChatManager.class)
                .setPassword(conversation, password);
    }

    public void deleteAvatar(final Account account) {
        final var deletionFuture =
                account.getXmppConnection().getManager(AvatarManager.class).delete();

        Futures.addCallback(
                deletionFuture,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final Void result) {
                        Log.d(
                                Config.LOGTAG,
                                account.getJid().asBareJid() + ": deleted avatar from server");
                        account.setAvatar(null);
                        databaseBackend.updateAccount(account);
                        getAvatarService().clear(account);
                        updateAccountUi();
                    }

                    @Override
                    public void onFailure(Throwable t) {
                        Log.d(
                                Config.LOGTAG,
                                account.getJid().asBareJid() + ": could not delete avatar",
                                t);
                    }
                },
                MoreExecutors.directExecutor());
    }

    public void deletePepNode(final Account account, final String node) {
        final var future = account.getXmppConnection().getManager(PepManager.class).delete(node);
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Void result) {
                        Log.d(
                                Config.LOGTAG,
                                account.getJid().asBareJid()
                                        + ": successfully deleted pep node "
                                        + node);
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(
                                Config.LOGTAG,
                                account.getJid().asBareJid() + ": failed to delete node " + node,
                                t);
                    }
                },
                MoreExecutors.directExecutor());
    }

    private boolean hasEnabledAccounts() {
        if (this.accounts == null) {
            return false;
        }
        for (final Account account : this.accounts) {
            if (account.isConnectionEnabled()) {
                return true;
            }
        }
        return false;
    }

    public void getAttachments(
            final Account account,
            final Jid jid,
            final int limit,
            final OnMediaLoaded onMediaLoaded) {
        getAttachments(account.getUuid(), jid.asBareJid(), limit, onMediaLoaded);
    }

    public void getAttachments(
            final String account,
            final Jid jid,
            final int limit,
            final OnMediaLoaded onMediaLoaded) {
        new Thread(() ->
                onMediaLoaded.onMediaLoaded(
                        fileBackend.convertToAttachments(
                                databaseBackend.getRelativeFilePaths(account, jid, limit))))
                .start();
    }

    public void persistSelfNick(final MucOptions.User self, final boolean modified) {
        final Conversation conversation = self.getConversation();
        final Account account = conversation.getAccount();
        final Jid full = self.getFullJid();
        if (!full.equals(conversation.getAddress())) {
            Log.d(Config.LOGTAG, account.getJid().asBareJid() + ": persisting full jid " + full);
            conversation.setContactJid(full);
            databaseBackend.updateConversation(conversation);
        }

        final Bookmark existing = conversation.getBookmark();
        if (existing == null || !modified) {
            return;
        }
        final var nick = full.getResource();
        final String defaultNick = MucOptions.defaultNick(account);
        if (nick.equals(defaultNick) || nick.equals(existing.getNick())) {
            return;
        }


        Log.d(
                Config.LOGTAG,
                account.getJid().asBareJid()
                        + ": persist nick '"
                        + full.getResource()
                        + "' into bookmark for "
                        + conversation.getAddress().asBareJid());
        final var bookmark = ImmutableBookmark.builder().from(existing).nick(nick).build();
        createBookmark(bookmark.getAccount(), bookmark);
    }

    public void checkMucRequiresRename() {
        synchronized (this.conversations) {
            for (final Conversation conversation : this.conversations) {
                if (conversation.getMode() == Conversational.MODE_MULTI) {
                    final var account = conversation.getAccount();
                    account.getXmppConnection()
                            .getManager(MultiUserChatManager.class)
                            .checkMucRequiresRename(conversation);
                }
            }
        }
    }

    public ListenableFuture<Conversation> createAdhocConference(
            final Account account, final String name, final Collection<Jid> addresses) {
        final var manager = account.getXmppConnection().getManager(MultiUserChatManager.class);
        return manager.createPrivateGroupChat(name, addresses);
    }

    public void pushSubjectToConference(final Conversation conference, final String subject) {
        final var account = conference.getAccount();
        account.getXmppConnection()
                .getManager(MultiUserChatManager.class)
                .setSubject(conference, subject);
    }

    public ListenableFuture<Void> destroyRoom(final Conversation conversation) {
        final var account = conversation.getAccount();
        return account.getXmppConnection()
                .getManager(MultiUserChatManager.class)
                .destroy(conversation.getAddress().asBareJid());
    }

    private void logout(final Account account) {
        Log.d(Config.LOGTAG, account.getJid().asBareJid() + ": logging out");
        final var connection = account.getXmppConnection();
        connection.disconnect();
        connection.getManager(PresenceManager.class).clear();
        connection.resetEverything();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return mBinder;
    }

    public void updateMessage(Message message) {
        updateMessage(message, true);
    }

    public void updateMessage(Message message, boolean includeBody) {
        databaseBackend.updateMessage(message, includeBody);
        updateConversationUi();
    }

    public void createMessageAsync(final Message message) {
        mDatabaseWriterExecutor.execute(() -> databaseBackend.createMessage(message));
    }

    public void updateMessage(Message message, String uuid) {
        if (!databaseBackend.updateMessage(message, uuid)) {
            Log.e(Config.LOGTAG, "error updated message in DB after edit");
        }
        updateConversationUi();
    }

    public void createContact(final Contact contact) {
        createContact(contact, null);
    }

    public void createContact(final Contact contact, final String preAuth) {
        contact.setOption(Contact.Options.PREEMPTIVE_GRANT);
        contact.setOption(Contact.Options.ASKING);
        final var connection = contact.getAccount().getXmppConnection();
        connection.getManager(RosterManager.class).addRosterItem(contact, preAuth);
    }

    public void deleteContactOnServer(final Contact contact) {
        final var connection = contact.getAccount().getXmppConnection();
        connection.getManager(RosterManager.class).deleteRosterItem(contact);
    }

    public void publishMucAvatar(
            final Conversation conversation, final Uri image, final OnAvatarPublication callback) {
        final var connection = conversation.getAccount().getXmppConnection();
        final var future =
                connection
                        .getManager(AvatarManager.class)
                        .publishRoomAvatar(conversation.getAddress().asBareJid(), image);
        addRoomAvatarCallback(future, callback);
    }

    public void deleteMucAvatar(
            final Conversation conversation, final OnAvatarPublication callback) {
        final var connection = conversation.getAccount().getXmppConnection();
        final var future =
                connection
                        .getManager(AvatarManager.class)
                        .deleteRoomAvatar(conversation.getAddress().asBareJid());
        addRoomAvatarCallback(future, callback);
    }

    private static void addRoomAvatarCallback(
            final ListenableFuture<Void> future, final OnAvatarPublication callback) {
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Void result) {
                        callback.onAvatarPublicationSucceeded();
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(Config.LOGTAG, "could not change MUC avatar", t);
                        final boolean forbidden =
                                t instanceof GlueException ge
                                        && "forbidden".equals(ge.error().condition());
                        callback.onAvatarPublicationFailed(
                                forbidden
                                        ? R.string.only_the_owner_can_change_group_chat_avatar
                                        : R.string.error_publish_avatar_server_reject);
                    }
                },
                MoreExecutors.directExecutor());
    }

    public void publishAvatar(
            final Account account,
            final Uri image,
            final boolean open,
            final OnAvatarPublication callback) {

        final var connection = account.getXmppConnection();
        final var publicationFuture =
                connection.getManager(AvatarManager.class).uploadAndPublish(image, open);

        Futures.addCallback(
                publicationFuture,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final Void result) {
                        Log.d(Config.LOGTAG, "published avatar");
                        callback.onAvatarPublicationSucceeded();
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        Log.d(Config.LOGTAG, "avatar upload failed", t);
                        callback.onAvatarPublicationFailed(
                                R.string.error_publish_avatar_server_reject);
                    }
                },
                MoreExecutors.directExecutor());
    }

    public ListenableFuture<Boolean> checkForAvatar(final Account account) {
        final var connection = account.getXmppConnection();
        return connection.getManager(AvatarManager.class).hasAvatar(account.getJid().asBareJid());
    }

    public void notifyAccountAvatarHasChanged(final Account account) {
        final XmppConnection connection = account.getXmppConnection();
        if (connection.getManager(AvatarManager.class).hasPepToVCardConversion()) {
            Log.d(
                    Config.LOGTAG,
                    account.getJid().asBareJid()
                            + ": avatar changed. resending presence to online group chats");
            for (Conversation conversation : conversations) {
                if (conversation.getAccount() == account
                        && conversation.getMode() == Conversational.MODE_MULTI) {
                    connection.getManager(MultiUserChatManager.class).resendPresence(conversation);
                }
            }
        }
    }

    public void updateConversation(final Conversation conversation) {
        mDatabaseWriterExecutor.execute(() -> databaseBackend.updateConversation(conversation));
    }

    public void reconnectAccount(final Account account) {
        synchronized (account) {
            final var connection = account.getXmppConnection();
            if (account.isConnectionEnabled()) {
                connection.reconnect();
                scheduleWakeUpCall(Config.CONNECT_DISCO_TIMEOUT, account.getUuid().hashCode());
            } else {
                logout(account);
                final AxolotlService axolotlService = account.getAxolotlService();
                if (axolotlService != null) {
                    axolotlService.resetBrokenness();
                }
            }
        }
    }

    public void reconnectAccountInBackground(final Account account) {
        account.getXmppConnection().post(() -> reconnectAccount(account));
    }

    public ListenableFuture<Void> invite(final Conversation conversation, final Jid contact) {
        final var account = conversation.getAccount();
        return account.getXmppConnection()
                .getManager(MultiUserChatManager.class)
                .invite(conversation, contact);
    }

    public void directInvite(Conversation conversation, Jid jid) {
        final var account = conversation.getAccount();
        account.getXmppConnection()
                .getManager(MultiUserChatManager.class)
                .directInvite(conversation, jid);
    }

    public Message markMessage(
            final Account account, final Jid recipient, final String uuid, final int status) {
        return markMessage(account, recipient, uuid, status, null);
    }

    public Message markMessage(
            final Account account,
            final Jid recipient,
            final String uuid,
            final int status,
            String errorMessage) {
        if (uuid == null) {
            return null;
        }
        final Conversation open = find(account, recipient);
        Message message =
                open == null ? null : open.findMessageWithUuidOrRemoteId(uuid, null, false);
        if (message == null) {
            final Conversation conversation =
                    open != null ? open : databaseBackend.findConversation(account, recipient);
            final Message stored =
                    conversation == null
                            ? null
                            : databaseBackend.getMessageWithUuidOrRemoteId(conversation, uuid);
            message = stored == null || stored.getStatus() == Message.STATUS_RECEIVED ? null : stored;
        }
        if (message != null) {
            markMessage(message, status, errorMessage);
        }
        return message;
    }

    public boolean markMessage(
            final Conversation conversation,
            final String uuid,
            final int status,
            final String serverMessageId) {
        return markMessage(conversation, uuid, status, serverMessageId, null);
    }

    public boolean markMessage(
            final Conversation conversation,
            final String uuid,
            final int status,
            final String serverMessageId,
            final LocalizedContent body) {
        if (uuid == null) {
            return false;
        } else {
            final Message message = conversation.findSentMessageWithUuid(uuid);
            if (message != null) {
                if (message.getServerMsgId() == null) {
                    message.setServerMsgId(serverMessageId);
                }
                if (message.getEncryption() == Message.ENCRYPTION_NONE
                        && message.isTypeText()
                        && isBodyModified(message, body)) {
                    message.setBody(body.content);
                    if (body.count > 1) {
                        message.setBodyLanguage(body.language);
                    }
                    markMessage(message, status, null, true);
                } else {
                    markMessage(message, status);
                }
                return true;
            } else {
                return false;
            }
        }
    }

    private static boolean isBodyModified(final Message message, final LocalizedContent body) {
        if (body == null || body.content == null) {
            return false;
        }
        return !body.content.equals(message.getBody());
    }

    public void markMessage(Message message, int status) {
        markMessage(message, status, null);
    }

    public void markMessage(final Message message, final int status, final String errorMessage) {
        markMessage(message, status, errorMessage, false);
    }

    public void markMessage(
            final Message message,
            final int status,
            final String errorMessage,
            final boolean includeBody) {
        final int oldStatus = message.getStatus();
        if (status == Message.STATUS_SEND_FAILED
                && (oldStatus == Message.STATUS_SEND_RECEIVED
                        || oldStatus == Message.STATUS_SEND_DISPLAYED)) {
            return;
        }
        if (status == Message.STATUS_SEND_RECEIVED && oldStatus == Message.STATUS_SEND_DISPLAYED) {
            return;
        }
        message.setErrorMessage(errorMessage);
        message.setStatus(status);
        databaseBackend.updateMessage(message, includeBody);
        updateConversationUi();
        if (oldStatus != status && status == Message.STATUS_SEND_FAILED) {
            mNotificationService.pushFailedDelivery(message);
        }
    }

    private SharedPreferences getPreferences() {
        return PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
    }

    public int unreadCount() {
        int count = 0;
        for (Conversation conversation : getConversations()) {
            count += conversation.unreadCount();
        }
        return count;
    }

    private <T> List<T> threadSafeList(Set<T> set) {
        synchronized (LISTENER_LOCK) {
            return set.isEmpty() ? Collections.emptyList() : new ArrayList<>(set);
        }
    }

    public void showErrorToastInUi(int resId) {
        for (OnShowErrorToast listener : threadSafeList(this.mOnShowErrorToasts)) {
            listener.onShowErrorToast(resId);
        }
    }

    public void updateConversationUi() {
        for (OnConversationUpdate listener : threadSafeList(this.mOnConversationUpdates)) {
            listener.onConversationUpdate();
        }
    }

    public void notifyJingleRtpConnectionUpdate(
            final Account account,
            final Jid with,
            final String sessionId,
            final RtpEndUserState state) {
        for (OnJingleRtpConnectionUpdate listener :
                threadSafeList(this.onJingleRtpConnectionUpdate)) {
            listener.onJingleRtpConnectionUpdate(account, with, sessionId, state);
        }
    }

    public void notifyJingleRtpConnectionUpdate(
            CallIntegration.AudioDevice selectedAudioDevice,
            Set<CallIntegration.AudioDevice> availableAudioDevices) {
        for (OnJingleRtpConnectionUpdate listener :
                threadSafeList(this.onJingleRtpConnectionUpdate)) {
            listener.onAudioDeviceChanged(selectedAudioDevice, availableAudioDevices);
        }
    }

    public void updateAccountUi() {
        for (final OnAccountUpdate listener : threadSafeList(this.mOnAccountUpdates)) {
            listener.onAccountUpdate();
        }
    }

    public void updateRosterUi() {
        for (OnRosterUpdate listener : threadSafeList(this.mOnRosterUpdates)) {
            listener.onRosterUpdate();
        }
    }

    public void updateBlocklistUi(final OnUpdateBlocklist.Status status) {
        for (OnUpdateBlocklist listener : threadSafeList(this.mOnUpdateBlocklist)) {
            listener.OnUpdateBlocklist(status);
        }
    }

    public void updateMucRosterUi() {
        for (OnMucRosterUpdate listener : threadSafeList(this.mOnMucRosterUpdate)) {
            listener.onMucRosterUpdate();
        }
    }

    public void keyStatusUpdated(AxolotlService.FetchStatus report) {
        for (OnKeyStatusUpdated listener : threadSafeList(this.mOnKeyStatusUpdated)) {
            listener.onKeyStatusUpdated(report);
        }
    }

    public Account findAccountByJid(final Jid jid) {
        for (final Account account : this.accounts) {
            if (account.getJid().asBareJid().equals(jid.asBareJid())) {
                return account;
            }
        }
        return null;
    }

    public Account findAccountByUuid(final String uuid) {
        for (Account account : this.accounts) {
            if (account.getUuid().equals(uuid)) {
                return account;
            }
        }
        return null;
    }

    public Conversation findConversationByUuid(String uuid) {
        for (Conversation conversation : getConversations()) {
            if (conversation.getUuid().equals(uuid)) {
                return conversation;
            }
        }
        return null;
    }

    public Conversation findUniqueConversationByJid(final MiniUri.Xmpp xmppUri) {
        List<Conversation> findings = new ArrayList<>();
        for (Conversation c : getConversations()) {
            if (c.getAccount().isEnabled()
                    && c.getAddress().asBareJid().equals(xmppUri.asJid())
                    && ((c.getMode() == Conversational.MODE_MULTI)
                            == xmppUri.isAction(MiniUri.Xmpp.ACTION_JOIN))) {
                findings.add(c);
            }
        }
        return findings.size() == 1 ? findings.get(0) : null;
    }

    public boolean markRead(final Conversation conversation, boolean dismiss) {
        return markRead(conversation, null, dismiss).size() > 0;
    }

    public void markRead(final Conversation conversation) {
        markRead(conversation, null, true);
    }

    public List<Message> markRead(
            final Conversation conversation, String upToUuid, boolean dismiss) {
        if (dismiss) {
            mNotificationService.clear(conversation);
        }
        final List<Message> readMessages = conversation.markRead(upToUuid);
        if (readMessages.size() > 0) {
            Runnable runnable =
                    () -> {
                        for (Message message : readMessages) {
                            databaseBackend.updateMessage(message, false);
                        }
                    };
            mDatabaseWriterExecutor.execute(runnable);
            updateConversationUi();
            updateUnreadCountBadge();
            return readMessages;
        } else {
            return readMessages;
        }
    }

    public synchronized void updateUnreadCountBadge() {
        int count = unreadCount();
        if (unreadCount != count) {
            Log.d(Config.LOGTAG, "update unread count to " + count);
            if (count > 0) {
                ShortcutBadger.applyCount(getApplicationContext(), count);
            } else {
                ShortcutBadger.removeCount(getApplicationContext());
            }
            unreadCount = count;
        }
    }

    public void sendReadMarker(final Conversation conversation, final String upToUuid) {
        final List<Message> readMessages = this.markRead(conversation, upToUuid, true);
        if (readMessages.isEmpty()) {
            return;
        }
        final var account = conversation.getAccount();
        final var connection = account.getXmppConnection();
        updateConversationUi();
        connection.getManager(DisplayedManager.class).displayed(readMessages);
    }

    public MemorizingTrustManager getMemorizingTrustManager() {
        return this.mMemorizingTrustManager;
    }

    public void setMemorizingTrustManager(MemorizingTrustManager trustManager) {
        this.mMemorizingTrustManager = trustManager;
    }

    public void updateMemorizingTrustManager() {
        final MemorizingTrustManager trustManager = new MemorizingTrustManager(getApplicationContext());
        setMemorizingTrustManager(trustManager);
    }

    public LruCache<String, Bitmap> getBitmapCache() {
        return this.mBitmapCache;
    }

    public Collection<String> getKnownHosts() {
        final Set<String> hosts = new HashSet<>();
        for (final Account account : getAccounts()) {
            hosts.add(account.getServer());
            for (final Contact contact : account.getRoster().getContacts()) {
                if (contact.showInRoster()) {
                    final String server = contact.getServer();
                    if (server != null) {
                        hosts.add(server);
                    }
                }
            }
        }
        if (Config.QUICKSY_DOMAIN != null) {
            hosts.remove(
                    Config.QUICKSY_DOMAIN
                            .toString());
        }
        if (Config.MAGIC_CREATE_DOMAIN != null) {
            hosts.add(Config.MAGIC_CREATE_DOMAIN);
        }
        return hosts;
    }

    public Collection<String> getKnownConferenceHosts() {
        final var builder = new ImmutableSet.Builder<Jid>();
        for (final Account account : accounts) {
            final var connection = account.getXmppConnection();
            builder.addAll(connection.getManager(MultiUserChatManager.class).getServices());
            for (final var bookmark : connection.getManager(BookmarkManager.class).getBookmarks()) {
                final Jid jid = bookmark.getAddress();
                final Jid domain = jid == null ? null : jid.getDomain();
                if (domain == null) {
                    continue;
                }
                builder.add(domain);
            }
        }
        return Collections2.transform(builder.build(), Jid::toString);
    }

    public void sendMessagePacket(
            final Account account,
            final com.siproxygo.android.xmpp.model.stanza.Message packet) {
        final XmppConnection connection = account.getXmppConnection();
        if (connection != null) {
            connection.sendMessagePacket(packet);
        }
    }

    public void sendIqPacket(final Account account, final Iq packet, final Consumer<Iq> callback) {
        final XmppConnection connection = account.getXmppConnection();
        if (connection != null) {
            connection.sendIqPacket(packet, callback, false);
        } else if (callback != null) {
            callback.accept(Iq.TIMEOUT);
        }
    }

    private void deactivateGracePeriod() {
        for (final var account : getAccounts()) {
            account.getXmppConnection().getManager(ActivityManager.class).reset();
        }
    }

    public void refreshAllPresences() {
        for (final var account : getAccounts()) {
            if (account.isConnectionEnabled()) {
                account.getXmppConnection().getManager(PresenceManager.class).available();
            }
        }
    }

    public void refreshAllIdle() {
        for (final var account : getAccounts()) {
            if (account.isConnectionEnabled() && account.isIdleOn()) {
                account.getXmppConnection().getManager(PresenceManager.class).idle();
            }
        }
    }

    public long getLastActivity() {
        return this.mLastActivity;
    }

    public QuickConversationsService getQuickConversationsService() {
        return this.mQuickConversationsService;
    }

    public List<Contact> findContacts(Jid jid, String accountJid) {
        ArrayList<Contact> contacts = new ArrayList<>();
        for (Account account : getAccounts()) {
            if ((account.isEnabled() || accountJid != null)
                    && (accountJid == null
                            || accountJid.equals(account.getJid().asBareJid().toString()))) {
                Contact contact = account.getRoster().getContactFromContactList(jid);
                if (contact != null) {
                    contacts.add(contact);
                }
            }
        }
        return contacts;
    }

    public Conversation findFirstMuc(Jid jid) {
        for (Conversation conversation : getConversations()) {
            if (conversation.getAccount().isEnabled()
                    && conversation.getAddress().asBareJid().equals(jid.asBareJid())
                    && conversation.getMode() == Conversation.MODE_MULTI) {
                return conversation;
            }
        }
        return null;
    }

    public NotificationService getNotificationService() {
        return this.mNotificationService;
    }

    public HttpConnectionManager getHttpConnectionManager() {
        return this.mHttpConnectionManager;
    }

    public void resendFailedMessages(final Message message, final boolean forceP2P) {
        this.mNotificationService.clearFailedDelivery(message);
        message.setTime(System.currentTimeMillis());
        markMessage(message, Message.STATUS_WAITING);
        this.sendMessage(message, true, false, forceP2P);
        if (message.getConversation() instanceof Conversation c) {
            c.sort();
        }
        updateConversationUi();
    }

    public void clearConversationHistory(final Conversation conversation) {
        final long clearDate;
        final String reference;
        if (conversation.countMessages() > 0) {
            Message latestMessage = conversation.getLatestMessage();
            clearDate = latestMessage.getTimeSent() + 1000;
            reference = latestMessage.getServerMsgId();
        } else {
            clearDate = System.currentTimeMillis();
            reference = null;
        }
        conversation.clearMessages();
        conversation.setHasMessagesLeftOnServer(false);
        conversation.setLastClearHistory(clearDate, reference);
        final var filesFuture =
                Futures.submit(
                        () -> databaseBackend.deleteMessagesInConversation(conversation),
                        mDatabaseWriterExecutor);
        final var numFilesDeleted =
                Futures.transform(filesFuture, this::deleteFiles, FILE_ATTACHMENT_EXECUTOR);
        Futures.addCallback(
                numFilesDeleted,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Integer result) {
                        Log.d(
                                Config.LOGTAG,
                                "deleted history for "
                                        + conversation.getAddress()
                                        + " with "
                                        + result
                                        + " files");
                    }

                    @Override
                    public void onFailure(Throwable t) {}
                },
                MoreExecutors.directExecutor());
    }

    private int deleteFiles(final Collection<DatabaseBackend.FilePathInfo> files) {
        final var count = new AtomicInteger();
        for (final var fileInfo : java.util.Objects.requireNonNull(files)) {
            if (Strings.isNullOrEmpty(fileInfo.path) || fileInfo.deleted) {
                continue;
            }
            if (fileInfo.path.charAt(0) == '/') {
                final var file = new File(fileInfo.path);
                synchronized (FILENAMES_TO_IGNORE_DELETION) {
                    FILENAMES_TO_IGNORE_DELETION.add(file.getAbsolutePath());
                }
                if (file.delete()) {
                    final var num = count.getAndIncrement();
                    Log.d(Config.LOGTAG, "deleted file #" + num + " " + file.getAbsolutePath());
                }
            }
        }
        return count.get();
    }

    public boolean sendBlockRequest(
            final Blockable blockable, final boolean reportSpam, final String serverMsgId) {
        final var account = blockable.getAccount();
        final var connection = account.getXmppConnection();
        return connection
                .getManager(BlockingManager.class)
                .block(blockable, reportSpam, serverMsgId);
    }

    public boolean removeBlockedConversations(final Account account, final Jid blockedJid) {
        boolean removed = false;
        synchronized (this.conversations) {
            boolean domainJid = blockedJid.getLocal() == null;
            for (Conversation conversation : this.conversations) {
                boolean jidMatches =
                        (domainJid
                                        && blockedJid
                                                .getDomain()
                                                .equals(conversation.getAddress().getDomain()))
                                || blockedJid.equals(conversation.getAddress().asBareJid());
                if (conversation.getAccount() == account
                        && conversation.getMode() == Conversation.MODE_SINGLE
                        && jidMatches) {
                    this.conversations.remove(conversation);
                    markRead(conversation);
                    conversation.setStatus(Conversation.STATUS_ARCHIVED);
                    Log.d(
                            Config.LOGTAG,
                            account.getJid().asBareJid()
                                    + ": archiving conversation "
                                    + conversation.getAddress().asBareJid()
                                    + " because jid was blocked");
                    updateConversation(conversation);
                    removed = true;
                }
            }
        }
        return removed;
    }

    public void sendUnblockRequest(final Blockable blockable) {
        final var account = blockable.getAccount();
        final var connection = account.getXmppConnection();
        connection.getManager(BlockingManager.class).unblock(blockable);
    }

    public void changeStatus(
            final Account account, final PresenceTemplate template, final String signature) {
        if (!template.getStatusMessage().isEmpty()) {
            databaseBackend.insertPresenceTemplate(template);
        }
        account.setPgpSignature(signature);
        account.setPresenceStatus(template.getStatus());
        account.setPresenceStatusMessage(template.getStatusMessage());
        databaseBackend.updateAccount(account);
        account.getXmppConnection().getManager(PresenceManager.class).available();
    }

    public List<PresenceTemplate> getPresenceTemplates(Account account) {
        List<PresenceTemplate> templates = databaseBackend.getPresenceTemplates();
        for (PresenceTemplate template :
                Presences.asTemplates(account.getSelfContact().getPresences())) {
            if (!templates.contains(template)) {
                templates.add(0, template);
            }
        }
        return templates;
    }

    public void verifyFingerprints(
            final Account account,
            final Jid jid,
            final Collection<ChatAddress.OmemoKey> keys,
            final Consumer<OmemoHandler.Verify> onDone) {
        final var usable =
                keys.stream().filter(k -> k.device() > 0 && k.device() <= Integer.MAX_VALUE).toList();
        if (usable.size() < keys.size()) {
            BisatLog.w(
                    "verify_fingerprint_no_device",
                    "account",
                    account.getJid().asBareJid(),
                    "jid",
                    jid.asBareJid(),
                    "skipped",
                    keys.size() - usable.size());
        }
        if (usable.isEmpty()) {
            onDone.accept(OmemoHandler.Verify.FAILED);
            return;
        }
        final var left = new AtomicInteger(usable.size());
        final Set<OmemoHandler.Verify> outcomes = ConcurrentHashMap.newKeySet();
        for (final var key : usable) {
            account.getXmppConnection()
                    .omemo()
                    .verifyFingerprint(
                            jid,
                            (int) key.device(),
                            key.fingerprint(),
                            outcome -> {
                                outcomes.add(outcome);
                                if (left.decrementAndGet() > 0) {
                                    return;
                                }
                                for (final var first :
                                        List.of(
                                                OmemoHandler.Verify.MISMATCH,
                                                OmemoHandler.Verify.PENDING,
                                                OmemoHandler.Verify.VERIFIED)) {
                                    if (outcomes.contains(first)) {
                                        onDone.accept(first);
                                        return;
                                    }
                                }
                                onDone.accept(OmemoHandler.Verify.FAILED);
                            });
        }
    }

    public ShortcutService getShortcutService() {
        return mShortcutService;
    }

    public void evictPreview(String uuid) {
        if (mBitmapCache.remove(uuid) != null) {
            Log.d(Config.LOGTAG, "deleted cached preview");
        }
    }

    public interface OnMoreMessagesLoaded {
        void onMoreMessagesLoaded(int count, Conversation conversation);

        void informUser(int r);
    }

    public interface OnConversationUpdate {
        void onConversationUpdate();
    }

    public interface OnJingleRtpConnectionUpdate {
        void onJingleRtpConnectionUpdate(
                final Account account,
                final Jid with,
                final String sessionId,
                final RtpEndUserState state);

        void onAudioDeviceChanged(
                CallIntegration.AudioDevice selectedAudioDevice,
                Set<CallIntegration.AudioDevice> availableAudioDevices);
    }

    public interface OnAccountUpdate {
        void onAccountUpdate();
    }

    public interface OnRosterUpdate {
        void onRosterUpdate();
    }

    public interface OnMucRosterUpdate {
        void onMucRosterUpdate();
    }

    public interface OnShowErrorToast {
        void onShowErrorToast(int resId);
    }

    public class XmppConnectionBinder extends Binder {
        public XmppConnectionService getService() {
            return XmppConnectionService.this;
        }
    }

    private class InternalEventReceiver extends BroadcastReceiver {

        @Override
        public void onReceive(final Context context, final Intent intent) {
            onStartCommand(intent, 0, 0);
        }
    }

    private class RestrictedEventReceiver extends BroadcastReceiver {

        private final Collection<String> allowedActions;

        private RestrictedEventReceiver(final Collection<String> allowedActions) {
            this.allowedActions = allowedActions;
        }

        @Override
        public void onReceive(final Context context, final Intent intent) {
            final String action = intent == null ? null : intent.getAction();
            if (allowedActions.contains(action)) {
                onStartCommand(intent, 0, 0);
            } else {
                Log.e(Config.LOGTAG, "restricting broadcast of event " + action);
            }
        }
    }

    public static class OngoingCall {
        public final AbstractJingleConnection.Id id;
        public final Set<Media> media;
        public final boolean reconnecting;

        public OngoingCall(
                AbstractJingleConnection.Id id, Set<Media> media, final boolean reconnecting) {
            this.id = id;
            this.media = media;
            this.reconnecting = reconnecting;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            OngoingCall that = (OngoingCall) o;
            return reconnecting == that.reconnecting
                    && Objects.equal(id, that.id)
                    && Objects.equal(media, that.media);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(id, media, reconnecting);
        }
    }

    public static void toggleForegroundService(final XmppConnectionService service) {
        if (service == null) {
            return;
        }
        service.toggleForegroundService();
    }

    public static void toggleForegroundService(final XmppActivity activity) {
        if (activity == null) {
            return;
        }
        toggleForegroundService(activity.xmppConnectionService);
    }
}
