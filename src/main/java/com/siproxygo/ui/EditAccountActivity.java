package com.siproxygo.ui;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.security.KeyChain;
import android.security.KeyChainAliasCallback;
import android.text.Editable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;
import com.google.common.base.CharMatcher;
import com.google.common.base.Strings;
import de.gultsch.common.Linkify;
import de.gultsch.common.MiniUri;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.crypto.axolotl.AxolotlService;
import com.siproxygo.databinding.ActivityEditAccountBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.services.XmppConnectionService.OnAccountUpdate;
import com.siproxygo.ui.adapter.KnownHostsAdapter;
import com.siproxygo.ui.text.FixedURLSpan;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.ui.util.PendingItem;
import com.siproxygo.utils.Resolver;
import com.siproxygo.utils.TorServiceUtils;
import com.siproxygo.utils.UIHelper;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.OnKeyStatusUpdated;
import com.siproxygo.xmpp.OnUpdateBlocklist;
import com.siproxygo.xmpp.manager.OAuthManager;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class EditAccountActivity extends OmemoActivity
        implements OnAccountUpdate,
                OnUpdateBlocklist,
                OnKeyStatusUpdated,
                KeyChainAliasCallback,
                XmppConnectionService.OnShowErrorToast {

    public static final String EXTRA_OPENED_FROM_NOTIFICATION = "opened_from_notification";

    private static final int REQUEST_ORBOT = 0xff22;
    private static final int REQUEST_LOCAL_NETWORK = 0xff33;
    private Jid jidToEdit;
    private boolean mUsernameMode = false;
    private boolean mShowOptions = false;
    private Account mAccount;
    private KnownHostsAdapter mKnownHostsAdapter;
    private Set<OAuthManager.PendingAuthorization> processedPendingAuthorizations = new HashSet<>();
    private final OnClickListener mCancelButtonClickListener = v -> finish();

    private final OnClickListener mAvatarClickListener =
            new OnClickListener() {
                @Override
                public void onClick(final View view) {
                    if (mAccount != null) {
                        final Intent intent =
                                new Intent(
                                        getApplicationContext(),
                                        PublishProfilePictureActivity.class);
                        intent.putExtra(EXTRA_ACCOUNT, mAccount.getJid().asBareJid().toString());
                        startActivity(intent);
                    }
                }
            };
    private String mSavedInstanceAccount;
    private MiniUri.Xmpp pendingUri = null;
    private final PendingItem<MiniUri.Application> pendingOauth = new PendingItem<>();
    private ActivityEditAccountBinding binding;
    private final OnClickListener mSaveButtonClickListener =
            new OnClickListener() {

                @Override
                public void onClick(final View v) {
                    final String password = binding.accountPassword.getText().toString();
                    final boolean accountInfoEdited = accountInfoEdited();

                    if (mAccount != null
                            && Arrays.asList(Account.State.DISABLED, Account.State.LOGGED_OUT)
                                    .contains(mAccount.getStatus())
                            && !accountInfoEdited) {
                        mAccount.setOption(Account.OPTION_SOFT_DISABLED, false);
                        mAccount.setOption(Account.OPTION_DISABLED, false);
                        if (!xmppConnectionService.updateAccount(mAccount)) {
                            Toast.makeText(
                                            EditAccountActivity.this,
                                            R.string.unable_to_update_account,
                                            Toast.LENGTH_SHORT)
                                    .show();
                        }
                        return;
                    }
                    if (mUsernameMode && binding.accountJid.getText().toString().contains("@")) {
                        binding.accountJidLayout.setError(getString(R.string.invalid_username));
                        removeErrorsOnAllBut(binding.accountJidLayout);
                        binding.accountJid.requestFocus();
                        return;
                    }

                    final boolean startOrbot =
                            mAccount != null
                                    && mAccount.getStatus() == Account.State.PROXY_NOT_AVAILABLE
                                    && AppSettings.isOrbotProxyUrl(mAccount.proxyUrl());
                    if (startOrbot) {
                        if (TorServiceUtils.isOrbotInstalled(EditAccountActivity.this)) {
                            TorServiceUtils.startOrbot(EditAccountActivity.this, REQUEST_ORBOT);
                        } else {
                            TorServiceUtils.downloadOrbot(EditAccountActivity.this, REQUEST_ORBOT);
                        }
                        return;
                    }
                    if (mAccount != null
                            && mAccount.getStatus()
                                    == Account.State.MISSING_LOCAL_NETWORK_PERMISSION
                            && Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                        requestPermissions(
                                new String[] {Manifest.permission.ACCESS_LOCAL_NETWORK},
                                REQUEST_LOCAL_NETWORK);
                        return;
                    }
                    if (inNeedOfSaslAccept()) {
                        mAccount.resetPinnedMechanism();
                        if (!xmppConnectionService.updateAccount(mAccount)) {
                            Toast.makeText(
                                            EditAccountActivity.this,
                                            R.string.unable_to_update_account,
                                            Toast.LENGTH_SHORT)
                                    .show();
                        }
                        return;
                    }

                    final boolean auth =
                            !accountInfoEdited
                                    && mAccount != null
                                    && mAccount.getStatus()
                                            == Account.State.PENDING_OAUTH_AUTHORIZATION;
                    if (auth) {
                        launchPendingAuthorization();
                        return;
                    }

                    final Jid jid;
                    try {
                        if (mUsernameMode) {
                            jid =
                                    Jid.of(
                                            binding.accountJid.getText().toString(),
                                            getUserModeDomain(),
                                            null);
                        } else {
                            jid = Jid.ofUserInput(binding.accountJid.getText().toString());
                            Resolver.checkDomain(jid);
                        }
                    } catch (final NullPointerException | IllegalArgumentException e) {
                        if (mUsernameMode) {
                            binding.accountJidLayout.setError(getString(R.string.invalid_username));
                        } else {
                            binding.accountJidLayout.setError(getString(R.string.invalid_jid));
                        }
                        binding.accountJid.requestFocus();
                        removeErrorsOnAllBut(binding.accountJidLayout);
                        return;
                    }
                    final String hostname;
                    int numericPort = 5222;
                    if (mShowOptions) {
                        hostname = CharMatcher.whitespace().removeFrom(binding.hostname.getText());
                        final String port =
                                CharMatcher.whitespace().removeFrom(binding.port.getText());
                        if (Resolver.invalidHostname(hostname)) {
                            binding.hostnameLayout.setError(getString(R.string.not_valid_hostname));
                            binding.hostname.requestFocus();
                            removeErrorsOnAllBut(binding.hostnameLayout);
                            return;
                        }
                        if (!hostname.isEmpty()) {
                            try {
                                numericPort = Integer.parseInt(port);
                                if (numericPort < 0 || numericPort > 65535) {
                                    binding.portLayout.setError(
                                            getString(R.string.not_a_valid_port));
                                    removeErrorsOnAllBut(binding.portLayout);
                                    binding.port.requestFocus();
                                    return;
                                }

                            } catch (NumberFormatException e) {
                                binding.portLayout.setError(getString(R.string.not_a_valid_port));
                                removeErrorsOnAllBut(binding.portLayout);
                                binding.port.requestFocus();
                                return;
                            }
                        }
                    } else {
                        hostname = null;
                    }

                    if (jid.getLocal() == null) {
                        if (mUsernameMode) {
                            binding.accountJidLayout.setError(getString(R.string.invalid_username));
                        } else {
                            binding.accountJidLayout.setError(getString(R.string.invalid_jid));
                        }
                        removeErrorsOnAllBut(binding.accountJidLayout);
                        binding.accountJid.requestFocus();
                        return;
                    }
                    if (mAccount != null) {
                        mAccount.setJid(jid);
                        mAccount.setPort(numericPort);
                        mAccount.setHostname(hostname);
                        binding.accountJidLayout.setError(null);
                        mAccount.setPassword(password);
                        if (!xmppConnectionService.updateAccount(mAccount)) {
                            Toast.makeText(
                                            EditAccountActivity.this,
                                            R.string.unable_to_update_account,
                                            Toast.LENGTH_SHORT)
                                    .show();
                            return;
                        }
                    }
                    binding.hostnameLayout.setError(null);
                    binding.portLayout.setError(null);
                    if (mAccount.isOnion()) {
                        Toast.makeText(
                                        EditAccountActivity.this,
                                        R.string.audio_video_disabled_proxy,
                                        Toast.LENGTH_LONG)
                                .show();
                    }
                    if (mAccount.isEnabled()) {
                        finish();
                    } else {
                        updateSaveButton();
                        updateAccountInformation(true);
                    }
                }
            };
    private final TextWatcher mTextWatcher =
            new TextWatcher() {

                @Override
                public void onTextChanged(
                        final CharSequence s, final int start, final int before, final int count) {
                    updatePortLayout();
                    updateSaveButton();
                }

                @Override
                public void beforeTextChanged(
                        final CharSequence s, final int start, final int count, final int after) {}

                @Override
                public void afterTextChanged(final Editable s) {}
            };
    private final View.OnFocusChangeListener mEditTextFocusListener =
            new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View view, boolean b) {
                    EditText et = (EditText) view;
                    if (b) {
                        int resId =
                                mUsernameMode
                                        ? R.string.username
                                        : R.string.account_settings_example_jabber_id;
                        if (view.getId() == R.id.hostname) {
                            resId = R.string.hostname_example;
                        }
                        final int res = resId;
                        new Handler().postDelayed(() -> et.setHint(res), 200);
                    } else {
                        et.setHint(null);
                    }
                }
            };

    private void launchPendingAuthorization() {
        final var pendingAuthorization =
                mAccount == null ? null : mAccount.getXmppConnection().getPendingAuthorization();
        if (pendingAuthorization == null) {
            Toast.makeText(
                            this,
                            R.string.could_not_redirect_to_identity_provider,
                            Toast.LENGTH_LONG)
                    .show();
            return;
        }
        this.launchPendingAuthorization(pendingAuthorization);
    }

    private void launchPendingAuthorization(
            final OAuthManager.PendingAuthorization pendingAuthorization) {
        final var customTabsIntent = new CustomTabsIntent.Builder().setShowTitle(true).build();

        customTabsIntent.launchUrl(
                EditAccountActivity.this,
                Uri.parse(pendingAuthorization.authorizationUrl().toString()));
    }

    public void refreshUiReal() {
        invalidateOptionsMenu();
        if (mAccount != null) {
            updateAccountInformation(false);
        }
        updateSaveButton();
    }

    @Override
    public void onAccountUpdate() {
        refreshUi();
        final var a = this.mAccount;
        if (a == null || a.getStatus() != Account.State.PENDING_OAUTH_AUTHORIZATION) {
            return;
        }
        final var pa = a.getXmppConnection().getPendingAuthorization();
        if (pa == null) {
            return;
        }
        if (this.processedPendingAuthorizations.add(pa)) {
            launchPendingAuthorization(pa);
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length == 0) {
            return;
        }
        if (requestCode == REQUEST_LOCAL_NETWORK) {
            if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (xmppConnectionService != null && mAccount != null) {
                    xmppConnectionService.reconnectAccount(mAccount);
                }
            } else {
                com.siproxygo.ui.util.LanPermissionDialog.show(this);
            }
        }
    }

    protected void processOAuthRedirect(final MiniUri.Application uri) {
        final var account = this.mAccount;
        if (account == null) {
            return;
        }
        account.getXmppConnection().processOauthRedirect(uri);
    }

    @Override
    protected void processFingerprintVerification(final MiniUri.Xmpp uri) {
        processFingerprintVerification(uri, true);
    }

    protected void processFingerprintVerification(
            final MiniUri.Xmpp uri, boolean showWarningToast) {
        if (mAccount != null
                && mAccount.getJid().asBareJid().equals(uri.asJid())
                && uri.hasOmemoFingerprints()) {
            xmppConnectionService.verifyFingerprints(
                    mAccount,
                    mAccount.getJid(),
                    uri.getOmemoFingerprints(),
                    outcome ->
                            runOnUiThread(
                                    () -> {
                                        if (toastVerify(outcome)) {
                                            updateAccountInformation(false);
                                        }
                                    }));
        } else if (showWarningToast) {
            Toast.makeText(this, R.string.invalid_barcode, Toast.LENGTH_SHORT).show();
        }
    }

    private void updatePortLayout() {
        final String hostname = this.binding.hostname.getText().toString();
        if (TextUtils.isEmpty(hostname)) {
            this.binding.portLayout.setEnabled(false);
            this.binding.portLayout.setError(null);
        } else {
            this.binding.portLayout.setEnabled(true);
        }
    }

    protected void updateSaveButton() {
        boolean accountInfoEdited = accountInfoEdited();
        final AccountStatus accountStatus =
                mAccount == null ? null : AccountStatus.of(this, mAccount);

        if (accountInfoEdited) {
            this.binding.saveButton.setText(R.string.save);
            this.binding.saveButton.setEnabled(true);
        } else if (mAccount != null
                && (mAccount.getStatus() == Account.State.CONNECTING
                        || mAccount.getStatus() == Account.State.REGISTRATION_SUCCESSFUL)) {
            this.binding.saveButton.setEnabled(false);
            this.binding.saveButton.setText(R.string.account_status_connecting);
        } else if (accountStatus != null
                && accountStatus.action == AccountStatus.Action.ENABLE) {
            this.binding.saveButton.setEnabled(true);
            this.binding.saveButton.setText(accountStatus.textResId);
        } else if (accountStatus != null
                && accountStatus.action == AccountStatus.Action.GRANT_PERMISSION) {
            this.binding.saveButton.setEnabled(true);
            this.binding.saveButton.setText(accountStatus.textResId);
        } else if (accountStatus != null
                && accountStatus.action == AccountStatus.Action.INSTALL_ORBOT) {
            this.binding.saveButton.setEnabled(true);
            this.binding.saveButton.setText(accountStatus.textResId);
        } else if (accountStatus != null
                && accountStatus.action == AccountStatus.Action.START_ORBOT) {
            this.binding.saveButton.setEnabled(true);
            this.binding.saveButton.setText(accountStatus.textResId);
        } else if (!accountInfoEdited
                && accountStatus != null
                && accountStatus.textResId == R.string.next) {
            this.binding.saveButton.setText(R.string.next);
        } else {
            this.binding.saveButton.setEnabled(true);
            if (mAccount != null && mAccount.isOnlineAndConnected()) {
                this.binding.saveButton.setText(R.string.save);
                if (!accountInfoEdited) {
                    this.binding.saveButton.setEnabled(false);
                }
            } else if (accountStatus != null
                    && accountStatus.action == AccountStatus.Action.ACCEPT) {
                this.binding.saveButton.setText(accountStatus.textResId);
            } else {
                this.binding.saveButton.setText(R.string.connect);
            }
        }
    }

    protected boolean accountInfoEdited() {
        if (this.mAccount == null) {
            return false;
        }
        return jidEdited()
                || !this.mAccount
                        .getPassword()
                        .equals(this.binding.accountPassword.getText().toString())
                || !this.mAccount.getHostname().equals(this.binding.hostname.getText().toString())
                || !String.valueOf(this.mAccount.getPort())
                        .equals(this.binding.port.getText().toString());
    }

    protected boolean jidEdited() {
        final String unmodified;
        if (mUsernameMode) {
            unmodified = this.mAccount.getJid().getLocal();
        } else {
            unmodified = this.mAccount.getJid().asBareJid().toString();
        }
        return !unmodified.equals(this.binding.accountJid.getText().toString());
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            this.mSavedInstanceAccount = savedInstanceState.getString("account");
        }
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_edit_account);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        setSupportActionBar(binding.toolbar);
        binding.accountJid.addTextChangedListener(this.mTextWatcher);
        binding.accountJid.setOnFocusChangeListener(this.mEditTextFocusListener);
        this.binding.accountPassword.addTextChangedListener(this.mTextWatcher);

        this.binding.avater.setOnClickListener(this.mAvatarClickListener);
        this.binding.hostname.addTextChangedListener(mTextWatcher);
        this.binding.hostname.setOnFocusChangeListener(mEditTextFocusListener);
        this.binding.port.setText(String.valueOf(Resolver.XMPP_PORT_STARTTLS));
        this.binding.port.addTextChangedListener(mTextWatcher);
        this.binding.saveButton.setOnClickListener(this.mSaveButtonClickListener);
        this.binding.cancelButton.setOnClickListener(this.mCancelButtonClickListener);
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        super.onCreateOptionsMenu(menu);
        getMenuInflater().inflate(R.menu.editaccount, menu);
        final MenuItem deleteAccount = menu.findItem(R.id.action_delete_account);
        final MenuItem renewCertificate = menu.findItem(R.id.action_renew_certificate);
        renewCertificate.setVisible(mAccount != null && mAccount.getPrivateKeyAlias() != null);

        if (mAccount == null || !mAccount.isOnlineAndConnected()) {
            deleteAccount.setVisible(false);
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public void onStart() {
        super.onStart();
        final Intent intent = getIntent();
        if (intent != null) {
            try {
                this.jidToEdit = Jid.of(intent.getStringExtra("jid"));
            } catch (final IllegalArgumentException | NullPointerException ignored) {
                this.jidToEdit = null;
            }
            final var miniUri = MiniUri.getInternalOrNull(intent.getData());
            final boolean scanned = intent.getBooleanExtra("scanned", false);
            if (jidToEdit != null
                    && miniUri instanceof MiniUri.Xmpp xmppUri
                    && xmppUri.hasOmemoFingerprints()) {
                if (scanned) {
                    if (xmppConnectionServiceBound) {
                        processFingerprintVerification(xmppUri, false);
                    } else {
                        this.pendingUri = xmppUri;
                    }
                } else {
                    displayVerificationWarningDialog(xmppUri);
                }
            } else if (jidToEdit != null && miniUri instanceof MiniUri.Application application) {
                if (xmppConnectionServiceBound) {
                    processOAuthRedirect(application);
                } else {
                    this.pendingOauth.push(application);
                }
            }
            boolean openedFromNotification =
                    intent.getBooleanExtra(EXTRA_OPENED_FROM_NOTIFICATION, false);
            Log.d(Config.LOGTAG, "extras " + intent.getExtras());
            setTitle(getString(R.string.account_details));
            configureActionBar(getSupportActionBar(), !openedFromNotification);
        }
        SharedPreferences preferences = getPreferences();
        this.mShowOptions =
                preferences.getBoolean(
                        "show_connection_options",
                        getResources().getBoolean(R.bool.show_connection_options));
        this.binding.namePort.setVisibility(mShowOptions ? View.VISIBLE : View.GONE);
    }

    private void displayVerificationWarningDialog(final MiniUri.Xmpp xmppUri) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(R.string.verify_omemo_keys);
        View view = getLayoutInflater().inflate(R.layout.dialog_verify_fingerprints, null);
        final CheckBox isTrustedSource = view.findViewById(R.id.trusted_source);
        TextView warning = view.findViewById(R.id.warning);
        warning.setText(R.string.verifying_omemo_keys_trusted_source_account);
        builder.setView(view);
        builder.setPositiveButton(
                R.string.continue_btn,
                (dialog, which) -> {
                    if (isTrustedSource.isChecked()) {
                        processFingerprintVerification(xmppUri, false);
                    } else {
                        finish();
                    }
                });
        builder.setNegativeButton(R.string.cancel, (dialog, which) -> finish());
        final var dialog = builder.create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnCancelListener(d -> finish());
        dialog.show();
    }

    @Override
    public void onNewIntent(@NonNull final Intent intent) {
        super.onNewIntent(intent);
        final var miniUri = MiniUri.getInternalOrNull(intent.getData());
        if (miniUri instanceof MiniUri.Application application) {
            if (xmppConnectionServiceBound) {
                processOAuthRedirect(application);
            } else {
                this.pendingOauth.push(application);
            }
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull final Bundle savedInstanceState) {
        if (mAccount != null) {
            savedInstanceState.putString("account", mAccount.getJid().asBareJid().toString());
        }
        super.onSaveInstanceState(savedInstanceState);
    }

    protected void onBackendConnected() {
        boolean init = true;
        if (mSavedInstanceAccount != null) {
            try {
                this.mAccount =
                        xmppConnectionService.findAccountByJid(Jid.of(mSavedInstanceAccount));
                init = false;
            } catch (IllegalArgumentException e) {
                this.mAccount = null;
            }

        } else if (this.jidToEdit != null) {
            this.mAccount = xmppConnectionService.findAccountByJid(jidToEdit);
        }

        if (mAccount != null) {
            mAccount.getAxolotlService().fetchDeviceIds(mAccount.getJid());
            if (mPendingFingerprintVerificationUri != null) {
                processFingerprintVerification(mPendingFingerprintVerificationUri, false);
                mPendingFingerprintVerificationUri = null;
            }
            updateAccountInformation(init);
            final var connection = mAccount.getXmppConnection();
            final var pendingOauth = this.pendingOauth.pop();
            if (connection != null && pendingOauth != null) {
                connection.processOauthRedirect(pendingOauth);
            }
        }

        if (Config.MAGIC_CREATE_DOMAIN == null
                && this.xmppConnectionService.getAccounts().size() == 0) {
            this.binding.cancelButton.setEnabled(false);
        }
        if (mUsernameMode) {
            this.binding.accountJidLayout.setHint(getString(R.string.username_hint));
        } else {
            this.mKnownHostsAdapter =
                    new KnownHostsAdapter(
                            this,
                            R.layout.item_autocomplete,
                            xmppConnectionService.getKnownHosts());
            this.binding.accountJid.setAdapter(mKnownHostsAdapter);
        }

        if (pendingUri != null) {
            processFingerprintVerification(pendingUri, false);
            pendingUri = null;
        }
        updatePortLayout();
        updateSaveButton();
        invalidateOptionsMenu();
    }

    private String getUserModeDomain() {
        if (mAccount != null && mAccount.getJid().getDomain() != null) {
            return mAccount.getServer();
        } else {
            return null;
        }
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final int itemId = item.getItemId();
        if (itemId == android.R.id.home) {
            finish();
            return true;
        } else if (itemId == R.id.action_delete_account) {
            deleteAccount();
            return true;
        } else if (itemId == R.id.action_renew_certificate) {
            renewCertificate();
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    private void deleteAccount() {
        this.deleteAccount(mAccount, () -> finish());
    }

    private boolean inNeedOfSaslAccept() {
        return mAccount != null
                && mAccount.getLastErrorStatus() == Account.State.DOWNGRADE_ATTACK
                && mAccount.getPinnedMechanismPriority() >= 0
                && !accountInfoEdited();
    }

    private void renewCertificate() {
        KeyChain.choosePrivateKeyAlias(this, this, null, null, null, -1, null);
    }

    @Override
    public void alias(String alias) {
        if (alias != null) {
            xmppConnectionService.updateKeyInAccount(mAccount, alias);
        }
    }

    private void updateAccountInformation(boolean init) {
        if (init) {
            this.binding.accountJid.getEditableText().clear();
            if (mUsernameMode) {
                this.binding.accountJid.getEditableText().append(this.mAccount.getJid().getLocal());
            } else {
                this.binding
                        .accountJid
                        .getEditableText()
                        .append(this.mAccount.getJid().asBareJid().toString());
            }
            this.binding.accountPassword.getEditableText().clear();
            this.binding.accountPassword.getEditableText().append(this.mAccount.getPassword());
            this.binding.hostname.setText("");
            this.binding.hostname.getEditableText().append(this.mAccount.getHostname());
            this.binding.port.setText("");
            this.binding.port.getEditableText().append(String.valueOf(this.mAccount.getPort()));
            this.binding.namePort.setVisibility(mShowOptions ? View.VISIBLE : View.GONE);
        }

        final boolean editable =
                !mAccount.isOptionSet(Account.OPTION_LOGGED_IN_SUCCESSFULLY)
                        && !mAccount.isOptionSet(Account.OPTION_FIXED_USERNAME);
        this.binding.accountJid.setEnabled(editable);
        this.binding.accountJid.setFocusable(editable);
        this.binding.accountJid.setFocusableInTouchMode(editable);
        this.binding.accountJid.setCursorVisible(editable);

        final boolean togglePassword =
                !mAccount.isOptionSet(Account.OPTION_LOGGED_IN_SUCCESSFULLY);
        final boolean neverLoggedIn =
                !mAccount.isOptionSet(Account.OPTION_LOGGED_IN_SUCCESSFULLY);
        final boolean editPassword = mAccount.unauthorized() || neverLoggedIn;

        this.binding.accountPasswordLayout.setPasswordVisibilityToggleEnabled(togglePassword);

        this.binding.accountPassword.setFocusable(editPassword);
        this.binding.accountPassword.setFocusableInTouchMode(editPassword);
        this.binding.accountPassword.setCursorVisible(editPassword);
        this.binding.accountPassword.setEnabled(editPassword);

        this.binding.avater.setVisibility(View.VISIBLE);
        AvatarWorkerTask.loadAvatar(
                mAccount, binding.avater, R.dimen.avatar_on_details_screen_size);
        if (this.mAccount.isOnlineAndConnected()) {
            this.binding.serviceOutage.setVisibility(View.GONE);
        } else {
            final TextInputLayout errorLayout;
            final var status = this.mAccount.getStatus();
            if (status.isError()
                    || Arrays.asList(
                                    Account.State.NO_INTERNET,
                                    Account.State.AIRPLANE_MODE,
                                    Account.State.MISSING_INTERNET_PERMISSION,
                                    Account.State.MISSING_LOCAL_NETWORK_PERMISSION)
                            .contains(status)) {
                if (status == Account.State.UNAUTHORIZED
                        || status == Account.State.DOWNGRADE_ATTACK) {
                    errorLayout = this.binding.accountPasswordLayout;
                } else if (mShowOptions
                        && status == Account.State.SERVER_NOT_FOUND
                        && this.binding.hostname.getText().length() > 0) {
                    errorLayout = this.binding.hostnameLayout;
                } else {
                    errorLayout = this.binding.accountJidLayout;
                }
                errorLayout.setError(getString(this.mAccount.getStatus().getReadableId()));
                if (init || !accountInfoEdited()) {
                    errorLayout.requestFocus();
                }
            } else {
                errorLayout = null;
            }
            removeErrorsOnAllBut(errorLayout);
            final var sos = mAccount.getServiceOutageStatus();
            if (mAccount.isServiceOutage() && sos != null) {
                this.binding.serviceOutage.setVisibility(View.VISIBLE);
                if (sos.isPlanned()) {
                    this.binding.sosTitle.setText(R.string.account_status_service_outage_scheduled);
                } else {
                    this.binding.sosTitle.setText(R.string.account_status_service_outage_known);
                }
                final var sosMessage = sos.getMessage();
                if (Strings.isNullOrEmpty(sosMessage)) {
                    this.binding.sosMessage.setVisibility(View.GONE);
                } else {
                    final var sosMessageSpannable = new SpannableString(sosMessage);
                    Linkify.addLinks(sosMessageSpannable);
                    FixedURLSpan.fix(sosMessageSpannable);
                    this.binding.sosMessage.setText(sosMessageSpannable);
                    this.binding.sosMessage.setVisibility(View.VISIBLE);
                    this.binding.sosMessage.setMovementMethod(LinkMovementMethod.getInstance());
                }
                final var expectedEnd = sos.getExpectedEnd();
                if (expectedEnd <= 0) {
                    this.binding.sosScheduledEnd.setVisibility(View.GONE);
                } else {
                    this.binding.sosScheduledEnd.setVisibility(View.VISIBLE);
                    this.binding.sosScheduledEnd.setText(
                            getString(
                                    R.string.sos_scheduled_return,
                                    DateUtils.formatDateTime(
                                            this,
                                            expectedEnd,
                                            DateUtils.FORMAT_SHOW_TIME
                                                    | DateUtils.FORMAT_NUMERIC_DATE
                                                    | DateUtils.FORMAT_SHOW_YEAR
                                                    | DateUtils.FORMAT_SHOW_DATE)));
                }
            } else {
                this.binding.serviceOutage.setVisibility(View.GONE);
            }
        }
    }

    private void removeErrorsOnAllBut(TextInputLayout exception) {
        if (this.binding.accountJidLayout != exception) {
            this.binding.accountJidLayout.setErrorEnabled(false);
            this.binding.accountJidLayout.setError(null);
        }
        if (this.binding.accountPasswordLayout != exception) {
            this.binding.accountPasswordLayout.setErrorEnabled(false);
            this.binding.accountPasswordLayout.setError(null);
        }
        if (this.binding.hostnameLayout != exception) {
            this.binding.hostnameLayout.setErrorEnabled(false);
            this.binding.hostnameLayout.setError(null);
        }
        if (this.binding.portLayout != exception) {
            this.binding.portLayout.setErrorEnabled(false);
            this.binding.portLayout.setError(null);
        }
    }

    @Override
    public void onKeyStatusUpdated(AxolotlService.FetchStatus report) {
        refreshUi();
    }

    public void onShowErrorToast(final int resId) {
        runOnUiThread(
                () -> Toast.makeText(EditAccountActivity.this, resId, Toast.LENGTH_SHORT).show());
    }

    @Override
    public void OnUpdateBlocklist(Status status) {
        refreshUi();
    }
}
