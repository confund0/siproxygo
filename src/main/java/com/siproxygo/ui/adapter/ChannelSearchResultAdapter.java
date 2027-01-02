package com.siproxygo.ui.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.databinding.DataBindingUtil;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.siproxygo.R;
import com.siproxygo.databinding.ItemChannelDiscoveryBinding;
import com.siproxygo.entities.Room;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.xmpp.Jid;

import java.util.Locale;

public class ChannelSearchResultAdapter extends ListAdapter<Room, ChannelSearchResultAdapter.ViewHolder> {

    private static final DiffUtil.ItemCallback<Room> DIFF = new DiffUtil.ItemCallback<>() {
        @Override
        public boolean areItemsTheSame(@NonNull Room a, @NonNull Room b) {
            return a.address != null && a.address.equals(b.address);
        }

        @Override
        public boolean areContentsTheSame(@NonNull Room a, @NonNull Room b) {
            return a.equals(b);
        }
    };
    private OnChannelSearchResultSelected listener;

    public ChannelSearchResultAdapter() {
        super(DIFF);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup viewGroup, int i) {
        return new ViewHolder(DataBindingUtil.inflate(LayoutInflater.from(viewGroup.getContext()), R.layout.item_channel_discovery, viewGroup, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder viewHolder, int position) {
        final Room searchResult = getItem(position);
        viewHolder.binding.name.setText(searchResult.getName());
        final String description = searchResult.getDescription();
        final String language = searchResult.getLanguage();
        if (TextUtils.isEmpty(description)) {
            viewHolder.binding.description.setVisibility(View.GONE);
        } else {
            viewHolder.binding.description.setText(description);
            viewHolder.binding.description.setVisibility(View.VISIBLE);
        }
        if (language == null || language.length() != 2) {
            viewHolder.binding.language.setVisibility(View.GONE);
        } else {
            viewHolder.binding.language.setText(language.toUpperCase(Locale.ENGLISH));
            viewHolder.binding.language.setVisibility(View.VISIBLE);
        }
        viewHolder.binding.invites.setVisibility(
                searchResult.membersOnly ? View.VISIBLE : View.GONE);
        final Jid room = searchResult.getRoom();
        viewHolder.binding.room.setText(room != null ? room.asBareJid().toString() : "");
        final int users = searchResult.numberOfUsers;
        final int usersVisibility = users >= 0 ? View.VISIBLE : View.GONE;
        viewHolder.binding.usersIcon.setVisibility(usersVisibility);
        viewHolder.binding.users.setVisibility(usersVisibility);
        viewHolder.binding.users.setText(String.valueOf(users));
        AvatarWorkerTask.loadAvatar(searchResult, viewHolder.binding.avatar, R.dimen.avatar);
        final View root = viewHolder.binding.getRoot();
        root.setTag(searchResult);
        root.setOnClickListener(v -> listener.onChannelSearchResult(searchResult));
        root.setOnLongClickListener(
                v -> {
                    listener.onChannelSearchResultLongClick(searchResult, v);
                    return true;
                });
    }

    public void setOnChannelSearchResultSelectedListener(OnChannelSearchResultSelected listener) {
        this.listener = listener;
    }

    public interface OnChannelSearchResultSelected {
        void onChannelSearchResult(Room result);

        void onChannelSearchResultLongClick(Room result, View anchor);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final ItemChannelDiscoveryBinding binding;

        private ViewHolder(final ItemChannelDiscoveryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
