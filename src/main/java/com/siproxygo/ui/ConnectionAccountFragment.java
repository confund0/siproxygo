package com.siproxygo.ui;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.siproxygo.R;
import com.siproxygo.databinding.FragmentAccountConnectionBinding;
import com.siproxygo.entities.Account;
import java.util.Set;

public class ConnectionAccountFragment extends Fragment implements AccountTab {

    private static final int FEATURES_TAB = 3;

    private FragmentAccountConnectionBinding binding;
    private ProxyFields proxyFields;
    private final AccountHighlightAnimator highlightAnimator = new AccountHighlightAnimator();

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_account_connection, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        watch(binding.hostname, AccountDraft.Key.HOST);
        watch(binding.port, AccountDraft.Key.PORT);
        proxyFields =
                new ProxyFields(
                        binding.proxy,
                        this::getDraft,
                        () -> {
                            if (getActivity() instanceof AccountActivity accountActivity) {
                                accountActivity.onDraftChanged();
                            }
                        });
        binding.srvOverrideCheckbox.setOnClickListener(
                v -> {
                    final boolean checked = binding.srvOverrideCheckbox.isChecked();
                    updateHostFieldsVisibility(checked);
                    if (checked) {
                        return;
                    }
                    final AccountDraft draft = getDraft();
                    if (draft == null) {
                        return;
                    }
                    draft.clearHostOverride();
                    if (getActivity() instanceof AccountActivity accountActivity) {
                        accountActivity.onDraftChanged();
                    }
                    show(binding.hostname, draft, AccountDraft.Key.HOST);
                    show(binding.port, draft, AccountDraft.Key.PORT);
                });
        binding.callsSettingsLink.setOnClickListener(
                v -> {
                    final var activity = getActivity();
                    if (activity instanceof AccountActivity accountActivity) {
                        accountActivity.switchToTab(FEATURES_TAB, "calls");
                    }
                });
        refresh(getAccount());
        if (getActivity() instanceof AccountActivity accountActivity) {
            final String key = accountActivity.takePendingHighlight(AccountActivity.CONNECTION_TAB);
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
                    case "resource" -> binding.resourceLayout;
                    case "hostname" -> binding.hostnameLayout;
                    case "port" -> binding.portLayout;
                    case "calls" -> binding.callsSettingsLink;
                    default -> proxyFields.row(key);
                };
        highlightAnimator.flash(row);
    }

    static Set<String> highlightKeys() {
        return Set.of(
                "resource",
                "hostname",
                "port",
                "proxy_host",
                "proxy_port",
                "proxy_user",
                "proxy_password",
                "use_orbot",
                "calls");
    }

    private Account getAccount() {
        final var activity = getActivity();
        return activity instanceof AccountActivity accountActivity ? accountActivity.getAccount() : null;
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

    private void watch(final EditText field, final AccountDraft.Key key) {
        field.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        setDraft(key, s.toString());
                    }
                });
    }

    private void show(final EditText field, final AccountDraft draft, final AccountDraft.Key key) {
        final String value = draft.text(key);
        if (!value.contentEquals(field.getText())) {
            field.setText(value);
        }
    }

    void refresh(final Account account) {
        final AccountDraft draft = getDraft();
        if (binding == null || account == null || draft == null) {
            return;
        }
        binding.resource.setText(account.getResource());
        final boolean hostOverride = draft.hasHostOverride();
        binding.srvOverrideCheckbox.setChecked(hostOverride);
        updateHostFieldsVisibility(hostOverride);
        show(binding.hostname, draft, AccountDraft.Key.HOST);
        show(binding.port, draft, AccountDraft.Key.PORT);
        proxyFields.refresh(draft);
        updateCallsNoteVisibility(account);
        showError(draft.error());
    }

    private void showError(final AccountDraft.Field field) {
        binding.portLayout.setError(null);
        proxyFields.showError(field);
        if (field == AccountDraft.Field.PORT) {
            binding.portLayout.setError(getString(R.string.not_a_valid_port));
        }
    }

    private void updateHostFieldsVisibility(final boolean checked) {
        final int visibility = checked ? View.VISIBLE : View.GONE;
        binding.hostnameLayout.setVisibility(visibility);
        binding.portLayout.setVisibility(visibility);
    }

    private void updateCallsNoteVisibility(final Account account) {
        final boolean proxySet = !account.proxyUrl().isEmpty();
        binding.callsProxyNote.setVisibility(proxySet ? View.VISIBLE : View.GONE);
        binding.callsSettingsLink.setVisibility(proxySet ? View.VISIBLE : View.GONE);
    }
}
