package com.siproxygo.ui.util;

import android.os.Build;
import android.preference.PreferenceManager;
import android.view.Menu;
import android.view.View;
import android.widget.PopupMenu;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.DiscoDialog;
import com.siproxygo.ui.StartConversationActivity;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.xmpp.manager.BookmarkManager;
import java.util.Collection;
import java.util.Collections;

public final class ListRowMenu {

    private ListRowMenu() {}

    public static boolean show(final PopupMenu popup) {
        if (!hasVisibleItem(popup.getMenu())) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            popup.setForceShowIcon(true);
        }
        popup.show();
        return true;
    }

    private static boolean hasVisibleItem(final Menu menu) {
        for (int i = 0; i < menu.size(); i++) {
            if (menu.getItem(i).isVisible()) {
                return true;
            }
        }
        return false;
    }

    public static boolean showForHeader(
            final XmppActivity activity, final View anchor, final Account account) {
        final var popup = new PopupMenu(activity, anchor);
        final var copy = popup.getMenu().add(R.string.copy_address);
        copy.setIcon(R.drawable.ic_content_copy_24dp);
        final var qr = popup.getMenu().add(R.string.show_qr_code);
        qr.setIcon(R.drawable.ic_qr_code_24dp);

        final boolean showOffline =
                !PreferenceManager.getDefaultSharedPreferences(activity)
                        .getBoolean("hide_offline", false);
        final var connection = account.getXmppConnection();
        final Collection<Bookmark> bookmarks =
                connection == null
                        ? Collections.emptyList()
                        : connection.getManager(BookmarkManager.class).getBookmarks();
        final int contactsCount =
                StartConversationActivity.contactsOf(
                                account.getRoster().getContacts(), showOffline)
                        .size();
        final int groupsCount =
                StartConversationActivity.bookmarksOf(
                                bookmarks,
                                ChatListFilter.GROUPS,
                                activity.xmppConnectionService::find)
                        .size();
        final int channelsCount =
                StartConversationActivity.bookmarksOf(
                                bookmarks,
                                ChatListFilter.CHANNELS,
                                activity.xmppConnectionService::find)
                        .size();

        final var contacts =
                popup.getMenu()
                        .add(activity.getString(R.string.menu_contacts_count, contactsCount));
        contacts.setIcon(R.drawable.ic_contacts_24dp);
        contacts.setEnabled(contactsCount > 0);
        final var groups =
                popup.getMenu().add(activity.getString(R.string.menu_groups_count, groupsCount));
        groups.setIcon(R.drawable.ic_group_24dp);
        groups.setEnabled(groupsCount > 0);
        final var channels =
                popup.getMenu()
                        .add(activity.getString(R.string.menu_channels_count, channelsCount));
        channels.setIcon(R.drawable.ic_tag_24dp);
        channels.setEnabled(channelsCount > 0);

        popup.getMenu().add(R.string.details).setIcon(R.drawable.ic_build_24dp);
        popup.setOnMenuItemClickListener(
                item -> {
                    if (item == copy) {
                        activity.copyAddress(account.getJid().asBareJid().toString());
                    } else if (item == qr) {
                        activity.showQrCode(account);
                    } else if (item == contacts) {
                        StartConversationActivity.launch(
                                activity, StartConversationActivity.LIST_CONTACTS, account);
                    } else if (item == groups) {
                        StartConversationActivity.launch(
                                activity, StartConversationActivity.LIST_GROUPS, account);
                    } else if (item == channels) {
                        StartConversationActivity.launch(
                                activity, StartConversationActivity.LIST_CHANNELS, account);
                    } else {
                        activity.switchToAccount(account);
                    }
                    return true;
                });
        show(popup);
        return true;
    }

    public static boolean showForChat(
            final XmppActivity activity,
            final View anchor,
            final Account account,
            final String address) {
        final var popup = new PopupMenu(activity, anchor);
        final var copy = popup.getMenu().add(R.string.copy_address);
        copy.setIcon(R.drawable.ic_content_copy_24dp);
        if (new AppSettings(activity).isDisco()) {
            popup.getMenu().add(R.string.disco).setIcon(R.drawable.ic_manage_search_24dp);
        }
        popup.setOnMenuItemClickListener(
                item -> {
                    if (item == copy) {
                        activity.copyAddress(address);
                    } else {
                        DiscoDialog.show(activity, account, address, "");
                    }
                    return true;
                });
        show(popup);
        return true;
    }
}
