package com.siproxygo.ui.util;

import android.os.Build;
import android.view.View;
import android.widget.PopupMenu;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.DiscoDialog;
import com.siproxygo.ui.XmppActivity;

public final class ListRowMenu {

    private ListRowMenu() {}

    public static boolean showForHeader(
            final XmppActivity activity, final View anchor, final Account account) {
        final var popup = new PopupMenu(activity, anchor);
        final var copy = popup.getMenu().add(R.string.copy_address);
        copy.setIcon(R.drawable.ic_content_copy_24dp);
        final var qr = popup.getMenu().add(R.string.show_qr_code);
        qr.setIcon(R.drawable.ic_qr_code_24dp);
        popup.getMenu().add(R.string.details).setIcon(R.drawable.ic_build_24dp);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            popup.setForceShowIcon(true);
        }
        popup.setOnMenuItemClickListener(
                item -> {
                    if (item == copy) {
                        activity.copyAddress(account.getJid().asBareJid().toString());
                    } else if (item == qr) {
                        activity.showQrCode(account);
                    } else {
                        activity.switchToAccount(account);
                    }
                    return true;
                });
        popup.show();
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            popup.setForceShowIcon(true);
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
        popup.show();
        return true;
    }
}
