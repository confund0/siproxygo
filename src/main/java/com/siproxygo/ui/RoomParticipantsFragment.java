package com.siproxygo.ui;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import android.widget.Toast;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.common.collect.Ordering;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.databinding.RoomTabParticipantsBinding;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.ui.adapter.UserAdapter;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.Objects;

public class RoomParticipantsFragment extends Fragment {

    private RoomTabParticipantsBinding binding;
    private final UserAdapter userAdapter = new UserAdapter();
    private Collection<MucOptions.User> allUsers = Collections.emptyList();
    private MucOptions.Self self;
    private String lastSearch;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding = DataBindingUtil.inflate(inflater, R.layout.room_tab_participants, container, false);
        binding.list.setAdapter(userAdapter);
        userAdapter.setOnSelfClickedListener(this::editNick);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (getActivity() instanceof ConferenceDetailsActivity activity) {
            binding.fab.setOnClickListener(
                    v -> activity.inviteToConversation(activity.getConversation()));
            refresh(activity.getConversation());
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding.list.setAdapter(null);
        binding = null;
    }

    public UserAdapter getUserAdapter() {
        return userAdapter;
    }

    void refresh(final Conversation conversation) {
        if (conversation == null) {
            return;
        }
        final MucOptions mucOptions = conversation.getMucOptions();
        self = mucOptions.getSelf();
        allUsers = mucOptions.getUsers();
        if (binding != null) {
            binding.fab.setVisibility(mucOptions.canInvite() ? View.VISIBLE : View.GONE);
        }
        submitFilteredList(lastSearch);
    }

    void search(final String query) {
        lastSearch = query;
        submitFilteredList(query);
    }

    private void submitFilteredList(final String search) {
        final String needle =
                Strings.isNullOrEmpty(search) ? null : search.toLowerCase(Locale.getDefault());
        final Collection<MucOptions.User> others =
                needle == null
                        ? allUsers
                        : Collections2.filter(
                                allUsers, user -> contains(Objects.requireNonNull(user), needle));
        final var sorted = Ordering.natural().immutableSortedCopy(others);
        if (self != null && (needle == null || contains(self, needle))) {
            userAdapter.submitList(ImmutableList.<MucOptions.User>builder().add(self).addAll(sorted).build());
        } else {
            userAdapter.submitList(sorted);
        }
    }

    private void editNick() {
        final var activity = getActivity() instanceof ConferenceDetailsActivity a ? a : null;
        final Conversation conversation = activity == null ? null : activity.getConversation();
        if (conversation == null) {
            return;
        }
        final FutureCallback<Void> renameCallback =
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final Void result) {
                        Toast.makeText(
                                        activity.getApplicationContext(),
                                        R.string.your_nick_has_been_changed,
                                        Toast.LENGTH_SHORT)
                                .show();
                        activity.updateView();
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        if (t instanceof IllegalStateException) {
                            Toast.makeText(
                                            activity.getApplicationContext(),
                                            R.string.nick_in_use,
                                            Toast.LENGTH_SHORT)
                                    .show();
                        } else if (t instanceof IllegalArgumentException) {
                            Toast.makeText(
                                            activity.getApplicationContext(),
                                            R.string.invalid_muc_nick,
                                            Toast.LENGTH_SHORT)
                                    .show();
                        } else {
                            Log.d(Config.LOGTAG, "error renaming", t);
                        }
                    }
                };
        activity.quickEdit(
                conversation.getMucOptions().getActualNick(),
                R.string.nickname,
                value -> {
                    if (conversation.getMucOptions().createJoinJid(value) == null) {
                        return activity.getString(R.string.invalid_muc_nick);
                    }
                    final var future =
                            conversation
                                    .getAccount()
                                    .getXmppConnection()
                                    .getManager(MultiUserChatManager.class)
                                    .changeUsername(conversation, value);
                    Futures.addCallback(
                            future, renameCallback, ContextCompat.getMainExecutor(activity));
                    return null;
                });
    }

    private static boolean contains(final MucOptions.User user, final String needle) {
        final String name = user.getDisplayName();
        final var resource = user.resource();
        final var realAddress = user.getRealJid();
        final var hats =
                Collections2.transform(
                        user.getHats(),
                        h -> Objects.requireNonNull(h).title().toLowerCase(Locale.getDefault()));
        return name.toLowerCase(Locale.getDefault()).contains(needle)
                || Strings.nullToEmpty(resource).toLowerCase(Locale.getDefault()).contains(needle)
                || (realAddress != null && realAddress.toString().contains(needle))
                || Iterables.any(hats, h -> Objects.requireNonNull(h).contains(needle));
    }
}
