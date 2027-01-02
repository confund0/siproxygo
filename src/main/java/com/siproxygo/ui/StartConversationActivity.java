package com.siproxygo.ui;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.util.Pair;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.collect.ImmutableList;
import de.gultsch.common.MiniUri;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.databinding.ActivityStartConversationBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.ListItem;
import com.siproxygo.services.QuickConversationsService;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.services.XmppConnectionService.OnRosterUpdate;
import com.siproxygo.ui.adapter.ListItemAdapter;
import com.siproxygo.ui.interfaces.OnBackendConnected;
import com.siproxygo.ui.util.ChatListFilter;
import com.siproxygo.ui.util.JidDialog;
import com.siproxygo.ui.util.ListRowMenu;
import com.siproxygo.ui.util.MenuDoubleTabUtil;
import com.siproxygo.ui.util.PendingItem;
import com.siproxygo.ui.util.SoftKeyboardUtils;
import com.siproxygo.ui.widget.SwipeRefreshListFragment;
import com.siproxygo.utils.AccountUtils;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.OnUpdateBlocklist;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.BlockingManager;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.DynamicTag;
import com.siproxygo.android.model.ImmutableBookmark;
import com.siproxygo.android.xmpp.model.stanza.Presence;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

public class StartConversationActivity extends XmppActivity
        implements XmppConnectionService.OnConversationUpdate,
                OnRosterUpdate,
                OnUpdateBlocklist,
                SwipeRefreshLayout.OnRefreshListener {

    public static final String EXTRA_INVITE_URI = "com.siproxygo.invite_uri";

    public static final String EXTRA_LIST = "com.siproxygo.list";

    public static final String EXTRA_UNFOLD_ACCOUNT = "com.siproxygo.unfold_account";

    public static final String LIST_CONTACTS = "contacts";
    public static final String LIST_GROUPS = "groups";
    public static final String LIST_CHANNELS = "channels";

    private final int REQUEST_SYNC_CONTACTS = 0x28cf;
    private final PendingItem<Intent> pendingViewIntent = new PendingItem<>();
    private final PendingItem<String> mInitialSearchValue = new PendingItem<>();
    private final AtomicBoolean oneShotKeyboardSuppress = new AtomicBoolean();
    public int conference_context_id;
    public int contact_context_id;
    private ListPagerAdapter mListPagerAdapter;
    private String mList = LIST_CONTACTS;
    @Nullable private String mUnfoldAccountUuid;
    private final List<ListItem> contacts = new ArrayList<>();
    private ListItemAdapter mContactsAdapter;
    private final List<ListItem> conferences = new ArrayList<>();
    private ListItemAdapter mConferenceAdapter;
    private final ArrayList<String> mActivatedAccounts = new ArrayList<>();
    private EditText mSearchEditText;
    private final AtomicBoolean mRequestedContactsPermission = new AtomicBoolean(false);
    private boolean mHideOfflineContacts = false;
    private boolean createdByViewIntent = false;
    private final MenuItem.OnActionExpandListener mOnActionExpandListener =
            new MenuItem.OnActionExpandListener() {

                @Override
                public boolean onMenuItemActionExpand(@NonNull final MenuItem item) {
                    mSearchEditText.post(() -> {
                        updateSearchViewHint();
                        mSearchEditText.requestFocus();
                        if (oneShotKeyboardSuppress.compareAndSet(true, false)) {
                            return;
                        }
                        InputMethodManager imm =
                                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                        if (imm != null) {
                            imm.showSoftInput(mSearchEditText, InputMethodManager.SHOW_IMPLICIT);
                        }
                    });
                    return true;
                }

                @Override
                public boolean onMenuItemActionCollapse(@NonNull final MenuItem item) {
                    SoftKeyboardUtils.hideSoftKeyboard(StartConversationActivity.this);
                    mSearchEditText.setText("");
                    filter(null);
                    return true;
                }
            };
    private MenuItem mMenuSearchView;
    private final Consumer<DynamicTag> mOnTagClickedListener =
            new Consumer<>() {
                @Override
                public void accept(DynamicTag dynamicTag) {
                    final var searchView = mMenuSearchView;
                    if (searchView == null) {
                        return;
                    }
                    if (dynamicTag instanceof DynamicTag.RosterGroup(String name)) {
                        mMenuSearchView.expandActionView();
                        mSearchEditText.setText("");
                        mSearchEditText.append(name);
                        filter(name);
                    }
                }
            };
    private Pair<Integer, Intent> mPostponedActivityResult;
    private ActivityStartConversationBinding binding;
    private final TextView.OnEditorActionListener mSearchDone =
            new TextView.OnEditorActionListener() {
                @Override
                public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                    int pos = binding.startConversationViewPager.getCurrentItem();
                    if (pos == 0) {
                        if (contacts.size() == 1) {
                            openConversationForContact((Contact) contacts.get(0));
                            return true;
                        } else if (contacts.isEmpty() && conferences.size() == 1) {
                            openConversationsForBookmark((Bookmark) conferences.get(0));
                            return true;
                        }
                    } else {
                        if (conferences.size() == 1) {
                            openConversationsForBookmark((Bookmark) conferences.get(0));
                            return true;
                        } else if (conferences.isEmpty() && contacts.size() == 1) {
                            openConversationForContact((Contact) contacts.get(0));
                            return true;
                        }
                    }
                    SoftKeyboardUtils.hideSoftKeyboard(StartConversationActivity.this);
                    mListPagerAdapter.requestFocus(pos);
                    return true;
                }
            };

    public static void launch(Context context) {
        launch(context, LIST_CONTACTS);
    }

    public static void launchGroups(Context context) {
        launch(context, LIST_GROUPS);
    }

    public static void launchChannels(Context context) {
        launch(context, LIST_CHANNELS);
    }

    private static void launch(Context context, String list) {
        launch(context, list, null);
    }

    public static void launch(Context context, String list, @Nullable Account unfoldAccount) {
        final Intent intent = new Intent(context, StartConversationActivity.class);
        intent.putExtra(EXTRA_LIST, list);
        if (unfoldAccount != null) {
            intent.putExtra(EXTRA_UNFOLD_ACCOUNT, unfoldAccount.getUuid());
        }
        context.startActivity(intent);
    }

    private static String normalizeList(@Nullable final String value) {
        if (LIST_GROUPS.equals(value) || LIST_CHANNELS.equals(value)) {
            return value;
        }
        return LIST_CONTACTS;
    }

    private static Intent createLauncherIntent(Context context) {
        final Intent intent = new Intent(context, StartConversationActivity.class);
        intent.setAction(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        return intent;
    }

    private static boolean isViewIntent(final Intent i) {
        return i != null
                && (Intent.ACTION_VIEW.equals(i.getAction())
                        || Intent.ACTION_SENDTO.equals(i.getAction())
                        || i.hasExtra(EXTRA_INVITE_URI));
    }

    protected void hideToast() {
        if (mToast != null) {
            mToast.cancel();
        }
    }

    protected void replaceToast(String msg) {
        hideToast();
        mToast = Toast.makeText(this, msg, Toast.LENGTH_LONG);
        mToast.show();
    }

    @Override
    public void onRosterUpdate() {
        this.refreshUi();
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_start_conversation);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        setSupportActionBar(binding.toolbar);
        configureActionBar(getSupportActionBar());

        this.mList = normalizeList(getIntent().getStringExtra(EXTRA_LIST));
        this.mUnfoldAccountUuid = getIntent().getStringExtra(EXTRA_UNFOLD_ACCOUNT);

        binding.tabLayout.setupWithViewPager(binding.startConversationViewPager);
        binding.startConversationViewPager.addOnPageChangeListener(
                new ViewPager.SimpleOnPageChangeListener() {
                    @Override
                    public void onPageSelected(int position) {
                        updateSearchViewHint();
                    }
                });
        mListPagerAdapter = new ListPagerAdapter(getSupportFragmentManager());
        binding.startConversationViewPager.setAdapter(mListPagerAdapter);
        binding.startConversationViewPager.setCurrentItem(
                LIST_CONTACTS.equals(mList) ? 0 : 1, false);
        binding.startConversationViewPager.setSwipeEnabled(false);

        mConferenceAdapter = new ListItemAdapter(this, conferences, this.mOnTagClickedListener);
        mContactsAdapter = new ListItemAdapter(this, contacts, this.mOnTagClickedListener);

        final SharedPreferences preferences = getPreferences();

        this.mHideOfflineContacts = preferences.getBoolean("hide_offline", false);

        final boolean startSearching =
                preferences.getBoolean(
                        "start_searching", getResources().getBoolean(R.bool.start_searching));

        final Intent intent;
        if (savedInstanceState == null) {
            intent = getIntent();
        } else {
            createdByViewIntent = savedInstanceState.getBoolean("created_by_view_intent", false);
            final String search = savedInstanceState.getString("search");
            if (search != null) {
                mInitialSearchValue.push(search);
            }
            intent = savedInstanceState.getParcelable("intent");
        }

        if (isViewIntent(intent)) {
            pendingViewIntent.push(intent);
            createdByViewIntent = true;
            setIntent(createLauncherIntent(this));
        } else if (startSearching && mInitialSearchValue.peek() == null) {
            mInitialSearchValue.push("");
        }
        mRequestedContactsPermission.set(
                savedInstanceState != null
                        && savedInstanceState.getBoolean("requested_contacts_permission", false));
        updateForList();
    }

    private void updateForList() {
        if (LIST_GROUPS.equals(mList)) {
            setTitle(R.string.show_filter_groups);
            binding.fab.setOnClickListener(
                    view ->
                            showCreatePrivateGroupChatDialog(
                                    AccountUtils.getEnabledAccounts(xmppConnectionService)));
        } else if (LIST_CHANNELS.equals(mList)) {
            setTitle(R.string.show_filter_channels);
            binding.fab.setOnClickListener(view -> showNewChatDialog(NewChatDialog.Mode.CHANNEL));
        } else {
            setTitle(R.string.contacts);
            binding.fab.setOnClickListener(view -> showNewChatDialog());
        }
        invalidateOptionsMenu();
    }

    private void showNewChatDialog() {
        if (!xmppConnectionServiceBound) {
            return;
        }
        NewChatDialog.newInstance(AccountUtils.getEnabledAccounts(xmppConnectionService), null, null, false)
                .show(getSupportFragmentManager(), "new_chat");
    }

    private void showNewChatDialog(final NewChatDialog.Mode mode) {
        if (!xmppConnectionServiceBound) {
            return;
        }
        NewChatDialog.newInstance(AccountUtils.getEnabledAccounts(xmppConnectionService), mode)
                .show(getSupportFragmentManager(), "new_chat");
    }

    public static boolean isValidJid(final String input) {
        try {
            final Jid jid = Jid.ofUserInput(input);
            return !jid.isDomainJid();
        } catch (final IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public void onSaveInstanceState(Bundle savedInstanceState) {
        Intent pendingIntent = pendingViewIntent.peek();
        savedInstanceState.putParcelable(
                "intent", pendingIntent != null ? pendingIntent : getIntent());
        savedInstanceState.putBoolean(
                "requested_contacts_permission", mRequestedContactsPermission.get());
        savedInstanceState.putBoolean("created_by_view_intent", createdByViewIntent);
        if (mMenuSearchView != null && mMenuSearchView.isActionViewExpanded()) {
            savedInstanceState.putString(
                    "search",
                    mSearchEditText != null ? mSearchEditText.getText().toString() : null);
        }
        super.onSaveInstanceState(savedInstanceState);
    }

    @Override
    public void onStart() {
        super.onStart();
        mConferenceAdapter.refreshSettings();
        mContactsAdapter.refreshSettings();
        if (pendingViewIntent.peek() == null) {
            if (askForContactsPermissions()) {
                return;
            }
            requestNotificationPermissionIfNeeded();
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[] {Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_POST_NOTIFICATION);
        }
    }

    @Override
    public void onNewIntent(final Intent intent) {
        super.onNewIntent(intent);
        if (intent.hasExtra(EXTRA_LIST)) {
            this.mList = normalizeList(intent.getStringExtra(EXTRA_LIST));
            this.mUnfoldAccountUuid = intent.getStringExtra(EXTRA_UNFOLD_ACCOUNT);
            binding.startConversationViewPager.setCurrentItem(
                    LIST_CONTACTS.equals(mList) ? 0 : 1, false);
            updateForList();
            refreshUi();
        }
        if (xmppConnectionServiceBound) {
            processViewIntent(intent);
        } else {
            pendingViewIntent.push(intent);
        }
        setIntent(createLauncherIntent(this));
    }

    protected void openConversationForContact(Contact contact) {
        Conversation conversation =
                xmppConnectionService.findOrCreateConversation(
                        contact.getAccount(), contact.getAddress(), false, true);
        SoftKeyboardUtils.hideSoftKeyboard(this);
        switchToConversation(conversation);
    }

    protected void shareBookmarkUri() {
        shareBookmarkUri(conference_context_id);
    }

    protected void shareBookmarkUri(int position) {
        Bookmark bookmark = (Bookmark) conferences.get(position);
        shareAsChannel(this, bookmark.getAddress().asBareJid().toString());
    }

    public static void shareAsChannel(final Context context, final String address) {
        Intent shareIntent = new Intent();
        shareIntent.setAction(Intent.ACTION_SEND);
        shareIntent.putExtra(Intent.EXTRA_TEXT, "xmpp:" + address + "?join");
        shareIntent.setType("text/plain");
        try {
            context.startActivity(
                    Intent.createChooser(shareIntent, context.getText(R.string.share_uri_with)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_application_to_share_uri, Toast.LENGTH_SHORT)
                    .show();
        }
    }

    protected void openDetailsForContact() {
        int position = contact_context_id;
        Contact contact = (Contact) contacts.get(position);
        switchToContactDetails(contact);
    }

    protected void copyContextAddress() {
        final ListItem item =
                LIST_CONTACTS.equals(mList)
                        ? contacts.get(contact_context_id)
                        : conferences.get(conference_context_id);
        copyAddress(item.getAddress().asBareJid().toString());
    }

    protected void discoContextAddress() {
        final Account account;
        final String address;
        if (LIST_CONTACTS.equals(mList)) {
            final Contact contact = (Contact) contacts.get(contact_context_id);
            account = contact.getAccount();
            address = contact.getAddress().asBareJid().toString();
        } else {
            final Bookmark bookmark = (Bookmark) conferences.get(conference_context_id);
            account = bookmark.getAccount();
            address = bookmark.getAddress().asBareJid().toString();
        }
        DiscoDialog.show(this, account, address, "");
    }

    protected void showQrForContact() {
        int position = contact_context_id;
        Contact contact = (Contact) contacts.get(position);
        final var uri = new MiniUri.Xmpp(contact.getAddress());
        showQrCode(uri);
    }

    protected void toggleContactBlock() {
        final int position = contact_context_id;
        BlockContactDialog.show(this, (Contact) contacts.get(position));
    }

    protected void deleteContact() {
        final int position = contact_context_id;
        final Contact contact = (Contact) contacts.get(position);
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setNegativeButton(R.string.cancel, null);
        builder.setTitle(R.string.action_delete_contact);
        builder.setMessage(
                JidDialog.style(
                        this, R.string.remove_contact_text, contact.getAddress().toString()));
        builder.setPositiveButton(
                R.string.delete,
                (dialog, which) -> {
                    xmppConnectionService.deleteContactOnServer(contact);
                    filter(mSearchEditText.getText().toString());
                });
        builder.create().show();
    }

    protected void deleteConference() {
        final int position = conference_context_id;
        final Bookmark bookmark = (Bookmark) conferences.get(position);
        final var conversation = xmppConnectionService.find(bookmark);
        final boolean hasConversation = conversation != null;
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setNegativeButton(R.string.cancel, null);
        builder.setTitle(R.string.delete_bookmark);
        if (hasConversation) {
            builder.setMessage(
                    JidDialog.style(
                            this,
                            R.string.remove_bookmark_and_close,
                            bookmark.getAddress().toString()));
        } else {
            builder.setMessage(
                    JidDialog.style(
                            this, R.string.remove_bookmark, bookmark.getAddress().toString()));
        }
        builder.setPositiveButton(
                hasConversation ? R.string.delete_and_close : R.string.delete,
                (dialog, which) -> {
                    final Account account = bookmark.getAccount();
                    xmppConnectionService.deleteBookmark(account, bookmark);
                    if (conversation != null) {
                        xmppConnectionService.archiveConversation(conversation);
                    }
                    filter(mSearchEditText.getText().toString());
                });
        builder.create().show();
    }

    protected void switchToConversation(Contact contact) {
        Conversation conversation =
                xmppConnectionService.findOrCreateConversation(
                        contact.getAccount(), contact.getAddress(), false, true);
        switchToConversation(conversation);
    }

    @Override
    public void invalidateOptionsMenu() {
        boolean isExpanded = mMenuSearchView != null && mMenuSearchView.isActionViewExpanded();
        String text = mSearchEditText != null ? mSearchEditText.getText().toString() : "";
        if (isExpanded) {
            mInitialSearchValue.push(text);
            oneShotKeyboardSuppress.set(true);
        }
        super.invalidateOptionsMenu();
    }

    private void updateSearchViewHint() {
        if (binding == null || mSearchEditText == null) {
            return;
        }
        final int hint =
                LIST_CONTACTS.equals(mList)
                        ? R.string.search_contacts
                        : LIST_CHANNELS.equals(mList)
                                ? R.string.search_channels
                                : R.string.search_group_chats;
        mSearchEditText.setHint(hint);
        mSearchEditText.setContentDescription(getString(hint));
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.start_conversation, menu);
        final MenuItem menuHideOffline = menu.findItem(R.id.action_hide_offline);
        if (!LIST_CONTACTS.equals(mList)) {
            menuHideOffline.setVisible(false);
        } else {
            menuHideOffline.setVisible(true);
            menuHideOffline.setChecked(this.mHideOfflineContacts);
        }
        menu.findItem(R.id.action_discover_channels).setVisible(LIST_CHANNELS.equals(mList));
        final AppSettings appSettings = new AppSettings(this);
        final int accountCount =
                xmppConnectionServiceBound ? xmppConnectionService.getAccounts().size() : 0;
        menu.findItem(
                        appSettings.isGroupByAccount()
                                ? R.id.view_group_by_account
                                : R.id.view_classic)
                .setChecked(true);
        menu.findItem(R.id.view_show_account)
                .setChecked(appSettings.isShowConversationAccountMark(accountCount));
        mMenuSearchView = menu.findItem(R.id.action_search);
        mMenuSearchView.setOnActionExpandListener(mOnActionExpandListener);
        View mSearchView = mMenuSearchView.getActionView();
        mSearchEditText = mSearchView.findViewById(R.id.search_field);
        mSearchEditText.addTextChangedListener(new TextChangeListener(this::filter));
        mSearchEditText.setOnEditorActionListener(mSearchDone);
        String initialSearchValue = mInitialSearchValue.pop();
        if (initialSearchValue != null) {
            mMenuSearchView.expandActionView();
            mSearchEditText.append(initialSearchValue);
            filter(initialSearchValue);
        }
        updateSearchViewHint();
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (MenuDoubleTabUtil.shouldIgnoreTap()) {
            return false;
        }
        final int itemId = item.getItemId();
        if (itemId == android.R.id.home) {
            finish();
            return true;
        } else if (itemId == R.id.action_discover_channels) {
            startActivity(new Intent(this, ChannelDiscoveryActivity.class));
            return true;
        } else if (itemId == R.id.action_hide_offline) {
            mHideOfflineContacts = !item.isChecked();
            getPreferences().edit().putBoolean("hide_offline", mHideOfflineContacts).apply();
            if (mSearchEditText != null) {
                filter(mSearchEditText.getText().toString());
            }
            invalidateOptionsMenu();
            return true;
        } else if (itemId == R.id.view_classic || itemId == R.id.view_group_by_account) {
            new AppSettings(this).setGroupByAccount(itemId == R.id.view_group_by_account);
            item.setChecked(true);
            if (mSearchEditText != null) {
                filter(mSearchEditText.getText().toString());
            }
            return true;
        } else if (itemId == R.id.view_show_account) {
            final boolean checked = !item.isChecked();
            item.setChecked(checked);
            new AppSettings(this).setShowConversationAccountMark(checked);
            if (mSearchEditText != null) {
                filter(mSearchEditText.getText().toString());
            }
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_SEARCH && !event.isLongPress()) {
            openSearch();
            return true;
        }
        int c = event.getUnicodeChar();
        if (c > 32) {
            if (mSearchEditText != null && !mSearchEditText.isFocused()) {
                openSearch();
                mSearchEditText.append(Character.toString((char) c));
                return true;
            }
        }
        return super.onKeyUp(keyCode, event);
    }

    private void openSearch() {
        if (mMenuSearchView != null) {
            mMenuSearchView.expandActionView();
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent intent) {
        if (resultCode == RESULT_OK) {
            if (xmppConnectionServiceBound) {
                this.mPostponedActivityResult = null;
            } else {
                this.mPostponedActivityResult = new Pair<>(requestCode, intent);
            }
        }
        super.onActivityResult(requestCode, resultCode, intent);
    }

    private boolean askForContactsPermissions() {
        if (!QuickConversationsService.isContactListIntegration(this)) {
            return false;
        }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (mRequestedContactsPermission.compareAndSet(false, true)) {
            final ImmutableList.Builder<String> permissionBuilder = new ImmutableList.Builder<>();
            permissionBuilder.add(Manifest.permission.READ_CONTACTS);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionBuilder.add(Manifest.permission.POST_NOTIFICATIONS);
            }
            final String[] permission = permissionBuilder.build().toArray(new String[0]);
            if (shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
                final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
                final AtomicBoolean requestPermission = new AtomicBoolean(false);
                builder.setTitle(R.string.sync_with_contacts);
                builder.setMessage(
                        getString(R.string.sync_with_contacts_long, getString(R.string.app_name)));
                builder.setPositiveButton(
                        R.string.next,
                        (dialog, which) -> {
                            if (requestPermission.compareAndSet(false, true)) {
                                requestPermissions(permission, REQUEST_SYNC_CONTACTS);
                            }
                        });
                builder.setOnDismissListener(dialog -> {
                    if (requestPermission.compareAndSet(false, true)) {
                        requestPermissions(permission, REQUEST_SYNC_CONTACTS);
                    }
                });
                builder.setCancelable(false);
                final AlertDialog dialog = builder.create();
                dialog.setCanceledOnTouchOutside(false);
                dialog.setOnShowListener(dialogInterface -> {
                    final TextView tv = dialog.findViewById(android.R.id.message);
                    if (tv != null) {
                        tv.setMovementMethod(LinkMovementMethod.getInstance());
                    }
                });
                dialog.show();
            } else {
                requestPermissions(permission, REQUEST_SYNC_CONTACTS);
            }
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length > 0)
            if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (requestCode == REQUEST_SYNC_CONTACTS && xmppConnectionServiceBound) {
                    xmppConnectionService.loadPhoneContacts();
                    xmppConnectionService.startContactObserver();
                }
            }
    }

    private void configureHomeButton() {
        final ActionBar actionBar = getSupportActionBar();
        if (actionBar == null) {
            return;
        }
        boolean openConversations = !createdByViewIntent;
        actionBar.setDisplayHomeAsUpEnabled(!isTaskRoot());
    }

    @Override
    protected void onBackendConnected() {
        if (QuickConversationsService.isContactListIntegration(this)
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                        || checkSelfPermission(Manifest.permission.READ_CONTACTS)
                                == PackageManager.PERMISSION_GRANTED)) {
            xmppConnectionService.getQuickConversationsService().considerSyncBackground(false);
        }
        if (mPostponedActivityResult != null) {
            onActivityResult(
                    mPostponedActivityResult.first, RESULT_OK, mPostponedActivityResult.second);
            this.mPostponedActivityResult = null;
        }
        this.mActivatedAccounts.clear();
        this.mActivatedAccounts.addAll(AccountUtils.getEnabledAccounts(xmppConnectionService));
        configureHomeButton();
        Intent intent = pendingViewIntent.pop();
        if (intent != null && processViewIntent(intent)) {
            filter(null);
        } else {
            if (mSearchEditText != null) {
                filter(mSearchEditText.getText().toString());
            } else {
                filter(null);
            }
        }
        final var fragment = getSupportFragmentManager().findFragmentByTag(FRAGMENT_TAG_DIALOG);
        if (fragment instanceof OnBackendConnected callback) {
            Log.d(Config.LOGTAG, "calling on backend connected on dialog");
            callback.onBackendConnected();
        }
    }

    protected boolean processViewIntent(@NonNull Intent intent) {
        if (!isViewIntent(intent)) {
            return false;
        }
        final String invite = intent.getStringExtra(EXTRA_INVITE_URI);
        final var data = intent.getData();
        final String input = invite != null ? invite : data == null ? null : data.toString();
        if (input == null) {
            return false;
        }
        startActivity(
                ConversationsActivity.newChatIntent(
                        this, input, intent.getStringExtra(EXTRA_ACCOUNT)));
        finish();
        return true;
    }

    protected void filter(final String needle) {
        if (xmppConnectionServiceBound) {
            this.filterContacts(needle);
            this.filterConferences(needle);
        }
    }

    protected void filterContacts(final String needle) {
        this.contacts.clear();
        final List<Account> accounts = xmppConnectionService.getAccounts();
        final List<Account> enabledAccounts = new ArrayList<>();
        final var showOffline = !this.mHideOfflineContacts;
        for (final Account account : accounts) {
            if (account.isEnabled()) {
                enabledAccounts.add(account);
                for (final Contact contact : contactsOf(account.getRoster().getContacts(), showOffline)) {
                    if (contact.match(needle)) {
                        this.contacts.add(contact);
                    }
                }
            }
        }
        Collections.sort(this.contacts);
        applyListViewPreferences(mContactsAdapter, enabledAccounts);
        mContactsAdapter.notifyDataSetChanged();
    }

    public static List<Contact> contactsOf(
            final List<Contact> rosterContacts, final boolean showOffline) {
        final List<Contact> result = new ArrayList<>();
        for (final Contact contact : rosterContacts) {
            final Presence.Availability s = contact.getShownStatus();
            if (contact.showInContactList()
                    && (showOffline || s.compareTo(Presence.Availability.OFFLINE) < 0)) {
                result.add(contact);
            }
        }
        return result;
    }

    protected void filterConferences(final String needle) {
        this.conferences.clear();
        final String kindFilter =
                LIST_GROUPS.equals(mList)
                        ? ChatListFilter.GROUPS
                        : LIST_CHANNELS.equals(mList) ? ChatListFilter.CHANNELS : null;
        final List<Account> enabledAccounts = new ArrayList<>();
        for (final Account account : xmppConnectionService.getAccounts()) {
            if (account.isEnabled()) {
                enabledAccounts.add(account);
                final var connection = account.getXmppConnection();
                if (connection == null) {
                    continue;
                }
                final var bookmarks = connection.getManager(BookmarkManager.class).getBookmarks();
                for (final Bookmark bookmark :
                        bookmarksOf(bookmarks, kindFilter, xmppConnectionService::find)) {
                    if (bookmark.match(needle)) {
                        this.conferences.add(bookmark);
                    }
                }
            }
        }
        Collections.sort(this.conferences);
        applyListViewPreferences(mConferenceAdapter, enabledAccounts);
        mConferenceAdapter.notifyDataSetChanged();
    }

    public static List<Bookmark> bookmarksOf(
            final Collection<Bookmark> bookmarks,
            @Nullable final String kindFilter,
            final Function<Bookmark, Conversation> findConversation) {
        final List<Bookmark> result = new ArrayList<>();
        for (final Bookmark bookmark : bookmarks) {
            if (kindFilter != null
                    && !ChatListFilter.matchesBookmark(
                            findConversation.apply(bookmark), kindFilter)) {
                continue;
            }
            result.add(bookmark);
        }
        return result;
    }

    private void applyListViewPreferences(
            final ListItemAdapter adapter, final List<Account> enabledAccounts) {
        final AppSettings appSettings = new AppSettings(this);
        final boolean unfoldOneAccount = mUnfoldAccountUuid != null;
        adapter.setGroupByAccount(
                unfoldOneAccount || appSettings.isGroupByAccount(), enabledAccounts);
        adapter.setSoleUnfoldedAccount(unfoldOneAccount ? mUnfoldAccountUuid : null);
        adapter.setShowAccountMark(
                appSettings.isShowConversationAccountMark(enabledAccounts.size()));
    }

    @Override
    public void OnUpdateBlocklist(final Status status) {
        refreshUi();
    }

    @Override
    protected void refreshUiReal() {
        if (mSearchEditText != null) {
            filter(mSearchEditText.getText().toString());
        }
        configureHomeButton();
    }

    @Override
    public void onConversationUpdate() {
        refreshUi();
    }

    @Override
    public void onRefresh() {
        Log.d(Config.LOGTAG, "user requested to refresh");
    }

    public static class MyListFragment extends SwipeRefreshListFragment {
        private AdapterView.OnItemClickListener mOnItemClickListener;
        private int mResContextMenu;

        public void setContextMenu(final int res) {
            this.mResContextMenu = res;
        }

        @Override
        public void onListItemClick(
                final ListView l, final View v, final int position, final long id) {
            if (mOnItemClickListener != null) {
                mOnItemClickListener.onItemClick(l, v, position, id);
            }
        }

        public void setOnListItemClickListener(AdapterView.OnItemClickListener l) {
            this.mOnItemClickListener = l;
        }

        @Override
        public void onViewCreated(@NonNull final View view, final Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            getListView().setFastScrollEnabled(true);
            getListView().setDivider(null);
            getListView().setDividerHeight(0);
            getListView()
                    .setOnItemLongClickListener(
                            (parent, v, position, id) -> onRowLongClick(v, position));
        }

        private boolean onRowLongClick(final View v, final int position) {
            final StartConversationActivity activity = (StartConversationActivity) getActivity();
            if (activity == null) {
                return false;
            }
            final ListItem row = (ListItem) getListView().getAdapter().getItem(position);
            if (row == null) {
                return false;
            }
            final PopupMenu popup = new PopupMenu(activity, v);
            activity.getMenuInflater().inflate(mResContextMenu, popup.getMenu());
            populateRowMenu(activity, popup.getMenu(), row);
            popup.setOnMenuItemClickListener(item -> onRowMenuItemSelected(activity, item));
            return ListRowMenu.show(popup);
        }

        private void populateRowMenu(
                final StartConversationActivity activity, final Menu menu, final ListItem row) {
            menu.findItem(R.id.context_disco).setVisible(new AppSettings(activity).isDisco());
            if (mResContextMenu == R.menu.conference_context) {
                final Bookmark bookmark = (Bookmark) row;
                activity.conference_context_id = activity.conferences.indexOf(bookmark);
                final Conversation conversation = activity.xmppConnectionService.find(bookmark);
                final MenuItem share = menu.findItem(R.id.context_share_uri);
                final MenuItem delete = menu.findItem(R.id.context_delete_conference);
                if (conversation != null) {
                    delete.setTitle(R.string.delete_and_close);
                } else {
                    delete.setTitle(R.string.delete_bookmark);
                }
                share.setVisible(conversation == null || !conversation.isPrivateAndNonAnonymous());
            } else if (mResContextMenu == R.menu.contact_context) {
                final Contact contact = (Contact) row;
                activity.contact_context_id = activity.contacts.indexOf(contact);
                final MenuItem blockUnblockItem = menu.findItem(R.id.context_contact_block_unblock);
                final MenuItem showContactDetailsItem = menu.findItem(R.id.context_contact_details);
                final MenuItem deleteContactMenuItem = menu.findItem(R.id.context_delete_contact);
                if (contact.isSelf()) {
                    showContactDetailsItem.setVisible(false);
                }
                deleteContactMenuItem.setVisible(
                        contact.showInRoster()
                                && !contact.getOption(Contact.Options.SYNCED_VIA_OTHER));
                final XmppConnection xmpp = contact.getAccount().getXmppConnection();
                if (xmpp != null
                        && xmpp.getManager(BlockingManager.class).hasFeature()
                        && !contact.isSelf()) {
                    if (contact.isBlocked()) {
                        blockUnblockItem.setTitle(R.string.unblock_contact);
                    } else {
                        blockUnblockItem.setTitle(R.string.block_contact);
                    }
                } else {
                    blockUnblockItem.setVisible(false);
                }
            }
        }

        private boolean onRowMenuItemSelected(
                final StartConversationActivity activity, @NonNull final MenuItem item) {
            final int itemId = item.getItemId();
            if (itemId == R.id.context_contact_details) {
                activity.openDetailsForContact();
                return true;
            } else if (itemId == R.id.context_copy_address) {
                activity.copyContextAddress();
                return true;
            } else if (itemId == R.id.context_disco) {
                activity.discoContextAddress();
                return true;
            } else if (itemId == R.id.context_show_qr) {
                activity.showQrForContact();
                return true;
            } else if (itemId == R.id.context_contact_block_unblock) {
                activity.toggleContactBlock();
                return true;
            } else if (itemId == R.id.context_delete_contact) {
                activity.deleteContact();
                return true;
            } else if (itemId == R.id.context_share_uri) {
                activity.shareBookmarkUri();
                return true;
            } else if (itemId == R.id.context_delete_conference) {
                activity.deleteConference();
                return true;
            } else {
                return false;
            }
        }
    }

    public class ListPagerAdapter extends PagerAdapter {
        private final FragmentManager fragmentManager;
        private final MyListFragment[] fragments;

        ListPagerAdapter(FragmentManager fm) {
            fragmentManager = fm;
            fragments = new MyListFragment[2];
        }

        public void requestFocus(int pos) {
            if (fragments.length > pos) {
                fragments[pos].getListView().requestFocus();
            }
        }

        @Override
        public void destroyItem(
                @NonNull ViewGroup container, int position, @NonNull Object object) {
            FragmentTransaction trans = fragmentManager.beginTransaction();
            trans.remove(fragments[position]);
            trans.commit();
            fragments[position] = null;
        }

        @NonNull
        @Override
        public Fragment instantiateItem(@NonNull ViewGroup container, int position) {
            final Fragment fragment = getItem(position);
            final FragmentTransaction trans = fragmentManager.beginTransaction();
            trans.add(container.getId(), fragment, "fragment:" + position);
            try {
                trans.commit();
            } catch (IllegalStateException e) {
            }
            return fragment;
        }

        @Override
        public int getCount() {
            return fragments.length;
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object fragment) {
            return ((Fragment) fragment).getView() == view;
        }

        @Nullable
        @Override
        public CharSequence getPageTitle(int position) {
            switch (position) {
                case 0:
                    return getResources().getString(R.string.contacts);
                case 1:
                    return getResources().getString(R.string.group_chats);
                default:
                    return super.getPageTitle(position);
            }
        }

        Fragment getItem(int position) {
            if (fragments[position] == null) {
                final MyListFragment listFragment = new MyListFragment();
                if (position == 1) {
                    listFragment.setListAdapter(mConferenceAdapter);
                    listFragment.setContextMenu(R.menu.conference_context);
                    listFragment.setOnListItemClickListener(
                            (arg0, arg1, p, arg3) -> {
                                final var item = mConferenceAdapter.getItem(p);
                                if (item instanceof Bookmark bookmark) {
                                    openConversationsForBookmark(bookmark);
                                }
                            });
                } else {
                    listFragment.setListAdapter(mContactsAdapter);
                    listFragment.setContextMenu(R.menu.contact_context);
                    listFragment.setOnListItemClickListener(
                            (arg0, arg1, p, arg3) -> {
                                final var item = mContactsAdapter.getItem(p);
                                if (item instanceof Contact contact) {
                                    openConversationForContact(contact);
                                }
                            });
                }
                fragments[position] = listFragment;
            }
            return fragments[position];
        }
    }

    public static void addInviteUri(final Intent to, final BaseActivity activity) {
        final var source = activity.getIntent();
        if (source == null || !source.hasExtra(EXTRA_INVITE_URI)) {
            return;
        }
        final var uri = MiniUri.getXmppUriOrNull(source.getStringExtra(EXTRA_INVITE_URI));
        if (uri == null) {
            return;
        }
        Log.d(Config.LOGTAG, "dragging on invite uri: " + uri.asUri());
        to.putExtra(EXTRA_INVITE_URI, uri.asUri().toString());
    }

}
