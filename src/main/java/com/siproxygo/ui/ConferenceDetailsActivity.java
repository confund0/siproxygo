package com.siproxygo.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayoutMediator;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableMap;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import de.gultsch.common.MiniUri;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.bisat.RoomForm;
import com.siproxygo.databinding.ActivityMucDetailsBinding;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.entities.MucOptions.User;
import com.siproxygo.services.XmppConnectionService.OnConversationUpdate;
import com.siproxygo.services.XmppConnectionService.OnMucRosterUpdate;
import com.siproxygo.ui.util.TabTitles;
import com.siproxygo.ui.util.MenuDoubleTabUtil;
import com.siproxygo.ui.util.MucDetailsContextMenuHelper;
import com.siproxygo.ui.util.SoftKeyboardUtils;
import com.siproxygo.utils.AccountUtils;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import java.util.Collections;
import java.util.Map;

public class ConferenceDetailsActivity extends XmppActivity
        implements OnConversationUpdate, OnMucRosterUpdate {
    public static final String ACTION_VIEW_MUC = "view_muc";

    private static final int BASIC_TAB = 0;
    private static final int PARTICIPANTS_TAB = 1;
    private static final int MEDIA_TAB = 2;
    private static final int CONFIG_TAB = 3;

    private Conversation mConversation;
    private ActivityMucDetailsBinding binding;
    private MenuItem searchMenuItem;
    private EditText participantsSearchField;
    private String uuid = null;
    private RoomDraft draft;
    private DraftHolder holder;
    private boolean fetchingForm;

    public static class DraftHolder extends ViewModel {
        RoomDraft draft;
        RoomForm form;
        boolean formFailed;
        MucOptions formOptions;
        int formVersion;
        boolean pushed;
    }

    public static void open(final Activity activity, final Conversation conversation) {
        Intent intent = new Intent(activity, ConferenceDetailsActivity.class);
        intent.setAction(ConferenceDetailsActivity.ACTION_VIEW_MUC);
        intent.putExtra("uuid", conversation.getUuid());
        activity.startActivity(intent);
    }

    private final FutureCallback<Void> onConfigurationPushed =
            new FutureCallback<Void>() {

                @Override
                public void onSuccess(Void result) {
                    displayToast(getString(R.string.modified_conference_options));
                }

                @Override
                public void onFailure(Throwable t) {
                    displayToast(getString(R.string.could_not_modify_conference_options));
                }
            };

    @Override
    public void onConversationUpdate() {
        refreshUi();
    }

    @Override
    public void onMucRosterUpdate() {
        refreshUi();
    }

    @Override
    protected void refreshUiReal() {
        updateView();
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_muc_details);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        final DraftHolder draftHolder = new ViewModelProvider(this).get(DraftHolder.class);
        if (draftHolder.draft == null) {
            draftHolder.draft = new RoomDraft();
        }
        this.draft = draftHolder.draft;
        this.holder = draftHolder;
        setSupportActionBar(binding.toolbar);
        configureActionBar(getSupportActionBar());
        binding.viewPager.setAdapter(new RoomTabAdapter(this));
        new TabLayoutMediator(
                        binding.tabLayout,
                        binding.viewPager,
                        true,
                        false,
                        (tab, position) -> tab.setText(tabTitle(position)))
                .attach();
        binding.viewPager.registerOnPageChangeCallback(
                new ViewPager2.OnPageChangeCallback() {
                    @Override
                    public void onPageSelected(final int position) {
                        if (searchMenuItem != null && position != PARTICIPANTS_TAB) {
                            searchMenuItem.collapseActionView();
                        }
                        if (position != MEDIA_TAB) {
                            final MediaGalleryFragment gallery = galleryFragment();
                            if (gallery != null) {
                                gallery.finishActionMode();
                            }
                        }
                        invalidateOptionsMenu();
                        updateSaveBar();
                    }
                });
        binding.undoButton.setOnClickListener(v -> undo());
        binding.saveButton.setOnClickListener(v -> save());
        getOnBackPressedDispatcher()
                .addCallback(
                        this,
                        new OnBackPressedCallback(true) {
                            @Override
                            public void handleOnBackPressed() {
                                if (searchMenuItem != null && searchMenuItem.isActionViewExpanded()) {
                                    searchMenuItem.collapseActionView();
                                } else {
                                    confirmDiscardThenFinish();
                                }
                            }
                        });
    }

    private static final class RoomTabAdapter extends FragmentStateAdapter {

        private final ConferenceDetailsActivity activity;

        RoomTabAdapter(@NonNull final ConferenceDetailsActivity activity) {
            super(activity);
            this.activity = activity;
        }

        @NonNull
        @Override
        public Fragment createFragment(final int position) {
            return switch (position) {
                case PARTICIPANTS_TAB -> new RoomParticipantsFragment();
                case MEDIA_TAB -> mediaFragment(activity.getConversation());
                case CONFIG_TAB -> new RoomConfigFragment();
                default -> new RoomBasicFragment();
            };
        }

        private static Fragment mediaFragment(final Conversation conversation) {
            return conversation == null
                    ? new MediaGalleryFragment()
                    : MediaGalleryFragment.of(
                            conversation.getAccount().getUuid(),
                            conversation.getAddress(),
                            conversation.getName().toString());
        }

        @Override
        public int getItemCount() {
            return 4;
        }
    }

    Conversation getConversation() {
        return mConversation;
    }

    RoomDraft getDraft() {
        return draft;
    }

    RoomForm getRoomForm() {
        return holder.form;
    }

    boolean roomFormFailed() {
        return holder.formFailed;
    }

    void fetchConfigurationIfStale() {
        if (mConversation == null || fetchingForm) {
            return;
        }
        final MucOptions mucOptions = mConversation.getMucOptions();
        final int version = mucOptions.getConfigVersion();
        if (!mucOptions.getSelf().ranks(Affiliation.OWNER)
                || (holder.formOptions == mucOptions && holder.formVersion == version)
                || (draft.isChanged(CONFIG_TAB) && !holder.pushed)) {
            return;
        }
        fetchingForm = true;
        holder.pushed = false;
        Futures.addCallback(
                mConversation
                        .getAccount()
                        .getXmppConnection()
                        .getManager(MultiUserChatManager.class)
                        .fetchConfiguration(mConversation),
                new FutureCallback<RoomForm>() {
                    @Override
                    public void onSuccess(final RoomForm form) {
                        fetchingForm = false;
                        holder.form = form;
                        holder.formFailed = false;
                        holder.formOptions = mucOptions;
                        holder.formVersion = version;
                        draft.follow(CONFIG_TAB, RoomConfigFragment.draftValues(form));
                        updateView();
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        Log.d(Config.LOGTAG, "room config fetch failed: " + t.getMessage());
                        fetchingForm = false;
                        holder.formFailed = true;
                        holder.formOptions = mucOptions;
                        holder.formVersion = version;
                        updateView();
                    }
                },
                ContextCompat.getMainExecutor(getApplication()));
    }

    void onDraftChanged() {
        updateSaveBar();
    }

    private MediaGalleryFragment galleryFragment() {
        for (final Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof MediaGalleryFragment galleryFragment) {
                return galleryFragment;
            }
        }
        return null;
    }

    private RoomParticipantsFragment participantsFragment() {
        for (final Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof RoomParticipantsFragment participantsFragment) {
                return participantsFragment;
            }
        }
        return null;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem menuItem) {
        if (MenuDoubleTabUtil.shouldIgnoreTap()) {
            return false;
        }
        final int itemId = menuItem.getItemId();
        if (itemId == android.R.id.home) {
            confirmDiscardThenFinish();
            return true;
        } else if (itemId == R.id.action_filter) {
            final MediaGalleryFragment gallery = galleryFragment();
            if (gallery != null) {
                gallery.showFilterSelection();
            }
            return true;
        } else if (itemId == R.id.action_share_http) {
            shareLink(true);
            return true;
        } else if (itemId == R.id.action_share_uri) {
            shareLink(false);
            return true;
        } else if (itemId == R.id.action_save_as_bookmark) {
            saveAsBookmark();
            return true;
        } else if (itemId == R.id.action_destroy_room) {
            destroyRoom();
            return true;
        } else if (itemId == R.id.action_custom_notifications) {
            if (mConversation != null) {
                configureCustomNotifications(mConversation);
            }
            return true;
        } else {
            return super.onOptionsItemSelected(menuItem);
        }
    }

    private void configureCustomNotifications(final Conversation conversation) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                || conversation.getMode() != Conversational.MODE_MULTI) {
            return;
        }
        final var shortcut =
                xmppConnectionService
                        .getShortcutService()
                        .getShortcutInfo(conversation.getMucOptions());
        configureCustomNotification(shortcut);
    }

    @Override
    public boolean onContextItemSelected(@NonNull final MenuItem item) {
        final RoomParticipantsFragment participants = participantsFragment();
        final User user =
                participants == null ? null : participants.getUserAdapter().getSelectedUser();
        if (user == null) {
            Toast.makeText(this, R.string.unable_to_perform_this_action, Toast.LENGTH_SHORT).show();
            return true;
        }
        if (!MucDetailsContextMenuHelper.onContextItemSelected(item, user, this)) {
            return super.onContextItemSelected(item);
        }
        return true;
    }

    @Override
    protected MiniUri getShareableUri(final boolean http) {
        if (mConversation == null) {
            return null;
        }
        final var uri =
                new MiniUri.Xmpp(
                        mConversation.getAddress().asBareJid(),
                        ImmutableMap.of(
                                MiniUri.Xmpp.ACTION_JOIN,
                                Collections.singleton(MiniUri.EMPTY_STRING)));
        return http ? uri.asInvitationUri() : uri;
    }

    @Override
    public boolean onPrepareOptionsMenu(final Menu menu) {
        final MenuItem menuItemSaveBookmark = menu.findItem(R.id.action_save_as_bookmark);
        final MenuItem menuItemDestroyRoom = menu.findItem(R.id.action_destroy_room);
        if (searchMenuItem != null) {
            searchMenuItem.setVisible(binding.viewPager.getCurrentItem() == PARTICIPANTS_TAB);
        }
        menu.findItem(R.id.action_filter)
                .setVisible(binding.viewPager.getCurrentItem() == MEDIA_TAB);
        if (mConversation == null) {
            return true;
        }
        menuItemSaveBookmark.setVisible(mConversation.getBookmark() == null);
        menuItemDestroyRoom.setVisible(
                mConversation.getMucOptions().getSelf().ranks(Affiliation.OWNER));
        return true;
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        final boolean groupChat = mConversation != null && mConversation.isPrivateAndNonAnonymous();
        getMenuInflater().inflate(R.menu.muc_details, menu);
        final MenuItem share = menu.findItem(R.id.action_share);
        share.setVisible(!groupChat);
        final MenuItem destroy = menu.findItem(R.id.action_destroy_room);
        destroy.setTitle(groupChat ? R.string.destroy_room : R.string.destroy_channel);
        AccountUtils.showHideMenuItems(menu);
        final MenuItem customNotifications = menu.findItem(R.id.action_custom_notifications);
        customNotifications.setVisible(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R);
        this.searchMenuItem = menu.findItem(R.id.action_search);
        final View searchView = searchMenuItem.getActionView();
        this.participantsSearchField = searchView.findViewById(R.id.search_field);
        this.participantsSearchField.setHint(R.string.search_participants);
        this.participantsSearchField.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        final RoomParticipantsFragment participants = participantsFragment();
                        if (participants != null) {
                            participants.search(s.toString());
                        }
                    }
                });
        searchMenuItem.setOnActionExpandListener(
                new MenuItem.OnActionExpandListener() {
                    @Override
                    public boolean onMenuItemActionExpand(@NonNull final MenuItem item) {
                        participantsSearchField.post(() -> {
                            participantsSearchField.requestFocus();
                            final InputMethodManager imm =
                                    (InputMethodManager)
                                            getSystemService(Context.INPUT_METHOD_SERVICE);
                            imm.showSoftInput(
                                    participantsSearchField, InputMethodManager.SHOW_IMPLICIT);
                        });
                        return true;
                    }

                    @Override
                    public boolean onMenuItemActionCollapse(@NonNull final MenuItem item) {
                        final InputMethodManager imm =
                                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                        imm.hideSoftInputFromWindow(
                                participantsSearchField.getWindowToken(),
                                InputMethodManager.HIDE_IMPLICIT_ONLY);
                        participantsSearchField.setText("");
                        final RoomParticipantsFragment participants = participantsFragment();
                        if (participants != null) {
                            participants.search("");
                        }
                        return true;
                    }
                });
        searchMenuItem.setVisible(binding.viewPager.getCurrentItem() == PARTICIPANTS_TAB);
        return super.onCreateOptionsMenu(menu);
    }

    protected void saveAsBookmark() {
        final var account = mConversation.getAccount();
        account.getXmppConnection()
                .getManager(BookmarkManager.class)
                .save(mConversation, mConversation.getMucOptions().getName());
    }

    protected void destroyRoom() {
        final var destroyCallBack =
                new FutureCallback<Void>() {

                    @Override
                    public void onSuccess(Void result) {
                        xmppConnectionService.archiveConversation(mConversation);
                        finish();
                    }

                    @Override
                    public void onFailure(Throwable t) {
                        final boolean groupChat =
                                mConversation != null && mConversation.isPrivateAndNonAnonymous();
                        displayToast(
                                getString(
                                        groupChat
                                                ? R.string.could_not_destroy_room
                                                : R.string.could_not_destroy_channel));
                    }
                };
        final boolean groupChat = mConversation != null && mConversation.isPrivateAndNonAnonymous();
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(groupChat ? R.string.destroy_room : R.string.destroy_channel);
        builder.setMessage(
                groupChat ? R.string.destroy_room_dialog : R.string.destroy_channel_dialog);
        builder.setPositiveButton(
                R.string.ok,
                (dialog, which) -> {
                    final var future = xmppConnectionService.destroyRoom(mConversation);
                    Futures.addCallback(
                            future,
                            destroyCallBack,
                            ContextCompat.getMainExecutor(getApplication()));
                });
        builder.setNegativeButton(R.string.cancel, null);
        final AlertDialog dialog = builder.create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
    }

    @Override
    protected void onBackendConnected() {
        if (mPendingConferenceInvite != null) {
            mPendingConferenceInvite.execute(this);
            mPendingConferenceInvite = null;
        }
        if (getIntent().getAction().equals(ACTION_VIEW_MUC)) {
            this.uuid = getIntent().getExtras().getString("uuid");
        }
        if (uuid != null) {
            this.mConversation = xmppConnectionService.findConversationByUuid(uuid);
            if (this.mConversation != null) {
                updateView();
                final MediaGalleryFragment gallery = galleryFragment();
                if (gallery != null) {
                    if (gallery.getArguments() == null) {
                        gallery.setArguments(
                                MediaGalleryFragment.args(
                                        mConversation.getAccount().getUuid(),
                                        mConversation.getAddress()));
                    }
                    gallery.reload();
                }
            }
        }
    }

    void updateView() {
        invalidateOptionsMenu();
        if (mConversation == null) {
            return;
        }
        final MucOptions mucOptions = mConversation.getMucOptions();
        setTitle(
                mucOptions.isPrivateAndNonAnonymous()
                        ? R.string.action_muc_details
                        : R.string.channel_details);
        final String roomName = mucOptions.getRoomConfigName();
        final String address = mConversation.getAddress().asBareJid().toString();
        if (getSupportActionBar() != null) {
            getSupportActionBar()
                    .setSubtitle(
                            Strings.isNullOrEmpty(roomName) ? address : roomName + " · " + address);
        }
        draft.follow(
                BASIC_TAB,
                Map.of(
                        RoomDraft.NAME, Strings.nullToEmpty(mucOptions.getRoomConfigName()),
                        RoomDraft.DESCRIPTION, Strings.nullToEmpty(mucOptions.getRoomDescription()),
                        RoomDraft.SUBJECT, Strings.nullToEmpty(mucOptions.getSubject())));
        boolean configShown = false;
        for (final Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof RoomBasicFragment basicFragment) {
                basicFragment.refresh(mConversation);
            } else if (fragment instanceof RoomParticipantsFragment participantsFragment) {
                participantsFragment.refresh(mConversation);
            } else if (fragment instanceof RoomConfigFragment configFragment) {
                configFragment.refresh(mConversation);
                configShown = configFragment.getView() != null;
            }
        }
        if (configShown) {
            fetchConfigurationIfStale();
        }
        updateSaveBar();
    }

    private void displayToast(final String msg) {
        runOnUiThread(() -> {
            if (isFinishing()) {
                return;
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        });
    }

    private String tabTitle(final int position) {
        return getString(
                switch (position) {
                    case PARTICIPANTS_TAB -> R.string.room_tab_users;
                    case MEDIA_TAB -> R.string.room_tab_media;
                    case CONFIG_TAB -> R.string.room_tab_config;
                    default -> R.string.room_tab_info;
                });
    }

    private void updateSaveBar() {
        final int current = binding.viewPager.getCurrentItem();
        binding.saveBar.setVisibility(
                current == BASIC_TAB || current == CONFIG_TAB ? View.VISIBLE : View.GONE);
        final boolean tabChanged = draft.isChanged(current);
        final boolean anyChanged = draft.isChanged();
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
                tab.setText(TabTitles.marked(tabTitle(i), draft.isChanged(i), yellow));
            }
        }
    }

    private void confirmDiscardThenFinish() {
        if (!draft.isChanged()) {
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

    private void undo() {
        draft.undo(binding.viewPager.getCurrentItem());
        updateView();
    }

    private void save() {
        if (mConversation == null || xmppConnectionService == null) {
            return;
        }
        draft.trim();
        final MucOptions mucOptions = mConversation.getMucOptions();
        final String subject = draft.changedSubject();
        if (subject != null && mucOptions.canChangeSubject()) {
            xmppConnectionService.pushSubjectToConference(mConversation, subject);
        }
        final Map<String, Object> config = draft.changedConfig();
        if (!config.isEmpty() && mucOptions.getSelf().ranks(Affiliation.OWNER)) {
            final var future =
                    mConversation
                            .getAccount()
                            .getXmppConnection()
                            .getManager(MultiUserChatManager.class)
                            .pushConfiguration(
                                    mConversation,
                                    RoomConfigFragment.pushValues(holder.form, config));
            Futures.addCallback(
                    future,
                    new FutureCallback<Void>() {
                        @Override
                        public void onSuccess(final Void result) {
                            holder.pushed = true;
                            onConfigurationPushed.onSuccess(result);
                            updateView();
                        }

                        @Override
                        public void onFailure(@NonNull final Throwable t) {
                            onConfigurationPushed.onFailure(t);
                        }
                    },
                    ContextCompat.getMainExecutor(getApplication()));
        }
        SoftKeyboardUtils.hideSoftKeyboard(this);
        updateView();
    }
}
