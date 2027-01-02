package com.siproxygo.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.OnBackPressedCallback;
import androidx.databinding.DataBindingUtil;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.google.common.io.ByteStreams;
import com.siproxygo.R;
import com.siproxygo.bisat.BisatConfig;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.databinding.ActivityCreateAccountBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class CreateAccountActivity extends XmppActivity {

    public static final String EXTRA_DOMAIN = "domain";

    private static final int STEP_DOMAIN = 1;
    private static final int STEP_PROXY = 2;
    private static final int STEP_FORM = 3;
    private static final int STEP_DONE = 4;

    private ActivityCreateAccountBinding binding;
    private State state;
    private ProxyFields proxyFields;

    public static class State extends ViewModel {
        int step = STEP_DOMAIN;
        String domain = "";
        Account account;
        AccountDraft draft;
        boolean useProxy;
        final MutableLiveData<RegistrationStep.Fetched> form = new MutableLiveData<>();
        boolean submitting;
        boolean accountDone;
        boolean existed;
        private final ExecutorService fetcher = Executors.newCachedThreadPool();
        private final Handler main = new Handler(Looper.getMainLooper());
        private int requests;

        void fetch(final Context context, final String config) {
            final int id = ++requests;
            submitting = false;
            form.setValue(null);
            fetcher.execute(
                    () -> {
                        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, config);
                        main.post(
                                () -> {
                                    if (id == requests) {
                                        form.setValue(fetched);
                                    }
                                });
                    });
        }

        void submit(final Context context, final String config) {
            final RegistrationStep.Fetched shown = form.getValue();
            final int id = ++requests;
            submitting = true;
            fetcher.execute(
                    () -> {
                        final RegistrationStep.Fetched result =
                                RegistrationStep.submit(context, config, shown.registration());
                        main.post(
                                () -> {
                                    if (id != requests) {
                                        return;
                                    }
                                    submitting = false;
                                    if (result == null) {
                                        final JSONObject registration = shown.registration();
                                        account.setJid(
                                                accountJid(
                                                        RegistrationStep.value(registration, "username"),
                                                        account.getDomain().toString()));
                                        account.setPassword(RegistrationStep.value(registration, "password"));
                                        step = STEP_DONE;
                                    }
                                    form.setValue(result == null ? shown : result);
                                });
                    });
        }

        @Override
        protected void onCleared() {
            fetcher.shutdown();
        }
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_create_account);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        setSupportActionBar(binding.toolbar);
        configureActionBar(getSupportActionBar());
        setTitle(R.string.create_account);
        this.state = new ViewModelProvider(this).get(State.class);
        final String domain = getIntent().getStringExtra(EXTRA_DOMAIN);
        if (savedInstanceState == null && domain != null) {
            state.domain = domain;
        }
        binding.domain.setSimpleItems(registrationDomains(readProviders()));
        binding.domain.setText(state.domain, false);
        binding.domain.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        state.domain = s.toString();
                    }
                });
        this.proxyFields = new ProxyFields(binding.proxy, this::draft, () -> {});
        binding.useProxyCheckbox.setOnClickListener(
                v -> {
                    state.useProxy = binding.useProxyCheckbox.isChecked();
                    if (state.useProxy && state.draft.text(AccountDraft.Key.PROXY_TYPE).isEmpty()) {
                        state.draft.set(AccountDraft.Key.PROXY_TYPE, "socks5");
                    }
                    showStep();
                });
        getOnBackPressedDispatcher().addCallback(this, holdBack);
        binding.backButton.setOnClickListener(v -> onBack());
        binding.nextButton.setOnClickListener(v -> onNext());
        state.form.observe(
                this,
                fetched -> {
                    createAccountOnce();
                    showStep();
                });
        showStep();
    }

    private final OnBackPressedCallback holdBack =
            new OnBackPressedCallback(false) {
                @Override
                public void handleOnBackPressed() {}
            };

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == android.R.id.home && state.submitting) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private AccountDraft draft() {
        return state.draft;
    }

    private void onBack() {
        if (state.step == STEP_DOMAIN) {
            finish();
            return;
        }
        state.step--;
        showStep();
    }

    private void onNext() {
        if (state.step == STEP_DOMAIN) {
            nextFromDomainStep();
        } else if (state.step == STEP_PROXY) {
            nextFromProxyStep();
        } else if (state.step == STEP_FORM) {
            submitRegistration();
        } else {
            openAccount();
        }
    }

    private void nextFromDomainStep() {
        final String text = binding.domain.getText().toString().trim();
        if (!isServerDomain(text)) {
            binding.domainLayout.setError(getString(R.string.create_account_not_a_server_name));
            return;
        }
        binding.domainLayout.setError(null);
        state.domain = text;
        state.account = new Account(Jid.of("new@" + text), "");
        state.draft = new AccountDraft(state.account);
        state.step = STEP_PROXY;
        showStep();
    }

    private void nextFromProxyStep() {
        final AccountDraft draft = state.draft;
        if (!state.useProxy) {
            draft.set(AccountDraft.Key.PROXY_TYPE, "");
        }
        final AccountDraft.Field error = draft.applyTo(state.account);
        proxyFields.showError(error);
        if (error == AccountDraft.Field.NONE) {
            startRegistrationForm();
        }
    }

    private void startRegistrationForm() {
        state.step = STEP_FORM;
        state.fetch(getApplicationContext(), BisatConfig.registerJson(this, state.account));
        showStep();
    }

    private void submitRegistration() {
        final RegistrationStep.Fetched shown = state.form.getValue();
        if (shown == null || shown.registration() == null) {
            return;
        }
        final Map<String, Integer> missing = RegistrationStep.missingRequired(shown.registration());
        if (!missing.isEmpty()) {
            state.form.setValue(new RegistrationStep.Fetched(shown.registration(), null, missing));
            return;
        }
        try {
            accountJid(
                    RegistrationStep.value(shown.registration(), "username"),
                    state.account.getDomain().toString());
        } catch (final IllegalArgumentException e) {
            state.form.setValue(
                    new RegistrationStep.Fetched(
                            shown.registration(),
                            null,
                            Map.of("username", R.string.invalid_username)));
            return;
        }
        state.submit(getApplicationContext(), BisatConfig.registerJson(this, state.account));
        showStep();
    }

    private void createAccountOnce() {
        if (state.step != STEP_DONE || state.accountDone || xmppConnectionService == null) {
            return;
        }
        state.accountDone = true;
        state.existed = xmppConnectionService.findAccountByJid(state.account.getJid()) != null;
        BisatLog.d("create_account_save", "existed", state.existed);
        if (!state.existed) {
            xmppConnectionService.createAccount(state.account);
        }
    }

    private void openAccount() {
        final Intent intent = new Intent(this, ConversationsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private String readProviders() {
        try (final var in = getResources().openRawResource(R.raw.xmpp_providers)) {
            return new String(ByteStreams.toByteArray(in), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            BisatLog.w("providers_read_failed", "err", e.getMessage());
            return "[]";
        }
    }

    static String[] registrationDomains(final String json) {
        final List<String> out = new ArrayList<>();
        try {
            final JSONArray providers = new JSONArray(json);
            for (int i = 0; i < providers.length(); i++) {
                final JSONObject provider = providers.getJSONObject(i);
                if (provider.optBoolean("inBandRegistration")) {
                    out.add(provider.getString("jid"));
                }
            }
        } catch (final JSONException e) {
            BisatLog.w("providers_bad", "err", e.getMessage());
        }
        Collections.sort(out);
        return out.toArray(new String[0]);
    }

    private void showStep() {
        binding.step1.setVisibility(state.step == STEP_DOMAIN ? View.VISIBLE : View.GONE);
        binding.step2.setVisibility(state.step == STEP_PROXY ? View.VISIBLE : View.GONE);
        binding.step3.setVisibility(state.step == STEP_FORM ? View.VISIBLE : View.GONE);
        binding.step4.setVisibility(state.step == STEP_DONE ? View.VISIBLE : View.GONE);
        final RegistrationStep.Next next;
        if (state.step != STEP_FORM) {
            next = RegistrationStep.Next.ENABLED;
        } else if (state.submitting) {
            RegistrationStep.render(binding.step3, null, this::startRegistrationForm);
            next = RegistrationStep.Next.DISABLED;
        } else {
            next =
                    RegistrationStep.render(
                            binding.step3, state.form.getValue(), this::startRegistrationForm);
        }
        if (state.step == STEP_DONE) {
            binding.step4Title.setText(
                    state.existed ? R.string.account_already_exists : R.string.create_account_created);
            binding.step4Address.setText(state.account.getJid().asBareJid().toString());
        }
        binding.nextButton.setVisibility(
                next == RegistrationStep.Next.HIDDEN ? View.GONE : View.VISIBLE);
        binding.nextButton.setEnabled(next == RegistrationStep.Next.ENABLED);
        binding.nextButton.setText(state.step == STEP_DONE ? R.string.done : R.string.next);
        binding.backButton.setVisibility(state.step == STEP_DONE ? View.GONE : View.VISIBLE);
        binding.backButton.setEnabled(!state.submitting);
        holdBack.setEnabled(state.submitting);
        binding.backButton.setText(state.step == STEP_DOMAIN ? R.string.cancel : R.string.back);
        binding.useProxyCheckbox.setChecked(state.useProxy);
        final View proxy = binding.proxy.getRoot();
        setEnabledAll(proxy, state.useProxy);
        if (state.draft != null) {
            proxyFields.refresh(state.draft);
        }
        if (!state.useProxy) {
            setEnabledAll(proxy, false);
        }
        proxy.setAlpha(state.useProxy ? 1f : 0.5f);
    }

    private static void setEnabledAll(final View view, final boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                setEnabledAll(group.getChildAt(i), enabled);
            }
        }
    }

    static boolean isServerDomain(final String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        try {
            final Jid jid = Jid.ofUserInput(text);
            return jid.getLocal() == null && jid.getResource() == null;
        } catch (final IllegalArgumentException e) {
            return false;
        }
    }

    static Jid accountJid(final String username, final String domain) {
        return Jid.of(username, domain, null);
    }

    @Override
    protected void refreshUiReal() {}

    @Override
    public void onBackendConnected() {
        if (state.step == STEP_DONE) {
            createAccountOnce();
            showStep();
        }
    }
}
