package com.siproxygo.ui.adapter;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.constraintlayout.helper.widget.Flow;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.databinding.DataBindingUtil;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.databinding.ItemContactBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.ListItem;
import com.siproxygo.ui.BlocklistActivity;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.ui.util.ListRowMenu;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.ui.util.ChatListRows;
import com.siproxygo.utils.IrregularUnicodeDetector;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.DynamicTag;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class ListItemAdapter extends ArrayAdapter<ListItem> {

    private static final int VIEW_TYPE_ITEM = 0;
    private static final int VIEW_TYPE_HEADER = 1;

    protected XmppActivity activity;
    private boolean showDynamicTags = false;
    private final Consumer<DynamicTag> mOnTagClickedListener;
    private final boolean isBlockNoteworthy;
    private boolean groupByAccount = false;
    private boolean showAccountMark = false;
    private List<Account> accounts = Collections.emptyList();
    private List<ChatListRows.Row<Account, ListItem>> rows = Collections.emptyList();
    private final Set<String> foldedAccountUuids = new HashSet<>();
    private String soleUnfoldedAccountUuid;

    public ListItemAdapter(final XmppActivity activity, final List<ListItem> objects) {
        this(activity, objects, null);
    }

    public ListItemAdapter(
            final XmppActivity activity,
            final List<ListItem> objects,
            final Consumer<DynamicTag> onTagClickedListener) {
        super(activity, 0, objects);
        this.activity = activity;
        this.mOnTagClickedListener = onTagClickedListener;
        this.isBlockNoteworthy = !(activity instanceof BlocklistActivity);
    }

    public void refreshSettings() {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(activity);
        this.showDynamicTags = preferences.getBoolean(AppSettings.SHOW_DYNAMIC_TAGS, false);
    }

    public void setGroupByAccount(final boolean groupByAccount, final List<Account> accounts) {
        this.groupByAccount = groupByAccount;
        this.accounts = accounts;
    }

    public void setShowAccountMark(final boolean showAccountMark) {
        this.showAccountMark = showAccountMark;
    }

    public void setSoleUnfoldedAccount(final String accountUuid) {
        this.soleUnfoldedAccountUuid = accountUuid;
    }

    private boolean isUnfolded(final Account account) {
        return isUnfolded(account, foldedAccountUuids, soleUnfoldedAccountUuid);
    }

    static boolean isUnfolded(
            final Account account,
            final Set<String> foldedAccountUuids,
            final String soleUnfoldedAccountUuid) {
        if (soleUnfoldedAccountUuid != null) {
            return soleUnfoldedAccountUuid.equals(account.getUuid());
        }
        return !foldedAccountUuids.contains(account.getUuid());
    }

    private void toggleFold(final Account account) {
        if (soleUnfoldedAccountUuid != null) {
            for (final Account a : accounts) {
                if (!a.getUuid().equals(soleUnfoldedAccountUuid)) {
                    foldedAccountUuids.add(a.getUuid());
                }
            }
            soleUnfoldedAccountUuid = null;
        }
        final String uuid = account.getUuid();
        if (!foldedAccountUuids.remove(uuid)) {
            foldedAccountUuids.add(uuid);
        }
        notifyDataSetChanged();
    }

    @Override
    public void notifyDataSetChanged() {
        rebuildRows();
        super.notifyDataSetChanged();
    }

    private void rebuildRows() {
        final int count = super.getCount();
        final List<ListItem> items = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            items.add(super.getItem(i));
        }
        final Set<Account> unfolded =
                accounts.stream().filter(this::isUnfolded).collect(Collectors.toSet());
        this.rows =
                ChatListRows.build(
                        items, accounts, ListItemAdapter::accountOf, groupByAccount, unfolded);
    }

    private static Account accountOf(final ListItem item) {
        if (item instanceof Contact contact) {
            return contact.getAccount();
        } else if (item instanceof Bookmark bookmark) {
            return bookmark.getAccount();
        } else {
            return null;
        }
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public ListItem getItem(final int position) {
        if (position < 0 || position >= rows.size()) {
            return null;
        }
        return rows.get(position).conversation();
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(final int position) {
        return rows.get(position).isHeader() ? VIEW_TYPE_HEADER : VIEW_TYPE_ITEM;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(final int position) {
        return !rows.get(position).isHeader();
    }

    @NonNull
    @Override
    public View getView(int position, View view, @NonNull ViewGroup parent) {
        final var row = rows.get(position);
        if (row.isHeader()) {
            return getHeaderView(row.account(), view, parent);
        }
        LayoutInflater inflater = activity.getLayoutInflater();
        final ListItem item = row.conversation();
        ViewHolder viewHolder;
        if (view == null) {
            final ItemContactBinding binding =
                    DataBindingUtil.inflate(inflater, R.layout.item_contact, parent, false);
            viewHolder = ViewHolder.get(binding);
            view = binding.getRoot();
        } else {
            viewHolder = (ViewHolder) view.getTag();
        }
        if (view.isActivated()) {
            Log.d(Config.LOGTAG, "item " + item.getDisplayName() + " is activated");
        }
        final var tags = item.getTags();
        if ((isBlockNoteworthy && Contact.isNoteworthy(tags)) || this.showDynamicTags) {
            UserAdapter.setHats(viewHolder.tags, tags, mOnTagClickedListener);
        } else {
            viewHolder.tags.setVisibility(View.GONE);
        }
        final Jid jid = item.getAddress();
        if (jid != null) {
            viewHolder.jid.setVisibility(View.VISIBLE);
            viewHolder.jid.setText(IrregularUnicodeDetector.style(activity, jid));
        } else {
            viewHolder.jid.setVisibility(View.GONE);
        }
        viewHolder.name.setText(item.getDisplayName());
        final Account account = accountOf(item);
        if (showAccountMark && accounts.size() >= 2 && account != null) {
            viewHolder.accountMark.setVisibility(View.VISIBLE);
            AvatarWorkerTask.loadAvatar(
                    account,
                    viewHolder.accountMark,
                    R.dimen.avatar_on_conversation_overview_account_mark);
        } else {
            viewHolder.accountMark.setVisibility(View.GONE);
        }
        AvatarWorkerTask.loadAvatar(item, viewHolder.avatar, R.dimen.avatar);
        return view;
    }

    private View getHeaderView(final Account account, View view, final ViewGroup parent) {
        final HeaderViewHolder viewHolder;
        if (view == null) {
            view =
                    activity.getLayoutInflater()
                            .inflate(R.layout.item_conversation_header, parent, false);
            viewHolder = HeaderViewHolder.get(view);
        } else {
            viewHolder = (HeaderViewHolder) view.getTag();
        }
        viewHolder.address.setText(account.getJid().asBareJid().toString());
        AvatarWorkerTask.loadAvatar(account, viewHolder.avatar, R.dimen.avatar_on_status_message);
        viewHolder.foldGlyph.setImageResource(
                isUnfolded(account)
                        ? R.drawable.ic_expand_more_24dp
                        : R.drawable.ic_chevron_right_24dp);
        view.setOnClickListener(v -> toggleFold(account));
        view.setOnLongClickListener(v -> ListRowMenu.showForHeader(activity, v, account));
        return view;
    }

    private static class HeaderViewHolder {
        private TextView address;
        private ImageView avatar;
        private ImageView foldGlyph;

        private HeaderViewHolder() {}

        public static HeaderViewHolder get(final View view) {
            final HeaderViewHolder viewHolder = new HeaderViewHolder();
            viewHolder.address = view.findViewById(R.id.account_address);
            viewHolder.avatar = view.findViewById(R.id.account_image);
            viewHolder.foldGlyph = view.findViewById(R.id.account_fold_glyph);
            view.setTag(viewHolder);
            return viewHolder;
        }
    }

    private static class ViewHolder {
        private TextView name;
        private TextView jid;
        private ImageView accountMark;
        private ImageView avatar;
        private ConstraintLayout tags;
        private Flow flowWidget;

        private ViewHolder() {}

        public static ViewHolder get(final ItemContactBinding binding) {
            ViewHolder viewHolder = new ViewHolder();
            viewHolder.name = binding.contactDisplayName;
            viewHolder.jid = binding.contactJid;
            viewHolder.accountMark = binding.contactAccountImage;
            viewHolder.avatar = binding.contactPhoto;
            viewHolder.tags = binding.tags;
            viewHolder.flowWidget = binding.flowWidget;
            binding.getRoot().setTag(viewHolder);
            return viewHolder;
        }
    }
}
