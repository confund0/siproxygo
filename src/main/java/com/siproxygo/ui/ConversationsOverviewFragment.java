/*
 * Copyright (c) 2018, Daniel Gultsch All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without modification,
 * are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation and/or
 * other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package com.siproxygo.ui;

import static androidx.recyclerview.widget.ItemTouchHelper.LEFT;
import static androidx.recyclerview.widget.ItemTouchHelper.RIGHT;

import android.content.Intent;
import android.graphics.Canvas;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.DynamicDrawableSpan;
import android.text.style.ImageSpan;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.MenuProvider;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.search.SearchView;
import com.google.android.material.snackbar.Snackbar;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.common.collect.Ordering;
import de.gultsch.common.MiniUri;
import de.gultsch.common.Patterns;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.databinding.FragmentConversationsOverviewBinding;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.ui.adapter.ConversationAdapter;
import com.siproxygo.ui.adapter.SearchSuggestionAdapter;
import com.siproxygo.ui.interfaces.OnConversationArchived;
import com.siproxygo.ui.interfaces.OnConversationSelected;
import com.siproxygo.ui.util.ChatListFilter;
import com.siproxygo.ui.util.PendingActionHelper;
import com.siproxygo.ui.util.PendingItem;
import com.siproxygo.ui.util.ScrollState;
import com.siproxygo.ui.widget.AccountPickerDialog;
import com.siproxygo.utils.AccountUtils;
import com.siproxygo.utils.CharSequences;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.xmpp.manager.RosterManager;
import com.siproxygo.android.model.SearchSuggestion;
import com.siproxygo.android.provider.SearchSuggestionProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class ConversationsOverviewFragment extends XmppFragment {

    private static final String STATE_SCROLL_POSITION =
            ConversationsOverviewFragment.class.getName() + ".scroll_state";

    private final List<Conversation> conversations = new ArrayList<>();
    private final PendingItem<Conversation> swipedConversation = new PendingItem<>();
    private final PendingItem<ScrollState> pendingScrollState = new PendingItem<>();
    private FragmentConversationsOverviewBinding binding;
    private ConversationAdapter conversationsAdapter;
    private SearchSuggestionAdapter searchSuggestionAdapter;
    private final PendingActionHelper pendingActionHelper = new PendingActionHelper();

    private final ItemTouchHelper.SimpleCallback callback =
            new ItemTouchHelper.SimpleCallback(0, LEFT | RIGHT) {
                @Override
                public boolean onMove(
                        @NonNull RecyclerView recyclerView,
                        @NonNull RecyclerView.ViewHolder viewHolder,
                        @NonNull RecyclerView.ViewHolder target) {
                    return false;
                }

                @Override
                public void onChildDraw(
                        @NonNull Canvas c,
                        @NonNull RecyclerView recyclerView,
                        @NonNull RecyclerView.ViewHolder viewHolder,
                        float dX,
                        float dY,
                        int actionState,
                        boolean isCurrentlyActive) {
                    if (viewHolder
                            instanceof
                            ConversationAdapter.ConversationViewHolder conversationViewHolder) {
                        getDefaultUIUtil()
                                .onDraw(
                                        c,
                                        recyclerView,
                                        conversationViewHolder.binding.frame,
                                        dX,
                                        dY,
                                        actionState,
                                        isCurrentlyActive);
                    }
                }

                @Override
                public void clearView(
                        @NonNull RecyclerView recyclerView,
                        @NonNull RecyclerView.ViewHolder viewHolder) {
                    if (viewHolder
                            instanceof
                            ConversationAdapter.ConversationViewHolder conversationViewHolder) {
                        getDefaultUIUtil().clearView(conversationViewHolder.binding.frame);
                    }
                }

                @Override
                public float getSwipeEscapeVelocity(final float defaultEscapeVelocity) {
                    return 32 * defaultEscapeVelocity;
                }

                @Override
                public int getSwipeDirs(
                        @NonNull RecyclerView recyclerView,
                        @NonNull RecyclerView.ViewHolder viewHolder) {
                    if (viewHolder instanceof ConversationAdapter.ConversationViewHolder) {
                        return super.getSwipeDirs(recyclerView, viewHolder);
                    }
                    return 0;
                }

                @Override
                public void onSwiped(
                        final RecyclerView.ViewHolder viewHolder, final int direction) {
                    final Conversation conversation =
                            conversationsAdapter.getConversation(
                                    viewHolder.getBindingAdapterPosition());
                    if (conversation == null) {
                        return;
                    }
                    onConversationSwiped(conversation);
                }
            };
    private final MenuProvider menuProvider =
            new MenuProvider() {
                @Override
                public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                    menuInflater.inflate(R.menu.fragment_conversations_overview, menu);
                    final var qrCodeScanMenuItem = menu.findItem(R.id.action_scan_qr_code);
                    final var showQrCodeMenuItem = menu.findItem(R.id.action_show_qr_code);
                    qrCodeScanMenuItem.setVisible(requireXmppActivity().isCameraFeatureAvailable());
                    showQrCodeMenuItem.setVisible(
                            new AccountPickerDialog.Enabled(requireXmppActivity())
                                    .hasAnyAccounts());
                    final var filter = new AppSettings(requireContext()).getChatListFilter();
                    final int checkedId = chatListFilterMenuId(filter);
                    final var checkedItem = menu.findItem(checkedId);
                    if (checkedItem != null) {
                        checkedItem.setChecked(true);
                    }
                    final var appSettings = new AppSettings(requireContext());
                    final var service = requireXmppActivity().xmppConnectionService;
                    final int accountCount = service == null ? 0 : service.getAccounts().size();
                    menu.findItem(
                                    appSettings.isGroupByAccount()
                                            ? R.id.view_group_by_account
                                            : R.id.view_classic)
                            .setChecked(true);
                    menu.findItem(R.id.view_show_last_message)
                            .setChecked(appSettings.isShowLastMessage());
                    menu.findItem(R.id.view_show_account)
                            .setChecked(
                                    appSettings.isShowConversationAccountMark(accountCount));
                }

                @Override
                public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {

                    final var id = menuItem.getItemId();
                    if (id == R.id.action_search) {
                        binding.searchView.show();
                        return true;
                    } else if (id == R.id.action_scan_qr_code) {
                        if (requireActivity()
                                instanceof QrCodeScanningActivity qrCodeScanningActivity) {
                            qrCodeScanningActivity.requestPermissionAndScanQrCode();
                        }
                        return true;
                    } else if (id == R.id.show_filter_all
                            || id == R.id.show_filter_chats
                            || id == R.id.show_filter_groups
                            || id == R.id.show_filter_channels) {
                        pendingActionHelper.execute();
                        new AppSettings(requireContext())
                                .setChatListFilter(chatListFilterValue(id));
                        menuItem.setChecked(true);
                        refresh();
                        return true;
                    } else if (id == R.id.view_classic || id == R.id.view_group_by_account) {
                        pendingActionHelper.execute();
                        new AppSettings(requireContext())
                                .setGroupByAccount(id == R.id.view_group_by_account);
                        menuItem.setChecked(true);
                        refresh();
                        return true;
                    } else if (id == R.id.view_show_last_message) {
                        final boolean checked = !menuItem.isChecked();
                        menuItem.setChecked(checked);
                        new AppSettings(requireContext()).setShowLastMessage(checked);
                        refresh();
                        return true;
                    } else if (id == R.id.view_show_account) {
                        final boolean checked = !menuItem.isChecked();
                        menuItem.setChecked(checked);
                        new AppSettings(requireContext()).setShowConversationAccountMark(checked);
                        refresh();
                        return true;
                    } else {
                        return false;
                    }
                }
            };

    private static String chatListFilterValue(final int menuItemId) {
        if (menuItemId == R.id.show_filter_chats) {
            return ChatListFilter.CHATS;
        } else if (menuItemId == R.id.show_filter_groups) {
            return ChatListFilter.GROUPS;
        } else if (menuItemId == R.id.show_filter_channels) {
            return ChatListFilter.CHANNELS;
        } else {
            return ChatListFilter.ALL;
        }
    }

    private static int chatListFilterMenuId(final String filter) {
        return switch (ChatListFilter.normalize(filter)) {
            case ChatListFilter.CHATS -> R.id.show_filter_chats;
            case ChatListFilter.GROUPS -> R.id.show_filter_groups;
            case ChatListFilter.CHANNELS -> R.id.show_filter_channels;
            default -> R.id.show_filter_all;
        };
    }

    private CharSequence chatListTitle(final String filter) {
        final String title = getString(R.string.drawer_chats);
        final int glyphId =
                switch (ChatListFilter.normalize(filter)) {
                    case ChatListFilter.CHATS -> R.drawable.ic_person_24dp;
                    case ChatListFilter.GROUPS -> R.drawable.ic_group_24dp;
                    case ChatListFilter.CHANNELS -> R.drawable.ic_public_24dp;
                    default -> 0;
                };
        final var glyph =
                glyphId == 0 ? null : ContextCompat.getDrawable(requireContext(), glyphId);
        if (glyph == null) {
            return title;
        }
        final var tinted = glyph.mutate();
        tinted.setTint(MaterialColors.getColor(binding.toolbar, R.attr.colorChatFilterMark));
        final int size = Math.round(20 * getResources().getDisplayMetrics().density);
        tinted.setBounds(0, 0, size, size);
        final var text = new SpannableString(title + "  ");
        text.setSpan(
                new ImageSpan(tinted, DynamicDrawableSpan.ALIGN_BOTTOM),
                text.length() - 1,
                text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private final OnBackPressedCallback searchViewOnBackPressedCallback =
            new OnBackPressedCallback(false) {
                @Override
                public void handleOnBackPressed() {
                    binding.searchView.hide();
                }
            };

    private void onConversationSwiped(final Conversation c) {
        pendingActionHelper.execute();
        final int index = conversations.indexOf(c);
        this.swipedConversation.push(c);
        conversationsAdapter.remove(swipedConversation.peek());
        toggleHintVisibility();
        requireXmppActivity().xmppConnectionService.markRead(swipedConversation.peek());
        final boolean formerlySelected =
                ConversationFragment.getConversation(getActivity()) == swipedConversation.peek();
        if (getActivity() instanceof OnConversationArchived callback) {
            callback.onConversationArchived(swipedConversation.peek());
        }
        final int title;
        if (c.getMode() == Conversational.MODE_MULTI) {
            if (c.getMucOptions().isPrivateAndNonAnonymous()) {
                title = R.string.title_undo_swipe_out_group_chat;
            } else {
                title = R.string.title_undo_swipe_out_channel;
            }
        } else {
            title = R.string.title_undo_swipe_out_chat;
        }

        final Snackbar snackbar =
                Snackbar.make(binding.list, title, 5000)
                        .setAction(R.string.undo, v -> undoSwipe(formerlySelected, index))
                        .addCallback(
                                new Snackbar.Callback() {
                                    @Override
                                    public void onDismissed(
                                            Snackbar transientBottomBar, int event) {
                                        switch (event) {
                                            case DISMISS_EVENT_SWIPE:
                                            case DISMISS_EVENT_TIMEOUT:
                                                pendingActionHelper.execute();
                                                break;
                                        }
                                    }
                                });

        pendingActionHelper.push(() -> {
            if (snackbar.isShownOrQueued()) {
                snackbar.dismiss();
            }
            final Conversation conversation = swipedConversation.pop();
            if (conversation == null) {
                return;
            }
            if (!conversation.isRead() && conversation.getMode() == Conversation.MODE_SINGLE) {
                return;
            }
            requireXmppActivity().xmppConnectionService.archiveConversation(c);
        });
        snackbar.show();
    }

    private void undoSwipe(final boolean formerlySelected, final int index) {
        pendingActionHelper.undo();
        final var c = swipedConversation.pop();
        if (!conversations.contains(c)) {
            conversationsAdapter.insert(c, Math.min(index, conversations.size()));
        }
        final int position = conversationsAdapter.getPosition(c);
        toggleHintVisibility();
        if (formerlySelected) {
            if (getActivity() instanceof OnConversationSelected on) {
                on.onConversationSelected(c);
            }
        }
        if (binding.list.getLayoutManager() instanceof LinearLayoutManager llm
                && position > llm.findLastVisibleItemPosition()) {
            binding.list.smoothScrollToPosition(position);
        }
    }

    private ItemTouchHelper touchHelper;

    public static Conversation getSuggestion(final FragmentActivity activity) {
        final Conversation exception;
        Fragment fragment =
                activity.getSupportFragmentManager().findFragmentById(R.id.main_fragment);
        if (fragment instanceof ConversationsOverviewFragment conversationsOverviewFragment) {
            exception = conversationsOverviewFragment.swipedConversation.peek();
        } else {
            exception = null;
        }
        return getSuggestion(activity, exception);
    }

    public static @Nullable Conversation getSuggestion(
            final FragmentActivity activity, final Conversation exception) {
        Fragment fragment =
                activity.getSupportFragmentManager().findFragmentById(R.id.main_fragment);
        if (fragment instanceof ConversationsOverviewFragment conversationsOverviewFragment) {
            final var conversations = conversationsOverviewFragment.conversations;
            final var filtered = Collections2.filter(conversations, c -> c != exception);
            if (filtered.isEmpty()) {
                return null;
            } else {
                return Iterables.getFirst(filtered, null);
            }
        }
        return null;
    }

    public void onViewCreated(@NonNull final View view, final Bundle savedInstanceState) {
        if (savedInstanceState == null) {
            return;
        }
        pendingScrollState.push(savedInstanceState.getParcelable(STATE_SCROLL_POSITION));
    }

    private void showNewChatDialog() {
        final var service = getXmppConnectionService();
        if (service == null) {
            return;
        }
        NewChatDialog.newInstance(AccountUtils.getEnabledAccounts(service), null, null, false)
                .show(requireActivity().getSupportFragmentManager(), "new_chat");
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        this.binding = null;
        this.conversationsAdapter = null;
        this.searchSuggestionAdapter = null;
        this.touchHelper = null;
    }

    @Override
    public void onPause() {
        pendingActionHelper.execute();
        super.onPause();
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requireActivity()
                .getOnBackPressedDispatcher()
                .addCallback(this, this.searchViewOnBackPressedCallback);
    }

    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            ViewGroup container,
            Bundle savedInstanceState) {
        this.binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_conversations_overview, container, false);
        requireXmppActivity().setSupportActionBar(this.binding.toolbar);
        requireXmppActivity()
                .addMenuProvider(menuProvider, getViewLifecycleOwner(), Lifecycle.State.RESUMED);
        this.binding.toolbar.setNavigationOnClickListener(
                v -> {
                    if (requireActivity() instanceof ConversationsActivity activity) {
                        activity.openDrawer();
                    }
                });
        this.binding
                .searchView
                .getEditText()
                .setOnEditorActionListener((v, actionId, event) -> {
                    startSearch(CharSequences.nullToEmpty(v.getText()));
                    this.binding.searchView.hide();
                    return true;
                });
        this.binding
                .searchView
                .getEditText()
                .addTextChangedListener(new TextChangeListener(this::submitSearchSuggestion));
        this.binding.searchView.addTransitionListener((searchView, oldState, newState) -> {
            final boolean isShowing =
                    Arrays.asList(
                                    SearchView.TransitionState.SHOWING,
                                    SearchView.TransitionState.SHOWN)
                            .contains(newState);
            searchViewOnBackPressedCallback.setEnabled(isShowing);
        });
        this.binding.fab.setOnClickListener(view -> showNewChatDialog());

        this.conversationsAdapter =
                new ConversationAdapter(requireXmppActivity(), this.conversations);
        this.conversationsAdapter.setConversationClickListener((view, conversation) -> {
            if (getActivity() instanceof OnConversationSelected callback) {
                callback.onConversationSelected(conversation);
            } else {
                Log.w(
                        ConversationsOverviewFragment.class.getCanonicalName(),
                        "Activity does not implement OnConversationSelected");
            }
        });
        this.searchSuggestionAdapter = new SearchSuggestionAdapter();
        this.binding.list.setAdapter(this.conversationsAdapter);
        this.binding.list.setLayoutManager(
                new LinearLayoutManager(getActivity(), LinearLayoutManager.VERTICAL, false));
        this.binding.list.addOnScrollListener(ExtendedFabSizeChanger.of(binding.fab));
        this.binding.searchSuggestionList.setAdapter(this.searchSuggestionAdapter);
        this.searchSuggestionAdapter.setOnSearchSuggestionClicked(this::executeSuggestion);
        this.touchHelper = new ItemTouchHelper(this.callback);
        this.touchHelper.attachToRecyclerView(this.binding.list);
        return binding.getRoot();
    }

    private void startSearch(final String term) {
        final var intent = new Intent(requireContext(), SearchActivity.class);
        intent.putExtra(SearchActivity.EXTRA_SEARCH_TERM, term);
        startActivity(intent);
    }

    private void submitSearchSuggestion(final String raw) {
        final var search = raw.trim();
        if (Strings.isNullOrEmpty(search)) {
            this.searchSuggestionAdapter.submitList(Collections.emptyList());
            return;
        }
        final var builder = new ImmutableList.Builder<SearchSuggestion>();
        builder.add(new SearchSuggestion.Text(search));
        if (Patterns.URI_GENERIC.matcher(search).matches()) {
            final var xmppUri = MiniUri.getXmppUriOrNull(search);
            if (xmppUri != null && xmppUri.isAddress()) {
                builder.add(new SearchSuggestion.Uri(xmppUri));
            }
        }
        final var service = requireXmppActivity().xmppConnectionService;
        final List<SearchSuggestion.Sortable> suggestions;
        final boolean noteToSelf;
        if (service != null) {
            final var accounts = service.getAccounts();
            final var matchInAccount =
                    Iterables.any(
                            accounts,
                            a ->
                                    a != null
                                            && a.isEnabled()
                                            && CharSequences.containsAll(
                                                    a.getJid().asBareJid().toString(), search));
            noteToSelf =
                    matchInAccount
                            || CharSequences.containsAll(getString(R.string.note_to_self), search);
            final var provider = new SearchSuggestionProvider(accounts);
            suggestions = provider.suggest(search);
        } else {
            noteToSelf = false;
            suggestions = Collections.emptyList();
        }
        if (suggestions.size() <= 8 || search.length() >= 3) {
            if (noteToSelf) {
                builder.add(new SearchSuggestion.Note());
            }
            builder.addAll(
                    new Ordering<SearchSuggestion.Sortable>() {
                        @Override
                        public int compare(
                                SearchSuggestion.Sortable left, SearchSuggestion.Sortable right) {
                            return left.address().compareTo(right.address());
                        }
                    }.sortedCopy(suggestions));
        }
        this.searchSuggestionAdapter.submitList(builder.build());
    }

    private void executeSuggestion(final SearchSuggestion suggestion) {
        if (suggestion instanceof SearchSuggestion.Text(String text)) {
            this.hideSearchView();
            startSearch(text);
        } else if (suggestion instanceof SearchSuggestion.Uri(MiniUri.Xmpp xmpp)) {
            this.hideSearchView();
            if (requireActivity() instanceof ConversationsActivity activity) {
                activity.showNewChat(
                        new ConversationsActivity.NewChatInput(
                                xmpp.asUri().toString(), null, false));
            }
        } else if (suggestion instanceof SearchSuggestion.Bookmark b) {
            final var account =
                    requireXmppActivity().xmppConnectionService.findAccountByUuid(b.uuid());
            if (account == null) {
                return;
            }
            final var bookmark =
                    account.getXmppConnection()
                            .getManager(BookmarkManager.class)
                            .getBookmark(b.address());
            if (bookmark == null) {
                return;
            }
            this.hideSearchView();
            requireXmppActivity().openConversationsForBookmark(bookmark);
        } else if (suggestion instanceof SearchSuggestion.Contact c) {
            final var account =
                    requireXmppActivity().xmppConnectionService.findAccountByUuid(c.uuid());
            if (account == null) {
                return;
            }
            final var contact =
                    account.getXmppConnection()
                            .getManager(RosterManager.class)
                            .getContact(c.address());
            final var conversation =
                    requireXmppActivity()
                            .xmppConnectionService
                            .findOrCreateConversation(
                                    contact.getAccount(), contact.getAddress(), false, true);
            this.hideSearchView();
            requireXmppActivity().switchToConversation(conversation);
        } else if (suggestion instanceof SearchSuggestion.Note) {
            this.hideSearchView();
            final var picker = new AccountPickerDialog.Enabled(requireXmppActivity());
            picker.pick(a -> {
                final var contact = a.getSelfContact();
                final var conversation =
                        requireXmppActivity()
                                .xmppConnectionService
                                .findOrCreateConversation(
                                        contact.getAccount(), contact.getAddress(), false, true);
                requireXmppActivity().switchToConversation(conversation);
            });
        }
    }

    private void hideSearchView() {
        if (ConversationsActivity.isTabletView(requireActivity())) {
            this.binding.searchView.hide();
        } else {
            this.binding.searchView.hide();
            this.binding.searchView.setVisible(false);
            this.binding.searchView.clearFocus();
        }
    }

    @Override
    public void onBackendConnected() {
        refresh();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle bundle) {
        super.onSaveInstanceState(bundle);
        ScrollState scrollState = getScrollState();
        if (scrollState != null) {
            bundle.putParcelable(STATE_SCROLL_POSITION, scrollState);
        }
    }

    private ScrollState getScrollState() {
        if (this.binding == null) {
            return null;
        }
        if (this.binding.list.getLayoutManager()
                instanceof LinearLayoutManager linearLayoutManager) {
            final int position = linearLayoutManager.findFirstVisibleItemPosition();
            final View view = this.binding.list.getChildAt(0);
            if (view != null) {
                return new ScrollState(position, view.getTop());
            } else {
                return new ScrollState(position, 0);
            }
        }
        return null;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (requireXmppActivity().xmppConnectionService != null) {
            refresh();
        }
    }

    @Override
    void refresh() {
        if (this.binding == null) {
            Log.d(
                    Config.LOGTAG,
                    "ConversationsOverviewFragment.refresh() skipped updated because view binding"
                            + " or activity was null");
            return;
        }
        requireXmppActivity().invalidateMenu();
        final var xmppConnectionService = this.requireXmppActivity().xmppConnectionService;
        xmppConnectionService.populateWithOrderedConversations(this.conversations);
        final var appSettings = new AppSettings(requireContext());
        this.conversationsAdapter.setViewPreferences(
                appSettings.isShowLastMessage(),
                appSettings.isShowConversationAccountMark(
                        xmppConnectionService.getAccounts().size()));
        this.conversationsAdapter.setGroupByAccount(
                appSettings.isGroupByAccount(), xmppConnectionService.getAccounts());
        final var filter = appSettings.getChatListFilter();
        if (!ChatListFilter.ALL.equals(filter)) {
            this.conversations.removeIf(
                    c ->
                            !ChatListFilter.matches(
                                    c.getMode(),
                                    c.getMode() == Conversational.MODE_MULTI
                                            && c.getMucOptions().isPrivateAndNonAnonymous(),
                                    filter));
        }
        this.binding.toolbar.setTitle(chatListTitle(filter));
        Conversation removed = this.swipedConversation.peek();
        if (removed != null) {
            if (removed.isRead()) {
                this.conversations.remove(removed);
            } else {
                pendingActionHelper.execute();
            }
        }
        if (this.conversations.isEmpty()) {
            this.binding.list.setVisibility(View.GONE);
            this.binding.emptyChatHint.setVisibility(View.VISIBLE);
        } else {
            this.binding.emptyChatHint.setVisibility(View.GONE);
            this.binding.list.setVisibility(View.VISIBLE);
            this.conversationsAdapter.notifyConversationsChanged();
            final var scrollState = pendingScrollState.pop();
            if (scrollState != null) {
                setScrollPosition(scrollState);
            }
        }
    }

    private void toggleHintVisibility() {
        if (this.conversations.isEmpty()) {
            this.binding.list.setVisibility(View.GONE);
            this.binding.emptyChatHint.setVisibility(View.VISIBLE);
        } else {
            this.binding.emptyChatHint.setVisibility(View.GONE);
            this.binding.list.setVisibility(View.VISIBLE);
        }
    }

    private void setScrollPosition(@NonNull final ScrollState scrollPosition) {
        if (binding.list.getLayoutManager() instanceof LinearLayoutManager linearLayoutManager) {
            linearLayoutManager.scrollToPositionWithOffset(
                    scrollPosition.position, scrollPosition.offset);
            if (scrollPosition.position > 0) {
                binding.fab.shrink();
            } else {
                binding.fab.extend();
            }
            binding.fab.clearAnimation();
        }
    }
}
