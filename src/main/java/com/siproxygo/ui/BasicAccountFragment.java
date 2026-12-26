package com.siproxygo.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;
import com.google.common.base.Strings;
import com.siproxygo.R;
import com.siproxygo.databinding.FragmentAccountBasicBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.ui.util.ChangePasswordDialog;
import com.siproxygo.ui.util.ChangePresenceDialog;
import com.siproxygo.ui.util.LanPermissionDialog;
import com.siproxygo.ui.util.SessionAgeFormatter;
import com.siproxygo.utils.CryptoHelper;
import com.siproxygo.utils.TorServiceUtils;
import java.util.List;
import java.util.Set;

public class BasicAccountFragment extends Fragment implements AccountTab {

    private static final int REQUEST_ORBOT = 0x1234;
    private static final int REQUEST_LOCAL_NETWORK = 0x1235;

    private FragmentAccountBasicBinding binding;
    private final AccountHighlightAnimator highlightAnimator = new AccountHighlightAnimator();

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding = DataBindingUtil.inflate(inflater, R.layout.fragment_account_basic, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        binding.changePasswordButton.setOnClickListener(
                v -> {
                    final Account account = getAccount();
                    final XmppConnectionService service = getXmppConnectionService();
                    if (account == null || service == null) {
                        return;
                    }
                    ChangePasswordDialog.show(requireActivity(), service, account);
                });
        binding.statusButton.setOnClickListener(
                v -> {
                    final Account account = getAccount();
                    final XmppConnectionService service = getXmppConnectionService();
                    if (account == null || service == null) {
                        return;
                    }
                    ChangePresenceDialog.show(
                            requireActivity(),
                            service,
                            account,
                            template -> service.changeStatus(account, template, null));
                });
        binding.avatar.setOnClickListener(
                v -> {
                    final Account account = getAccount();
                    if (account == null) {
                        return;
                    }
                    final Intent intent =
                            new Intent(
                                    requireActivity().getApplicationContext(),
                                    PublishProfilePictureActivity.class);
                    intent.putExtra(
                            XmppActivity.EXTRA_ACCOUNT, account.getJid().asBareJid().toString());
                    startActivity(intent);
                });
        binding.jidLayout.setEndIconOnClickListener(
                v -> {
                    final Account account = getAccount();
                    if (account != null && getActivity() instanceof AccountActivity accountActivity) {
                        accountActivity.showAddressQrDialog(account);
                    }
                });
        binding.jid.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        setDraft(AccountDraft.Key.JID, s.toString());
                    }
                });
        binding.password.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        setDraft(AccountDraft.Key.PASSWORD, s.toString());
                    }
                });
        binding.nickname.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        setDraft(AccountDraft.Key.NICKNAME, s.toString());
                    }
                });
        binding.enabledSwitch.setOnCheckedChangeListener(
                (button, checked) -> setDraft(AccountDraft.Key.ENABLED, checked));
        refresh(getAccount());
        if (getActivity() instanceof AccountActivity accountActivity) {
            final String key = accountActivity.takePendingHighlight(AccountActivity.BASIC_TAB);
            if (key != null) {
                view.post(() -> highlight(key));
            }
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh(getAccount());
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        highlightAnimator.cancel();
        binding = null;
    }

    @Override
    public void highlight(final String key) {
        if (binding == null) {
            return;
        }
        final View row =
                switch (key) {
                    case "status" -> binding.statusButton;
                    case "jid" -> binding.jidLayout;
                    case "password" -> binding.passwordLayout;
                    case "nickname" -> binding.nicknameLayout;
                    case "enabled" -> binding.enabledRow;
                    case "avatar" -> binding.avatar;
                    case "change_password" -> binding.changePasswordButton;
                    default -> null;
                };
        highlightAnimator.flash(row);
    }

    static Set<String> highlightKeys() {
        return Set.of(
                "status", "jid", "password", "nickname", "enabled", "avatar", "change_password");
    }

    private Account getAccount() {
        final var activity = getActivity();
        return activity instanceof AccountActivity accountActivity ? accountActivity.getAccount() : null;
    }

    private XmppConnectionService getXmppConnectionService() {
        final var activity = getActivity();
        return activity instanceof XmppActivity xmppActivity ? xmppActivity.xmppConnectionService : null;
    }

    private AccountDraft getDraft() {
        final var activity = getActivity();
        return activity instanceof AccountActivity accountActivity ? accountActivity.getDraft() : null;
    }

    private void setDraft(final AccountDraft.Key key, final Object value) {
        final AccountDraft draft = getDraft();
        if (draft != null && getActivity() instanceof AccountActivity accountActivity) {
            draft.set(key, value);
            accountActivity.onDraftChanged();
        }
    }

    void refresh(final Account account) {
        final AccountDraft draft = getDraft();
        if (binding == null || account == null || draft == null) {
            return;
        }
        if (account.isOptionSet(Account.OPTION_LOGGED_IN_SUCCESSFULLY)
                && binding.jid.getKeyListener() != null) {
            binding.jidLayout.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_NONE);
            binding.jid.setKeyListener(null);
        }
        final String jidText = draft.text(AccountDraft.Key.JID);
        if (!jidText.contentEquals(binding.jid.getText())) {
            binding.jid.setText(jidText);
        }
        binding.jidLayout.setError(
                switch (draft.error()) {
                    case JID -> getString(R.string.invalid_jid);
                    case JID_TAKEN -> getString(R.string.account_already_exists);
                    default -> null;
                });
        final String password = draft.text(AccountDraft.Key.PASSWORD);
        if (!password.contentEquals(binding.password.getText())) {
            binding.password.setText(password);
        }
        final boolean passwordStored = !Strings.isNullOrEmpty(account.getPassword());
        binding.passwordLayout.setPlaceholderText(
                passwordStored ? getString(R.string.password_set_hint) : null);
        binding.enabledSwitch.setChecked(draft.flag(AccountDraft.Key.ENABLED));
        final boolean saved = account.getXmppConnection() != null;
        for (final View row :
                List.of(
                        binding.statusText,
                        binding.statusAction,
                        binding.avatar,
                        binding.statusButton,
                        binding.changePasswordButton)) {
            row.setVisibility(saved ? View.VISIBLE : View.GONE);
        }
        binding.jidLayout.setEndIconVisible(saved);
        if (!saved) {
            return;
        }
        binding.nicknameLayout.setPlaceholderText(account.getJid().getLocal());
        final String nickname = draft.text(AccountDraft.Key.NICKNAME);
        if (!nickname.contentEquals(binding.nickname.getText())) {
            binding.nickname.setText(nickname);
        }
        binding.statusButton.setText(
                presenceButtonLabel(account.getPresenceStatusMessage()));
        AvatarWorkerTask.loadAvatar(account, binding.avatar, R.dimen.avatar_on_details_screen_size);

        final var activity = getActivity();
        final AccountStatus status =
                activity == null ? null : AccountStatus.of(activity, account);
        if (account.isOnlineAndConnected()) {
            binding.statusText.setText(connectedStatusText(account));
            final int colorRes = AccountStatus.presenceColorRes(account.getPresenceStatus());
            binding.statusText.setTextColor(
                    colorRes != 0
                            ? ContextCompat.getColor(requireContext(), colorRes)
                            : defaultStatusTextColor());
        } else {
            binding.statusText.setText(account.getStatus().getReadableId());
            binding.statusText.setTextColor(defaultStatusTextColor());
        }
        if (status != null) {
            if (status.action == AccountStatus.Action.NONE) {
                binding.statusAction.setVisibility(View.GONE);
            } else {
                binding.statusAction.setVisibility(View.VISIBLE);
                binding.statusAction.setText(status.textResId);
                binding.statusAction.setOnClickListener(v -> runStatusAction(status.action, account));
            }
        }
    }


    private String presenceButtonLabel(final String statusMessage) {
        final String label = getString(R.string.my_status);
        if (Strings.isNullOrEmpty(statusMessage)) {
            return label;
        }
        return getString(R.string.status_with_message, label, statusMessage);
    }

    private CharSequence connectedStatusText(final Account account) {
        final var connection = account.getXmppConnection();
        if (connection == null || !connection.hasSessionEstablished()) {
            return getString(R.string.account_status_connected);
        }
        final long ageMs = System.currentTimeMillis() - connection.getLastSessionEstablished();
        return getString(
                R.string.account_status_connected_since, SessionAgeFormatter.format(ageMs));
    }

    private int defaultStatusTextColor() {
        return MaterialColors.getColor(
                binding.statusText, com.google.android.material.R.attr.colorOnSurface);
    }

    private void runStatusAction(final AccountStatus.Action action, final Account account) {
        final var activity = getActivity();
        final XmppConnectionService service = getXmppConnectionService();
        if (activity == null || service == null) {
            return;
        }
        switch (action) {
            case ENABLE, CONNECT -> setAccountEnabled(service, account, true);
            case ACCEPT -> {
                account.resetPinnedMechanism();
                service.updateAccount(account);
            }
            case GRANT_PERMISSION -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                    requestPermissions(
                            new String[] {Manifest.permission.ACCESS_LOCAL_NETWORK},
                            REQUEST_LOCAL_NETWORK);
                }
            }
            case INSTALL_ORBOT -> {
                if (TorServiceUtils.isOrbotInstalled(activity)) {
                    TorServiceUtils.startOrbot(activity, REQUEST_ORBOT);
                } else {
                    TorServiceUtils.downloadOrbot(activity, REQUEST_ORBOT);
                }
            }
            case START_ORBOT -> TorServiceUtils.startOrbot(activity, REQUEST_ORBOT);
            case TRUST_CERT -> showTrustCertDialog(activity, service, account);
            case NONE -> {}
        }
    }

    private static void showTrustCertDialog(
            final Activity activity, final XmppConnectionService service, final Account account) {
        final String spki = account.getOfferedSpki();
        if (spki == null || spki.isEmpty()) {
            return;
        }
        final TextView key = new TextView(activity);
        final int pad = (int) (16 * activity.getResources().getDisplayMetrics().density);
        key.setPadding(pad, pad, pad, pad);
        key.setTypeface(Typeface.MONOSPACE);
        final String shortForm = CryptoHelper.shortFingerprint(spki);
        final String fullForm = CryptoHelper.prettifyFingerprint(spki);
        key.setText(shortForm);
        key.setOnClickListener(
                v -> key.setText(shortForm.contentEquals(key.getText()) ? fullForm : shortForm));
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.trust_this_certificate)
                .setMessage(R.string.trust_this_certificate_message)
                .setView(key)
                .setPositiveButton(
                        R.string.trust_this_certificate,
                        (dialog, which) -> trustCert(service, account, spki))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static void trustCert(
            final XmppConnectionService service, final Account account, final String spki) {
        if (!spki.equals(account.getOfferedSpki())) {
            return;
        }
        account.setTlsPin(spki);
        account.setOfferedSpki(null);
        service.updateAccount(account);
    }

    @Override
    public void onRequestPermissionsResult(
            final int requestCode, @NonNull final String[] permissions, @NonNull final int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_LOCAL_NETWORK || grantResults.length == 0) {
            return;
        }
        final Account account = getAccount();
        final XmppConnectionService service = getXmppConnectionService();
        if (account == null || service == null) {
            return;
        }
        if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            service.reconnectAccount(account);
        } else {
            final var activity = getActivity();
            if (activity != null) {
                LanPermissionDialog.show(activity);
            }
        }
    }

    private static void setAccountEnabled(
            final XmppConnectionService service, final Account account, final boolean enabled) {
        AccountDraft.setEnabled(account, enabled);
        service.updateAccount(account);
    }
}
