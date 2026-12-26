package com.siproxygo.ui.adapter;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.Pair;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.ImageViewCompat;
import androidx.databinding.DataBindingUtil;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.color.MaterialColors;
import com.google.common.base.Optional;
import com.siproxygo.R;
import com.siproxygo.databinding.ItemConversationBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.Message;
import com.siproxygo.ui.ConversationFragment;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.ui.util.ListRowMenu;
import com.siproxygo.ui.util.Attachment;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.ui.util.ChatListRows;
import com.siproxygo.utils.IrregularUnicodeDetector;
import com.siproxygo.utils.UIHelper;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.jingle.OngoingRtpSession;
import com.siproxygo.xmpp.manager.JingleManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

public class ConversationAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int VIEW_TYPE_CONVERSATION = 0;
    private static final int VIEW_TYPE_HEADER = 1;

    private static final Set<String> UNFOLDED_ACCOUNT_UUIDS = new HashSet<>();

    private final XmppActivity activity;
    private final List<Conversation> conversations;
    private List<ChatListRows.Row<Account, Conversation>> rows = new ArrayList<>();
    private boolean groupByAccount = false;
    private List<Account> accounts = Collections.emptyList();
    private OnConversationClickListener listener;
    private boolean showLastMessage = true;
    private boolean showAccountMark = false;

    public ConversationAdapter(XmppActivity activity, List<Conversation> conversations) {
        this.activity = activity;
        this.conversations = conversations;
    }

    public void setViewPreferences(final boolean showLastMessage, final boolean showAccountMark) {
        this.showLastMessage = showLastMessage;
        this.showAccountMark = showAccountMark;
    }

    public void setGroupByAccount(final boolean groupByAccount, final List<Account> accounts) {
        this.groupByAccount = groupByAccount;
        this.accounts = accounts;
    }

    public void notifyConversationsChanged() {
        rebuildRows();
        notifyDataSetChanged();
    }

    private void rebuildRows() {
        final Set<Account> unfolded =
                accounts.stream()
                        .filter(a -> UNFOLDED_ACCOUNT_UUIDS.contains(a.getUuid()))
                        .collect(Collectors.toSet());
        this.rows =
                ChatListRows.build(
                        conversations,
                        accounts,
                        Conversation::getAccount,
                        groupByAccount,
                        unfolded);
    }

    private void toggleFold(final Account account) {
        final String uuid = account.getUuid();
        if (!UNFOLDED_ACCOUNT_UUIDS.remove(uuid)) {
            UNFOLDED_ACCOUNT_UUIDS.add(uuid);
        }
        rebuildRows();
        notifyDataSetChanged();
    }

    private int unreadCount(final Account account) {
        int count = 0;
        for (final Conversation conversation : conversations) {
            if (conversation.getAccount() == account) {
                count += conversation.unreadCount();
            }
        }
        return count;
    }

    @Nullable
    public Conversation getConversation(final int position) {
        if (position < 0 || position >= rows.size()) {
            return null;
        }
        return rows.get(position).conversation();
    }

    public int getPosition(final Conversation conversation) {
        for (int i = 0; i < rows.size(); ++i) {
            if (rows.get(i).conversation() == conversation) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int getItemViewType(final int position) {
        return rows.get(position).isHeader() ? VIEW_TYPE_HEADER : VIEW_TYPE_CONVERSATION;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        final var inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_HEADER) {
            return new HeaderViewHolder(
                    inflater.inflate(R.layout.item_conversation_header, parent, false));
        }
        return new ConversationViewHolder(
                DataBindingUtil.inflate(inflater, R.layout.item_conversation, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        final var row = rows.get(position);
        if (holder instanceof HeaderViewHolder header) {
            final Account account = row.account();
            header.address.setText(account.getJid().asBareJid().toString());
            AvatarWorkerTask.loadAvatar(account, header.image, R.dimen.avatar_on_status_message);
            final int unread = unreadCount(account);
            if (unread > 0) {
                header.unreadCount.setText(String.format(Locale.US, "(%d)", unread));
                header.unreadCount.setVisibility(View.VISIBLE);
            } else {
                header.unreadCount.setVisibility(View.GONE);
            }
            final boolean unfolded = UNFOLDED_ACCOUNT_UUIDS.contains(account.getUuid());
            header.foldGlyph.setImageResource(
                    unfolded ? R.drawable.ic_expand_more_24dp : R.drawable.ic_chevron_right_24dp);
            header.itemView.setOnClickListener(v -> toggleFold(account));
            header.itemView.setOnLongClickListener(v -> ListRowMenu.showForHeader(activity, v, account));
            return;
        }
        final var viewHolder = (ConversationViewHolder) holder;
        final Conversation conversation = row.conversation();
        CharSequence name = conversation.getName();
        if (name instanceof Jid) {
            viewHolder.binding.conversationName.setText(
                    IrregularUnicodeDetector.style(activity, (Jid) name));
        } else {
            viewHolder.binding.conversationName.setText(name);
        }

        if (conversation == ConversationFragment.getConversation(activity)) {
            viewHolder.binding.frame.setBackgroundResource(
                    R.drawable.background_selected_item_conversation);
        } else {
            viewHolder.binding.frame.setBackgroundColor(
                    MaterialColors.getColor(
                            viewHolder.binding.frame,
                            com.google.android.material.R.attr.colorSurface));
        }

        final Message message = conversation.getLatestMessage();
        final int status = message.getStatus();
        final int unreadCount = conversation.unreadCount();
        final boolean isRead = conversation.isRead();
        final @DrawableRes Integer messageStatusDrawable =
                MessageAdapter.getMessageStatusAsDrawable(message, status);
        if (message.getType() == Message.TYPE_RTP_SESSION) {
            viewHolder.binding.messageStatus.setVisibility(View.GONE);
        } else if (messageStatusDrawable == null) {
            if (status <= Message.STATUS_RECEIVED) {
                viewHolder.binding.messageStatus.setVisibility(View.GONE);
            } else {
                viewHolder.binding.messageStatus.setVisibility(View.INVISIBLE);
            }
        } else {
            viewHolder.binding.messageStatus.setImageResource(messageStatusDrawable);
            if (status == Message.STATUS_SEND_DISPLAYED) {
                viewHolder.binding.messageStatus.setImageResource(R.drawable.ic_done_all_bold_24dp);
                ImageViewCompat.setImageTintList(
                        viewHolder.binding.messageStatus,
                        ColorStateList.valueOf(
                                MaterialColors.getColor(
                                        viewHolder.binding.messageStatus,
                                        androidx.appcompat.R.attr.colorPrimary)));
            } else {
                ImageViewCompat.setImageTintList(
                        viewHolder.binding.messageStatus,
                        ColorStateList.valueOf(
                                MaterialColors.getColor(
                                        viewHolder.binding.messageStatus,
                                        androidx.appcompat.R.attr.colorControlNormal)));
            }
            viewHolder.binding.messageStatus.setVisibility(View.VISIBLE);
        }
        viewHolder.binding.conversationLastwrapper.setVisibility(
                showLastMessage ? View.VISIBLE : View.GONE);
        final Conversation.Draft draft = isRead ? conversation.getDraft() : null;
        if (unreadCount > 0) {
            viewHolder.binding.unreadCount.setVisibility(View.VISIBLE);
            viewHolder.binding.unreadCount.setUnreadCount(unreadCount);
        } else {
            viewHolder.binding.unreadCount.setVisibility(View.GONE);
        }

        if (isRead) {
            viewHolder.binding.conversationName.setTypeface(null, Typeface.NORMAL);
        } else {
            viewHolder.binding.conversationName.setTypeface(null, Typeface.BOLD);
        }

        if (draft != null) {
            viewHolder.binding.conversationLastmsgImg.setVisibility(View.GONE);
            viewHolder.binding.conversationLastmsg.setText(draft.message());
            viewHolder.binding.senderName.setText(R.string.draft);
            viewHolder.binding.senderName.setVisibility(View.VISIBLE);
            viewHolder.binding.conversationLastmsg.setTypeface(null, Typeface.NORMAL);
            viewHolder.binding.senderName.setTypeface(null, Typeface.ITALIC);
        } else {
            final boolean fileAvailable = !message.isDeleted();
            final boolean showPreviewText;
            if (fileAvailable
                    && (message.isFileOrImage()
                            || message.treatAsDownloadable()
                            || message.isGeoUri())) {
                final var attachment = Attachment.of(message);
                final @DrawableRes int imageResource = MediaAdapter.getImageDrawable(attachment);
                showPreviewText = false;
                viewHolder.binding.conversationLastmsgImg.setImageResource(imageResource);
                viewHolder.binding.conversationLastmsgImg.setVisibility(View.VISIBLE);
            } else {
                viewHolder.binding.conversationLastmsgImg.setVisibility(View.GONE);
                showPreviewText = true;
            }
            final Pair<CharSequence, Boolean> preview =
                    UIHelper.getMessagePreview(
                            activity,
                            message,
                            viewHolder.binding.conversationLastmsg.getCurrentTextColor());
            if (showPreviewText) {
                viewHolder.binding.conversationLastmsg.setText(UIHelper.shorten(preview.first));
            } else {
                viewHolder.binding.conversationLastmsgImg.setContentDescription(preview.first);
            }
            viewHolder.binding.conversationLastmsg.setVisibility(
                    showPreviewText ? View.VISIBLE : View.GONE);
            if (preview.second) {
                if (isRead) {
                    viewHolder.binding.conversationLastmsg.setTypeface(null, Typeface.ITALIC);
                    viewHolder.binding.senderName.setTypeface(null, Typeface.NORMAL);
                } else {
                    viewHolder.binding.conversationLastmsg.setTypeface(null, Typeface.BOLD_ITALIC);
                    viewHolder.binding.senderName.setTypeface(null, Typeface.BOLD);
                }
            } else {
                if (isRead) {
                    viewHolder.binding.conversationLastmsg.setTypeface(null, Typeface.NORMAL);
                    viewHolder.binding.senderName.setTypeface(null, Typeface.NORMAL);
                } else {
                    viewHolder.binding.conversationLastmsg.setTypeface(null, Typeface.BOLD);
                    viewHolder.binding.senderName.setTypeface(null, Typeface.BOLD);
                }
            }
            if (status == Message.STATUS_RECEIVED) {
                if (conversation.getMode() == Conversation.MODE_MULTI) {
                    viewHolder.binding.senderName.setVisibility(View.VISIBLE);
                    final var displayName = UIHelper.getMessageDisplayName(message);
                    final var displayNameParts = displayName.split("\\s+");
                    if (displayNameParts.length == 0) {
                        viewHolder.binding.senderName.setText(String.format("%s:", displayName));
                    } else {
                        viewHolder.binding.senderName.setText(
                                String.format("%s:", displayNameParts[0]));
                    }
                } else {
                    viewHolder.binding.senderName.setVisibility(View.GONE);
                }
            } else if (message.getType() != Message.TYPE_STATUS) {
                viewHolder.binding.senderName.setVisibility(View.VISIBLE);
                viewHolder.binding.senderName.setText(
                        String.format("%s:", activity.getString(R.string.me)));
            } else {
                viewHolder.binding.senderName.setVisibility(View.GONE);
            }
        }

        final Optional<OngoingRtpSession> ongoingCall;
        if (conversation.getMode() == Conversational.MODE_MULTI) {
            ongoingCall = Optional.absent();
        } else {
            final var manager =
                    conversation.getAccount().getXmppConnection().getManager(JingleManager.class);
            ongoingCall = manager.getOngoingRtpConnection(conversation.getContact());
        }

        if (ongoingCall.isPresent()) {
            viewHolder.binding.notificationStatus.setVisibility(View.VISIBLE);
            viewHolder.binding.notificationStatus.setImageResource(
                    R.drawable.ic_phone_in_talk_24dp);
        } else {
            final var mutedTill = conversation.getMutedTill();
            if (mutedTill != null && mutedTill.equals(Instant.MAX)) {
                viewHolder.binding.notificationStatus.setVisibility(View.VISIBLE);
                viewHolder.binding.notificationStatus.setImageResource(
                        R.drawable.ic_notifications_off_24dp);
            } else if (mutedTill != null && mutedTill.isAfter(Instant.now())) {
                viewHolder.binding.notificationStatus.setVisibility(View.VISIBLE);
                viewHolder.binding.notificationStatus.setImageResource(
                        R.drawable.ic_notifications_paused_24dp);
            } else if (conversation.alwaysNotify()) {
                viewHolder.binding.notificationStatus.setVisibility(View.GONE);
            } else {
                viewHolder.binding.notificationStatus.setVisibility(View.VISIBLE);
                viewHolder.binding.notificationStatus.setImageResource(
                        R.drawable.ic_notifications_none_24dp);
            }
        }

        long timestamp;
        if (draft != null) {
            timestamp = draft.instant().toEpochMilli();
        } else {
            timestamp = conversation.getLatestMessage().getTimeSent();
        }
        viewHolder.binding.pinnedOnTop.setVisibility(
                conversation.isPinnedOnTop() ? View.VISIBLE : View.GONE);
        viewHolder.binding.conversationLastupdate.setText(
                UIHelper.readableTimeDifference(activity, timestamp));
        AvatarWorkerTask.loadAvatar(
                conversation,
                viewHolder.binding.conversationImage,
                R.dimen.avatar_on_conversation_overview);
        if (showAccountMark) {
            viewHolder.binding.conversationAccountImage.setVisibility(View.VISIBLE);
            AvatarWorkerTask.loadAvatar(
                    conversation.getAccount(),
                    viewHolder.binding.conversationAccountImage,
                    R.dimen.avatar_on_conversation_overview_account_mark);
        } else {
            viewHolder.binding.conversationAccountImage.setVisibility(View.GONE);
        }
        viewHolder.itemView.setOnClickListener(v -> listener.onConversationClick(v, conversation));
        viewHolder.itemView.setOnLongClickListener(
                v ->
                        ListRowMenu.showForChat(
                                activity,
                                v,
                                conversation.getAccount(),
                                conversation.getAddress().asBareJid().toString()));
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    public void setConversationClickListener(OnConversationClickListener listener) {
        this.listener = listener;
    }

    public void insert(final Conversation c, final int index) {
        conversations.add(index, c);
        notifyConversationsChanged();
    }

    public void remove(final Conversation conversation) {
        final int position = getPosition(conversation);
        final int before = rows.size();
        conversations.remove(conversation);
        rebuildRows();
        if (position >= 0 && rows.size() == before - 1) {
            notifyItemRemoved(position);
        } else {
            notifyDataSetChanged();
        }
    }

    public interface OnConversationClickListener {
        void onConversationClick(View view, Conversation conversation);
    }

    public static class HeaderViewHolder extends RecyclerView.ViewHolder {
        private final ImageView image;
        private final TextView address;
        private final TextView unreadCount;
        private final ImageView foldGlyph;

        private HeaderViewHolder(final View view) {
            super(view);
            this.image = view.findViewById(R.id.account_image);
            this.address = view.findViewById(R.id.account_address);
            this.unreadCount = view.findViewById(R.id.account_unread_count);
            this.foldGlyph = view.findViewById(R.id.account_fold_glyph);
        }
    }

    public static class ConversationViewHolder extends RecyclerView.ViewHolder {
        public final ItemConversationBinding binding;

        private ConversationViewHolder(final ItemConversationBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
