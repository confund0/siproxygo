package com.siproxygo.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import android.widget.TextView;
import com.siproxygo.R;
import com.siproxygo.crypto.axolotl.FingerprintStatus;
import com.siproxygo.crypto.axolotl.XmppAxolotlSession;
import com.siproxygo.databinding.FragmentAccountSecurityBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.CryptoHelper;
import java.util.Set;

public class SecurityAccountFragment extends Fragment implements AccountTab {

    private FragmentAccountSecurityBinding binding;
    private final AccountHighlightAnimator highlightAnimator = new AccountHighlightAnimator();

    private boolean showFullFingerprint = false;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_account_security, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        refresh(getAccount());
        if (getActivity() instanceof AccountActivity accountActivity) {
            final String key = accountActivity.takePendingHighlight(AccountActivity.SECURITY_TAB);
            if (key != null) {
                view.post(() -> highlight(key));
            }
        }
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
                    case "btbv" -> binding.btbvRow;
                    case "show_qr_code" -> binding.axolotlFingerprintBox;
                    case "scan_qr_code" -> binding.scanButton;
                    case "clear_devices" -> binding.clearDevices;
                    case "pinned_cert" -> binding.pinnedCertRow;
                    default -> null;
                };
        highlightAnimator.flash(row);
    }

    static Set<String> highlightKeys() {
        return Set.of(
                "btbv", "show_qr_code", "scan_qr_code", "clear_devices", "pinned_cert");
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
        binding.btbvSwitch.setOnCheckedChangeListener(null);
        binding.btbvSwitch.setChecked(draft.flag(AccountDraft.Key.BTBV));
        binding.btbvSwitch.setOnCheckedChangeListener(
                (button, checked) -> setDraft(AccountDraft.Key.BTBV, checked));
        refreshPinnedCert(account);
        if (account.getXmppConnection() == null) {
            binding.axolotlFingerprintBox.setVisibility(View.GONE);
            binding.otherDeviceKeysCard.setVisibility(View.GONE);
            return;
        }
        refreshFingerprint(account);
        refreshOwnDevices(account);
    }

    private void refreshPinnedCert(final Account account) {
        final String pin = account.getTlsPin();
        if (pin == null || pin.isEmpty()) {
            binding.pinnedCertRow.setVisibility(View.GONE);
            return;
        }
        binding.pinnedCertRow.setVisibility(View.VISIBLE);
        binding.pinnedCertText.setText(
                getString(R.string.pinned_server_key, CryptoHelper.shortFingerprint(pin)));
        binding.pinnedCertRemove.setOnClickListener(
                v -> {
                    final XmppConnectionService service = getXmppConnectionService();
                    if (service != null) {
                        removePinnedCert(service, account);
                    }
                });
    }

    public static void removePinnedCert(
            final XmppConnectionService service, final Account account) {
        account.setTlsPin(null);
        service.updateAccount(account);
    }

    private void refreshFingerprint(final Account account) {
        final String fingerprint = account.getAxolotlService().getOwnFingerprint();
        if (fingerprint == null) {
            binding.axolotlFingerprintBox.setVisibility(View.GONE);
            return;
        }
        binding.axolotlFingerprintBox.setVisibility(View.VISIBLE);
        final String body = fingerprint.substring(2);
        binding.axolotlFingerprint.setText(
                showFullFingerprint
                        ? CryptoHelper.prettifyFingerprint(body)
                        : CryptoHelper.shortFingerprint(body));
        binding.axolotlFingerprint.setOnClickListener(
                v -> {
                    showFullFingerprint = !showFullFingerprint;
                    refreshFingerprint(account);
                });
        binding.axolotlFingerprint.setOnLongClickListener(
                v -> {
                    if (getActivity() instanceof AccountActivity accountActivity) {
                        accountActivity.copyOmemoFingerprint(fingerprint);
                    }
                    return true;
                });
        binding.showQrCodeButton.setOnClickListener(
                v -> {
                    if (getActivity() instanceof AccountActivity accountActivity) {
                        accountActivity.showQrCode(account);
                    }
                });
    }

    private static void shortenKey(final View row, final String body) {
        final TextView key = row.findViewById(R.id.key);
        final String shortForm = CryptoHelper.shortFingerprint(body);
        final String fullForm = CryptoHelper.prettifyFingerprint(body);
        key.setText(shortForm);
        key.setOnClickListener(
                v -> key.setText(shortForm.contentEquals(key.getText()) ? fullForm : shortForm));
    }

    private void refreshOwnDevices(final Account account) {
        final var activity = getActivity();
        if (!(activity instanceof AccountActivity accountActivity)) {
            return;
        }
        final String messageFingerprint = accountActivity.messageFingerprint();
        boolean hasKeys = false;
        boolean showUnverifiedWarning = false;
        binding.otherDeviceKeys.removeAllViews();
        for (final XmppAxolotlSession session : account.getAxolotlService().findOwnSessions()) {
            final FingerprintStatus trust = session.getTrust();
            if (!trust.isCompromised()) {
                final boolean highlight = session.getFingerprint().equals(messageFingerprint);
                accountActivity.addFingerprintRow(binding.otherDeviceKeys, session, highlight);
                shortenKey(
                        binding.otherDeviceKeys.getChildAt(
                                binding.otherDeviceKeys.getChildCount() - 1),
                        session.getFingerprint().substring(2));
                hasKeys = true;
            }
            if (trust.isUnverified()) {
                showUnverifiedWarning = true;
            }
        }
        if (hasKeys) {
            binding.otherDeviceKeysCard.setVisibility(View.VISIBLE);
            binding.unverifiedWarning.setVisibility(
                    showUnverifiedWarning ? View.VISIBLE : View.GONE);
        } else {
            binding.otherDeviceKeysCard.setVisibility(View.GONE);
        }
        binding.scanButton.setOnClickListener(v -> accountActivity.requestPermissionAndScanQrCode());
        binding.clearDevices.setOnClickListener(v -> accountActivity.showWipePepDialog(account));
    }
}
