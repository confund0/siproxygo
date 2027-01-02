package com.siproxygo.ui;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayoutMediator;
import de.gultsch.common.MiniUri;
import com.siproxygo.R;
import com.siproxygo.databinding.ActivityAccountBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.NickManager;
import com.siproxygo.ui.util.TabTitles;
import com.siproxygo.xmpp.manager.EasyOnboardingManager;
import java.util.List;

public class AccountActivity extends OmemoActivity
        implements XmppConnectionService.OnAccountUpdate {

    private static final List<Integer> TAB_TITLES =
            List.of(
                    R.string.account_tab_basic,
                    R.string.account_tab_connection,
                    R.string.account_tab_security,
                    R.string.account_tab_features,
                    R.string.account_tab_privacy,
                    R.string.account_tab_server);

    static List<Integer> tabTitleResources() {
        return TAB_TITLES;
    }

    private ActivityAccountBinding binding;
    private Account account;
    private String jid;
    private AccountDraft draft;
    private DraftHolder draftHolder;

    public static final String EXTRA_NEW_ACCOUNT = "new_account";

    public static class DraftHolder extends ViewModel {
        AccountDraft draft;
        Account newAccount;
    }

    private boolean isNewMode() {
        return draftHolder.newAccount != null;
    }

    private void newDraft() {
        draft = new AccountDraft(account, isNewMode());
        draftHolder.draft = draft;
    }

    private Account.State testConnectionLastState;

    public Account getAccount() {
        return account;
    }

    AccountDraft getDraft() {
        return draft;
    }

    void onDraftChanged() {
        updateSaveBar();
    }

    static final int BASIC_TAB = 0;
    static final int CONNECTION_TAB = 1;
    static final int SECURITY_TAB = 2;

    private String messageFingerprint;

    String messageFingerprint() {
        return messageFingerprint;
    }
    static final int FEATURES_TAB = 3;
    static final int PRIVACY_TAB = 4;
    static final int SERVER_TAB = 5;

    private int pendingHighlightPosition = -1;
    private String pendingHighlightKey;

    public void switchToTab(final int position) {
        switchToTab(position, null);
    }

    public void switchToTab(final int position, final String key) {
        binding.viewPager.setCurrentItem(position);
        if (key != null) {
            pendingHighlightPosition = position;
            pendingHighlightKey = key;
            binding.viewPager.post(this::highlightPendingIfShown);
        }
    }

    String takePendingHighlight(final int position) {
        if (position == pendingHighlightPosition) {
            final String key = pendingHighlightKey;
            pendingHighlightPosition = -1;
            pendingHighlightKey = null;
            return key;
        }
        return null;
    }

    private void highlightPendingIfShown() {
        if (pendingHighlightPosition < 0) {
            return;
        }
        for (final Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof AccountTab tab
                    && fragment.getView() != null
                    && tabPosition(fragment) == pendingHighlightPosition) {
                final String key = takePendingHighlight(pendingHighlightPosition);
                if (key != null) {
                    tab.highlight(key);
                }
                return;
            }
        }
    }

    private static int tabPosition(final Fragment fragment) {
        if (fragment instanceof BasicAccountFragment) {
            return BASIC_TAB;
        } else if (fragment instanceof ConnectionAccountFragment) {
            return CONNECTION_TAB;
        } else if (fragment instanceof SecurityAccountFragment) {
            return SECURITY_TAB;
        } else if (fragment instanceof FeaturesAccountFragment) {
            return FEATURES_TAB;
        } else if (fragment instanceof PrivacyAccountFragment) {
            return PRIVACY_TAB;
        } else if (fragment instanceof ServerAccountFragment) {
            return SERVER_TAB;
        }
        return -1;
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_account);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        setSupportActionBar(binding.toolbar);
        configureActionBar(getSupportActionBar());
        this.draftHolder = new ViewModelProvider(this).get(DraftHolder.class);
        this.draft = draftHolder.draft;
        this.jid = getIntent().getStringExtra("jid");
        if (jid == null
                && draftHolder.newAccount == null
                && getIntent().getBooleanExtra(EXTRA_NEW_ACCOUNT, false)) {
            draftHolder.newAccount = new Account(Jid.of("new@localhost"), "");
        }
        binding.viewPager.setAdapter(new AccountTabAdapter(this));
        new TabLayoutMediator(
                        binding.tabLayout,
                        binding.viewPager,
                        true,
                        false,
                        (tab, position) -> tab.setText(getString(TAB_TITLES.get(position))))
                .attach();
        binding.viewPager.registerOnPageChangeCallback(
                new ViewPager2.OnPageChangeCallback() {
                    @Override
                    public void onPageSelected(final int position) {
                        updateSaveBar();
                    }
                });
        this.messageFingerprint = getIntent().getStringExtra("fingerprint");
        if (savedInstanceState == null && messageFingerprint != null) {
            binding.viewPager.setCurrentItem(SECURITY_TAB, false);
        }
        binding.undoButton.setOnClickListener(v -> undo());
        binding.saveButton.setOnClickListener(v -> save());
        getOnBackPressedDispatcher()
                .addCallback(
                        this,
                        new OnBackPressedCallback(true) {
                            @Override
                            public void handleOnBackPressed() {
                                if (searchItem != null && searchItem.isActionViewExpanded()) {
                                    searchItem.collapseActionView();
                                } else {
                                    confirmDiscardThenFinish();
                                }
                            }
                        });
    }

    private void undo() {
        if (draft == null) {
            return;
        }
        draft.undo(binding.viewPager.getCurrentItem());
        refreshUi();
    }

    private void save() {
        if (account == null || xmppConnectionService == null || draft == null) {
            return;
        }
        final AccountDraft.Field error = save(xmppConnectionService, account, draft);
        if (error.onBasicTab()) {
            switchToTab(BASIC_TAB);
        } else if (error != AccountDraft.Field.NONE) {
            switchToTab(CONNECTION_TAB);
        } else {
            jid = account.getJid().asBareJid().toString();
            getIntent().putExtra("jid", jid);
            if (isNewMode()) {
                draftHolder.newAccount = null;
                invalidateOptionsMenu();
            }
            newDraft();
        }
        updateSaveBar();
        refreshUi();
    }

    public static AccountDraft.Field save(
            final XmppConnectionService service, final Account account, final AccountDraft draft) {
        final Jid pendingJid = draft.pendingJid();
        final Account found = pendingJid == null ? null : service.findAccountByJid(pendingJid);
        if (found != null && found != account) {
            draft.markJidTaken();
            return AccountDraft.Field.JID_TAKEN;
        }
        final AccountDraft.Field error = draft.applyTo(account);
        if (error == AccountDraft.Field.NONE && draft.isNewAccount()) {
            service.createAccount(account);
        } else if (error == AccountDraft.Field.NONE) {
            final boolean nicknameChanged = draft.isNicknameChanged();
            if (draft.onlyNicknameChanged()) {
                service.databaseBackend.updateAccount(account);
            } else {
                service.updateAccount(account);
            }
            if (nicknameChanged && account.isOnlineAndConnected()) {
                account.getXmppConnection().getManager(NickManager.class).publish(account.getDisplayName());
            }
        }
        return error;
    }

    private void updateSaveBar() {
        final int current = binding.viewPager.getCurrentItem();
        binding.saveBar.setVisibility(current == SERVER_TAB ? View.GONE : View.VISIBLE);
        final boolean tabChanged = draft != null && draft.isChanged(current);
        final boolean anyChanged = draft != null && draft.isChanged();
        final int grey = ContextCompat.getColor(this, R.color.gray_500);
        final int yellow = ContextCompat.getColor(this, R.color.amber_700);
        final int red = ContextCompat.getColor(this, R.color.red_500);
        final int green = ContextCompat.getColor(this, R.color.green_700);
        binding.undoButton.setEnabled(tabChanged);
        binding.undoButton.setTextColor(tabChanged ? yellow : grey);
        binding.undoButton.setStrokeColor(ColorStateList.valueOf(tabChanged ? yellow : grey));
        binding.undoButton.setIconTint(ColorStateList.valueOf(tabChanged ? red : grey));
        binding.saveButton.setEnabled(anyChanged);
        binding.saveButton.setBackgroundTintList(ColorStateList.valueOf(anyChanged ? green : grey));
        for (int i = 0; i < binding.tabLayout.getTabCount(); i++) {
            final var tab = binding.tabLayout.getTabAt(i);
            if (tab != null) {
                final boolean changed = draft != null && draft.isChanged(i);
                tab.setText(TabTitles.marked(getString(TAB_TITLES.get(i)), changed, yellow));
            }
        }
    }

    private void confirmDiscardThenFinish() {
        if (draft == null || !draft.isChanged()) {
            finish();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.discard_changes)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.discard, (dialog, which) -> finish())
                .create()
                .show();
    }

    @Override
    public void onBackendConnected() {
        this.account = findAccount();
        if (draft == null && account != null) {
            newDraft();
        }
        refreshUi();
    }

    private Account findAccount() {
        if (isNewMode()) {
            return draftHolder.newAccount;
        }
        if (jid == null || xmppConnectionService == null) {
            return null;
        }
        if (account != null && xmppConnectionService.getAccounts().contains(account)) {
            return account;
        }
        try {
            return xmppConnectionService.findAccountByJid(Jid.of(jid));
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    protected void refreshUiReal() {
        if (account != null) {
            setTitle(
                    isNewMode()
                            ? getString(R.string.action_add_account)
                            : account.getJid().asBareJid().toString());
            if (draft != null) {
                draft.follow(account);
            }
        }
        updateSaveBar();
        for (final Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof BasicAccountFragment basicAccountFragment) {
                basicAccountFragment.refresh(account);
            } else if (fragment instanceof ConnectionAccountFragment connectionAccountFragment) {
                connectionAccountFragment.refresh(account);
            } else if (fragment instanceof SecurityAccountFragment securityAccountFragment) {
                securityAccountFragment.refresh(account);
            } else if (fragment instanceof FeaturesAccountFragment featuresAccountFragment) {
                featuresAccountFragment.refresh(account);
            } else if (fragment instanceof PrivacyAccountFragment privacyAccountFragment) {
                privacyAccountFragment.refresh(account);
            } else if (fragment instanceof ServerAccountFragment serverAccountFragment) {
                serverAccountFragment.refresh(account);
            }
        }
    }

    @Override
    public void onAccountUpdate() {
        runOnUiThread(
                () -> {
                    this.account = findAccount();
                    if (this.account == null) {
                        if (!deleteStatusShown) {
                            finish();
                        }
                        return;
                    }
                    refreshUi();
                    toastTestConnectionResult();
                    invalidateOptionsMenu();
                });
    }

    private boolean hasEasyInviteFeature() {
        if (account == null || !account.isEnabled()) {
            return false;
        }
        final var connection = account.getXmppConnection();
        return connection != null
                && connection.getManager(EasyOnboardingManager.class).hasCreateAccountFeature();
    }

    private void toastTestConnectionResult() {
        if (testConnectionLastState != null
                && account != null
                && account.getStatus() != testConnectionLastState) {
            testConnectionLastState = null;
            Toast.makeText(this, account.getStatus().getReadableId(), Toast.LENGTH_SHORT).show();
        }
    }

    private List<AccountSettingsIndex.Entry> searchResults = List.of();
    private MenuItem searchItem;

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.account, menu);
        menu.findItem(R.id.action_test_connection).setVisible(!isNewMode());
        menu.findItem(R.id.action_delete_account).setVisible(!isNewMode());
        menu.findItem(R.id.action_easy_invite).setVisible(!isNewMode() && hasEasyInviteFeature());
        final MenuItem searchItem = menu.findItem(R.id.action_search);
        this.searchItem = searchItem;
        final EditText searchField = searchItem.getActionView().findViewById(R.id.search_field);
        searchField.setHint(R.string.search);
        searchField.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        showSearchResults(s.toString());
                    }
                });
        searchItem.setOnActionExpandListener(
                new MenuItem.OnActionExpandListener() {
                    @Override
                    public boolean onMenuItemActionExpand(@NonNull final MenuItem item) {
                        return true;
                    }

                    @Override
                    public boolean onMenuItemActionCollapse(@NonNull final MenuItem item) {
                        final InputMethodManager imm =
                                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                        imm.hideSoftInputFromWindow(
                                searchField.getWindowToken(), InputMethodManager.HIDE_IMPLICIT_ONLY);
                        searchField.setText("");
                        showSearchResults("");
                        return true;
                    }
                });
        binding.searchResults.setOnItemClickListener(
                (parent, view, position, id) -> {
                    final AccountSettingsIndex.Entry entry = searchResults.get(position);
                    searchItem.collapseActionView();
                    switchToTab(entry.tabPosition(), entry.key());
                });
        return super.onCreateOptionsMenu(menu);
    }

    private void showSearchResults(final String query) {
        searchResults = AccountSettingsIndex.filter(this, query);
        if (searchResults.isEmpty()) {
            binding.searchResults.setVisibility(View.GONE);
            return;
        }
        final List<String> labels =
                searchResults.stream()
                        .map(
                                entry ->
                                        getString(entry.labelRes())
                                                + " ("
                                                + getString(TAB_TITLES.get(entry.tabPosition()))
                                                + ")")
                        .toList();
        binding.searchResults.setAdapter(
                new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));
        binding.searchResults.setVisibility(View.VISIBLE);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final int itemId = item.getItemId();
        if (itemId == android.R.id.home) {
            confirmDiscardThenFinish();
            return true;
        } else if (itemId == R.id.action_test_connection) {
            testConnection();
            return true;
        } else if (itemId == R.id.action_easy_invite) {
            if (account != null) {
                EasyOnboardingInviteActivity.launch(account, this);
            }
            return true;
        } else if (itemId == R.id.action_delete_account) {
            if (account != null) {
                deleteAccount(account, this::finish);
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void shareLink(final String uri) {
        final Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, uri);
        try {
            startActivity(Intent.createChooser(intent, getText(R.string.share_uri_with)));
        } catch (final ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_application_to_share_uri, Toast.LENGTH_SHORT).show();
        }
    }

    public void showAddressQrDialog(final Account account) {
        final MiniUri.Xmpp uri = account.getShareableUri();
        final Bitmap bitmap = createQrCodeBitmap(uri.asUri().toString());
        final int padding = (int) (16 * getResources().getDisplayMetrics().density);
        final LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setPadding(padding, padding, padding, padding);
        final LinearLayout uriRow = new LinearLayout(this);
        uriRow.setOrientation(LinearLayout.HORIZONTAL);
        uriRow.setGravity(Gravity.CENTER_VERTICAL);
        final TextView text = new TextView(this);
        text.setText(uri.asUri().toString());
        text.setTextIsSelectable(true);
        text.setLayoutParams(
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        uriRow.addView(text);
        final ImageView copyButton = new ImageView(this);
        copyButton.setImageResource(R.drawable.ic_content_copy_24dp);
        copyButton.setContentDescription(getString(R.string.copy_to_clipboard));
        copyButton.setOnClickListener(v -> copyAddressUriToClipboard(uri.asUri().toString()));
        uriRow.addView(copyButton);
        uriRow.setPadding(0, 0, 0, padding);
        layout.addView(uriRow);
        final ImageView imageView = new ImageView(this);
        imageView.setBackgroundColor(qrCodeBackgroundColor());
        if (bitmap != null) {
            imageView.setImageBitmap(bitmap);
        }
        layout.addView(imageView);
        new MaterialAlertDialogBuilder(this)
                .setView(layout)
                .setPositiveButton(
                        R.string.share, (dialog, which) -> shareLink(uri.asUri().toString()))
                .setNegativeButton(
                        R.string.invite,
                        (dialog, which) ->
                                shareLink(uri.asInvitationUri().asUri().toString()))
                .setNeutralButton(R.string.cancel, null)
                .show();
    }

    private void copyAddressUriToClipboard(final String uri) {
        final var clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("account", uri));
        Toast.makeText(this, R.string.server_list_copied, Toast.LENGTH_SHORT).show();
    }

    private void testConnection() {
        if (account == null || xmppConnectionService == null) {
            return;
        }
        testConnectionLastState = account.getStatus();
        xmppConnectionService.reconnectAccount(account);
    }

    @Override
    protected void processFingerprintVerification(final MiniUri.Xmpp uri) {
        if (account != null
                && account.getJid().asBareJid().equals(uri.asJid())
                && uri.hasOmemoFingerprints()) {
            xmppConnectionService.verifyFingerprints(
                    account,
                    account.getJid(),
                    uri.getOmemoFingerprints(),
                    outcome ->
                            runOnUiThread(
                                    () -> {
                                        if (toastVerify(outcome)) {
                                            refreshUi();
                                        }
                                    }));
        } else {
            Toast.makeText(this, R.string.invalid_barcode, Toast.LENGTH_SHORT).show();
        }
    }

    private static final class AccountTabAdapter extends FragmentStateAdapter {

        private final AccountActivity activity;

        AccountTabAdapter(@NonNull final AccountActivity activity) {
            super(activity);
            this.activity = activity;
        }

        @NonNull
        @Override
        public Fragment createFragment(final int position) {
            if (position == 0) {
                return new BasicAccountFragment();
            }
            if (position == 1) {
                return new ConnectionAccountFragment();
            }
            if (position == SECURITY_TAB) {
                return new SecurityAccountFragment();
            }
            if (position == FEATURES_TAB) {
                return new FeaturesAccountFragment();
            }
            if (position == PRIVACY_TAB) {
                return new PrivacyAccountFragment();
            }
            if (position == SERVER_TAB) {
                return new ServerAccountFragment();
            }
            return AccountTabFragment.newInstance(
                    activity.getString(TAB_TITLES.get(position)));
        }

        @Override
        public int getItemCount() {
            return TAB_TITLES.size();
        }
    }
}
