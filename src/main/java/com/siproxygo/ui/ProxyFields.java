package com.siproxygo.ui;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import com.google.common.base.Strings;
import com.siproxygo.R;
import com.siproxygo.databinding.IncludeProxyFieldsBinding;
import java.util.function.Supplier;

public class ProxyFields {

    private static final String[] PROXY_TYPE_VALUES = {"", "socks5", "http"};

    private final IncludeProxyFieldsBinding binding;
    private final Supplier<AccountDraft> draftSupplier;
    private final Runnable onChanged;

    public ProxyFields(
            final IncludeProxyFieldsBinding binding,
            final Supplier<AccountDraft> draftSupplier,
            final Runnable onChanged) {
        this.binding = binding;
        this.draftSupplier = draftSupplier;
        this.onChanged = onChanged;
        watch(binding.proxyHost, AccountDraft.Key.PROXY_HOST);
        watch(binding.proxyPort, AccountDraft.Key.PROXY_PORT);
        watch(binding.proxyUser, AccountDraft.Key.PROXY_USER);
        watch(binding.proxyPassword, AccountDraft.Key.PROXY_PASSWORD);
        binding.proxyType.setAdapter(
                new ArrayAdapter<>(
                        context(), android.R.layout.simple_list_item_1, proxyTypeLabels()));
        binding.proxyType.setOnItemClickListener(
                (parent, v, position, id) -> {
                    final String type = PROXY_TYPE_VALUES[position];
                    setDraft(AccountDraft.Key.PROXY_TYPE, type);
                    updateProxyFieldsEnabled(type);
                    final AccountDraft draft = draftSupplier.get();
                    if (draft != null) {
                        binding.useOrbotCheckbox.setChecked(draft.isOrbotProxy());
                    }
                });
        binding.useOrbotCheckbox.setOnClickListener(
                v -> {
                    final boolean checked = binding.useOrbotCheckbox.isChecked();
                    final AccountDraft draft = draftSupplier.get();
                    if (draft == null) {
                        return;
                    }
                    draft.setOrbotProxy(checked);
                    onChanged.run();
                    final String type = draft.text(AccountDraft.Key.PROXY_TYPE);
                    setProxyTypeText(type);
                    updateProxyFieldsEnabled(type);
                    show(binding.proxyHost, draft, AccountDraft.Key.PROXY_HOST);
                    show(binding.proxyPort, draft, AccountDraft.Key.PROXY_PORT);
                    show(binding.proxyUser, draft, AccountDraft.Key.PROXY_USER);
                    show(binding.proxyPassword, draft, AccountDraft.Key.PROXY_PASSWORD);
                });
    }

    View row(final String highlightKey) {
        return switch (highlightKey) {
            case "proxy_host" -> binding.proxyHostLayout;
            case "proxy_port" -> binding.proxyPortLayout;
            case "proxy_user" -> binding.proxyUserLayout;
            case "proxy_password" -> binding.proxyPasswordLayout;
            case "use_orbot" -> binding.useOrbotCheckbox;
            default -> null;
        };
    }

    void refresh(final AccountDraft draft) {
        final String proxyType = draft.text(AccountDraft.Key.PROXY_TYPE);
        setProxyTypeText(proxyType);
        show(binding.proxyHost, draft, AccountDraft.Key.PROXY_HOST);
        show(binding.proxyPort, draft, AccountDraft.Key.PROXY_PORT);
        show(binding.proxyUser, draft, AccountDraft.Key.PROXY_USER);
        show(binding.proxyPassword, draft, AccountDraft.Key.PROXY_PASSWORD);
        updateProxyFieldsEnabled(proxyType);
        binding.useOrbotCheckbox.setChecked(draft.isOrbotProxy());
    }

    void showError(final AccountDraft.Field field) {
        binding.proxyHostLayout.setError(null);
        binding.proxyPortLayout.setError(null);
        switch (field) {
            case PROXY_HOST -> binding.proxyHostLayout.setError(
                    context().getString(R.string.proxy_host_and_port_required));
            case PROXY_PORT -> binding.proxyPortLayout.setError(
                    context().getString(R.string.proxy_host_and_port_required));
            default -> {}
        }
    }

    private void setDraft(final AccountDraft.Key key, final Object value) {
        final AccountDraft draft = draftSupplier.get();
        if (draft != null) {
            draft.set(key, value);
            onChanged.run();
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

    private String[] proxyTypeLabels() {
        return new String[] {
            context().getString(R.string.proxy_type_none),
            context().getString(R.string.proxy_type_socks5),
            context().getString(R.string.proxy_type_http)
        };
    }

    private void setProxyTypeText(final String proxyType) {
        final String type = Strings.nullToEmpty(proxyType);
        int index = 0;
        for (int i = 0; i < PROXY_TYPE_VALUES.length; i++) {
            if (PROXY_TYPE_VALUES[i].equals(type)) {
                index = i;
                break;
            }
        }
        binding.proxyType.setText(proxyTypeLabels()[index], false);
    }

    private void updateProxyFieldsEnabled(final String proxyType) {
        final boolean enabled = !Strings.nullToEmpty(proxyType).isEmpty();
        binding.proxyHostLayout.setEnabled(enabled);
        binding.proxyPortLayout.setEnabled(enabled);
        binding.proxyUserLayout.setEnabled(enabled);
        binding.proxyPasswordLayout.setEnabled(enabled);
    }

    private Context context() {
        return binding.getRoot().getContext();
    }
}
