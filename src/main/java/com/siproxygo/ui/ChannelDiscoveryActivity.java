package com.siproxygo.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.color.MaterialColors;
import com.siproxygo.R;
import com.siproxygo.databinding.ActivityChannelDiscoveryBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Room;
import com.siproxygo.services.ChannelDiscoveryService;
import com.siproxygo.ui.adapter.ChannelSearchResultAdapter;
import com.siproxygo.ui.util.PendingItem;
import com.siproxygo.ui.util.SoftKeyboardUtils;
import com.siproxygo.ui.widget.AccountPickerDialog;
import com.siproxygo.utils.AccountUtils;
import com.siproxygo.xmpp.manager.BookmarkManager;
import java.util.Collections;
import java.util.List;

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
        toggleLoadingScreen();
        xmppConnectionService.discoverChannels(query, this);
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
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.channel_discovery_activity, menu);
        AccountUtils.showHideMenuItems(menu);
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
                xmppConnectionService.discoverChannels(initialSearchValue, this);
            }
        }
        mSearchEditText.setOnEditorActionListener(this);
        mMenuSearchView.setOnActionExpandListener(this);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull final MenuItem item) {
        if (item.getItemId() == R.id.action_create_channel) {
            CreatePublicChannelDialog.newInstance(AccountUtils.getEnabledAccounts(xmppConnectionService))
                    .show(getSupportFragmentManager(), FRAGMENT_TAG_DIALOG);
            return true;
        }
        return super.onOptionsItemSelected(item);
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
        toggleLoadingScreen();
        xmppConnectionService.discoverChannels(null, this);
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
        toggleLoadingScreen();
        SoftKeyboardUtils.hideSoftKeyboard(this);
        xmppConnectionService.discoverChannels(v.getText().toString(), this);
        return true;
    }

    @Override
    public void onChannelSearchResultsFound(final List<Room> results) {
        runOnUiThread(() -> {
            adapter.submitList(results);
            binding.progressBar.setVisibility(View.GONE);
            if (results.isEmpty()) {
                binding.list.setBackground(
                        ContextCompat.getDrawable(this, R.drawable.background_no_results));
            } else {
                binding.list.setBackgroundColor(
                        MaterialColors.getColor(
                                binding.list, com.google.android.material.R.attr.colorSurface));
            }
        });
    }

    @Override
    public void onChannelSearchResult(final Room result) {
        final var accountPicker = new AccountPickerDialog.Enabled(this);
        accountPicker.pick(account -> joinChannelSearchResult(account, result));
    }

    @Override
    public boolean onContextItemSelected(@NonNull MenuItem item) {
        final Room room = adapter.getCurrent();
        if (room == null) {
            return false;
        }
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
