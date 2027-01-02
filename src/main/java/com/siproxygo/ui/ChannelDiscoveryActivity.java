package com.siproxygo.ui;

import android.content.Context;
import android.os.Bundle;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.databinding.ActivityChannelDiscoveryBinding;
import com.siproxygo.databinding.DialogChannelParticipantsFilterBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Room;
import com.siproxygo.services.ChannelDiscoveryService;
import com.siproxygo.ui.adapter.ChannelSearchResultAdapter;
import com.siproxygo.ui.util.ChannelFilter;
import com.siproxygo.ui.util.ChannelFilter.Script;
import com.siproxygo.ui.util.ListRowMenu;
import com.siproxygo.ui.util.PendingItem;
import com.siproxygo.ui.util.SoftKeyboardUtils;
import com.siproxygo.ui.widget.AccountPickerDialog;
import com.siproxygo.xmpp.manager.BookmarkManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

public class ChannelDiscoveryActivity extends XmppActivity
        implements MenuItem.OnActionExpandListener,
                TextView.OnEditorActionListener,
                ChannelDiscoveryService.OnChannelSearchResultsFound,
                ChannelSearchResultAdapter.OnChannelSearchResultSelected {

    private final ChannelSearchResultAdapter adapter = new ChannelSearchResultAdapter();
    private final PendingItem<String> mInitialSearchValue = new PendingItem<>();
    private ActivityChannelDiscoveryBinding binding;
    private MenuItem mMenuSearchView;
    private EditText mSearchEditText;
    private List<Room> lastResults = Collections.emptyList();
    private ChannelDiscoveryService.Method method;

    @Override
    protected void refreshUiReal() {}

    @Override
    protected void onBackendConnected() {
        final String query;
        if (mMenuSearchView != null && mMenuSearchView.isActionViewExpanded()) {
            query = mSearchEditText.getText().toString();
        } else {
            query = mInitialSearchValue.peek();
        }
        search(query);
    }

    private void search(final String query) {
        if (method == null) {
            return;
        }
        toggleLoadingScreen();
        xmppConnectionService.discoverChannels(query, method, filterServers(), this);
    }

    private void askOptIn() {
        final AlertDialog dialog =
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.channel_discovery_opt_in_title)
                        .setMessage(
                                Html.fromHtml(
                                        getString(R.string.channel_discovery_opt_in_message),
                                        Html.FROM_HTML_MODE_LEGACY))
                        .setPositiveButton(
                                R.string.confirm,
                                (d, which) -> {
                                    new AppSettings(this).setChannelDiscoveryOptIn(true);
                                    startSearch(ChannelDiscoveryService.Method.SEARCH);
                                })
                        .setNegativeButton(
                                R.string.cancel,
                                (d, which) -> startSearch(ChannelDiscoveryService.Method.LOCAL))
                        .setOnCancelListener(
                                d -> startSearch(ChannelDiscoveryService.Method.LOCAL))
                        .create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnShowListener(
                d -> {
                    final TextView message = dialog.findViewById(android.R.id.message);
                    if (message != null) {
                        message.setMovementMethod(LinkMovementMethod.getInstance());
                    }
                });
        dialog.show();
    }

    private void startSearch(final ChannelDiscoveryService.Method method) {
        this.method = method;
        if (xmppConnectionServiceBound) {
            onBackendConnected();
        }
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = DataBindingUtil.setContentView(this, R.layout.activity_channel_discovery);
        setSupportActionBar(binding.toolbar);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        configureActionBar(getSupportActionBar(), true);
        binding.list.setAdapter(this.adapter);
        this.adapter.setOnChannelSearchResultSelectedListener(this);

        final String search =
                savedInstanceState == null ? null : savedInstanceState.getString("search");
        if (search != null) {
            mInitialSearchValue.push(search);
        }
        if (new AppSettings(this).isChannelDiscoveryOptIn()) {
            method = ChannelDiscoveryService.Method.SEARCH;
        } else {
            askOptIn();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.channel_discovery_activity, menu);
        mMenuSearchView = menu.findItem(R.id.action_search);
        final View mSearchView = mMenuSearchView.getActionView();
        mSearchEditText = mSearchView.findViewById(R.id.search_field);
        mSearchEditText.setHint(R.string.search_channels);
        final String initialSearchValue = mInitialSearchValue.pop();
        if (initialSearchValue != null) {
            mMenuSearchView.expandActionView();
            mSearchEditText.append(initialSearchValue);
            mSearchEditText.requestFocus();
            if (xmppConnectionService != null) {
                search(initialSearchValue);
            }
        }
        mSearchEditText.setOnEditorActionListener(this);
        mMenuSearchView.setOnActionExpandListener(this);
        return true;
    }

    @Override
    public boolean onMenuItemActionExpand(@NonNull MenuItem item) {
        mSearchEditText.post(() -> {
            mSearchEditText.requestFocus();
            final InputMethodManager imm =
                    (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.showSoftInput(mSearchEditText, InputMethodManager.SHOW_IMPLICIT);
        });
        return true;
    }

    @Override
    public boolean onMenuItemActionCollapse(@NonNull MenuItem item) {
        final InputMethodManager imm =
                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(
                mSearchEditText.getWindowToken(), InputMethodManager.HIDE_IMPLICIT_ONLY);
        mSearchEditText.setText("");
        search(null);
        return true;
    }

    private void toggleLoadingScreen() {
        adapter.submitList(Collections.emptyList());
        binding.progressBar.setVisibility(View.VISIBLE);
        binding.list.setBackgroundColor(
                MaterialColors.getColor(
                        binding.list, com.google.android.material.R.attr.colorSurface));
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle savedInstanceState) {
        if (mMenuSearchView != null && mMenuSearchView.isActionViewExpanded()) {
            savedInstanceState.putString(
                    "search",
                    mSearchEditText != null ? mSearchEditText.getText().toString() : null);
        }
        super.onSaveInstanceState(savedInstanceState);
    }

    @Override
    public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
        SoftKeyboardUtils.hideSoftKeyboard(this);
        search(v.getText().toString());
        return true;
    }

    @Override
    public void onChannelSearchResultsFound(final List<Room> results) {
        lastResults = results;
        runOnUiThread(this::applyFilterAndSubmit);
    }

    @Override
    public void onRateLimited(final long retryAfterMs) {
        final long seconds = (retryAfterMs + 999) / 1000;
        runOnUiThread(
                () ->
                        Toast.makeText(
                                        this,
                                        getString(R.string.channel_discovery_rate_limited, seconds),
                                        Toast.LENGTH_LONG)
                                .show());
    }

    private void applyFilterAndSubmit() {
        final AppSettings appSettings = new AppSettings(this);
        final Set<Script> scripts = new HashSet<>();
        for (final String name : appSettings.getChannelFilterScripts()) {
            try {
                scripts.add(Script.valueOf(name));
            } catch (final IllegalArgumentException e) {
            }
        }
        final List<Room> filtered =
                new ArrayList<>(
                        ChannelFilter.apply(
                                lastResults,
                                scripts,
                                filterServers(),
                                appSettings.getChannelFilterMinUsers(),
                                appSettings.getChannelFilterMaxUsers()));
        Collections.sort(filtered);
        adapter.submitList(filtered);
        binding.progressBar.setVisibility(View.GONE);
        if (filtered.isEmpty()) {
            binding.list.setBackground(
                    ContextCompat.getDrawable(this, R.drawable.background_no_results));
        } else {
            binding.list.setBackgroundColor(
                    MaterialColors.getColor(
                            binding.list, com.google.android.material.R.attr.colorSurface));
        }
    }

    private Set<String> filterServers() {
        final Set<String> domains = new HashSet<>(new AppSettings(this).getChannelFilterServers());
        domains.retainAll(currentAccountDomains());
        return domains;
    }

    private Set<String> currentAccountDomains() {
        final Set<String> domains = new TreeSet<>();
        if (xmppConnectionServiceBound) {
            for (final Account account : xmppConnectionService.getAccounts()) {
                domains.add(account.getJid().getDomain().toString());
            }
        }
        return domains;
    }

    @Override
    public void onChannelSearchResult(final Room result) {
        final var accountPicker = new AccountPickerDialog.Enabled(this);
        accountPicker.pick(account -> joinChannelSearchResult(account, result));
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull final MenuItem item) {
        final int itemId = item.getItemId();
        if (itemId == R.id.action_view) {
            showScriptFilterDialog();
            return true;
        } else if (itemId == R.id.action_show_filter) {
            showServerFilterDialog();
            return true;
        } else if (itemId == R.id.action_participants_filter) {
            showParticipantsFilterDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showScriptFilterDialog() {
        final List<Script> scripts = List.of(Script.values());
        final String[] labels = new String[scripts.size() + 1];
        labels[0] = getString(R.string.channel_filter_any);
        for (int i = 0; i < scripts.size(); i++) {
            labels[i + 1] = scriptLabel(scripts.get(i));
        }
        final Set<String> saved = new AppSettings(this).getChannelFilterScripts();
        final boolean[] checked = new boolean[labels.length];
        checked[0] = saved.isEmpty();
        for (int i = 0; i < scripts.size(); i++) {
            checked[i + 1] = saved.contains(scripts.get(i).name());
        }
        showMultiChoiceFilterDialog(
                getString(R.string.channel_filter_view_title),
                labels,
                checked,
                selected -> {
                    final Set<String> result = new HashSet<>();
                    for (final int index : selected) {
                        if (index == 0) {
                            continue;
                        }
                        result.add(scripts.get(index - 1).name());
                    }
                    new AppSettings(this).setChannelFilterScripts(result);
                    applyFilterAndSubmit();
                });
    }

    private void showServerFilterDialog() {
        final List<String> domains = new ArrayList<>(currentAccountDomains());
        final String[] labels = new String[domains.size() + 1];
        labels[0] = getString(R.string.channel_filter_any);
        for (int i = 0; i < domains.size(); i++) {
            labels[i + 1] = domains.get(i);
        }
        final Set<String> saved = new HashSet<>(new AppSettings(this).getChannelFilterServers());
        saved.retainAll(domains);
        final boolean[] checked = new boolean[labels.length];
        checked[0] = saved.isEmpty();
        for (int i = 0; i < domains.size(); i++) {
            checked[i + 1] = saved.contains(domains.get(i));
        }
        showMultiChoiceFilterDialog(
                getString(R.string.channel_filter_show_title),
                labels,
                checked,
                selected -> {
                    final Set<String> result = new HashSet<>();
                    for (final int index : selected) {
                        if (index == 0) {
                            continue;
                        }
                        result.add(domains.get(index - 1));
                    }
                    new AppSettings(this).setChannelFilterServers(result);
                    if (xmppConnectionServiceBound) {
                        onBackendConnected();
                    }
                });
    }

    private void showParticipantsFilterDialog() {
        final AppSettings appSettings = new AppSettings(this);
        final DialogChannelParticipantsFilterBinding binding =
                DataBindingUtil.inflate(
                        getLayoutInflater(),
                        R.layout.dialog_channel_participants_filter,
                        null,
                        false);
        final int min = appSettings.getChannelFilterMinUsers();
        final int max = appSettings.getChannelFilterMaxUsers();
        if (min > 0) {
            binding.from.setText(String.valueOf(min));
        }
        if (max > 0) {
            binding.to.setText(String.valueOf(max));
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.channel_filter_participants_title)
                .setView(binding.getRoot())
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(
                        R.string.ok,
                        (dialog, which) -> {
                            final int from = parseOrZero(binding.from.getText());
                            final int to = parseOrZero(binding.to.getText());
                            if (to > 0 && from > to) {
                                appSettings.setChannelFilterUserRange(to, from);
                            } else {
                                appSettings.setChannelFilterUserRange(from, to);
                            }
                            applyFilterAndSubmit();
                        })
                .show();
    }

    private static int parseOrZero(final CharSequence text) {
        try {
            return text == null || text.length() == 0 ? 0 : Integer.parseInt(text.toString());
        } catch (final NumberFormatException e) {
            return 0;
        }
    }

    private String scriptLabel(final Script script) {
        switch (script) {
            case LATIN:
                return getString(R.string.channel_filter_script_latin);
            case CYRILLIC:
                return getString(R.string.channel_filter_script_cyrillic);
            case GREEK:
                return getString(R.string.channel_filter_script_greek);
            case ARABIC:
                return getString(R.string.channel_filter_script_arabic);
            case HEBREW:
                return getString(R.string.channel_filter_script_hebrew);
            case INDIC:
                return getString(R.string.channel_filter_script_indic);
            case THAI:
                return getString(R.string.channel_filter_script_thai);
            case CHINESE:
                return getString(R.string.channel_filter_script_chinese);
            case JAPANESE:
                return getString(R.string.channel_filter_script_japanese);
            case KOREAN:
                return getString(R.string.channel_filter_script_korean);
            default:
                return getString(R.string.channel_filter_script_other);
        }
    }

    private void showMultiChoiceFilterDialog(
            final String title,
            final String[] labels,
            final boolean[] initialChecked,
            final Consumer<List<Integer>> onOk) {
        final boolean[] state = initialChecked.clone();
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMultiChoiceItems(
                        labels,
                        state,
                        (dialog, which, isChecked) -> {
                            final AlertDialog alertDialog = (AlertDialog) dialog;
                            if (which == 0) {
                                if (isChecked) {
                                    for (int i = 1; i < state.length; i++) {
                                        state[i] = false;
                                        alertDialog.getListView().setItemChecked(i, false);
                                    }
                                }
                            } else if (isChecked) {
                                state[0] = false;
                                alertDialog.getListView().setItemChecked(0, false);
                            }
                        })
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(
                        R.string.ok,
                        (dialog, which) -> {
                            final List<Integer> selected = new ArrayList<>();
                            for (int i = 0; i < state.length; i++) {
                                if (state[i]) {
                                    selected.add(i);
                                }
                            }
                            onOk.accept(selected);
                        })
                .show();
    }

    @Override
    public void onChannelSearchResultLongClick(final Room room, final View anchor) {
        final PopupMenu popup = new PopupMenu(this, anchor);
        getMenuInflater().inflate(R.menu.channel_item_context, popup.getMenu());
        popup.setOnMenuItemClickListener(item -> onChannelItemMenuSelected(room, item));
        ListRowMenu.show(popup);
    }

    private boolean onChannelItemMenuSelected(final Room room, @NonNull final MenuItem item) {
        final int itemId = item.getItemId();
        if (itemId == R.id.share_with) {
            StartConversationActivity.shareAsChannel(this, room.address);
            return true;
        } else if (itemId == R.id.open_join_dialog) {
            new AccountPickerDialog.Enabled(this)
                    .pick(account -> joinChannelSearchResult(account, room));
            return true;
        } else {
            return false;
        }
    }

    public void joinChannelSearchResult(final Account account, final Room result) {
        final Conversation conversation =
                xmppConnectionService.findOrCreateConversation(
                        account, result.getRoom(), true, true, true);
        account.getXmppConnection()
                .getManager(BookmarkManager.class)
                .ensureBookmarkIsAutoJoin(conversation);
        switchToConversation(conversation);
    }
}
