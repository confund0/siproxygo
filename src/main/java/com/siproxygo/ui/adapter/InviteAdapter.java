package com.siproxygo.ui.adapter;

import android.content.Context;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.siproxygo.R;
import com.siproxygo.databinding.ItemInviteBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.BookmarkManager;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class InviteAdapter extends RecyclerView.Adapter<InviteAdapter.ViewHolder> {

    public interface Listener {
        void onJoin(RoomInvite invite);

        void onReject(RoomInvite invite);

        void onBlock(RoomInvite invite);

        void onCheck(RoomInvite invite);
    }

    private final Context context;
    private final XmppConnectionService service;
    private final Listener listener;
    private final List<RoomInvite> invites = new ArrayList<>();
    private String busyUuid = null;

    public InviteAdapter(
            final Context context, final XmppConnectionService service, final Listener listener) {
        this.context = context;
        this.service = service;
        this.listener = listener;
    }

    public void setInvites(final List<RoomInvite> invites) {
        this.invites.clear();
        this.invites.addAll(invites);
        this.busyUuid = null;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull final ViewGroup parent, final int viewType) {
        final var binding =
                ItemInviteBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull final ViewHolder holder, final int position) {
        final RoomInvite invite = invites.get(position);
        final boolean contact = RoomInvite.KIND_CONTACT.equals(invite.getKind());
        final Account account = findAccount(invite.getAccount());
        holder.binding.kindIcon.setImageResource(
                contact ? R.drawable.ic_person_24dp : R.drawable.ic_group_24dp);
        holder.binding.room.setText(contact ? contactLabel(invite) : roomLabel(account, invite));
        holder.binding.from.setVisibility(contact ? View.GONE : View.VISIBLE);
        holder.binding.from.setText(
                context.getString(
                        R.string.invite_row_from, invite.getInviter().asBareJid().toString()));
        holder.binding.account.setText(
                context.getString(
                        R.string.invite_row_to,
                        account == null ? "" : account.getJid().asBareJid().toString()));
        holder.binding.date.setText(
                context.getString(R.string.invite_row_received, formatDate(invite.getReceived())));
        final String reason = invite.getReason();
        holder.binding.reason.setText(context.getString(R.string.invite_row_message, reason));
        holder.binding.reason.setVisibility(
                reason == null || reason.isEmpty() ? View.GONE : View.VISIBLE);
        if (RoomInvite.STATE_OPEN.equals(invite.getState())) {
            holder.binding.state.setVisibility(View.GONE);
            holder.binding.openButtons.setVisibility(View.VISIBLE);
            final boolean busy = invite.getUuid().equals(busyUuid);
            final boolean online = account != null && account.isOnlineAndConnected();
            holder.binding.reject.setText(contact ? R.string.deny : R.string.reject);
            holder.binding.join.setText(contact ? R.string.accept : R.string.new_chat_check);
            holder.binding.reject.setEnabled(!busy);
            holder.binding.block.setEnabled(!busy);
            holder.binding.join.setEnabled(!busy && online);
            holder.binding.reject.setOnClickListener(v -> act(invite, listener::onReject));
            holder.binding.block.setOnClickListener(v -> act(invite, listener::onBlock));
            holder.binding.join.setOnClickListener(
                    v -> {
                        if (contact) {
                            act(invite, listener::onJoin);
                        } else {
                            listener.onCheck(invite);
                        }
                    });
        } else {
            holder.binding.openButtons.setVisibility(View.GONE);
            holder.binding.state.setVisibility(View.VISIBLE);
            holder.binding.state.setText(
                    stateLabel(contact, invite.getState())
                            + " · "
                            + formatDate(invite.getChanged()));
            holder.binding.state.setTextColor(
                    ContextCompat.getColor(context, stateColor(invite.getState())));
        }
    }

    private static int stateColor(final String state) {
        if (RoomInvite.STATE_JOINED.equals(state)) {
            return R.color.green_600;
        } else if (RoomInvite.STATE_REJECTED.equals(state)) {
            return R.color.amber_800;
        } else {
            return R.color.red_500;
        }
    }

    private void act(final RoomInvite invite, final Consumer<RoomInvite> action) {
        this.busyUuid = invite.getUuid();
        notifyDataSetChanged();
        action.accept(invite);
    }

    private String stateLabel(final boolean contact, final String state) {
        if (RoomInvite.STATE_JOINED.equals(state)) {
            return context.getString(contact ? R.string.invite_accepted : R.string.invite_joined);
        } else if (RoomInvite.STATE_REJECTED.equals(state)) {
            return context.getString(contact ? R.string.invite_denied : R.string.invite_rejected);
        } else {
            return context.getString(R.string.invite_blocked);
        }
    }

    private static String contactLabel(final RoomInvite invite) {
        return invite.getInviter().asBareJid().toString();
    }

    public static String fromLine(final Context context, final RoomInvite invite) {
        final String inviter = invite.getInviter().asBareJid().toString();
        if (invite.isDirect()) {
            return context.getString(R.string.invite_from, inviter);
        }
        return context.getString(
                R.string.invite_from_via, inviter, invite.getRoom().asBareJid().toString());
    }

    private String roomLabel(final Account account, final RoomInvite invite) {
        if (account != null && account.getXmppConnection() != null) {
            final var bookmark =
                    account.getXmppConnection()
                            .getManager(BookmarkManager.class)
                            .getBookmark(invite.getRoom().asBareJid());
            if (bookmark != null) {
                return bookmark.getDisplayName();
            }
        }
        return invite.getRoom().toString();
    }

    private String formatDate(final long time) {
        return DateUtils.formatDateTime(
                context,
                time,
                DateUtils.FORMAT_SHOW_DATE
                        | DateUtils.FORMAT_SHOW_YEAR
                        | DateUtils.FORMAT_SHOW_TIME);
    }

    private Account findAccount(final String uuid) {
        for (final Account account : service.getAccounts()) {
            if (account.getUuid().equals(uuid)) {
                return account;
            }
        }
        return null;
    }

    @Override
    public int getItemCount() {
        return invites.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemInviteBinding binding;

        ViewHolder(final ItemInviteBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
