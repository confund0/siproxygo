package com.siproxygo.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentSender.SendIntentException;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.text.Html;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.base.Strings;
import com.google.common.collect.Iterables;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.zxing.WriterException;
import de.gultsch.common.MiniUri;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.bisat.OmemoHandler;
import com.siproxygo.crypto.PgpEngine;
import com.siproxygo.databinding.DialogCreatingGroupBinding;
import com.siproxygo.databinding.DialogQuickeditBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.Message;
import com.siproxygo.services.AvatarService;
import com.siproxygo.services.BarcodeProvider;
import com.siproxygo.services.NotificationService;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.services.XmppConnectionService.XmppConnectionBinder;
import com.siproxygo.ui.util.MenuDoubleTabUtil;
import com.siproxygo.ui.util.PresenceSelector;
import com.siproxygo.ui.util.SettingsUtils;
import com.siproxygo.ui.util.SoftKeyboardUtils;
import com.siproxygo.ui.widget.AddReactionDialog;
import com.siproxygo.utils.AccountUtils;
import com.siproxygo.utils.Compatibility;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.xmpp.OnKeyStatusUpdated;
import com.siproxygo.xmpp.OnUpdateBlocklist;
import com.siproxygo.xmpp.manager.EasyOnboardingManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import com.siproxygo.xmpp.manager.ReactionManager;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.ImmutableBookmark;
import com.siproxygo.android.xmpp.model.reactions.Restrictions;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

public abstract class XmppActivity extends ActionBarActivity
        implements CreatePublicChannelDialog.CreatePublicChannelDialogListener,
                CreatePrivateGroupChatDialog.CreateConferenceDialogListener {

    public static final String EXTRA_ACCOUNT = "account";
    protected static final int REQUEST_ANNOUNCE_PGP = 0x0101;
    protected static final int REQUEST_INVITE_TO_CONVERSATION = 0x0102;
    protected static final int REQUEST_CHOOSE_PGP_ID = 0x0103;
    protected static final int REQUEST_CREATE_CONFERENCE = 0x0104;
    protected static final int REQUEST_BATTERY_OP = 0x49ff;
    protected static final int REQUEST_POST_NOTIFICATION = 0x50ff;
    public XmppConnectionService xmppConnectionService;
    public boolean xmppConnectionServiceBound = false;

    protected static final String FRAGMENT_TAG_DIALOG = "dialog";

    private boolean isCameraFeatureAvailable = false;

    protected Toast mToast;
    public Runnable onOpenPGPKeyPublished =
            () ->
                    Toast.makeText(
                                    XmppActivity.this,
                                    R.string.openpgp_has_been_published,
                                    Toast.LENGTH_SHORT)
                            .show();
    protected ConferenceInvite mPendingConferenceInvite = null;
    protected ServiceConnection mConnection =
            new ServiceConnection() {

                @Override
                public void onServiceConnected(ComponentName className, IBinder service) {
                    XmppConnectionBinder binder = (XmppConnectionBinder) service;
                    xmppConnectionService = binder.getService();
                    xmppConnectionServiceBound = true;
                    registerListeners();
                    onBackendConnected();
                }

                @Override
                public void onServiceDisconnected(ComponentName arg0) {
                    xmppConnectionServiceBound = false;
                }
            };
    private DisplayMetrics metrics;
    private long mLastUiRefresh = 0;
    private final Handler mRefreshUiHandler = new Handler();
    private final Runnable mRefreshUiRunnable =
            () -> {
                mLastUiRefresh = SystemClock.elapsedRealtime();
                refreshUiReal();
            };
    protected final FutureCallback<Conversation> adhocCallback =
            new FutureCallback<Conversation>() {
                @Override
                public void onSuccess(final Conversation conversation) {
                    switchToConversation(conversation);
                    hideToast();
                }

                @Override
                public void onFailure(@NonNull Throwable throwable) {
                    Log.d(Config.LOGTAG, "could not create adhoc conference", throwable);
                    hideToast();
                    mToast =
                            Toast.makeText(
                                    XmppActivity.this,
                                    R.string.conference_creation_failed,
                                    Toast.LENGTH_LONG);
                    mToast.show();
                }
            };

    public static boolean cancelPotentialWork(Message message, ImageView imageView) {
        final BitmapWorkerTask bitmapWorkerTask = getBitmapWorkerTask(imageView);

        if (bitmapWorkerTask != null) {
            final Message oldMessage = bitmapWorkerTask.message;
            if (oldMessage == null || message != oldMessage) {
                bitmapWorkerTask.cancel(true);
            } else {
                return false;
            }
        }
        return true;
    }

    private static BitmapWorkerTask getBitmapWorkerTask(ImageView imageView) {
        if (imageView != null) {
            final Drawable drawable = imageView.getDrawable();
            if (drawable instanceof AsyncDrawable asyncDrawable) {
                return asyncDrawable.getBitmapWorkerTask();
            }
        }
        return null;
    }

    protected void hideToast() {
        final var toast = this.mToast;
        if (toast == null) {
            return;
        }
        toast.cancel();
    }

    protected void replaceToast(String msg) {
        replaceToast(msg, true);
    }

    protected void replaceToast(String msg, boolean showlong) {
        hideToast();
        mToast = Toast.makeText(this, msg, showlong ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
        mToast.show();
    }

    public final void refreshUi() {
        final long diff = SystemClock.elapsedRealtime() - mLastUiRefresh;
        if (diff > Config.REFRESH_UI_INTERVAL) {
            mRefreshUiHandler.removeCallbacks(mRefreshUiRunnable);
            runOnUiThread(mRefreshUiRunnable);
        } else {
            final long next = Config.REFRESH_UI_INTERVAL - diff;
            mRefreshUiHandler.removeCallbacks(mRefreshUiRunnable);
            mRefreshUiHandler.postDelayed(mRefreshUiRunnable, next);
        }
    }

    protected abstract void refreshUiReal();

    @Override
    public void onStart() {
        super.onStart();
        if (!xmppConnectionServiceBound) {
            connectToBackend();
        } else {
            this.registerListeners();
            this.onBackendConnected();
        }
    }

    public void connectToBackend() {
        Intent intent = new Intent(this, XmppConnectionService.class);
        intent.setAction("ui");
        try {
            startService(intent);
        } catch (IllegalStateException e) {
            Log.w(Config.LOGTAG, "unable to start service from " + getClass().getSimpleName());
        }
        bindService(intent, mConnection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (xmppConnectionServiceBound) {
            this.unregisterListeners();
            unbindService(mConnection);
            xmppConnectionServiceBound = false;
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.R)
    protected void configureCustomNotification(final ShortcutInfoCompat shortcut) {
        final var notificationManager = getSystemService(NotificationManager.class);
        final var channel =
                notificationManager.getNotificationChannel(
                        NotificationService.MESSAGES_NOTIFICATION_CHANNEL, shortcut.getId());
        if (channel != null && channel.getConversationId() != null) {
            ShortcutManagerCompat.pushDynamicShortcut(this, shortcut);
            openNotificationSettings(shortcut);
        } else {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.custom_notifications)
                    .setMessage(R.string.custom_notifications_enable)
                    .setPositiveButton(
                            R.string.continue_btn,
                            (d, w) -> {
                                NotificationService.createConversationChannel(this, shortcut);
                                ShortcutManagerCompat.pushDynamicShortcut(this, shortcut);
                                openNotificationSettings(shortcut);
                            })
                    .setNegativeButton(R.string.cancel, null)
                    .create()
                    .show();
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.R)
    protected void openNotificationSettings(final ShortcutInfoCompat shortcut) {
        final var intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        intent.putExtra(
                Settings.EXTRA_CHANNEL_ID, NotificationService.MESSAGES_NOTIFICATION_CHANNEL);
        intent.putExtra(Settings.EXTRA_CONVERSATION_ID, shortcut.getId());
        startActivity(intent);
    }

    public boolean hasPgp() {
        return xmppConnectionService.getPgpEngine() != null;
    }

    public void showInstallPgpDialog() {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(getString(R.string.openkeychain_required));
        builder.setIconAttribute(android.R.attr.alertDialogIcon);
        builder.setMessage(
                Html.fromHtml(
                        getString(
                                R.string.openkeychain_required_long,
                                getString(R.string.app_name))));
        builder.setNegativeButton(getString(R.string.cancel), null);
        builder.setNeutralButton(
                getString(R.string.restart),
                (dialog, which) -> {
                    if (xmppConnectionServiceBound) {
                        unbindService(mConnection);
                        xmppConnectionServiceBound = false;
                    }
                    stopService(new Intent(XmppActivity.this, XmppConnectionService.class));
                    finish();
                });
        builder.setPositiveButton(
                getString(R.string.install),
                (dialog, which) -> {
                    final Uri uri =
                            Uri.parse("market://details?id=org.sufficientlysecure.keychain");
                    Intent marketIntent = new Intent(Intent.ACTION_VIEW, uri);
                    PackageManager manager = getApplicationContext().getPackageManager();
                    final var infos = manager.queryIntentActivities(marketIntent, 0);
                    if (infos.isEmpty()) {
                        final var website = Uri.parse("http://www.openkeychain.org/");
                        final Intent browserIntent = new Intent(Intent.ACTION_VIEW, website);
                        try {
                            startActivity(browserIntent);
                        } catch (final ActivityNotFoundException e) {
                            Toast.makeText(
                                            this,
                                            R.string.application_found_to_open_website,
                                            Toast.LENGTH_LONG)
                                    .show();
                        }
                    } else {
                        startActivity(marketIntent);
                    }
                    finish();
                });
        builder.create().show();
    }

    public void sendReactions(final Message message, final Collection<String> reactions) {
        final var account = message.getConversation().getAccount();
        final Restrictions restrictions;
        if (message.getConversation() instanceof Conversation c
                && c.getMode() == Conversational.MODE_MULTI) {
            restrictions = c.getMucOptions().getReactionsRestrictions();
        } else {
            restrictions = null;
        }
        final var max = restrictions == null ? null : restrictions.maxReactionsPerUser();
        final var allowList = restrictions == null ? null : restrictions.allowList();
        if (max != null && max < reactions.size()) {
            Toast.makeText(this, R.string.number_reactions_are_restricted, Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        if (allowList != null && !allowList.containsAll(reactions)) {
            Toast.makeText(this, R.string.this_reaction_isnt_allowed, Toast.LENGTH_LONG).show();
            return;
        }
        if (account.getXmppConnection()
                .getManager(ReactionManager.class)
                .sendReactions(message, reactions)) {
            return;
        }
        Toast.makeText(this, R.string.could_not_add_reaction, Toast.LENGTH_LONG).show();
    }

    public void addReaction(final Message message, Consumer<Collection<String>> callback) {
        final var addReactionDialog = new AddReactionDialog(message, callback);
        addReactionDialog.create(this).show();
    }

    protected boolean deleteStatusShown;

    protected void deleteAccount(final Account account) {
        this.deleteAccount(account, null);
    }

    protected void deleteAccount(final Account account, final Runnable postDelete) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        final View dialogView = getLayoutInflater().inflate(R.layout.dialog_delete_account, null);
        builder.setView(dialogView);
        builder.setTitle(R.string.mgmt_account_delete);
        builder.setPositiveButton(getString(R.string.delete), null);
        builder.setNegativeButton(getString(R.string.cancel), null);
        final AlertDialog dialog = builder.create();
        dialog.setOnShowListener(
                dialogInterface -> onShowDeleteDialog(dialogInterface, account, postDelete));
        dialog.show();
    }

    private void onShowDeleteDialog(
            final DialogInterface dialogInterface,
            final Account account,
            final Runnable postDelete) {
        final AlertDialog alertDialog;
        if (dialogInterface instanceof AlertDialog dialog) {
            alertDialog = dialog;
        } else {
            throw new IllegalStateException("DialogInterface was not of type AlertDialog");
        }
        final var button = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        button.setOnClickListener(
                v -> onDeleteDialogButtonClicked(alertDialog, account, postDelete));
    }

    private void onDeleteDialogButtonClicked(
            final AlertDialog dialog, final Account account, final Runnable postDelete) {
        final CheckBox deleteFromServer = dialog.findViewById(R.id.delete_from_server);
        if (deleteFromServer == null) {
            throw new IllegalStateException("AlertDialog did not have button");
        }
        final boolean unregister = deleteFromServer.isChecked();
        if (unregister && !account.isOnlineAndConnected()) {
            Toast.makeText(
                            this,
                            account.isEnabled()
                                    ? R.string.not_connected_try_again
                                    : R.string.enable_account_to_delete,
                            Toast.LENGTH_LONG)
                    .show();
            return;
        }
        deleteStatusShown = true;
        dialog.setOnDismissListener(d -> deleteStatusShown = false);
        dialog.setCancelable(false);
        dialog.findViewById(R.id.delete_confirm).setVisibility(View.GONE);
        dialog.findViewById(R.id.delete_status).setVisibility(View.VISIBLE);
        final TextView address = dialog.findViewById(R.id.delete_status_address);
        address.setText(account.getJid().asBareJid().toString());
        final View server = dialog.findViewById(R.id.delete_status_server);
        final View phone = dialog.findViewById(R.id.delete_status_phone);
        final var positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        final var negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        positive.setEnabled(false);
        negative.setVisibility(View.GONE);
        setDeleteStep(phone, null, getString(R.string.delete_status_phone));
        if (!unregister) {
            setDeleteStep(server, true, getString(R.string.delete_status_server_skipped));
            removeAccountLocally(account, dialog, phone, postDelete);
            return;
        }
        setDeleteStep(server, null, getString(R.string.delete_status_server));
        final var future = xmppConnectionService.removeAccountOnServer(account);
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Void result) {
                        runOnUiThread(
                                () -> {
                                    setDeleteStep(
                                            server, true, getString(R.string.delete_status_server));
                                    removeAccountLocally(account, dialog, phone, postDelete);
                                });
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(Config.LOGTAG, "could not unregister account", t);
                        runOnUiThread(
                                () -> {
                                    setDeleteStep(
                                            server,
                                            false,
                                            getString(
                                                    R.string.delete_status_server_failed,
                                                    t.getMessage()));
                                    setDeleteStep(
                                            phone, false, getString(R.string.delete_status_phone_kept));
                                    dialog.setCancelable(true);
                                    negative.setText(R.string.done);
                                    negative.setVisibility(View.VISIBLE);
                                    negative.setOnClickListener(v -> dialog.dismiss());
                                    positive.setText(R.string.delete_status_phone_only);
                                    positive.setEnabled(true);
                                    positive.setOnClickListener(
                                            v -> {
                                                positive.setEnabled(false);
                                                negative.setVisibility(View.GONE);
                                                setDeleteStep(
                                                        phone,
                                                        null,
                                                        getString(R.string.delete_status_phone));
                                                removeAccountLocally(
                                                        account, dialog, phone, postDelete);
                                            });
                                });
                    }
                },
                MoreExecutors.directExecutor());
    }

    private void removeAccountLocally(
            final Account account,
            final AlertDialog dialog,
            final View phone,
            final Runnable postDelete) {
        xmppConnectionService.deleteAccount(account);
        setDeleteStep(phone, true, getString(R.string.delete_status_phone));
        final var positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        positive.setText(R.string.done);
        positive.setEnabled(true);
        positive.setOnClickListener(
                v -> {
                    dialog.dismiss();
                    if (xmppConnectionService.getAccounts().isEmpty()) {
                        final Intent intent = new Intent(this, WelcomeActivity.class);
                        intent.setFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        startActivity(intent);
                    } else if (postDelete != null) {
                        postDelete.run();
                    }
                });
    }

    private static void setDeleteStep(final View row, final Boolean ok, final String text) {
        final View progress = row.findViewById(R.id.step_progress);
        final ImageView icon = row.findViewById(R.id.step_icon);
        progress.setVisibility(ok == null ? View.VISIBLE : View.GONE);
        icon.setVisibility(ok == null ? View.GONE : View.VISIBLE);
        if (ok != null) {
            icon.setImageResource(ok ? R.drawable.ic_check_circle_24dp : R.drawable.ic_error_24dp);
        }
        ((TextView) row.findViewById(R.id.step_text)).setText(text);
    }

    protected abstract void onBackendConnected();

    protected void registerListeners() {
        if (this instanceof XmppConnectionService.OnConversationUpdate) {
            this.xmppConnectionService.setOnConversationListChangedListener(
                    (XmppConnectionService.OnConversationUpdate) this);
        }
        if (this instanceof XmppConnectionService.OnAccountUpdate) {
            this.xmppConnectionService.setOnAccountListChangedListener(
                    (XmppConnectionService.OnAccountUpdate) this);
        }
        if (this instanceof XmppConnectionService.OnRosterUpdate) {
            this.xmppConnectionService.setOnRosterUpdateListener(
                    (XmppConnectionService.OnRosterUpdate) this);
        }
        if (this instanceof XmppConnectionService.OnMucRosterUpdate) {
            this.xmppConnectionService.setOnMucRosterUpdateListener(
                    (XmppConnectionService.OnMucRosterUpdate) this);
        }
        if (this instanceof OnUpdateBlocklist) {
            this.xmppConnectionService.setOnUpdateBlocklistListener((OnUpdateBlocklist) this);
        }
        if (this instanceof XmppConnectionService.OnShowErrorToast) {
            this.xmppConnectionService.setOnShowErrorToastListener(
                    (XmppConnectionService.OnShowErrorToast) this);
        }
        if (this instanceof OnKeyStatusUpdated) {
            this.xmppConnectionService.setOnKeyStatusUpdatedListener((OnKeyStatusUpdated) this);
        }
        if (this instanceof XmppConnectionService.OnJingleRtpConnectionUpdate) {
            this.xmppConnectionService.setOnRtpConnectionUpdateListener(
                    (XmppConnectionService.OnJingleRtpConnectionUpdate) this);
        }
    }

    protected void unregisterListeners() {
        if (this instanceof XmppConnectionService.OnConversationUpdate) {
            this.xmppConnectionService.removeOnConversationListChangedListener(
                    (XmppConnectionService.OnConversationUpdate) this);
        }
        if (this instanceof XmppConnectionService.OnAccountUpdate) {
            this.xmppConnectionService.removeOnAccountListChangedListener(
                    (XmppConnectionService.OnAccountUpdate) this);
        }
        if (this instanceof XmppConnectionService.OnRosterUpdate) {
            this.xmppConnectionService.removeOnRosterUpdateListener(
                    (XmppConnectionService.OnRosterUpdate) this);
        }
        if (this instanceof XmppConnectionService.OnMucRosterUpdate) {
            this.xmppConnectionService.removeOnMucRosterUpdateListener(
                    (XmppConnectionService.OnMucRosterUpdate) this);
        }
        if (this instanceof OnUpdateBlocklist) {
            this.xmppConnectionService.removeOnUpdateBlocklistListener((OnUpdateBlocklist) this);
        }
        if (this instanceof XmppConnectionService.OnShowErrorToast) {
            this.xmppConnectionService.removeOnShowErrorToastListener(
                    (XmppConnectionService.OnShowErrorToast) this);
        }
        if (this instanceof OnKeyStatusUpdated) {
            this.xmppConnectionService.removeOnNewKeysAvailableListener((OnKeyStatusUpdated) this);
        }
        if (this instanceof XmppConnectionService.OnJingleRtpConnectionUpdate) {
            this.xmppConnectionService.removeRtpConnectionUpdateListener(
                    (XmppConnectionService.OnJingleRtpConnectionUpdate) this);
        }
    }

    boolean toastVerify(final OmemoHandler.Verify outcome) {
        final int text =
                switch (outcome) {
                    case VERIFIED -> R.string.verified_fingerprints;
                    case PENDING -> R.string.fingerprint_pending;
                    case MISMATCH -> R.string.fingerprint_mismatch;
                    case FAILED -> 0;
                };
        if (text != 0) {
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        }
        return outcome == OmemoHandler.Verify.VERIFIED;
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final int itemId = item.getItemId();
        if (itemId == R.id.action_settings) {
            startActivity(
                    new Intent(this, com.siproxygo.ui.activity.SettingsActivity.class));
            return true;
        } else if (itemId == R.id.action_accounts) {
            AccountUtils.launchManageAccounts(this);
            return true;
        } else if (itemId == R.id.action_account) {
            AccountUtils.launchManageAccount(this);
            return true;
        } else if (itemId == android.R.id.home) {
            finish();
            return true;
        } else if (itemId == R.id.action_show_qr_code) {
            showQrCode();
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    public void selectPresence(
            final Conversation conversation, final PresenceSelector.OnPresenceSelected listener) {
        final Contact contact = conversation.getContact();
        if (contact.showInRoster() || contact.isSelf()) {
            final var presences = contact.getPresences();
            if (presences.isEmpty()) {
                if (contact.isSelf()) {
                    conversation.setNextCounterpart(null);
                    listener.onPresenceSelected();
                } else if (!contact.getOption(Contact.Options.TO)
                        && !contact.getOption(Contact.Options.ASKING)
                        && contact.getAccount().getStatus() == Account.State.ONLINE) {
                    showAskForPresenceDialog(contact);
                } else if (!contact.getOption(Contact.Options.TO)
                        || !contact.getOption(Contact.Options.FROM)) {
                    PresenceSelector.warnMutualPresenceSubscription(this, conversation, listener);
                } else {
                    conversation.setNextCounterpart(null);
                    listener.onPresenceSelected();
                }
            } else if (presences.size() == 1) {
                conversation.setNextCounterpart(Iterables.getFirst(presences, null).getFrom());
                listener.onPresenceSelected();
            } else {
                PresenceSelector.showPresenceSelectionDialog(this, conversation, listener);
            }
        } else {
            showAddToRosterDialog(conversation.getContact());
        }
    }

    @SuppressLint("UnsupportedChromeOsCameraSystemFeature")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        metrics = getResources().getDisplayMetrics();
        this.isCameraFeatureAvailable =
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
    }

    protected boolean isCameraFeatureAvailable() {
        return this.isCameraFeatureAvailable;
    }

    protected boolean isOptimizingBattery() {
        final PowerManager pm = getSystemService(PowerManager.class);
        return !pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    protected boolean isAffectedByDataSaver() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            final ConnectivityManager cm =
                    (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            return cm != null
                    && cm.isActiveNetworkMetered()
                    && Compatibility.getRestrictBackgroundStatus(cm)
                            == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
        } else {
            return false;
        }
    }

    protected SharedPreferences getPreferences() {
        return PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
    }

    public void switchToConversation(Conversation conversation) {
        switchToConversation(conversation, null);
    }

    public void switchToConversationAndQuote(Conversation conversation, String text) {
        switchToConversation(conversation, text, true, null, false, false);
    }

    public void switchToConversation(Conversation conversation, String text) {
        switchToConversation(conversation, text, false, null, false, false);
    }

    public void switchToConversationDoNotAppend(Conversation conversation, String text) {
        switchToConversation(conversation, text, false, null, false, true);
    }

    public void highlightInMuc(Conversation conversation, String nick) {
        switchToConversation(conversation, null, false, nick, false, false);
    }

    public void privateMsgInMuc(Conversation conversation, String nick) {
        switchToConversation(conversation, null, false, nick, true, false);
    }

    private void switchToConversation(
            Conversation conversation,
            String text,
            boolean asQuote,
            String nick,
            boolean pm,
            boolean doNotAppend) {
        Intent intent = new Intent(this, ConversationsActivity.class);
        intent.setAction(ConversationsActivity.ACTION_VIEW_CONVERSATION);
        intent.putExtra(ConversationsActivity.EXTRA_CONVERSATION, conversation.getUuid());
        if (text != null) {
            intent.putExtra(Intent.EXTRA_TEXT, text);
            if (asQuote) {
                intent.putExtra(ConversationsActivity.EXTRA_AS_QUOTE, true);
            }
        }
        if (nick != null) {
            intent.putExtra(ConversationsActivity.EXTRA_NICK, nick);
            intent.putExtra(ConversationsActivity.EXTRA_IS_PRIVATE_MESSAGE, pm);
        }
        if (doNotAppend) {
            intent.putExtra(ConversationsActivity.EXTRA_DO_NOT_APPEND, true);
        }
        intent.setFlags(intent.getFlags() | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
        if (!(this instanceof ConversationsActivity)) {
            finish();
        }
    }

    protected void openConversationsForBookmark(final Bookmark existing) {
        final var account = existing.getAccount();
        final Jid jid = existing.getFullAddress();
        if (jid == null) {
            Toast.makeText(this, R.string.invalid_jid, Toast.LENGTH_SHORT).show();
            return;
        }
        final Conversation conversation =
                xmppConnectionService.findOrCreateConversation(account, jid, true, true, true);
        if (!existing.isAutoJoin()) {
            final var bookmark =
                    ImmutableBookmark.builder().from(existing).isAutoJoin(true).build();
            xmppConnectionService.createBookmark(bookmark.getAccount(), bookmark);
        }
        SoftKeyboardUtils.hideSoftKeyboard(this);
        switchToConversation(conversation);
    }

    public void switchToContactDetails(Contact contact) {
        switchToContactDetails(contact, null);
    }

    public void switchToContactDetails(Contact contact, String messageFingerprint) {
        Intent intent = new Intent(this, ContactDetailsActivity.class);
        intent.setAction(ContactDetailsActivity.ACTION_VIEW_CONTACT);
        intent.putExtra(EXTRA_ACCOUNT, contact.getAccount().getJid().asBareJid().toString());
        intent.putExtra("contact", contact.getAddress().toString());
        intent.putExtra("fingerprint", messageFingerprint);
        startActivity(intent);
    }

    public void switchToAccount(Account account, String fingerprint) {
        switchToAccount(account, false, fingerprint);
    }

    public void switchToAccount(Account account) {
        switchToAccount(account, false, null);
    }

    public void switchToAccount(Account account, boolean init, String fingerprint) {
        Intent intent = new Intent(this, AccountActivity.class);
        intent.putExtra("jid", account.getJid().asBareJid().toString());
        intent.putExtra("init", init);
        if (init) {
            intent.setFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TASK
                            | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        }
        if (fingerprint != null) {
            intent.putExtra("fingerprint", fingerprint);
        }
        startActivity(intent);
        if (init) {
            overridePendingTransition(0, 0);
        }
    }

    protected void delegateUriPermissionsToService(Uri uri) {
        Intent intent = new Intent(this, XmppConnectionService.class);
        intent.setAction(Intent.ACTION_SEND);
        intent.setData(uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startService(intent);
        } catch (Exception e) {
            Log.e(Config.LOGTAG, "unable to delegate uri permission", e);
        }
    }

    protected void inviteToConversation(Conversation conversation) {
        startActivityForResult(
                ChooseContactActivity.create(this, conversation), REQUEST_INVITE_TO_CONVERSATION);
    }

    public void inviteToRoom(final Conversation conversation, final Jid jid) {
        Futures.addCallback(
                xmppConnectionService.invite(conversation, jid),
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final Void result) {}

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        Log.d(Config.LOGTAG, "could not invite " + jid, t);
                        Toast.makeText(
                                        XmppActivity.this,
                                        getString(
                                                R.string.could_not_invite,
                                                jid.asBareJid().toString(),
                                                t.getMessage()),
                                        Toast.LENGTH_LONG)
                                .show();
                    }
                },
                ContextCompat.getMainExecutor(this));
    }

    protected void announcePgp(
            final Account account,
            final Conversation conversation,
            Intent intent,
            final Runnable onSuccess) {
        final var pgpId = account.getPgpId();
        if (pgpId.isPresent()) {
            final String status = Strings.nullToEmpty(account.getPresenceStatusMessage());
            final var future =
                    xmppConnectionService.getPgpEngine().generateSignature(intent, account, status);
            Futures.addCallback(
                    future,
                    new FutureCallback<>() {
                        @Override
                        public void onSuccess(String signature) {
                            account.setPgpSignature(signature);
                            xmppConnectionService.databaseBackend.updateAccount(account);
                            account.getXmppConnection()
                                    .getManager(PresenceManager.class)
                                    .available();
                            if (conversation != null) {
                                conversation.setNextEncryption(Message.ENCRYPTION_PGP);
                                xmppConnectionService.updateConversation(conversation);
                                refreshUi();
                            }
                            if (onSuccess == null) {
                                return;
                            }
                            onSuccess.run();
                        }

                        @Override
                        public void onFailure(@NonNull final Throwable t) {
                            if (t instanceof PgpEngine.UserInputRequiredException e) {
                                try {
                                    startIntentSenderForResult(
                                            e.getPendingIntent().getIntentSender(),
                                            REQUEST_ANNOUNCE_PGP,
                                            null,
                                            0,
                                            0,
                                            0,
                                            Compatibility.pgpStartIntentSenderOptions());
                                } catch (final SendIntentException ignored) {
                                }
                            } else {
                                account.resetPgp();
                                xmppConnectionService.databaseBackend.updateAccount(account);
                                choosePgpSignId(account);
                            }
                        }
                    },
                    ContextCompat.getMainExecutor(this));
        } else {
            choosePgpSignId(account);
        }
    }

    protected void choosePgpSignId(final Account account) {
        final var future = xmppConnectionService.getPgpEngine().chooseKey(account);
        Futures.addCallback(
                future,
                new FutureCallback<Void>() {
                    @Override
                    public void onSuccess(Void result) {}

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        if (t instanceof PgpEngine.UserInputRequiredException e) {
                            try {
                                startIntentSenderForResult(
                                        e.getPendingIntent().getIntentSender(),
                                        REQUEST_CHOOSE_PGP_ID,
                                        null,
                                        0,
                                        0,
                                        0,
                                        Compatibility.pgpStartIntentSenderOptions());
                            } catch (final SendIntentException ignored) {
                            }
                        }
                    }
                },
                ContextCompat.getMainExecutor(this));
    }

    protected void showAddToRosterDialog(final Contact contact) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(contact.getAddress().toString());
        builder.setMessage(getString(R.string.not_in_roster));
        builder.setNegativeButton(getString(R.string.cancel), null);
        builder.setPositiveButton(
                getString(R.string.add_contact),
                (dialog, which) -> xmppConnectionService.createContact(contact));
        builder.create().show();
    }

    private void showAskForPresenceDialog(final Contact contact) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(contact.getAddress().toString());
        builder.setMessage(R.string.request_presence_updates);
        builder.setNegativeButton(R.string.cancel, null);
        builder.setPositiveButton(
                R.string.request_now,
                (dialog, which) -> {
                    final var connection = contact.getAccount().getXmppConnection();
                    connection
                            .getManager(PresenceManager.class)
                            .subscribe(contact.getAddress().asBareJid());
                });
        builder.create().show();
    }

    protected void quickEdit(String previousValue, @StringRes int hint, OnValueEdited callback) {
        quickEdit(previousValue, callback, hint, false, false);
    }

    protected void quickEdit(
            String previousValue,
            @StringRes int hint,
            OnValueEdited callback,
            boolean permitEmpty) {
        quickEdit(previousValue, callback, hint, false, permitEmpty);
    }

    protected void quickPasswordEdit(String previousValue, OnValueEdited callback) {
        quickEdit(previousValue, callback, R.string.password, true, false);
    }

    @SuppressLint("InflateParams")
    private void quickEdit(
            final String previousValue,
            final OnValueEdited callback,
            final @StringRes int hint,
            boolean password,
            boolean permitEmpty) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        final DialogQuickeditBinding binding =
                DataBindingUtil.inflate(
                        getLayoutInflater(), R.layout.dialog_quickedit, null, false);
        if (password) {
            binding.inputEditText.setInputType(
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        builder.setPositiveButton(R.string.accept, null);
        if (hint != 0) {
            binding.inputLayout.setHint(getString(hint));
        }
        binding.inputEditText.requestFocus();
        if (previousValue != null) {
            binding.inputEditText.getText().append(previousValue);
        }
        builder.setView(binding.getRoot());
        builder.setNegativeButton(R.string.cancel, null);
        final AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> SoftKeyboardUtils.showKeyboard(binding.inputEditText));
        dialog.show();
        View.OnClickListener clickListener =
                v -> {
                    String value = binding.inputEditText.getText().toString();
                    if (!value.equals(previousValue) && (!value.trim().isEmpty() || permitEmpty)) {
                        String error = callback.onValueEdited(value);
                        if (error != null) {
                            binding.inputLayout.setError(error);
                            return;
                        }
                    }
                    SoftKeyboardUtils.hideSoftKeyboard(binding.inputEditText);
                    dialog.dismiss();
                };
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(clickListener);
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE)
                .setOnClickListener(
                        (v -> {
                            SoftKeyboardUtils.hideSoftKeyboard(binding.inputEditText);
                            dialog.dismiss();
                        }));
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(dialog1 -> {
            SoftKeyboardUtils.hideSoftKeyboard(binding.inputEditText);
        });
    }

    protected boolean hasStoragePermission(int requestCode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE}, requestCode);
                return false;
            } else {
                return true;
            }
        } else {
            return true;
        }
    }

    protected void onActivityResult(int requestCode, int resultCode, final Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_INVITE_TO_CONVERSATION && resultCode == RESULT_OK) {
            mPendingConferenceInvite = ConferenceInvite.parse(data);
            if (xmppConnectionServiceBound && mPendingConferenceInvite != null) {
                if (mPendingConferenceInvite.execute(this)) {
                    mToast = Toast.makeText(this, R.string.creating_conference, Toast.LENGTH_LONG);
                    mToast.show();
                }
                mPendingConferenceInvite = null;
            }
        } else if (requestCode == REQUEST_CREATE_CONFERENCE
                && resultCode == RESULT_OK
                && xmppConnectionServiceBound) {
            final Account account = extractAccount(data);
            final String name = data.getStringExtra(ChooseContactActivity.EXTRA_GROUP_CHAT_NAME);
            final List<Jid> addresses = ChooseContactActivity.extractJabberIds(data);
            if (account == null || addresses.isEmpty()) {
                return;
            }
            final var future = xmppConnectionService.createAdhocConference(account, name, addresses);
            Futures.addCallback(
                    future, creatingGroupCallback(), ContextCompat.getMainExecutor(this));
        }
    }

    private FutureCallback<Conversation> creatingGroupCallback() {
        final DialogCreatingGroupBinding binding =
                DataBindingUtil.inflate(
                        getLayoutInflater(), R.layout.dialog_creating_group, null, false);
        final AlertDialog dialog =
                new MaterialAlertDialogBuilder(this)
                        .setView(binding.getRoot())
                        .setCancelable(false)
                        .create();
        dialog.show();
        getLifecycle()
                .addObserver(
                        new DefaultLifecycleObserver() {
                            @Override
                            public void onDestroy(@NonNull final LifecycleOwner owner) {
                                dialog.dismiss();
                            }
                        });
        return new FutureCallback<Conversation>() {
            @Override
            public void onSuccess(final Conversation conversation) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                binding.progress.setVisibility(View.GONE);
                binding.check.setVisibility(View.VISIBLE);
                binding.message.setText(R.string.group_created);
                mRefreshUiHandler.postDelayed(
                        () -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            dialog.dismiss();
                            switchToConversation(conversation);
                        },
                        700);
            }

            @Override
            public void onFailure(@NonNull final Throwable throwable) {
                if (!isFinishing() && !isDestroyed()) {
                    dialog.dismiss();
                }
                Log.d(Config.LOGTAG, "could not create adhoc conference", throwable);
                mToast =
                        Toast.makeText(
                                XmppActivity.this,
                                R.string.conference_creation_failed,
                                Toast.LENGTH_LONG);
                mToast.show();
            }
        };
    }

    protected void showCreatePrivateGroupChatDialog(final List<String> activatedAccounts) {
        final var ft = getSupportFragmentManager().beginTransaction();
        final var prev = getSupportFragmentManager().findFragmentByTag(FRAGMENT_TAG_DIALOG);
        if (prev != null) {
            ft.remove(prev);
        }
        ft.addToBackStack(null);
        CreatePrivateGroupChatDialog.newInstance(activatedAccounts).show(ft, FRAGMENT_TAG_DIALOG);
    }

    @Override
    public void onCreateDialogPositiveClick(final Account account, final String name) {
        if (!xmppConnectionServiceBound || account == null) {
            return;
        }
        final Intent intent = new Intent(getApplicationContext(), ChooseContactActivity.class);
        intent.putExtra(ChooseContactActivity.EXTRA_SHOW_ENTER_JID, false);
        intent.putExtra(ChooseContactActivity.EXTRA_SELECT_MULTIPLE, true);
        intent.putExtra(ChooseContactActivity.EXTRA_GROUP_CHAT_NAME, name.trim());
        intent.putExtra(
                ChooseContactActivity.EXTRA_ACCOUNT, account.getJid().asBareJid().toString());
        intent.putExtra(ChooseContactActivity.EXTRA_TITLE_RES_ID, R.string.choose_participants);
        startActivityForResult(intent, REQUEST_CREATE_CONFERENCE);
    }

    @Override
    public void onCreatePublicChannel(Account account, String name, Jid address) {
        mToast = Toast.makeText(this, R.string.creating_channel, Toast.LENGTH_LONG);
        mToast.show();
        final var future =
                account.getXmppConnection()
                        .getManager(MultiUserChatManager.class)
                        .createPublicChannel(address, name);
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final Conversation conversation) {
                        hideToast();
                        switchToConversation(conversation);
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(Config.LOGTAG, "could not create channel", t);
                        replaceToast(getString(R.string.unable_to_set_channel_configuration));
                        final var conversation = xmppConnectionService.find(account, address);
                        if (conversation != null) {
                            switchToConversation(conversation);
                        }
                    }
                },
                ContextCompat.getMainExecutor(this));
    }

    public void copyAddress(final String address) {
        if (copyTextToClipboard(address, R.string.copy_jabber_id)
                && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.jabber_id_copied_to_clipboard, Toast.LENGTH_SHORT)
                    .show();
        }
    }

    public boolean copyTextToClipboard(String text, int labelResId) {
        ClipboardManager mClipBoardManager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        String label = getResources().getString(labelResId);
        if (mClipBoardManager != null) {
            ClipData mClipData = ClipData.newPlainText(label, text);
            mClipBoardManager.setPrimaryClip(mClipData);
            return true;
        }
        return false;
    }

    protected MiniUri getShareableUri() {
        return getShareableUri(false);
    }

    protected MiniUri getShareableUri(boolean http) {
        return null;
    }

    protected void shareLink(final boolean http) {
        final var uri = getShareableUri(http);
        if (uri == null) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, getShareableUri(http).asUri().toString());
        try {
            startActivity(Intent.createChooser(intent, getText(R.string.share_uri_with)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_application_to_share_uri, Toast.LENGTH_SHORT).show();
        }
    }

    protected void launchOpenKeyChain(long keyId) {
        PgpEngine pgp = XmppActivity.this.xmppConnectionService.getPgpEngine();
        try {
            startIntentSenderForResult(
                    pgp.getIntentForKey(keyId).getIntentSender(),
                    0,
                    null,
                    0,
                    0,
                    0,
                    Compatibility.pgpStartIntentSenderOptions());
        } catch (final Throwable e) {
            Log.d(Config.LOGTAG, "could not launch OpenKeyChain", e);
            Toast.makeText(XmppActivity.this, R.string.openpgp_error, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        SettingsUtils.applyScreenshotSetting(this);
    }

    @Override
    public void onPause() {
        super.onPause();
    }

    @Override
    public boolean onMenuOpened(int id, Menu menu) {
        if (id == AppCompatDelegate.FEATURE_SUPPORT_ACTION_BAR && menu != null) {
            MenuDoubleTabUtil.recordMenuOpen();
        }
        return super.onMenuOpened(id, menu);
    }

    public void showQrCode(final Account account) {
        final var connection = account.getXmppConnection();
        final var manager = connection.getManager(EasyOnboardingManager.class);
        final var future = manager.inviteOrFallback();
        final Toast toast;
        if (future.isDone()) {
            toast = null;
        } else {
            toast = Toast.makeText(this, R.string.please_wait, Toast.LENGTH_LONG);
            toast.show();
        }
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final MiniUri.Xmpp result) {
                        Toasts.hide(toast);
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        showQrCode(result);
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.e(Config.LOGTAG, "could not fetch invite uri", t);
                    }
                },
                ContextCompat.getMainExecutor(this));
    }

    protected void showQrCode() {
        showQrCode(getShareableUri());
    }

    protected void showQrCode(final MiniUri uri) {
        if (uri == null) {
            return;
        }
        final Bitmap bitmap = createQrCodeBitmap(uri.asUri().toString());
        if (bitmap == null) {
            return;
        }
        final ImageView view = new ImageView(this);
        view.setBackgroundColor(qrCodeBackgroundColor());
        view.setImageBitmap(bitmap);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setView(view);
        builder.create().show();
    }

    protected int qrCodeBackgroundColor() {
        return Activities.isNightMode(this)
                ? MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorSurfaceInverse,
                        "No inverse surface color configured")
                : MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorSurfaceContainerHighest,
                        "No surface color configured");
    }

    @Nullable
    protected Bitmap createQrCodeBitmap(final String text) {
        final Point size = new Point();
        getWindowManager().getDefaultDisplay().getSize(size);
        final int width = Math.min(size.x, size.y);
        final int black;
        final int white;
        if (Activities.isNightMode(this)) {
            black =
                    MaterialColors.getColor(
                            this,
                            com.google.android.material.R.attr.colorSurfaceContainerHighest,
                            "No surface color configured");
            white =
                    MaterialColors.getColor(
                            this,
                            com.google.android.material.R.attr.colorSurfaceInverse,
                            "No inverse surface color configured");
        } else {
            black =
                    MaterialColors.getColor(
                            this,
                            com.google.android.material.R.attr.colorSurfaceInverse,
                            "No inverse surface color configured");
            white =
                    MaterialColors.getColor(
                            this,
                            com.google.android.material.R.attr.colorSurfaceContainerHighest,
                            "No surface color configured");
        }
        try {
            return BarcodeProvider.create2dBarcodeBitmap(text, width, black, white);
        } catch (final WriterException e) {
            Log.e(Config.LOGTAG, "could not create qr code", e);
            return null;
        }
    }

    protected Account extractAccount(Intent intent) {
        final String jid = intent != null ? intent.getStringExtra(EXTRA_ACCOUNT) : null;
        try {
            return jid != null ? xmppConnectionService.findAccountByJid(Jid.of(jid)) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public AvatarService avatarService() {
        return xmppConnectionService.getAvatarService();
    }

    public void loadBitmap(Message message, ImageView imageView) {
        Bitmap bm;
        try {
            bm =
                    xmppConnectionService
                            .getFileBackend()
                            .getThumbnail(message, (int) (metrics.density * 288), true);
        } catch (IOException e) {
            bm = null;
        }
        if (bm != null) {
            cancelPotentialWork(message, imageView);
            imageView.setImageBitmap(bm);
            imageView.setBackgroundColor(0x00000000);
        } else {
            if (cancelPotentialWork(message, imageView)) {
                imageView.setBackgroundColor(0xff333333);
                imageView.setImageDrawable(null);
                final BitmapWorkerTask task = new BitmapWorkerTask(imageView);
                final AsyncDrawable asyncDrawable = new AsyncDrawable(getResources(), null, task);
                imageView.setImageDrawable(asyncDrawable);
                try {
                    task.execute(message);
                } catch (final RejectedExecutionException ignored) {
                    ignored.printStackTrace();
                }
            }
        }
    }

    protected interface OnValueEdited {
        String onValueEdited(String value);
    }

    public static class ConferenceInvite {
        private String uuid;
        private final List<Jid> jids = new ArrayList<>();

        public static ConferenceInvite parse(Intent data) {
            ConferenceInvite invite = new ConferenceInvite();
            invite.uuid = data.getStringExtra(ChooseContactActivity.EXTRA_CONVERSATION);
            if (invite.uuid == null) {
                return null;
            }
            invite.jids.addAll(ChooseContactActivity.extractJabberIds(data));
            return invite;
        }

        public boolean execute(final XmppActivity activity) {
            final XmppConnectionService service = activity.xmppConnectionService;
            final Conversation conversation = service.findConversationByUuid(this.uuid);
            if (conversation == null) {
                return false;
            }
            if (conversation.getMode() == Conversation.MODE_MULTI) {
                for (final Jid jid : jids) {
                    activity.inviteToRoom(conversation, jid);
                }
                return false;
            } else {
                final var account = conversation.getAccount();
                jids.add(conversation.getAddress().asBareJid());
                final var future = service.createAdhocConference(account, null, jids);
                Futures.addCallback(
                        future, activity.adhocCallback, ContextCompat.getMainExecutor(activity));
                return !future.isDone();
            }
        }
    }

    static class BitmapWorkerTask extends AsyncTask<Message, Void, Bitmap> {
        private final WeakReference<ImageView> imageViewReference;
        private Message message = null;

        private BitmapWorkerTask(ImageView imageView) {
            this.imageViewReference = new WeakReference<>(imageView);
        }

        @Override
        protected Bitmap doInBackground(Message... params) {
            if (isCancelled()) {
                return null;
            }
            message = params[0];
            try {
                final XmppActivity activity = find(imageViewReference);
                if (activity != null && activity.xmppConnectionService != null) {
                    return activity.xmppConnectionService
                            .getFileBackend()
                            .getThumbnail(message, (int) (activity.metrics.density * 288), false);
                } else {
                    return null;
                }
            } catch (IOException e) {
                return null;
            }
        }

        @Override
        protected void onPostExecute(final Bitmap bitmap) {
            if (!isCancelled()) {
                final ImageView imageView = imageViewReference.get();
                if (imageView != null) {
                    imageView.setImageBitmap(bitmap);
                    imageView.setBackgroundColor(bitmap == null ? 0xff333333 : 0x00000000);
                }
            }
        }
    }

    private static class AsyncDrawable extends BitmapDrawable {
        private final WeakReference<BitmapWorkerTask> bitmapWorkerTaskReference;

        private AsyncDrawable(Resources res, Bitmap bitmap, BitmapWorkerTask bitmapWorkerTask) {
            super(res, bitmap);
            bitmapWorkerTaskReference = new WeakReference<>(bitmapWorkerTask);
        }

        private BitmapWorkerTask getBitmapWorkerTask() {
            return bitmapWorkerTaskReference.get();
        }
    }

    public static XmppActivity find(@NonNull WeakReference<ImageView> viewWeakReference) {
        final View view = viewWeakReference.get();
        return view == null ? null : find(view);
    }

    public static XmppActivity find(@NonNull final View view) {
        Context context = view.getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof XmppActivity) {
                return (XmppActivity) context;
            }
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }
}
